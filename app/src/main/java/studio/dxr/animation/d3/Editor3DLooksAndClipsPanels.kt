package studio.dxr.animation.d3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning

private val studioColorSwatches = listOf(
    0xFFE61E46L, 0xFF33D4FFL, 0xFFFF4DA6L, 0xFFF2F4F8L, 0xFF282C3EL, 0xFFE5B89AL, 0xFFFFD166L,
)

@Composable
fun MaterialsLights3DPanel(
    scene3D: Dxr3DScene,
    onUpdateMaterial: (String, Int, Dxr3DMaterialOverride.() -> Dxr3DMaterialOverride) -> Unit,
    onPickTextureForMaterial: (String, Int) -> Unit,
    onUpdateCamera: (Dxr3DCamera.() -> Dxr3DCamera) -> Unit,
    onApplyCameraPreset: (Dxr3DCameraPreset) -> Unit,
    onInsertCameraKeyframe: () -> Unit,
    onUpdateLight: (String, Dxr3DLight.() -> Dxr3DLight) -> Unit,
    onAddLight: (Dxr3DLightType) -> Unit,
    onDeleteLight: (String) -> Unit,
    onUpdateEnvironment: (Dxr3DEnvironment.() -> Dxr3DEnvironment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = scene3D.selectedObject
    val cam = scene3D.camera
    val env = scene3D.environment

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Camera tools
        Text("3D Camera (${cam.equivalentFocalLengthMm().toInt()}mm eq.)", style = MaterialTheme.typography.labelLarge, color = DxrCyan)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Dxr3DCameraMode.entries.forEach { m ->
                D3MiniChip(m.label, m == cam.mode, DxrCyan, "d3_cam_mode_${m.name.lowercase()}") {
                    onUpdateCamera { copy(mode = m) }
                }
            }
            Dxr3DCameraBehavior.entries.forEach { b ->
                D3MiniChip(b.label, b == cam.behavior, DxrMagenta) {
                    onUpdateCamera { copy(behavior = b) }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Dxr3DCameraPreset.entries.forEach { preset ->
                D3MiniChip(preset.label, false, DxrRed, "d3_cam_preset_${preset.name.lowercase()}") {
                    onApplyCameraPreset(preset)
                }
            }
            D3ActionChip("+ Cam Key", Icons.Rounded.Save, DxrCyan, "d3_add_cam_key", onInsertCameraKeyframe)
            D3ActionChip("Reset", Icons.Rounded.Refresh, DxrWarning, "d3_reset_cam") {
                onApplyCameraPreset(Dxr3DCameraPreset.THREE_QUARTER)
            }
        }
        if (cam.mode == Dxr3DCameraMode.PERSPECTIVE) {
            D3Slider("FOV", cam.fovDeg, 18f..95f, "${cam.fovDeg.toInt()}°", DxrCyan) {
                onUpdateCamera { copy(fovDeg = it) }
            }
        } else {
            D3Slider("Ortho Size", cam.orthoHalfHeight, 0.4f..8f, "%.2f m".format(cam.orthoHalfHeight), DxrCyan) {
                onUpdateCamera { copy(orthoHalfHeight = it) }
            }
        }
        D3Slider("Distance", cam.distance, 0.5f..15f, "%.2f m".format(cam.distance), DxrMagenta) {
            onUpdateCamera { copy(distance = it) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Materials
        Text("PBR Materials", style = MaterialTheme.typography.labelLarge, color = DxrMagenta)
        if (selected == null || selected.materialOverrides.isEmpty()) {
            Text(
                text = "Select a 3D model with materials to edit base color, metallic, roughness, opacity & emission.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            selected.materialOverrides.forEach { mat ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(mat.materialName, style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
                            D3ActionChip("Texture", Icons.Rounded.Image, DxrCyan, "d3_tex_${mat.materialIndex}") {
                                onPickTextureForMaterial(selected.id, mat.materialIndex)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            studioColorSwatches.forEach { hex ->
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color(hex))
                                        .clickable {
                                            onUpdateMaterial(selected.id, mat.materialIndex) { copy(baseColorHex = hex) }
                                        },
                                )
                            }
                        }
                        D3Slider("Metallic", mat.metallic, 0f..1f, "%.2f".format(mat.metallic), DxrCyan) {
                            onUpdateMaterial(selected.id, mat.materialIndex) { copy(metallic = it) }
                        }
                        D3Slider("Roughness", mat.roughness, 0.04f..1f, "%.2f".format(mat.roughness), DxrWarning) {
                            onUpdateMaterial(selected.id, mat.materialIndex) { copy(roughness = it) }
                        }
                        D3Slider("Opacity", mat.opacity, 0.1f..1f, "%.2f".format(mat.opacity), DxrInkPrimary) {
                            onUpdateMaterial(selected.id, mat.materialIndex) { copy(opacity = it) }
                        }
                        D3Slider("Emissive", mat.emissiveStrength, 0f..3f, "%.2f".format(mat.emissiveStrength), DxrRed) {
                            onUpdateMaterial(selected.id, mat.materialIndex) {
                                copy(emissiveStrength = it, emissiveColorHex = if (it > 0f && emissiveColorHex == 0xFF000000L) baseColorHex else emissiveColorHex)
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Environment & Lighting
        Text("Environment & Lights", style = MaterialTheme.typography.labelLarge, color = DxrWarning)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Shadows", style = MaterialTheme.typography.bodySmall, color = DxrInkPrimary)
            Switch(checked = env.shadowsEnabled, onCheckedChange = { onUpdateEnvironment { copy(shadowsEnabled = it) } })
            Text("Floor", style = MaterialTheme.typography.bodySmall, color = DxrInkPrimary)
            Switch(checked = env.gridVisible, onCheckedChange = { onUpdateEnvironment { copy(gridVisible = it) } })
        }
        D3Slider("Ambient IBL", env.ambientIntensity, 5_000f..80_000f, "${(env.ambientIntensity / 1000).toInt()}k", DxrCyan) {
            onUpdateEnvironment { copy(ambientIntensity = it) }
        }
        D3Slider("Exposure (EV)", env.exposure, -2.5f..2.5f, "%.1f".format(env.exposure), DxrWarning) {
            onUpdateEnvironment { copy(exposure = it) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Dxr3DLightType.entries.forEach { t ->
                D3ActionChip("+ ${t.label}", Icons.Rounded.Add, DxrWarning, "d3_add_light_${t.name.lowercase()}") {
                    onAddLight(t)
                }
            }
        }
        scene3D.lights.forEach { light ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${light.name} (${light.type.label})", style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = light.enabled,
                            onCheckedChange = { onUpdateLight(light.id) { copy(enabled = it) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = DxrWarning),
                        )
                        IconButton(onClick = { onDeleteLight(light.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete light", tint = DxrError, modifier = Modifier.size(18.dp))
                        }
                    }
                    D3Slider("Intensity", light.intensity, 2_000f..180_000f, "${(light.intensity / 1000).toInt()}k", Color(light.colorHex)) {
                        onUpdateLight(light.id) { copy(intensity = it) }
                    }
                }
            }
        }
    }
}

@Composable
fun Clips3DPanel(
    scene3D: Dxr3DScene,
    currentFrame: Int,
    activeInterpolation: InterpolationMode,
    onSelectInterpolation: (InterpolationMode) -> Unit,
    onApplyPresetClip: (ClipPresetType) -> Unit,
    onSelectClip: (String) -> Unit,
    onDuplicateClip: (String) -> Unit,
    onDeleteClip: (String) -> Unit,
    onToggleTrackMute: (String, String) -> Unit,
    onSelectImportedClip: (String, Int?) -> Unit,
    onSeekFrame: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeClip = scene3D.activeClip
    val selectedObj = scene3D.selectedObject

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Editable Preset Clips", style = MaterialTheme.typography.labelLarge, color = DxrCyan)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ClipPresetType.entries.forEach { preset ->
                D3MiniChip(preset.label, false, DxrCyan, "d3_preset_clip_${preset.name.lowercase()}") {
                    onApplyPresetClip(preset)
                }
            }
        }

        // Interpolation curve selector for new 3D keyframes
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Curve:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            InterpolationMode.entries.forEach { m ->
                D3MiniChip(m.label, m == activeInterpolation, DxrMagenta) { onSelectInterpolation(m) }
            }
        }

        // Imported glTF clips if present on selected model
        if (selectedObj != null && selectedObj.importedClipNames.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Imported glTF Clips (${selectedObj.name})", style = MaterialTheme.typography.labelLarge, color = DxrSuccess)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                D3MiniChip("DXR Rig", selectedObj.activeImportedClipIndex == null, DxrCyan) {
                    onSelectImportedClip(selectedObj.id, null)
                }
                selectedObj.importedClipNames.forEachIndexed { idx, cname ->
                    D3MiniChip(cname, selectedObj.activeImportedClipIndex == idx, DxrSuccess) {
                        onSelectImportedClip(selectedObj.id, idx)
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Project Clips (${scene3D.clips.size})", style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary)
        if (scene3D.clips.isEmpty()) {
            Text(
                text = "Tap any preset clip above to generate real editable bone & facial keyframes, or add keyframes from the Rig/Face/Looks tabs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            scene3D.clips.forEach { clip ->
                val isSel = clip.id == activeClip?.id
                Surface(
                    onClick = { onSelectClip(clip.id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) DxrCyan.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (isSel) DxrCyan else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(clip.name, style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
                            Text(
                                "${clip.durationFrames}f • ${clip.boneKeyframes.size} bone / ${clip.facialKeyframes.size} face / ${clip.cameraKeyframes.size} cam keys",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDuplicateClip(clip.id) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate clip", tint = DxrCyan, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteClip(clip.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete clip", tint = DxrError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        if (activeClip != null) {
            D3Slider(
                label = "Scrub Clip (${activeClip.name})",
                value = currentFrame.toFloat(),
                range = 0f..(activeClip.durationFrames - 1).coerceAtLeast(1).toFloat(),
                valueText = "F$currentFrame/${activeClip.durationFrames}",
                accent = DxrRed,
            ) { onSeekFrame(it.toInt()) }

            if (activeClip.tracks.isNotEmpty()) {
                Text("Tracks (${activeClip.tracks.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                activeClip.tracks.forEach { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${track.type.label}: ${track.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (track.muted) MaterialTheme.colorScheme.onSurfaceVariant else DxrInkPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onToggleTrackMute(activeClip.id, track.id) }) {
                            Icon(
                                if (track.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                contentDescription = "Mute track",
                                tint = if (track.muted) DxrWarning else DxrCyan,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
