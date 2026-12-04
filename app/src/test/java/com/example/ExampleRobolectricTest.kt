package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PD Player", appName)
  }

  @Test
  fun `application container initializes subtitle engine and playback controller`() {
    val app = ApplicationProvider.getApplicationContext<PdPlayerApplication>()
    assertNotNull(app.container)
    assertNotNull(app.container.subtitleEngine)
    assertNotNull(app.container.playbackController)
    assertNotNull(app.container.privacyVaultManager)
    assertNotNull(app.container.wifiTransferServer)
  }
}
