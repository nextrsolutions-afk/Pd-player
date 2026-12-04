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
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec

interface VaultKeyProvider {
    fun getOrCreateMasterKey(): SecretKey
}

class AndroidKeyStoreKeyProvider(
    private val keyAlias: String = "pd_player_vault_aes256_ctr"
) : VaultKeyProvider {
    override fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_CTR)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(false) // Required to pass explicit random 16-byte IV for CTR seek
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }
}

object VaultCrypto {
    private const val PBKDF2_ITERATIONS = 120_000
    private const val PBKDF2_KEY_BITS = 256
    private const val AES_CTR_TRANSFORMATION = "AES/CTR/NoPadding"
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
     * Creates an AES/CTR cipher positioned at [byteOffset] from the start of the encrypted stream.
     * Caller should discard `(byteOffset % 16)` bytes after feeding the aligned block if byteOffset is not 16-byte aligned.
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

    /**
     * Big-endian 128-bit increment of [baseIv] by [blocks].
     */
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
