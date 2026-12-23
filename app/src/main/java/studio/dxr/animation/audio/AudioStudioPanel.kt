package studio.dxr.animation.audio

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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.PlaybackState
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.core.ProjectValidator
import studio.dxr.animation.facial.DxrFacialTimeline
import studio.dxr.animation.facial.DxrViseme
import studio.dxr.animation.facial.EvaluatedFacialFrame
import studio.dxr.animation.facial.FacialCapabilities
import studio.dxr.animation.facial.UnifiedExpression
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning
import kotlin.math.roundToInt

/**
 * Callback bundle wiring the Audio Studio workspace cleanly from [MainActivity] -> [AnimationEditorScreen].
 */
data class AudioStudioActions(
    val onImportAudio: (AudioTrackRole) -> Unit = {},
    val onImportPhonemeCsv: () -> Unit = {},
    val onSelectClip: (String) -> Unit = {},
    val onDeleteClip: (String) -> Unit = {},
    val onUpdateClip: (String, AudioClip.() -> AudioClip) -> Unit = { _, _ -> },
    val onUpdateTrack: (String, AudioTrackConfig.() -> AudioTrackConfig) -> Unit = { _, _ -> },
    val onSetMasterVolume: (Float) -> Unit = {},
    val onToggleMasterMute: () -> Unit = {},
    val onToggleSync: () -> Unit = {},
    val onSetWaveformZoom: (Float) -> Unit = {},
    val onSetFrameRate: (Int) -> Unit = {},
    val onToggleSingingMode: (Boolean) -> Unit = {},
    val onSetSingingIntensity: (Float) -> Unit = {},
    val onSetBeatDanceStrength: (Float) -> Unit = {},
    val onSelectLipSyncMode: (LipSyncMode) -> Unit = {},
    val onSelectViseme: (DxrViseme) -> Unit = {},
    val onInsertVisemeKeyframe: (DxrViseme) -> Unit = {},
    val onDeleteVisemeKeyframe: (String) -> Unit = {},
    val onUpdateAmplitudeConfig: (AmplitudeLipSyncConfig.() -> AmplitudeLipSyncConfig) -> Unit = {},
    val onSetFacialTransitionFrames: (Int) -> Unit = {},
    val onSetFacialSmoothing: (Float) -> Unit = {},
    val onAddPhonemeSegment: (String, Long, Long) -> Unit = { _, _, _ -> },
    val onUpdatePhonemeViseme: (String, DxrViseme) -> Unit = { _, _ -> },
    val onDeletePhonemeSegment: (String) -> Unit = {},
    val onBakePhonemesToVisemes: () -> Unit = {},
    val onSelectExpression: (UnifiedExpression) -> Unit = {},
    val onSetExpressionIntensity: (Float) -> Unit = {},
    val onInsertExpressionKeyframe: (UnifiedExpression) -> Unit = {},
    val onDeleteExpressionKeyframe: (String) -> Unit = {},
    val onSetEyeGaze: (Float, Float, Float) -> Unit = { _, _, _ -> },
    val onTriggerManualBlink: (Boolean) -> Unit = {},
    val onInsertEyeKeyframe: () -> Unit = {},
    val onUpdateAutoBlink: (studio.dxr.animation.facial.AutoBlinkConfig.() -> studio.dxr.animation.facial.AutoBlinkConfig) -> Unit = {},
    val onAnalyzeActiveAudio: (Float) -> Unit = {},
    val onAddManualBeat: () -> Unit = {},
    val onDeleteBeat: (String) -> Unit = {},
    val onClearBeats: () -> Unit = {},
    val onToggleSnapToBeats: (Boolean) -> Unit = {},
    val onUpdateBeatRule: (String, BeatTriggerRule.() -> BeatTriggerRule) -> Unit = { _, _ -> },
    val onGenerateBeatKeyframes: () -> Unit = {},
    val onPlay: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onToggleLoop: () -> Unit = {},
    val onSeekFrame: (Int) -> Unit = {},
)

