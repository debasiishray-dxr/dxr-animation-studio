package studio.dxr.animation.feature.character

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.character.HairStyle
import studio.dxr.animation.human2char.CharacterDraft
import studio.dxr.animation.recon3d.ImageTo3DModelRegistry
import studio.dxr.animation.recon3d.ImageTo3DModelSpec
import studio.dxr.animation.recon3d.MultiViewInputValidator
import studio.dxr.animation.recon3d.PolygonBudget
import studio.dxr.animation.recon3d.ReconAppearanceOverrides
import studio.dxr.animation.recon3d.ReconAssetRecord
import studio.dxr.animation.recon3d.ReconCameraAngle
import studio.dxr.animation.recon3d.ReconLightingPreset
import studio.dxr.animation.recon3d.ReconProviderType
import studio.dxr.animation.recon3d.ReconSourceView
import studio.dxr.animation.recon3d.ReconStep
import studio.dxr.animation.recon3d.ReconStylePreset
import studio.dxr.animation.recon3d.ReconUiState
import studio.dxr.animation.recon3d.ReconViewRole
import studio.dxr.animation.recon3d.ReconstructionMode
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill
import kotlin.math.roundToInt

data class Recon3DActions(
    val onSelectStep: (ReconStep) -> Unit = {},
    val onSetCharacterName: (String) -> Unit = {},
    val onSetMode: (ReconstructionMode) -> Unit = {},
    val onPickViewPhoto: (ReconViewRole) -> Unit = {},
    val onPickViewPhotoSaf: (ReconViewRole) -> Unit = {},
    val onRemoveViewPhoto: (ReconViewRole) -> Unit = {},
    val onImportFromPhase81Draft: (CharacterDraft) -> Unit = {},
    val onSelectStylePreset: (ReconStylePreset) -> Unit = {},
    val onSelectPolygonBudget: (PolygonBudget) -> Unit = {},
    val onToggleGenerateLods: (Boolean) -> Unit = {},
    val onSelectHairStyle: (HairStyle) -> Unit = {},
    val onUpdateAppearance: (ReconAppearanceOverrides.() -> ReconAppearanceOverrides) -> Unit = {},
    val onSetProviderType: (ReconProviderType) -> Unit = {},
    val onSelectModel: (String) -> Unit = {},
    val onUpdateExternalEndpoint: (String) -> Unit = {},
    val onSetExternalConsent: (Boolean) -> Unit = {},
    val onStartReconstruction: () -> Unit = {},
    val onCancelReconstruction: () -> Unit = {},
    val onSelectCameraAngle: (ReconCameraAngle) -> Unit = {},
    val onSelectLighting: (ReconLightingPreset) -> Unit = {},
    val onToggleWireframe: () -> Unit = {},
    val onToggleTransparentBg: () -> Unit = {},
    val onSelectLod: (Int) -> Unit = {},
    val onSaveRecord: () -> Unit = {},
    val onExportGlb: () -> Unit = {},
    val onOpenIn3DEditor: (ReconAssetRecord) -> Unit = {},
    val onReopenRecord: (ReconAssetRecord) -> Unit = {},
    val onDeleteRecord: (ReconAssetRecord) -> Unit = {},
)

