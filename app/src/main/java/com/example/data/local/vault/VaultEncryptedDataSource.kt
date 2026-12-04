package com.example.data.local.vault

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.example.data.local.db.PrivateMediaDao
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import javax.crypto.Cipher
import javax.crypto.SecretKey

/**
 * Custom Media3 DataSource that streams AES-256-GCM V3 (per-file DEK), V2 (chunked GCM),
 * and legacy V1 AES-256-CTR encrypted private vault files directly in memory with random-access
 * seek support and zero plaintext temp files on disk.
 *
 * URI format: pdvault://media/<vaultEntityId>
 */
@OptIn(UnstableApi::class)
class VaultEncryptedDataSource(
    private val vaultDir: File,
    private val privateMediaDao: PrivateMediaDao,
    private val keyProvider: VaultKeyProvider,
    private val isVaultUnlocked: () -> Boolean
) : BaseDataSource(/* isNetwork = */ false) {

    class Factory(
        private val vaultDir: File,
        private val privateMediaDao: PrivateMediaDao,
        private val keyProvider: VaultKeyProvider,
        private val isVaultUnlocked: () -> Boolean
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            return VaultEncryptedDataSource(vaultDir, privateMediaDao, keyProvider, isVaultUnlocked)
        }
    }

    private var uri: Uri? = null
    private var raf: RandomAccessFile? = null
    private var opened = false
    private var bytesRemaining: Long = 0

    private var activeScheme: String = VaultCrypto.SCHEME_CTR_V1
    private var ctrCipher: Cipher? = null

    // V2 / V3 Chunked GCM state
    private var gcmKey: SecretKey? = null
    private var v3FileUuid: String = ""
    private var gcmNoncePrefix: ByteArray? = null
    private var gcmChunkSize: Int = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
    private var gcmPlaintextTotalSize: Long = 0L
    private var gcmTotalChunks: Long = 0L
    private var currentPlaintextPos: Long = 0L
    private var cachedChunkIndex: Long = -1L
    private var cachedChunkPlaintext: ByteArray? = null

    override fun open(dataSpec: DataSpec): Long {
        if (!isVaultUnlocked()) {
            throw IOException("Private vault is locked")
        }
        if (dataSpec.position < 0) {
            throw IOException("Negative seek position: ${dataSpec.position}")
        }
        transferInitializing(dataSpec)
        val targetUri = dataSpec.uri
        uri = targetUri
        val id = targetUri.lastPathSegment?.toLongOrNull()
            ?: throw IOException("Invalid vault media URI: $targetUri")

        val entity = runBlocking { privateMediaDao.getPrivateMediaById(id) }
            ?: throw IOException("Private media entry not found: $id")

        val file = File(vaultDir, entity.vaultFileName)
        if (!file.exists()) {
            throw IOException("Encrypted vault file missing")
        }

        val randomFile = RandomAccessFile(file, "r")
        raf = randomFile
        activeScheme = entity.encryptionScheme

        if (activeScheme == VaultCrypto.SCHEME_GCM_DEK_V3 || activeScheme == VaultCrypto.SCHEME_GCM_CHUNKED_V2) {
            val chunkSize = entity.chunkSizeBytes.takeIf { it > 0 } ?: VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
            val encFileLength = file.length()
            val encStride = chunkSize.toLong() + VaultCrypto.GCM_TAG_BYTES
            val plaintextTotal: Long
            val totalChunks: Long

            if (encFileLength == 0L) {
                plaintextTotal = 0L
                totalChunks = 0L
            } else {
                val fullChunks = encFileLength / encStride
                val remEnc = encFileLength % encStride
                if (remEnc in 1L..VaultCrypto.GCM_TAG_BYTES.toLong()) {
                    randomFile.close()
                    raf = null
                    throw IOException("Corrupt encrypted vault file (truncated GCM tag)")
                }
                if (remEnc == 0L) {
                    totalChunks = fullChunks
                    plaintextTotal = fullChunks * chunkSize.toLong()
                } else {
                    totalChunks = fullChunks + 1L
                    plaintextTotal = fullChunks * chunkSize.toLong() + (remEnc - VaultCrypto.GCM_TAG_BYTES)
                }
            }

            if (entity.sizeBytes > 0L && entity.sizeBytes != plaintextTotal) {
                randomFile.close()
                raf = null
                throw IOException("Vault file integrity mismatch (expected ${entity.sizeBytes} bytes, found $plaintextTotal)")
            }
            if (dataSpec.position > plaintextTotal) {
                randomFile.close()
                raf = null
                throw IOException("Position ${dataSpec.position} past end of vault file $plaintextTotal")
            }

            try {
                if (activeScheme == VaultCrypto.SCHEME_GCM_DEK_V3) {
                    val masterWrapKey = keyProvider.getOrCreateVaultMasterWrapKey()
                    gcmKey = VaultCrypto.unwrapFileDek(
                        masterWrapKey = masterWrapKey,
                        wrappedKeyBytes = VaultCrypto.hexToBytes(entity.wrappedKeyHex),
                        wrapIvBytes = VaultCrypto.hexToBytes(entity.wrapIvHex),
                        fileUuid = entity.fileUuid
                    )
                    v3FileUuid = entity.fileUuid
                } else {
                    gcmKey = keyProvider.getOrCreateGcmMasterKey()
                    v3FileUuid = ""
                }
            } catch (e: VaultKeyInvalidatedException) {
                randomFile.close()
                raf = null
                throw IOException("Vault master key invalidated; unlock or re-import required", e)
            } catch (e: Exception) {
                randomFile.close()
                raf = null
                throw IOException("Failed to initialize vault key", e)
            }

            gcmNoncePrefix = VaultCrypto.hexToBytes(entity.ivHex)
            gcmChunkSize = chunkSize
            gcmPlaintextTotalSize = plaintextTotal
            gcmTotalChunks = totalChunks
            currentPlaintextPos = dataSpec.position
            cachedChunkIndex = -1L
            cachedChunkPlaintext = null

            val available = plaintextTotal - dataSpec.position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(available, dataSpec.length)
            } else {
                available
            }
        } else {
            val fileLength = file.length()
            if (dataSpec.position > fileLength) {
                randomFile.close()
                raf = null
                throw IOException("Position ${dataSpec.position} past end of vault file $fileLength")
            }

            try {
                val blockAlignedPos = (dataSpec.position / 16L) * 16L
                randomFile.seek(blockAlignedPos)

                val ivBytes = VaultCrypto.hexToBytes(entity.ivHex)
                val key = keyProvider.getOrCreateMasterKey()
                val (decryptCipher, skipBytes) = VaultCrypto.createSeekingDecryptCipher(
                    key = key,
                    baseIv = ivBytes,
                    byteOffset = dataSpec.position
                )

                if (skipBytes > 0) {
                    val alignmentBuf = ByteArray(skipBytes)
                    try {
                        val read = randomFile.read(alignmentBuf)
                        if (read > 0) {
                            decryptCipher.update(alignmentBuf, 0, read)
                        }
                    } finally {
                        VaultCrypto.zeroize(alignmentBuf)
                    }
                }

                ctrCipher = decryptCipher
                val available = fileLength - dataSpec.position
                bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                    minOf(available, dataSpec.length)
                } else {
                    available
                }
            } catch (t: Throwable) {
                randomFile.close()
                raf = null
                throw IOException("Failed to initialize legacy vault cipher", t)
            }
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!isVaultUnlocked()) {
            VaultCrypto.zeroize(cachedChunkPlaintext)
            cachedChunkPlaintext = null
            throw IOException("Private vault was locked during playback")
        }
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val file = raf ?: return C.RESULT_END_OF_INPUT

        return if (activeScheme == VaultCrypto.SCHEME_GCM_DEK_V3 || activeScheme == VaultCrypto.SCHEME_GCM_CHUNKED_V2) {
            readGcmChunked(file, buffer, offset, length)
        } else {
            readCtrLegacy(file, buffer, offset, length)
        }
    }

    private fun readGcmChunked(file: RandomAccessFile, buffer: ByteArray, offset: Int, length: Int): Int {
        val key = gcmKey ?: return C.RESULT_END_OF_INPUT
        val noncePrefix = gcmNoncePrefix ?: return C.RESULT_END_OF_INPUT
        val chunkIdx = currentPlaintextPos / gcmChunkSize.toLong()
        if (chunkIdx >= gcmTotalChunks) return C.RESULT_END_OF_INPUT

        val chunkPlaintext = if (cachedChunkIndex == chunkIdx && cachedChunkPlaintext != null) {
            cachedChunkPlaintext!!
        } else {
            VaultCrypto.zeroize(cachedChunkPlaintext)
            cachedChunkPlaintext = null

            val isFinalChunk = (chunkIdx == gcmTotalChunks - 1L)
            val ptChunkLen = if (isFinalChunk) {
                (gcmPlaintextTotalSize - chunkIdx * gcmChunkSize.toLong()).toInt()
            } else {
                gcmChunkSize
            }
            val encChunkLen = ptChunkLen + VaultCrypto.GCM_TAG_BYTES
            val physOffset = chunkIdx * (gcmChunkSize.toLong() + VaultCrypto.GCM_TAG_BYTES)
            val encBuf = ByteArray(encChunkLen)

            try {
                file.seek(physOffset)
                file.readFully(encBuf, 0, encChunkLen)
                val decrypted = if (activeScheme == VaultCrypto.SCHEME_GCM_DEK_V3) {
                    VaultCrypto.decryptGcmChunkV3(
                        fileDek = key,
                        fileUuid = v3FileUuid,
                        noncePrefix = noncePrefix,
                        chunkIndex = chunkIdx,
                        ciphertextWithTag = encBuf,
                        length = encChunkLen,
                        isFinalChunk = isFinalChunk
                    )
                } else {
                    VaultCrypto.decryptGcmChunk(
                        key = key,
                        noncePrefix = noncePrefix,
                        chunkIndex = chunkIdx,
                        ciphertextWithTag = encBuf,
                        length = encChunkLen,
                        isFinalChunk = isFinalChunk
                    )
                }
                cachedChunkIndex = chunkIdx
                cachedChunkPlaintext = decrypted
                decrypted
            } catch (e: Exception) {
                throw IOException("Vault chunk authentication/decryption failed at chunk $chunkIdx", e)
            }
        }

        val intraChunkOffset = (currentPlaintextPos % gcmChunkSize.toLong()).toInt()
        val availableInChunk = chunkPlaintext.size - intraChunkOffset
        if (availableInChunk <= 0) return C.RESULT_END_OF_INPUT

        val toCopy = minOf(length.toLong(), bytesRemaining, availableInChunk.toLong()).toInt()
        System.arraycopy(chunkPlaintext, intraChunkOffset, buffer, offset, toCopy)
        currentPlaintextPos += toCopy
        bytesRemaining -= toCopy
        bytesTransferred(toCopy)
        return toCopy
    }

    private fun readCtrLegacy(file: RandomAccessFile, buffer: ByteArray, offset: Int, length: Int): Int {
        val activeCipher = ctrCipher ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val encryptedBuf = ByteArray(toRead)
        try {
            val bytesRead = file.read(encryptedBuf, 0, toRead)
            if (bytesRead == -1) {
                return C.RESULT_END_OF_INPUT
            }

            val decrypted = activeCipher.update(encryptedBuf, 0, bytesRead)
            if (decrypted != null && decrypted.isNotEmpty()) {
                System.arraycopy(decrypted, 0, buffer, offset, decrypted.size)
                VaultCrypto.zeroize(decrypted)
            }
            bytesRemaining -= bytesRead
            bytesTransferred(bytesRead)
            return bytesRead
        } finally {
            VaultCrypto.zeroize(encryptedBuf)
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        ctrCipher = null
        runCatching { gcmKey?.destroy() }
        gcmKey = null
        VaultCrypto.zeroize(gcmNoncePrefix)
        gcmNoncePrefix = null
        v3FileUuid = ""
        cachedChunkIndex = -1L
        VaultCrypto.zeroize(cachedChunkPlaintext)
        cachedChunkPlaintext = null
        try {
            raf?.close()
        } finally {
            raf = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    companion object {
        const val SCHEME = "pdvault"

        fun buildVaultUri(vaultEntityId: Long): Uri {
            return Uri.parse("$SCHEME://media/$vaultEntityId")
        }
    }
}
