package com.example.engine

import android.net.Uri
import android.webkit.WebResourceResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Built-in Ad, Tracker, Telemetry & Fingerprinting Blocker for Android WebView.
 */
class AdBlockEngine {

    private val blockedCounter = AtomicInteger(0)
    private val _blockedCount = MutableStateFlow(0)
    val blockedCount: StateFlow<Int> = _blockedCount.asStateFlow()

    private val customDomains: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val _customBlockedDomains = MutableStateFlow<List<String>>(emptyList())
    val customBlockedDomains: StateFlow<List<String>> = _customBlockedDomains.asStateFlow()

    fun addCustomDomain(domain: String) {
        val cleaned = domain.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .removePrefix("www.")
        if (cleaned.length in 3..120 && cleaned.contains(".")) {
            customDomains.add(cleaned)
            _customBlockedDomains.value = customDomains.sorted()
        }
    }

    fun removeCustomDomain(domain: String) {
        customDomains.remove(domain)
        _customBlockedDomains.value = customDomains.sorted()
    }

    fun resetCounter() {
        blockedCounter.set(0)
        _blockedCount.value = 0
    }

    fun shouldBlock(url: String?, enabled: Boolean): Boolean {
        if (!enabled || url.isNullOrBlank()) return false
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path?.lowercase().orEmpty()

        if (matchesHost(host, BUILT_IN_BLOCKED_DOMAINS) || matchesHost(host, customDomains)) {
            _blockedCount.value = blockedCounter.incrementAndGet()
            return true
        }

        if (BLOCKED_PATH_SEGMENTS.any { path.contains(it) }) {
            _blockedCount.value = blockedCounter.incrementAndGet()
            return true
        }

        return false
    }

    fun emptyBlockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        204,
        "Blocked by Phantom AdBlock",
        mapOf("X-Phantom-Blocked" to "true"),
        ByteArrayInputStream(ByteArray(0))
    )

    fun cosmeticFilterScript(): String = """
        (function(){
            try {
                if (document.getElementById('__phantom_adblock_css')) return;
                const style = document.createElement('style');
                style.id = '__phantom_adblock_css';
                style.textContent = `
                    iframe[src*="doubleclick"], iframe[src*="googlesyndication"],
                    ins.adsbygoogle, [id^="google_ads_"], [class*="ad-banner"],
                    [class*="ad-container"], [data-ad-slot], .sponsored-ad,
                    .outbrain-widget, .taboola-widget { display: none !important; visibility: hidden !important; }
                `;
                (document.head || document.documentElement).appendChild(style);
            } catch(e) {}
        })();
    """.trimIndent()

    private fun matchesHost(host: String, domainSet: Set<String>): Boolean {
        if (host in domainSet) return true
        var idx = host.indexOf('.')
        while (idx != -1 && idx + 1 < host.length) {
            val parent = host.substring(idx + 1)
            if (parent in domainSet) return true
            idx = host.indexOf('.', idx + 1)
        }
        return false
    }

    companion object {
        private val BLOCKED_PATH_SEGMENTS = listOf(
            "/pagead/", "/adservice/", "/ads/js/", "/gtag/js", "/fbevents.js",
            "/analytics.js", "/fingerprint2", "/fpjs", "/prebid", "/adsense"
        )

        private val BUILT_IN_BLOCKED_DOMAINS = setOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "google-analytics.com", "googletagmanager.com", "googletagservices.com",
            "adservice.google.com", "pagead2.googlesyndication.com", "tpc.googlesyndication.com",
            "ads.youtube.com", "adclick.g.doubleclick.net", "stats.g.doubleclick.net",
            "connect.facebook.net", "pixel.facebook.com", "an.facebook.com",
            "ads-twitter.com", "analytics.twitter.com", "static.ads-twitter.com",
            "ads.linkedin.com", "px.ads.linkedin.com", "snap.licdn.com",
            "adnxs.com", "ib.adnxs.com", "taboola.com", "cdn.taboola.com",
            "outbrain.com", "widgets.outbrain.com", "criteo.com", "criteo.net",
            "rubiconproject.com", "pubmatic.com", "openx.net", "casalemedia.com",
            "adsrvr.org", "match.adsrvr.org", "scorecardresearch.com", "quantserve.com",
            "quantcount.com", "hotjar.com", "static.hotjar.com", "script.hotjar.com",
            "mixpanel.com", "api.mixpanel.com", "cdn.mxpnl.com", "segment.io",
            "api.segment.io", "cdn.segment.com", "amplitude.com", "api.amplitude.com",
            "clarity.ms", "bat.bing.com", "ads.bing.com", "amazon-adsystem.com",
            "aax.amazon-adsystem.com", "fls-na.amazon.com", "advertising.com",
            "adroll.com", "d.adroll.com", "s.adroll.com", "smartadserver.com",
            "bidswitch.net", "contextweb.com", "demdex.net", "omtrdc.net",
            "2o7.net", "everesttech.net", "krxd.net", "bluekai.com", "exelator.com",
            "rlcdn.com", "tapad.com", "sharethrough.com", "indexww.com",
            "lijit.com", "sovrn.com", "triplelift.com", "33across.com",
            "yieldmo.com", "teads.tv", "gumgum.com", "kargo.com", "spotxchange.com",
            "moatads.com", "doubleverify.com", "adsafeprotected.com", "iasds01.com",
            "chartbeat.com", "chartbeat.net", "parsely.com", "newrelic.com",
            "bam.nr-data.net", "js-agent.newrelic.com", "bugsnag.com", "sentry.io",
            "fullstory.com", "rs.fullstory.com", "logrocket.com", "cdn.logrocket.io",
            "mouseflow.com", "crazyegg.com", "optimizely.com", "cdn.optimizely.com",
            "vwo.com", "dev.visualwebsiteoptimizer.com", "kissmetrics.com",
            "heapanalytics.com", "cdn.heapanalytics.com", "pendo.io", "intercom.io",
            "hubspot.com", "js.hs-analytics.net", "js.hsadspixel.net", "track.hubspot.com",
            "marketo.net", "munchkin.marketo.net", "pardot.com", "pi.pardot.com",
            "tiktok.com", "analytics.tiktok.com", "ads.tiktok.com", "business-api.tiktok.com",
            "ads.pinterest.com", "ct.pinterest.com", "trk.pinterest.com",
            "ads.reddit.com", "alb.reddit.com", "events.reddit.com",
            "fingerprintjs.com", "fpjs.io", "api.fpjs.io", "fpcdn.io",
            "perimeterx.net", "datadome.co", "js.datadome.co",
            "propellerads.com", "popads.net", "popcash.net", "revcontent.com",
            "mgid.com", "zergnet.com", "adcolony.com", "applovin.com",
            "unityads.unity3d.com", "vungle.com", "chartboost.com", "ironsrc.com",
            "mopub.com", "inmobi.com", "flurry.com", "appsflyer.com", "adjust.com",
            "branch.io", "app.link", "kochava.com", "singular.net", "onesignal.com",
            "braze.com", "leanplum.com", "clevertap.com", "urbanairship.com"
        )
    }
}