@Composable
fun AudioStudioPanel(
    audioScene: DxrAudioScene,
    facialTimeline: DxrFacialTimeline,
    evaluatedFacial: EvaluatedFacialFrame,
    capabilities: FacialCapabilities,
    waveformsByAssetId: Map<String, WaveformData>,
    timeline: TimelineState,
    loopPlayback: Boolean,
    isDecodingAudio: Boolean,
    actions: AudioStudioActions,
    modifier: Modifier = Modifier,
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Audio, 1=Lips, 2=Expr, 3=Eyes, 4=Beats
    val subTabs = listOf("Audio", "Lips", "Expr", "Eyes", "Beats")
    val currentTimeMs = TimelineMath.frameToMs(timeline.currentFrame, timeline.fps)
    val totalDurationMs = TimelineMath.frameToMs(timeline.totalFrames, timeline.fps)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Pinned sub-tab switcher so users can switch tools without scrolling back up
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            subTabs.forEachIndexed { idx, label ->
                val accent = when (idx) {
                    0 -> DxrCyan
                    1 -> DxrMagenta
                    2 -> DxrRed
                    3 -> DxrSuccess
                    else -> DxrWarning
                }
                AudioMiniChip(
                    label = label,
                    selected = subTab == idx,
                    accent = accent,
                    tag = "audio_subtab_${label.lowercase()}",
                ) { subTab = idx }
            }
        }

        // Compact shared transport & live sync bar
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = if (timeline.playbackState == PlaybackState.PLAYING) actions.onPause else actions.onPlay,
                    modifier = Modifier.testTag("audio_play_pause_btn"),
                ) {
                    Icon(
                        imageVector = if (timeline.playbackState == PlaybackState.PLAYING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = DxrRed,
                    )
                }
                IconButton(onClick = actions.onStop, modifier = Modifier.testTag("audio_stop_btn")) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = DxrInkPrimary)
                }
                IconButton(onClick = actions.onToggleLoop, modifier = Modifier.testTag("audio_loop_btn")) {
                    Icon(Icons.Rounded.Repeat, contentDescription = "Loop", tint = if (loopPlayback) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = "${formatMs(currentTimeMs)} • F${timeline.currentFrame} • ${timeline.fps}fps",
                    style = MaterialTheme.typography.labelSmall,
                    color = DxrCyan,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                IconButton(onClick = actions.onToggleMasterMute, modifier = Modifier.testTag("audio_master_mute_btn")) {
                    Icon(
                        imageVector = if (audioScene.masterMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Master Mute",
                        tint = if (audioScene.masterMuted) DxrError else DxrCyan,
                    )
                }
            }
        }

        if (isDecodingAudio) {
            LinearProgressIndicator(
                color = DxrCyan,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Analyzing audio waveform off UI thread…", style = MaterialTheme.typography.labelSmall, color = DxrCyan)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (subTab) {
                0 -> AudioTracksAndWaveformSection(audioScene, waveformsByAssetId, timeline, currentTimeMs, totalDurationMs, actions)
                1 -> LipSyncAndVisemeSection(audioScene, facialTimeline, evaluatedFacial, capabilities, waveformsByAssetId, currentTimeMs, actions)
                2 -> ExpressionSection(facialTimeline, capabilities, timeline.currentFrame, actions)
                3 -> EyeAnimationSection(facialTimeline, capabilities, actions)
                else -> BeatSyncSection(audioScene, timeline, actions)
            }
        }
    }
}

