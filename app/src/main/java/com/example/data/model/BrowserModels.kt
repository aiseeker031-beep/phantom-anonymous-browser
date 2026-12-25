package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import kotlin.random.Random

enum class OsPreset(
    val displayName: String,
    val platformString: String,
    val secChPlatform: String,
    val defaultUserAgent: String,
    val defaultGpuVendor: String,
    val defaultGpuRenderer: String,
    val defaultScreenW: Int,
    val defaultScreenH: Int,
    val defaultPixelRatio: Double,
    val osFonts: List<String>
) {
    WINDOWS(
        displayName = "Windows 11",
        platformString = "Win32",
        secChPlatform = "\"Windows\"",
        defaultUserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        defaultGpuVendor = "Google Inc. (NVIDIA)",
        defaultGpuRenderer = "ANGLE (NVIDIA, NVIDIA GeForce RTX 4070 Direct3D11 vs_5_0 ps_5_0, D3D11)",
        defaultScreenW = 1920,
        defaultScreenH = 1080,
        defaultPixelRatio = 1.0,
        osFonts = listOf("Segoe UI", "Calibri", "Consolas", "Arial", "Times New Roman", "Verdana", "Tahoma")
    ),
    MACOS(
        displayName = "macOS Sonoma",
        platformString = "MacIntel",
        secChPlatform = "\"macOS\"",
        defaultUserAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        defaultGpuVendor = "Apple Inc.",
        defaultGpuRenderer = "Apple M3 Pro",
        defaultScreenW = 1728,
        defaultScreenH = 1117,
        defaultPixelRatio = 2.0,
        osFonts = listOf("SF Pro Text", "Helvetica Neue", "Menlo", "Avenir", "Geneva", "Monaco", "Times")
    ),
    LINUX(
        displayName = "Ubuntu Linux",
        platformString = "Linux x86_64",
        secChPlatform = "\"Linux\"",
        defaultUserAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        defaultGpuVendor = "Mesa/X.org",
        defaultGpuRenderer = "AMD Radeon RX 7800 XT (radeonsi, navi32, LLVM 17.0.6, DRM 3.57)",
        defaultScreenW = 2560,
        defaultScreenH = 1440,
        defaultPixelRatio = 1.0,
        osFonts = listOf("Ubuntu", "DejaVu Sans", "Liberation Sans", "Noto Sans", "FreeMono")
    ),
    ANDROID(
        displayName = "Android 15",
        platformString = "Linux armv8l",
        secChPlatform = "\"Android\"",
        defaultUserAgent = "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36",
        defaultGpuVendor = "ARM",
        defaultGpuRenderer = "Mali-G715 MC7",
        defaultScreenW = 412,
        defaultScreenH = 915,
        defaultPixelRatio = 2.625,
        osFonts = listOf("Roboto", "Noto Sans", "Droid Sans Mono", "Google Sans")
    );

    companion object {
        fun fromRaw(raw: String?): OsPreset =
            entries.firstOrNull { it.name == raw } ?: WINDOWS
    }
}

enum class ProxyProtocol(val scheme: String) {
    DIRECT("direct"),
    HTTP("http"),
    HTTPS("https"),
    SOCKS4("socks4"),
    SOCKS5("socks5");

    companion object {
        fun fromRaw(raw: String?): ProxyProtocol =
            entries.firstOrNull { it.name == raw } ?: DIRECT
    }
}

enum class WebRtcMode(val label: String) {
    DISABLED("Disabled (Strict)"),
    PROXY_IP("Proxy IP Spoof"),
    STANDARD("Standard");

    companion object {
        fun fromRaw(raw: String?): WebRtcMode =
            entries.firstOrNull { it.name == raw } ?: PROXY_IP
    }
}

enum class MediaDevicesMode(val label: String) {
    SPOOFED("Virtual Devices"),
    HIDDEN("Hide All"),
    REAL("Passthrough");

    companion object {
        fun fromRaw(raw: String?): MediaDevicesMode =
            entries.firstOrNull { it.name == raw } ?: SPOOFED
    }
}

enum class ShareRole(val label: String) {
    VIEW("View Only"),
    LAUNCH("Launch Session"),
    EDIT("Edit Profile");

    companion object {
        fun fromRaw(raw: String?): ShareRole =
            entries.firstOrNull { it.name == raw } ?: VIEW
    }
}

