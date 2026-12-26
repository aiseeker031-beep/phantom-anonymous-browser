package com.example.ui.viewmodel

import android.content.Intent
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.crypto.StealthCryptoManager
import com.example.data.local.LocalProfileStore
import com.example.data.model.ApiLogEntry
import com.example.data.model.BrowserBookmark
import com.example.data.model.BrowserProfile
import com.example.data.model.BrowserTabState
import com.example.data.model.FingerprintConfig
import com.example.data.model.NetworkMaskConfig
import com.example.data.model.OsPreset
import com.example.data.model.ProfileExtension
import com.example.data.model.ShareRole
import com.example.data.model.SharedProfileGrant
import com.example.data.model.SyncedTab
import com.example.data.model.VaultBackupRecord
import com.example.data.model.VpnNode
import com.example.data.model.VpnProviderType
import com.example.engine.AdBlockEngine
import com.example.engine.AutomationBridge
import com.example.engine.CookieTransferCodec
import com.example.engine.FingerprintScriptEngine
import com.example.engine.FreeVpnProviderEngine
import com.example.engine.LocalAutomationServer
import com.example.engine.VpnCheckResult
import com.example.engine.VpnConnectOutcome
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
    private val localProfileStore: LocalProfileStore,
    private val cryptoManager: StealthCryptoManager,
    private val vpnEngine: FreeVpnProviderEngine,
    val adBlockEngine: AdBlockEngine
) : ViewModel() {

    private val localSecretsPassphrase = "phantom_local_hardware_vault"
    private var cookieRobotJob: Job? = null

    private val initialProfiles: List<BrowserProfile> = localProfileStore.loadProfilesSync()
    private val initialBackups: List<VaultBackupRecord> = localProfileStore.loadBackupsSync()
    private val initialShares: List<SharedProfileGrant> = localProfileStore.loadSharesSync()

    private val _profiles = MutableStateFlow(initialProfiles)
    private val _backups = MutableStateFlow(initialBackups)
    private val _teamShares = MutableStateFlow(initialShares)

    val profilesState: StateFlow<UiState<List<BrowserProfile>>> = _profiles
        .map<List<BrowserProfile>, UiState<List<BrowserProfile>>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(initialProfiles))

    val vaultBackupsState: StateFlow<UiState<List<VaultBackupRecord>>> = _backups
        .map<List<VaultBackupRecord>, UiState<List<VaultBackupRecord>>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(initialBackups))

    val teamSharesState: StateFlow<UiState<List<SharedProfileGrant>>> = _teamShares
        .map<List<SharedProfileGrant>, UiState<List<SharedProfileGrant>>> { UiState.Success(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Success(initialShares))

    // --- Active Profile & Tabs State ---

    private val _activeProfile = MutableStateFlow(initialProfiles.first())
    val activeProfile: StateFlow<BrowserProfile> = _activeProfile.asStateFlow()

    private val _tabs = MutableStateFlow(listOf(BrowserTabState(tabId = "tab_initial")))
    val tabs: StateFlow<List<BrowserTabState>> = _tabs.asStateFlow()

    private val _activeTabIndex = MutableStateFlow(0)
    val activeTabIndex: StateFlow<Int> = _activeTabIndex.asStateFlow()

    private val _addressBarInput = MutableStateFlow("")
    val addressBarInput: StateFlow<String> = _addressBarInput.asStateFlow()

    // --- Real Free VPN Providers (Cloudflare WARP WireGuard + VPNGate OpenVPN + Custom WG) ---

    private val _vpnNodes = MutableStateFlow<List<VpnNode>>(emptyList())
    val vpnNodes: StateFlow<List<VpnNode>> = _vpnNodes.asStateFlow()

    private val _vpnRefreshing = MutableStateFlow(false)
    val vpnRefreshing: StateFlow<Boolean> = _vpnRefreshing.asStateFlow()

    private val _vpnConnecting = MutableStateFlow(false)
    val vpnConnecting: StateFlow<Boolean> = _vpnConnecting.asStateFlow()

    private val _vpnScanStatus = MutableStateFlow("Measuring Cloudflare WARP & OpenVPN servers...")
    val vpnScanStatus: StateFlow<String> = _vpnScanStatus.asStateFlow()

    private val _activeVpnNode = MutableStateFlow<VpnNode?>(null)
    val activeVpnNode: StateFlow<VpnNode?> = _activeVpnNode.asStateFlow()

    private val _vpnPermissionIntent = MutableStateFlow<Intent?>(null)
    val vpnPermissionIntent: StateFlow<Intent?> = _vpnPermissionIntent.asStateFlow()

    private var pendingVpnNode: VpnNode? = null
    private var pendingCustomWgConf: String? = null

    // --- Sidebar & Workflow States ---

    private val _activeSection = MutableStateFlow(SidebarSection.NONE)
    val activeSection: StateFlow<SidebarSection> = _activeSection.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _vpnCheckResult = MutableStateFlow<VpnCheckResult?>(null)
    val vpnCheckResult: StateFlow<VpnCheckResult?> = _vpnCheckResult.asStateFlow()

    private val _dohCheckResult = MutableStateFlow<VpnCheckResult?>(null)
    val dohCheckResult: StateFlow<VpnCheckResult?> = _dohCheckResult.asStateFlow()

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
                return JSONArray().apply {
                    _profiles.value.forEach { p ->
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

    // --- Free VPN Provider Discovery & Native WireGuard / OpenVPN Tunnels ---

    fun refreshVpnLocations(silent: Boolean = false) {
        if (_vpnRefreshing.value) return
        viewModelScope.launch {
            _vpnRefreshing.value = true
            _vpnScanStatus.value = "Measuring Cloudflare WARP edges & OpenVPN relays..."
            val nodes = vpnEngine.fetchFreeVpnProviders(
                onProgress = { discoveredSoFar, status ->
                    if (discoveredSoFar.isNotEmpty()) {
                        _vpnNodes.value = discoveredSoFar
                    }
                    _vpnScanStatus.value = status
                }
            )
            _vpnNodes.value = nodes
            _vpnRefreshing.value = false
            if (!silent) {
                if (nodes.isNotEmpty()) {
                    val fastest = nodes.minByOrNull { it.pingMs }
                    postStatus("Loaded ${nodes.size} free VPN servers (fastest ${fastest?.pingMs ?: 0} ms)")
                } else {
                    postStatus("Could not reach Cloudflare/VPNGate — check internet and retry")
                }
            }
        }
    }

    fun connectVpnNode(node: VpnNode) {
        if (_vpnConnecting.value) return
        viewModelScope.launch {
            _vpnConnecting.value = true
            if (node.provider == VpnProviderType.CLOUDFLARE_WARP) {
                postStatus("Establishing Cloudflare WARP WireGuard tunnel...")
            }
            when (val outcome = vpnEngine.connectNode(node)) {
                is VpnConnectOutcome.PermissionRequired -> {
                    pendingVpnNode = node
                    pendingCustomWgConf = null
                    _vpnPermissionIntent.value = outcome.intent
                }
                is VpnConnectOutcome.Connected -> {
                    applyConnectedVpnState(outcome.node, outcome.detail)
                }
                is VpnConnectOutcome.ExternalOpenVpnLaunched -> {
                    applyConnectedVpnState(outcome.node, outcome.detail, reloadWebView = false)
                }
                is VpnConnectOutcome.Error -> {
                    _vpnCheckResult.value = VpnCheckResult(false, -1, outcome.message)
                    postStatus(outcome.message)
                }
            }
            _vpnConnecting.value = false
        }
    }

    fun connectCustomWireGuard(rawConf: String, saveToProfile: Boolean = true) {
        val cleaned = rawConf.trim()
        if (cleaned.isBlank()) {
            _vpnCheckResult.value = VpnCheckResult(false, -1, "Paste a valid WireGuard .conf first.")
            return
        }
        if (saveToProfile) {
            val current = _activeProfile.value
            val secrets = cryptoManager.decryptSecrets(current.encryptedSecrets, localSecretsPassphrase)
            val encrypted = cryptoManager.encryptSecrets(
                secrets.copy(customWireGuardConf = cleaned),
                localSecretsPassphrase
            )
            val nextNet = current.networkConfig.copy(preferredProvider = VpnProviderType.CUSTOM_WIREGUARD)
            persistActiveProfile(current.copy(network = nextNet.toMap(), encryptedSecrets = encrypted))
        }
        viewModelScope.launch {
            _vpnConnecting.value = true
            _vpnCheckResult.value = VpnCheckResult(true, 0, "Starting native WireGuard tunnel...")
            when (val outcome = vpnEngine.connectCustomWireGuard(cleaned, "Custom WireGuard")) {
                is VpnConnectOutcome.PermissionRequired -> {
                    pendingVpnNode = null
                    pendingCustomWgConf = cleaned
                    _vpnPermissionIntent.value = outcome.intent
                }
                is VpnConnectOutcome.Connected -> {
                    _vpnCheckResult.value = VpnCheckResult(true, outcome.node.pingMs, outcome.detail)
                    applyConnectedVpnState(outcome.node, outcome.detail)
                }
                is VpnConnectOutcome.ExternalOpenVpnLaunched -> {
                    _vpnCheckResult.value = VpnCheckResult(true, outcome.node.pingMs, outcome.detail)
                    applyConnectedVpnState(outcome.node, outcome.detail, reloadWebView = false)
                }
                is VpnConnectOutcome.Error -> {
                    _vpnCheckResult.value = VpnCheckResult(false, -1, outcome.message)
                    postStatus(outcome.message)
                }
            }
            _vpnConnecting.value = false
        }
    }

    fun loadSavedCustomWireGuardConf(): String {
        val current = _activeProfile.value
        return cryptoManager.decryptSecrets(current.encryptedSecrets, localSecretsPassphrase).customWireGuardConf
    }

    fun onVpnPermissionResult(granted: Boolean) {
        _vpnPermissionIntent.value = null
        val nodeToResume = pendingVpnNode
        val confToResume = pendingCustomWgConf
        pendingVpnNode = null
        pendingCustomWgConf = null

        if (!granted) {
            postStatus("Android VPN permission denied — tap any VPN server again to allow")
            return
        }
        when {
            nodeToResume != null -> connectVpnNode(nodeToResume)
            !confToResume.isNullOrBlank() -> connectCustomWireGuard(confToResume, saveToProfile = false)
        }
    }

    fun disconnectVpn() {
        viewModelScope.launch {
            vpnEngine.disconnectTunnel()
            _activeVpnNode.value = null
            _vpnCheckResult.value = null
            postStatus("VPN disconnected · Direct connection")
            if (currentTab().url != "about:blank") {
                _webViewCommands.tryEmit(WebViewCommand.Reload)
            }
        }
    }

    private fun applyConnectedVpnState(
        connectedNode: VpnNode,
        detail: String,
        reloadWebView: Boolean = true
    ) {
        _activeVpnNode.value = connectedNode
        val profile = _activeProfile.value
        val net = profile.networkConfig
        val updatedNet = if (net.autoGeoSync) {
            net.copy(
                preferredProvider = connectedNode.provider,
                timezone = connectedNode.timezone,
                language = connectedNode.language,
                latitude = connectedNode.latitude,
                longitude = connectedNode.longitude
            )
        } else {
            net.copy(preferredProvider = connectedNode.provider)
        }
        persistActiveProfile(profile.copy(network = updatedNet.toMap()))
        postStatus(detail)
        if (reloadWebView && currentTab().url != "about:blank") {
            _webViewCommands.tryEmit(WebViewCommand.Reload)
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
        persistActiveProfile(current.copy(osTarget = nextOs.name, fingerprint = nextFp.toMap()))
    }

    fun randomizeFingerprint(osPreset: OsPreset = _activeProfile.value.osPresetEnum) {
        val fresh = FingerprintConfig.randomizedFor(osPreset)
        persistActiveProfile(_activeProfile.value.copy(osTarget = osPreset.name, fingerprint = fresh.toMap()))
        postStatus("Randomized consistent ${osPreset.displayName} fingerprint")
    }

    fun updateNetworkConfig(
        transform: (NetworkMaskConfig) -> NetworkMaskConfig
    ) {
        val current = _activeProfile.value
        val nextNet = transform(current.networkConfig)
        persistActiveProfile(current.copy(network = nextNet.toMap()))
    }

    fun verifyDnsLeakProtection() {
        viewModelScope.launch {
            val doh = _activeProfile.value.networkConfig.dohProvider
            _dohCheckResult.value = VpnCheckResult(false, 0, "Testing encrypted DNS tunnel...")
            _dohCheckResult.value = vpnEngine.verifyDohLeakProtection(doh)
        }
    }

    // --- Strict Profile Isolation, Bulk Creation & Extensions ---

    fun switchProfile(target: BrowserProfile) {
        if (target.id == _activeProfile.value.id) return
        val outgoingId = _activeProfile.value.id

        if (outgoingId.isNotBlank()) {
            cryptoManager.saveIsolatedCookieSnapshot(outgoingId, exportCurrentCookiesJson())
        }

        _activeProfile.value = target
        val restoredTabs = target.syncedTabList.map {
            BrowserTabState(tabId = it.tabId.ifBlank { "tab_${UUID.randomUUID().toString().take(6)}" }, title = it.title, url = it.url)
        }.ifEmpty { listOf(BrowserTabState("tab_home")) }
        _tabs.value = restoredTabs
        _activeTabIndex.value = 0
        _addressBarInput.value = restoredTabs.first().url.takeIf { it != "about:blank" }.orEmpty()

        val incomingCookies = cryptoManager.loadIsolatedCookieSnapshot(target.id)
        _webViewCommands.tryEmit(WebViewCommand.PurgeAndReset(incomingCookies))

        postStatus("Switched to isolated profile: ${target.name}")
    }

    fun createSingleProfile(name: String, groupName: String, tagsCsv: String, osPreset: OsPreset) {
        viewModelScope.launch {
            val tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(10)
            val profile = BrowserProfile(
                id = "prof_${UUID.randomUUID().toString().take(10)}",
                name = name.trim().ifBlank { "Profile ${System.currentTimeMillis() % 1000}" },
                groupName = groupName.trim().ifBlank { "General" },
                tags = tags,
                osTarget = osPreset.name,
                fingerprint = FingerprintConfig.randomizedFor(osPreset).toMap()
            )
            val updated = _profiles.value + profile
            _profiles.value = updated
            localProfileStore.saveProfiles(updated)
            postStatus("Created isolated profile '${profile.name}'")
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
                    id = "prof_${UUID.randomUUID().toString().take(10)}",
                    name = "${prefix.trim().ifBlank { "Stealth" }} #$idx",
                    groupName = groupName.trim().ifBlank { "Bulk Batch" },
                    tags = tags,
                    osTarget = os.name,
                    fingerprint = FingerprintConfig.randomizedFor(os).toMap()
                )
            }
            val updated = _profiles.value + batch
            _profiles.value = updated
            localProfileStore.saveProfiles(updated)
            postStatus("Bulk created ${batch.size} isolated profiles")
        }
    }

    fun deleteProfile(profile: BrowserProfile) {
        val list = _profiles.value
        if (list.size <= 1) {
            postStatus("Keep at least one active profile")
            return
        }
        viewModelScope.launch {
            val updated = list.filterNot { it.id == profile.id }
            _profiles.value = updated
            if (_activeProfile.value.id == profile.id && updated.isNotEmpty()) {
                _activeProfile.value = updated.first()
            }
            localProfileStore.saveProfiles(updated)
            cryptoManager.purgeProfileStorage(profile.id)
            postStatus("Deleted profile '${profile.name}' & purged isolated storage")
        }
    }

    // --- Per-Profile Custom Extensions ---

    fun toggleExtension(extId: String) {
        val current = _activeProfile.value
        val next = current.extensionList.map { if (it.id == extId) it.copy(enabled = !it.enabled) else it }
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
        cryptoManager.saveIsolatedCookieSnapshot(_activeProfile.value.id.ifBlank { "default" }, json)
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
            cryptoManager.saveIsolatedCookieSnapshot(_activeProfile.value.id.ifBlank { "default" }, exportCurrentCookiesJson())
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
        if (automationServer.running.value) automationServer.stop() else automationServer.start()
    }

    fun runHeadlessFetchTest(url: String) {
        viewModelScope.launch {
            _headlessFetchOutput.value = "Running headless stealth fetch..."
            val result = automationServer.runHeadlessFetch(url)
            _headlessFetchOutput.value = result.toString(2)
        }
    }

    // --- E2EE Local & Portable Encrypted Vault Backup/Restore (Zero Cloud Account Needed) ---

    fun createEncryptedBackup(label: String, passphrase: String) {
        val profiles = _profiles.value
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
            val record = VaultBackupRecord(
                id = "bk_${UUID.randomUUID().toString().take(10)}",
                label = label.trim().ifBlank { "Encrypted Snapshot" },
                profileCount = profiles.size.toLong(),
                encryptedBlob = encrypted,
                checksumSha256 = checksum
            )
            val updated = listOf(record) + _backups.value
            _backups.value = updated
            localProfileStore.saveBackups(updated)
            postStatus("Saved AES-256-GCM encrypted backup (${profiles.size} profiles)")
        }
    }

    fun restoreEncryptedBackup(encryptedBlob: String, passphrase: String, label: String = "Imported Vault") {
        if (encryptedBlob.isBlank() || passphrase.length < 4) {
            postStatus("Provide both the encrypted backup string and passphrase")
            return
        }
        viewModelScope.launch(Dispatchers.Default) {
            val decrypted = cryptoManager.decryptFromCloud(encryptedBlob.trim(), passphrase)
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
                        id = "prof_${UUID.randomUUID().toString().take(10)}",
                        name = "${obj.optString("name", "Restored")} (Restored)",
                        groupName = obj.optString("groupName", "Restored"),
                        osTarget = os.name,
                        adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
                        fingerprint = FingerprintConfig.randomizedFor(os).toMap()
                    )
                )
            }
            val updated = _profiles.value + restored
            _profiles.value = updated
            localProfileStore.saveProfiles(updated)
            postStatus("Restored ${restored.size} encrypted profiles from '$label'")
        }
    }

    fun deleteVaultBackup(backupId: String) {
        viewModelScope.launch {
            val updated = _backups.value.filterNot { it.id == backupId }
            _backups.value = updated
            localProfileStore.saveBackups(updated)
            postStatus("Deleted encrypted vault snapshot")
        }
    }

    // --- Portable Redacted Team Collaboration & Role Permissions (Zero Account Needed) ---

    fun shareActiveProfile(memberLabel: String, role: ShareRole, notes: String) {
        val label = memberLabel.trim()
        if (label.isBlank()) {
            postStatus("Enter a teammate handle or alias")
            return
        }
        viewModelScope.launch {
            val profile = _activeProfile.value
            val shareId = "shr_${UUID.randomUUID().toString().take(10)}"
            val payload = JSONObject().apply {
                put("v", 1)
                put("profileName", profile.name)
                put("memberLabel", label)
                put("role", role.name)
                put("osTarget", profile.osPresetEnum.name)
                put("fingerprintSummary", profile.fingerprintSummary())
                put("proxyHostMasked", profile.maskedNetworkSummary())
                put("notes", notes.trim())
                put("credentialsRedacted", true)
            }.toString()
            val token = "PHANTOM-SHARE-v1:${Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}"

            val grant = SharedProfileGrant(
                id = shareId,
                profileId = profile.id,
                profileName = profile.name,
                memberLabel = label,
                role = role.name,
                osTarget = profile.osPresetEnum.name,
                fingerprintSummary = profile.fingerprintSummary(),
                proxyHostMasked = profile.maskedNetworkSummary(),
                notes = notes.trim(),
                credentialsRedacted = true,
                shareToken = token
            )
            val updated = listOf(grant) + _teamShares.value
            _teamShares.value = updated
            localProfileStore.saveShares(updated)
            postStatus("Created redacted ${role.label} share package for $label")
        }
    }

    fun importSharedProfileToken(rawToken: String) {
        val cleaned = rawToken.trim()
        if (!cleaned.startsWith("PHANTOM-SHARE-v1:")) {
            postStatus("Invalid share package — must start with PHANTOM-SHARE-v1:")
            return
        }
        viewModelScope.launch {
            try {
                val decoded = String(
                    Base64.decode(cleaned.removePrefix("PHANTOM-SHARE-v1:"), Base64.DEFAULT),
                    Charsets.UTF_8
                )
                val obj = JSONObject(decoded)
                val role = ShareRole.fromRaw(obj.optString("role"))
                val os = OsPreset.fromRaw(obj.optString("osTarget"))
                val grant = SharedProfileGrant(
                    id = "imp_${UUID.randomUUID().toString().take(10)}",
                    profileName = obj.optString("profileName", "Shared Profile"),
                    memberLabel = obj.optString("memberLabel", "Teammate"),
                    role = role.name,
                    osTarget = os.name,
                    fingerprintSummary = obj.optString("fingerprintSummary"),
                    proxyHostMasked = obj.optString("proxyHostMasked", "Credentials redacted"),
                    notes = obj.optString("notes"),
                    credentialsRedacted = true,
                    shareToken = cleaned
                )
                val updated = listOf(grant) + _teamShares.value
                _teamShares.value = updated
                localProfileStore.saveShares(updated)
                postStatus("Imported redacted share '${grant.profileName}' (${role.label})")
            } catch (_: Exception) {
                postStatus("Could not decode team share package")
            }
        }
    }

    fun updateTeamShareRole(shareId: String, newRole: ShareRole) {
        viewModelScope.launch {
            val updated = _teamShares.value.map {
                if (it.id == shareId) it.copy(role = newRole.name) else it
            }
            _teamShares.value = updated
            localProfileStore.saveShares(updated)
            postStatus("Updated team permission to ${newRole.label}")
        }
    }

    fun revokeTeamShare(shareId: String) {
        viewModelScope.launch {
            val updated = _teamShares.value.filterNot { it.id == shareId }
            _teamShares.value = updated
            localProfileStore.saveShares(updated)
            postStatus("Team share package revoked")
        }
    }

    fun launchSharedProfileSession(grant: SharedProfileGrant) {
        val os = OsPreset.fromRaw(grant.osTarget)
        val ephemeral = BrowserProfile(
            id = "shared_${grant.id}",
            name = "${grant.profileName} (${grant.shareRoleEnum.name})",
            groupName = "Team · ${grant.memberLabel}",
            osTarget = os.name,
            fingerprint = FingerprintConfig.randomizedFor(os).toMap()
        )
        _activeProfile.value = ephemeral
        closeSection()
        postStatus("Launched redacted team session: ${grant.profileName}")
    }

    // --- Helpers ---

    private fun persistActiveProfile(updated: BrowserProfile) {
        val stamped = updated.copy(updatedAtMs = System.currentTimeMillis())
        _activeProfile.value = stamped
        if (stamped.id.isNotBlank() && !stamped.id.startsWith("shared_")) {
            viewModelScope.launch {
                val nextList = _profiles.value.map { if (it.id == stamped.id) stamped else it }
                    .ifEmpty { listOf(stamped) }
                _profiles.value = nextList
                localProfileStore.saveProfiles(nextList)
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
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5000L
    }
}