@Composable
fun Reconstruction3DScreen(
    state: ReconUiState,
    actions: Recon3DActions,
    latestPhase81Draft: CharacterDraft? = null,
    modifier: Modifier = Modifier,
) {
    val isExternal = state.settings.providerType == ReconProviderType.EXTERNAL_GPU_SERVICE
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val wide = maxWidth >= 700.dp
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Honest capability & privacy banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isExternal) DxrWarning.copy(alpha = 0.14f) else DxrPurple.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, if (isExternal) DxrWarning.copy(alpha = 0.55f) else DxrPurple.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().testTag("recon_honesty_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = if (isExternal) Icons.Rounded.CloudUpload else Icons.Rounded.Shield,
                        contentDescription = if (isExternal) "External GPU opt-in" else "On-device local processing",
                        tint = if (isExternal) DxrWarning else DxrCyan,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isExternal) {
                                "External GPU Mode (Explicit Opt-In)"
                            } else {
                                "Local Geometry Engine (Non-Neural • Zero Uploads)"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = DxrInkPrimary,
                        )
                        Text(
                            text = if (isExternal) {
                                "Uploads selected view photos only after you grant consent and provide an HTTPS TripoSR / InstantMesh / SF3D endpoint."
                            } else {
                                "Builds real manifold GLB v2 meshes, UV atlases & LODs locally from segmentation silhouettes and pose proportions — not a neural diffusion mesh."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 5-Step Workflow Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ReconStep.entries.forEach { step ->
                    val selected = state.activeStep == step
                    Surface(
                        onClick = { actions.onSelectStep(step) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, DxrCyan) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("recon_step_${step.name.lowercase()}"),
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
                ReconStep.SOURCES -> ReconSourcesStep(state, actions, latestPhase81Draft, wide)
                ReconStep.STYLE -> ReconStyleStep(state, actions)
                ReconStep.RUN -> ReconRunStep(state, actions)
                ReconStep.PREVIEW -> Recon3DPreviewStage(
                    state = state,
                    onSelectAngle = actions.onSelectCameraAngle,
                    onSelectLighting = actions.onSelectLighting,
                    onToggleWireframe = actions.onToggleWireframe,
                    onToggleTransparentBg = actions.onToggleTransparentBg,
                    onSelectLod = actions.onSelectLod,
                )
                ReconStep.SAVE -> ReconSaveStep(state, actions)
            }
        }
    }
}

@Composable
private fun ReconSourcesStep(
    state: ReconUiState,
    actions: Recon3DActions,
    latestDraft: CharacterDraft?,
    wide: Boolean,
) {
    val alignment = MultiViewInputValidator.evaluate(state.settings.mode, state.sourceViews)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Single-View vs Multi-View toggle
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReconstructionMode.entries.forEach { mode ->
                H2cToggleChip(
                    label = mode.label,
                    selected = state.settings.mode == mode,
                    accent = DxrCyan,
                    tag = "recon_mode_${mode.name.lowercase()}",
                    onClick = { actions.onSetMode(mode) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            text = state.settings.mode.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (latestDraft != null && (latestDraft.croppedPhotoPath != null || latestDraft.sourcePhotoPath != null)) {
            OutlinedButton(
                onClick = { actions.onImportFromPhase81Draft(latestDraft) },
                border = BorderStroke(1.dp, DxrCyan),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("recon_import_phase81_draft"),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = DxrCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Use Phase 8.1 Draft \"${latestDraft.name}\" (Mask + Palette)")
            }
        }

        val roles = if (state.settings.mode == ReconstructionMode.SINGLE_VIEW) {
            listOf(ReconViewRole.FRONT)
        } else {
            ReconViewRole.entries
        }

        if (wide && roles.size > 1) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                roles.forEach { role ->
                    ReconViewSlotCard(role, state.sourceViews[role], actions, Modifier.weight(1f))
                }
            }
        } else {
            roles.forEach { role ->
                ReconViewSlotCard(role, state.sourceViews[role], actions, Modifier.fillMaxWidth())
            }
        }

        // Alignment & missing-view warnings card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (alignment.ready) MaterialTheme.colorScheme.surfaceContainer else DxrWarning.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, if (alignment.ready) DxrCyan.copy(alpha = 0.4f) else DxrWarning.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().testTag("recon_alignment_card"),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("View Alignment Check", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    DxrBadgePill(
                        text = if (alignment.ready) "Conf ${(alignment.confidenceMultiplier * 100).roundToInt()}%" else "Front Needed",
                        accent = if (alignment.ready) DxrCyan else DxrWarning,
                    )
                }
                alignment.warnings.forEach { w ->
                    Text("• $w", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Button(
            onClick = { actions.onSelectStep(ReconStep.STYLE) },
            colors = ButtonDefaults.buttonColors(containerColor = DxrRed),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("recon_next_to_style"),
        ) {
            Text("Continue to Style & Overrides")
        }
    }
}

