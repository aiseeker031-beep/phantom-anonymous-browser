package com.example.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.BrowserProfile
import com.example.data.model.NetworkMaskConfig
import com.example.data.model.VpnNode
import com.example.data.model.VpnProviderType
import com.example.data.model.WebRtcMode
import com.example.engine.FreeVpnProviderEngine
import com.example.engine.VpnCheckResult
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkPanel(
    profile: BrowserProfile,
    activeVpn: VpnNode?,
    vpnNodes: List<VpnNode>,
    vpnConnecting: Boolean,
    savedWireGuardConf: String,
    adsBlockedCount: Int,
    customBlockedDomains: List<String>,
    vpnCheckResult: VpnCheckResult?,
    dohCheckResult: VpnCheckResult?,
    onConnectVpnNode: (VpnNode) -> Unit,
    onConnectCustomWireGuard: (String) -> Unit,
    onDisconnectVpn: () -> Unit,
    onUpdateNetwork: ((NetworkMaskConfig) -> NetworkMaskConfig) -> Unit,
    onVerifyDoh: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onAddBlockedDomain: (String) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit
) {
    val net = profile.networkConfig
    var customWgInput by remember(profile.id, savedWireGuardConf) { mutableStateOf(savedWireGuardConf) }
    var newBlockDomain by remember { mutableStateOf("") }
    val fastestWarp = vpnNodes.firstOrNull { it.provider == VpnProviderType.CLOUDFLARE_WARP }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Built-in Free VPN Status (Cloudflare WARP & OpenVPN)
        StealthSectionCard("Free VPN Tunnel (Cloudflare WARP & OpenVPN)") {
            Text(
                text = if (activeVpn != null) {
                    "Active: ${activeVpn.flagEmoji} ${activeVpn.locationName} (${activeVpn.pingMs} ms · ${activeVpn.provider.badge})"
                } else {
                    "Status: Direct (Tap ⚡ or Connect WARP below)"
                },
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                color = if (activeVpn != null) SignalEmerald else MaterialTheme.colorScheme.primary
            )
            if (activeVpn?.exitIp?.isNotBlank() == true) {
                Text(
                    text = "Exit IP: ${activeVpn.exitIp} · Endpoint: ${activeVpn.endpoint}",
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "Cloudflare WARP establishes a real encrypted ChaCha20-Poly1305 WireGuard VPN tunnel inside Phantom with zero sign-in. OpenVPN relays are fetched live from VPNGate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (fastestWarp != null) {
                    Button(
                        onClick = { onConnectVpnNode(fastestWarp) },
                        enabled = !vpnConnecting,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_connect_warp_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (vpnConnecting) "Connecting..." else "Connect WARP (${fastestWarp.pingMs} ms)")
                    }
                }
                if (activeVpn != null) {
                    OutlinedButton(
                        onClick = onDisconnectVpn,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("disconnect_vpn_panel_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Disconnect")
                    }
                }
            }
        }

        // 2. Custom WireGuard VPN (.conf) Import — Works with Proton VPN Free, Mullvad, Riseup, etc.
        StealthSectionCard("Custom WireGuard VPN (.conf)") {
            Text(
                text = "Paste any free WireGuard config (Proton VPN Free, Mullvad, Riseup, or self-hosted) to run natively inside Phantom's WireGuard tunnel.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = customWgInput,
                onValueChange = { customWgInput = it },
                label = { Text("[Interface] / [Peer] WireGuard config") },
                placeholder = { Text("[Interface]\nPrivateKey = ...\nAddress = 10.2.0.2/32\nDNS = 1.1.1.1\n\n[Peer]\nPublicKey = ...\nEndpoint = host:51820\nAllowedIPs = 0.0.0.0/0") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_wireguard_input")
            )
            Button(
                onClick = { onConnectCustomWireGuard(customWgInput) },
                enabled = !vpnConnecting && customWgInput.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("connect_custom_wireguard_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.VpnKey, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Connect Native WireGuard Tunnel")
            }
            if (vpnCheckResult != null) {
                Text(
                    text = vpnCheckResult.detail,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (vpnCheckResult.ok) SignalEmerald else SignalCoral
                )
            }
        }

        // 3. WebRTC & Encrypted DNS (DoH) Leak Protection
        StealthSectionCard("WebRTC & Encrypted DNS (DoH) Shield") {
            Text("WebRTC IP Leak Shield", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WebRtcMode.entries.forEach { mode ->
                    FilterChip(
                        selected = net.webrtcMode == mode,
                        onClick = { onUpdateNetwork { it.copy(webrtcMode = mode) } },
                        label = { Text(mode.label) }
                    )
                }
            }
            StealthToggleRow(
                title = "DNS Leak Protection (DoH Tunnel)",
                subtitle = "Routes DNS queries through encrypted resolver instead of ISP DNS",
                checked = net.dnsLeakProtection,
                onCheckedChange = { checked ->
                    onUpdateNetwork { it.copy(dnsLeakProtection = checked) }
                }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FreeVpnProviderEngine.DOH_PRESETS.forEach { (label, url) ->
                    FilterChip(
                        selected = net.dohProvider == url,
                        onClick = { onUpdateNetwork { it.copy(dohProvider = url) } },
                        label = { Text(label) }
                    )
                }
            }
            OutlinedButton(
                onClick = onVerifyDoh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("verify_doh_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Verify Encrypted DNS Tunnel")
            }
            if (dohCheckResult != null) {
                Text(
                    text = dohCheckResult.detail,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dohCheckResult.ok) SignalEmerald else SignalCoral
                )
            }
        }

        // 4. Automatic Timezone, Language & Geolocation Sync
        StealthSectionCard("Auto Timezone, Language & Geolocation") {
            StealthToggleRow(
                title = "Auto-Sync with Active VPN Location",
                subtitle = "Aligns Intl timezone, Accept-Language & HTML5 Geolocation",
                checked = net.autoGeoSync,
                onCheckedChange = { checked ->
                    onUpdateNetwork { it.copy(autoGeoSync = checked) }
                }
            )
            Text(
                text = "Timezone: ${activeVpn?.takeIf { net.autoGeoSync }?.timezone ?: net.timezone}\n" +
                    "Accept-Language: ${activeVpn?.takeIf { net.autoGeoSync }?.language ?: net.language}\n" +
                    "Coords: ${"%.4f".format(activeVpn?.takeIf { net.autoGeoSync }?.latitude ?: net.latitude)}, " +
                    "${"%.4f".format(activeVpn?.takeIf { net.autoGeoSync }?.longitude ?: net.longitude)}",
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 5. Built-in Ad & Tracker Blocker
        StealthSectionCard("Built-in Ad & Tracker Blocker") {
            StealthToggleRow(
                title = "Block Ads, Trackers & Fingerprinters",
                subtitle = "$adsBlockedCount requests blocked this session (150+ filter rules)",
                checked = profile.adBlockEnabled,
                onCheckedChange = { onToggleAdBlock() }
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newBlockDomain,
                    onValueChange = { newBlockDomain = it },
                    label = { Text("Add custom domain to block") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (newBlockDomain.isNotBlank()) {
                            onAddBlockedDomain(newBlockDomain)
                            newBlockDomain = ""
                        }
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Block")
                }
            }
            if (customBlockedDomains.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    customBlockedDomains.forEach { domain ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveBlockedDomain(domain) },
                            label = { Text(domain) },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
