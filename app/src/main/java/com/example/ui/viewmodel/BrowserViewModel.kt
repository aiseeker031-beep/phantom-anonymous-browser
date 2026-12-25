package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.crypto.StealthCryptoManager
import com.example.data.firebase.PhantomCloudRepository
import com.example.data.local.LocalProfileStore
import com.example.data.model.ApiLogEntry
import com.example.data.model.BrowserBookmark
import com.example.data.model.BrowserProfile
import com.example.data.model.BrowserTabState
import com.example.data.model.FingerprintConfig
import com.example.data.model.NetworkMaskConfig
import com.example.data.model.OsPreset
import com.example.data.model.ProfileExtension
import com.example.data.model.ProfileSecrets
import com.example.data.model.ProxyProtocol
import com.example.data.model.ShareRole
import com.example.data.model.SharedProfileGrant
import com.example.data.model.SyncedTab
import com.example.data.model.VaultBackupRecord
import com.example.data.model.VpnNode
import com.example.engine.AdBlockEngine
import com.example.engine.AutomationBridge
import com.example.engine.CookieTransferCodec
import com.example.engine.FingerprintScriptEngine
import com.example.engine.FreeProxyVpnManager
import com.example.engine.LocalAutomationServer
import com.example.engine.ProxyCheckResult
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface WebViewCommand {
    data class LoadUrl(val url: String) : WebViewCommand
    data class LoadDiagnostics(val html: String) : WebViewCommand
    data object GoBack : WebViewCommand
    data object GoForward : WebViewCommand
    data object Reload : WebViewCommand
    data class EvaluateJs(val script: String) : WebViewCommand
    data class PurgeAndReset(val cookiesToRestoreJson: String) : WebViewCommand
}

enum class SidebarSection {
    NONE,
    FINGERPRINT,
    NETWORK,
    PROFILES,
    AUTOMATION,
    TEAM,
    VAULT
}

