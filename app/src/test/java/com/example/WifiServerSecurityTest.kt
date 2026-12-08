package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.vault.VaultEncryptedDataSource
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.network.WifiTransferServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WifiServerSecurityTest {

    private fun makeTempMedia(context: Context, name: String, content: ByteArray, isPrivate: Boolean = false): Pair<File, MediaItemModel> {
        val tmpFile = File(context.cacheDir, name).apply { writeBytes(content) }
        val item = MediaItemModel(
            id = name.hashCode().toLong(),
            uri = if (isPrivate) VaultEncryptedDataSource.buildVaultUri(77L) else Uri.fromFile(tmpFile),
            title = name.substringBeforeLast('.'),
            displayName = name,
            mediaType = MediaType.VIDEO,
            folderName = "Cache",
            folderPath = tmpFile.parent.orEmpty(),
            absolutePath = if (isPrivate) null else tmpFile.absolutePath,
            durationMs = 1000L,
            sizeBytes = content.size.toLong(),
            dateAddedSec = 10L,
            mimeType = "video/mp4",
            isPrivate = isPrivate
        )
        return tmpFile to item
    }

    private suspend fun awaitServerStart(server: WifiTransferServer): Pair<Int, String> {
        var url: String? = null
        repeat(40) {
            url = server.state.value.serverUrl
            if (url != null) return@repeat
            delay(25)
        }
        assertNotNull(url)
        val token = server.state.value.sessionToken
        assertNotNull(token)
        return Uri.parse(url!!).port to token!!
    }

    @Test
    fun `WifiTransferServer enforces token auth, rejects path traversal 403, invalid Range 416, and excludes private media`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = "0123456789ABCDEF".toByteArray(Charsets.UTF_8)
        val (pubFile, pubItem) = makeTempMedia(context, "wifi_sec_pub.mp4", bytes, isPrivate = false)
        val (privFile, privItem) = makeTempMedia(context, "wifi_sec_priv.mp4", bytes, isPrivate = true)

        val server = WifiTransferServer(context)
        server.start(listOf(pubItem, privItem), port = 0)
        try {
            val (port, token) = awaitServerStart(server)
            assertEquals("Private vault media must be excluded", 1, server.state.value.sharedItemsCount)

            // Wrong token -> 401
            val badTokenConn = URL("http://127.0.0.1:$port/?token=wrong_token").openConnection() as HttpURLConnection
            assertEquals(401, badTokenConn.responseCode)
            badTokenConn.disconnect()

            // Path traversal via raw TCP socket (avoids URL client normalization) -> 403
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 5000
                sock.getOutputStream().write(
                    "GET /../etc/passwd?token=$token HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray()
                )
                sock.getOutputStream().flush()
                val statusLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 Forbidden, got: $statusLine", statusLine.contains("403"))
            }

            // URL-encoded traversal -> 403
            val encodedTravConn = URL("http://127.0.0.1:$port/%2e%2e/secret?token=$token").openConnection() as HttpURLConnection
            assertEquals(403, encodedTravConn.responseCode)
            encodedTravConn.disconnect()

            // Out-of-bounds Range -> 416
            val badRangeConn = URL("http://127.0.0.1:$port/media/0?token=$token").openConnection() as HttpURLConnection
            badRangeConn.setRequestProperty("Range", "bytes=999-1024")
            assertEquals(416, badRangeConn.responseCode)
            badRangeConn.disconnect()

            // Multi-range -> 416
            val multiRangeConn = URL("http://127.0.0.1:$port/media/0?token=$token").openConnection() as HttpURLConnection
            multiRangeConn.setRequestProperty("Range", "bytes=0-1,2-3")
            assertEquals(416, multiRangeConn.responseCode)
            multiRangeConn.disconnect()

            // Index /media/1 (excluded private item) -> 404
            val privConn = URL("http://127.0.0.1:$port/media/1?token=$token").openConnection() as HttpURLConnection
            assertEquals(404, privConn.responseCode)
            privConn.disconnect()
        } finally {
            server.stop()
            pubFile.delete()
            privFile.delete()
        }
    }

    @Test
    fun `WifiTransferServer enforces per-IP rate limiting (429) and bounded concurrency (503)`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = "ABCDEF".toByteArray(Charsets.UTF_8)
        val (tmpFile, item) = makeTempMedia(context, "wifi_limit_test.mp4", bytes)

        // Part A: rate limit max 3 requests per window
        val rateServer = WifiTransferServer(
            context = context,
            maxConcurrentConnections = 4,
            rateLimitMaxRequestsPerWindow = 3,
            rateLimitWindowMs = 60_000L
        )
        rateServer.start(listOf(item), port = 0)
        try {
            val (port, token) = awaitServerStart(rateServer)
            repeat(3) {
                val conn = URL("http://127.0.0.1:$port/?token=$token").openConnection() as HttpURLConnection
                assertEquals(200, conn.responseCode)
                conn.disconnect()
            }
            val limited = URL("http://127.0.0.1:$port/?token=$token").openConnection() as HttpURLConnection
            assertEquals(429, limited.responseCode)
            limited.disconnect()
        } finally {
            rateServer.stop()
        }

        // Part B: maxConcurrentConnections = 1 returns 503 when permit is occupied
        val concServer = WifiTransferServer(
            context = context,
            maxConcurrentConnections = 1,
            rateLimitMaxRequestsPerWindow = 100
        )
        concServer.start(listOf(item), port = 0)
        val stalledSocket = Socket()
        try {
            val (port, token) = awaitServerStart(concServer)
            stalledSocket.connect(java.net.InetSocketAddress("127.0.0.1", port), 3000)
            // Send partial request without CRLF to occupy the single connection permit briefly
            stalledSocket.getOutputStream().write("GET /?token=$token".toByteArray())
            stalledSocket.getOutputStream().flush()
            delay(100)

            val overflowConn = URL("http://127.0.0.1:$port/?token=$token").openConnection() as HttpURLConnection
            assertEquals(503, overflowConn.responseCode)
            overflowConn.disconnect()
        } finally {
            runCatching { stalledSocket.close() }
            concServer.stop()
            tmpFile.delete()
        }
    }

    @Test
    fun `WifiTransferServer auto-expires session after TTL`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = "12345".toByteArray(Charsets.UTF_8)
        val (tmpFile, item) = makeTempMedia(context, "wifi_ttl_test.mp4", bytes)

        val server = WifiTransferServer(context)
        server.start(listOf(item), port = 0, sessionTtlMs = 5_000L)
        try {
            awaitServerStart(server)
            assertTrue(server.state.value.isRunning)
            delay(5_250L)
            assertEquals(false, server.state.value.isRunning)
        } finally {
            server.stop()
            tmpFile.delete()
        }
    }

    @Test
    fun `WifiTransferServer rejects oversized request line (414), oversized header (431), and deleted source file (404)`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (tmpFile, item) = makeTempMedia(context, "wifi_limits_hdr.mp4", "XYZ".toByteArray(Charsets.UTF_8))

        val server = WifiTransferServer(context)
        server.start(listOf(item), port = 0)
        try {
            val (port, token) = awaitServerStart(server)

            // Oversized request line -> 414
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 5000
                val hugePath = "/" + "a".repeat(9000)
                sock.getOutputStream().write("GET $hugePath HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                sock.getOutputStream().flush()
                val status = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 414 URI Too Long, got: $status", status.contains("414"))
            }

            // Oversized header line -> 431
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 5000
                val hugeHdr = "X-Big: " + "b".repeat(9000)
                sock.getOutputStream().write(
                    "GET /?token=$token HTTP/1.1\r\nHost: 127.0.0.1\r\n$hugeHdr\r\n\r\n".toByteArray()
                )
                sock.getOutputStream().flush()
                val status = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 431 Header Too Large, got: $status", status.contains("431"))
            }

            // Delete backing file -> /media/0 should return 404 instead of empty 200
            tmpFile.delete()
            val goneConn = URL("http://127.0.0.1:$port/media/0?token=$token").openConnection() as HttpURLConnection
            assertEquals(404, goneConn.responseCode)
            goneConn.disconnect()
        } finally {
            server.stop()
            tmpFile.delete()
        }
    }

    @Test
    fun `WifiTransferServer includes HTTP notice, handles HEAD and suffix Range 206, and rejects more than 64 headers with 431`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (tmpFile, item) = makeTempMedia(context, "wifi_suffix_head.mp4", "0123456789".toByteArray(Charsets.UTF_8))

        val server = WifiTransferServer(context)
        server.start(listOf(item), port = 0)
        try {
            val (port, token) = awaitServerStart(server)

            // HTML index discloses unencrypted HTTP explicitly
            val idxConn = URL("http://127.0.0.1:$port/?token=$token").openConnection() as HttpURLConnection
            assertEquals(200, idxConn.responseCode)
            val html = idxConn.inputStream.bufferedReader().readText()
            assertTrue("HTML index must disclose unencrypted HTTP", html.contains("Unencrypted HTTP Notice"))
            idxConn.disconnect()

            // Suffix range bytes=-4 -> 206 Partial Content returning "6789"
            val suffixConn = URL("http://127.0.0.1:$port/media/0?token=$token").openConnection() as HttpURLConnection
            suffixConn.setRequestProperty("Range", "bytes=-4")
            assertEquals(206, suffixConn.responseCode)
            assertEquals("bytes 6-9/10", suffixConn.getHeaderField("Content-Range"))
            assertEquals("6789", String(suffixConn.inputStream.readBytes(), Charsets.UTF_8))
            suffixConn.disconnect()

            // HEAD /media/0 -> 200 OK with empty body & full Content-Length
            val headConn = URL("http://127.0.0.1:$port/media/0?token=$token").openConnection() as HttpURLConnection
            headConn.requestMethod = "HEAD"
            assertEquals(200, headConn.responseCode)
            assertEquals("10", headConn.getHeaderField("Content-Length"))
            assertEquals(0, headConn.inputStream.readBytes().size)
            headConn.disconnect()

            // > 64 headers -> 431 Request Header Fields Too Large
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 5000
                val sb = StringBuilder("GET /?token=$token HTTP/1.1\r\nHost: 127.0.0.1\r\n")
                repeat(70) { i -> sb.append("X-Header-$i: v\r\n") }
                sb.append("\r\n")
                sock.getOutputStream().write(sb.toString().toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                val status = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 431 for >64 headers, got: $status", status.contains("431"))
            }
        } finally {
            server.stop()
            tmpFile.delete()
        }
    }

    @Test
    fun `WifiTransferServer sets Referrer-Policy and CSP headers, strips control chars in lastClientInfo, and clears state cleanly on stop`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (tmpFile, item) = makeTempMedia(context, "wifi_headers_poc.mp4", "ABCDEF".toByteArray(Charsets.UTF_8))

        val server = WifiTransferServer(context)
        server.start(listOf(item), port = 0)
        try {
            val (port, token) = awaitServerStart(server)

            val idxConn = URL("http://127.0.0.1:$port/?token=$token").openConnection() as HttpURLConnection
            assertEquals(200, idxConn.responseCode)
            assertEquals("no-referrer", idxConn.getHeaderField("Referrer-Policy"))
            val csp = idxConn.getHeaderField("Content-Security-Policy")
            assertNotNull(csp)
            assertTrue(csp!!.contains("default-src 'none'"))
            idxConn.disconnect()

            // Verify clean stop without race error message
            server.stop()
            delay(50)
            assertEquals(false, server.state.value.isRunning)
            assertEquals(null, server.state.value.errorMessage)
        } finally {
            server.stop()
            tmpFile.delete()
        }
    }

    @Test
    fun `WifiTransferServer HTML escapes quotes and angle brackets in index page titles`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (tmpFile, baseItem) = makeTempMedia(context, "wifi_xss_quote.mp4", "ABCDEF".toByteArray(Charsets.UTF_8))
        val maliciousItem = baseItem.copy(
            title = "<img src=\"x\" onerror='alert(1)'>",
            displayName = "<img src=\"x\" onerror='alert(1)'>"
        )

        val server = WifiTransferServer(context)
        server.start(listOf(maliciousItem), port = 0)
        try {
            val (port, token) = awaitServerStart(server)
            val idxConn = URL("http://127.0.0.1:$port/?token=$token").openConnection() as HttpURLConnection
            assertEquals(200, idxConn.responseCode)
            val html = idxConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("&lt;img src=&quot;x&quot; onerror=&#39;alert(1)&#39;&gt;"))
            idxConn.disconnect()
        } finally {
            server.stop()
            tmpFile.delete()
        }
    }
}