data class FingerprintConfig(
    val userAgent: String = OsPreset.WINDOWS.defaultUserAgent,
    val canvasNoiseEnabled: Boolean = true,
    val noiseSeed: Long = 4829104L,
    val webglSpoofEnabled: Boolean = true,
    val webglVendor: String = OsPreset.WINDOWS.defaultGpuVendor,
    val webglRenderer: String = OsPreset.WINDOWS.defaultGpuRenderer,
    val audioMaskEnabled: Boolean = true,
    val hardwareConcurrency: Int = 8,
    val deviceMemoryGb: Int = 16,
    val screenWidth: Int = OsPreset.WINDOWS.defaultScreenW,
    val screenHeight: Int = OsPreset.WINDOWS.defaultScreenH,
    val colorDepth: Int = 24,
    val pixelRatio: Double = OsPreset.WINDOWS.defaultPixelRatio,
    val fontControlEnabled: Boolean = true,
    val pluginControlEnabled: Boolean = true,
    val mediaDevicesMode: MediaDevicesMode = MediaDevicesMode.SPOOFED,
    val clientHintsSync: Boolean = true,
    val blockBatterySensors: Boolean = true
) {
    fun toMap(): Map<String, Any> = mapOf(
        "userAgent" to userAgent,
        "canvasNoiseEnabled" to canvasNoiseEnabled,
        "noiseSeed" to noiseSeed,
        "webglSpoofEnabled" to webglSpoofEnabled,
        "webglVendor" to webglVendor,
        "webglRenderer" to webglRenderer,
        "audioMaskEnabled" to audioMaskEnabled,
        "hardwareConcurrency" to hardwareConcurrency,
        "deviceMemoryGb" to deviceMemoryGb,
        "screenWidth" to screenWidth,
        "screenHeight" to screenHeight,
        "colorDepth" to colorDepth,
        "pixelRatio" to pixelRatio,
        "fontControlEnabled" to fontControlEnabled,
        "pluginControlEnabled" to pluginControlEnabled,
        "mediaDevicesMode" to mediaDevicesMode.name,
        "clientHintsSync" to clientHintsSync,
        "blockBatterySensors" to blockBatterySensors
    )

    companion object {
        fun fromMap(map: Map<String, Any?>?): FingerprintConfig {
            if (map == null) return FingerprintConfig()
            return FingerprintConfig(
                userAgent = (map["userAgent"] as? String)?.ifBlank { OsPreset.WINDOWS.defaultUserAgent }
                    ?: OsPreset.WINDOWS.defaultUserAgent,
                canvasNoiseEnabled = (map["canvasNoiseEnabled"] as? Boolean) ?: true,
                noiseSeed = (map["noiseSeed"] as? Number)?.toLong() ?: 4829104L,
                webglSpoofEnabled = (map["webglSpoofEnabled"] as? Boolean) ?: true,
                webglVendor = (map["webglVendor"] as? String) ?: OsPreset.WINDOWS.defaultGpuVendor,
                webglRenderer = (map["webglRenderer"] as? String) ?: OsPreset.WINDOWS.defaultGpuRenderer,
                audioMaskEnabled = (map["audioMaskEnabled"] as? Boolean) ?: true,
                hardwareConcurrency = (map["hardwareConcurrency"] as? Number)?.toInt() ?: 8,
                deviceMemoryGb = (map["deviceMemoryGb"] as? Number)?.toInt() ?: 16,
                screenWidth = (map["screenWidth"] as? Number)?.toInt() ?: 1920,
                screenHeight = (map["screenHeight"] as? Number)?.toInt() ?: 1080,
                colorDepth = (map["colorDepth"] as? Number)?.toInt() ?: 24,
                pixelRatio = (map["pixelRatio"] as? Number)?.toDouble() ?: 1.0,
                fontControlEnabled = (map["fontControlEnabled"] as? Boolean) ?: true,
                pluginControlEnabled = (map["pluginControlEnabled"] as? Boolean) ?: true,
                mediaDevicesMode = MediaDevicesMode.fromRaw(map["mediaDevicesMode"] as? String),
                clientHintsSync = (map["clientHintsSync"] as? Boolean) ?: true,
                blockBatterySensors = (map["blockBatterySensors"] as? Boolean) ?: true
            )
        }

        fun randomizedFor(os: OsPreset): FingerprintConfig {
            val cores = when (os) {
                OsPreset.ANDROID -> listOf(6, 8).random()
                else -> listOf(4, 8, 12, 16).random()
            }
            val ram = when (os) {
                OsPreset.ANDROID -> listOf(8, 12).random()
                else -> listOf(8, 16, 32).random()
            }
            val resolutions = when (os) {
                OsPreset.WINDOWS -> listOf(1920 to 1080, 2560 to 1440, 1600 to 900)
                OsPreset.MACOS -> listOf(1728 to 1117, 1512 to 982, 1440 to 900)
                OsPreset.LINUX -> listOf(2560 to 1440, 1920 to 1080, 1920 to 1200)
                OsPreset.ANDROID -> listOf(412 to 915, 393 to 873, 384 to 854)
            }
            val (w, h) = resolutions.random()
            val gpus = when (os) {
                OsPreset.WINDOWS -> listOf(
                    "Google Inc. (NVIDIA)" to "ANGLE (NVIDIA, NVIDIA GeForce RTX 4070 Direct3D11 vs_5_0 ps_5_0, D3D11)",
                    "Google Inc. (NVIDIA)" to "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)",
                    "Google Inc. (Intel)" to "ANGLE (Intel, Intel(R) Iris(R) Xe Graphics Direct3D11 vs_5_0 ps_5_0, D3D11)"
                )
                OsPreset.MACOS -> listOf(
                    "Apple Inc." to "Apple M3 Pro",
                    "Apple Inc." to "Apple M2 Max",
                    "Apple Inc." to "Apple M3"
                )
                OsPreset.LINUX -> listOf(
                    "Mesa/X.org" to "AMD Radeon RX 7800 XT (radeonsi, navi32)",
                    "Mesa/X.org" to "Mesa Intel(R) UHD Graphics 770 (ADL-S GT1)"
                )
                OsPreset.ANDROID -> listOf(
                    "ARM" to "Mali-G715 MC7",
                    "Qualcomm" to "Adreno (TM) 750"
                )
            }
            val (vendor, renderer) = gpus.random()
            return FingerprintConfig(
                userAgent = os.defaultUserAgent,
                canvasNoiseEnabled = true,
                noiseSeed = Random.nextLong(100_000L, 9_999_999L),
                webglSpoofEnabled = true,
                webglVendor = vendor,
                webglRenderer = renderer,
                audioMaskEnabled = true,
                hardwareConcurrency = cores,
                deviceMemoryGb = ram,
                screenWidth = w,
                screenHeight = h,
                colorDepth = listOf(24, 30).random(),
                pixelRatio = os.defaultPixelRatio,
                fontControlEnabled = true,
                pluginControlEnabled = true,
                mediaDevicesMode = MediaDevicesMode.SPOOFED,
                clientHintsSync = true,
                blockBatterySensors = true
            )
        }
    }
}

