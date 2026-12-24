package studio.dxr.animation.feature.character

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.human2char.CharacterDraft
import studio.dxr.animation.human2char.CharacterDraftRegion
import studio.dxr.animation.human2char.CropRectNormalized
import studio.dxr.animation.human2char.HumanToCharUiState
import studio.dxr.animation.human2char.PoseLandmarkPoint
import studio.dxr.animation.human2char.PoseLandmarkProcessor
import studio.dxr.animation.human2char.PreviewCompareMode
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Loads a bounded bitmap off the main thread so large gallery photos never jank the UI or OOM.
 */
@Composable
internal fun rememberBoundedBitmap(path: String?, maxDimPx: Int = 900): Bitmap? {
    val bmp by produceState<Bitmap?>(initialValue = null, path, maxDimPx) {
        value = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                decodeBoundedBitmap(path, maxDimPx)
            }
        }
    }
    return bmp
}

private fun decodeBoundedBitmap(path: String, maxDimPx: Int): Bitmap? = runCatching {
    val file = File(path)
    if (!file.exists() || file.length() <= 0L) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > maxDimPx) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    BitmapFactory.decodeFile(path, opts)
}.getOrNull()

@Composable
internal fun CropPreviewFrame(
    photoPath: String?,
    cropRect: CropRectNormalized,
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberBoundedBitmap(photoPath, maxDimPx = 900)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0B0B12))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap == null) {
            Text(
                text = "No photo selected yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                val imgW = bitmap.width.toFloat()
                val imgH = bitmap.height.toFloat()
                val scale = min(size.width / imgW, size.height / imgH)
                val drawW = imgW * scale
                val drawH = imgH * scale
                val dx = (size.width - drawW) * 0.5f
                val dy = (size.height - drawH) * 0.5f

                drawImage(
                    image = bitmap.asImageBitmap(),
                    dstOffset = IntOffset(dx.roundToInt(), dy.roundToInt()),
                    dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
                )

                val n = cropRect.normalized()
                val cl = dx + n.left * drawW
                val ct = dy + n.top * drawH
                val cr = dx + n.right * drawW
                val cb = dy + n.bottom * drawH
                val maskColor = Color.Black.copy(alpha = 0.52f)
                // Dim excluded borders
                drawRect(maskColor, Offset(dx, dy), Size(drawW, (ct - dy).coerceAtLeast(0f)))
                drawRect(maskColor, Offset(dx, cb), Size(drawW, (dy + drawH - cb).coerceAtLeast(0f)))
                drawRect(maskColor, Offset(dx, ct), Size((cl - dx).coerceAtLeast(0f), (cb - ct).coerceAtLeast(0f)))
                drawRect(maskColor, Offset(cr, ct), Size((dx + drawW - cr).coerceAtLeast(0f), (cb - ct).coerceAtLeast(0f)))
                drawRect(
                    color = DxrCyan,
                    topLeft = Offset(cl, ct),
                    size = Size((cr - cl).coerceAtLeast(1f), (cb - ct).coerceAtLeast(1f)),
                    style = Stroke(width = 3f),
                )
            }
        }
    }
}

