package com.example.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.OpenableColumns
import com.example.domain.model.MediaItemModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList

object NetworkStreamValidator {
    private val ALLOWED_SCHEMES = setOf("http", "https", "rtsp")

    fun validateStreamUrl(rawUrl: String): Result<Uri> = runCatching {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { "Enter a valid media URL" }
        val uri = Uri.parse(trimmed)
        val scheme = uri.scheme?.lowercase()
            ?: throw IllegalArgumentException("URL must include protocol (https://, http://, or rtsp://)")
        require(scheme in ALLOWED_SCHEMES) {
            when (scheme) {
                "smb" -> "SMB shares are not directly supported; use an HTTP/HTTPS bridge URL"
                "rtmp", "udp", "rtp" -> "${scheme.uppercase()} streaming is not supported; use HTTPS, HLS (.m3u8), DASH (.mpd), or RTSP"
                else -> "Unsupported protocol: $scheme (supported: https, http, rtsp)"
            }
        }
        require(!uri.host.isNullOrBlank()) { "URL host cannot be empty" }
        uri
    }
}

object QrCodeGenerator {
    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

data class WifiTransferState(
    val isRunning: Boolean = false,
    val serverUrl: String? = null,
    val sharedItemsCount: Int = 0,
    val lastClientInfo: String? = null,
    val errorMessage: String? = null
)

/**
 * Lightweight offline local-Wi-Fi HTTP server for sharing selected media files across LAN
 * devices via browser or direct HTTP streaming in PD Player (no internet or cloud required).
 */
class WifiTransferServer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val sharedItems = CopyOnWriteArrayList<MediaItemModel>()

    private val _state = MutableStateFlow(WifiTransferState())
    val state: StateFlow<WifiTransferState> = _state.asStateFlow()

    fun setSharedItems(items: List<MediaItemModel>) {
        sharedItems.clear()
        sharedItems.addAll(items.filter { !it.isPrivate && !it.isNetworkStream })
        _state.value = _state.value.copy(sharedItemsCount = sharedItems.size)
    }

    fun start(itemsToShare: List<MediaItemModel>, port: Int = 8787) {
        setSharedItems(itemsToShare)
        if (_state.value.isRunning) return

        acceptJob = scope.launch {
            try {
                val ss = ServerSocket(port)
                serverSocket = ss
                val ip = resolveLocalWifiIp(context) ?: "127.0.0.1"
                val url = "http://$ip:${ss.localPort}"
                _state.value = _state.value.copy(
                    isRunning = true,
                    serverUrl = url,
                    errorMessage = null
                )

                while (isActive && !ss.isClosed) {
                    val client = ss.accept()
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                if (_state.value.isRunning) {
                    _state.value = _state.value.copy(
                        isRunning = false,
                        errorMessage = e.message ?: "Wi-Fi server stopped"
                    )
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(isRunning = false, serverUrl = null)
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 15_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1]

            // Read headers (bounded to prevent header flooding)
            var rangeHeader: String? = null
            var headerCount = 0
            while (headerCount < 64) {
                val header = readLine(input) ?: break
                if (header.isEmpty()) break
                headerCount++
                if (header.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = header.substringAfter(":").trim()
                }
            }

            _state.value = _state.value.copy(
                lastClientInfo = "${client.inetAddress.hostAddress} requested $rawPath"
            )

            if (method != "GET" && method != "HEAD") {
                writeTextResponse(output, 405, "Method Not Allowed", "text/plain", "Only GET/HEAD supported")
                return
            }

            val path = rawPath.substringBefore("?")
            when {
                path == "/" || path == "/index.html" -> {
                    val html = buildIndexHtml()
                    writeTextResponse(output, 200, "OK", "text/html; charset=utf-8", html)
                }
                path.startsWith("/media/") -> {
                    val indexStr = path.removePrefix("/media/").substringBefore("/")
                    val index = indexStr.toIntOrNull()
                    val item = index?.let { sharedItems.getOrNull(it) }
                    if (item == null) {
                        writeTextResponse(output, 404, "Not Found", "text/plain", "Media item not found")
                    } else {
                        serveMediaStream(output, item, rangeHeader, sendBody = (method == "GET"))
                    }
                }
                else -> {
                    writeTextResponse(output, 404, "Not Found", "text/plain", "Not Found")
                }
            }
        }
    }

    private fun serveMediaStream(
        output: OutputStream,
        item: MediaItemModel,
        rangeHeader: String?,
        sendBody: Boolean
    ) {
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(item.uri, "r") }.getOrNull()
        val totalSize = afd?.length?.takeIf { it > 0 } ?: item.sizeBytes
        afd?.close()

        val safeMime = item.mimeType
            .replace("\r", "")
            .replace("\n", "")
            .ifBlank { "application/octet-stream" }
        val encodedName = URLEncoder.encode(item.displayName, "UTF-8").replace("+", "%20")

        var start = 0L
        var end = if (totalSize > 0) totalSize - 1 else -1L
        var isPartial = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && totalSize > 0) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").trim()
            val dashParts = rangeSpec.split("-")
            val reqStart = dashParts.getOrNull(0)?.toLongOrNull()
            val reqEnd = dashParts.getOrNull(1)?.toLongOrNull()
            if (reqStart != null) {
                start = reqStart.coerceIn(0, totalSize - 1)
                end = (reqEnd ?: (totalSize - 1)).coerceIn(start, totalSize - 1)
                isPartial = true
            }
        }