data class NetworkMaskConfig(
    val proxyProtocol: ProxyProtocol = ProxyProtocol.DIRECT,
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val webrtcMode: WebRtcMode = WebRtcMode.PROXY_IP,
    val dnsLeakProtection: Boolean = true,
    val dohProvider: String = "https://cloudflare-dns.com/dns-query",
    val autoGeoSync: Boolean = true,
    val timezone: String = "Europe/Zurich",
    val language: String = "en-US,en;q=0.9",
    val latitude: Double = 47.3769,
    val longitude: Double = 8.5417
) {
    fun toMap(): Map<String, Any> = mapOf(
        "proxyProtocol" to proxyProtocol.name,
        "proxyHost" to proxyHost,
        "proxyPort" to proxyPort,
        "webrtcMode" to webrtcMode.name,
        "dnsLeakProtection" to dnsLeakProtection,
        "dohProvider" to dohProvider,
        "autoGeoSync" to autoGeoSync,
        "timezone" to timezone,
        "language" to language,
        "latitude" to latitude,
        "longitude" to longitude
    )

    companion object {
        fun fromMap(map: Map<String, Any?>?): NetworkMaskConfig {
            if (map == null) return NetworkMaskConfig()
            return NetworkMaskConfig(
                proxyProtocol = ProxyProtocol.fromRaw(map["proxyProtocol"] as? String),
                proxyHost = (map["proxyHost"] as? String) ?: "",
                proxyPort = (map["proxyPort"] as? Number)?.toInt() ?: 0,
                webrtcMode = WebRtcMode.fromRaw(map["webrtcMode"] as? String),
                dnsLeakProtection = (map["dnsLeakProtection"] as? Boolean) ?: true,
                dohProvider = (map["dohProvider"] as? String) ?: "https://cloudflare-dns.com/dns-query",
                autoGeoSync = (map["autoGeoSync"] as? Boolean) ?: true,
                timezone = (map["timezone"] as? String) ?: "Europe/Zurich",
                language = (map["language"] as? String) ?: "en-US,en;q=0.9",
                latitude = (map["latitude"] as? Number)?.toDouble() ?: 47.3769,
                longitude = (map["longitude"] as? Number)?.toDouble() ?: 8.5417
            )
        }
    }
}

