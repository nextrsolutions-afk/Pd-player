package com.example.data.local.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import java.nio.ByteBuffer

interface VaultKeyProvider {
    fun getOrCreateMasterKey(): SecretKey
    fun getOrCreateGcmMasterKey(): SecretKey = getOrCreateMasterKey()
}

class AndroidKeyStoreKeyProvider(
    private val ctrKeyAlias: String = "pd_player_vault_aes256_ctr",
    private val gcmKeyAlias: String = "pd_player_vault_aes256_gcm"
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
            .setRandomizedEncryptionRequired(false) // Allows deterministic per-chunk 96-bit IVs (prefix || chunkIndex)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }
}

object VaultCrypto {
    const val SCHEME_CTR_V1 = "AES_CTR_V1"
    const val SCHEME_GCM_CHUNKED_V2 = "AES_GCM_CHUNKED_V2"
    const val DEFAULT_GCM_CHUNK_SIZE = 256 * 1024 // 256 KiB plaintext per authenticated chunk
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = 16
    const val GCM_NONCE_PREFIX_BYTES = 8

    private const val PBKDF2_ITERATIONS = 120_000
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

    fun buildChunkGcmIv(noncePrefix: ByteArray, chunkIndex: Long): ByteArray {
        require(noncePrefix.size == GCM_NONCE_PREFIX_BYTES) { "GCM nonce prefix must be 8 bytes" }
        require(chunkIndex >= 0) { "Negative chunk index" }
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

    fun hashSecret(secret: String, saltHex: String): String {
        val saltBytes = hexToBytes(saltHex)
        val spec = PBEKeySpec(secret.toCharArray(), saltBytes, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val hash = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return hash.toHex()
    }

    fun verifySecret(candidate: String, expectedHashHex: String, saltHex: String): Boolean {
        if (expectedHashHex.isEmpty() || saltHex.isEmpty()) return false
        val actual = hashSecret(candidate, saltHex)
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            expectedHashHex.toByteArray(Charsets.UTF_8)
        )
    }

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
