package com.example.data.local.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class VaultKeyInvalidatedException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

interface VaultKeyProvider {
    fun getOrCreateMasterKey(): SecretKey
    fun getOrCreateGcmMasterKey(): SecretKey = getOrCreateMasterKey()
    fun getOrCreateVaultMasterWrapKey(): SecretKey = getOrCreateGcmMasterKey()
    fun createBiometricAuthCipher(): Cipher? = null
    fun resetBiometricAuthKey() {}
}

class AndroidKeyStoreKeyProvider(
    private val ctrKeyAlias: String = "pd_player_vault_aes256_ctr",
    private val gcmKeyAlias: String = "pd_player_vault_aes256_gcm",
    private val v3MasterWrapAlias: String = "pd_player_vault_master_wrap_v3",
    private val biometricAuthAlias: String = "pd_player_biometric_gate_v1"
) : VaultKeyProvider {

    override fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(ctrKeyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            ctrKeyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_CTR)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(false)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    override fun getOrCreateGcmMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(gcmKeyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            gcmKeyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(false) // Retained strictly for legacy V2 read/migration only
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    /**
     * V3 AndroidKeyStore AES-256-GCM master wrapping key.
     * Randomized encryption stays enabled so AndroidKeyStore generates a unique random IV
     * for every DEK wrap operation.
     */
    override fun getOrCreateVaultMasterWrapKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(v3MasterWrapAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            v3MasterWrapAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    override fun createBiometricAuthCipher(): Cipher? {
        return runCatching {
            val key = getOrCreateBiometricKey()
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key)
            }
        }.getOrElse { err ->
            if (err is KeyPermanentlyInvalidatedException) {
                resetBiometricAuthKey()
            }
            null
        }
    }

    override fun resetBiometricAuthKey() {
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(biometricAuthAlias)) {
                keyStore.deleteEntry(biometricAuthAlias)
            }
        }
    }

    private fun getOrCreateBiometricKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(biometricAuthAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val builder = KeyGenParameterSpec.Builder(
            biometricAuthAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setInvalidatedByBiometricEnrollment(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }
        keyGen.init(builder.build())
        return keyGen.generateKey()
    }
}

data class WrappedDekResult(
    val wrappedKeyBytes: ByteArray,
    val wrapIvBytes: ByteArray
)

object VaultCrypto {
    const val SCHEME_CTR_V1 = "AES_CTR_V1"
    const val SCHEME_GCM_CHUNKED_V2 = "AES_GCM_CHUNKED_V2"
    const val SCHEME_GCM_DEK_V3 = "AES_GCM_DEK_V3"
    const val FORMAT_VERSION_V3 = 3
    const val DEFAULT_GCM_CHUNK_SIZE = 256 * 1024 // 256 KiB plaintext per authenticated chunk
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = 16
    const val GCM_NONCE_PREFIX_BYTES = 8
    const val DEK_BYTES = 32

    private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_LABEL = "pbkdf2_sha256"
    const val DEFAULT_PBKDF2_ITERATIONS = 210_000
    private const val LEGACY_PBKDF2_ITERATIONS = 120_000
    private const val PBKDF2_KEY_BITS = 256
    private const val AES_CTR_TRANSFORMATION = "AES/CTR/NoPadding"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private val secureRandom = SecureRandom()

    fun generateSaltHex(bytes: Int = 16): String {
        val buf = ByteArray(bytes)
        secureRandom.nextBytes(buf)
        return buf.toHex()
    }

    fun generateIvBytes(): ByteArray {
        val iv = ByteArray(16)
        secureRandom.nextBytes(iv)
        return iv
    }

    fun generateGcmNoncePrefix(): ByteArray {
        val prefix = ByteArray(GCM_NONCE_PREFIX_BYTES)
        secureRandom.nextBytes(prefix)
        return prefix
    }

    fun generatePerFileDekBytes(): ByteArray {
        val dek = ByteArray(DEK_BYTES)
        secureRandom.nextBytes(dek)
        return dek
    }

    fun zeroize(bytes: ByteArray?) {
        if (bytes != null) Arrays.fill(bytes, 0.toByte())
    }

    fun zeroize(chars: CharArray?) {
        if (chars != null) Arrays.fill(chars, '\u0000')
    }

    fun buildWrapAad(fileUuid: String): ByteArray {
        val uuidBytes = fileUuid.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(8 + uuidBytes.size)
            .put("PDW3".toByteArray(Charsets.US_ASCII))
            .putInt(FORMAT_VERSION_V3)
            .put(uuidBytes)
            .array()
    }

