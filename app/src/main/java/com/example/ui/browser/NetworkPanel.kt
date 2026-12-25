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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.BrowserProfile
import com.example.data.model.NetworkMaskConfig
import com.example.data.model.ProxyProtocol
import com.example.data.model.VpnNode
import com.example.data.model.WebRtcMode
import com.example.engine.ProxyCheckResult
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkPanel(
    profile: BrowserProfile,
    activeVpn: VpnNode?,
    adsBlockedCount: Int,
    customBlockedDomains: List<String>,
    proxyCheckResult: ProxyCheckResult?,
    dohCheckResult: ProxyCheckResult?,
    onUpdateNetwork: ((NetworkMaskConfig) -> NetworkMaskConfig, String?, String?) -> Unit,
    onTestProxy: (ProxyProtocol, String, Int) -> Unit,
    onVerifyDoh: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onAddBlockedDomain: (String) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit
) {
    val net = profile.networkConfig
    var selectedProtocol by remember(profile.id, net.proxyProtocol) { mutableStateOf(net.proxyProtocol) }
    var hostInput by remember(profile.id, net.proxyHost) { mutableStateOf(net.proxyHost) }
    var portInput by remember(profile.id, net.proxyPort) {
        mutableStateOf(if (net.proxyPort > 0) net.proxyPort.toString() else "")
    }
    var proxyUser by remember(profile.id) { mutableStateOf("") }
    var proxyPass by remember(profile.id) { mutableStateOf("") }
    var newBlockDomain by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Per-Profile Proxy Integration & Checker
        StealthSectionCard("Per-Profile Proxy Integration") {
            Text(
                text = "Active Tunnel: ${activeVpn?.let { "${it.flagEmoji} ${it.locationName} (${it.pingMs} ms)" } ?: if (net.proxyHost.isNotBlank()) "${net.proxyProtocol.name} ${net.proxyHost}:${net.proxyPort}" else "Direct"}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProxyProtocol.entries.forEach { proto ->
                    FilterChip(
                        selected = selectedProtocol == proto,
                        onClick = { selectedProtocol = proto },
                        label = { Text(proto.name) }
                    )
                }
            }
            if (selectedProtocol != ProxyProtocol.DIRECT) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hostInput,
                        onValueChange = { hostInput = it },
                        label = { Text("Proxy Host / IP") },
                        singleLine = true,
                        modifier = Modifier.weight(1.7f)
                    )
                    OutlinedTextField(
                        value = portInput,
                        onValueChange = { portInput = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = proxyUser,
                        onValueChange = { proxyUser = it },
                        label = { Text("User (Encrypted)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = proxyPass,
                        onValueChange = { proxyPass = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val portInt = portInput.toIntOrNull() ?: 0
                        onUpdateNetwork(
                            {
                                it.copy(
                                    proxyProtocol = selectedProtocol,
                                    proxyHost = hostInput.trim(),
                                    proxyPort = portInt
                                )
                            },
                            proxyUser.takeIf { it.isNotBlank() },
                            proxyPass.takeIf { it.isNotBlank() }
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_proxy_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Apply Proxy")
                }
                if (selectedProtocol != ProxyProtocol.DIRECT) {
                    OutlinedButton(
                        onClick = {
                            onTestProxy(selectedProtocol, hostInput.trim(), portInput.toIntOrNull() ?: 0)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("test_proxy_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Check Ping")
                    }
                }
            }
            if (proxyCheckResult != null) {
                Text(
                    text = proxyCheckResult.detail,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (proxyCheckResult.reachable) SignalEmerald else SignalCoral
                )
            }
        }

        // 2. WebRTC & DNS Leak Protection
        StealthSectionCard("WebRTC & DNS Leak Protection") {
            Text("WebRTC IP Leak Shield", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WebRtcMode.entries.forEach { mode ->
                    FilterChip(
                        selected = net.webrtcMode == mode,
                        onClick = { onUpdateNetwork({ it.copy(webrtcMode = mode) }, null, null) },
                        label = { Text(mode.label) }
                    )
                }
            }
            StealthToggleRow(
                title = "DNS Leak Protection (DoH Tunnel)",
                subtitle = "Routes DNS queries through encrypted resolver instead of ISP DNS",
                checked = net.dnsLeakProtection,
                onCheckedChange = { checked ->
                    onUpdateNetwork({ it.copy(dnsLeakProtection = checked) }, null, null)
                }
            )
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
                    color = if (dohCheckResult.reachable) SignalEmerald else SignalCoral
                )
            }
        }

        // 3. Automatic Timezone, Language & Geolocation Sync
        StealthSectionCard("Auto Timezone, Language & Geolocation") {
            StealthToggleRow(
                title = "Auto-Sync with VPN / Proxy IP",
                subtitle = "Aligns Intl timezone, Accept-Language & HTML5 Geolocation",
                checked = net.autoGeoSync,
                onCheckedChange = { checked ->
                    onUpdateNetwork({ it.copy(autoGeoSync = checked) }, null, null)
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

        // 4. Built-in Ad & Tracker Blocker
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
