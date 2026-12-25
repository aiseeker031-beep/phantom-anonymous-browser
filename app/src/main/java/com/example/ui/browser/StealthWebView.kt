package com.example.ui.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.BrowserProfile
import com.example.data.model.VpnNode
import com.example.engine.AdBlockEngine
import com.example.engine.CookieTransferCodec
import com.example.engine.FingerprintScriptEngine
import com.example.ui.viewmodel.WebViewCommand
import kotlinx.coroutines.flow.SharedFlow

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun StealthWebView(
    profile: BrowserProfile,
    activeVpn: VpnNode?,
    adBlockEngine: AdBlockEngine,
    commands: SharedFlow<WebViewCommand>,
    onStateChanged: (
        url: String?,
        title: String?,
        loading: Boolean,
        progress: Int,
        canGoBack: Boolean,
        canGoForward: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestProfile = remember { arrayOf(profile) }
    val latestVpn = remember { arrayOf(activeVpn) }
    latestProfile[0] = profile
    latestVpn[0] = activeVpn

    val webView = remember(context) {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                builtInZoomControls = true
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                setGeolocationEnabled(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = true
                }
                userAgentString = profile.fingerprintConfig.userAgent
            }

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString()
                    if (adBlockEngine.shouldBlock(reqUrl, latestProfile[0].adBlockEnabled)) {
                        return adBlockEngine.emptyBlockedResponse()
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        if (request.isRedirect) return false
                        val headers = FingerprintScriptEngine.buildRequestHeaders(
                            latestProfile[0],
                            latestVpn[0]
                        )
                        view?.loadUrl(url, headers)
                        return true
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    val script = FingerprintScriptEngine.buildStealthInjectionScript(
                        latestProfile[0],
                        latestVpn[0],
                        adBlockEngine
                    )
                    view?.evaluateJavascript(script, null)
                    onStateChanged(
                        url,
                        view?.title,
                        true,
                        18,
                        view?.canGoBack() ?: false,
                        view?.canGoForward() ?: false
                    )
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val script = FingerprintScriptEngine.buildStealthInjectionScript(
                        latestProfile[0],
                        latestVpn[0],
                        adBlockEngine
                    )
                    view?.evaluateJavascript(script, null)
                    onStateChanged(
                        url,
                        view?.title,
                        false,
                        100,
                        view?.canGoBack() ?: false,
                        view?.canGoForward() ?: false
                    )
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        onStateChanged(
                            request.url?.toString(),
                            view?.title,
                            false,
                            100,
                            view?.canGoBack() ?: false,
                            view?.canGoForward() ?: false
                        )
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    onStateChanged(
                        view?.url,
                        view?.title,
                        false,
                        100,
                        false,
                        false
                    )
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    onStateChanged(
                        view?.url,
                        view?.title,
                        newProgress < 100,
                        newProgress,
                        view?.canGoBack() ?: false,
                        view?.canGoForward() ?: false
                    )
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    onStateChanged(
                        view?.url,
                        title,
                        false,
                        100,
                        view?.canGoBack() ?: false,
                        view?.canGoForward() ?: false
                    )
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    // Geolocation coordinates are spoofed at JS API level; deny real device GPS
                    callback?.invoke(origin, false, false)
                }
            }
        }
    }

    // Keep User-Agent synchronized whenever profile changes
    LaunchedEffect(profile.fingerprintConfig.userAgent) {
        webView.settings.userAgentString = profile.fingerprintConfig.userAgent
    }

    LaunchedEffect(commands) {
        commands.collect { cmd ->
            when (cmd) {
                is WebViewCommand.LoadUrl -> {
                    webView.settings.userAgentString = latestProfile[0].fingerprintConfig.userAgent
                    val headers = FingerprintScriptEngine.buildRequestHeaders(
                        latestProfile[0],
                        latestVpn[0]
                    )
                    webView.loadUrl(cmd.url, headers)
                }
                is WebViewCommand.LoadDiagnostics -> {
                    webView.settings.userAgentString = latestProfile[0].fingerprintConfig.userAgent
                    webView.loadDataWithBaseURL(
                        "https://diagnostics.phantom.local/",
                        cmd.html,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
                WebViewCommand.GoBack -> if (webView.canGoBack()) webView.goBack()
                WebViewCommand.GoForward -> if (webView.canGoForward()) webView.goForward()
                WebViewCommand.Reload -> webView.reload()
                is WebViewCommand.EvaluateJs -> webView.evaluateJavascript(cmd.script, null)
                is WebViewCommand.PurgeAndReset -> {
                    webView.clearCache(true)
                    webView.clearFormData()
                    webView.clearHistory()
                    WebStorage.getInstance().deleteAllData()
                    CookieTransferCodec.clearAllWebViewCookies {
                        val entries = CookieTransferCodec.importAutoDetect(cmd.cookiesToRestoreJson)
                        if (entries.isNotEmpty()) {
                            CookieTransferCodec.applyCookiesToWebView(entries)
                        }
                    }
                    webView.loadUrl("about:blank")
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier
    )
}
