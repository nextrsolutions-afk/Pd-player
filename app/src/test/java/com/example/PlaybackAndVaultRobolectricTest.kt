package com.example

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.local.vault.VaultKeyProvider
import com.example.domain.model.AudioFxConfig
import com.example.playback.BalanceAndBoostAudioProcessor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackAndVaultRobolectricTest {

    @Test
    fun `BalanceAndBoostAudioProcessor applies mono balance and distortion-protected boost`() {
        val processor = BalanceAndBoostAudioProcessor()
        processor.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        processor.updateConfig(
            AudioFxConfig(
                monoAudioEnabled = true,
                volumeBoostPercent = 100,
                leftRightBalance = -1.0f // Full left
            )
        )

        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        // Two stereo frames: L=10000, R=0
        input.putShort(10000).putShort(0)
        input.putShort(20000).putShort(20000)
        input.flip()

        processor.queueInput(input)
        val out = processor.output.order(ByteOrder.nativeOrder())
        val l1 = out.short
        val r1 = out.short
        // Mono averaged (10000+0)/2 = 5000, boosted 2.5x = 12500 on L; R = 0 due to full-left balance
        assertTrue(l1 > 10000)
        assertEquals(0.toShort(), r1)
    }

    @Test
    fun `PrivacyVaultManager PIN setup verify and recovery reset keep vault locked`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val testKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = PrivacyVaultManager(
            context = context,
            privateMediaDao = db.privateMediaDao(),
            preferencesRepository = prefs,
            keyProvider = object : VaultKeyProvider {
                override fun getOrCreateMasterKey(): SecretKey = testKey
            }
        )

        vault.setupPin("4321", "silver river")
        assertTrue(vault.isVaultUnlocked.value)

        vault.lockVault()
        assertFalse(vault.isVaultUnlocked.value)

        assertFalse(vault.verifyPin("9999"))
        assertTrue(vault.verifyPin("4321"))

        vault.lockVault()
        // Recovery resets PIN without unlocking/exposing media until new PIN is entered
        assertFalse(vault.resetPinWithRecoveryPhrase("wrong phrase", "8765"))
        assertTrue(vault.resetPinWithRecoveryPhrase("Silver River", "8765"))
        assertFalse(vault.isVaultUnlocked.value)
        assertFalse(vault.verifyPin("4321"))
        assertTrue(vault.verifyPin("8765"))

        db.close()
    }
}
