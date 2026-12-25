package com.example.engine

import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject

data class CookieEntry(
    val domain: String,
    val path: String = "/",
    val name: String,
    val value: String,
    val secure: Boolean = true,
    val expiresEpochSec: Long = (System.currentTimeMillis() / 1000L) + 86_400L * 30L
)

/**
 * Handles JSON & Netscape HTTP Cookie File import/export and Android WebView CookieManager
 * profile isolation snapshots.
 */
object CookieTransferCodec {

    fun captureWebViewCookies(domains: List<String>): String {
        val cm = CookieManager.getInstance()
        val arr = JSONArray()
        val seen = mutableSetOf<String>()
        domains.distinct().forEach { urlOrHost ->
            val target = if (urlOrHost.startsWith("http")) urlOrHost else "https://$urlOrHost"
            val raw = cm.getCookie(target).orEmpty()
            if (raw.isNotBlank()) {
                val host = target.removePrefix("https://").removePrefix("http://").substringBefore("/")
                raw.split(";").forEach { pair ->
                    val eq = pair.indexOf('=')
                    if (eq > 0) {
                        val name = pair.substring(0, eq).trim()
                        val value = pair.substring(eq + 1).trim()
                        val dedupeKey = "$host|$name"
                        if (name.isNotBlank() && seen.add(dedupeKey)) {
                            arr.put(
                                JSONObject().apply {
                                    put("domain", host)
                                    put("path", "/")
                                    put("name", name)
                                    put("value", value)
                                    put("secure", target.startsWith("https"))
                                    put("expires", (System.currentTimeMillis() / 1000L) + 86_400L * 30L)
                                }
                            )
                        }
                    }
                }
            }
        }
        return arr.toString(2)
    }

    fun exportAsNetscape(cookiesJson: String): String {
        val entries = parseJsonCookies(cookiesJson)
        val sb = StringBuilder()
        sb.appendLine("# Netscape HTTP Cookie File")
        sb.appendLine("# Exported by Phantom Stealth Browser")
        entries.forEach { c ->
            val includeSubdomains = if (c.domain.startsWith(".")) "TRUE" else "FALSE"
            val secureFlag = if (c.secure) "TRUE" else "FALSE"
            sb.appendLine("${c.domain}\t$includeSubdomains\t${c.path}\t$secureFlag\t${c.expiresEpochSec}\t${c.name}\t${c.value}")
        }
        return sb.toString()
    }

    fun importAutoDetect(rawInput: String): List<CookieEntry> {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return emptyList()
        return if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            parseJsonCookies(trimmed)
        } else {
            parseNetscapeCookies(trimmed)
        }
    }

    fun applyCookiesToWebView(entries: List<CookieEntry>) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        entries.forEach { c ->
            val cleanDomain = c.domain.trimStart('.')
            if (cleanDomain.isNotBlank() && c.name.isNotBlank()) {
                val scheme = if (c.secure) "https" else "http"
                val cookieHeader = "${c.name}=${c.value}; Path=${c.path}; Domain=$cleanDomain" +
                    if (c.secure) "; Secure" else ""
                cm.setCookie("$scheme://$cleanDomain", cookieHeader)
            }
        }
        cm.flush()
    }

    fun entriesToJson(entries: List<CookieEntry>): String {
        val arr = JSONArray()
        entries.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("domain", c.domain)
                    put("path", c.path)
                    put("name", c.name)
                    put("value", c.value)
                    put("secure", c.secure)
                    put("expires", c.expiresEpochSec)
                }
            )
        }
        return arr.toString(2)
    }

    fun clearAllWebViewCookies(onComplete: () -> Unit = {}) {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            onComplete()
        }
    }

    private fun parseJsonCookies(raw: String): List<CookieEntry> {
        return try {
            val arr = if (raw.trim().startsWith("[")) JSONArray(raw) else JSONArray().put(JSONObject(raw))
            val out = mutableListOf<CookieEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val domain = obj.optString("domain", "").trim()
                val name = obj.optString("name", "").trim()
                val value = obj.optString("value", "")
                if (domain.isNotBlank() && name.isNotBlank()) {
                    out.add(
                        CookieEntry(
                            domain = domain,
                            path = obj.optString("path", "/").ifBlank { "/" },
                            name = name,
                            value = value,
                            secure = obj.optBoolean("secure", true),
                            expiresEpochSec = obj.optLong("expires", (System.currentTimeMillis() / 1000L) + 86_400L * 30L)
                        )
                    )
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseNetscapeCookies(raw: String): List<CookieEntry> {
        val out = mutableListOf<CookieEntry>()
        raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val parts = line.split("\t")
                if (parts.size >= 7) {
                    val domain = parts[0].trim()
                    val path = parts[2].trim().ifBlank { "/" }
                    val secure = parts[3].equals("TRUE", ignoreCase = true)
                    val expires = parts[4].toLongOrNull() ?: ((System.currentTimeMillis() / 1000L) + 86_400L * 30L)
                    val name = parts[5].trim()
                    val value = parts[6].trim()
                    if (domain.isNotBlank() && name.isNotBlank()) {
                        out.add(CookieEntry(domain, path, name, value, secure, expires))
                    }
                }
            }
        return out
    }
}
