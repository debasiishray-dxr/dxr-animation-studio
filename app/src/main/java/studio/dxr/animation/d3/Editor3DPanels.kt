package studio.dxr.animation.d3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning

@Composable
fun Scene3DHierarchyPanel(
    scene3D: Dxr3DScene,
    onImportModel: () -> Unit,
    onAddStarterMannequin: () -> Unit,
    onSelectObject: (String) -> Unit,
    onDuplicateObject: (String) -> Unit,
    onDeleteObject: (String) -> Unit,
    onRenameObject: (String, String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onTransformObject: (String, Dxr3DSceneObject.() -> Dxr3DSceneObject) -> Unit,
    onSelectQuality: (Dxr3DQualityPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    var renameTarget by remember { mutableStateOf<Dxr3DSceneObject?>(null) }
    var renameText by remember { mutableStateOf("") }
    val selected = scene3D.selectedObject

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            D3ActionChip("Import GLB", Icons.Rounded.ViewInAr, DxrRed, "d3_import_glb", onImportModel)
            D3ActionChip("Mannequin", Icons.Rounded.Add, DxrCyan, "d3_add_mannequin", onAddStarterMannequin)
        }

        // Adaptive quality selector
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Quality:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Dxr3DQualityPreset.entries.forEach { preset ->
                D3MiniChip(
                    label = preset.label,
                    selected = preset == scene3D.qualityPreset,
                    accent = DxrCyan,
                    tag = "d3_quality_${preset.name.lowercase()}",
                ) { onSelectQuality(preset) }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (scene3D.objects.isEmpty()) {
            Text(
                text = "No 3D models in scene yet. Import a .glb/.gltf file or add the DXR starter mannequin.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            scene3D.objects.forEach { obj ->
                val isSel = obj.id == selected?.id
                Surface(
                    onClick = { onSelectObject(obj.id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) DxrMagenta.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (isSel) DxrMagenta else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().testTag("d3_object_row_${obj.name.lowercase().replace(" ", "_")}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(obj.name, style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary, maxLines = 1)
                            Text(
                                text = "${obj.format.label} • ${obj.meshCount} meshes • ${obj.nodes.size} nodes${if (obj.hasSkinning) " • Skinned" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { onToggleVisibility(obj.id) }) {
                            Icon(
                                if (obj.isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "Toggle visibility",
                                tint = if (obj.isVisible) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = { onToggleLock(obj.id) }) {
                            Icon(
                                if (obj.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = "Toggle lock",
                                tint = if (obj.isLocked) DxrWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = { renameTarget = obj; renameText = obj.name }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDuplicateObject(obj.id) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate", tint = DxrCyan, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteObject(obj.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = DxrError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        if (selected != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Transform: ${selected.name}", style = MaterialTheme.typography.labelLarge, color = DxrCyan)
            if (selected.warnings.isNotEmpty()) {
                selected.warnings.forEach { warn ->
                    Text("⚠ $warn", style = MaterialTheme.typography.labelSmall, color = DxrWarning)
                }
            }
            val enabled = !selected.isLocked
            D3Slider("Pos X", selected.posX, -5f..5f, "%.2f m".format(selected.posX), DxrRed, enabled) {
                onTransformObject(selected.id) { copy(posX = it) }
            }
            D3Slider("Pos Y", selected.posY, -3f..5f, "%.2f m".format(selected.posY), DxrSuccess, enabled) {
                onTransformObject(selected.id) { copy(posY = it) }
            }
            D3Slider("Pos Z", selected.posZ, -5f..5f, "%.2f m".format(selected.posZ), DxrCyan, enabled) {
                onTransformObject(selected.id) { copy(posZ = it) }
            }
            D3Slider("Rot Y", selected.rotYDeg, -180f..180f, "${selected.rotYDeg.toInt()}°", DxrMagenta, enabled) {
                onTransformObject(selected.id) { copy(rotYDeg = it) }
            }
            D3Slider("Rot X", selected.rotXDeg, -180f..180f, "${selected.rotXDeg.toInt()}°", DxrMagenta, enabled) {
                onTransformObject(selected.id) { copy(rotXDeg = it) }
            }
            val uniform = selected.scaleX
            D3Slider("Scale", uniform, 0.1f..4f, "%.2fx".format(uniform), DxrWarning, enabled) {
                onTransformObject(selected.id) { copy(scaleX = it, scaleY = it, scaleZ = it) }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename 3D Object") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Object name") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = renameText.trim()
                    if (trimmed.isNotEmpty()) onRenameObject(target.id, trimmed)
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun Rig3DPanel(
    scene3D: Dxr3DScene,
    onSelectBone: (HumanoidBone) -> Unit,
    onUpdateBone: (HumanoidBone, BoneTransform) -> Unit,
    onResetPose: () -> Unit,
    onToggleJointLimits: (Boolean) -> Unit,
    onInsertBoneKeyframe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val obj = scene3D.selectedObject
    val activeBone = scene3D.selectedBone
    val pose = obj?.skeletonPose ?: SkeletonPose()
    val bt = pose.transformFor(activeBone)
    val mapped = remember(obj?.nodes) {
        DxrHumanoidRig.autoMapNodeNames(obj?.nodes?.map { it.name }.orEmpty(), scene3D.boneMappingConfig)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            D3ActionChip("Reset Pose", Icons.Rounded.Refresh, DxrCyan, "d3_reset_pose", onResetPose)
            D3ActionChip("+ Bone Key", Icons.Rounded.Save, DxrRed, "d3_add_bone_key", onInsertBoneKeyframe)
        }

        if (obj != null) {
            Text(
                text = "Rig mapping: ${mapped.mappedCount}/${mapped.totalStandardBones} standard bones matched (${mapped.unmappedNodeNames.size} unmapped nodes)",
                style = MaterialTheme.typography.labelSmall,
                color = if (mapped.mappedCount >= 10) DxrSuccess else DxrWarning,
            )
        } else {
            Text(
                text = "Add a GLB/glTF character or the DXR mannequin to edit live skeleton bones.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Enforce Joint Limits", style = MaterialTheme.typography.bodySmall, color = DxrInkPrimary)
            Switch(
                checked = pose.enforceJointLimits,
                onCheckedChange = onToggleJointLimits,
                colors = SwitchDefaults.colors(checkedThumbColor = DxrCyan, checkedTrackColor = DxrCyan.copy(alpha = 0.35f)),
            )
        }

        // Selectable humanoid bone chips
        val groups = remember { HumanoidBone.entries.groupBy { it.group } }
        groups.forEach { (groupName, bones) ->
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$groupName:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                bones.forEach { bone ->
                    D3MiniChip(
                        label = bone.label,
                        selected = bone == activeBone,
                        accent = if (bone in mapped.mappedBones) DxrCyan else DxrMagenta,
                        tag = "d3_bone_${bone.name.lowercase()}",
                    ) { onSelectBone(bone) }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("${activeBone.label} Rotation", style = MaterialTheme.typography.labelLarge, color = DxrMagenta)

        val minX = if (pose.enforceJointLimits) activeBone.minRotDeg.x else -180f
        val maxX = if (pose.enforceJointLimits) activeBone.maxRotDeg.x else 180f
        val minY = if (pose.enforceJointLimits) activeBone.minRotDeg.y else -180f
        val maxY = if (pose.enforceJointLimits) activeBone.maxRotDeg.y else 180f
        val minZ = if (pose.enforceJointLimits) activeBone.minRotDeg.z else -180f
        val maxZ = if (pose.enforceJointLimits) activeBone.maxRotDeg.z else 180f

        D3Slider("Pitch (X)", bt.rotXDeg, minX..maxX, "${bt.rotXDeg.toInt()}°", DxrRed) {
            onUpdateBone(activeBone, bt.copy(rotXDeg = it))
        }
        D3Slider("Yaw (Y)", bt.rotYDeg, minY..maxY, "${bt.rotYDeg.toInt()}°", DxrSuccess) {
            onUpdateBone(activeBone, bt.copy(rotYDeg = it))
        }
        D3Slider("Roll (Z)", bt.rotZDeg, minZ..maxZ, "${bt.rotZDeg.toInt()}°", DxrCyan) {
            onUpdateBone(activeBone, bt.copy(rotZDeg = it))
        }
        if (activeBone == HumanoidBone.ROOT || activeBone == HumanoidBone.HIPS) {
            D3Slider("Offset Y", bt.posY, -0.5f..0.8f, "%.2f m".format(bt.posY), DxrWarning) {
                onUpdateBone(activeBone, bt.copy(posY = it))
            }
        }
    }
}

@Composable
fun Facial3DPanel(
    scene3D: Dxr3DScene,
    onSelectPreset: (FacialPreset3D) -> Unit,
    onUpdateChannel: (FacialControlChannel, Float) -> Unit,
    onInsertFacialKeyframe: (FacialControlChannel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val obj = scene3D.selectedObject
    val facial = obj?.facialState ?: FacialAnimationState3D()
    val hasMorphs = obj?.hasImportedMorphTargets == true
    val resolvedMorphs = remember(obj?.morphTargetNames) {
        DxrFacialController.resolveMorphTargetIndices(obj?.morphTargetNames.orEmpty())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Explicit distinction between imported blendshapes and procedural approximation
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (hasMorphs) DxrSuccess.copy(alpha = 0.14f) else DxrWarning.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, if (hasMorphs) DxrSuccess else DxrWarning),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (hasMorphs) {
                    "Imported Morph Targets Active (${obj?.morphTargetNames?.size ?: 0} found, ${resolvedMorphs.size} auto-mapped)"
                } else {
                    "No imported morph targets in selected model — storing procedural facial approximation weights for timeline/export."
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (hasMorphs) DxrSuccess else DxrWarning,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        // Expression & singing mouth shape presets
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FacialPreset3D.entries.forEach { preset ->
                D3MiniChip(
                    label = preset.label,
                    selected = preset == facial.activePreset,
                    accent = DxrMagenta,
                    tag = "d3_face_preset_${preset.name.lowercase()}",
                ) { onSelectPreset(preset) }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        FacialControlChannel.entries.forEach { ch ->
            val v = facial.weightOf(ch)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    D3Slider(
                        label = "${ch.label} (${ch.group})",
                        value = v,
                        range = ch.minValue..ch.maxValue,
                        valueText = "%.2f".format(v),
                        accent = if (ch in resolvedMorphs) DxrSuccess else DxrCyan,
                    ) { onUpdateChannel(ch, it) }
                }
                IconButton(
                    onClick = { onInsertFacialKeyframe(ch) },
                    modifier = Modifier.testTag("d3_face_key_${ch.name.lowercase()}"),
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = "Keyframe ${ch.label}", tint = DxrRed, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun D3MiniChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .let { if (tag != null) it.testTag(tag) else it },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun D3ActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.72f)),
        modifier = Modifier.minimumInteractiveComponentSize().height(36.dp).testTag(tag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, maxLines = 1)
        }
    }
}

@Composable
internal fun D3Slider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    accent: Color,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.height(28.dp),
        )
    }
}
