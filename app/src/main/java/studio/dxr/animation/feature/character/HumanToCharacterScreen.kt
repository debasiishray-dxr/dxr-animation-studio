package studio.dxr.animation.feature.character

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import studio.dxr.animation.character.BodyType
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.FacialExpression
import studio.dxr.animation.character.FacialStructure
import studio.dxr.animation.character.HairStyle
import studio.dxr.animation.character.HumanToCharStage
import studio.dxr.animation.character.OutfitStyle
import studio.dxr.animation.human2char.CharacterDraft
import studio.dxr.animation.human2char.CropPreset
import studio.dxr.animation.human2char.CropRectNormalized
import studio.dxr.animation.human2char.HumanToCharStep
import studio.dxr.animation.human2char.HumanToCharUiState
import studio.dxr.animation.human2char.ModelHealthReport
import studio.dxr.animation.human2char.PreviewCompareMode
import studio.dxr.animation.human2char.SegmentationClass
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill
import kotlin.math.roundToInt

data class HumanToCharActions(
    val onSelectStep: (HumanToCharStep) -> Unit = {},
    val onPickPhoto: () -> Unit = {},
    val onPickPhotoSafFallback: () -> Unit = {},
    val onRemovePhoto: () -> Unit = {},
    val onSelectCropPreset: (CropPreset) -> Unit = {},
    val onUpdateCropRect: (CropRectNormalized) -> Unit = {},
    val onToggleNormalizeLighting: (Boolean) -> Unit = {},
    val onRefreshModels: () -> Unit = {},
    val onStartAnalysis: () -> Unit = {},
    val onCancelAnalysis: () -> Unit = {},
    val onUpdateDraftSpec: (CustomCharacterSpec.() -> CustomCharacterSpec) -> Unit = {},
    val onSelectJointPart: (CharacterRigPart) -> Unit = {},
    val onUpdateJointRotation: (CharacterRigPart, Float) -> Unit = { _, _ -> },
    val onResetJoints: () -> Unit = {},
    val onToggleSkeletonOverlay: () -> Unit = {},
    val onToggleReferenceUnderlay: () -> Unit = {},
    val onSetCompareMode: (PreviewCompareMode) -> Unit = {},
    val onGenerateGlbPreview: () -> Unit = {},
    val onSaveDraft: () -> Unit = {},
    val onReopenDraft: (CharacterDraft) -> Unit = {},
    val onDeleteDraft: (CharacterDraft) -> Unit = {},
    val onExportDraftBundle: () -> Unit = {},
    val onRegisterInAssetLibrary: () -> Unit = {},
)

