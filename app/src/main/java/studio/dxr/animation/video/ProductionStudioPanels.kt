package studio.dxr.animation.video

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning
import kotlin.math.roundToInt

data class ProductionStudioActions(
    val onOpenExportManager: () -> Unit = {},
    val onAddClip: (trackId: String, name: String) -> Unit = { _, _ -> },
    val onRemoveClip: (clipId: String) -> Unit = {},
    val onMoveClip: (clipId: String, newStartMs: Long) -> Unit = { _, _ -> },
    val onTrimClip: (clipId: String, trimStartMs: Long, trimEndMs: Long) -> Unit = { _, _, _ -> },
    val onSplitClipAtPlayhead: (clipId: String) -> Unit = {},
    val onDuplicateClip: (clipId: String) -> Unit = {},
    val onUpdateClipSpeed: (clipId: String, speed: Float) -> Unit = { _, _ -> },
    val onReorderTrack: (trackId: String, delta: Int) -> Unit = { _, _ -> },
    val onToggleTrackMute: (trackId: String) -> Unit = {},
    val onToggleTrackVisible: (trackId: String) -> Unit = {},
    val onToggleTrackLock: (trackId: String) -> Unit = {},
    val onUpdateTrackVolume: (trackId: String, volume: Float) -> Unit = { _, _ -> },
    val onUpdateTrackOpacity: (trackId: String, opacity: Float) -> Unit = { _, _ -> },
    val onSetPreviewQuality: (PreviewQualityMode) -> Unit = {},
    // Lyrics & Kinetic Typography
    val onAddLyricCue: (text: String) -> Unit = {},
    val onUpdateLyricCue: (DxrLyricCue) -> Unit = {},
    val onDeleteLyricCue: (id: String) -> Unit = {},
    // Transitions
    val onAddTransition: (DxrTransitionType) -> Unit = {},
    val onUpdateTransition: (DxrTransitionSpec) -> Unit = {},
    val onDeleteTransition: (id: String) -> Unit = {},
    // Effects & Manga/MV FX
    val onAddEffect: (DxrEffectType) -> Unit = {},
    val onUpdateEffect: (DxrEffectSpec) -> Unit = {},
    val onDeleteEffect: (id: String) -> Unit = {},
    val onReorderEffect: (id: String, delta: Int) -> Unit = { _, _ -> },
    val onInsertEffectKeyframe: (id: String) -> Unit = {},
)

@Composable
fun ProductionStudioPanel(
    composition: DxrComposition,
    exportSettings: DxrExportSettings,
    timeline: TimelineState,
    actions: ProductionStudioActions,
    modifier: Modifier = Modifier,
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Tracks, 1=Lyrics, 2=Trans, 3=FX
    val subTabs = listOf("Tracks", "Lyrics", "Trans", "FX")
    val currentTimeMs = TimelineMath.frameToMs(timeline.currentFrame, timeline.fps)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Pinned sub-tab bar + direct Export Manager shortcut
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            subTabs.forEachIndexed { idx, label ->
                val accent = when (idx) {
                    0 -> DxrCyan
                    1 -> DxrMagenta
                    2 -> DxrWarning
                    else -> DxrRed
                }
                ProdMiniChip(
                    label = label,
                    selected = subTab == idx,
                    accent = accent,
                    tag = "prod_subtab_${label.lowercase()}",
                ) { subTab = idx }
            }
            ProdActionChip(
                label = "Export MP4",
                icon = Icons.Rounded.MovieCreation,
                accent = DxrRed,
                tag = "prod_open_export_btn",
                onClick = actions.onOpenExportManager,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (subTab) {
                0 -> TracksSection(composition, exportSettings, currentTimeMs, actions)
                1 -> LyricsSection(composition, currentTimeMs, actions)
                2 -> TransitionsSection(composition, currentTimeMs, actions)
                else -> EffectsSection(composition, currentTimeMs, actions)
            }
        }
    }
}

