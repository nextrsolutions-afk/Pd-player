package com.example

import com.example.data.local.vault.VaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException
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

    @Test
    fun `AES-256-GCM chunked encrypt and decrypt roundtrips multi-chunk payload`() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val noncePrefix = VaultCrypto.generateGcmNoncePrefix()
        val chunkSize = 1024
        val plaintext = ByteArray(2500) { i -> ((i * 17 + 3) and 0xFF).toByte() }

        val chunk0Pt = plaintext.copyOfRange(0, chunkSize)
        val chunk1Pt = plaintext.copyOfRange(chunkSize, chunkSize * 2)
        val chunk2Pt = plaintext.copyOfRange(chunkSize * 2, plaintext.size)

        val enc0 = VaultCrypto.encryptGcmChunk(key, noncePrefix, 0L, chunk0Pt, isFinalChunk = false)
        val enc1 = VaultCrypto.encryptGcmChunk(key, noncePrefix, 1L, chunk1Pt, isFinalChunk = false)
        val enc2 = VaultCrypto.encryptGcmChunk(key, noncePrefix, 2L, chunk2Pt, isFinalChunk = true)

        val dec0 = VaultCrypto.decryptGcmChunk(key, noncePrefix, 0L, enc0, isFinalChunk = false)
        val dec1 = VaultCrypto.decryptGcmChunk(key, noncePrefix, 1L, enc1, isFinalChunk = false)
        val dec2 = VaultCrypto.decryptGcmChunk(key, noncePrefix, 2L, enc2, isFinalChunk = true)

        assertArrayEquals(plaintext, dec0 + dec1 + dec2)
    }

    @Test
    fun `AES-256-GCM tamper detection rejects modified ciphertext swapped chunkIndex and flipped isFinal`() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val noncePrefix = VaultCrypto.generateGcmNoncePrefix()
        val plaintext = ByteArray(512) { i -> (i and 0xFF).toByte() }

        val encChunk0 = VaultCrypto.encryptGcmChunk(key, noncePrefix, 0L, plaintext, isFinalChunk = false)

        // Tampered payload byte
        val tampered = encChunk0.copyOf()
        tampered[42] = (tampered[42].toInt() xor 0x01).toByte()
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunk(key, noncePrefix, 0L, tampered, isFinalChunk = false)
        }

        // Swapped chunk index
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunk(key, noncePrefix, 1L, encChunk0, isFinalChunk = false)
        }

        // Flipped final-chunk AAD marker (prevents truncation attack)
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunk(key, noncePrefix, 0L, encChunk0, isFinalChunk = true)
        }
    }
}