@Composable
private fun ReconViewSlotCard(
    role: ReconViewRole,
    view: ReconSourceView?,
    actions: Recon3DActions,
    modifier: Modifier = Modifier,
) {
    val thumb = rememberBoundedBitmap(view?.photoPath, maxDimPx = 256)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (view != null) DxrCyan.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.testTag("recon_view_card_${role.name.lowercase()}"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0E1019))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = "${role.label} source photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        )
                    } else {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (role == ReconViewRole.FRONT) "${role.label} View (Required)" else "${role.label} View (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        color = DxrInkPrimary,
                    )
                    Text(
                        text = when {
                            view == null -> "No image selected"
                            view.hasSegmentation && view.hasPose -> "Mask + Pose ready"
                            view.hasSegmentation -> "Segmentation mask attached"
                            else -> "Imported locally (${view.widthPx}×${view.heightPx})"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (view != null) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { actions.onPickViewPhoto(role) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = DxrInkPrimary),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("recon_pick_${role.name.lowercase()}"),
                ) {
                    Text(if (view == null) "Pick Photo" else "Replace")
                }
                OutlinedButton(
                    onClick = { actions.onPickViewPhotoSaf(role) },
                    modifier = Modifier.height(48.dp).testTag("recon_saf_${role.name.lowercase()}"),
                ) {
                    Text("Browse")
                }
                if (view != null) {
                    OutlinedButton(
                        onClick = { actions.onRemoveViewPhoto(role) },
                        modifier = Modifier.height(48.dp).testTag("recon_remove_${role.name.lowercase()}"),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove ${role.label} view", tint = DxrRed, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReconStyleStep(
    state: ReconUiState,
    actions: Recon3DActions,
) {
    val ap = state.settings.appearance
    val skinPalette = listOf(0xFFF3D2BA, 0xFFD9B08C, 0xFFC28E68, 0xFF9B6B4A, 0xFF6B4229, 0xFF472B1B)
    val hairPalette = listOf(0xFF1E1E28, 0xFF4A3123, 0xFFC08A48, 0xFF9F1239, 0xFF6D28D9, 0xFFE2E8F0)
    val outfitPalette = listOf(0xFFFF1E3C, 0xFFE0119D, 0xFF00E5FF, 0xFF8B5CF6, 0xFF2DD4BF, 0xFF262A3C)
    val eyePalette = listOf(0xFF2A3B5C, 0xFF4A3123, 0xFF0D9488, 0xFF7C3AED, 0xFFE11D48, 0xFF1E293B)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = state.characterName,
            onValueChange = actions.onSetCharacterName,
            label = { Text("3D Character Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("recon_character_name_input"),
        )

        // All 9 style presets
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Style Preset (Modifies Mesh + PBR + Atlas)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReconStylePreset.entries.forEach { preset ->
                    H2cToggleChip(
                        label = preset.label,
                        selected = state.settings.stylePreset == preset,
                        accent = DxrMagenta,
                        tag = "recon_style_${preset.name.lowercase()}",
                        onClick = { actions.onSelectStylePreset(preset) },
                    )
                }
            }
            val p = state.settings.stylePreset
            Text(
                text = "Head ×${p.headScale} • Shoulder ×${p.shoulderScale} • Rough ${p.outfitRoughness} • Metallic ${p.outfitMetallic}" +
                    if (p.toonQuantizeLevels > 0) " • ${p.toonQuantizeLevels}-band toon atlas" else " • Continuous PBR",
                style = MaterialTheme.typography.labelSmall,
                color = DxrCyan,
            )
        }

        // Polygon Budget
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Polygon & Texture Atlas Budget", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PolygonBudget.entries.forEach { budget ->
                    H2cToggleChip(
                        label = "${budget.label} (${budget.textureSizePx}px)",
                        selected = state.settings.polygonBudget == budget,
                        accent = DxrCyan,
                        tag = "recon_budget_${budget.name.lowercase()}",
                        onClick = { actions.onSelectPolygonBudget(budget) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Generate LOD1 & LOD2 Decimated Meshes", style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary)
            Switch(
                checked = state.settings.generateLods,
                onCheckedChange = actions.onToggleGenerateLods,
                modifier = Modifier.testTag("recon_toggle_lods"),
            )
        }

        // Hair style selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Hair Geometry Style", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HairStyle.entries.forEach { hair ->
                    H2cToggleChip(
                        label = hair.label,
                        selected = ap.hairStyle == hair,
                        accent = DxrRed,
                        tag = "recon_hair_${hair.name.lowercase()}",
                        onClick = { actions.onSelectHairStyle(hair) },
                    )
                }
            }
        }

        // Manual appearance corrections
        ColorChipRowEditable("Skin Tone", null, ap.skinToneHex, skinPalette) { hex -> actions.onUpdateAppearance { copy(skinToneHex = hex) } }
        ColorChipRowEditable("Hair Color", null, ap.hairColorHex, hairPalette) { hex -> actions.onUpdateAppearance { copy(hairColorHex = hex) } }
        ColorChipRowEditable("Outfit Primary", null, ap.outfitPrimaryHex, outfitPalette) { hex -> actions.onUpdateAppearance { copy(outfitPrimaryHex = hex) } }
        ColorChipRowEditable("Outfit Secondary", null, ap.outfitSecondaryHex, outfitPalette) { hex -> actions.onUpdateAppearance { copy(outfitSecondaryHex = hex) } }
        ColorChipRowEditable("Accent / Footwear", null, ap.accentHex, outfitPalette) { hex -> actions.onUpdateAppearance { copy(accentHex = hex) } }
        ColorChipRowEditable("Eye Color", null, ap.eyeColorHex, eyePalette) { hex -> actions.onUpdateAppearance { copy(eyeColorHex = hex) } }

        // Proportion sliders
        ReconSliderRow("Body Scale", ap.bodyProportionScale, 0.75f..1.35f) { v -> actions.onUpdateAppearance { copy(bodyProportionScale = v) } }
        ReconSliderRow("Head Scale", ap.headProportionScale, 0.75f..1.35f) { v -> actions.onUpdateAppearance { copy(headProportionScale = v) } }
    }
}