@Composable
private fun AudioTracksAndWaveformSection(
    audioScene: DxrAudioScene,
    waveformsByAssetId: Map<String, WaveformData>,
    timeline: TimelineState,
    currentTimeMs: Long,
    totalDurationMs: Long,
    actions: AudioStudioActions,
) {
    // Import actions
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AudioActionChip("+ Music", Icons.Rounded.MusicNote, DxrCyan, "audio_import_music") { actions.onImportAudio(AudioTrackRole.MUSIC) }
        AudioActionChip("+ Vocal", Icons.Rounded.Mic, DxrMagenta, "audio_import_vocal") { actions.onImportAudio(AudioTrackRole.VOCAL) }
        AudioActionChip("+ SFX", Icons.Rounded.AudioFile, DxrWarning, "audio_import_sfx") { actions.onImportAudio(AudioTrackRole.SFX) }
    }

    // Zoomable Waveform Timeline
    AudioWaveformTimeline(
        audioScene = audioScene,
        waveformsByAssetId = waveformsByAssetId,
        totalDurationMs = totalDurationMs,
        currentTimeMs = currentTimeMs,
        zoom = audioScene.timelineWaveformZoom,
        onSeekMs = { ms -> actions.onSeekFrame(TimelineMath.msToFrame(ms, timeline.fps)) },
        onSelectClip = actions.onSelectClip,
    )

    AudioSlider("Waveform Zoom", audioScene.timelineWaveformZoom, 0.4f..4.0f, "%.1fx".format(audioScene.timelineWaveformZoom), DxrCyan) {
        actions.onSetWaveformZoom(it)
    }

    // Timeline FPS selector (12/24/25/30/60)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("FPS:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ProjectValidator.supportedFrameRates.forEach { fps ->
            AudioMiniChip("${fps}", timeline.fps == fps, DxrCyan, "audio_fps_$fps") {
                actions.onSetFrameRate(fps)
            }
        }
    }

    // Selected clip inspector (position, trim, volume, mute, loop, delete)
    audioScene.selectedClip?.let { clip ->
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${clip.format.displayName} • ${clip.displayName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = DxrInkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { actions.onDeleteClip(clip.id) }, modifier = Modifier.testTag("audio_delete_clip")) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Clip", tint = DxrError)
                    }
                }
                Text(
                    text = "${formatMs(clip.effectiveDurationMs)} • ${clip.sampleRateHz} Hz • ${clip.channels}ch",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AudioSlider("Volume", clip.volume, 0f..1.5f, "${(clip.volume * 100).roundToInt()}%", DxrCyan) { v ->
                    actions.onUpdateClip(clip.id) { copy(volume = v) }
                }
                AudioSlider("Start Offset", clip.startMs / 1000f, 0f..30f, formatMs(clip.startMs), DxrMagenta) { sec ->
                    actions.onUpdateClip(clip.id) { copy(startMs = (sec * 1000f).toLong()) }
                }
                val durSec = (clip.durationMs / 1000f).coerceAtLeast(1f)
                AudioSlider("Trim Start", clip.trimStartMs / 1000f, 0f..(durSec - 0.1f).coerceAtLeast(0.1f), formatMs(clip.trimStartMs), DxrWarning) { sec ->
                    val ts = (sec * 1000f).toLong().coerceAtMost((clip.durationMs - 100L).coerceAtLeast(0L))
                    actions.onUpdateClip(clip.id) { copy(trimStartMs = ts) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AudioMiniChip(if (clip.muted) "Muted" else "Active", clip.muted, DxrError) {
                        actions.onUpdateClip(clip.id) { copy(muted = !muted) }
                    }
                    AudioMiniChip(if (clip.loopClip) "Loop On" else "Loop Off", clip.loopClip, DxrCyan) {
                        actions.onUpdateClip(clip.id) { copy(loopClip = !loopClip) }
                    }
                }
            }
        }
    }

    // Track mixer rows
    Text("Tracks", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
    audioScene.tracks.forEach { track ->
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(track.name, style = MaterialTheme.typography.labelLarge, color = Color(track.colorHex), modifier = Modifier.weight(1f))
                    AudioMiniChip("M", track.muted, DxrError) { actions.onUpdateTrack(track.id) { copy(muted = !muted) } }
                    AudioMiniChip("S", track.solo, DxrWarning) { actions.onUpdateTrack(track.id) { copy(solo = !solo) } }
                }
                AudioSlider("Gain", track.volume, 0f..1.5f, "${(track.volume * 100).roundToInt()}%", Color(track.colorHex)) { v ->
                    actions.onUpdateTrack(track.id) { copy(volume = v) }
                }
            }
        }
    }

    // Singing Character Mode toggle
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = DxrMagenta.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, DxrMagenta.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Mic, contentDescription = null, tint = DxrMagenta, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Singing Performance Mode", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                Switch(
                    checked = audioScene.singingModeEnabled,
                    onCheckedChange = actions.onToggleSingingMode,
                    modifier = Modifier.testTag("audio_singing_toggle"),
                )
            }
            AudioSlider("Singing Intensity", audioScene.singingIntensity, 0f..1f, "${(audioScene.singingIntensity * 100).roundToInt()}%", DxrMagenta) {
                actions.onSetSingingIntensity(it)
            }
            AudioSlider("Beat Motion Strength", audioScene.beatDanceStrength, 0f..1f, "${(audioScene.beatDanceStrength * 100).roundToInt()}%", DxrCyan) {
                actions.onSetBeatDanceStrength(it)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sync Timeline to Audio Clock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Switch(checked = audioScene.syncEnabled, onCheckedChange = { actions.onToggleSync() })
            }
        }
    }
}