@Composable
internal fun PreviewStepContent(
    state: HumanToCharUiState,
    onSetCompareMode: (PreviewCompareMode) -> Unit,
    onToggleSkeleton: () -> Unit,
    onToggleReference: () -> Unit,
    onSelectJoint: (CharacterRigPart) -> Unit,
    onUpdateJointRotation: (CharacterRigPart, Float) -> Unit,
    onResetJoints: () -> Unit,
    onGenerateGlbPreview: () -> Unit,
) {
    val draft = state.draft
    if (draft == null) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("No Character Draft Yet", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                Text(
                    text = "Import a photo and run on-device analysis, or reopen a saved draft from the Save step.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Representation summary banner
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(draft.name, style = MaterialTheme.typography.titleLarge, color = DxrInkPrimary)
                Text(
                    text = draft.representationType.honestSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DxrBadgePill(text = draft.representationType.label, accent = DxrCyan)
        }

        // Compare mode selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewCompareMode.entries.forEach { mode ->
                val selected = state.compareMode == mode
                Surface(
                    onClick = { onSetCompareMode(mode) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (selected) DxrRed else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("h2c_compare_${mode.name.lowercase()}"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Overlay toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            H2cToggleChip(
                label = "Skeleton Overlay",
                selected = state.showSkeletonOverlay,
                accent = DxrCyan,
                tag = "h2c_toggle_skeleton",
                onClick = onToggleSkeleton,
                modifier = Modifier.weight(1f),
            )
            H2cToggleChip(
                label = "Source Underlay",
                selected = state.showReferenceUnderlay,
                accent = DxrMagenta,
                tag = "h2c_toggle_underlay",
                onClick = onToggleReference,
                modifier = Modifier.weight(1f),
            )
        }

        // Interactive Canvas Stage
        when (state.compareMode) {
            PreviewCompareMode.SIDE_BY_SIDE -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DraftStageCanvas(
                    draft = draft,
                    showCharacter = false,
                    showOriginal = true,
                    showSkeleton = state.showSkeletonOverlay,
                    showUnderlay = false,
                    jointRotations = state.jointTransforms.mapValues { it.value.rotationDeg },
                    modifier = Modifier.weight(1f).aspectRatio(0.75f),
                )
                DraftStageCanvas(
                    draft = draft,
                    showCharacter = true,
                    showOriginal = false,
                    showSkeleton = state.showSkeletonOverlay,
                    showUnderlay = state.showReferenceUnderlay,
                    jointRotations = state.jointTransforms.mapValues { it.value.rotationDeg },
                    modifier = Modifier.weight(1f).aspectRatio(0.75f),
                )
            }
            PreviewCompareMode.ORIGINAL -> DraftStageCanvas(
                draft = draft,
                showCharacter = false,
                showOriginal = true,
                showSkeleton = state.showSkeletonOverlay,
                showUnderlay = false,
                jointRotations = state.jointTransforms.mapValues { it.value.rotationDeg },
                modifier = Modifier.fillMaxWidth().height(320.dp),
            )
            PreviewCompareMode.CHARACTER -> DraftStageCanvas(
                draft = draft,
                showCharacter = true,
                showOriginal = false,
                showSkeleton = state.showSkeletonOverlay,
                showUnderlay = state.showReferenceUnderlay,
                jointRotations = state.jointTransforms.mapValues { it.value.rotationDeg },
                modifier = Modifier.fillMaxWidth().height(320.dp),
            )
        }

        // Skeleton legend
        if (state.showSkeletonOverlay && draft.poseLandmarks.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot(DxrCyan, "High confidence joint")
                LegendDot(DxrWarning, "Low confidence joint")
            }
        }

        // Basic Joint Manipulation controls
        val manipParts = listOf(
            CharacterRigPart.HEAD,
            CharacterRigPart.LEFT_ARM,
            CharacterRigPart.RIGHT_ARM,
            CharacterRigPart.LEFT_LEG,
            CharacterRigPart.RIGHT_LEG,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Basic Joint Manipulation", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                    OutlinedButton(
                        onClick = onResetJoints,
                        modifier = Modifier.height(48.dp).testTag("h2c_reset_joints"),
                    ) {
                        Text("Reset")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    manipParts.forEach { part ->
                        H2cToggleChip(
                            label = part.label,
                            selected = state.selectedJointPart == part,
                            accent = DxrRed,
                            tag = "h2c_joint_${part.name.lowercase()}",
                            onClick = { onSelectJoint(part) },
                        )
                    }
                }
                val currentDeg = state.jointTransforms[state.selectedJointPart.name]?.rotationDeg ?: 0f
                Text(
                    text = "${state.selectedJointPart.label} rotation: ${currentDeg.roundToInt()}°",
                    style = MaterialTheme.typography.labelMedium,
                    color = DxrCyan,
                )
                Slider(
                    value = currentDeg,
                    onValueChange = { onUpdateJointRotation(state.selectedJointPart, it) },
                    valueRange = -60f..60f,
                    colors = SliderDefaults.colors(thumbColor = DxrCyan, activeTrackColor = DxrCyan),
                    modifier = Modifier.testTag("h2c_joint_rotation_slider"),
                )
            }
        }

        // Honest 3D Mannequin Preview Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = DxrPurple.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, DxrPurple.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "3D Mannequin Preview (GLB)",
                    style = MaterialTheme.typography.titleMedium,
                    color = DxrInkPrimary,
                )
                Text(
                    text = "Stylized mannequin preview — not a reconstructed human mesh. Single-photo photorealistic 3D reconstruction is deferred to a future multi-view phase.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onGenerateGlbPreview,
                    enabled = !state.isGeneratingGlbPreview,
                    colors = ButtonDefaults.buttonColors(containerColor = DxrPurple),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("h2c_generate_glb_preview"),
                ) {
                    if (state.isGeneratingGlbPreview) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DxrInkPrimary, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Generating GLB...")
                    } else {
                        Text(if (draft.glbPreviewPath != null) "Regenerate 3D Mannequin Preview (GLB)" else "Generate 3D Mannequin Preview (GLB)")
                    }
                }
                if (draft.glbPreviewPath != null) {
                    Text(
                        text = "Ready: ${File(draft.glbPreviewPath).name} (colored from extracted palette, parametric humanoid rig)",
                        style = MaterialTheme.typography.labelSmall,
                        color = DxrCyan,
                    )
                }
            }
        }
    }
}

