package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.data.model.BrowserProfile
import com.example.data.model.OsPreset
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.UiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesPanel(
    profilesState: UiState<List<BrowserProfile>>,
    activeProfile: BrowserProfile,
    cookieRobotRunning: Boolean,
    cookieRobotProgress: String,
    onSwitchProfile: (BrowserProfile) -> Unit,
    onCreateSingle: (name: String, group: String, tagsCsv: String, os: OsPreset) -> Unit,
    onBulkCreate: (prefix: String, group: String, tagsCsv: String, count: Int) -> Unit,
    onDeleteProfile: (BrowserProfile) -> Unit,
    onExportJson: () -> String,
    onExportNetscape: () -> String,
    onImportCookies: (String) -> Int,
    onStartCookieRobot: (String) -> Unit,
    onStopCookieRobot: () -> Unit,
    onToggleExtension: (String) -> Unit,
    onAddExtension: (name: String, desc: String, js: String, css: String) -> Unit,
    onRemoveExtension: (String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxWidth()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Profiles") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Cookies") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Extensions") })
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (selectedTab) {
                0 -> {
                    // Isolated Profile List
                    StealthSectionCard("Isolated Browser Profiles") {
                        when (profilesState) {
                            UiState.Loading -> Text("Syncing encrypted profiles...", style = MaterialTheme.typography.bodySmall)
                            is UiState.Error -> Text(profilesState.message, color = MaterialTheme.colorScheme.error)
                            is UiState.Success -> {
                                val list = profilesState.data
                                Text(
                                    text = "${list.size} isolated profiles · zero cookie/storage bleed on switch",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                list.forEach { prof ->
                                    val isCurrent = prof.id == activeProfile.id
                                    Surface(
                                        onClick = { onSwitchProfile(prof) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("profile_row_${prof.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = prof.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "${prof.groupName} · ${prof.fingerprintSummary()}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (isCurrent) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = "Active profile",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            } else {
                                                IconButton(onClick = { onDeleteProfile(prof) }) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DeleteOutline,
                                                        contentDescription = "Delete profile",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Single & Bulk Profile Creation
                    var nameOrPrefix by remember { mutableStateOf("") }
                    var groupName by remember { mutableStateOf("Operations") }
                    var tagsCsv by remember { mutableStateOf("clean, stealth") }
                    var chosenOs by remember { mutableStateOf(OsPreset.WINDOWS) }
                    var bulkCount by remember { mutableFloatStateOf(5f) }

                    StealthSectionCard("Create Single or Bulk Profiles") {
                        OutlinedTextField(
                            value = nameOrPrefix,
                            onValueChange = { nameOrPrefix = it },
                            label = { Text("Profile Name / Bulk Prefix") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = groupName,
                                onValueChange = { groupName = it },
                                label = { Text("Group") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = tagsCsv,
                                onValueChange = { tagsCsv = it },
                                label = { Text("Tags (CSV)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OsPreset.entries.forEach { os ->
                                FilterChip(
                                    selected = chosenOs == os,
                                    onClick = { chosenOs = os },
                                    label = { Text(os.displayName) }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                onCreateSingle(nameOrPrefix, groupName, tagsCsv, chosenOs)
                                nameOrPrefix = ""
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("create_profile_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create Isolated Profile")
                        }

                        Text(
                            text = "Bulk Generate: ${bulkCount.toInt()} randomized profiles",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = bulkCount,
                            onValueChange = { bulkCount = it },
                            valueRange = 2f..25f,
                            steps = 22
                        )
                        OutlinedButton(
                            onClick = {
                                onBulkCreate(nameOrPrefix.ifBlank { "Node" }, groupName, tagsCsv, bulkCount.toInt())
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("bulk_create_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Mass-Create ${bulkCount.toInt()} Profiles")
                        }
                    }
                }

                1 -> {
                    // Cookie Import / Export
                    var cookiePayload by remember { mutableStateOf("") }
                    StealthSectionCard("Cookie Import / Export (JSON & Netscape)") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val json = onExportJson()
                                    cookiePayload = json
                                    clipboard.setText(AnnotatedString(json))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_cookies_json"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export JSON")
                            }
                            OutlinedButton(
                                onClick = {
                                    val netscape = onExportNetscape()
                                    cookiePayload = netscape
                                    clipboard.setText(AnnotatedString(netscape))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_cookies_netscape"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Netscape")
                            }
                        }
                        OutlinedTextField(
                            value = cookiePayload,
                            onValueChange = { cookiePayload = it },
                            label = { Text("Paste JSON or Netscape cookies to import") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            minLines = 4,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onImportCookies(cookiePayload) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("import_cookies_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Import into '${activeProfile.name}'")
                        }
                    }

                    // Automated Cookie Robot
                    var robotUrls by remember {
                        mutableStateOf("wikipedia.org\nbbc.com\nreuters.com\ndeveloper.mozilla.org")
                    }
                    StealthSectionCard("Automated Cookie Robot") {
                        Text(
                            text = "Automatically visits warm-up sites with natural scrolling to establish organic browsing history before target login.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = robotUrls,
                            onValueChange = { robotUrls = it },
                            label = { Text("Warm-up URLs (one per line)") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (cookieRobotProgress.isNotBlank()) {
                            Text(
                                text = cookieRobotProgress,
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Button(
                            onClick = {
                                if (cookieRobotRunning) onStopCookieRobot() else onStartCookieRobot(robotUrls)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cookie_robot_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (cookieRobotRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (cookieRobotRunning) "Stop Cookie Robot" else "Launch Cookie Robot")
                        }
                    }
                }

                2 -> {
                    // Per-Profile Custom Extensions
                    StealthSectionCard("Installed in '${activeProfile.name}' Only") {
                        activeProfile.extensionList.forEach { ext ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Extension,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(ext.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            ext.description.ifBlank { "Custom JS/CSS injection" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = ext.enabled,
                                    onCheckedChange = { onToggleExtension(ext.id) }
                                )
                                IconButton(onClick = { onRemoveExtension(ext.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove extension",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    var extName by remember { mutableStateOf("") }
                    var extDesc by remember { mutableStateOf("") }
                    var extJs by remember { mutableStateOf("") }
                    var extCss by remember { mutableStateOf("") }
                    StealthSectionCard("Install Custom Extension (JS / CSS)") {
                        OutlinedTextField(
                            value = extName,
                            onValueChange = { extName = it },
                            label = { Text("Extension Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = extDesc,
                            onValueChange = { extDesc = it },
                            label = { Text("Short Description") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = extJs,
                            onValueChange = { extJs = it },
                            label = { Text("Userscript JavaScript") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = extCss,
                            onValueChange = { extCss = it },
                            label = { Text("Custom CSS") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (extName.isNotBlank() && (extJs.isNotBlank() || extCss.isNotBlank())) {
                                    onAddExtension(extName, extDesc, extJs, extCss)
                                    extName = ""
                                    extDesc = ""
                                    extJs = ""
                                    extCss = ""
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("install_extension_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Install to Active Profile")
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