data class ProfileExtension(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val script: String = "",
    val css: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf(
        "id" to id,
        "name" to name,
        "description" to description,
        "enabled" to enabled,
        "script" to script,
        "css" to css
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): ProfileExtension = ProfileExtension(
            id = (map["id"] as? String) ?: "",
            name = (map["name"] as? String) ?: "Custom Script",
            description = (map["description"] as? String) ?: "",
            enabled = (map["enabled"] as? Boolean) ?: true,
            script = (map["script"] as? String) ?: "",
            css = (map["css"] as? String) ?: ""
        )

        val builtInCatalog: List<ProfileExtension> = listOf(
            ProfileExtension(
                id = "ext_cookie_reject",
                name = "Auto Cookie Banner Rejector",
                description = "Automatically dismisses intrusive tracking consent popups.",
                enabled = true,
                script = """(function(){const sel=['[id*="reject"]','[class*="reject"]','button[aria-label*="Reject"]','button[aria-label*="Decline"]'];setTimeout(()=>{sel.forEach(s=>{document.querySelectorAll(s).forEach(b=>{if(b.offsetParent!==null)b.click();});});},1200);})();"""
            ),
            ProfileExtension(
                id = "ext_obsidian_dark",
                name = "Force Dark Reader CSS",
                description = "Applies low-glare dark contrast styling to bright pages.",
                enabled = false,
                css = "html{filter:invert(0.92) hue-rotate(180deg)!important;background:#090c10!important;}img,video,picture{filter:invert(1) hue-rotate(180deg)!important;}"
            ),
            ProfileExtension(
                id = "ext_utm_stripper",
                name = "Tracking Parameter Stripper",
                description = "Strips utm_*, fbclid, and gclid tracking parameters from page links.",
                enabled = true,
                script = """(function(){const drop=['utm_source','utm_medium','utm_campaign','utm_term','utm_content','fbclid','gclid','mc_cid','mc_eid'];document.querySelectorAll('a[href]').forEach(a=>{try{const u=new URL(a.href);let ch=false;drop.forEach(p=>{if(u.searchParams.has(p)){u.searchParams.delete(p);ch=true;}});if(ch)a.href=u.toString();}catch(e){}});})();"""
            )
        )
    }
}

data class BrowserBookmark(
    val title: String = "",
    val url: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf("title" to title, "url" to url)

    companion object {
        fun fromMap(map: Map<String, Any?>): BrowserBookmark = BrowserBookmark(
            title = (map["title"] as? String) ?: "",
            url = (map["url"] as? String) ?: ""
        )
    }
}

data class SyncedTab(
    val tabId: String = "",
    val title: String = "New Tab",
    val url: String = "about:blank"
) {
    fun toMap(): Map<String, Any> = mapOf("tabId" to tabId, "title" to title, "url" to url)

    companion object {
        fun fromMap(map: Map<String, Any?>): SyncedTab = SyncedTab(
            tabId = (map["tabId"] as? String) ?: "",
            title = (map["title"] as? String) ?: "New Tab",
            url = (map["url"] as? String) ?: "about:blank"
        )
    }
}