        val contentLength = if (end >= start && totalSize > 0) (end - start + 1) else -1L
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"

        val headers = StringBuilder().apply {
            append(statusLine)
            append("Content-Type: $safeMime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Disposition: inline; filename*=UTF-8''$encodedName\r\n")
            if (contentLength >= 0) append("Content-Length: $contentLength\r\n")
            if (isPartial && totalSize > 0) append("Content-Range: bytes $start-$end/$totalSize\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toString().toByteArray(Charsets.UTF_8))

        if (!sendBody) {
            output.flush()
            return
        }

        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            if (start > 0) {
                skipFully(stream, start)
            }
            val buf = ByteArray(64 * 1024)
            var remaining = if (contentLength >= 0) contentLength else Long.MAX_VALUE
            while (remaining > 0) {
                val maxRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = stream.read(buf, 0, maxRead)
                if (read <= 0) break
                output.write(buf, 0, read)
                if (contentLength >= 0) remaining -= read
            }
            output.flush()
        }
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val skipBuf = ByteArray(16 * 1024)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val read = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                remaining -= read
            }
        }
    }

    private fun buildIndexHtml(): String {
        val rows = sharedItems.mapIndexed { idx, item ->
            val safeTitle = item.displayName
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
            val sizeMb = "%.1f MB".format(item.sizeBytes / (1024.0 * 1024.0))
            "<li><a href=\"/media/$idx\">$safeTitle</a> <span>($sizeMb)</span></li>"
        }.joinToString("\n")

        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1" />
              <title>PD Player Wi-Fi Transfer</title>
              <style>
                body { font-family: system-ui, sans-serif; background: #090B10; color: #F1F5F9; padding: 24px; }
                h1 { color: #00E5FF; margin-bottom: 8px; }
                p { color: #94A3B8; }
                ul { list-style: none; padding: 0; }
                li { background: #121621; margin: 10px 0; padding: 14px; border-radius: 12px; display: flex; justify-content: space-between; }
                a { color: #00E5FF; text-decoration: none; font-weight: 600; word-break: break-all; }
                span { color: #94A3B8; margin-left: 12px; white-space: nowrap; }
              </style>
            </head>
            <body>
              <h1>PD Player • Local Wi-Fi Transfer</h1>
              <p>Select any media file below to stream or download over your local network.</p>
              <ul>$rows</ul>
            </body>
            </html>
        """.trimIndent()
    }

    private fun writeTextResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "X-Frame-Options: DENY\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun readLine(input: InputStream, maxBytes: Int = 8192): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (out.size() < maxBytes) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString("UTF-8")
            if (b == '\n'.code) {
                val str = out.toString("UTF-8")
                return if (prev == '\r'.code && str.isNotEmpty()) str.dropLast(1) else str
            }
            out.write(b)
            prev = b
        }
        return out.toString("UTF-8")
    }

    companion object {
        fun resolveLocalWifiIp(context: Context): String? {
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            return addr.hostAddress
                        }
                    }
                }
            }
            return runCatching {
                @Suppress("DEPRECATION")
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val ipInt = wm?.connectionInfo?.ipAddress ?: 0
                if (ipInt != 0) {
                    "%d.%d.%d.%d".format(
                        ipInt and 0xff,
                        (ipInt shr 8) and 0xff,
                        (ipInt shr 16) and 0xff,
                        (ipInt shr 24) and 0xff
                    )
                } else null
            }.getOrNull()
        }
    }
}