@Composable
fun HumanToCharacterScreen(
    state: HumanToCharUiState,
    actions: HumanToCharActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val wide = maxWidth >= 700.dp
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Privacy & on-device guarantee banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DxrPurple.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, DxrPurple.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().testTag("h2c_privacy_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "On-device privacy protection",
                        tint = DxrCyan,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "100% On-Device AI Pipeline — Zero Uploads",
                            style = MaterialTheme.typography.titleMedium,
                            color = DxrInkPrimary,
                        )
                        Text(
                            text = stringResource(R.string.character_foundation_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 5-Step workflow bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HumanToCharStep.entries.forEach { step ->
                    val selected = state.activeStep == step
                    Surface(
                        onClick = { actions.onSelectStep(step) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, DxrCyan) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("h2c_step_${step.name.lowercase()}"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = step.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            when (state.activeStep) {
                HumanToCharStep.IMPORT -> ImportStepContent(state = state, actions = actions, wide = wide)
                HumanToCharStep.ANALYZE -> AnalyzeStepContent(state = state, actions = actions)
                HumanToCharStep.CUSTOMIZE -> CustomizeStepContent(state = state, actions = actions)
                HumanToCharStep.PREVIEW -> PreviewStepContent(
                    state = state,
                    onSetCompareMode = actions.onSetCompareMode,
                    onToggleSkeleton = actions.onToggleSkeletonOverlay,
                    onToggleReference = actions.onToggleReferenceUnderlay,
                    onSelectJoint = actions.onSelectJointPart,
                    onUpdateJointRotation = actions.onUpdateJointRotation,
                    onResetJoints = actions.onResetJoints,
                    onGenerateGlbPreview = actions.onGenerateGlbPreview,
                )
                HumanToCharStep.SAVE -> SaveStepContent(state = state, actions = actions)
            }
        }
    }
}

@Composable
private fun ImportStepContent(
    state: HumanToCharUiState,
    actions: HumanToCharActions,
    wide: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Photo picker actions
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = actions.onPickPhoto,
                colors = ButtonDefaults.buttonColors(containerColor = DxrRed),
                modifier = Modifier.weight(1f).height(48.dp).testTag("h2c_pick_photo_button"),
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (state.importedPhotoPath == null) "Select Photo" else "Replace Photo")
            }
            if (state.importedPhotoPath != null) {
                OutlinedButton(
                    onClick = actions.onRemovePhoto,
                    modifier = Modifier.height(48.dp).testTag("h2c_remove_photo_button"),
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove imported photo", modifier = Modifier.size(18.dp))
                }
            } else {
                OutlinedButton(
                    onClick = actions.onPickPhotoSafFallback,
                    modifier = Modifier.height(48.dp).testTag("h2c_pick_saf_button"),
                ) {
                    Text("Browse")
                }
            }
        }

        // Preview + Crop Controls
        CropPreviewFrame(photoPath = state.importedPhotoPath, cropRect = state.cropRect)

        // Crop presets
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropPreset.entries.forEach { preset ->
                H2cToggleChip(
                    label = preset.label,
                    selected = state.cropPreset == preset,
                    accent = DxrCyan,
                    tag = "h2c_crop_preset_${preset.name.lowercase()}",
                    onClick = { actions.onSelectCropPreset(preset) },
                )
            }
        }

        // Crop edge sliders + Lighting toggle
        if (state.importedPhotoPath != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Crop & Preprocess", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    Text(
                        text = "Source: ${state.importedPhotoWidth}×${state.importedPhotoHeight}px",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CropSliderRow("Top", state.cropRect.top, 0f..0.7f) {
                        actions.onUpdateCropRect(state.cropRect.copy(top = it))
                    }
                    CropSliderRow("Bottom", state.cropRect.bottom, 0.3f..1f) {
                        actions.onUpdateCropRect(state.cropRect.copy(bottom = it))
                    }
                    CropSliderRow("Left", state.cropRect.left, 0f..0.7f) {
                        actions.onUpdateCropRect(state.cropRect.copy(left = it))
                    }
                    CropSliderRow("Right", state.cropRect.right, 0.3f..1f) {
                        actions.onUpdateCropRect(state.cropRect.copy(right = it))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Gentle lighting balance", style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary)
                        Switch(
                            checked = state.normalizeLighting,
                            onCheckedChange = actions.onToggleNormalizeLighting,
                            modifier = Modifier.testTag("h2c_toggle_lighting"),
                        )
                    }
                }
            }
        }

        // Model health status cards
        if (wide) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                state.segmenterHealth?.let { ModelHealthCard(it, "h2c_health_segmenter", Modifier.weight(1f)) }
                state.poseHealth?.let { ModelHealthCard(it, "h2c_health_pose", Modifier.weight(1f)) }
            }
        } else {
            state.segmenterHealth?.let { ModelHealthCard(it, "h2c_health_segmenter", Modifier.fillMaxWidth()) }
            state.poseHealth?.let { ModelHealthCard(it, "h2c_health_pose", Modifier.fillMaxWidth()) }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = actions.onRefreshModels,
                modifier = Modifier.height(48.dp).testTag("h2c_refresh_models"),
            ) {
                Text("Check Models")
            }
            Button(
                onClick = actions.onStartAnalysis,
                enabled = state.importedPhotoPath != null && !state.isAnalyzing,
                colors = ButtonDefaults.buttonColors(containerColor = DxrCyan, contentColor = Color(0xFF0A0A0F)),
                modifier = Modifier.weight(1f).height(48.dp).testTag("h2c_start_analysis_button"),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Analyze Photo")
            }
        }
    }
}