class BrowserViewModel(
    private val cloudRepository: PhantomCloudRepository,
    private val localProfileStore: LocalProfileStore,
    private val cryptoManager: StealthCryptoManager,
    private val vpnManager: FreeProxyVpnManager,
    val adBlockEngine: AdBlockEngine,
    val currentUserId: String,
    val currentUserEmail: String
) : ViewModel() {

    val isCloudSignedIn: Boolean = currentUserId.isNotBlank()
    private val secretsKeyScope: String = currentUserId.ifBlank { "phantom_local_device_vault" }

    private var seededDefaultProfile = false
    private var cookieRobotJob: Job? = null

    private val initialLocalProfiles: List<BrowserProfile> =
        if (!isCloudSignedIn) localProfileStore.loadProfilesSync() else emptyList()

    private val _localProfiles = MutableStateFlow(initialLocalProfiles)

    // --- Active Profile & Tabs State (initialized before stream bindings) ---

    private val _activeProfileId = MutableStateFlow(initialLocalProfiles.firstOrNull()?.id.orEmpty())
    private val _activeProfile = MutableStateFlow(
        initialLocalProfiles.firstOrNull() ?: BrowserProfile(ownerId = currentUserId.ifBlank { "local_anonymous" })
    )
    val activeProfile: StateFlow<BrowserProfile> = _activeProfile.asStateFlow()

    // --- Profiles & Cloud Streams (Zero Firestore listeners when browsing anonymously) ---

    val profilesState: StateFlow<UiState<List<BrowserProfile>>> =
        if (isCloudSignedIn) {
            cloudRepository.observeProfiles(currentUserId)
                .map<List<BrowserProfile>, UiState<List<BrowserProfile>>> { list ->
                    if (list.isEmpty() && !seededDefaultProfile) {
                        seededDefaultProfile = true
                        viewModelScope.launch {
                            cloudRepository.createProfile(
                                BrowserProfile(
                                    ownerId = currentUserId,
                                    name = "Stealth Default",
                                    groupName = "Core",
                                    tags = listOf("default", "clean")
                                )
                            )
                        }
                    } else if (list.isNotEmpty()) {
                        val activeId = _activeProfileId.value
                        val matched = list.firstOrNull { it.id == activeId } ?: list.first()
                        if (activeId != matched.id) {
                            _activeProfileId.value = matched.id
                        }
                        _activeProfile.value = matched
                    }
                    UiState.Success(list)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing profiles", rootError)
                    emit(UiState.Error(rootError.message ?: "Failed to sync profiles"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)
        } else {
            _localProfiles
                .map<List<BrowserProfile>, UiState<List<BrowserProfile>>> { UiState.Success(it) }
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                    UiState.Success(initialLocalProfiles)
                )
        }

    val vaultBackupsState: StateFlow<UiState<List<VaultBackupRecord>>> =
        if (isCloudSignedIn) {
            cloudRepository.observeVaultBackups(currentUserId)
                .map<List<VaultBackupRecord>, UiState<List<VaultBackupRecord>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load backups"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)
        } else {
            flowOf<UiState<List<VaultBackupRecord>>>(UiState.Success(emptyList()))
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(emptyList()))
        }

    val ownedSharesState: StateFlow<UiState<List<SharedProfileGrant>>> =
        if (isCloudSignedIn) {
            cloudRepository.observeOwnedShares(currentUserId)
                .map<List<SharedProfileGrant>, UiState<List<SharedProfileGrant>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load team shares"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)
        } else {
            flowOf<UiState<List<SharedProfileGrant>>>(UiState.Success(emptyList()))
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(emptyList()))
        }

    val receivedSharesState: StateFlow<UiState<List<SharedProfileGrant>>> =
        if (isCloudSignedIn && currentUserEmail.isNotBlank()) {
            cloudRepository.observeReceivedShares(currentUserEmail)
                .map<List<SharedProfileGrant>, UiState<List<SharedProfileGrant>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load shared profiles"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)
        } else {
            flowOf<UiState<List<SharedProfileGrant>>>(UiState.Success(emptyList()))
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(emptyList()))
        }

    private val _tabs = MutableStateFlow(listOf(BrowserTabState(tabId = "tab_initial")))
    val tabs: StateFlow<List<BrowserTabState>> = _tabs.asStateFlow()

    private val _activeTabIndex = MutableStateFlow(0)
    val activeTabIndex: StateFlow<Int> = _activeTabIndex.asStateFlow()

    private val _addressBarInput = MutableStateFlow("")
    val addressBarInput: StateFlow<String> = _addressBarInput.asStateFlow()

    // --- Auto-Refreshing Free VPN Proxy State ---

    private val _vpnNodes = MutableStateFlow<List<VpnNode>>(emptyList())
    val vpnNodes: StateFlow<List<VpnNode>> = _vpnNodes.asStateFlow()

    private val _vpnRefreshing = MutableStateFlow(false)
    val vpnRefreshing: StateFlow<Boolean> = _vpnRefreshing.asStateFlow()

    private val _vpnScanStatus = MutableStateFlow("Scanning residential & elite proxy providers...")
    val vpnScanStatus: StateFlow<String> = _vpnScanStatus.asStateFlow()

    private val _activeVpnNode = MutableStateFlow<VpnNode?>(null)
    val activeVpnNode: StateFlow<VpnNode?> = _activeVpnNode.asStateFlow()

    // --- Sidebar & Workflow States ---

    private val _activeSection = MutableStateFlow(SidebarSection.NONE)
    val activeSection: StateFlow<SidebarSection> = _activeSection.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _proxyCheckResult = MutableStateFlow<ProxyCheckResult?>(null)
    val proxyCheckResult: StateFlow<ProxyCheckResult?> = _proxyCheckResult.asStateFlow()

    private val _dohCheckResult = MutableStateFlow<ProxyCheckResult?>(null)
    val dohCheckResult: StateFlow<ProxyCheckResult?> = _dohCheckResult.asStateFlow()

    private val _cookieRobotRunning = MutableStateFlow(false)
    val cookieRobotRunning: StateFlow<Boolean> = _cookieRobotRunning.asStateFlow()

    private val _cookieRobotProgress = MutableStateFlow("")
    val cookieRobotProgress: StateFlow<String> = _cookieRobotProgress.asStateFlow()

    private val _headlessFetchOutput = MutableStateFlow<String?>(null)
    val headlessFetchOutput: StateFlow<String?> = _headlessFetchOutput.asStateFlow()

    private val _darkTheme = MutableStateFlow(true)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _webViewCommands = MutableSharedFlow<WebViewCommand>(extraBufferCapacity = 16)
    val webViewCommands: SharedFlow<WebViewCommand> = _webViewCommands.asSharedFlow()

    // --- Embedded Local REST Automation Server ---

    val automationServer: LocalAutomationServer = LocalAutomationServer(
        scope = viewModelScope,
        bridge = object : AutomationBridge {
            override fun currentStatusJson(): JSONObject {
                val tab = currentTab()
                return JSONObject().apply {
                    put("app", "Phantom Stealth Browser")
                    put("activeProfileId", _activeProfile.value.id)
                    put("activeProfileName", _activeProfile.value.name)
                    put("osTarget", _activeProfile.value.osPresetEnum.name)
                    put("vpnConnected", _activeVpnNode.value != null)
                    put("vpnLocation", _activeVpnNode.value?.locationName ?: "Direct")
                    put("vpnPingMs", _activeVpnNode.value?.pingMs ?: 0)
                    put("adBlockEnabled", _activeProfile.value.adBlockEnabled)
                    put("adsBlocked", adBlockEngine.blockedCount.value)
                    put("activeTabUrl", tab.url)
                    put("openTabCount", _tabs.value.size)
                }
            }

            override fun profilesJson(): JSONArray {
                val list = (profilesState.value as? UiState.Success)?.data.orEmpty()
                return JSONArray().apply {
                    list.forEach { p ->
                        put(
                            JSONObject().apply {
                                put("id", p.id)
                                put("name", p.name)
                                put("group", p.groupName)
                                put("osTarget", p.osPresetEnum.name)
                                put("fingerprint", p.fingerprintSummary())
                            }
                        )
                    }
                }
            }

            override fun navigateFromApi(url: String) {
                navigateTo(url)
            }

            override fun executeJsFromApi(script: String) {
                _webViewCommands.tryEmit(WebViewCommand.EvaluateJs(script))
            }

            override fun currentCookiesJson(): String = exportCurrentCookiesJson()

            override fun activeProfile(): BrowserProfile = _activeProfile.value

            override fun activeVpnNode(): VpnNode? = _activeVpnNode.value
        }
    )

    val automationRunning: StateFlow<Boolean> = automationServer.running
    val automationPort: StateFlow<Int> = automationServer.port
    val automationLogs: StateFlow<List<ApiLogEntry>> = automationServer.logs

    init {
        // Auto-refresh & strictly verify working residential/elite proxies every time browser starts
        refreshVpnLocations(silent = true)
    }

    fun currentTab(): BrowserTabState {
        val list = _tabs.value
        val idx = _activeTabIndex.value.coerceIn(0, (list.size - 1).coerceAtLeast(0))
        return list.getOrElse(idx) { BrowserTabState("tab_fallback") }
    }

    fun openSection(section: SidebarSection) {
        _activeSection.value = section
    }

    fun closeSection() {
        _activeSection.value = SidebarSection.NONE
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun toggleTheme() {
        _darkTheme.value = !_darkTheme.value
    }

    private fun postStatus(msg: String) {
        _statusBanner.value = msg
    }

    // --- VPN Auto-Refresh & Strictly Verified Proxy Routing ---

    fun refreshVpnLocations(silent: Boolean = false) {
        if (_vpnRefreshing.value) return
        viewModelScope.launch {
            _vpnRefreshing.value = true
            _vpnNodes.value = emptyList()
            _vpnScanStatus.value = "Fetching residential & elite proxy providers..."
            val nodes = vpnManager.fetchVerifiedWorkingProxies(
                maxVerified = 8,
                onProgress = { verifiedSoFar, status ->
                    _vpnNodes.value = verifiedSoFar
                    _vpnScanStatus.value = status
                }
            )
            _vpnNodes.value = nodes
            _vpnRefreshing.value = false
            if (!silent) {
                if (nodes.isNotEmpty()) {
                    postStatus("Found ${nodes.size} fast working proxies (fastest ${nodes.first().pingMs} ms)")
                } else {
                    postStatus("No working anonymous proxies found right now — tap refresh to retry")
                }
            }
        }
    }

    fun connectVpnNode(node: VpnNode) {
        viewModelScope.launch {
            val ageMs = System.currentTimeMillis() - node.verifiedAtEpochMs
            val liveNode = if (ageMs > 90_000L) {
                postStatus("Re-verifying ${node.locationName} tunnel...")
                val checked = vpnManager.verifyNodeStillAlive(node)
                if (checked == null) {
                    // Proxy went offline since last scan — immediately remove dead node!
                    _vpnNodes.value = _vpnNodes.value.filterNot { it.id == node.id }
                    postStatus("${node.locationName} went offline and was removed — select another verified proxy")
                    return@launch
                }
                _vpnNodes.value = _vpnNodes.value.map { if (it.id == node.id) checked else it }
                checked
            } else {
                node
            }

            _activeVpnNode.value = liveNode
            val profile = _activeProfile.value
            val net = profile.networkConfig
            val updatedNet = if (net.autoGeoSync) {
                net.copy(
                    timezone = liveNode.timezone,
                    language = liveNode.language,
                    latitude = liveNode.latitude,
                    longitude = liveNode.longitude
                )
            } else {
                net
            }
            val updatedProfile = profile.copy(network = updatedNet.toMap())
            persistActiveProfile(updatedProfile)

            vpnManager.applyWebViewProxy(liveNode.protocol, liveNode.host, liveNode.port) { ok, msg ->
                val tier = if (liveNode.residential) "RES·${liveNode.anonymityLevel}" else liveNode.anonymityLevel
                val syncNote = if (net.autoGeoSync) " · TZ/Geo synced" else ""
                if (ok) {
                    postStatus("VPN Live: ${liveNode.flagEmoji} ${liveNode.locationName} (${liveNode.pingMs} ms · $tier)$syncNote")
                } else {
                    postStatus("Proxy warning: $msg")
                }
                if (currentTab().url != "about:blank") {
                    _webViewCommands.tryEmit(WebViewCommand.Reload)
                }
            }
        }
    }

    fun disconnectVpn() {
        _activeVpnNode.value = null
        vpnManager.clearWebViewProxy {
            postStatus("VPN disconnected · Direct connection")
            if (currentTab().url != "about:blank") {
                _webViewCommands.tryEmit(WebViewCommand.Reload)
            }
        }
    }

    // --- Browser Navigation & Multi-Tab Management ---

    fun updateAddressBarText(text: String) {
        _addressBarInput.value = text
    }

    fun navigateTo(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return

        if (trimmed.equals("phantom://diagnostics", ignoreCase = true) ||
            trimmed.equals("about:stealth", ignoreCase = true)
        ) {
            val html = FingerprintScriptEngine.buildDiagnosticsHtml(_activeProfile.value, _activeVpnNode.value)
            updateCurrentTab {
                it.copy(url = "phantom://diagnostics", title = "Stealth Diagnostics", loading = false, progress = 100)
            }
            _addressBarInput.value = "phantom://diagnostics"
            _webViewCommands.tryEmit(WebViewCommand.LoadDiagnostics(html))
            return
        }

        val resolvedUrl = resolveInputToUrl(trimmed)
        _addressBarInput.value = resolvedUrl
        updateCurrentTab { it.copy(url = resolvedUrl, loading = true, progress = 12) }
        _webViewCommands.tryEmit(WebViewCommand.LoadUrl(resolvedUrl))
    }

    fun goBack() {
        _webViewCommands.tryEmit(WebViewCommand.GoBack)
    }

    fun goForward() {
        _webViewCommands.tryEmit(WebViewCommand.GoForward)
    }

    fun reloadPage() {
        val url = currentTab().url
        if (url == "phantom://diagnostics") {
            navigateTo("phantom://diagnostics")
        } else if (url != "about:blank") {
            _webViewCommands.tryEmit(WebViewCommand.Reload)
        }
    }

    fun addNewTab(url: String = "about:blank") {
        val newTab = BrowserTabState(
            tabId = "tab_${UUID.randomUUID().toString().take(8)}",
            title = if (url == "about:blank") "New Tab" else url,
            url = url
        )
        val updated = _tabs.value + newTab
        _tabs.value = updated
        _activeTabIndex.value = updated.lastIndex
        _addressBarInput.value = if (url == "about:blank") "" else url
        if (url != "about:blank") {
            navigateTo(url)
        }
        syncTabsToActiveProfile()
    }

    fun selectTab(index: Int) {
        val list = _tabs.value
        if (index !in list.indices) return
        _activeTabIndex.value = index
        val target = list[index]
        _addressBarInput.value = if (target.url == "about:blank") "" else target.url
        if (target.url == "phantom://diagnostics") {
            val html = FingerprintScriptEngine.buildDiagnosticsHtml(_activeProfile.value, _activeVpnNode.value)
            _webViewCommands.tryEmit(WebViewCommand.LoadDiagnostics(html))
        } else if (target.url != "about:blank") {
            _webViewCommands.tryEmit(WebViewCommand.LoadUrl(target.url))
        }
    }

    fun closeTab(index: Int) {
        val list = _tabs.value.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        if (list.isEmpty()) {
            list.add(BrowserTabState(tabId = "tab_${UUID.randomUUID().toString().take(8)}"))
        }
        _tabs.value = list
        val newIdx = _activeTabIndex.value.coerceIn(0, list.lastIndex)
        _activeTabIndex.value = newIdx
        val target = list[newIdx]
        _addressBarInput.value = if (target.url == "about:blank") "" else target.url
        syncTabsToActiveProfile()
    }

    fun burnSession() {
        CookieTransferCodec.clearAllWebViewCookies()
        adBlockEngine.resetCounter()
        _tabs.value = listOf(BrowserTabState(tabId = "tab_${UUID.randomUUID().toString().take(8)}"))
        _activeTabIndex.value = 0
        _addressBarInput.value = ""
        _webViewCommands.tryEmit(WebViewCommand.PurgeAndReset("[]"))
        postStatus("Session burned · Cookies, cache & tabs wiped")
    }

    fun onWebViewStateChanged(
        url: String?,
        title: String?,
        loading: Boolean,
        progress: Int,
        canGoBack: Boolean,
        canGoForward: Boolean
    ) {
        val current = currentTab()
        val effectiveUrl = when {
            current.url == "phantom://diagnostics" && (url == null || url.startsWith("about:") || url.startsWith("data:")) -> "phantom://diagnostics"
            !url.isNullOrBlank() -> url
            else -> current.url
        }
        updateCurrentTab {
            it.copy(
                url = effectiveUrl,
                title = title?.takeIf { t -> t.isNotBlank() } ?: it.title,
                loading = loading,
                progress = progress,
                canGoBack = canGoBack,
                canGoForward = canGoForward
            )
        }
        if (effectiveUrl != "about:blank" && !effectiveUrl.startsWith("data:")) {
            _addressBarInput.value = effectiveUrl
        }
    }

    fun toggleAdBlock() {
        val updated = _activeProfile.value.copy(adBlockEnabled = !_activeProfile.value.adBlockEnabled)
        persistActiveProfile(updated)
        postStatus(if (updated.adBlockEnabled) "Built-in Ad & Tracker Blocker enabled" else "Ad Blocker paused")
    }

    fun bookmarkCurrentPage() {
        val tab = currentTab()
        if (tab.url == "about:blank") return
        val existing = _activeProfile.value.bookmarkList
        if (existing.any { it.url == tab.url }) {
            postStatus("Already bookmarked in ${_activeProfile.value.name}")
            return
        }
        val updated = _activeProfile.value.copy(
            bookmarks = (existing + BrowserBookmark(tab.title.take(50), tab.url)).take(50).map { it.toMap() }
        )
        persistActiveProfile(updated)
        postStatus("Bookmarked to ${_activeProfile.value.name}")
    }

    // --- Fingerprint & Network Masking Updates ---

    fun updateFingerprint(osPreset: OsPreset? = null, transform: (FingerprintConfig) -> FingerprintConfig) {
        val current = _activeProfile.value
        val nextOs = osPreset ?: current.osPresetEnum
        val nextFp = transform(current.fingerprintConfig)
        val updated = current.copy(
            osTarget = nextOs.name,
            fingerprint = nextFp.toMap()
        )
        persistActiveProfile(updated)
    }

    fun randomizeFingerprint(osPreset: OsPreset = _activeProfile.value.osPresetEnum) {
        val fresh = FingerprintConfig.randomizedFor(osPreset)
        val updated = _activeProfile.value.copy(
            osTarget = osPreset.name,
            fingerprint = fresh.toMap()
        )
        persistActiveProfile(updated)
        postStatus("Randomized consistent ${osPreset.displayName} fingerprint")
    }

    fun updateNetworkConfig(
        transform: (NetworkMaskConfig) -> NetworkMaskConfig,
        proxyUser: String? = null,
        proxyPass: String? = null
    ) {
        val current = _activeProfile.value
        val nextNet = transform(current.networkConfig)
        var nextEncrypted = current.encryptedSecrets
        if (proxyUser != null || proxyPass != null) {
            val existingSecrets = cryptoManager.decryptSecrets(current.encryptedSecrets, secretsKeyScope)
            val merged = existingSecrets.copy(
                proxyUsername = proxyUser ?: existingSecrets.proxyUsername,
                proxyPassword = proxyPass ?: existingSecrets.proxyPassword
            )
            nextEncrypted = cryptoManager.encryptSecrets(merged, secretsKeyScope)
        }
        val updated = current.copy(
            network = nextNet.toMap(),
            encryptedSecrets = nextEncrypted
        )
        persistActiveProfile(updated)

        // Apply per-profile proxy directly to WebView if configured
        if (nextNet.proxyProtocol != ProxyProtocol.DIRECT && nextNet.proxyHost.isNotBlank() && nextNet.proxyPort in 1..65535) {
            vpnManager.applyWebViewProxy(nextNet.proxyProtocol, nextNet.proxyHost, nextNet.proxyPort) { _, msg ->
                postStatus(msg)
            }
        } else if (_activeVpnNode.value == null) {
            vpnManager.clearWebViewProxy()
        }
    }

    fun testCustomProxy(protocol: ProxyProtocol, host: String, port: Int) {
        viewModelScope.launch {
            _proxyCheckResult.value = ProxyCheckResult(false, 0, "Testing ${protocol.name} $host:$port...")
            _proxyCheckResult.value = vpnManager.checkCustomProxy(protocol, host, port)
        }
    }

    fun verifyDnsLeakProtection() {
        viewModelScope.launch {
            val doh = _activeProfile.value.networkConfig.dohProvider
            _dohCheckResult.value = ProxyCheckResult(false, 0, "Testing encrypted DNS tunnel...")
            _dohCheckResult.value = vpnManager.verifyDohLeakProtection(doh)
        }
    }

    // --- Strict Profile Isolation, Bulk Creation & Extensions ---

    fun switchProfile(target: BrowserProfile) {
        if (target.id == _activeProfile.value.id) return
        val outgoingId = _activeProfile.value.id

        // 1. Save outgoing profile isolated cookies & local snapshot
        if (outgoingId.isNotBlank()) {
            val outgoingCookies = exportCurrentCookiesJson()
            cryptoManager.saveIsolatedCookieSnapshot(outgoingId, outgoingCookies)
        }

        // 2. Switch active profile & isolate WebView storage/cookies
        _activeProfileId.value = target.id
        _activeProfile.value = target

        val restoredTabs = target.syncedTabList.map {
            BrowserTabState(tabId = it.tabId.ifBlank { "tab_${UUID.randomUUID().toString().take(6)}" }, title = it.title, url = it.url)
        }.ifEmpty { listOf(BrowserTabState("tab_home")) }
        _tabs.value = restoredTabs
        _activeTabIndex.value = 0
        _addressBarInput.value = restoredTabs.first().url.takeIf { it != "about:blank" }.orEmpty()

        val incomingCookies = cryptoManager.loadIsolatedCookieSnapshot(target.id)
        _webViewCommands.tryEmit(WebViewCommand.PurgeAndReset(incomingCookies))

        // 3. Apply target profile's per-profile proxy if set
        val net = target.networkConfig
        if (net.proxyProtocol != ProxyProtocol.DIRECT && net.proxyHost.isNotBlank() && net.proxyPort in 1..65535) {
            _activeVpnNode.value = null
            vpnManager.applyWebViewProxy(net.proxyProtocol, net.proxyHost, net.proxyPort) { _, _ -> }
        } else if (_activeVpnNode.value == null) {
            vpnManager.clearWebViewProxy()
        }

        postStatus("Switched to isolated profile: ${target.name}")
    }

    fun createSingleProfile(name: String, groupName: String, tagsCsv: String, osPreset: OsPreset) {
        viewModelScope.launch {
            val tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(10)
            val profile = BrowserProfile(
                id = if (isCloudSignedIn) "" else "local_${UUID.randomUUID().toString().take(10)}",
                ownerId = currentUserId.ifBlank { "local_anonymous" },
                name = name.trim().ifBlank { "Profile ${System.currentTimeMillis() % 1000}" },
                groupName = groupName.trim().ifBlank { "General" },
                tags = tags,
                osTarget = osPreset.name,
                fingerprint = FingerprintConfig.randomizedFor(osPreset).toMap()
            )
            if (isCloudSignedIn) {
                val res = cloudRepository.createProfile(profile)
                if (res.isSuccess) {
                    postStatus("Created isolated profile '${profile.name}'")
                } else {
                    postStatus("Failed to create profile: ${res.exceptionOrNull()?.localizedMessage}")
                }
            } else {
                val updatedList = _localProfiles.value + profile
                _localProfiles.value = updatedList
                localProfileStore.saveProfiles(updatedList)
                postStatus("Created isolated local profile '${profile.name}'")
            }
        }
    }

    fun bulkCreateProfiles(prefix: String, groupName: String, tagsCsv: String, count: Int) {
        viewModelScope.launch {
            val safeCount = count.coerceIn(1, 25)
            val tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(10)
            val presets = OsPreset.entries
            val batch = (1..safeCount).map { idx ->
                val os = presets[(idx - 1) % presets.size]
                BrowserProfile(
                    id = if (isCloudSignedIn) "" else "local_${UUID.randomUUID().toString().take(10)}",
                    ownerId = currentUserId.ifBlank { "local_anonymous" },
                    name = "${prefix.trim().ifBlank { "Stealth" }} #$idx",
                    groupName = groupName.trim().ifBlank { "Bulk Batch" },
                    tags = tags,
                    osTarget = os.name,
                    fingerprint = FingerprintConfig.randomizedFor(os).toMap()
                )
            }
            if (isCloudSignedIn) {
                val res = cloudRepository.bulkCreateProfiles(batch)
                if (res.isSuccess) {
                    postStatus("Bulk created ${res.getOrDefault(safeCount)} isolated profiles")
                } else {
                    postStatus("Bulk creation failed: ${res.exceptionOrNull()?.localizedMessage}")
                }
            } else {
                val updatedList = _localProfiles.value + batch
                _localProfiles.value = updatedList
                localProfileStore.saveProfiles(updatedList)
                postStatus("Bulk created ${batch.size} isolated local profiles")
            }
        }
    }

    fun deleteProfile(profile: BrowserProfile) {
        val list = (profilesState.value as? UiState.Success)?.data.orEmpty()
        if (list.size <= 1) {
            postStatus("Keep at least one active profile")
            return
        }
        viewModelScope.launch {
            if (isCloudSignedIn) {
                val res = cloudRepository.deleteProfile(profile.id)
                if (res.isSuccess) {
                    cryptoManager.purgeProfileStorage(profile.id)
                    postStatus("Deleted profile '${profile.name}' & purged local storage")
                } else {
                    postStatus("Delete failed: ${res.exceptionOrNull()?.localizedMessage}")
                }
            } else {
                val updatedList = _localProfiles.value.filterNot { it.id == profile.id }
                _localProfiles.value = updatedList
                if (_activeProfile.value.id == profile.id && updatedList.isNotEmpty()) {
                    _activeProfileId.value = updatedList.first().id
                    _activeProfile.value = updatedList.first()
                }
                localProfileStore.saveProfiles(updatedList)
                cryptoManager.purgeProfileStorage(profile.id)
                postStatus("Deleted local profile '${profile.name}' & purged storage")
            }
        }
    }

    // --- Per-Profile Custom Extensions ---

    fun toggleExtension(extId: String) {
        val current = _activeProfile.value
        val next = current.extensionList.map {
            if (it.id == extId) it.copy(enabled = !it.enabled) else it
        }
        persistActiveProfile(current.copy(extensions = next.map { it.toMap() }))
    }

    fun addCustomExtension(name: String, description: String, script: String, css: String) {
        val current = _activeProfile.value
        val newExt = ProfileExtension(
            id = "ext_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { "Custom Extension" },
            description = description.trim().ifBlank { "Per-profile userscript" },
            enabled = true,
            script = script.trim(),
            css = css.trim()
        )
        val next = (current.extensionList + newExt).take(20)
        persistActiveProfile(current.copy(extensions = next.map { it.toMap() }))
        postStatus("Installed '${newExt.name}' to ${current.name} only")
    }

    fun removeExtension(extId: String) {
        val current = _activeProfile.value
        val next = current.extensionList.filterNot { it.id == extId }
        persistActiveProfile(current.copy(extensions = next.map { it.toMap() }))
    }

    // --- Cookie Import/Export & Automated Cookie Robot ---

    fun exportCurrentCookiesJson(): String {
        val trackedDomains = (
            _tabs.value.map { it.url } +
                _activeProfile.value.bookmarkList.map { it.url } +
                listOf("https://duckduckgo.com", "https://wikipedia.org", "https://bbc.com")
            ).filter { it.startsWith("http") }
        return CookieTransferCodec.captureWebViewCookies(trackedDomains)
    }

    fun exportCurrentCookiesNetscape(): String =
        CookieTransferCodec.exportAsNetscape(exportCurrentCookiesJson())

    fun importCookiesRaw(rawText: String): Int {
        val parsed = CookieTransferCodec.importAutoDetect(rawText)
        if (parsed.isEmpty()) {
            postStatus("No valid JSON or Netscape cookies found")
            return 0
        }
        CookieTransferCodec.applyCookiesToWebView(parsed)
        val json = CookieTransferCodec.entriesToJson(parsed)
        val pid = _activeProfile.value.id.ifBlank { "default" }
        cryptoManager.saveIsolatedCookieSnapshot(pid, json)
        postStatus("Imported ${parsed.size} cookies into ${_activeProfile.value.name}")
        return parsed.size
    }

    fun startCookieRobot(sitesCsv: String) {
        if (_cookieRobotRunning.value) return
        val sites = sitesCsv.split("\n", ",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { if (it.startsWith("http")) it else "https://$it" }
            .take(10)
        if (sites.isEmpty()) return

        cookieRobotJob?.cancel()
        cookieRobotJob = viewModelScope.launch {
            _cookieRobotRunning.value = true
            sites.forEachIndexed { idx, site ->
                _cookieRobotProgress.value = "Visiting (${idx + 1}/${sites.size}): $site"
                navigateTo(site)
                delay(2800L)
                _webViewCommands.tryEmit(
                    WebViewCommand.EvaluateJs("window.scrollBy({top: 260, behavior: 'smooth'});")
                )
                delay(1400L)
            }
            val pid = _activeProfile.value.id.ifBlank { "default" }
            cryptoManager.saveIsolatedCookieSnapshot(pid, exportCurrentCookiesJson())
            _cookieRobotRunning.value = false
            _cookieRobotProgress.value = "Warm-up complete (${sites.size} sites visited)"
            postStatus("Cookie Robot warmed ${sites.size} sites in ${_activeProfile.value.name}")
        }
    }

    fun stopCookieRobot() {
        cookieRobotJob?.cancel()
        _cookieRobotRunning.value = false
        _cookieRobotProgress.value = "Stopped"
    }

    // --- Human-Like Typing Simulation & Headless Automation ---

    fun triggerHumanTyping(text: String, minDelayMs: Int = 48, maxDelayMs: Int = 155) {
        if (text.isBlank()) {
            postStatus("Enter text to type with human-like cadence")
            return
        }
        val script = FingerprintScriptEngine.buildHumanTypingScript(text, minDelayMs, maxDelayMs)
        _webViewCommands.tryEmit(WebViewCommand.EvaluateJs(script))
        postStatus("Simulating human keystrokes (${text.length} chars) into active field")
    }

    fun toggleAutomationServer() {
        if (automationServer.running.value) {
            automationServer.stop()
        } else {
            automationServer.start()
        }
    }

    fun runHeadlessFetchTest(url: String) {
        viewModelScope.launch {
            _headlessFetchOutput.value = "Running headless stealth fetch..."
            val result = automationServer.runHeadlessFetch(url)
            _headlessFetchOutput.value = result.toString(2)
        }
    }

    // --- Encrypted Cloud Vault Backup & Restore ---

    fun createEncryptedCloudBackup(label: String, passphrase: String) {
        if (!isCloudSignedIn) {
            postStatus("Sign in with Google inside Cloud Vault to upload encrypted backups")
            return
        }
        val profiles = (profilesState.value as? UiState.Success)?.data.orEmpty()
        if (passphrase.length < 4) {
            postStatus("Use a vault passphrase of at least 4 characters")
            return
        }
        viewModelScope.launch(Dispatchers.Default) {
            val payloadArray = JSONArray()
            profiles.forEach { p ->
                payloadArray.put(
                    JSONObject().apply {
                        put("name", p.name)
                        put("groupName", p.groupName)
                        put("osTarget", p.osPresetEnum.name)
                        put("adBlockEnabled", p.adBlockEnabled)
                        put("fingerprint", JSONObject(p.fingerprintConfig.toMap()))
                        put("network", JSONObject(p.networkConfig.toMap()))
                    }
                )
            }
            val encrypted = cryptoManager.encryptForCloud(payloadArray.toString(), passphrase)
            val checksum = cryptoManager.sha256Hex(encrypted)
            val res = cloudRepository.saveVaultBackup(label, profiles.size, encrypted, checksum)
            if (res.isSuccess) {
                postStatus("Encrypted cloud backup saved (${profiles.size} profiles · AES-256-GCM)")
            } else {
                postStatus("Backup failed: ${res.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun restoreEncryptedCloudBackup(record: VaultBackupRecord, passphrase: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val decrypted = cryptoManager.decryptFromCloud(record.encryptedBlob, passphrase)
            if (decrypted == null) {
                postStatus("Decryption failed · Verify vault passphrase")
                return@launch
            }
            val arr = runCatching { JSONArray(decrypted) }.getOrNull()
            if (arr == null || arr.length() == 0) {
                postStatus("Backup archive is empty")
                return@launch
            }
            val restored = mutableListOf<BrowserProfile>()
            for (i in 0 until arr.length().coerceAtMost(25)) {
                val obj = arr.optJSONObject(i) ?: continue
                val os = OsPreset.fromRaw(obj.optString("osTarget"))
                restored.add(
                    BrowserProfile(
                        ownerId = currentUserId,
                        name = "${obj.optString("name", "Restored")} (Restored)",
                        groupName = obj.optString("groupName", "Restored"),
                        osTarget = os.name,
                        adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
                        fingerprint = FingerprintConfig.randomizedFor(os).toMap()
                    )
                )
            }
            val res = cloudRepository.bulkCreateProfiles(restored)
            if (res.isSuccess) {
                postStatus("Restored ${restored.size} encrypted profiles from '${record.label}'")
            } else {
                postStatus("Restore failed: ${res.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun deleteVaultBackup(backupId: String) {
        viewModelScope.launch {
            cloudRepository.deleteVaultBackup(backupId)
        }
    }

    // --- Team Collaboration & Role Permissions ---

    fun shareActiveProfile(memberEmail: String, role: ShareRole, notes: String) {
        if (!isCloudSignedIn) {
            postStatus("Sign in with Google inside Team Roles to share profiles")
            return
        }
        viewModelScope.launch {
            val res = cloudRepository.shareProfileWithMember(
                profile = _activeProfile.value,
                memberEmail = memberEmail,
                role = role,
                notes = notes
            )
            if (res.isSuccess) {
                postStatus("Shared '${_activeProfile.value.name}' (${role.label} · credentials redacted)")
            } else {
                postStatus("Share failed: ${res.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun updateTeamShareRole(shareId: String, newRole: ShareRole) {
        viewModelScope.launch {
            val res = cloudRepository.updateShareRole(shareId, newRole)
            if (res.isSuccess) {
                postStatus("Updated team permission to ${newRole.label}")
            } else {
                postStatus("Permission update failed: ${res.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun revokeTeamShare(shareId: String) {
        viewModelScope.launch {
            val res = cloudRepository.revokeShare(shareId)
            if (res.isSuccess) {
                postStatus("Team access revoked")
            }
        }
    }

    fun launchSharedProfileSession(grant: SharedProfileGrant) {
        val os = OsPreset.fromRaw(grant.osTarget)
        val ephemeral = BrowserProfile(
            id = "shared_${grant.id}",
            ownerId = currentUserId,
            name = "${grant.profileName} (${grant.shareRoleEnum.name})",
            groupName = "Shared by ${grant.ownerEmail}",
            osTarget = os.name,
            fingerprint = FingerprintConfig.randomizedFor(os).toMap()
        )
        _activeProfile.value = ephemeral
        _activeProfileId.value = ephemeral.id
        closeSection()
        postStatus("Launched redacted team session: ${grant.profileName}")
    }

    // --- Helpers ---

    private fun persistActiveProfile(updated: BrowserProfile) {
        _activeProfile.value = updated
        if (updated.id.isNotBlank() && !updated.id.startsWith("shared_")) {
            viewModelScope.launch {
                if (isCloudSignedIn) {
                    val res = cloudRepository.updateProfile(updated)
                    if (res.isFailure) {
                        Log.w(TAG, "Profile update failed", res.exceptionOrNull())
                    }
                } else {
                    val updatedList = _localProfiles.value.map {
                        if (it.id == updated.id) updated else it
                    }.ifEmpty { listOf(updated) }
                    _localProfiles.value = updatedList
                    localProfileStore.saveProfiles(updatedList)
                }
            }
        }
    }

    private fun syncTabsToActiveProfile() {
        val current = _activeProfile.value
        if (current.id.isBlank() || current.id.startsWith("shared_")) return
        val synced = _tabs.value.take(30).map { SyncedTab(it.tabId, it.title.take(80), it.url.take(300)).toMap() }
        persistActiveProfile(current.copy(openTabs = synced))
    }

    private fun updateCurrentTab(transform: (BrowserTabState) -> BrowserTabState) {
        val list = _tabs.value.toMutableList()
        val idx = _activeTabIndex.value.coerceIn(0, (list.size - 1).coerceAtLeast(0))
        if (idx in list.indices) {
            list[idx] = transform(list[idx])
            _tabs.value = list
        }
    }

    private fun resolveInputToUrl(input: String): String {
        val lower = input.lowercase()
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") -> input
            !input.contains(" ") && input.contains(".") -> "https://$input"
            else -> "https://duckduckgo.com/?q=${java.net.URLEncoder.encode(input, "UTF-8")}"
        }
    }

    override fun onCleared() {
        super.onCleared()
        cookieRobotJob?.cancel()
        automationServer.stop()
        vpnManager.clearWebViewProxy()
    }

    private companion object {
        const val TAG = "BrowserViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
