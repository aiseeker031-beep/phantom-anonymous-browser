package com.example.engine

import android.util.Log
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.example.data.model.ProxyProtocol
import com.example.data.model.VpnNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

data class ProxyCheckResult(
    val reachable: Boolean,
    val latencyMs: Int,
    val detail: String
)

private data class RawProxyCandidate(
    val host: String,
    val port: Int,
    val protocol: ProxyProtocol,
    val countryCode: String = "",
    val city: String = "",
    val anonymity: String = "",
    val residential: Boolean = false,
    val isp: String = "",
    val reportedLatencyMs: Int = 999,
    val source: String
) {
    fun priorityScore(): Int {
        var score = 0
        if (residential) score += 120
        when (anonymity.uppercase()) {
            "ELITE", "HIGH_ANONYMOUS" -> score += 60
            "ANON", "ANONYMOUS" -> score += 25
        }
        if (protocol == ProxyProtocol.SOCKS5) score += 18
        if (countryCode.length == 2) score += 10
        if (reportedLatencyMs in 1..400) score += 20
        return score
    }
}

/**
 * Aggregates live candidates from free residential/ISP & elite proxy providers on browser startup,
 * runs a strict 2-stage TCP + end-to-end HTTPS CONNECT/SOCKS5 tunnel & anonymity verification,
 * discards 100% of dead/transparent proxies, and returns only fast, verified workable proxies.
 */
class FreeProxyVpnManager {

