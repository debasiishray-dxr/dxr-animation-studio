package studio.dxr.animation.video

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import studio.dxr.animation.d3.DxrRenderCapabilities
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ExportManagerScreen(
    projectName: String,
    durationMs: Long,
    audioClipCount: Int,
    settings: DxrExportSettings,
    exportResult: DxrExportResult,
    onUpdateSettings: (DxrExportSettings) -> Unit,
    onPickDestination: () -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    BackHandler(onBack = onBack)

    val isRunning = exportResult.status in listOf(
        ExportStatus.VALIDATING,
        ExportStatus.PREPARING_AUDIO,
        ExportStatus.RENDERING,
        ExportStatus.MUXING,
        ExportStatus.VERIFYING,
    )
    val sequence = remember(durationMs, settings.fps) {
        DxrRenderSequence(totalDurationMs = durationMs, fps = settings.fps)
    }
    val validation = remember(settings, durationMs) {
        EncoderCapabilityValidator.validate(settings, durationMs)
    }
    val estSizeMb = settings.estimateFileSizeBytes(durationMs) / (1024f * 1024f)
    val capReport = remember(context) { DxrRenderCapabilities.probe(context) }
    var showCapabilities by remember { mutableStateOf(false) }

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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("export_back_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = DxrInkPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Export Manager", style = MaterialTheme.typography.headlineSmall, color = DxrInkPrimary)
                    Text(
                        "$projectName • H.264 / AAC MP4 offline renderer",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Output file & SAF destination
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Output File", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    OutlinedTextField(
                        value = settings.outputFileName,
                        onValueChange = { onUpdateSettings(settings.copy(outputFileName = it)) },
                        label = { Text("Filename (saved as .mp4)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("export_filename_input"),
                    )
                    Text(
                        text = settings.outputUriString?.let { "SAF destination selected" }
                            ?: "Saving to app storage (or pick a folder with SAF)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.outputUriString != null) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onPickDestination,
                        modifier = Modifier.testTag("export_pick_saf_btn"),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Select Destination (SAF)")
                    }
                }
            }

            // Encoding Parameters
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Video Settings (H.264 / MP4)", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)

                    Text("Resolution", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ExportResolutionPreset.entries.forEach { preset ->
                            val supported = remember(preset, settings.fps) {
                                EncoderCapabilityValidator.isResolutionSupported(preset, settings.fps)
                            }
                            SelectChip(
                                label = if (supported) preset.label else "${preset.name} (N/A)",
                                selected = settings.resolution == preset,
                                accent = if (supported) DxrCyan else DxrWarning,
                                tag = "export_res_${preset.name.lowercase()}",
                            ) {
                                onUpdateSettings(settings.copy(resolution = preset))
                            }
                        }
                    }

                    Text("Frame Rate", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EncoderCapabilityValidator.supportedFps.forEach { fps ->
                            SelectChip(
                                label = "${fps} FPS",
                                selected = settings.fps == fps,
                                accent = DxrMagenta,
                                tag = "export_fps_$fps",
                            ) {
                                onUpdateSettings(settings.copy(fps = fps))
                            }
                        }
                    }

                    Text("Quality Preset", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ExportQualityPreset.entries.forEach { q ->
                            SelectChip(
                                label = q.label,
                                selected = settings.quality == q,
                                accent = DxrRed,
                                tag = "export_quality_${q.name.lowercase()}",
                            ) {
                                onUpdateSettings(settings.copy(quality = q))
                            }
                        }
                    }

                    if (settings.quality == ExportQualityPreset.CUSTOM) {
                        Text(
                            "Custom Bitrate: ${settings.customVideoBitrateBps / 1_000_000f} Mbps",
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrCyan,
                        )
                        Slider(
                            value = (settings.customVideoBitrateBps / 1_000_000f).coerceIn(1f, 50f),
                            onValueChange = { onUpdateSettings(settings.copy(customVideoBitrateBps = (it * 1_000_000).roundToInt())) },
                            valueRange = 1f..50f,
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Include Mixed Audio (AAC)", style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary)
                            Text(
                                "$audioClipCount clip(s) • ${settings.audioSampleRateHz / 1000} kHz • ${settings.audioBitrateBps / 1000} kbps",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.includeAudio,
                            onCheckedChange = { onUpdateSettings(settings.copy(includeAudio = it)) },
                            modifier = Modifier.testTag("export_include_audio_switch"),
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Run in Background Service", style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary)
                            Text("Keeps notification progress active during long renders", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.useBackgroundService,
                            onCheckedChange = { enabled ->
                                onUpdateSettings(settings.copy(useBackgroundService = enabled))
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                                    if (!granted) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                        )
                    }
                }
            }

            // Summary & Validation Banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    if (validation is ExportValidationResult.Invalid) DxrError else DxrCyan.copy(alpha = 0.45f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Duration: ${String.format("%.2f", durationMs / 1000f)}s  •  Frames: ${sequence.frameCount}  •  Bitrate: ${String.format("%.1f", settings.resolvedVideoBitrateBps() / 1_000_000f)} Mbps  •  Est: ${String.format("%.2f", estSizeMb)} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = DxrInkPrimary,
                    )
                    when (validation) {
                        is ExportValidationResult.Valid -> {
                            Text("Encoder validated: ${validation.encoderName ?: "H.264"}", style = MaterialTheme.typography.labelSmall, color = DxrSuccess)
                            validation.warnings.forEach { w ->
                                Text("Warning: $w", style = MaterialTheme.typography.labelSmall, color = DxrWarning)
                            }
                        }
                        is ExportValidationResult.Invalid -> {
                            Text("Cannot export: ${validation.reason}", style = MaterialTheme.typography.labelSmall, color = DxrError)
                            OutlinedButton(
                                onClick = {
                                    onUpdateSettings(
                                        settings.copy(
                                            resolution = capReport.recommendedResolution,
                                            fps = capReport.recommendedFps,
                                        ),
                                    )
                                },
                                modifier = Modifier.testTag("export_apply_recommended_btn"),
                            ) {
                                Text("Use Recommended (${capReport.recommendedResolution.name} @ ${capReport.recommendedFps} FPS)")
                            }
                        }
                    }
                }
            }

            // Device Compatibility Report (collapsible)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().testTag("export_capability_card"),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("export_capability_toggle")
                            .clickable { showCapabilities = !showCapabilities },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Device Compatibility Report", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
                            Text(
                                "EGL: ${if (capReport.eglAvailable) "Ready (${capReport.eglVersion})" else "Unavailable"} • Filament: ${if (capReport.filamentNativeAvailable) "Loaded" else "Unavailable"} • Max: ${capReport.maxSupportedResolutionLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (capReport.eglAvailable && capReport.filamentNativeAvailable) DxrSuccess else DxrWarning,
                            )
                        }
                        Text(
                            if (showCapabilities) "Hide" else "Details",
                            style = MaterialTheme.typography.labelMedium,
                            color = DxrCyan,
                        )
                    }
                    if (showCapabilities) {
                        Text(
                            text = capReport.toReadableSummary(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("export_capability_details"),
                        )
                    }
                }
            }

            // Progress / Result Card
            if (exportResult.status != ExportStatus.IDLE) {
                val accent = when (exportResult.status) {
                    ExportStatus.SUCCEEDED -> DxrSuccess
                    ExportStatus.FAILED -> DxrError
                    ExportStatus.CANCELLED -> DxrWarning
                    else -> DxrCyan
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = accent.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().testTag("export_status_card"),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                when (exportResult.status) {
                                    ExportStatus.SUCCEEDED -> Icons.Rounded.CheckCircle
                                    ExportStatus.FAILED -> Icons.Rounded.ErrorOutline
                                    else -> Icons.Rounded.MovieCreation
                                },
                                contentDescription = null,
                                tint = accent,
                            )
                            val etaSuffix = if (isRunning && exportResult.estimatedRemainingMs > 0L) {
                                " • ETA ${formatEta(exportResult.estimatedRemainingMs)}"
                            } else ""
                            Text(
                                "${exportResult.status.label} ${exportResult.progressPercent}% (${exportResult.renderedFrames}/${exportResult.frameCount})$etaSuffix",
                                style = MaterialTheme.typography.titleSmall,
                                color = DxrInkPrimary,
                            )
                        }
                        if (isRunning) {
                            LinearProgressIndicator(
                                progress = { exportResult.progress },
                                color = accent,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "${exportResult.widthPx}×${exportResult.heightPx} @ ${exportResult.fps} FPS • ${exportResult.encoderName ?: "H.264"} • ${exportResult.renderBackendName ?: "Unified Renderer"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        exportResult.errorMessage?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = accent)
                        }
                        if (exportResult.status == ExportStatus.SUCCEEDED) {
                            Text(
                                "File: ${exportResult.outputFileName} (${exportResult.fileSizeBytes / 1024} KB) • ${exportResult.widthPx}×${exportResult.heightPx} @ ${exportResult.fps} FPS • Video: ${exportResult.videoMime ?: "H.264"} • Audio: ${exportResult.audioMime ?: "None"} • Verified: ${exportResult.verifiedReopenable}",
                                style = MaterialTheme.typography.labelSmall,
                                color = DxrInkPrimary,
                            )
                            exportResult.outputFilePath?.let { path ->
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            val file = File(path)
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "video/mp4"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(share, "Share Exported Video"))
                                        }
                                    },
                                    modifier = Modifier.testTag("export_share_btn"),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share MP4")
                                }
                            }
                        }
                    }
                }
            }

            // Primary Action Buttons
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isRunning) {
                    OutlinedButton(
                        onClick = onCancelExport,
                        modifier = Modifier.weight(1f).testTag("export_cancel_btn"),
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = DxrError)
                        Spacer(Modifier.width(6.dp))
                        Text("Cancel Export", color = DxrError)
                    }
                } else {
                    Button(
                        onClick = onStartExport,
                        enabled = validation is ExportValidationResult.Valid,
                        colors = ButtonDefaults.buttonColors(containerColor = DxrRed),
                        modifier = Modifier.weight(1f).testTag("export_start_btn"),
                    ) {
                        Icon(Icons.Rounded.MovieCreation, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Export MP4")
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(tag)
            .clickable(onClick = onClick),
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (selected) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.height(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
private fun formatEta(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(1L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