@Composable
private fun ReconRunStep(
    state: ReconUiState,
    actions: Recon3DActions,
) {
    val isExternal = state.settings.providerType == ReconProviderType.EXTERNAL_GPU_SERVICE
    val alignment = MultiViewInputValidator.evaluate(state.settings.mode, state.sourceViews)
    val canRun = alignment.ready && !state.isReconstructing &&
        (!isExternal || (state.settings.externalUserConsentGranted && state.settings.externalEndpointHttpsUrl.startsWith("https://")))

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Provider choice
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReconProviderType.entries.forEach { p ->
                H2cToggleChip(
                    label = if (p.isLocal) "On-Device Local" else "External GPU",
                    selected = state.settings.providerType == p,
                    accent = if (p.isLocal) DxrCyan else DxrWarning,
                    tag = "recon_provider_${p.name.lowercase()}",
                    onClick = { actions.onSetProviderType(p) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (isExternal) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DxrWarning.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, DxrWarning.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("External GPU Endpoint & Consent", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ImageTo3DModelRegistry.EXTERNAL_SELECTABLE_MODELS.forEach { spec ->
                            H2cToggleChip(
                                label = spec.displayName.substringBefore(" ("),
                                selected = state.settings.selectedModelId == spec.id,
                                accent = DxrWarning,
                                tag = "recon_ext_model_${spec.id}",
                                onClick = { actions.onSelectModel(spec.id) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.settings.externalEndpointHttpsUrl,
                        onValueChange = actions.onUpdateExternalEndpoint,
                        label = { Text("HTTPS Endpoint URL (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("recon_external_url_input"),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Checkbox(
                            checked = state.settings.externalUserConsentGranted,
                            onCheckedChange = actions.onSetExternalConsent,
                            colors = CheckboxDefaults.colors(checkedColor = DxrWarning),
                            modifier = Modifier.testTag("recon_external_consent_checkbox"),
                        )
                        Text(
                            text = "I consent to uploading selected photos to this HTTPS endpoint for 3D generation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DxrInkPrimary,
                        )
                    }
                }
            }
        }

        // Action row
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = actions.onStartReconstruction,
                enabled = canRun,
                colors = ButtonDefaults.buttonColors(containerColor = DxrCyan, contentColor = Color(0xFF0A0A0F)),
                modifier = Modifier.weight(1f).height(48.dp).testTag("recon_build_button"),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (state.isReconstructing) "Building..." else "Build 3D Character")
            }
            if (state.isReconstructing) {
                OutlinedButton(
                    onClick = actions.onCancelReconstruction,
                    modifier = Modifier.height(48.dp).testTag("recon_cancel_button"),
                ) {
                    Text("Cancel")
                }
            }
        }

        state.progress?.let { prog ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.isReconstructing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DxrCyan, strokeWidth = 2.dp)
                        }
                        Text(prog.stageTitle, style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    }
                    LinearProgressIndicator(
                        progress = { prog.fraction.coerceIn(0f, 1f) },
                        color = DxrCyan,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(prog.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        state.errorMessage?.let { err ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = DxrRed.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, DxrRed.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth().testTag("recon_error_card"),
            ) {
                Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = DxrRed, modifier = Modifier.size(20.dp))
                    Text(err, style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary)
                }
            }
        }

        state.activeRecord?.let { rec ->
            if (rec.warnings.isNotEmpty() || rec.unobservedRegions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DxrWarning.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, DxrWarning.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = DxrWarning, modifier = Modifier.size(18.dp))
                            Text("Confidence & Unobserved Regions", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                        }
                        if (rec.unobservedRegions.isNotEmpty()) {
                            Text("Estimated: ${rec.unobservedRegions.joinToString()}", style = MaterialTheme.typography.labelSmall, color = DxrWarning)
                        }
                        rec.warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Audited Image-to-3D Model Feasibility Catalog
        Text("Audited Image-to-3D Model Catalog", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
        ImageTo3DModelRegistry.ALL_MODELS.forEach { spec ->
            ModelAuditCard(spec)
        }
    }
}

