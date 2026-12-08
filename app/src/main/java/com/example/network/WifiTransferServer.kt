package com.example.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.wifi.WifiManager
import com.example.domain.model.MediaItemModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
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
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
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
    val baseUrl: String? = null,
    val serverUrl: String? = null,
    val sessionToken: String? = null,
    val expiresAtMs: Long = 0L,
    val sharedItemsCount: Int = 0,
    val lastClientInfo: String? = null,
    val errorMessage: String? = null
)

/**
 * Hardened offline local-Wi-Fi HTTP server for sharing explicitly selected non-private media files
 * across LAN devices. Requires per-session CSPRNG token authentication, enforces bounded concurrency
 * and per-IP rate limiting, strictly validates Range requests (416) and path normalization (403),
 * and auto-expires after its configured TTL.
 */
class WifiTransferServer(
    private val context: Context,
    private val maxConcurrentConnections: Int = DEFAULT_MAX_CONCURRENT_CONNECTIONS,
    private val rateLimitMaxRequestsPerWindow: Int = DEFAULT_RATE_LIMIT_REQUESTS,
    private val rateLimitWindowMs: Long = DEFAULT_RATE_LIMIT_WINDOW_MS
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var expiryJob: Job? = null
    private val sharedItems = CopyOnWriteArrayList<MediaItemModel>()
    private val connectionPermits = Semaphore(maxConcurrentConnections.coerceIn(1, 32))
    private val ipRequestWindows = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val secureRandom = SecureRandom()

    @Volatile
    private var activeSessionToken: String? = null

    @Volatile
    private var sessionExpiresAtMs: Long = 0L

    private val _state = MutableStateFlow(WifiTransferState())
    val state: StateFlow<WifiTransferState> = _state.asStateFlow()

    fun setSharedItems(items: List<MediaItemModel>) {
        sharedItems.clear()
        sharedItems.addAll(
            items.filter { !it.isPrivate && !it.isNetworkStream && it.uri.scheme != "pdvault" }
        )
        _state.value = _state.value.copy(sharedItemsCount = sharedItems.size)
    }

    fun start(
        itemsToShare: List<MediaItemModel>,
        port: Int = 0,
        sessionTtlMs: Long = DEFAULT_SESSION_TTL_MS
    ) {
        if (port != 0 && port !in 1024..65535) {
            _state.value = _state.value.copy(errorMessage = "Port must be 0 (auto) or between 1024 and 65535")
            return
        }
        if (_state.value.isRunning) {
            stop()
        }
        setSharedItems(itemsToShare)
        ipRequestWindows.clear()

        val token = generateSessionToken()
        activeSessionToken = token
        val clampedTtl = sessionTtlMs.coerceIn(5_000L, MAX_SESSION_TTL_MS)
        val expiresAt = System.currentTimeMillis() + clampedTtl
        sessionExpiresAtMs = expiresAt

        acceptJob = scope.launch {
            try {
                val ss = ServerSocket(port)
                serverSocket = ss
                val ip = resolveLocalWifiIp(context) ?: "127.0.0.1"
                val base = "http://$ip:${ss.localPort}"
                val tokenizedUrl = "$base/?token=$token"
                _state.value = _state.value.copy(
                    isRunning = true,
                    baseUrl = base,
                    serverUrl = tokenizedUrl,
                    sessionToken = token,
                    expiresAtMs = expiresAt,
                    errorMessage = null
                )

                scheduleAutoExpiration(clampedTtl)

                while (isActive && !ss.isClosed) {
                    val client = ss.accept()
                    if (System.currentTimeMillis() >= sessionExpiresAtMs) {
                        runCatching {
                            client.getOutputStream().let { out ->
                                writeTextResponse(out, 410, "Gone", "text/plain", "Wi-Fi transfer session expired")
                            }
                            client.close()
                        }
                        stop("Wi-Fi transfer session expired")
                        break
                    }
                    if (!connectionPermits.tryAcquire()) {
                        runCatching {
                            client.getOutputStream().let { out ->
                                writeTextResponse(out, 503, "Service Unavailable", "text/plain", "Too many concurrent connections")
                            }
                            client.close()
                        }
                        continue
                    }
                    launch {
                        try {
                            handleClient(client)
                        } finally {
                            connectionPermits.release()
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive && _state.value.isRunning) {
                    _state.value = _state.value.copy(
                        isRunning = false,
                        baseUrl = null,
                        serverUrl = null,
                        sessionToken = null,
                        expiresAtMs = 0L,
                        errorMessage = e.message ?: "Wi-Fi server stopped"
                    )
                }
            }
        }
    }

    private fun scheduleAutoExpiration(ttlMs: Long) {
        expiryJob?.cancel()
        expiryJob = scope.launch {
            delay(ttlMs)
            if (_state.value.isRunning) {
                stop("Session auto-expired after ${ttlMs / 60_000L}m")
            }
        }
    }

    fun stop(reason: String? = null) {
        activeSessionToken = null
        sessionExpiresAtMs = 0L
        _state.value = _state.value.copy(
            isRunning = false,
            baseUrl = null,
            serverUrl = null,
            sessionToken = null,
            expiresAtMs = 0L,
            errorMessage = reason
        )
        expiryJob?.cancel()
        expiryJob = null
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        ipRequestWindows.clear()
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.use { client ->
            client.soTimeout = 15_000
            val remoteIp = client.inetAddress?.hostAddress ?: "unknown"
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            if (!allowRequestForIp(remoteIp)) {
                writeTextResponse(output, 429, "Too Many Requests", "text/plain", "Rate limit exceeded; try again shortly")
                return
            }

            if (System.currentTimeMillis() >= sessionExpiresAtMs) {
                writeTextResponse(output, 410, "Gone", "text/plain", "Wi-Fi transfer session expired")
                return
            }

            val requestLineResult = readLineChecked(input, MAX_LINE_BYTES)
            if (requestLineResult is LineReadResult.TooLong) {
                writeTextResponse(output, 414, "URI Too Long", "text/plain", "Request line exceeds limit")
                return
            }
            val requestLine = (requestLineResult as? LineReadResult.Line)?.value ?: return
            val parts = requestLine.split(" ")
            if (parts.size != 3 || !parts[2].startsWith("HTTP/", ignoreCase = true)) {
                writeTextResponse(output, 400, "Bad Request", "text/plain", "Malformed HTTP request line")
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            // Bounded header read to guard against header-flooding DoS
            var rangeHeader: String? = null
            var authHeader: String? = null
            var headerCount = 0
            while (headerCount < MAX_HEADERS) {
                when (val headerRes = readLineChecked(input, MAX_LINE_BYTES)) {
                    is LineReadResult.TooLong -> {
                        writeTextResponse(output, 431, "Request Header Fields Too Large", "text/plain", "Header line exceeds limit")
                        return
                    }
                    is LineReadResult.Eof -> break
                    is LineReadResult.Line -> {
                        val header = headerRes.value
                        if (header.isEmpty()) break
                        headerCount++
                        val colon = header.indexOf(':')
                        if (colon > 0) {
                            val name = header.substring(0, colon).trim()
                            val value = header.substring(colon + 1).trim()
                            when {
                                name.equals("Range", ignoreCase = true) -> rangeHeader = value
                                name.equals("Authorization", ignoreCase = true) -> authHeader = value
                            }
                        }
                    }
                }
            }
            if (headerCount >= MAX_HEADERS) {
                writeTextResponse(output, 431, "Request Header Fields Too Large", "text/plain", "Too many headers")
                return
            }

            val rawPath = rawTarget.substringBefore("?")
            val rawQuery = rawTarget.substringAfter("?", "")
            if (!isAuthorized(authHeader, rawQuery)) {
                writeTextResponse(
                    output = output,
                    code = 401,
                    reason = "Unauthorized",
                    contentType = "text/plain",
                    body = "Valid session token required via ?token= or Authorization: Bearer <token>"
                )
                return
            }

            if (!isSafePath(rawPath)) {
                writeTextResponse(output, 403, "Forbidden", "text/plain", "Forbidden path")
                return
            }

            val safeLogPath = rawPath.replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
            _state.value = _state.value.copy(
                lastClientInfo = "$remoteIp connected ($method $safeLogPath)"
            )

            if (method != "GET" && method != "HEAD") {
                writeTextResponse(output, 405, "Method Not Allowed", "text/plain", "Only GET/HEAD supported")
                return
            }

            when {
                rawPath == "/" || rawPath == "/index.html" -> {
                    val html = buildIndexHtml(activeSessionToken.orEmpty())
                    writeTextResponse(
                        output = output,
                        code = 200,
                        reason = "OK",
                        contentType = "text/html; charset=utf-8",
                        body = html,
                        sendBody = (method == "GET")
                    )
                }
                rawPath.startsWith("/media/") -> {
                    val indexStr = rawPath.removePrefix("/media/").substringBefore("/")
                    val index = indexStr.toIntOrNull()
                    val item = index?.let { sharedItems.getOrNull(it) }
                    if (item == null || item.isPrivate || item.uri.scheme == "pdvault") {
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
        } catch (_: java.io.IOException) {
            // Peer closed connection early
        }
    }

    private fun isAuthorized(authHeader: String?, rawQuery: String): Boolean {
        val expected = activeSessionToken ?: return false
        if (System.currentTimeMillis() >= sessionExpiresAtMs) return false

        val bearerToken = authHeader
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substring(7)
            ?.trim()
        val queryToken = parseQueryParam(rawQuery, "token")
        val provided = bearerToken ?: queryToken ?: return false

        return MessageDigest.isEqual(
            provided.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
    }

    private fun parseQueryParam(rawQuery: String, key: String): String? {
        if (rawQuery.isBlank()) return null
        return rawQuery.split("&")
            .firstNotNullOfOrNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = pair.substring(0, idx)
                    if (k == key) runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
                    else null
                }
            }
    }

    private fun isSafePath(rawPath: String): Boolean {
        if (rawPath.contains('\u0000') || rawPath.contains('\\')) return false
        val decoded = runCatching { URLDecoder.decode(rawPath, "UTF-8") }.getOrNull() ?: return false
        if (!decoded.startsWith("/")) return false
        if (decoded.contains('\\') || decoded.contains("..")) return false
        return decoded == "/" || decoded == "/index.html" ||
            Regex("""^/media/\d+$""").matches(decoded)
    }

    private fun allowRequestForIp(ip: String): Boolean {
        val now = System.currentTimeMillis()
        if (ipRequestWindows.size >= MAX_TRACKED_IPS && !ipRequestWindows.containsKey(ip)) {
            val iterator = ipRequestWindows.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val queue = entry.value
                val isExpired = synchronized(queue) {
                    queue.isEmpty() || (now - queue.last() > rateLimitWindowMs)
                }
                if (isExpired) {
                    iterator.remove()
                }
            }
            if (ipRequestWindows.size >= MAX_TRACKED_IPS) {
                ipRequestWindows.clear()
            }
        }
        val queue = ipRequestWindows.computeIfAbsent(ip) { ArrayDeque() }
        synchronized(queue) {
            while (queue.isNotEmpty() && now - queue.first() > rateLimitWindowMs) {
                queue.removeFirst()
            }
            if (queue.size >= rateLimitMaxRequestsPerWindow) {
                return false
            }
            queue.addLast(now)
            return true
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

        if (rangeHeader != null) {
            if (!rangeHeader.startsWith("bytes=") || totalSize <= 0L) {
                writeRangeNotSatisfiable(output, totalSize)
                return
            }
            val rangeSpec = rangeHeader.removePrefix("bytes=").trim()
            if (rangeSpec.contains(",") || !rangeSpec.contains("-")) {
                writeRangeNotSatisfiable(output, totalSize)
                return
            }
            val dashParts = rangeSpec.split("-", limit = 2)
            val startStr = dashParts[0].trim()
            val endStr = dashParts[1].trim()

            if (startStr.isEmpty()) {
                // Suffix-byte-range-spec: bytes=-500
                val suffixLen = endStr.toLongOrNull()
                if (suffixLen == null || suffixLen <= 0L) {
                    writeRangeNotSatisfiable(output, totalSize)
                    return
                }
                start = (totalSize - suffixLen).coerceAtLeast(0L)
                end = totalSize - 1L
                isPartial = true
            } else {
                val reqStart = startStr.toLongOrNull()
                val reqEnd = if (endStr.isEmpty()) totalSize - 1L else endStr.toLongOrNull()
                if (reqStart == null || reqEnd == null || reqStart < 0L || reqStart >= totalSize || reqEnd < reqStart) {
                    writeRangeNotSatisfiable(output, totalSize)
                    return
                }
                start = reqStart
                end = minOf(reqEnd, totalSize - 1L)
                isPartial = true
            }
        }

        val openStream = if (sendBody) {
            runCatching { context.contentResolver.openInputStream(item.uri) }.getOrNull()
        } else null
        if (sendBody && openStream == null) {
            writeTextResponse(output, 404, "Not Found", "text/plain", "Media stream could not be opened")
            return
        }

        val contentLength = if (end >= start && totalSize > 0) (end - start + 1) else -1L
        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"

        val headers = StringBuilder().apply {
            append(statusLine)
            append("Content-Type: $safeMime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Disposition: inline; filename*=UTF-8''$encodedName\r\n")
            if (contentLength >= 0) append("Content-Length: $contentLength\r\n")
            if (isPartial && totalSize > 0) append("Content-Range: bytes $start-$end/$totalSize\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toString().toByteArray(Charsets.UTF_8))

        if (!sendBody || openStream == null) {
            openStream?.close()
            output.flush()
            return
        }

        openStream.use { stream ->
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

    private fun writeRangeNotSatisfiable(output: OutputStream, totalSize: Long) {
        val rangeVal = if (totalSize > 0L) "bytes */$totalSize" else "bytes */*"
        val body = "Requested range not satisfiable".toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
            "Content-Type: text/plain\r\n" +
            "Content-Range: $rangeVal\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(body)
        output.flush()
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

    private fun buildIndexHtml(token: String): String {
        val encToken = URLEncoder.encode(token, "UTF-8")
        val rows = sharedItems.mapIndexed { idx, item ->
            val safeTitle = item.displayName
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;")
            val sizeMb = "%.1f MB".format(item.sizeBytes / (1024.0 * 1024.0))
            "<li><a href=\"/media/$idx?token=$encToken\">$safeTitle</a> <span>($sizeMb)</span></li>"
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
                .notice { background: #1B2132; border-left: 4px solid #FFB703; padding: 10px 14px; border-radius: 8px; color: #F1F5F9; margin: 12px 0; font-size: 0.9em; }
              </style>
            </head>
            <body>
              <h1>PD Player • Local Wi-Fi Transfer</h1>
              <p>Session token verified. Select any shared media file below to stream or download over your local Wi-Fi.</p>
              <div class="notice"><strong>Unencrypted HTTP Notice:</strong> The session token authenticates access on your LAN, but media traffic is transmitted over unencrypted HTTP without TLS encryption. Use only on trusted local networks.</div>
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
        body: String,
        sendBody: Boolean = true
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "X-Frame-Options: DENY\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        if (sendBody) {
            output.write(bytes)
        }
        output.flush()
    }

    private sealed interface LineReadResult {
        data class Line(val value: String) : LineReadResult
        data object TooLong : LineReadResult
        data object Eof : LineReadResult
    }

    private fun readLineChecked(input: InputStream, maxBytes: Int = MAX_LINE_BYTES): LineReadResult {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (out.size() < maxBytes) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) LineReadResult.Eof else LineReadResult.Line(out.toString("UTF-8"))
            }
            if (b == '\n'.code) {
                val str = out.toString("UTF-8")
                val cleaned = if (prev == '\r'.code && str.isNotEmpty()) str.dropLast(1) else str
                return LineReadResult.Line(cleaned)
            }
            out.write(b)
            prev = b
        }
        return LineReadResult.TooLong
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT_CONNECTIONS = 8
        const val DEFAULT_RATE_LIMIT_REQUESTS = 120
        const val DEFAULT_RATE_LIMIT_WINDOW_MS = 60_000L
        const val DEFAULT_SESSION_TTL_MS = 15 * 60 * 1000L
        const val MAX_SESSION_TTL_MS = 60 * 60 * 1000L
        private const val MAX_HEADERS = 64
        private const val MAX_LINE_BYTES = 8192
        private const val MAX_TRACKED_IPS = 1024

        fun resolveLocalWifiIp(context: Context): String? {
            var fallbackSiteLocal: String? = null
            var fallbackAnyIpv4: String? = null
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val name = iface.name?.lowercase().orEmpty()
                    val isWifiOrAp = name.startsWith("wlan") || name.startsWith("ap") ||
                        name.startsWith("swlan") || name.startsWith("wifi")
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (isWifiOrAp && addr.isSiteLocalAddress) {
                                return host
                            }
                            if (addr.isSiteLocalAddress && fallbackSiteLocal == null) {
                                fallbackSiteLocal = host
                            } else if (fallbackAnyIpv4 == null) {
                                fallbackAnyIpv4 = host
                            }
                        }
                    }
                }
            }
            val wifiManagerIp = runCatching {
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

            return wifiManagerIp ?: fallbackSiteLocal ?: fallbackAnyIpv4
        }
    }
}