@Composable
private fun AnalyzeStepContent(
    state: HumanToCharUiState,
    actions: HumanToCharActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = actions.onStartAnalysis,
                enabled = state.importedPhotoPath != null && !state.isAnalyzing,
                colors = ButtonDefaults.buttonColors(containerColor = DxrCyan, contentColor = Color(0xFF0A0A0F)),
                modifier = Modifier.weight(1f).height(48.dp).testTag("h2c_analyze_run_button"),
            ) {
                Text(if (state.draft == null) "Run On-Device Analysis" else "Re-run Analysis")
            }
            if (state.isAnalyzing) {
                OutlinedButton(
                    onClick = actions.onCancelAnalysis,
                    modifier = Modifier.height(48.dp).testTag("h2c_cancel_analysis_button"),
                ) {
                    Text("Cancel")
                }
            }
        }

        // Live progress
        state.progress?.let { prog ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.isAnalyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DxrCyan, strokeWidth = 2.dp)
                        }
                        Text(prog.stage.title, style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    }
                    LinearProgressIndicator(
                        progress = { prog.fraction.coerceIn(0f, 1f) },
                        color = DxrCyan,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(prog.statusText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Error or Model Unavailable honest notice
        state.analysisError?.let { err ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DxrRed.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, DxrRed.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth().testTag("h2c_analysis_error"),
            ) {
                Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = DxrRed, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = if (state.isModelUnavailableError) "On-Device AI Model Unavailable" else "Analysis Notice",
                            style = MaterialTheme.typography.titleMedium,
                            color = DxrInkPrimary,
                        )
                        Text(err, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Per-stage confidence meters
        if (state.stageConfidences.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Stage Confidence", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    listOf(
                        HumanToCharStage.SEGMENTATION,
                        HumanToCharStage.POSE_ESTIMATION,
                        HumanToCharStage.APPEARANCE_EXTRACTION,
                    ).forEach { stage ->
                        val conf = state.stageConfidences[stage] ?: 0f
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(stage.title, style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary)
                                Text("${(conf * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = DxrCyan)
                            }
                            LinearProgressIndicator(
                                progress = { conf.coerceIn(0f, 1f) },
                                color = if (conf >= 0.55f) DxrCyan else DxrWarning,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        // Multiclass Segmentation Coverage Breakdown
        state.segmentationResult?.let { seg ->
            val total = (seg.maskWidth * seg.maskHeight).coerceAtLeast(1).toFloat()
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Segmentation Classes (${seg.inferenceMs} ms)", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    SegmentationClass.entries.filter { it.isForeground }.forEach { cls ->
                        val pct = ((seg.classPixelCounts[cls] ?: 0) / total) * 100f
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(cls.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${pct.roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary)
                        }
                    }
                }
            }
        }

        // Warnings (missing joints, low confidence, upper-body only)
        val warnings = state.draft?.warnings.orEmpty()
        if (warnings.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DxrWarning.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, DxrWarning.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = DxrWarning, modifier = Modifier.size(18.dp))
                        Text("Detected Notes & Warnings", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    }
                    warnings.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomizeStepContent(
    state: HumanToCharUiState,
    actions: HumanToCharActions,
) {
    val spec = state.draftSpec
    val appearance = state.extractedAppearance
    val skinPalette = listOf(0xFFF3D2BA, 0xFFD9B08C, 0xFFC28E68, 0xFF9B6B4A, 0xFF6B4229, 0xFF472B1B)
    val hairPalette = listOf(0xFF1E1E28, 0xFF4A3123, 0xFFC08A48, 0xFF9F1239, 0xFF6D28D9, 0xFFE2E8F0)
    val outfitPalette = listOf(0xFFFF1E3C, 0xFFE0119D, 0xFF00E5FF, 0xFF8B5CF6, 0xFF2DD4BF, 0xFF2B2B3A)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = spec.name,
            onValueChange = { next -> actions.onUpdateDraftSpec { copy(name = next) } },
            label = { Text("Character Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("h2c_character_name_input"),
        )

        // Measured proportions readout
        appearance?.proportions?.let { p ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Measured Proportions", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    Text(
                        text = "Shoulder/Hip: ${p.shoulderToHipRatio?.let { String.format("%.2f", it) } ?: "N/A"} • " +
                            "Torso/Leg: ${p.torsoToLegRatio?.let { String.format("%.2f", it) } ?: "N/A"} • " +
                            "Head/Body: ${p.headToBodyRatio?.let { String.format("%.2f", it) } ?: "N/A"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = DxrCyan,
                    )
                    if (p.isUpperBodyOnly) {
                        Text(
                            text = "Upper-body framing detected — lower body ratios are omitted rather than guessed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrWarning,
                        )
                    }
                }
            }
        }

        // Style presets (all 7 CharacterStyle values)
        H2cOptionRow("Style Preset", CharacterStyle.entries.map { it to it.label }, spec.style, "h2c_style") { s ->
            actions.onUpdateDraftSpec { copy(style = s) }
        }
        H2cOptionRow("Body Type", BodyType.entries.map { it to it.label }, spec.bodyType, "h2c_body") { b ->
            actions.onUpdateDraftSpec { copy(bodyType = b) }
        }
        H2cOptionRow("Facial Structure", FacialStructure.entries.map { it to it.label }, spec.facialStructure, "h2c_face") { f ->
            actions.onUpdateDraftSpec { copy(facialStructure = f) }
        }
        H2cOptionRow("Hairstyle", HairStyle.entries.map { it to it.label }, spec.hairStyle, "h2c_hairstyle") { h ->
            actions.onUpdateDraftSpec { copy(hairStyle = h) }
        }
        H2cOptionRow("Outfit", OutfitStyle.entries.map { it to it.label }, spec.outfitStyle, "h2c_outfit") { o ->
            actions.onUpdateDraftSpec { copy(outfitStyle = o) }
        }
        H2cOptionRow("Expression", FacialExpression.entries.map { it to it.label }, spec.expression, "h2c_expr") { e ->
            actions.onUpdateDraftSpec { copy(expression = e) }
        }

        ColorChipRowEditable("Skin Tone", appearance?.skinColorHex, spec.skinToneHex, skinPalette) { hex ->
            actions.onUpdateDraftSpec { copy(skinToneHex = hex) }
        }
        ColorChipRowEditable("Hair Color", appearance?.hairColorHex, spec.hairColorHex, hairPalette) { hex ->
            actions.onUpdateDraftSpec { copy(hairColorHex = hex) }
        }
        ColorChipRowEditable("Outfit Color", appearance?.clothingPaletteHex?.firstOrNull(), spec.outfitColorHex, outfitPalette) { hex ->
            actions.onUpdateDraftSpec { copy(outfitColorHex = hex) }
        }
        ColorChipRowEditable("Accent Color", appearance?.clothingPaletteHex?.getOrNull(1), spec.accentColorHex, outfitPalette) { hex ->
            actions.onUpdateDraftSpec { copy(accentColorHex = hex) }
        }
    }
}

