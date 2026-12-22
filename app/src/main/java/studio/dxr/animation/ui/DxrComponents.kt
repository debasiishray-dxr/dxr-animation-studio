package studio.dxr.animation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import studio.dxr.animation.core.ProjectValidator
import studio.dxr.animation.core.ResolutionPreset
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun dxrAccentGradient(): Brush = Brush.horizontalGradient(
    colors = listOf(DxrRed, DxrMagenta),
)

fun dxrRimGradient(): Brush = Brush.linearGradient(
    colors = listOf(DxrCyan.copy(alpha = 0.55f), DxrPurple.copy(alpha = 0.45f), DxrMagenta.copy(alpha = 0.45f)),
)

fun formatStudioDate(epochMs: Long): String {
    val formatter = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault())
    return formatter.format(Date(epochMs))
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "Unknown size"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}

@Composable
fun DxrBadgePill(
    text: String,
    accent: Color = DxrCyan,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun DxrGradientButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (enabled) dxrAccentGradient()
                else Brush.horizontalGradient(listOf(Color(0xFF2B2B38), Color(0xFF2B2B38))),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = DxrInkPrimary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = DxrInkPrimary,
            )
        }
    }
}

@Composable
fun DxrModeBadge(mode: WorkspaceMode) {
    val color = when (mode) {
        WorkspaceMode.MODE_2D -> DxrRed
        WorkspaceMode.MODE_2_5D -> DxrMagenta
        WorkspaceMode.MODE_3D -> DxrCyan
    }
    DxrBadgePill(text = mode.shortLabel, accent = color)
}

@Composable
fun NewProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, mode: WorkspaceMode, res: ResolutionPreset, fps: Int, durationSec: Int) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(WorkspaceMode.MODE_2D) }
    var resolution by remember { mutableStateOf(ResolutionPreset.HD_1080P) }
    var fps by remember { mutableIntStateOf(24) }
    var durationSecText by remember { mutableStateOf("10") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(
                text = stringResource(R.string.dialog_new_project_title),
                style = MaterialTheme.typography.headlineMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        errorMessage = null
                    },
                    label = { Text(stringResource(R.string.dialog_project_name)) },
                    placeholder = { Text("e.g., Cyber Pulse Music Video") },
                    singleLine = true,
                    isError = errorMessage != null,
                    supportingText = errorMessage?.let { msg -> { Text(msg) } },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DxrRed,
                        cursorColor = DxrRed,
                        focusedLabelColor = DxrRed,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_project_name_input"),
                )

                Text(
                    text = stringResource(R.string.dialog_project_mode),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorkspaceMode.entries.forEach { option ->
                        val selected = option == mode
                        Surface(
                            onClick = { mode = option },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (selected) DxrRed else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("new_project_mode_${option.shortLabel}"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = option.shortLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.dialog_project_resolution),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ResolutionPreset.entries.forEach { preset ->
                        val selected = preset == resolution
                        Surface(
                            onClick = { resolution = preset },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) DxrCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (selected) DxrCyan else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.dialog_project_fps),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProjectValidator.supportedFrameRates.forEach { rate ->
                        val selected = rate == fps
                        Surface(
                            onClick = { fps = rate },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (selected) DxrMagenta else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            ) {
                                Text(
                                    text = "$rate fps",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = durationSecText,
                    onValueChange = { input ->
                        durationSecText = input.filter { it.isDigit() }.take(4)
                    },
                    label = { Text(stringResource(R.string.dialog_project_duration)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DxrMagenta,
                        cursorColor = DxrMagenta,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isEmpty()) {
                        errorMessage = "Please enter a project name."
                        return@Button
                    }
                    val duration = durationSecText.toIntOrNull()?.coerceIn(1, 3600) ?: 10
                    onCreate(trimmed, mode, resolution, fps, duration)
                },
                colors = ButtonDefaults.buttonColors(containerColor = DxrRed),
                modifier = Modifier.testTag("new_project_confirm_button"),
            ) {
                Text(stringResource(R.string.dialog_create))
            }
        },
    )
}