@Composable
private fun TracksSection(
    composition: DxrComposition,
    exportSettings: DxrExportSettings,
    currentTimeMs: Long,
    actions: ProductionStudioActions,
) {
    Text("Preview Quality (draft reduces load; export always renders full res)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PreviewQualityMode.entries.forEach { mode ->
            ProdMiniChip(mode.label, exportSettings.previewQuality == mode, DxrCyan, "preview_quality_${mode.name.lowercase()}") {
                actions.onSetPreviewQuality(mode)
            }
        }
    }

    val sortedTracks = composition.tracks.sortedBy { it.orderIndex }
    sortedTracks.forEach { track ->
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, if (track.isLocked) DxrWarning.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${track.name} (${track.clips.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = DxrInkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { actions.onReorderTrack(track.id, -1) }) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move track up", tint = DxrInkPrimary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { actions.onReorderTrack(track.id, 1) }) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move track down", tint = DxrInkPrimary, modifier = Modifier.size(18.dp))
                    }
                    if (track.type.isAudio) {
                        IconButton(onClick = { actions.onToggleTrackMute(track.id) }) {
                            Icon(
                                if (track.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Mute track",
                                tint = if (track.isMuted) DxrError else DxrCyan,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        IconButton(onClick = { actions.onToggleTrackVisible(track.id) }) {
                            Icon(
                                if (track.isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "Toggle visibility",
                                tint = if (track.isVisible) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(onClick = { actions.onToggleTrackLock(track.id) }) {
                        Icon(
                            if (track.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = "Toggle lock",
                            tint = if (track.isLocked) DxrWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (track.type.isAudio) {
                    ProdSlider("Volume", track.volume, 0f..1.5f, "${(track.volume * 100).roundToInt()}%", DxrCyan) {
                        actions.onUpdateTrackVolume(track.id, it)
                    }
                } else if (track.type.isVisual) {
                    ProdSlider("Opacity", track.opacity, 0f..1f, "${(track.opacity * 100).roundToInt()}%", DxrMagenta) {
                        actions.onUpdateTrackOpacity(track.id, it)
                    }
                }

                if (!track.isLocked) {
                    ProdActionChip(
                        label = "+ Add ${track.type.label} Clip @ ${currentTimeMs}ms",
                        icon = Icons.Rounded.Add,
                        accent = DxrCyan,
                        tag = "prod_add_clip_${track.type.name.lowercase()}",
                    ) {
                        actions.onAddClip(track.id, "${track.type.label} Clip")
                    }
                }

                track.clips.forEach { clip ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${clip.name} • ${clip.startMs}–${clip.endMs}ms (${String.format("%.2f", clip.speed)}×)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DxrInkPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { actions.onSplitClipAtPlayhead(clip.id) }) {
                                    Icon(Icons.Rounded.ContentCut, contentDescription = "Split clip", tint = DxrWarning, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { actions.onDuplicateClip(clip.id) }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate clip", tint = DxrCyan, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { actions.onRemoveClip(clip.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete clip", tint = DxrError, modifier = Modifier.size(16.dp))
                                }
                            }
                            ProdSlider("Start", clip.startMs.toFloat(), 0f..maxOf(composition.durationMs, 10_000L).toFloat(), "${clip.startMs}ms", DxrCyan) {
                                actions.onMoveClip(clip.id, it.toLong())
                            }
                            ProdSlider("Speed", clip.speed, 0.25f..3.0f, "${String.format("%.2f", clip.speed)}×", DxrMagenta) {
                                actions.onUpdateClipSpeed(clip.id, it)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsSection(
    composition: DxrComposition,
    currentTimeMs: Long,
    actions: ProductionStudioActions,
) {
    var draftText by remember { mutableStateOf("DXR Studios • Live") }
    OutlinedTextField(
        value = draftText,
        onValueChange = { draftText = it },
        label = { Text("Lyric / Title Text") },
        singleLine = false,
        maxLines = 2,
        modifier = Modifier.fillMaxWidth().testTag("lyrics_text_input"),
    )
    ProdActionChip(
        label = "+ Add Lyric Cue @ ${currentTimeMs}ms",
        icon = Icons.Rounded.Add,
        accent = DxrMagenta,
        tag = "lyrics_add_cue_btn",
    ) {
        if (draftText.isNotBlank()) actions.onAddLyricCue(draftText.trim())
    }

    composition.lyrics.sortedBy { it.startMs }.forEach { cue ->
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, if (cue.isVisibleAt(currentTimeMs)) DxrMagenta else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "\"${cue.text.take(28)}\" • ${cue.startMs}–${cue.endMs}ms",
                        style = MaterialTheme.typography.titleSmall,
                        color = DxrInkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { actions.onDeleteLyricCue(cue.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete lyric", tint = DxrError, modifier = Modifier.size(18.dp))
                    }
                }

                // Animation preset row
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextAnimationType.entries.forEach { anim ->
                        ProdMiniChip(anim.label, cue.animation == anim, DxrMagenta, "lyric_anim_${anim.name.lowercase()}") {
                            actions.onUpdateLyricCue(cue.copy(animation = anim))
                        }
                    }
                }

                // Font choice row (all backed by guaranteed Android Typeface fallbacks)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FontStyleChoice.entries.forEach { font ->
                        ProdMiniChip(font.label, cue.style.font == font, DxrCyan) {
                            actions.onUpdateLyricCue(cue.copy(style = cue.style.copy(font = font)))
                        }
                    }
                    TextAlignMode.entries.forEach { align ->
                        ProdMiniChip(align.label, cue.style.align == align, DxrWarning) {
                            actions.onUpdateLyricCue(cue.copy(style = cue.style.copy(align = align)))
                        }
                    }
                }

                ProdSlider("Font Size", cue.style.sizeSp, 16f..110f, "${cue.style.sizeSp.roundToInt()}sp", DxrCyan) {
                    actions.onUpdateLyricCue(cue.copy(style = cue.style.copy(sizeSp = it)))
                }
                ProdSlider("Vertical Pos (Y)", cue.posY, 0.1f..0.95f, "${(cue.posY * 100).roundToInt()}%", DxrMagenta) {
                    actions.onUpdateLyricCue(cue.copy(posY = it))
                }
                ProdSlider("Letter Spacing", cue.style.letterSpacing, 0f..0.4f, String.format("%.2f", cue.style.letterSpacing), DxrWarning) {
                    actions.onUpdateLyricCue(cue.copy(style = cue.style.copy(letterSpacing = it)))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Shadow & Pill Background", style = MaterialTheme.typography.labelSmall, color = DxrInkPrimary)
                    Switch(
                        checked = cue.style.backgroundEnabled,
                        onCheckedChange = { actions.onUpdateLyricCue(cue.copy(style = cue.style.copy(backgroundEnabled = it, shadowEnabled = true))) },
                    )
                }
                ProdActionChip("Snap Start to Playhead", Icons.Rounded.Diamond, DxrSuccess, "lyric_snap_${cue.id.take(6)}") {
                    val dur = cue.durationMs
                    actions.onUpdateLyricCue(cue.copy(startMs = currentTimeMs, endMs = currentTimeMs + dur))
                }
            }
        }
    }
}

@Composable
private fun TransitionsSection(
    composition: DxrComposition,
    currentTimeMs: Long,
    actions: ProductionStudioActions,
) {
    Text("Add Transition @ ${currentTimeMs}ms (all 12 implemented in preview & MP4 export)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DxrTransitionType.entries.forEach { t ->
            ProdActionChip(t.label, Icons.Rounded.Add, DxrWarning, "trans_add_${t.name.lowercase()}") {
                actions.onAddTransition(t)
            }
        }
    }

    composition.transitions.sortedBy { it.startMs }.forEach { tr ->
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, if (tr.isActiveAt(currentTimeMs)) DxrWarning else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${tr.type.label} • ${tr.startMs}–${tr.endMs}ms", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                    Switch(checked = tr.enabled, onCheckedChange = { actions.onUpdateTransition(tr.copy(enabled = it)) })
                    IconButton(onClick = { actions.onDeleteTransition(tr.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete transition", tint = DxrError, modifier = Modifier.size(18.dp))
                    }
                }
                ProdSlider("Duration", tr.durationMs.toFloat(), 100f..3000f, "${tr.durationMs}ms", DxrWarning) {
                    actions.onUpdateTransition(tr.copy(durationMs = it.toLong()))
                }
                ProdSlider("Start Time", tr.startMs.toFloat(), 0f..maxOf(composition.durationMs, 10_000L).toFloat(), "${tr.startMs}ms", DxrCyan) {
                    actions.onUpdateTransition(tr.copy(startMs = it.toLong()))
                }
            }
        }
    }
}

@Composable
private fun EffectsSection(
    composition: DxrComposition,
    currentTimeMs: Long,
    actions: ProductionStudioActions,
) {
    Text("Standard Visual Effects", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DxrEffectType.entries.filter { !it.isMangaOrMv }.forEach { fx ->
            ProdActionChip(fx.label, Icons.Rounded.AutoAwesome, DxrCyan, "fx_add_${fx.name.lowercase()}") {
                actions.onAddEffect(fx)
            }
        }
    }

    Text("DXR Manga & Music-Video FX (procedural Canvas — no AI model)", style = MaterialTheme.typography.titleSmall, color = DxrRed)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DxrEffectType.entries.filter { it.isMangaOrMv }.forEach { fx ->
            ProdActionChip(fx.label, Icons.Rounded.AutoAwesome, DxrRed, "fx_add_${fx.name.lowercase()}") {
                actions.onAddEffect(fx)
            }
        }
    }

    composition.globalEffects.sortedBy { it.orderIndex }.forEach { fx ->
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, if (fx.enabled) (if (fx.type.isMangaOrMv) DxrRed else DxrCyan) else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fx.type.label, style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = { actions.onReorderEffect(fx.id, -1) }) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move effect up", tint = DxrInkPrimary, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { actions.onReorderEffect(fx.id, 1) }) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move effect down", tint = DxrInkPrimary, modifier = Modifier.size(16.dp))
                    }
                    Switch(checked = fx.enabled, onCheckedChange = { actions.onUpdateEffect(fx.copy(enabled = it)) })
                    IconButton(onClick = { actions.onDeleteEffect(fx.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete effect", tint = DxrError, modifier = Modifier.size(18.dp))
                    }
                }
                ProdSlider("Intensity", fx.intensity, 0f..1f, "${(fx.intensity * 100).roundToInt()}%", if (fx.type.isMangaOrMv) DxrRed else DxrCyan) {
                    actions.onUpdateEffect(fx.copy(intensity = it))
                }
                ProdActionChip("+ Keyframe @ ${currentTimeMs}ms (${fx.keyframes.size})", Icons.Rounded.Diamond, DxrMagenta, "fx_key_${fx.type.name.lowercase()}") {
                    actions.onInsertEffectKeyframe(fx.id)
                }
            }
        }
    }
}

@Composable
private fun ProdMiniChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String? = null,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .let { if (tag != null) it.testTag(tag) else it }
            .clickable(onClick = onClick),
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (selected) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.height(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ProdActionChip(
    label: String,
    icon: ImageVector,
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
            shape = RoundedCornerShape(9.dp),
            color = accent.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.72f)),
            modifier = Modifier.height(36.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp)) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ProdSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    accent: Color,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.height(28.dp),
        )
    }
}
