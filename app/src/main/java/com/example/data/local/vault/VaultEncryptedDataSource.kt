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

/**
 * Custom Media3 DataSource that streams AES-256-CTR encrypted private vault files
 * directly in memory with random-access seek support and zero plaintext temp files on disk.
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
    private var cipher: Cipher? = null
    private var bytesRemaining: Long = 0
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        if (!isVaultUnlocked()) {
            throw IOException("Private vault is locked")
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

        val fileLength = file.length()
        if (dataSpec.position > fileLength) {
            throw IOException("Position ${dataSpec.position} past end of vault file $fileLength")
        }

        val randomFile = RandomAccessFile(file, "r")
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
            val read = randomFile.read(alignmentBuf)
            if (read > 0) {
                decryptCipher.update(alignmentBuf, 0, read)
            }
        }

        raf = randomFile
        cipher = decryptCipher
        val available = fileLength - dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(available, dataSpec.length)
        } else {
            available
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val file = raf ?: return C.RESULT_END_OF_INPUT
        val activeCipher = cipher ?: return C.RESULT_END_OF_INPUT

        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val encryptedBuf = ByteArray(toRead)
        val bytesRead = file.read(encryptedBuf, 0, toRead)
        if (bytesRead == -1) {
            return C.RESULT_END_OF_INPUT
        }

        val decrypted = activeCipher.update(encryptedBuf, 0, bytesRead)
        if (decrypted != null && decrypted.isNotEmpty()) {
            System.arraycopy(decrypted, 0, buffer, offset, decrypted.size)
        }
        bytesRemaining -= bytesRead
        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        cipher = null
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