@Composable
private fun DraftStageCanvas(
    draft: CharacterDraft,
    showCharacter: Boolean,
    showOriginal: Boolean,
    showSkeleton: Boolean,
    showUnderlay: Boolean,
    jointRotations: Map<String, Float>,
    modifier: Modifier = Modifier,
) {
    val origBmp = rememberBoundedBitmap(draft.croppedPhotoPath ?: draft.sourcePhotoPath, maxDimPx = 900)
    val cutoutBmp = rememberBoundedBitmap(draft.cutoutPngPath, maxDimPx = 900)
    val regionBitmaps = draft.regions.associate { reg ->
        reg.part to rememberBoundedBitmap(reg.regionPngPath, maxDimPx = 640)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Transparency checkerboard background
            val tile = 22f
            val cols = (size.width / tile).toInt() + 1
            val rows = (size.height / tile).toInt() + 1
            for (r in 0..rows) {
                for (c in 0..cols) {
                    val checkerColor = if ((r + c) % 2 == 0) Color(0xFF1A1B26) else Color(0xFF12131C)
                    drawRect(checkerColor, Offset(c * tile, r * tile), Size(tile, tile))
                }
            }

            val refBmp = origBmp ?: cutoutBmp ?: return@Canvas
            val imgW = refBmp.width.toFloat().coerceAtLeast(1f)
            val imgH = refBmp.height.toFloat().coerceAtLeast(1f)
            val scale = min(size.width / imgW, size.height / imgH)
            val drawW = imgW * scale
            val drawH = imgH * scale
            val dx = (size.width - drawW) * 0.5f
            val dy = (size.height - drawH) * 0.5f

            if ((showOriginal || showUnderlay) && origBmp != null) {
                drawImage(
                    image = origBmp.asImageBitmap(),
                    dstOffset = IntOffset(dx.roundToInt(), dy.roundToInt()),
                    dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
                    alpha = if (showOriginal) 1f else 0.28f,
                )
            }

            if (showCharacter) {
                val hasRegions = draft.regions.isNotEmpty() && regionBitmaps.values.any { it != null }
                if (hasRegions) {
                    draft.regions.sortedBy { it.zOrder }.forEach { reg: CharacterDraftRegion ->
                        val bmp = regionBitmaps[reg.part] ?: return@forEach
                        val rot = jointRotations[reg.part.name] ?: 0f
                        val pivotPx = Offset(dx + reg.pivotNormalizedX * drawW, dy + reg.pivotNormalizedY * drawH)
                        val rx = dx + reg.boundsLeft * drawW
                        val ry = dy + reg.boundsTop * drawH
                        val rw = ((reg.boundsRight - reg.boundsLeft) * drawW).roundToInt().coerceAtLeast(1)
                        val rh = ((reg.boundsBottom - reg.boundsTop) * drawH).roundToInt().coerceAtLeast(1)
                        rotate(degrees = rot, pivot = pivotPx) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(rx.roundToInt(), ry.roundToInt()),
                                dstSize = IntSize(rw, rh),
                            )
                        }
                    }
                } else if (cutoutBmp != null) {
                    drawImage(
                        image = cutoutBmp.asImageBitmap(),
                        dstOffset = IntOffset(dx.roundToInt(), dy.roundToInt()),
                        dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
                    )
                }
            }

            if (showSkeleton && draft.poseLandmarks.isNotEmpty()) {
                val byIdx: Map<Int, PoseLandmarkPoint> = draft.poseLandmarks.associateBy { it.index }
                PoseLandmarkProcessor.CORE_SKELETON_EDGES.forEach { (aIdx, bIdx) ->
                    val a = byIdx[aIdx] ?: return@forEach
                    val b = byIdx[bIdx] ?: return@forEach
                    val edgeReliable = a.isReliable && b.isReliable
                    drawLine(
                        color = if (edgeReliable) DxrCyan.copy(alpha = 0.85f) else DxrWarning.copy(alpha = 0.55f),
                        start = Offset(dx + a.x * drawW, dy + a.y * drawH),
                        end = Offset(dx + b.x * drawW, dy + b.y * drawH),
                        strokeWidth = if (edgeReliable) 4f else 2.5f,
                    )
                }
                draft.poseLandmarks.forEach { lm ->
                    drawCircle(
                        color = if (lm.isReliable) DxrCyan else DxrWarning,
                        radius = if (lm.isReliable) 6f else 4f,
                        center = Offset(dx + lm.x * drawW, dy + lm.y * drawH),
                    )
                }
            }
        }
    }
}

@Composable
internal fun H2cToggleChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.height(48.dp).testTag(tag),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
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
internal fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ColorChipRowEditable(
    title: String,
    extractedHex: Long?,
    selectedHex: Long,
    palette: List<Long>,
    onSelect: (Long) -> Unit,
) {
    val combined = buildList {
        if (extractedHex != null) add(extractedHex)
        addAll(palette.filter { it != extractedHex })
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (extractedHex != null) {
                DxrBadgePill(text = "Auto-sampled", accent = DxrCyan)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            combined.forEach { hex ->
                val isSelected = hex == selectedHex
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .border(if (isSelected) 2.5.dp else 1.dp, if (isSelected) DxrCyan else MaterialTheme.colorScheme.outline, CircleShape)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .clickable { onSelect(hex) },
                )
            }
        }
    }
}