@Composable
private fun ModelAuditCard(spec: ImageTo3DModelSpec) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (spec.recommendedForDefault) DxrCyan.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("recon_model_card_${spec.id}"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(spec.displayName, style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                DxrBadgePill(
                    text = if (spec.requiresExternalGpu) "External GPU" else "Built-In Local",
                    accent = if (spec.requiresExternalGpu) DxrWarning else DxrCyan,
                )
            }
            Text("v${spec.version} • ${spec.license} • ${spec.minHardwareOrVram}", style = MaterialTheme.typography.labelSmall, color = DxrCyan)
            Text(spec.androidRuntimeSupport, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ReconSaveStep(
    state: ReconUiState,
    actions: Recon3DActions,
) {
    val rec = state.activeRecord
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = actions.onSaveRecord,
                enabled = rec != null && !state.isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = DxrRed),
                modifier = Modifier.weight(1f).height(48.dp).testTag("recon_save_button"),
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.isSaving) "Saving..." else "Save to Library")
            }
            OutlinedButton(
                onClick = actions.onExportGlb,
                enabled = rec != null && !state.isExporting,
                modifier = Modifier.weight(1f).height(48.dp).testTag("recon_export_glb_button"),
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.isExporting) "Exporting..." else "Export GLB")
            }
        }

        if (rec != null) {
            OutlinedButton(
                onClick = { actions.onOpenIn3DEditor(rec) },
                border = BorderStroke(1.dp, DxrCyan),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("recon_open_in_editor_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = DxrCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Validated GLB in 3D Editor")
            }
        }

        state.lastStatusMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DxrCyan.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(msg, style = MaterialTheme.typography.bodyMedium, color = DxrInkPrimary, modifier = Modifier.padding(12.dp))
            }
        }

        if (rec != null && rec.exportHistory.isNotEmpty()) {
            Text("Export History (${rec.exportHistory.size})", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
            rec.exportHistory.reversed().take(5).forEach { ex ->
                Text(
                    text = "• ${ex.format} • ${ex.sizeBytes / 1024} KB • ${if (ex.validated) "Validated" else "Unchecked"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text("Saved 3D Reconstructions (${state.savedRecords.size})", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
        if (state.savedRecords.isEmpty()) {
            Text(
                text = "No saved 3D reconstructions yet. Build a character and tap Save to Library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.savedRecords.forEach { saved ->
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
                                text = "${saved.settings.stylePreset.label} • ${saved.triangleCount} tris • ${saved.geometrySourceLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { actions.onReopenRecord(saved) },
                            modifier = Modifier.height(48.dp).testTag("recon_reopen_${saved.id.take(8)}"),
                        ) {
                            Text("Open")
                        }
                        OutlinedButton(
                            onClick = { actions.onDeleteRecord(saved) },
                            modifier = Modifier.height(48.dp).testTag("recon_delete_${saved.id.take(8)}"),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete saved 3D character", tint = DxrRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReconSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "$label ${String.format("%.2f", value)}×",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(100.dp),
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
