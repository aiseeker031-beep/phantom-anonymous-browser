package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.BrowserProfile
import com.example.data.model.BrowserTabState
import com.example.data.model.VpnNode
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.BrowserViewModel
import com.example.ui.viewmodel.SidebarSection
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhantomBrowserScreen(
    viewModel: BrowserViewModel,
    isSignedIn: Boolean,
    authBusy: Boolean,
    authError: String?,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit
) {
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val profilesState by viewModel.profilesState.collectAsStateWithLifecycle()
    val backupsState by viewModel.vaultBackupsState.collectAsStateWithLifecycle()
    val ownedSharesState by viewModel.ownedSharesState.collectAsStateWithLifecycle()
    val receivedSharesState by viewModel.receivedSharesState.collectAsStateWithLifecycle()

    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabIdx by viewModel.activeTabIndex.collectAsStateWithLifecycle()
    val addressInput by viewModel.addressBarInput.collectAsStateWithLifecycle()

    val vpnNodes by viewModel.vpnNodes.collectAsStateWithLifecycle()
    val vpnRefreshing by viewModel.vpnRefreshing.collectAsStateWithLifecycle()
    val vpnScanStatus by viewModel.vpnScanStatus.collectAsStateWithLifecycle()
    val activeVpn by viewModel.activeVpnNode.collectAsStateWithLifecycle()

    val adsBlocked by viewModel.adBlockEngine.blockedCount.collectAsStateWithLifecycle()
    val customBlockedDomains by viewModel.adBlockEngine.customBlockedDomains.collectAsStateWithLifecycle()

    val activeSection by viewModel.activeSection.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val proxyCheck by viewModel.proxyCheckResult.collectAsStateWithLifecycle()
    val dohCheck by viewModel.dohCheckResult.collectAsStateWithLifecycle()
    val cookieRobotRunning by viewModel.cookieRobotRunning.collectAsStateWithLifecycle()
    val cookieRobotProgress by viewModel.cookieRobotProgress.collectAsStateWithLifecycle()
    val automationRunning by viewModel.automationRunning.collectAsStateWithLifecycle()
    val automationPort by viewModel.automationPort.collectAsStateWithLifecycle()
    val automationLogs by viewModel.automationLogs.collectAsStateWithLifecycle()
    val headlessOutput by viewModel.headlessFetchOutput.collectAsStateWithLifecycle()
    val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()

    val currentTab = tabs.getOrElse(activeTabIdx) { BrowserTabState("tab_0") }

    var vpnMenuExpanded by remember { mutableStateOf(false) }
    var showTabsSheet by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    // Handle system back cleanly: close modal section -> close drawer -> close tabs sheet -> WebView back
    BackHandler(enabled = activeSection != SidebarSection.NONE || drawerState.isOpen || showTabsSheet || currentTab.canGoBack) {
        when {
            activeSection != SidebarSection.NONE -> viewModel.closeSection()
            drawerState.isOpen -> scope.launch { drawerState.close() }
            showTabsSheet -> showTabsSheet = false
            currentTab.canGoBack -> viewModel.goBack()
        }
    }

    // Right-hand side Stealth Sidebar Drawer (RTL layout direction flips drawer to slide from right edge)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen,
            drawerContent = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    StealthRightSidebar(
                        activeProfile = activeProfile,
                        activeVpn = activeVpn,
                        adsBlocked = adsBlocked,
                        isSignedIn = isSignedIn,
                        userEmail = viewModel.currentUserEmail,
                        darkTheme = darkTheme,
                        onSelectSection = { section ->
                            scope.launch { drawerState.close() }
                            viewModel.openSection(section)
                        },
                        onBookmarkPage = {
                            scope.launch { drawerState.close() }
                            viewModel.bookmarkCurrentPage()
                        },
                        onBurnSession = {
                            scope.launch { drawerState.close() }
                            viewModel.burnSession()
                        },
                        onToggleTheme = { viewModel.toggleTheme() },
                        onCloseDrawer = { scope.launch { drawerState.close() } },
                        onSignOut = {
                            scope.launch { drawerState.close() }
                            onSignOut()
                        }
                    )
                }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // --- TOP BAR: Round Thunderbolt VPN Button + Wide Address Bar ---
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp
                        ) {
                            Column(modifier = Modifier.statusBarsPadding()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    // Small Round VPN Button with Thunderbolt Symbol & Locations Dropdown
                                    VpnThunderButtonWithMenu(
                                        expanded = vpnMenuExpanded,
                                        onToggleExpanded = { vpnMenuExpanded = it },
                                        nodes = vpnNodes,
                                        activeNode = activeVpn,
                                        refreshing = vpnRefreshing,
                                        scanStatus = vpnScanStatus,
                                        onSelectNode = { viewModel.connectVpnNode(it) },
                                        onDisconnect = { viewModel.disconnectVpn() },
                                        onRefresh = { viewModel.refreshVpnLocations(silent = false) }
                                    )

                                    // Wide Address Bar
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp),
                                        shape = RoundedCornerShape(22.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(
                                            1.dp,
                                            if (activeVpn != null) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(start = 4.dp, end = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // Compact Built-in AdBlock Shield indicator (48dp touch target)
                                            IconButton(
                                                onClick = { viewModel.toggleAdBlock() },
                                                modifier = Modifier.testTag("adblock_shield_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Shield,
                                                    contentDescription = stringResource(R.string.adblock_shield_desc),
                                                    tint = if (activeProfile.adBlockEnabled) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                    },
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }

                                            Box(
                                                modifier = Modifier.weight(1f),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                if (addressInput.isEmpty()) {
                                                    Text(
                                                        text = stringResource(R.string.address_bar_placeholder),
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                BasicTextField(
                                                    value = addressInput,
                                                    onValueChange = { viewModel.updateAddressBarText(it) },
                                                    singleLine = true,
                                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    ),
                                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                                    keyboardActions = KeyboardActions(
                                                        onGo = {
                                                            focusManager.clearFocus()
                                                            viewModel.navigateTo(addressInput)
                                                        }
                                                    ),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("address_bar_input")
                                                )
                                            }

                                            IconButton(
                                                onClick = {
                                                    if (currentTab.url != "about:blank") {
                                                        viewModel.reloadPage()
                                                    } else if (addressInput.isNotBlank()) {
                                                        focusManager.clearFocus()
                                                        viewModel.navigateTo(addressInput)
                                                    }
                                                },
                                                modifier = Modifier.testTag("address_bar_action")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = stringResource(R.string.reload_button_desc),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = currentTab.loading) {
                                    LinearProgressIndicator(
                                        progress = { (currentTab.progress / 100f).coerceIn(0.05f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(2.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
                            }
                        }

                        // --- MAIN BROWSER VIEWPORT ---
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            StealthWebView(
                                profile = activeProfile,
                                activeVpn = activeVpn,
                                adBlockEngine = viewModel.adBlockEngine,
                                commands = viewModel.webViewCommands,
                                onStateChanged = { url, title, loading, progress, back, fwd ->
                                    viewModel.onWebViewStateChanged(url, title, loading, progress, back, fwd)
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            if (currentTab.url == "about:blank") {
                                MinimalStealthStartPage(
                                    profile = activeProfile,
                                    activeVpn = activeVpn,
                                    adsBlocked = adsBlocked,
                                    onNavigate = { viewModel.navigateTo(it) }
                                )
                            }
                        }

                        // --- BOTTOM TAB BAR (Hamburger button anchored bottom-right) ---
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 4.dp,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(
                                    onClick = { viewModel.goBack() },
                                    enabled = currentTab.canGoBack,
                                    modifier = Modifier.testTag("nav_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.back_button_desc),
                                        tint = if (currentTab.canGoBack) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        },
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { viewModel.goForward() },
                                    enabled = currentTab.canGoForward,
                                    modifier = Modifier.testTag("nav_forward_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = stringResource(R.string.forward_button_desc),
                                        tint = if (currentTab.canGoForward) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        },
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                // Tab Counter Pill
                                IconButton(
                                    onClick = { showTabsSheet = true },
                                    modifier = Modifier.testTag("tabs_switcher_button")
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = tabs.size.toString(),
                                                fontFamily = MonoFontFamily,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }

                                // Subtle Active Profile Indicator Pill
                                Surface(
                                    onClick = { viewModel.openSection(SidebarSection.PROFILES) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .padding(vertical = 8.dp)
                                        .testTag("active_profile_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                        Text(
                                            text = activeProfile.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 92.dp)
                                        )
                                    }
                                }

                                // Bottom Down Right Side: Hamburger Button opening the stealth sidebar
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("hamburger_sidebar_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = stringResource(R.string.hamburger_menu_desc),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Minimalist Snackbar overlay above bottom bar
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 64.dp, start = 12.dp, end = 12.dp)
                    )
                }
            }
        }
    }

    // --- Tab Switcher Bottom Sheet ---
    if (showTabsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTabsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Open Tabs (${tabs.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                viewModel.burnSession()
                                showTabsSheet = false
                            },
                            modifier = Modifier.testTag("burn_session_button")
                        ) {
                            Icon(
                                Icons.Rounded.LocalFireDepartment,
                                contentDescription = "Burn session",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        IconButton(
                            onClick = {
                                viewModel.addNewTab()
                                showTabsSheet = false
                            },
                            modifier = Modifier.testTag("new_tab_button")
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "New tab",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(tabs) { idx, tab ->
                        val isCurrent = idx == activeTabIdx
                        Surface(
                            onClick = {
                                viewModel.selectTab(idx)
                                showTabsSheet = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tab.title.ifBlank { "New Tab" },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (tab.url == "about:blank") "Stealth Start Page" else tab.url,
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { viewModel.closeTab(idx) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close tab", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // --- Focused Feature Modal Sheet (launched from Hamburger Sidebar) ---
    if (activeSection != SidebarSection.NONE) {
        val title = when (activeSection) {
            SidebarSection.FINGERPRINT -> "Fingerprint & Anti-Detect"
            SidebarSection.NETWORK -> "Network & Location Masking"
            SidebarSection.PROFILES -> "Profiles, Cookies & Extensions"
            SidebarSection.AUTOMATION -> "Automation & Human Typing"
            SidebarSection.TEAM -> "Team Collaboration & Roles"
            SidebarSection.VAULT -> "Encrypted Cloud Sync & Vault"
            SidebarSection.NONE -> ""
        }
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeSection() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = title, style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { viewModel.closeSection() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close panel")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                when (activeSection) {
                    SidebarSection.FINGERPRINT -> FingerprintPanel(
                        profile = activeProfile,
                        onUpdateFingerprint = { os, fn -> viewModel.updateFingerprint(os, fn) },
                        onRandomize = { os -> viewModel.randomizeFingerprint(os) },
                        onRunDiagnostics = {
                            viewModel.closeSection()
                            viewModel.navigateTo("phantom://diagnostics")
                        }
                    )

                    SidebarSection.NETWORK -> NetworkPanel(
                        profile = activeProfile,
                        activeVpn = activeVpn,
                        adsBlockedCount = adsBlocked,
                        customBlockedDomains = customBlockedDomains,
                        proxyCheckResult = proxyCheck,
                        dohCheckResult = dohCheck,
                        onUpdateNetwork = { fn, u, p -> viewModel.updateNetworkConfig(fn, u, p) },
                        onTestProxy = { proto, host, port -> viewModel.testCustomProxy(proto, host, port) },
                        onVerifyDoh = { viewModel.verifyDnsLeakProtection() },
                        onToggleAdBlock = { viewModel.toggleAdBlock() },
                        onAddBlockedDomain = { viewModel.adBlockEngine.addCustomDomain(it) },
                        onRemoveBlockedDomain = { viewModel.adBlockEngine.removeCustomDomain(it) }
                    )

                    SidebarSection.PROFILES -> ProfilesPanel(
                        profilesState = profilesState,
                        activeProfile = activeProfile,
                        cookieRobotRunning = cookieRobotRunning,
                        cookieRobotProgress = cookieRobotProgress,
                        onSwitchProfile = { viewModel.switchProfile(it) },
                        onCreateSingle = { n, g, t, o -> viewModel.createSingleProfile(n, g, t, o) },
                        onBulkCreate = { p, g, t, c -> viewModel.bulkCreateProfiles(p, g, t, c) },
                        onDeleteProfile = { viewModel.deleteProfile(it) },
                        onExportJson = { viewModel.exportCurrentCookiesJson() },
                        onExportNetscape = { viewModel.exportCurrentCookiesNetscape() },
                        onImportCookies = { viewModel.importCookiesRaw(it) },
                        onStartCookieRobot = { viewModel.startCookieRobot(it) },
                        onStopCookieRobot = { viewModel.stopCookieRobot() },
                        onToggleExtension = { viewModel.toggleExtension(it) },
                        onAddExtension = { n, d, js, css -> viewModel.addCustomExtension(n, d, js, css) },
                        onRemoveExtension = { viewModel.removeExtension(it) }
                    )

                    SidebarSection.AUTOMATION -> AutomationPanel(
                        serverRunning = automationRunning,
                        serverPort = automationPort,
                        apiToken = viewModel.automationServer.apiToken,
                        apiLogs = automationLogs,
                        headlessOutput = headlessOutput,
                        onToggleServer = { viewModel.toggleAutomationServer() },
                        onRunHeadlessFetch = { viewModel.runHeadlessFetchTest(it) },
                        onHumanType = { txt, min, max ->
                            viewModel.closeSection()
                            viewModel.triggerHumanTyping(txt, min, max)
                        }
                    )

                    SidebarSection.TEAM -> TeamCollaborationPanel(
                        isSignedIn = isSignedIn,
                        authBusy = authBusy,
                        authError = authError,
                        onSignInWithGoogle = onSignInWithGoogle,
                        activeProfile = activeProfile,
                        ownedSharesState = ownedSharesState,
                        receivedSharesState = receivedSharesState,
                        onShareProfile = { e, r, n -> viewModel.shareActiveProfile(e, r, n) },
                        onUpdateRole = { id, r -> viewModel.updateTeamShareRole(id, r) },
                        onRevokeShare = { viewModel.revokeTeamShare(it) },
                        onLaunchShared = { viewModel.launchSharedProfileSession(it) }
                    )

                    SidebarSection.VAULT -> EncryptedVaultPanel(
                        isSignedIn = isSignedIn,
                        authBusy = authBusy,
                        authError = authError,
                        onSignInWithGoogle = onSignInWithGoogle,
                        backupsState = backupsState,
                        onCreateBackup = { l, p -> viewModel.createEncryptedCloudBackup(l, p) },
                        onRestoreBackup = { rec, p -> viewModel.restoreEncryptedCloudBackup(rec, p) },
                        onDeleteBackup = { viewModel.deleteVaultBackup(it) }
                    )

                    SidebarSection.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun MinimalStealthStartPage(
    profile: BrowserProfile,
    activeVpn: VpnNode?,
    adsBlocked: Int,
    onNavigate: (String) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(colorScheme.background, colorScheme.surface, colorScheme.background)
                )
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.3f))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_stealth_emblem_1797754537496),
                    contentDescription = "Phantom stealth mode active",
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Phantom",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (activeVpn != null) {
                        "${activeVpn.flagEmoji} ${activeVpn.locationName} · ${activeVpn.pingMs} ms"
                    } else {
                        "${profile.osPresetEnum.displayName} Mask · $adsBlocked trackers blocked"
                    },
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.primary
                )
            }

            // Minimal 2x2 Quick Privacy Bookmarks
            val shortcuts = profile.bookmarkList.take(4)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                shortcuts.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { bm ->
                            Surface(
                                onClick = { onNavigate(bm.url) },
                                shape = RoundedCornerShape(14.dp),
                                color = colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .testTag("shortcut_${bm.title}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = bm.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StealthRightSidebar(
    activeProfile: BrowserProfile,
    activeVpn: VpnNode?,
    adsBlocked: Int,
    isSignedIn: Boolean,
    userEmail: String,
    darkTheme: Boolean,
    onSelectSection: (SidebarSection) -> Unit,
    onBookmarkPage: () -> Unit,
    onBurnSession: () -> Unit,
    onToggleTheme: () -> Unit,
    onCloseDrawer: () -> Unit,
    onSignOut: () -> Unit
) {
    ModalDrawerSheet(
        modifier = Modifier
            .widthIn(max = 312.dp)
            .testTag("stealth_right_sidebar"),
        drawerContainerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 0.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Stealth Control",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${activeProfile.name} · ${activeProfile.osPresetEnum.displayName}",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onCloseDrawer) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close_drawer_desc))
                    }
                }

                // Compact Status Strip
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = activeVpn?.let { "${it.flagEmoji} ${it.pingMs} ms" } ?: "Direct",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "$adsBlocked ads blocked",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

                SidebarNavItem(
                    icon = Icons.Rounded.Fingerprint,
                    label = "Fingerprint & Anti-Detect",
                    badge = "9 masks",
                    tag = "sidebar_fingerprint",
                    onClick = { onSelectSection(SidebarSection.FINGERPRINT) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.Router,
                    label = "Network & Location Mask",
                    badge = activeProfile.networkConfig.proxyProtocol.name,
                    tag = "sidebar_network",
                    onClick = { onSelectSection(SidebarSection.NETWORK) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.Layers,
                    label = "Profiles, Cookies & Ext",
                    badge = "${activeProfile.extensionList.count { it.enabled }} ext",
                    tag = "sidebar_profiles",
                    onClick = { onSelectSection(SidebarSection.PROFILES) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.Terminal,
                    label = "Automation & Typing",
                    badge = "REST API",
                    tag = "sidebar_automation",
                    onClick = { onSelectSection(SidebarSection.AUTOMATION) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.Groups,
                    label = "Team Roles & Sharing",
                    badge = "RBAC",
                    tag = "sidebar_team",
                    onClick = { onSelectSection(SidebarSection.TEAM) }
                )
                SidebarNavItem(
                    icon = Icons.Rounded.CloudSync,
                    label = "Encrypted Cloud Vault",
                    badge = "AES-256",
                    tag = "sidebar_vault",
                    onClick = { onSelectSection(SidebarSection.VAULT) }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

                SidebarNavItem(
                    icon = Icons.Rounded.BookmarkAdd,
                    label = "Bookmark Current Page",
                    badge = null,
                    tag = "sidebar_bookmark",
                    onClick = onBookmarkPage
                )
                SidebarNavItem(
                    icon = Icons.Rounded.LocalFireDepartment,
                    label = "Burn Session & Wipe Data",
                    badge = null,
                    tag = "sidebar_burn",
                    onClick = onBurnSession
                )
            }

            // Footer: Anonymous Local Status / Account & Theme
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isSignedIn) {
                            userEmail.ifBlank { "Cloud Sync Active" }
                        } else {
                            "Anonymous Local Mode"
                        },
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onToggleTheme) {
                        Icon(
                            imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle theme",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (isSignedIn) {
                        IconButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = "Sign out",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarNavItem(
    icon: ImageVector,
    label: String,
    badge: String?,
    tag: String,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        },
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        badge = if (badge != null) {
            {
                Text(
                    text = badge,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else null,
        selected = false,
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = NavigationDrawerItemDefaults.colors(
            unselectedContainerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier.testTag(tag)
    )
}
