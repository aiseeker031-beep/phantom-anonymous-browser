package com.example.engine

import android.util.Log
import com.example.data.model.ApiLogEntry
import com.example.data.model.BrowserProfile
import com.example.data.model.ProxyProtocol
import com.example.data.model.VpnNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

interface AutomationBridge {
    fun currentStatusJson(): JSONObject
    fun profilesJson(): JSONArray
    fun navigateFromApi(url: String)
    fun executeJsFromApi(script: String)
    fun currentCookiesJson(): String
    fun activeProfile(): BrowserProfile
    fun activeVpnNode(): VpnNode?
}

/**
 * Embedded loopback-only (127.0.0.1:9222) HTTP REST Automation API server with Bearer token auth
 * for Puppeteer, Playwright, Selenium, and headless stealth fetches.
 */
class LocalAutomationServer(
    private val scope: CoroutineScope,
    private val bridge: AutomationBridge
) {
    val apiToken: String = generateSessionToken()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _port = MutableStateFlow(DEFAULT_PORT)
    val port: StateFlow<Int> = _port.asStateFlow()

    private val _logs = MutableStateFlow<List<ApiLogEntry>>(emptyList())
    val logs: StateFlow<List<ApiLogEntry>> = _logs.asStateFlow()

    fun start(desiredPort: Int = DEFAULT_PORT) {
        if (_running.value) return
        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val socket = ServerSocket(desiredPort, 16, InetAddress.getByName("127.0.0.1"))
                serverSocket = socket
                _port.value = socket.localPort
                _running.value = true
                appendLog("SYS", "127.0.0.1:${socket.localPort}", 200, "Local REST API listening")

                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "LocalAutomationServer bind failed", e)
                appendLog("ERR", "/bind", 500, e.localizedMessage ?: "Failed to bind port $desiredPort")
                _running.value = false
            }
        }
    }

    fun stop() {
        _running.value = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        serverJob?.cancel()
        serverJob = null
        appendLog("SYS", "stop", 200, "Local REST API stopped")
    }

    /**
     * Runs a real headless HTTP fetch using the active profile's spoofed User-Agent,
     * Sec-CH-UA headers, Accept-Language, and configured proxy without touching WebView UI.
     */
    suspend fun runHeadlessFetch(targetUrl: String): JSONObject = withContext(Dispatchers.IO) {
        val cleanUrl = if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
            targetUrl
        } else {
            "https://$targetUrl"
        }
        val profile = bridge.activeProfile()
        val vpn = bridge.activeVpnNode()
        val headers = FingerprintScriptEngine.buildRequestHeaders(profile, vpn)

        val builder = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)

        val net = profile.networkConfig
        if (net.proxyProtocol != ProxyProtocol.DIRECT && net.proxyHost.isNotBlank() && net.proxyPort in 1..65535) {
            val proxyType = when (net.proxyProtocol) {
                ProxyProtocol.SOCKS4, ProxyProtocol.SOCKS5 -> Proxy.Type.SOCKS
                else -> Proxy.Type.HTTP
            }
            builder.proxy(Proxy(proxyType, InetSocketAddress(net.proxyHost, net.proxyPort)))
        }

        try {
            val reqBuilder = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", profile.fingerprintConfig.userAgent)
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }

            builder.build().newCall(reqBuilder.build()).execute().use { resp ->
                val bodyPreview = resp.body?.string().orEmpty().take(400)
                appendLog("POST", "/api/v1/headless/fetch", resp.code, cleanUrl)
                JSONObject().apply {
                    put("ok", resp.isSuccessful)
                    put("status", resp.code)
                    put("url", resp.request.url.toString())
                    put("spoofedUserAgent", profile.fingerprintConfig.userAgent)
                    put("contentType", resp.header("Content-Type") ?: "unknown")
                    put("preview", bodyPreview)
                }
            }
        } catch (e: Exception) {
            appendLog("POST", "/api/v1/headless/fetch", 502, e.localizedMessage ?: "error")
            JSONObject().apply {
                put("ok", false)
                put("error", e.localizedMessage ?: "Headless fetch failed")
            }
        }
    }

    private suspend fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 4000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            val headers = mutableMapOf<String, String>()
            var line = reader.readLine()
            while (!line.isNullOrEmpty()) {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
                line = reader.readLine()
            }

            val authHeader = headers["authorization"].orEmpty()
            if (authHeader != "Bearer $apiToken") {
                writeJsonResponse(sock, 401, JSONObject().put("error", "Missing or invalid Bearer token"))
                appendLog(method, path, 401, "Unauthorized")
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 32_768) ?: 0
            val bodyStr = if (contentLength > 0) {
                val buf = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val r = reader.read(buf, read, contentLength - read)
                    if (r == -1) break
                    read += r
                }
                String(buf, 0, read)
            } else ""

            when {
                method == "GET" && path == "/api/v1/status" -> {
                    writeJsonResponse(sock, 200, bridge.currentStatusJson())
                    appendLog(method, path, 200, "OK")
                }
                method == "GET" && path == "/api/v1/profiles" -> {
                    writeJsonResponse(sock, 200, JSONObject().put("profiles", bridge.profilesJson()))
                    appendLog(method, path, 200, "Profiles listed")
                }
                method == "GET" && path == "/api/v1/cookies" -> {
                    writeJsonResponse(sock, 200, JSONObject().put("cookies", bridge.currentCookiesJson()))
                    appendLog(method, path, 200, "Cookies exported")
                }
                method == "POST" && path == "/api/v1/navigate" -> {
                    val url = runCatching { JSONObject(bodyStr).optString("url", "") }.getOrDefault("")
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        bridge.navigateFromApi(url)
                        writeJsonResponse(sock, 200, JSONObject().put("navigated", url))
                        appendLog(method, path, 200, url)
                    } else {
                        writeJsonResponse(sock, 400, JSONObject().put("error", "Provide http(s) url"))
                        appendLog(method, path, 400, "Invalid URL")
                    }
                }
                method == "POST" && path == "/api/v1/execute" -> {
                    val script = runCatching { JSONObject(bodyStr).optString("script", "") }.getOrDefault("")
                    if (script.isNotBlank()) {
                        bridge.executeJsFromApi(script)
                        writeJsonResponse(sock, 200, JSONObject().put("dispatched", true))
                        appendLog(method, path, 200, "JS evaluated (${script.length} chars)")
                    } else {
                        writeJsonResponse(sock, 400, JSONObject().put("error", "Missing script"))
                        appendLog(method, path, 400, "Empty script")
                    }
                }
                method == "POST" && path == "/api/v1/headless/fetch" -> {
                    val url = runCatching { JSONObject(bodyStr).optString("url", "") }.getOrDefault("")
                    if (url.isNotBlank()) {
                        val result = runHeadlessFetch(url)
                        writeJsonResponse(sock, 200, result)
                    } else {
                        writeJsonResponse(sock, 400, JSONObject().put("error", "Missing url"))
                        appendLog(method, path, 400, "Missing url")
                    }
                }
                else -> {
                    writeJsonResponse(sock, 404, JSONObject().put("error", "Endpoint not found"))
                    appendLog(method, path, 404, "Not found")
                }
            }
        }
    }

    private fun writeJsonResponse(socket: Socket, status: Int, body: JSONObject) {
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        val payload = body.toString()
        val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
        writer.write(
            "HTTP/1.1 $status $statusText\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${payload.toByteArray(Charsets.UTF_8).size}\r\n" +
                "Connection: close\r\n\r\n" +
                payload
        )
        writer.flush()
    }

    private fun appendLog(method: String, path: String, status: Int, detail: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = ApiLogEntry(time, method, path, status, detail.take(90))
        _logs.value = (listOf(entry) + _logs.value).take(30)
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(18)
        SecureRandom().nextBytes(bytes)
        return "phm_" + bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "LocalAutomationServer"
        const val DEFAULT_PORT = 9222
    }
}
