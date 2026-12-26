package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.VpnNode
import com.example.data.model.VpnProviderType
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald

@Composable
fun VpnThunderButtonWithMenu(
    expanded: Boolean,
    onToggleExpanded: (Boolean) -> Unit,
    nodes: List<VpnNode>,
    activeNode: VpnNode?,
    refreshing: Boolean,
    connecting: Boolean,
    scanStatus: String,
    onSelectNode: (VpnNode) -> Unit,
    onDisconnect: () -> Unit,
    onRefresh: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val isConnected = activeNode != null
    val warpNodes = nodes.filter { it.provider == VpnProviderType.CLOUDFLARE_WARP }
    val openVpnNodes = nodes.filter { it.provider == VpnProviderType.OPENVPN_VPNGATE }

    Box(contentAlignment = Alignment.Center) {
        // 48.dp minimum interactive touch target with crisp 38.dp circular badge inside
        IconButton(
            onClick = { onToggleExpanded(true) },
            modifier = Modifier.testTag("vpn_thunder_button")
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = CircleShape,
                color = if (isConnected) colorScheme.primary else colorScheme.surfaceVariant,
                border = BorderStroke(
                    width = 1.25.dp,
                    color = if (isConnected) colorScheme.primary else colorScheme.outline
                ),
                shadowElevation = if (isConnected) 4.dp else 0.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (connecting || (refreshing && nodes.isEmpty())) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = if (isConnected) colorScheme.onPrimary else colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = stringResource(R.string.vpn_button_desc),
                            tint = if (isConnected) colorScheme.onPrimary else colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onToggleExpanded(false) },
            modifier = Modifier
                .widthIn(min = 324.dp, max = 368.dp)
                .heightIn(max = 480.dp)
                .background(colorScheme.surface)
                .testTag("vpn_locations_dropdown")
        ) {
            // Compact Header with Live Provider Status & Refresh Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isConnected) "VPN · ${activeNode.locationName}" else "Free VPN Providers",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isConnected) colorScheme.primary else colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = scanStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !refreshing,
                    modifier = Modifier.testTag("vpn_refresh_button")
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh free VPN providers",
                            tint = colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (isConnected) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LinkOff,
                                contentDescription = null,
                                tint = colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Disconnect VPN Tunnel",
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.error
                            )
                        }
                    },
                    onClick = {
                        onToggleExpanded(false)
                        onDisconnect()
                    },
                    modifier = Modifier.testTag("vpn_disconnect_item")
                )
            }

            HorizontalDivider(color = colorScheme.outlineVariant)

            if (nodes.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.2.dp,
                            color = colorScheme.primary
                        )
                        Text(
                            text = "Measuring Cloudflare WARP & live OpenVPN servers...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Could not load VPN providers right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onRefresh,
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry Providers")
                        }
                    }
                }
            } else {
                if (warpNodes.isNotEmpty()) {
                    VpnProviderSectionLabel(
                        title = "CLOUDFLARE WARP · BUILT-IN WIREGUARD",
                        highlight = true
                    )
                    warpNodes.forEach { node ->
                        VpnNodeDropdownRow(
                            node = node,
                            selected = activeNode?.id == node.id,
                            onClick = {
                                onToggleExpanded(false)
                                onSelectNode(node)
                            }
                        )
                    }
                }

                if (openVpnNodes.isNotEmpty()) {
                    if (warpNodes.isNotEmpty()) {
                        HorizontalDivider(color = colorScheme.outlineVariant)
                    }
                    VpnProviderSectionLabel(
                        title = "VPNGATE · LIVE PUBLIC OPENVPN RELAYS",
                        highlight = false
                    )
                    openVpnNodes.forEach { node ->
                        VpnNodeDropdownRow(
                            node = node,
                            selected = activeNode?.id == node.id,
                            onClick = {
                                onToggleExpanded(false)
                                onSelectNode(node)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnProviderSectionLabel(
    title: String,
    highlight: Boolean
) {
    Text(
        text = title,
        fontFamily = MonoFontFamily,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    )
}

@Composable
private fun VpnNodeDropdownRow(
    node: VpnNode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val pingColor = when {
        node.pingMs <= 80 -> SignalEmerald
        node.pingMs <= 200 -> SignalAmber
        else -> SignalCoral
    }
    val isWarp = node.provider == VpnProviderType.CLOUDFLARE_WARP

    DropdownMenuItem(
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Real measured ping shown IN FRONT of location
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = pingColor.copy(alpha = 0.14f),
                    modifier = Modifier.width(64.dp)
                ) {
                    Text(
                        text = "${node.pingMs} ms",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = pingColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${node.flagEmoji} ${node.locationName}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) colorScheme.primary else colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (node.subtitle.isNotBlank()) {
                        Text(
                            text = node.subtitle,
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (isWarp) colorScheme.primary.copy(alpha = 0.16f)
                            else colorScheme.surfaceVariant
                        )
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = node.provider.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isWarp) colorScheme.primary else colorScheme.onSurfaceVariant
                    )
                }

                if (selected) {
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Connected",
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        },
        onClick = onClick,
        modifier = Modifier.testTag("vpn_node_${node.id}")
    )
}
