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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.data.model.FingerprintConfig
import com.example.data.model.MediaDevicesMode
import com.example.data.model.OsPreset
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FingerprintPanel(
    profile: BrowserProfile,
    onUpdateFingerprint: (OsPreset?, (FingerprintConfig) -> FingerprintConfig) -> Unit,
    onRandomize: (OsPreset) -> Unit,
    onRunDiagnostics: () -> Unit
) {
    val fp = profile.fingerprintConfig
    val os = profile.osPresetEnum
    var customUa by remember(profile.id, fp.userAgent) { mutableStateOf(fp.userAgent) }
    var customRenderer by remember(profile.id, fp.webglRenderer) { mutableStateOf(fp.webglRenderer) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Quick Action Row: Randomize + Live Inspector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { onRandomize(os) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("fp_randomize_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Randomize")
            }
            OutlinedButton(
                onClick = onRunDiagnostics,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("fp_inspect_live_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Inspect Live")
            }
        }

        // 1. User-Agent & OS Spoofing
        StealthSectionCard("1 · User-Agent & OS Spoofing") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OsPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = os == preset,
                        onClick = {
                            val next = FingerprintConfig.randomizedFor(preset)
                            onUpdateFingerprint(preset) { next }
                        },
                        label = { Text(preset.displayName) }
                    )
                }
            }
            OutlinedTextField(
                value = customUa,
                onValueChange = { customUa = it },
                label = { Text("Spoofed User-Agent") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )
            if (customUa != fp.userAgent) {
                Button(
                    onClick = { onUpdateFingerprint(null) { it.copy(userAgent = customUa.trim()) } },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Apply Custom User-Agent")
                }
            }
        }

        // 2. Canvas & WebGL Spoofing
        StealthSectionCard("2 · Canvas & WebGL Spoofing") {
            StealthToggleRow(
                title = "Deterministic Canvas 2D Noise",
                subtitle = "Seed #${fp.noiseSeed} · Consistent per profile",
                checked = fp.canvasNoiseEnabled,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(canvasNoiseEnabled = checked) } }
            )
            StealthToggleRow(
                title = "WebGL Vendor & GPU Renderer Mask",
                subtitle = "Vendor: ${fp.webglVendor}",
                checked = fp.webglSpoofEnabled,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(webglSpoofEnabled = checked) } }
            )
            OutlinedTextField(
                value = customRenderer,
                onValueChange = { customRenderer = it },
                label = { Text("Spoofed GPU Renderer") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (customRenderer != fp.webglRenderer) {
                Button(
                    onClick = { onUpdateFingerprint(null) { it.copy(webglRenderer = customRenderer.trim()) } },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Save GPU Renderer")
                }
            }
        }

        // 3. AudioContext & Hardware Spoofing
        StealthSectionCard("3 · AudioContext, CPU & Device Memory") {
            StealthToggleRow(
                title = "AudioContext Fingerprint Masking",
                subtitle = "Perturbs AudioBuffer & AnalyserNode harmonic signature",
                checked = fp.audioMaskEnabled,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(audioMaskEnabled = checked) } }
            )
            Text("Hardware Concurrency (CPU Cores)", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 4, 8, 12, 16).forEach { cores ->
                    FilterChip(
                        selected = fp.hardwareConcurrency == cores,
                        onClick = { onUpdateFingerprint(null) { it.copy(hardwareConcurrency = cores) } },
                        label = { Text("$cores cores") }
                    )
                }
            }
            Text("Device Memory (RAM)", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(4, 8, 16, 32).forEach { gb ->
                    FilterChip(
                        selected = fp.deviceMemoryGb == gb,
                        onClick = { onUpdateFingerprint(null) { it.copy(deviceMemoryGb = gb) } },
                        label = { Text("$gb GB") }
                    )
                }
            }
        }

        // 4. Screen Resolution, Color Depth & Pixel Ratio
        StealthSectionCard("4 · Screen Resolution & Color Depth") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    1920 to 1080,
                    2560 to 1440,
                    1728 to 1117,
                    1440 to 900,
                    412 to 915
                ).forEach { (w, h) ->
                    FilterChip(
                        selected = fp.screenWidth == w && fp.screenHeight == h,
                        onClick = { onUpdateFingerprint(null) { it.copy(screenWidth = w, screenHeight = h) } },
                        label = { Text("${w}×${h}") }
                    )
                }
            }
            Text("Color Depth", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(24, 30, 32).forEach { depth ->
                    FilterChip(
                        selected = fp.colorDepth == depth,
                        onClick = { onUpdateFingerprint(null) { it.copy(colorDepth = depth) } },
                        label = { Text("$depth-bit") }
                    )
                }
            }
        }

        // 5. Fonts, Plugins, MediaDevices, Client Hints, Battery & Sensors
        StealthSectionCard("5 · Fonts, Media, Client Hints & Sensors") {
            StealthToggleRow(
                title = "OS-Matched Font Enumeration",
                subtitle = "Restricts font probing to ${os.displayName} fonts",
                checked = fp.fontControlEnabled,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(fontControlEnabled = checked) } }
            )
            StealthToggleRow(
                title = "Plugin & MimeType Control",
                subtitle = "Masks installed browser plugins list",
                checked = fp.pluginControlEnabled,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(pluginControlEnabled = checked) } }
            )
            Text("MediaDevices API (Mic / Webcam / Speakers)", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MediaDevicesMode.entries.forEach { mode ->
                    FilterChip(
                        selected = fp.mediaDevicesMode == mode,
                        onClick = { onUpdateFingerprint(null) { it.copy(mediaDevicesMode = mode) } },
                        label = { Text(mode.label) }
                    )
                }
            }
            StealthToggleRow(
                title = "Client Hints (Sec-CH-UA) Consistency",
                subtitle = "Aligns HTTP Sec-CH-UA headers & userAgentData with OS",
                checked = fp.clientHintsSync,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(clientHintsSync = checked) } }
            )
            StealthToggleRow(
                title = "Block Battery & Motion Sensors",
                subtitle = "Spoofs battery status; blocks accelerometer & gyroscope",
                checked = fp.blockBatterySensors,
                onCheckedChange = { checked -> onUpdateFingerprint(null) { it.copy(blockBatterySensors = checked) } }
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun StealthSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
fun StealthToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
