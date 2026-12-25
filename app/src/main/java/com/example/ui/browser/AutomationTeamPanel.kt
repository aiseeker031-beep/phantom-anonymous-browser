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
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Launch
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.ApiLogEntry
import com.example.data.model.BrowserProfile
import com.example.data.model.ShareRole
import com.example.data.model.SharedProfileGrant
import com.example.data.model.VaultBackupRecord
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SignalEmerald
import com.example.ui.viewmodel.UiState

@Composable
fun AutomationPanel(
    serverRunning: Boolean,
    serverPort: Int,
    apiToken: String,
    apiLogs: List<ApiLogEntry>,
    headlessOutput: String?,
    onToggleServer: () -> Unit,
    onRunHeadlessFetch: (String) -> Unit,
    onHumanType: (text: String, minDelayMs: Int, maxDelayMs: Int) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var typingText by remember { mutableStateOf("") }
    var typingSpeed by remember { mutableFloatStateOf(95f) }
    var headlessUrl by remember { mutableStateOf("https://httpbin.org/headers") }

    val curlSnippet = "curl -H \"Authorization: Bearer $apiToken\" http://127.0.0.1:$serverPort/api/v1/status"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StealthSectionCard("Human-Like Typing Simulation") {
            Text(
                text = "Types into the active page input field using natural randomized keystroke cadence to bypass behavioral anti-bot detection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = typingText,
                onValueChange = { typingText = it },
                label = { Text("Text to type naturally into focused field") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Average cadence: ${typingSpeed.toInt()} ms/keystroke (±45 ms jitter)",
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelMedium
            )
            Slider(
                value = typingSpeed,
                onValueChange = { typingSpeed = it },
                valueRange = 45f..220f
            )
            Button(
                onClick = {
                    val min = (typingSpeed - 35).toInt().coerceAtLeast(25)
                    val max = (typingSpeed + 55).toInt()
                    onHumanType(typingText, min, max)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("human_typing_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Simulate Human Typing")
            }
        }

        StealthSectionCard("Headless & Local REST Automation API") {
            StealthToggleRow(
                title = "Local Loopback API (127.0.0.1:$serverPort)",
                subtitle = if (serverRunning) "Listening · Bearer auth active" else "Stopped · Enable for Playwright/Puppeteer/Selenium",
                checked = serverRunning,
                onCheckedChange = { onToggleServer() }
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Endpoints: GET /api/v1/status · /profiles · /cookies · POST /navigate · /execute · /headless/fetch",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = curlSnippet,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { clipboard.setText(AnnotatedString(curlSnippet)) },
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Auth cURL Command")
                    }
                }
            }

            OutlinedTextField(
                value = headlessUrl,
                onValueChange = { headlessUrl = it },
                label = { Text("Headless Stealth Fetch URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onRunHeadlessFetch(headlessUrl) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("headless_fetch_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Run Headless Fetch (Spoofed Headers)")
            }
            if (!headlessOutput.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Text(
                        text = headlessOutput,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalEmerald,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (apiLogs.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Live API Log", style = MaterialTheme.typography.labelLarge)
                }
                apiLogs.take(6).forEach { log ->
                    Text(
                        text = "[${log.timestamp}] ${log.method} ${log.path} -> ${log.statusCode} (${log.detail})",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeamCollaborationPanel(
    activeProfile: BrowserProfile,
    teamSharesState: UiState<List<SharedProfileGrant>>,
    onShareProfile: (memberLabel: String, role: ShareRole, notes: String) -> Unit,
    onImportShareToken: (String) -> Unit,
    onUpdateRole: (shareId: String, role: ShareRole) -> Unit,
    onRevokeShare: (shareId: String) -> Unit,
    onLaunchShared: (SharedProfileGrant) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var teammateAlias by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(ShareRole.LAUNCH) }
    var shareNotes by remember { mutableStateOf("") }
    var incomingToken by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StealthSectionCard("Share '${activeProfile.name}' (Zero-Account · Credentials Redacted)") {
            Text(
                text = "Generate a redacted, role-scoped profile package with zero raw passwords or proxy credentials. Share the portable token over any private channel — no account required.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = teammateAlias,
                onValueChange = { teammateAlias = it },
                label = { Text("Teammate Alias / Handle") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareRole.entries.forEach { role ->
                    FilterChip(
                        selected = selectedRole == role,
                        onClick = { selectedRole = role },
                        label = { Text(role.label) }
                    )
                }
            }
            OutlinedTextField(
                value = shareNotes,
                onValueChange = { shareNotes = it },
                label = { Text("Operational notes (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    if (teammateAlias.isNotBlank()) {
                        onShareProfile(teammateAlias, selectedRole, shareNotes)
                        teammateAlias = ""
                        shareNotes = ""
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("team_share_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create ${selectedRole.label} Package")
            }
        }

        StealthSectionCard("Import Redacted Team Package") {
            OutlinedTextField(
                value = incomingToken,
                onValueChange = { incomingToken = it },
                label = { Text("Paste PHANTOM-SHARE-v1:... token") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    if (incomingToken.isNotBlank()) {
                        onImportShareToken(incomingToken)
                        incomingToken = ""
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("import_team_share_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import Share Package")
            }
        }

        StealthSectionCard("Active Redacted Team Packages") {
            when (teamSharesState) {
                UiState.Loading -> Text("Loading team packages...", style = MaterialTheme.typography.bodySmall)
                is UiState.Error -> Text(teamSharesState.message, color = MaterialTheme.colorScheme.error)
                is UiState.Success -> {
                    if (teamSharesState.data.isEmpty()) {
                        Text(
                            "No team packages created or imported yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        teamSharesState.data.forEach { grant ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(grant.profileName, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${grant.memberLabel} · ${grant.fingerprintSummary}",
                                                fontFamily = MonoFontFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (grant.shareToken.isNotBlank()) {
                                            IconButton(onClick = { clipboard.setText(AnnotatedString(grant.shareToken)) }) {
                                                Icon(
                                                    Icons.Rounded.ContentCopy,
                                                    contentDescription = "Copy share token",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        if (grant.shareRoleEnum != ShareRole.VIEW) {
                                            IconButton(onClick = { onLaunchShared(grant) }) {
                                                Icon(
                                                    Icons.Rounded.Launch,
                                                    contentDescription = "Launch shared profile",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onRevokeShare(grant.id) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Revoke access")
                                        }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ShareRole.entries.forEach { role ->
                                            FilterChip(
                                                selected = grant.shareRoleEnum == role,
                                                onClick = { onUpdateRole(grant.id, role) },
                                                label = { Text(role.name) }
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

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun EncryptedVaultPanel(
    backupsState: UiState<List<VaultBackupRecord>>,
    onCreateBackup: (label: String, passphrase: String) -> Unit,
    onRestoreBackup: (encryptedBlob: String, passphrase: String, label: String) -> Unit,
    onDeleteBackup: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var label by remember { mutableStateOf("Encrypted Snapshot") }
    var passphrase by remember { mutableStateOf("") }
    var importBlob by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StealthSectionCard("AES-256-GCM Encrypted Vault & Portable Backup") {
            Text(
                text = "Encrypts all profile fingerprints, proxy settings, extensions, and tabs locally using PBKDF2-HMAC-SHA256 + AES-256-GCM. Zero cloud accounts or third-party servers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Backup Label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("E2EE Vault Passphrase (min 4 chars)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onCreateBackup(label, passphrase) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("create_encrypted_backup_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create Encrypted Snapshot")
            }
        }

        StealthSectionCard("Import Portable Encrypted Backup") {
            OutlinedTextField(
                value = importBlob,
                onValueChange = { importBlob = it },
                label = { Text("Paste v1:e2ee:... encrypted blob") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    onRestoreBackup(importBlob, passphrase, "Imported Snapshot")
                    importBlob = ""
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("import_encrypted_backup_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Decrypt & Restore Profiles")
            }
        }

        StealthSectionCard("Saved Encrypted Vault Archives") {
            when (backupsState) {
                UiState.Loading -> Text("Loading encrypted backups...", style = MaterialTheme.typography.bodySmall)
                is UiState.Error -> Text(backupsState.message, color = MaterialTheme.colorScheme.error)
                is UiState.Success -> {
                    if (backupsState.data.isEmpty()) {
                        Text(
                            "No encrypted snapshots created yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        backupsState.data.forEach { bk ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bk.label, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${bk.profileCount} profiles · SHA256: ${bk.checksumSha256.take(14)}…",
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { clipboard.setText(AnnotatedString(bk.encryptedBlob)) }) {
                                        Icon(
                                            Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy encrypted backup",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { onRestoreBackup(bk.encryptedBlob, passphrase, bk.label) }) {
                                        Icon(
                                            Icons.Rounded.Restore,
                                            contentDescription = "Restore backup",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(onClick = { onDeleteBackup(bk.id) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete backup"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
