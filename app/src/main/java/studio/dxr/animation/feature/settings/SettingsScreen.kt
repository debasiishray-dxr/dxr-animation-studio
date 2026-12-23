package studio.dxr.animation.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import studio.dxr.animation.d3.DxrRenderCapabilities
import studio.dxr.animation.nativebridge.DxrNativeEngine
import studio.dxr.animation.rendering.FilamentEvaluationNotes
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill

@Composable
fun SettingsScreen(
    projectCount: Int,
    assetCount: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val capReport = remember(context) { DxrRenderCapabilities.probe(context) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = DxrInkPrimary,
                )
                Text(
                    text = "Build identity, architecture status & privacy",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Build Identity Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Application Identity", style = MaterialTheme.typography.titleLarge, color = DxrInkPrimary)
                    InfoRow("Application", stringResource(R.string.app_name))
                    InfoRow("Studio", stringResource(R.string.studio_name))
                    InfoRow("Application ID", BuildConfig.APPLICATION_ID)
                    InfoRow("Version", "${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
                    InfoRow("Stored Projects (Room)", "$projectCount")
                    InfoRow("Registered Assets (SAF)", "$assetCount")
                }
            }

            // Honest Subsystem Status Matrix
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Phase 7 Architecture Status", style = MaterialTheme.typography.titleLarge, color = DxrInkPrimary)
                    StatusRow("Room Metadata Persistence (v6 + Migrations)", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("SAF PNG/JPEG/WebP Import & LRU Cache", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("2D / 2.5D Compositor & Camera", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("3D Engine (${FilamentEvaluationNotes.CANDIDATE_NAME})", "Integrated", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow(
                        "EGL / Filament Offscreen 3D",
                        if (capReport.eglAvailable && capReport.filamentNativeAvailable) "Ready" else "Device GPU Req",
                        if (capReport.eglAvailable && capReport.filamentNativeAvailable) DxrSuccess else DxrWarning,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("Unified Audio Engine & Waveform Sync", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("Lip-Sync (Manual / RMS / Phoneme CSV)", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("Unified Composition, Lyrics, Transitions & FX", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("MP4 Export (MediaCodec H.264 / AAC + FGS)", "Active", DxrSuccess)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("Neural ASR Phoneme Extraction", "CSV Only", DxrMagenta)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StatusRow("C++17 / JNI Native Layer", if (DxrNativeEngine.isNativeLoaded) "Loaded" else "Prepared", if (DxrNativeEngine.isNativeLoaded) DxrSuccess else DxrWarning)
                    Text(
                        text = DxrNativeEngine.safeEngineVersion(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Live Device Capability Summary Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Device Capability Probe", style = MaterialTheme.typography.titleLarge, color = DxrInkPrimary)
                    Text(
                        text = capReport.toReadableSummary(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Privacy Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DxrCyan.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = DxrCyan, modifier = Modifier.size(22.dp))
                    Column {
                        Text("Privacy & Storage Policy", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.settings_privacy_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelSmall, color = DxrInkPrimary)
    }
}

@Composable
private fun StatusRow(label: String, badge: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary, modifier = Modifier.weight(1f))
        DxrBadgePill(text = badge, accent = accent)
    }
}