@Composable
private fun SaveStepContent(
    state: HumanToCharUiState,
    actions: HumanToCharActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = actions.onSaveDraft,
                enabled = state.draft != null && !state.isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = DxrRed),
                modifier = Modifier.weight(1f).height(48.dp).testTag("h2c_save_draft_button"),
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.isSaving) "Saving..." else "Save to Library")
            }
            OutlinedButton(
                onClick = actions.onExportDraftBundle,
                enabled = state.draft != null && !state.isExporting,
                modifier = Modifier.weight(1f).height(48.dp).testTag("h2c_export_bundle_button"),
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.isExporting) "Exporting..." else "Export ZIP")
            }
        }

        OutlinedButton(
            onClick = actions.onRegisterInAssetLibrary,
            enabled = state.draft != null,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("h2c_register_assets_button"),
        ) {
            Text("Add Cutout / GLB to Asset Library")
        }

        state.lastExportMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DxrCyan.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = DxrInkPrimary,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Text("Saved Character Drafts (${state.savedDrafts.size})", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
        if (state.savedDrafts.isEmpty()) {
            Text(
                text = "No saved photo-derived drafts yet. Analyze a photo and tap Save to Library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.savedDrafts.forEach { saved ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(saved.name, style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                            Text(
                                text = "${saved.spec.style.label} • ${saved.representationType.label} • " +
                                    "Seg ${(saved.segmentationConfidence * 100).roundToInt()}% / Pose ${(saved.poseConfidence * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { actions.onReopenDraft(saved) },
                            modifier = Modifier.height(48.dp).testTag("h2c_reopen_${saved.id.take(8)}"),
                        ) {
                            Text("Open")
                        }
                        OutlinedButton(
                            onClick = { actions.onDeleteDraft(saved) },
                            modifier = Modifier.height(48.dp).testTag("h2c_delete_${saved.id.take(8)}"),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete saved draft", tint = DxrRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CropSliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "$label ${(value * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = DxrCyan, activeTrackColor = DxrCyan),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ModelHealthCard(report: ModelHealthReport, tag: String, modifier: Modifier = Modifier) {
    val accent = if (report.isReady) DxrCyan else DxrWarning
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier.testTag(tag),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (report.isReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = report.status.label,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(report.descriptor.displayName, style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary)
                Text(report.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DxrBadgePill(text = report.status.label, accent = accent)
        }
    }
}

@Composable
private fun <T> H2cOptionRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    tagPrefix: String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (item, label) ->
                H2cToggleChip(
                    label = label,
                    selected = item == selected,
                    accent = DxrRed,
                    tag = "${tagPrefix}_${label.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                    onClick = { onSelect(item) },
                )
            }
        }
    }
}
