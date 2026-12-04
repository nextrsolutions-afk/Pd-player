package com.example

import com.example.data.local.vault.VaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class VaultCryptoTest {

    @Test
    fun `PBKDF2 PIN hashing verifies correct PIN and rejects wrong PIN`() {
        val salt = VaultCrypto.generateSaltHex()
        val hash = VaultCrypto.hashSecret("2580", salt)
        assertTrue(VaultCrypto.verifySecret("2580", hash, salt))
        assertFalse(VaultCrypto.verifySecret("0000", hash, salt))
    }

    @Test
    fun `AES-256-CTR random-access seek decrypt matches plaintext at arbitrary offsets`() {
        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val key = keyGen.generateKey()
        val iv = VaultCrypto.generateIvBytes()

        val plaintext = ByteArray(4096) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val encCipher = VaultCrypto.createEncryptCipher(key, iv)
        val ciphertext = encCipher.doFinal(plaintext)

        val testOffsets = listOf(0, 1, 15, 16, 17, 31, 32, 511, 1024, 2053)
        for (offset in testOffsets) {
            val (decCipher, skipBytes) = VaultCrypto.createSeekingDecryptCipher(key, iv, offset.toLong())
            val blockAlignedStart = (offset / 16) * 16
            val slice = ciphertext.copyOfRange(blockAlignedStart, ciphertext.size)
            val decryptedAligned = decCipher.doFinal(slice)
            val decryptedFromOffset = decryptedAligned.copyOfRange(skipBytes, decryptedAligned.size)
            val expected = plaintext.copyOfRange(offset, plaintext.size)
            assertArrayEquals("Mismatch at seek offset $offset", expected, decryptedFromOffset)
        }
    }
}