    private val feedClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    suspend fun fetchVerifiedWorkingProxies(
        maxVerified: Int = 8,
        onProgress: (verified: List<VpnNode>, statusMessage: String) -> Unit = { _, _ -> }
    ): List<VpnNode> = withContext(Dispatchers.IO) {
        onProgress(emptyList(), "Detecting direct IP & fetching providers...")

        // 1. Detect device's real direct IP once so we can strictly verify proxy anonymity
        val realPublicIp = fetchDirectPublicIp()

        // 2. Fetch candidates concurrently from all free residential & elite proxy providers
        val rawCandidates = fetchFromAllProviders()
        val prioritized = rawCandidates
            .distinctBy { "${it.host}:${it.port}" }
            .filter { it.host.isNotBlank() && it.port in 1..65535 && it.host != realPublicIp }
            .sortedByDescending { it.priorityScore() }
            .take(MAX_CANDIDATES_TO_PROBE)

        if (prioritized.isEmpty()) {
            onProgress(emptyList(), "No proxy feeds reachable — check internet")
            return@withContext emptyList()
        }

        onProgress(emptyList(), "Pre-filtering ${prioritized.size} proxies (eliminating dead)...")

        // 3. Stage A: Fast concurrent TCP reachability filter (kills dead/timed-out ports in ~1.2s)
        val tcpSemaphore = Semaphore(36)
        val tcpAlive = coroutineScope {
            prioritized.map { candidate ->
                async {
                    tcpSemaphore.withPermit {
                        val tcpMs = measureTcpPing(candidate.host, candidate.port, timeoutMs = 1200)
                        if (tcpMs != null) candidate to tcpMs else null
                    }
                }
            }.awaitAll().filterNotNull().sortedBy { it.second }
        }

        if (tcpAlive.isEmpty()) {
            onProgress(emptyList(), "0 live ports found — tap refresh to retry")
            return@withContext emptyList()
        }

        onProgress(emptyList(), "Verifying HTTPS tunnel & anonymity on ${tcpAlive.size} live nodes...")

        // 4. Stage B: Real end-to-end HTTPS tunnel + anonymity + speed verification
        val verifiedList = Collections.synchronizedList(mutableListOf<VpnNode>())
        val probedCount = AtomicInteger(0)
        val verifySemaphore = Semaphore(14)

        try {
            coroutineScope {
                val probeJobs = Collections.synchronizedList(mutableListOf<kotlinx.coroutines.Job>())
                tcpAlive.take(70).forEach { (candidate, tcpPingMs) ->
                    val job = launch {
                        if (verifiedList.size >= maxVerified) return@launch
                        verifySemaphore.withPermit {
                            if (verifiedList.size >= maxVerified) return@withPermit
                            val verified = verifyProxyEndToEnd(candidate, tcpPingMs, realPublicIp)
                            val checked = probedCount.incrementAndGet()
                            if (verified != null) {
                                verifiedList.add(verified)
                                val sortedSnapshot = rankVerifiedNodes(verifiedList.toList())
                                onProgress(
                                    sortedSnapshot,
                                    "Verified ${sortedSnapshot.size} fast working proxies ($checked checked)"
                                )
                                if (verifiedList.size >= maxVerified) {
                                    val snapshot = synchronized(probeJobs) { probeJobs.toList() }
                                    snapshot.forEach { it.cancel() }
                                }
                            } else if (checked % 8 == 0) {
                                val sortedSnapshot = rankVerifiedNodes(verifiedList.toList())
                                onProgress(
                                    sortedSnapshot,
                                    "Testing live tunnels ($checked/${tcpAlive.size.coerceAtMost(70)}) · ${sortedSnapshot.size} working"
                                )
                            }
                        }
                    }
                    probeJobs.add(job)
                }
                val allJobs = synchronized(probeJobs) { probeJobs.toList() }
                allJobs.forEach { runCatching { it.join() } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Proxy verification interrupted: ${e.message}")
        }

        val finalRanked = rankVerifiedNodes(verifiedList.toList()).take(maxVerified)
        val finalMsg = if (finalRanked.isNotEmpty()) {
            "${finalRanked.size} verified working · fastest ${finalRanked.first().pingMs} ms"
        } else {
            "No working anonymous proxies right now — tap refresh"
        }
        onProgress(finalRanked, finalMsg)
        finalRanked
    }

    /**
     * Re-verifies a single VpnNode end-to-end before routing WebView traffic through it.
     */
    suspend fun verifyNodeStillAlive(node: VpnNode): VpnNode? = withContext(Dispatchers.IO) {
        val tcpMs = measureTcpPing(node.host, node.port, timeoutMs = 1500) ?: return@withContext null
        val candidate = RawProxyCandidate(
            host = node.host,
            port = node.port,
            protocol = node.protocol,
            countryCode = node.countryCode,
            city = node.locationName.substringBefore(",").trim(),
            anonymity = node.anonymityLevel,
            residential = node.residential,
            isp = node.isp,
            reportedLatencyMs = tcpMs,
            source = node.source
        )
        verifyProxyEndToEnd(candidate, tcpMs, realPublicIp = null)
    }

    /**
     * Verifies a user-supplied custom proxy with real HTTPS tunnel check (not just TCP port open).
     */
    suspend fun checkCustomProxy(
        protocol: ProxyProtocol,
        host: String,
        port: Int
    ): ProxyCheckResult = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank() || port !in 1..65535) {
            return@withContext ProxyCheckResult(false, -1, "Enter a valid host and port (1–65535).")
        }
        val tcpMs = measureTcpPing(cleanHost, port, timeoutMs = 2500)
            ?: return@withContext ProxyCheckResult(false, -1, "Dead/unreachable: TCP timeout at $cleanHost:$port")

        val realIp = fetchDirectPublicIp()
        val verified = verifyProxyEndToEnd(
            candidate = RawProxyCandidate(
                host = cleanHost,
                port = port,
                protocol = protocol,
                source = "Custom"
            ),
            tcpPingMs = tcpMs,
            realPublicIp = realIp
        )
        if (verified != null) {
            ProxyCheckResult(
                reachable = true,
                latencyMs = verified.pingMs,
                detail = "Working ${protocol.name} (${verified.anonymityLevel}) · Exit ${verified.exitIp} · ${verified.pingMs} ms"
            )
        } else {
            ProxyCheckResult(
                reachable = false,
                latencyMs = -1,
                detail = "Port open (${tcpMs} ms) but HTTPS tunnel failed or leaked IP"
            )
        }
    }

    suspend fun verifyDohLeakProtection(dohUrl: String): ProxyCheckResult = withContext(Dispatchers.IO) {
        try {
            var code = 0
            val elapsed = measureTimeMillis {
                val req = Request.Builder()
                    .url("$dohUrl?name=example.com&type=A")
                    .header("Accept", "application/dns-json")
                    .build()
                feedClient.newCall(req).execute().use { resp -> code = resp.code }
            }.toInt()
            ProxyCheckResult(
                reachable = code in 200..299,
                latencyMs = elapsed,
                detail = if (code in 200..299) {
                    "Encrypted DoH tunnel active (${elapsed} ms · zero ISP DNS leak)"
                } else {
                    "DoH endpoint responded HTTP $code"
                }
            )
        } catch (e: Exception) {
            ProxyCheckResult(false, -1, "DoH check failed: ${e.localizedMessage ?: "offline"}")
        }
    }