    fun wrapFileDek(
        masterWrapKey: SecretKey,
        dekBytes: ByteArray,
        fileUuid: String
    ): WrappedDekResult {
        require(dekBytes.size == DEK_BYTES) { "DEK must be 32 bytes (256-bit AES)" }
        require(fileUuid.isNotBlank()) { "fileUuid cannot be blank" }
        try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, masterWrapKey)
                updateAAD(buildWrapAad(fileUuid))
            }
            val wrapped = cipher.doFinal(dekBytes)
            val iv = cipher.iv
            check(iv != null && iv.size == 12) { "Expected 12-byte GCM IV from Keystore wrap" }
            return WrappedDekResult(wrappedKeyBytes = wrapped, wrapIvBytes = iv)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw VaultKeyInvalidatedException("Master vault key was permanently invalidated", e)
        }
    }

    fun unwrapFileDek(
        masterWrapKey: SecretKey,
        wrappedKeyBytes: ByteArray,
        wrapIvBytes: ByteArray,
        fileUuid: String
    ): SecretKey {
        require(wrapIvBytes.isNotEmpty()) { "Missing DEK wrap IV" }
        require(wrappedKeyBytes.size > GCM_TAG_BYTES) { "Corrupt wrapped DEK" }
        var rawDek: ByteArray? = null
        try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, masterWrapKey, GCMParameterSpec(GCM_TAG_BITS, wrapIvBytes))
                updateAAD(buildWrapAad(fileUuid))
            }
            rawDek = cipher.doFinal(wrappedKeyBytes)
            require(rawDek.size == DEK_BYTES) { "Unexpected unwrapped DEK length: ${rawDek.size}" }
            return SecretKeySpec(rawDek, "AES")
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw VaultKeyInvalidatedException("Master vault key was permanently invalidated", e)
        } finally {
            zeroize(rawDek)
        }
    }

    fun buildChunkGcmIv(noncePrefix: ByteArray, chunkIndex: Long): ByteArray {
        require(noncePrefix.size == GCM_NONCE_PREFIX_BYTES) { "GCM nonce prefix must be 8 bytes" }
        require(chunkIndex in 0L..0xFFFF_FFFFL) { "Chunk index out of 32-bit range: $chunkIndex" }
        return ByteBuffer.allocate(12)
            .put(noncePrefix)
            .putInt(chunkIndex.toInt())
            .array()
    }

    fun buildChunkAad(chunkIndex: Long, isFinalChunk: Boolean): ByteArray {
        return ByteBuffer.allocate(9)
            .putLong(chunkIndex)
            .put(if (isFinalChunk) 1.toByte() else 0.toByte())
            .array()
    }

    fun buildChunkAadV3(
        fileUuid: String,
        chunkIndex: Long,
        plaintextChunkLength: Int,
        isFinalChunk: Boolean
    ): ByteArray {
        val uuidBytes = fileUuid.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(21 + uuidBytes.size)
            .putInt(FORMAT_VERSION_V3)
            .putInt(uuidBytes.size)
            .put(uuidBytes)
            .putLong(chunkIndex)
            .putInt(plaintextChunkLength)
            .put(if (isFinalChunk) 1.toByte() else 0.toByte())
            .array()
    }

    fun encryptGcmChunk(
        key: SecretKey,
        noncePrefix: ByteArray,
        chunkIndex: Long,
        plaintext: ByteArray,
        length: Int = plaintext.size,
        isFinalChunk: Boolean
    ): ByteArray {
        val iv = buildChunkGcmIv(noncePrefix, chunkIndex)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(buildChunkAad(chunkIndex, isFinalChunk))
        }
        return cipher.doFinal(plaintext, 0, length)
    }

    fun decryptGcmChunk(
        key: SecretKey,
        noncePrefix: ByteArray,
        chunkIndex: Long,
        ciphertextWithTag: ByteArray,
        length: Int = ciphertextWithTag.size,
        isFinalChunk: Boolean
    ): ByteArray {
        val iv = buildChunkGcmIv(noncePrefix, chunkIndex)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(buildChunkAad(chunkIndex, isFinalChunk))
        }
        return cipher.doFinal(ciphertextWithTag, 0, length)
    }

    fun encryptGcmChunkV3(
        fileDek: SecretKey,
        fileUuid: String,
        noncePrefix: ByteArray,
        chunkIndex: Long,
        plaintext: ByteArray,
        length: Int = plaintext.size,
        isFinalChunk: Boolean
    ): ByteArray {
        require(length > 0) { "Plaintext chunk length must be positive" }
        val iv = buildChunkGcmIv(noncePrefix, chunkIndex)
        val aad = buildChunkAadV3(fileUuid, chunkIndex, length, isFinalChunk)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, fileDek, GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(aad)
        }
        return cipher.doFinal(plaintext, 0, length)
    }

    fun decryptGcmChunkV3(
        fileDek: SecretKey,
        fileUuid: String,
        noncePrefix: ByteArray,
        chunkIndex: Long,
        ciphertextWithTag: ByteArray,
        length: Int = ciphertextWithTag.size,
        isFinalChunk: Boolean
    ): ByteArray {
        val plaintextChunkLen = length - GCM_TAG_BYTES
        require(plaintextChunkLen > 0) { "Corrupt V3 chunk: shorter than GCM tag" }
        val iv = buildChunkGcmIv(noncePrefix, chunkIndex)
        val aad = buildChunkAadV3(fileUuid, chunkIndex, plaintextChunkLen, isFinalChunk)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, fileDek, GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(aad)
        }
        return cipher.doFinal(ciphertextWithTag, 0, length)
    }

    fun hashSecret(
        secret: String,
        saltHex: String,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS
    ): String {
        val chars = secret.toCharArray()
        return hashSecretChars(chars, saltHex, iterations)
    }

    fun hashSecretChars(
        secretChars: CharArray,
        saltHex: String,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS
    ): String {
        val saltBytes = hexToBytes(saltHex)
        val spec = PBEKeySpec(secretChars, saltBytes, iterations, PBKDF2_KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGO)
            val hash = factory.generateSecret(spec).encoded
            return "$PBKDF2_LABEL$$iterations$${hash.toHex()}"
        } finally {
            spec.clearPassword()
            zeroize(secretChars)
        }
    }

    fun verifySecret(candidate: String, storedHash: String, saltHex: String): Boolean {
        if (storedHash.isEmpty() || saltHex.isEmpty()) return false
        val parts = storedHash.split('$')
        val candidateChars = candidate.toCharArray()
        return if (parts.size == 3 && parts[0] == PBKDF2_LABEL) {
            val iterations = parts[1].toIntOrNull()?.coerceIn(10_000, 1_000_000) ?: return false
            val expectedHex = parts[2]
            val actualEncoded = hashSecretChars(candidateChars, saltHex, iterations)
            val actualHex = actualEncoded.substringAfterLast('$')
            MessageDigest.isEqual(
                actualHex.toByteArray(Charsets.UTF_8),
                expectedHex.toByteArray(Charsets.UTF_8)
            )
        } else {
            // Legacy raw-hex digest with 120,000 iterations
            val actualEncoded = hashSecretChars(candidateChars, saltHex, LEGACY_PBKDF2_ITERATIONS)
            val actualHex = actualEncoded.substringAfterLast('$')
            MessageDigest.isEqual(
                actualHex.toByteArray(Charsets.UTF_8),
                storedHash.toByteArray(Charsets.UTF_8)
            )
        }
    }

    fun isLegacyPinHashFormat(storedHash: String): Boolean = !storedHash.startsWith("$PBKDF2_LABEL$")

    fun createEncryptCipher(key: SecretKey, iv: ByteArray): Cipher {
        return Cipher.getInstance(AES_CTR_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
        }
    }

    /**
     * Legacy AES/CTR seeking support for V1 vault items prior to or during migration.
     */
    fun createSeekingDecryptCipher(key: SecretKey, baseIv: ByteArray, byteOffset: Long): Pair<Cipher, Int> {
        require(byteOffset >= 0) { "Negative byte offset" }
        val blockIndex = byteOffset / 16L
        val intraBlockOffset = (byteOffset % 16L).toInt()
        val counterIv = incrementIvCounter(baseIv, blockIndex)
        val cipher = Cipher.getInstance(AES_CTR_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, IvParameterSpec(counterIv))
        }
        return cipher to intraBlockOffset
    }

    fun incrementIvCounter(baseIv: ByteArray, blocks: Long): ByteArray {
        require(baseIv.size == 16) { "AES CTR IV must be 16 bytes" }
        val result = baseIv.copyOf()
        var carry = blocks
        for (i in 15 downTo 0) {
            if (carry == 0L) break
            val sum = (result[i].toInt() and 0xFF) + (carry and 0xFFL)
            result[i] = (sum and 0xFFL).toByte()
            carry = (carry ushr 8) + (sum ushr 8)
        }
        return result
    }

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Invalid hex string length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