@Keep
@IgnoreExtraProperties
data class BrowserProfile(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "Stealth Default",
    val groupName: String = "Personal",
    val tags: List<String> = listOf("stealth"),
    val osTarget: String = OsPreset.WINDOWS.name,
    val fingerprint: Map<String, Any?> = FingerprintConfig().toMap(),
    val network: Map<String, Any?> = NetworkMaskConfig().toMap(),
    val adBlockEnabled: Boolean = true,
    val extensions: List<Map<String, Any?>> = ProfileExtension.builtInCatalog.map { it.toMap() },
    val bookmarks: List<Map<String, Any?>> = defaultBookmarks().map { it.toMap() },
    val openTabs: List<Map<String, Any?>> = listOf(SyncedTab("tab_home", "New Tab", "about:blank").toMap()),
    val encryptedSecrets: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val osPresetEnum: OsPreset get() = OsPreset.fromRaw(osTarget)
    val fingerprintConfig: FingerprintConfig get() = FingerprintConfig.fromMap(fingerprint)
    val networkConfig: NetworkMaskConfig get() = NetworkMaskConfig.fromMap(network)
    val extensionList: List<ProfileExtension> get() = extensions.map { ProfileExtension.fromMap(it) }
    val bookmarkList: List<BrowserBookmark> get() = bookmarks.map { BrowserBookmark.fromMap(it) }
    val syncedTabList: List<SyncedTab> get() = openTabs.map { SyncedTab.fromMap(it) }

    fun fingerprintSummary(): String {
        val fp = fingerprintConfig
        return "${osPresetEnum.displayName} · ${fp.hardwareConcurrency}c/${fp.deviceMemoryGb}GB · ${fp.screenWidth}x${fp.screenHeight}"
    }

    fun maskedProxySummary(): String {
        val net = networkConfig
        return if (net.proxyProtocol == ProxyProtocol.DIRECT || net.proxyHost.isBlank()) {
            "Direct / Auto VPN (${net.timezone})"
        } else {
            "${net.proxyProtocol.name} · ${net.proxyHost} (credentials redacted)"
        }
    }

    fun toCreateMap(ownerUid: String): Map<String, Any> = mapOf(
        "ownerId" to ownerUid,
        "name" to name.take(80).ifBlank { "Stealth Profile" },
        "groupName" to groupName.take(60),
        "tags" to tags.take(10).map { it.take(24) },
        "osTarget" to osPresetEnum.name,
        "fingerprint" to fingerprintConfig.toMap(),
        "network" to networkConfig.toMap(),
        "adBlockEnabled" to adBlockEnabled,
        "extensions" to extensionList.take(20).map { it.toMap() },
        "bookmarks" to bookmarkList.take(50).map { it.toMap() },
        "openTabs" to syncedTabList.take(30).map { it.toMap() },
        "encryptedSecrets" to encryptedSecrets.take(65536),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun toUpdateMap(): Map<String, Any> = mapOf(
        "name" to name.take(80).ifBlank { "Stealth Profile" },
        "groupName" to groupName.take(60),
        "tags" to tags.take(10).map { it.take(24) },
        "osTarget" to osPresetEnum.name,
        "fingerprint" to fingerprintConfig.toMap(),
        "network" to networkConfig.toMap(),
        "adBlockEnabled" to adBlockEnabled,
        "extensions" to extensionList.take(20).map { it.toMap() },
        "bookmarks" to bookmarkList.take(50).map { it.toMap() },
        "openTabs" to syncedTabList.take(30).map { it.toMap() },
        "encryptedSecrets" to encryptedSecrets.take(65536),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    companion object {
        fun defaultBookmarks(): List<BrowserBookmark> = listOf(
            BrowserBookmark("DuckDuckGo", "https://duckduckgo.com"),
            BrowserBookmark("Fingerprint Check", "phantom://diagnostics"),
            BrowserBookmark("BrowserLeaks", "https://browserleaks.com"),
            BrowserBookmark("Wikipedia", "https://en.wikipedia.org")
        )
    }
}

@Keep
@IgnoreExtraProperties
data class SharedProfileGrant(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val ownerEmail: String = "",
    val profileId: String = "",
    val profileName: String = "",
    val memberEmail: String = "",
    val role: String = ShareRole.VIEW.name,
    val osTarget: String = OsPreset.WINDOWS.name,
    val fingerprintSummary: String = "",
    val proxyHostMasked: String = "",
    val notes: String = "",
    val credentialsRedacted: Boolean = true,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val shareRoleEnum: ShareRole get() = ShareRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class VaultBackupRecord(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val label: String = "",
    val profileCount: Long = 0L,
    val encryptedBlob: String = "",
    val checksumSha256: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class VpnNode(
    val id: String,
    val countryCode: String,
    val flagEmoji: String,
    val locationName: String,
    val host: String,
    val port: Int,
    val protocol: ProxyProtocol,
    val pingMs: Int,
    val timezone: String,
    val language: String,
    val latitude: Double,
    val longitude: Double,
    val source: String = "Live Pool",
    val liveMeasured: Boolean = true,
    val anonymityLevel: String = "ELITE",
    val residential: Boolean = false,
    val exitIp: String = "",
    val isp: String = "",
    val verifiedAtEpochMs: Long = System.currentTimeMillis()
)

data class BrowserTabState(
    val tabId: String,
    val title: String = "New Tab",
    val url: String = "about:blank",
    val loading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false
)

data class ProfileSecrets(
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val sessionNotes: String = "",
    val cookiesJson: String = "[]"
)

data class ApiLogEntry(
    val timestamp: String,
    val method: String,
    val path: String,
    val statusCode: Int,
    val detail: String
)