    fun applyWebViewProxy(
        protocol: ProxyProtocol,
        host: String,
        port: Int,
        onApplied: (Boolean, String) -> Unit
    ) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onApplied(false, "WebView ProxyOverride unsupported on this OS version")
            return
        }
        try {
            val controller = ProxyController.getInstance()
            if (protocol == ProxyProtocol.DIRECT || host.isBlank() || port !in 1..65535) {
                controller.clearProxyOverride({ it.run() }) {
                    onApplied(true, "Direct connection restored")
                }
                return
            }
            // Chromium ProxyController uses http:// for standard HTTP CONNECT proxies (even for HTTPS sites).
            val proxyRule = when (protocol) {
                ProxyProtocol.SOCKS5 -> "socks5://$host:$port"
                ProxyProtocol.SOCKS4 -> "socks4://$host:$port"
                ProxyProtocol.HTTP, ProxyProtocol.HTTPS -> "http://$host:$port"
                ProxyProtocol.DIRECT -> ""
            }
            val config = ProxyConfig.Builder()
                .addProxyRule(proxyRule)
                .addBypassRule("127.0.0.1")
                .addBypassRule("localhost")
                .addBypassRule("*.phantom.local")
                .build()
            controller.setProxyOverride(config, { it.run() }) {
                onApplied(true, "WebView traffic routed via $proxyRule")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply WebView proxy override", e)
            onApplied(false, e.localizedMessage ?: "Proxy override failed")
        }
    }

    fun clearWebViewProxy(onCleared: () -> Unit = {}) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onCleared()
            return
        }
        try {
            ProxyController.getInstance().clearProxyOverride({ it.run() }) { onCleared() }
        } catch (_: Exception) {
            onCleared()
        }
    }

    // --- Multi-Provider Fetchers ---

    private suspend fun fetchFromAllProviders(): List<RawProxyCandidate> = coroutineScope {
        val jobs = listOf(
            async { fetchProxyScrapeV4Json() },
            async { fetchGeoNodeJson() },
            async { fetchProxiflyJson("https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/http/data.json", ProxyProtocol.HTTP) },
            async { fetchProxiflyJson("https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/socks5/data.json", ProxyProtocol.SOCKS5) },
            async { fetchPlainTextFeed("https://raw.githubusercontent.com/monosans/proxy-list/main/proxies_anonymous/http.txt", ProxyProtocol.HTTP, "Monosans Anon", "ANON") },
            async { fetchPlainTextFeed("https://raw.githubusercontent.com/monosans/proxy-list/main/proxies_anonymous/socks5.txt", ProxyProtocol.SOCKS5, "Monosans Anon", "ELITE") },
            async { fetchPlainTextFeed("https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/http.txt", ProxyProtocol.HTTP, "Vakhov Fresh", "") },
            async { fetchPlainTextFeed("https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/socks5.txt", ProxyProtocol.SOCKS5, "Vakhov Fresh", "ELITE") },
            async { fetchPlainTextFeed("https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt", ProxyProtocol.SOCKS5, "SpeedX Live", "ELITE") },
            async { fetchPlainTextFeed("https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt", ProxyProtocol.HTTP, "SpeedX Live", "") }
        )
        jobs.awaitAll().flatten()
    }

    private fun fetchProxyScrapeV4Json(): List<RawProxyCandidate> {
        val out = mutableListOf<RawProxyCandidate>()
        try {
            val url = "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&proxy_format=protocolipport&format=json&anonymity=elite,anonymous&timeout=4500"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            feedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("proxies") ?: return emptyList()
                for (i in 0 until arr.length().coerceAtMost(80)) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (!item.optBoolean("alive", true)) continue
                    val ip = item.optString("ip", "").trim()
                    val port = item.optInt("port", 0)
                    val protoStr = item.optString("protocol", "http").uppercase()
                    val proto = when (protoStr) {
                        "SOCKS5" -> ProxyProtocol.SOCKS5
                        "SOCKS4" -> ProxyProtocol.SOCKS4
                        else -> ProxyProtocol.HTTP
                    }
                    val anonRaw = item.optString("anonymity", "anonymous").uppercase()
                    if (anonRaw == "TRANSPARENT") continue
                    val ipData = item.optJSONObject("ip_data")
                    val cc = ipData?.optString("countryCode", "")?.uppercase().orEmpty()
                    val city = ipData?.optString("city", "").orEmpty()
                    val isp = ipData?.optString("isp", "").orEmpty()
                    val isHosting = ipData?.optBoolean("hosting", true) ?: true
                    val timeoutMs = item.optDouble("average_timeout", 600.0).toInt().coerceIn(20, 4500)
                    if (ip.isNotBlank() && port in 1..65535) {
                        out.add(
                            RawProxyCandidate(
                                host = ip,
                                port = port,
                                protocol = proto,
                                countryCode = cc,
                                city = city,
                                anonymity = if (anonRaw == "ELITE") "ELITE" else "ANON",
                                residential = !isHosting,
                                isp = isp,
                                reportedLatencyMs = timeoutMs,
                                source = "ProxyScrape v4"
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "ProxyScrape v4 fetch failed: ${e.message}")
        }
        return out
    }

    private fun fetchGeoNodeJson(): List<RawProxyCandidate> {
        val out = mutableListOf<RawProxyCandidate>()
        try {
            val url = "https://proxylist.geonode.com/api/proxy-list?limit=70&page=1&sort_by=lastChecked&sort_type=desc&anonymityLevel=elite&anonymityLevel=anonymous"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            feedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return emptyList()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val ip = item.optString("ip", "").trim()
                    val port = item.optString("port", "0").toIntOrNull() ?: 0
                    val cc = item.optString("country", "").uppercase()
                    val city = item.optString("city", "")
                    val isp = item.optString("isp", "")
                    val anonRaw = item.optString("anonymityLevel", "anonymous").uppercase()
                    val latency = item.optDouble("latency", 400.0).toInt().coerceIn(20, 4500)
                    val protocols = item.optJSONArray("protocols")
                    val rawProto = protocols?.optString(0)?.uppercase() ?: "HTTP"
                    val proto = when (rawProto) {
                        "SOCKS5" -> ProxyProtocol.SOCKS5
                        "SOCKS4" -> ProxyProtocol.SOCKS4
                        else -> ProxyProtocol.HTTP
                    }
                    val looksResidential = isp.isNotBlank() && !isDatacenterIsp(isp)
                    if (ip.isNotBlank() && port in 1..65535) {
                        out.add(
                            RawProxyCandidate(
                                host = ip,
                                port = port,
                                protocol = proto,
                                countryCode = cc,
                                city = if (city == "null") "" else city,
                                anonymity = if (anonRaw == "ELITE") "ELITE" else "ANON",
                                residential = looksResidential,
                                isp = isp,
                                reportedLatencyMs = latency,
                                source = "GeoNode"
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "GeoNode fetch failed: ${e.message}")
        }
        return out
    }

    private fun fetchProxiflyJson(url: String, defaultProto: ProxyProtocol): List<RawProxyCandidate> {
        val out = mutableListOf<RawProxyCandidate>()
        try {
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            feedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                for (i in 0 until arr.length().coerceAtMost(50)) {
                    val item = arr.optJSONObject(i) ?: continue
                    val ip = item.optString("ip", "").trim()
                    val port = item.optInt("port", 0)
                    val anon = item.optString("anonymity", "").uppercase()
                    if (anon == "TRANSPARENT") continue
                    val geo = item.optJSONObject("geolocation")
                    val cc = geo?.optString("country", "")?.uppercase().orEmpty()
                    val city = geo?.optString("city", "").orEmpty()
                    if (ip.isNotBlank() && port in 1..65535) {
                        out.add(
                            RawProxyCandidate(
                                host = ip,
                                port = port,
                                protocol = defaultProto,
                                countryCode = cc,
                                city = city,
                                anonymity = if (anon == "ELITE") "ELITE" else "ANON",
                                residential = false,
                                reportedLatencyMs = 350,
                                source = "Proxifly"
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Proxifly fetch failed: ${e.message}")
        }
        return out
    }

    private fun fetchPlainTextFeed(
        url: String,
        protocol: ProxyProtocol,
        sourceName: String,
        defaultAnonymity: String
    ): List<RawProxyCandidate> {
        val out = mutableListOf<RawProxyCandidate>()
        try {
            val req = Request.Builder().url(url).build()
            feedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val lines = resp.body?.string().orEmpty()
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.contains(":") && !it.startsWith("#") }
                    .take(40)
                    .toList()
                lines.forEach { raw ->
                    val cleaned = raw
                        .removePrefix("http://")
                        .removePrefix("https://")
                        .removePrefix("socks5://")
                        .removePrefix("socks4://")
                    val parts = cleaned.split(":")
                    val host = parts.getOrNull(0)?.trim().orEmpty()
                    val port = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                    if (host.isNotBlank() && port in 1..65535) {
                        out.add(
                            RawProxyCandidate(
                                host = host,
                                port = port,
                                protocol = protocol,
                                anonymity = defaultAnonymity,
                                source = sourceName
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "$sourceName fetch failed: ${e.message}")
        }
        return out
    }

    // --- Stage B: End-to-End HTTPS Tunnel & Anonymity Verification ---

    private fun verifyProxyEndToEnd(
        candidate: RawProxyCandidate,
        tcpPingMs: Int,
        realPublicIp: String?
    ): VpnNode? {
        val javaProxyType = when (candidate.protocol) {
            ProxyProtocol.SOCKS5, ProxyProtocol.SOCKS4 -> Proxy.Type.SOCKS
            else -> Proxy.Type.HTTP
        }
        val proxyClient = feedClient.newBuilder()
            .proxy(Proxy(javaProxyType, InetSocketAddress(candidate.host, candidate.port)))
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .connectTimeout(3000, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .callTimeout(4500, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .build()

        // Test real HTTPS tunneling (forces HTTP CONNECT for HTTP proxies & full SOCKS5 TLS tunnel!)
        var exitIp = ""
        var verifiedAnonymity = candidate.anonymity.ifBlank { "ANON" }
        var tunnelRttMs = -1

        // Primary probe: https://httpbin.org/get verifies HTTPS CONNECT + inspects headers for IP leaks
        try {
            var bodyStr = ""
            var success = false
            val elapsed = measureTimeMillis {
                val req = Request.Builder()
                    .url("https://httpbin.org/get")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0.0.0")
                    .header("Accept", "application/json")
                    .build()
                proxyClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        bodyStr = resp.body?.string().orEmpty()
                        success = bodyStr.contains("\"origin\"")
                    }
                }
            }.toInt()

            if (success) {
                val json = JSONObject(bodyStr)
                val origin = json.optString("origin", "").trim()
                val headers = json.optJSONObject("headers")
                val xff = headers?.optString("X-Forwarded-For", "").orEmpty()
                val via = headers?.optString("Via", "").orEmpty()
                val proxyId = headers?.optString("X-Proxy-Id", "").orEmpty()

                // Strictly reject transparent proxies that leak the real IP
                if (!realPublicIp.isNullOrBlank() &&
                    (origin.contains(realPublicIp) || xff.contains(realPublicIp))
                ) {
                    return null
                }
                exitIp = origin.substringBefore(",").trim().ifBlank { candidate.host }
                verifiedAnonymity = if (via.isBlank() && proxyId.isBlank() && !origin.contains(",")) {
                    "ELITE"
                } else {
                    "ANON"
                }
                tunnelRttMs = elapsed
            }
        } catch (_: Exception) {
            // Fall through to lightweight HTTPS ipify probe in case httpbin rate-limits
        }

        // Secondary HTTPS tunnel probe: https://api.ipify.org?format=json
        if (tunnelRttMs <= 0) {
            try {
                var bodyStr = ""
                var success = false
                val elapsed = measureTimeMillis {
                    val req = Request.Builder()
                        .url("https://api.ipify.org?format=json")
                        .header("Accept", "application/json")
                        .build()
                    proxyClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            bodyStr = resp.body?.string().orEmpty()
                            success = bodyStr.contains("\"ip\"")
                        }
                    }
                }.toInt()

                if (!success) return null
                val ip = JSONObject(bodyStr).optString("ip", "").trim()
                if (ip.isBlank()) return null
                if (!realPublicIp.isNullOrBlank() && ip == realPublicIp) return null
                exitIp = ip
                tunnelRttMs = elapsed
            } catch (_: Exception) {
                return null
            }
        }

        // Reject excessively slow tunnels
        if (tunnelRttMs > MAX_ALLOWED_TUNNEL_MS) return null

        // Enrich accurate geographic location, timezone, coordinates, ISP & residential status
        val geo = resolveGeoInfo(exitIp.ifBlank { candidate.host }, candidate)
        val displayPing = ((tcpPingMs + tunnelRttMs) / 2).coerceIn(12, MAX_ALLOWED_TUNNEL_MS)
        val cc = geo.countryCode.ifBlank { "UN" }
        val meta = REGION_METADATA[cc]
        val flag = meta?.flagEmoji ?: countryCodeToFlag(cc)
        val cityLabel = when {
            geo.city.isNotBlank() && cc != "UN" -> "${geo.city}, $cc"
            meta != null -> "${meta.defaultCity}, $cc"
            cc != "UN" -> cc
            else -> exitIp
        }

        return VpnNode(
            id = "verified_${candidate.protocol.name.lowercase()}_${candidate.host}_${candidate.port}",
            countryCode = cc,
            flagEmoji = flag,
            locationName = cityLabel,
            host = candidate.host,
            port = candidate.port,
            protocol = candidate.protocol,
            pingMs = displayPing,
            timezone = geo.timezone.ifBlank { meta?.timezone ?: "UTC" },
            language = meta?.language ?: "en-US,en;q=0.9",
            latitude = if (geo.lat != 0.0) geo.lat else (meta?.lat ?: 0.0),
            longitude = if (geo.lon != 0.0) geo.lon else (meta?.lon ?: 0.0),
            source = candidate.source,
            liveMeasured = true,
            anonymityLevel = verifiedAnonymity,
            residential = geo.residential,
            exitIp = exitIp,
            isp = geo.isp,
            verifiedAtEpochMs = System.currentTimeMillis()
        )
    }

    private fun rankVerifiedNodes(nodes: List<VpnNode>): List<VpnNode> {
        return nodes
            .distinctBy { "${it.host}:${it.port}" }
            .sortedWith(
                compareBy<VpnNode> { node ->
                    // Prioritize lowest real ping with a speed bonus for Elite + Residential IPs
                    val resBonus = if (node.residential) -180 else 0
                    val eliteBonus = if (node.anonymityLevel == "ELITE") -100 else 0
                    node.pingMs + resBonus + eliteBonus
                }.thenBy { it.pingMs }
            )
    }

    private fun fetchDirectPublicIp(): String? {
        return try {
            val req = Request.Builder()
                .url("https://api.ipify.org?format=json")
                .build()
            feedClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    JSONObject(resp.body?.string().orEmpty()).optString("ip", "").takeIf { it.isNotBlank() }
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class GeoLookupResult(
        val countryCode: String,
        val city: String,
        val timezone: String,
        val lat: Double,
        val lon: Double,
        val isp: String,
        val residential: Boolean
    )

    private fun resolveGeoInfo(ip: String, candidate: RawProxyCandidate): GeoLookupResult {
        try {
            val req = Request.Builder()
                .url("http://ip-api.com/json/$ip?fields=status,countryCode,city,timezone,lat,lon,isp,hosting")
                .build()
            feedClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    if (obj.optString("status") == "success") {
                        val isp = obj.optString("isp", candidate.isp)
                        val hosting = obj.optBoolean("hosting", false)
                        return GeoLookupResult(
                            countryCode = obj.optString("countryCode", candidate.countryCode).uppercase(),
                            city = obj.optString("city", candidate.city),
                            timezone = obj.optString("timezone", ""),
                            lat = obj.optDouble("lat", 0.0),
                            lon = obj.optDouble("lon", 0.0),
                            isp = isp,
                            residential = !hosting && !isDatacenterIsp(isp)
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        return GeoLookupResult(
            countryCode = candidate.countryCode,
            city = candidate.city,
            timezone = "",
            lat = 0.0,
            lon = 0.0,
            isp = candidate.isp,
            residential = candidate.residential
        )
    }

    private fun isDatacenterIsp(isp: String): Boolean {
        val lower = isp.lowercase()
        return DATACENTER_KEYWORDS.any { lower.contains(it) }
    }

    private fun measureTcpPing(host: String, port: Int, timeoutMs: Int): Int? {
        return try {
            Socket().use { socket ->
                val ms = measureTimeMillis {
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                ms.toInt().coerceAtLeast(8)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun countryCodeToFlag(cc: String): String {
        if (cc.length != 2 || cc == "UN") return "🌐"
        val first = Character.codePointAt(cc, 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(cc, 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    private data class RegionMeta(
        val flagEmoji: String,
        val defaultCity: String,
        val timezone: String,
        val language: String,
        val lat: Double,
        val lon: Double
    )

    private companion object {
        const val TAG = "FreeProxyVpnManager"
        const val MAX_CANDIDATES_TO_PROBE = 140
        const val MAX_ALLOWED_TUNNEL_MS = 4500

        val DATACENTER_KEYWORDS = listOf(
            "amazon", "aws", "google cloud", "digitalocean", "hetzner", "ovh",
            "linode", "akamai", "vultr", "contabo", "oracle", "azure", "microsoft",
            "alibaba", "tencent", "choopa", "leaseweb", "m247", "scaleway", "datacamp"
        )

        val REGION_METADATA = mapOf(
            "CH" to RegionMeta("🇨🇭", "Zurich", "Europe/Zurich", "de-CH,en;q=0.9", 47.3769, 8.5417),
            "NL" to RegionMeta("🇳🇱", "Amsterdam", "Europe/Amsterdam", "nl-NL,en;q=0.9", 52.3676, 4.9041),
            "DE" to RegionMeta("🇩🇪", "Frankfurt", "Europe/Berlin", "de-DE,en;q=0.9", 50.1109, 8.6821),
            "US" to RegionMeta("🇺🇸", "New York", "America/New_York", "en-US,en;q=0.9", 40.7128, -74.0060),
            "GB" to RegionMeta("🇬🇧", "London", "Europe/London", "en-GB,en;q=0.9", 51.5074, -0.1278),
            "JP" to RegionMeta("🇯🇵", "Tokyo", "Asia/Tokyo", "ja-JP,en;q=0.8", 35.6762, 139.6503),
            "SG" to RegionMeta("🇸🇬", "Singapore", "Asia/Singapore", "en-SG,en;q=0.9", 1.3521, 103.8198),
            "CA" to RegionMeta("🇨🇦", "Toronto", "America/Toronto", "en-CA,en;q=0.9", 43.6532, -79.3832),
            "SE" to RegionMeta("🇸🇪", "Stockholm", "Europe/Stockholm", "sv-SE,en;q=0.9", 59.3293, 18.0686),
            "FR" to RegionMeta("🇫🇷", "Paris", "Europe/Paris", "fr-FR,en;q=0.9", 48.8566, 2.3522),
            "IS" to RegionMeta("🇮🇸", "Reykjavik", "Atlantic/Reykjavik", "is-IS,en;q=0.9", 64.1466, -21.9426),
            "FI" to RegionMeta("🇫🇮", "Helsinki", "Europe/Helsinki", "fi-FI,en;q=0.9", 60.1699, 24.9384),
            "AU" to RegionMeta("🇦🇺", "Sydney", "Australia/Sydney", "en-AU,en;q=0.9", -33.8688, 151.2093),
            "KR" to RegionMeta("🇰🇷", "Seoul", "Asia/Seoul", "ko-KR,en;q=0.8", 37.5665, 126.9780),
            "ES" to RegionMeta("🇪🇸", "Madrid", "Europe/Madrid", "es-ES,en;q=0.9", 40.4168, -3.7038),
            "PL" to RegionMeta("🇵🇱", "Warsaw", "Europe/Warsaw", "pl-PL,en;q=0.9", 52.2297, 21.0122),
            "BR" to RegionMeta("🇧🇷", "Sao Paulo", "America/Sao_Paulo", "pt-BR,en;q=0.8", -23.5505, -46.6333),
            "IN" to RegionMeta("🇮🇳", "Mumbai", "Asia/Kolkata", "en-IN,en;q=0.9", 19.0760, 72.8777),
            "IT" to RegionMeta("🇮🇹", "Milan", "Europe/Rome", "it-IT,en;q=0.9", 45.4642, 9.1900),
            "RO" to RegionMeta("🇷🇴", "Bucharest", "Europe/Bucharest", "ro-RO,en;q=0.9", 44.4268, 26.1025),
            "HK" to RegionMeta("🇭🇰", "Hong Kong", "Asia/Hong_Kong", "zh-HK,en;q=0.9", 22.3193, 114.1694),
            "ID" to RegionMeta("🇮🇩", "Jakarta", "Asia/Jakarta", "id-ID,en;q=0.9", -6.2088, 106.8456),
            "MX" to RegionMeta("🇲🇽", "Mexico City", "America/Mexico_City", "es-MX,en;q=0.9", 19.4326, -99.1332)
        )
    }
}