@Composable
private fun LipSyncAndVisemeSection(
    audioScene: DxrAudioScene,
    facial: DxrFacialTimeline,
    evaluated: EvaluatedFacialFrame,
    capabilities: FacialCapabilities,
    waveformsByAssetId: Map<String, WaveformData>,
    currentTimeMs: Long,
    actions: AudioStudioActions,
) {
    // Capability banner
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (capabilities.hasMouthControl) DxrCyan.copy(alpha = 0.1f) else DxrWarning.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, if (capabilities.hasMouthControl) DxrCyan.copy(alpha = 0.45f) else DxrWarning.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "${capabilities.capabilitySummary}\nActive: ${evaluated.drivingSourceNote}",
            style = MaterialTheme.typography.labelSmall,
            color = DxrInkPrimary,
            modifier = Modifier.padding(8.dp),
        )
    }

    // Mode selector: Manual | Amplitude | Phoneme
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LipSyncMode.entries.forEach { mode ->
            AudioMiniChip(mode.label, facial.lipSyncMode == mode, DxrMagenta, "lipsync_mode_${mode.name.lowercase()}") {
                actions.onSelectLipSyncMode(mode)
            }
        }
    }

    when (facial.lipSyncMode) {
        LipSyncMode.MANUAL -> {
            Text("Viseme Shapes (Mode A — Manual Keyframes)", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DxrViseme.entries.forEach { v ->
                    val enabled = capabilities.hasMouthControl && (!v.tongueVisible || capabilities.hasTeethTongueSupport || !capabilities.isImportedMorphDriven)
                    AudioMiniChip(v.code, facial.activeViseme == v, if (enabled) DxrCyan else Color.Gray, "viseme_${v.name.lowercase()}") {
                        actions.onSelectViseme(v)
                    }
                }
            }
            AudioActionChip("Set Viseme Key (${facial.activeViseme.code})", Icons.Rounded.Diamond, DxrRed, "lipsync_add_viseme_key") {
                actions.onInsertVisemeKeyframe(facial.activeViseme)
            }
            AudioSlider("Transition Frames", facial.defaultTransitionFrames.toFloat(), 1f..10f, "${facial.defaultTransitionFrames}f", DxrCyan) {
                actions.onSetFacialTransitionFrames(it.roundToInt())
            }
            AudioSlider("Smoothing", facial.smoothing, 0f..0.9f, "${(facial.smoothing * 100).roundToInt()}%", DxrMagenta) {
                actions.onSetFacialSmoothing(it)
            }
            if (facial.visemeKeyframes.isNotEmpty()) {
                Text("Viseme Keys (${facial.visemeKeyframes.size})", style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary)
                facial.visemeKeyframes.sortedBy { it.frame }.forEach { kf ->
                    Row(
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("F${kf.frame} • ${kf.viseme.label}", style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                        IconButton(onClick = { actions.onDeleteVisemeKeyframe(kf.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Viseme Key", tint = DxrError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        LipSyncMode.AMPLITUDE -> {
            val cfg = facial.amplitudeConfig
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = DxrWarning.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, DxrWarning.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Amplitude-driven RMS animation ONLY — controls jaw opening from volume energy, NOT phoneme speech recognition.",
                    style = MaterialTheme.typography.labelSmall,
                    color = DxrWarning,
                    modifier = Modifier.padding(8.dp),
                )
            }
            val clip = audioScene.activeVocalClipAt(currentTimeMs) ?: audioScene.activePrimaryClipAt(currentTimeMs)
            val liveRms = clip?.let { waveformsByAssetId[it.assetId]?.sampleRmsAtMs(it.mapTimelineMsToSourceMs(currentTimeMs)) } ?: 0f
            Text("Live Mouth Open: ${(evaluated.jawOpen * 100).roundToInt()}% (RMS ${(liveRms * 100).roundToInt()}%)", style = MaterialTheme.typography.labelMedium, color = DxrCyan)
            LinearProgressIndicator(progress = { evaluated.jawOpen }, color = DxrMagenta, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth())

            AudioSlider("Sensitivity", cfg.sensitivity, 0.2f..4.0f, "%.2fx".format(cfg.sensitivity), DxrCyan) { v -> actions.onUpdateAmplitudeConfig { copy(sensitivity = v) } }
            AudioSlider("Threshold", cfg.threshold, 0.0f..0.4f, "%.2f".format(cfg.threshold), DxrWarning) { v -> actions.onUpdateAmplitudeConfig { copy(threshold = v) } }
            AudioSlider("Min Open", cfg.minMouthOpen, 0f..0.5f, "${(cfg.minMouthOpen * 100).roundToInt()}%", DxrMagenta) { v -> actions.onUpdateAmplitudeConfig { copy(minMouthOpen = v) } }
            AudioSlider("Max Open", cfg.maxMouthOpen, 0.3f..1f, "${(cfg.maxMouthOpen * 100).roundToInt()}%", DxrMagenta) { v -> actions.onUpdateAmplitudeConfig { copy(maxMouthOpen = v) } }
            AudioSlider("Smoothing", cfg.smoothing, 0f..0.9f, "${(cfg.smoothing * 100).roundToInt()}%", DxrCyan) { v -> actions.onUpdateAmplitudeConfig { copy(smoothing = v) } }
            AudioSlider("Attack", cfg.attackMs, 10f..200f, "${cfg.attackMs.roundToInt()}ms", DxrSuccess) { v -> actions.onUpdateAmplitudeConfig { copy(attackMs = v) } }
            AudioSlider("Release", cfg.releaseMs, 20f..350f, "${cfg.releaseMs.roundToInt()}ms", DxrRed) { v -> actions.onUpdateAmplitudeConfig { copy(releaseMs = v) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Prefer Vocal Track over Music", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Switch(checked = cfg.preferVocalTrack, onCheckedChange = { checked -> actions.onUpdateAmplitudeConfig { copy(preferVocalTrack = checked) } })
            }
        }
        LipSyncMode.PHONEME -> {
            var phonemeInput by remember { mutableStateOf("AA") }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = DxrCyan.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Mode C Architecture: No offline neural ASR model is bundled. Import timestamped CSV timings (startMs,endMs,PHONEME) or edit segments manually, then bake to viseme keyframes.",
                    style = MaterialTheme.typography.labelSmall,
                    color = DxrInkPrimary,
                    modifier = Modifier.padding(8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                AudioActionChip("Import CSV", Icons.Rounded.UploadFile, DxrCyan, "phoneme_import_csv", actions.onImportPhonemeCsv)
                AudioActionChip("Bake → Visemes", Icons.Rounded.AutoAwesome, DxrMagenta, "phoneme_bake_visemes", actions.onBakePhonemesToVisemes)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = phonemeInput,
                    onValueChange = { phonemeInput = it.take(6).uppercase() },
                    label = { Text("Phoneme (AA, M, F…)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                AudioActionChip("+ At Now", Icons.Rounded.Add, DxrSuccess, "phoneme_add_segment") {
                    actions.onAddPhonemeSegment(phonemeInput.ifBlank { "AA" }, currentTimeMs, currentTimeMs + 220L)
                }
            }
            facial.phonemeSegments.sortedBy { it.startMs }.forEach { seg ->
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("${formatMs(seg.startMs)} • ${seg.phoneme} → ${seg.mappedViseme.code}", style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                    AudioMiniChip("Cycle", false, DxrCyan) {
                        val nextIdx = (seg.mappedViseme.ordinal + 1) % DxrViseme.entries.size
                        actions.onUpdatePhonemeViseme(seg.id, DxrViseme.entries[nextIdx])
                    }
                    IconButton(onClick = { actions.onDeletePhonemeSegment(seg.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Segment", tint = DxrError, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressionSection(
    facial: DxrFacialTimeline,
    capabilities: FacialCapabilities,
    currentFrame: Int,
    actions: AudioStudioActions,
) {
    Text("Expressions (${if (capabilities.hasExpressionsControl) "Active" else "Add facial layers/3D rig"})", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnifiedExpression.entries.forEach { expr ->
            AudioMiniChip(expr.label, facial.activeExpression == expr, DxrRed, "expr_preset_${expr.name.lowercase()}") {
                actions.onSelectExpression(expr)
            }
        }
    }
    AudioSlider("Expression Intensity", facial.activeExpressionIntensity, 0f..1f, "${(facial.activeExpressionIntensity * 100).roundToInt()}%", DxrRed) {
        actions.onSetExpressionIntensity(it)
    }
    AudioActionChip("+ Expression Key @ F$currentFrame", Icons.Rounded.Diamond, DxrRed, "expr_add_key") {
        actions.onInsertExpressionKeyframe(facial.activeExpression)
    }
    if (facial.expressionKeyframes.isNotEmpty()) {
        facial.expressionKeyframes.sortedBy { it.frame }.forEach { kf ->
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("F${kf.frame} • ${kf.expression.label} (${(kf.intensity * 100).roundToInt()}%)", style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                IconButton(onClick = { actions.onDeleteExpressionKeyframe(kf.id) }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Expression Key", tint = DxrError, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EyeAnimationSection(
    facial: DxrFacialTimeline,
    capabilities: FacialCapabilities,
    actions: AudioStudioActions,
) {
    Text("Eye Gaze & Blink (${if (capabilities.hasEyesControl) "Active" else "Procedural / No eye layers"})", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AudioMiniChip("Left", facial.eyeLookX < -0.4f, DxrCyan) { actions.onSetEyeGaze(-0.85f, 0f, facial.eyeFocusDepth) }
        AudioMiniChip("Center", kotlin.math.abs(facial.eyeLookX) < 0.2f && kotlin.math.abs(facial.eyeLookY) < 0.2f, DxrCyan) { actions.onSetEyeGaze(0f, 0f, 1f) }
        AudioMiniChip("Right", facial.eyeLookX > 0.4f, DxrCyan) { actions.onSetEyeGaze(0.85f, 0f, facial.eyeFocusDepth) }
        AudioMiniChip("Up", facial.eyeLookY > 0.4f, DxrCyan) { actions.onSetEyeGaze(0f, 0.8f, facial.eyeFocusDepth) }
        AudioMiniChip("Down", facial.eyeLookY < -0.4f, DxrCyan) { actions.onSetEyeGaze(0f, -0.8f, facial.eyeFocusDepth) }
    }
    AudioSlider("Look X", facial.eyeLookX, -1f..1f, "%.2f".format(facial.eyeLookX), DxrCyan) { actions.onSetEyeGaze(it, facial.eyeLookY, facial.eyeFocusDepth) }
    AudioSlider("Look Y", facial.eyeLookY, -1f..1f, "%.2f".format(facial.eyeLookY), DxrCyan) { actions.onSetEyeGaze(facial.eyeLookX, it, facial.eyeFocusDepth) }
    AudioSlider("Focus Depth", facial.eyeFocusDepth, 0.3f..4.0f, "%.1fm".format(facial.eyeFocusDepth), DxrSuccess) { actions.onSetEyeGaze(facial.eyeLookX, facial.eyeLookY, it) }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        AudioActionChip("Blink Key", Icons.Rounded.RemoveRedEye, DxrSuccess, "eye_blink_key") { actions.onTriggerManualBlink(false) }
        AudioActionChip("Double Blink", Icons.Rounded.RemoveRedEye, DxrMagenta, "eye_double_blink_key") { actions.onTriggerManualBlink(true) }
        AudioActionChip("Gaze Key", Icons.Rounded.Diamond, DxrCyan, "eye_gaze_key", actions.onInsertEyeKeyframe)
    }

    val blink = facial.autoBlink
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Deterministic Auto-Blink (Preview/Export)", style = MaterialTheme.typography.bodySmall, color = DxrInkPrimary, modifier = Modifier.weight(1f))
        Switch(checked = blink.enabled, onCheckedChange = { en -> actions.onUpdateAutoBlink { copy(enabled = en) } })
    }
    AudioSlider("Blink Interval", blink.intervalMs / 1000f, 1.0f..7.0f, "%.1fs".format(blink.intervalMs / 1000f), DxrSuccess) { sec ->
        actions.onUpdateAutoBlink { copy(intervalMs = (sec * 1000f).toLong()) }
    }
    AudioSlider("Blink Duration", blink.blinkDurationMs.toFloat(), 80f..350f, "${blink.blinkDurationMs}ms", DxrSuccess) { ms ->
        actions.onUpdateAutoBlink { copy(blinkDurationMs = ms.toLong()) }
    }
    AudioSlider("Double-Blink Chance", blink.doubleBlinkChance, 0f..0.8f, "${(blink.doubleBlinkChance * 100).roundToInt()}%", DxrMagenta) { c ->
        actions.onUpdateAutoBlink { copy(doubleBlinkChance = c) }
    }
}

@Composable
private fun BeatSyncSection(
    audioScene: DxrAudioScene,
    timeline: TimelineState,
    actions: AudioStudioActions,
) {
    val activeAssetId = audioScene.selectedClip?.assetId
    val analysis = activeAssetId?.let { audioScene.analysisByAssetId[it] }

    Text("Onset & Beat Analysis", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
    AudioSlider("Onset Sensitivity", audioScene.analysisSensitivity, 0.1f..0.95f, "${(audioScene.analysisSensitivity * 100).roundToInt()}%", DxrWarning) {
        actions.onAnalyzeActiveAudio(it)
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AudioActionChip("Detect Onsets", Icons.Rounded.GraphicEq, DxrWarning, "beats_detect_onsets") {
            actions.onAnalyzeActiveAudio(audioScene.analysisSensitivity)
        }
        AudioActionChip("+ Manual Beat", Icons.Rounded.Add, DxrCyan, "beats_add_manual", actions.onAddManualBeat)
        AudioActionChip("Clear Beats", Icons.Rounded.DeleteOutline, DxrError, "beats_clear_all", actions.onClearBeats)
    }

    if (analysis != null) {
        Text(
            text = "BPM est.: ${analysis.estimatedBpm?.roundToInt() ?: "N/A"} • Onsets: ${analysis.onsetTimesMs.size} • Peaks: ${analysis.peakTimesMs.size} • Silences: ${analysis.silenceRanges.size}",
            style = MaterialTheme.typography.labelSmall,
            color = DxrCyan,
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Snap Keyframes to Beat Markers", style = MaterialTheme.typography.bodySmall, color = DxrInkPrimary, modifier = Modifier.weight(1f))
        Switch(checked = audioScene.snapToBeats, onCheckedChange = actions.onToggleSnapToBeats)
    }

    Text("Beat-Synchronized Animation Triggers", style = MaterialTheme.typography.titleSmall, color = DxrInkPrimary)
    audioScene.beatTriggerRules.forEach { rule ->
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(rule.target.label, style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary, modifier = Modifier.weight(1f))
                    Switch(checked = rule.enabled, onCheckedChange = { en -> actions.onUpdateBeatRule(rule.id) { copy(enabled = en) } })
                }
                if (rule.enabled) {
                    AudioSlider("Strength", rule.strength, 0.1f..1.5f, "%.2fx".format(rule.strength), DxrWarning) { s ->
                        actions.onUpdateBeatRule(rule.id) { copy(strength = s) }
                    }
                    AudioSlider("Duration", rule.durationMs.toFloat(), 80f..500f, "${rule.durationMs}ms", DxrCyan) { d ->
                        actions.onUpdateBeatRule(rule.id) { copy(durationMs = d.toLong()) }
                    }
                }
            }
        }
    }

    AudioActionChip("Generate Editable Beat Keyframes", Icons.Rounded.Equalizer, DxrMagenta, "beats_generate_keyframes", actions.onGenerateBeatKeyframes)

    if (audioScene.beatMarkers.isNotEmpty()) {
        Text("Beat Markers (${audioScene.beatMarkers.size}) — tap delete to edit", style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary)
        audioScene.beatMarkers.take(18).forEach { beat ->
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${formatMs(beat.timeMs)} • F${TimelineMath.msToFrame(beat.timeMs, timeline.fps)} • ${if (beat.isManual) "Manual" else "Onset"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (beat.isManual) DxrWarning else DxrCyan,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { actions.onDeleteBeat(beat.id) }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Beat", tint = DxrError, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun AudioMiniChip(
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
private fun AudioActionChip(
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
private fun AudioSlider(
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

private fun formatMs(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val sec = safe / 1000L
    val m = sec / 60L
    val s = sec % 60L
    val tenths = (safe % 1000L) / 100L
    return "%02d:%02d.%d".format(m, s, tenths)
}
