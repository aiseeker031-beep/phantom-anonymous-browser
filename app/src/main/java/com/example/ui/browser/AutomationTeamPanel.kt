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
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Launch
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
        // 1. Human-Like Typing Simulation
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

        // 2. Local REST API & Headless Automation (Puppeteer / Playwright / Selenium)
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

            // Headless Stealth Fetch Runner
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
    isSignedIn: Boolean,
    authBusy: Boolean,
    authError: String?,
    onSignInWithGoogle: () -> Unit,
    activeProfile: BrowserProfile,
    ownedSharesState: UiState<List<SharedProfileGrant>>,
    receivedSharesState: UiState<List<SharedProfileGrant>>,
    onShareProfile: (email: String, role: ShareRole, notes: String) -> Unit,
    onUpdateRole: (shareId: String, role: ShareRole) -> Unit,
    onRevokeShare: (shareId: String) -> Unit,
    onLaunchShared: (SharedProfileGrant) -> Unit
) {
    var teammateEmail by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(ShareRole.LAUNCH) }
    var shareNotes by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!isSignedIn) {
            CloudSignInPromptCard(
                title = "Optional Cloud Account for Team Sharing",
                description = "Phantom runs 100% anonymously on-device by default. Sign in with Google only if you want to share redacted profiles with teammates using View, Launch, or Edit permissions.",
                authBusy = authBusy,
                authError = authError,
                onSignInWithGoogle = onSignInWithGoogle
            )
        } else {
            StealthSectionCard("Share '${activeProfile.name}' (Zero-Credential Leak)") {
            Text(
                text = "Raw passwords and proxy credentials are automatically stripped before sharing. Collaborators only receive the selected permission tier.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = teammateEmail,
                onValueChange = { teammateEmail = it },
                label = { Text("Teammate Google Email") },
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
                    if (teammateEmail.contains("@")) {
                        onShareProfile(teammateEmail, selectedRole, shareNotes)
                        teammateEmail = ""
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
                Text("Grant ${selectedRole.label} Access")
            }
        }

        StealthSectionCard("Profiles You Shared") {
            when (ownedSharesState) {
                UiState.Loading -> Text("Loading team grants...", style = MaterialTheme.typography.bodySmall)
                is UiState.Error -> Text(ownedSharesState.message, color = MaterialTheme.colorScheme.error)
                is UiState.Success -> {
                    if (ownedSharesState.data.isEmpty()) {
                        Text(
                            "No active team shares yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        ownedSharesState.data.forEach { grant ->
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
                                                grant.memberEmail,
                                                fontFamily = MonoFontFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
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

        StealthSectionCard("Shared With You") {
            when (receivedSharesState) {
                UiState.Loading -> Text("Checking incoming team profiles...", style = MaterialTheme.typography.bodySmall)
                is UiState.Error -> Text(receivedSharesState.message, color = MaterialTheme.colorScheme.error)
                is UiState.Success -> {
                    if (receivedSharesState.data.isEmpty()) {
                        Text(
                            "No team profiles shared with your account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        receivedSharesState.data.forEach { grant ->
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
                                        Text(
                                            "${grant.profileName} · ${grant.shareRoleEnum.label}",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            "From ${grant.ownerEmail} · ${grant.fingerprintSummary}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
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
    isSignedIn: Boolean,
    authBusy: Boolean,
    authError: String?,
    onSignInWithGoogle: () -> Unit,
    backupsState: UiState<List<VaultBackupRecord>>,
    onCreateBackup: (label: String, passphrase: String) -> Unit,
    onRestoreBackup: (VaultBackupRecord, passphrase: String) -> Unit,
    onDeleteBackup: (String) -> Unit
) {
    var label by remember { mutableStateOf("Encrypted Snapshot") }
    var passphrase by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!isSignedIn) {
            CloudSignInPromptCard(
                title = "Optional Cloud Sync & E2EE Backup",
                description = "Your profiles and cookies are already encrypted locally on this device with Android Keystore AES-256-GCM. Sign in with Google only if you want encrypted cross-device Cloud Vault backups.",
                authBusy = authBusy,
                authError = authError,
                onSignInWithGoogle = onSignInWithGoogle
            )
        } else {
            StealthSectionCard("AES-256-GCM Encrypted Cloud Sync & Backup") {
            Text(
                text = "Encrypts all profile fingerprints, proxy metadata, extensions, and tabs locally with PBKDF2-HMAC-SHA256 + AES-256-GCM before uploading to Cloud Firestore.",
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
                Text("Encrypt & Sync Cloud Backup")
            }
        }

        StealthSectionCard("Cloud Vault Archives") {
            when (backupsState) {
                UiState.Loading -> Text("Loading encrypted backups...", style = MaterialTheme.typography.bodySmall)
                is UiState.Error -> Text(backupsState.message, color = MaterialTheme.colorScheme.error)
                is UiState.Success -> {
                    if (backupsState.data.isEmpty()) {
                        Text(
                            "No encrypted cloud backups created yet.",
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
                                    IconButton(onClick = { onRestoreBackup(bk, passphrase) }) {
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
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CloudSignInPromptCard(
    title: String,
    description: String,
    authBusy: Boolean,
    authError: String?,
    onSignInWithGoogle: () -> Unit
) {
    StealthSectionCard(title) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!authError.isNullOrBlank()) {
            Text(
                text = authError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Button(
            onClick = onSignInWithGoogle,
            enabled = !authBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("optional_cloud_sign_in_button"),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (authBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign in with Google")
            }
        }
    }
}
