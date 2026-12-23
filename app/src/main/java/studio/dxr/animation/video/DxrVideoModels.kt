package studio.dxr.animation.video

import com.squareup.moshi.JsonClass
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class CompositionTrackType(val label: String, val isAudio: Boolean = false, val isVisual: Boolean = true) {
    VIDEO("Video"),
    SCENE_2D("2D Scene"),
    SCENE_2_5D("2.5D Scene"),
    SCENE_3D("3D Scene"),
    AUDIO("Audio", isAudio = true, isVisual = false),
    LYRICS("Lyrics"),
    TEXT("Text"),
    EFFECTS("Effects", isVisual = false),
    TRANSITIONS("Transitions", isVisual = false),
}

enum class DxrTransitionType(val label: String) {
    CUT("Cut"),
    CROSSFADE("Crossfade"),
    FADE_TO_BLACK("Fade Black"),
    FADE_TO_WHITE("Fade White"),
    DISSOLVE("Dissolve"),
    SLIDE_LEFT("Slide Left"),
    SLIDE_RIGHT("Slide Right"),
    SLIDE_UP("Slide Up"),
    SLIDE_DOWN("Slide Down"),
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    WIPE("Wipe"),
}

enum class DxrEffectType(val label: String, val isMangaOrMv: Boolean = false) {
    BRIGHTNESS("Brightness"),
    CONTRAST("Contrast"),
    SATURATION("Saturation"),
    HUE("Hue"),
    EXPOSURE("Exposure"),
    BLUR("Blur"),
    SHARPEN("Sharpen"),
    VIGNETTE("Vignette"),
    GRAYSCALE("Grayscale"),
    SEPIA("Sepia"),
    COLOR_TINT("Color Tint"),
    OPACITY("Opacity"),
    GLOW("Glow"),
    // DXR Studios Manga & Music-Video Procedural Effects
    BW_INK("B&W Ink", isMangaOrMv = true),
    RED_MONOCHROME("Red Mono", isMangaOrMv = true),
    SPEED_LINES("Speed Lines", isMangaOrMv = true),
    IMPACT_FRAME("Impact Frame", isMangaOrMv = true),
    COMIC_PANEL("Comic Panel", isMangaOrMv = true),
    MOTION_BLUR("Motion Blur", isMangaOrMv = true),
    CAMERA_SHAKE("Cam Shake", isMangaOrMv = true),
    ZOOM_PUNCH("Zoom Punch", isMangaOrMv = true),
    FLASH_FRAME("Flash Frame", isMangaOrMv = true),
    DEPTH_OVERLAY("Depth Overlay", isMangaOrMv = true),
}

enum class TextAnimationType(val label: String) {
    NONE("Static"),
    FADE_IN_OUT("Fade In/Out"),
    SLIDE_IN("Slide In"),
    SCALE_IN("Scale In"),
    TYPEWRITER("Typewriter"),
    WORD_REVEAL("Word Reveal"),
    CHAR_REVEAL("Char Reveal"),
    BOUNCE("Bounce"),
    POP("Pop"),
    TRACKING_EXPAND("Tracking"),
    KINETIC_LYRIC("Kinetic"),
}

enum class TextAlignMode(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right"),
}

enum class FontStyleChoice(val label: String) {
    SANS_BOLD("Sans Bold"),
    SANS_REGULAR("Sans"),
    SERIF_BOLD("Serif Bold"),
    MONOSPACE("Mono"),
    CONDENSED("Condensed"),
}

enum class PreviewQualityMode(val label: String, val scaleFactor: Float) {
    DRAFT("Draft (0.5×)", 0.5f),
    BALANCED("Balanced (0.75×)", 0.75f),
    FULL("Full (1.0×)", 1.0f),
}

enum class ExportResolutionPreset(val label: String, val widthPx: Int, val heightPx: Int) {
    P480("480p (854×480)", 854, 480),
    P720("720p (1280×720)", 1280, 720),
    P1080("1080p (1920×1080)", 1920, 1080),
    P1440("1440p (2560×1440)", 2560, 1440),
    P2160("4K (3840×2160)", 3840, 2160),
}

enum class ExportQualityPreset(val label: String, val bitrateMultiplier: Float) {
    DRAFT("Draft", 0.55f),
    STANDARD("Standard", 1.0f),
    HIGH("High", 1.65f),
    CUSTOM("Custom", 1.0f),
}

enum class ExportStatus(val label: String, val isTerminal: Boolean) {
    IDLE("Idle", false),
    VALIDATING("Validating", false),
    PREPARING_AUDIO("Mixing Audio", false),
    RENDERING("Rendering Frames", false),
    MUXING("Finalizing MP4", false),
    VERIFYING("Verifying Output", false),
    SUCCEEDED("Completed", true),
    CANCELLED("Cancelled", true),
    FAILED("Failed", true),
}

@JsonClass(generateAdapter = true)
data class DxrEffectKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val timeMs: Long,
    val value: Float,
)

@JsonClass(generateAdapter = true)
data class DxrEffectSpec(
    val id: String = UUID.randomUUID().toString(),
    val type: DxrEffectType,
    val enabled: Boolean = true,
    val intensity: Float = 0.65f,
    val colorHex: Long = 0xFFFF1E3C,
    val orderIndex: Int = 0,
    val keyframes: List<DxrEffectKeyframe> = emptyList(),
) {
    fun evaluateIntensityAtMs(timeMs: Long): Float {
        if (!enabled) return 0f
        if (keyframes.isEmpty()) return intensity.coerceIn(0f, 1f)
        val sorted = keyframes.sortedBy { it.timeMs }
        if (timeMs <= sorted.first().timeMs) return sorted.first().value.coerceIn(0f, 1f)
        if (timeMs >= sorted.last().timeMs) return sorted.last().value.coerceIn(0f, 1f)
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (timeMs in a.timeMs..b.timeMs) {
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L)
                val t = (timeMs - a.timeMs).toFloat() / span.toFloat()
                return (a.value + (b.value - a.value) * t).coerceIn(0f, 1f)
            }
        }
        return intensity.coerceIn(0f, 1f)
    }
}

@JsonClass(generateAdapter = true)
data class DxrTransitionSpec(
    val id: String = UUID.randomUUID().toString(),
    val type: DxrTransitionType = DxrTransitionType.CROSSFADE,
    val startMs: Long = 0L,
    val durationMs: Long = 500L,
    val enabled: Boolean = true,
) {
    val endMs: Long get() = startMs + durationMs.coerceAtLeast(0L)

    fun isActiveAt(timeMs: Long): Boolean =
        enabled && durationMs > 0L && timeMs in startMs..endMs

    fun progressAtMs(timeMs: Long): Float {
        if (!enabled || durationMs <= 0L) return 0f
        if (timeMs <= startMs) return 0f
        if (timeMs >= endMs) return 1f
        return ((timeMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

@JsonClass(generateAdapter = true)
data class DxrTextStyle(
    val font: FontStyleChoice = FontStyleChoice.SANS_BOLD,
    val sizeSp: Float = 44f,
    val bold: Boolean = true,
    val colorHex: Long = 0xFFF5F5F9,
    val outlineColorHex: Long = 0xFF0A0A10,
    val outlineWidthPx: Float = 4f,
    val shadowEnabled: Boolean = true,
    val shadowColorHex: Long = 0xCC000000,
    val align: TextAlignMode = TextAlignMode.CENTER,
    val letterSpacing: Float = 0.04f,
    val lineSpacingMultiplier: Float = 1.15f,
    val backgroundEnabled: Boolean = false,
    val backgroundColorHex: Long = 0x990A0A12,
)

@JsonClass(generateAdapter = true)
data class DxrLyricCue(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val startMs: Long = 0L,
    val endMs: Long = 3_000L,
    val posX: Float = 0.5f, // normalized [0..1] of composition width
    val posY: Float = 0.80f, // normalized [0..1] of composition height
    val rotationDeg: Float = 0f,
    val scale: Float = 1.0f,
    val opacity: Float = 1.0f,
    val animation: TextAnimationType = TextAnimationType.KINETIC_LYRIC,
    val animDurationMs: Long = 500L,
    val style: DxrTextStyle = DxrTextStyle(),
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(100L)

    fun isVisibleAt(timeMs: Long): Boolean = timeMs in startMs..endMs
}

@JsonClass(generateAdapter = true)
data class DxrCompositionClip(
    val id: String = UUID.randomUUID().toString(),
    val trackId: String,
    val name: String,
    val startMs: Long = 0L,
    val durationMs: Long = 5_000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L, // 0 means full durationMs
    val speed: Float = 1.0f,
    val opacity: Float = 1.0f,
    val volume: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val muted: Boolean = false,
    val sourceRefId: String? = null,
    val workspaceModeHint: String? = null, // "2D", "2.5D", "3D", or assetId
    val transitionIn: DxrTransitionSpec? = null,
    val transitionOut: DxrTransitionSpec? = null,
    val effects: List<DxrEffectSpec> = emptyList(),
) {
    val effectiveDurationMs: Long
        get() {
            val raw = if (trimEndMs > trimStartMs) trimEndMs - trimStartMs else durationMs
            val safeSpeed = speed.coerceIn(0.25f, 4.0f)
            return (raw.coerceAtLeast(1L) / safeSpeed).roundToLong().coerceAtLeast(50L)
        }

    val endMs: Long get() = startMs + effectiveDurationMs

    fun containsMs(timeMs: Long): Boolean = timeMs >= startMs && timeMs < endMs

    fun localSourceMs(timelineMs: Long): Long {
        val safeSpeed = speed.coerceIn(0.25f, 4.0f)
        val delta = ((timelineMs - startMs).coerceAtLeast(0L) * safeSpeed).roundToLong()
        return trimStartMs + delta
    }
}

@JsonClass(generateAdapter = true)
data class DxrCompositionTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: CompositionTrackType,
    val orderIndex: Int = 0,
    val isMuted: Boolean = false,
    val isVisible: Boolean = true,
    val isLocked: Boolean = false,
    val volume: Float = 1.0f,
    val opacity: Float = 1.0f,
    val clips: List<DxrCompositionClip> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class DxrComposition(
    val id: String = "comp_main",
    val name: String = "Main Composition",
    val durationMs: Long = 10_000L,
    val tracks: List<DxrCompositionTrack> = defaultTracks(),
    val globalEffects: List<DxrEffectSpec> = emptyList(),
    val transitions: List<DxrTransitionSpec> = emptyList(),
    val lyrics: List<DxrLyricCue> = emptyList(),
    val backgroundColorHex: Long = 0xFF0A0A10,
    val depthAwareOverlayEnabled: Boolean = false,
    val maskEnabled: Boolean = false,
    val foregroundSeparationEnabled: Boolean = false,
) {
    companion object {
        const val TRACK_VIDEO_ID = "comp_track_video"
        const val TRACK_2D_ID = "comp_track_2d"
        const val TRACK_25D_ID = "comp_track_25d"
        const val TRACK_3D_ID = "comp_track_3d"
        const val TRACK_AUDIO_ID = "comp_track_audio"
        const val TRACK_LYRICS_ID = "comp_track_lyrics"
        const val TRACK_EFFECTS_ID = "comp_track_effects"

        fun defaultTracks(): List<DxrCompositionTrack> = listOf(
            DxrCompositionTrack(id = TRACK_VIDEO_ID, name = "Background", type = CompositionTrackType.VIDEO, orderIndex = 0),
            DxrCompositionTrack(id = TRACK_2D_ID, name = "2D Characters", type = CompositionTrackType.SCENE_2D, orderIndex = 1),
            DxrCompositionTrack(id = TRACK_25D_ID, name = "2.5D Scene", type = CompositionTrackType.SCENE_2_5D, orderIndex = 2),
            DxrCompositionTrack(id = TRACK_3D_ID, name = "3D Stage", type = CompositionTrackType.SCENE_3D, orderIndex = 3),
            DxrCompositionTrack(id = TRACK_LYRICS_ID, name = "Lyrics & Type", type = CompositionTrackType.LYRICS, orderIndex = 4),
            DxrCompositionTrack(id = TRACK_EFFECTS_ID, name = "Effects & FX", type = CompositionTrackType.EFFECTS, orderIndex = 5),
            DxrCompositionTrack(id = TRACK_AUDIO_ID, name = "Audio Mix", type = CompositionTrackType.AUDIO, orderIndex = 6),
        )
    }
}

@JsonClass(generateAdapter = true)
data class DxrExportSettings(
    val outputFileName: String = "dxr_music_video",
    val outputUriString: String? = null,
    val resolution: ExportResolutionPreset = ExportResolutionPreset.P1080,
    val fps: Int = 30,
    val quality: ExportQualityPreset = ExportQualityPreset.STANDARD,
    val customVideoBitrateBps: Int = 8_000_000,
    val audioSampleRateHz: Int = 44_100,
    val audioBitrateBps: Int = 128_000,
    val audioChannels: Int = 2,
    val includeAudio: Boolean = true,
    val useBackgroundService: Boolean = false,
    val previewQuality: PreviewQualityMode = PreviewQualityMode.BALANCED,
) {
    fun resolvedVideoBitrateBps(): Int {
        if (quality == ExportQualityPreset.CUSTOM) {
            return customVideoBitrateBps.coerceIn(500_000, 80_000_000)
        }
        val baseBps = when (resolution) {
            ExportResolutionPreset.P480 -> 2_500_000
            ExportResolutionPreset.P720 -> 5_000_000
            ExportResolutionPreset.P1080 -> 8_500_000
            ExportResolutionPreset.P1440 -> 16_000_000
            ExportResolutionPreset.P2160 -> 32_000_000
        }
        val fpsFactor = when {
            fps >= 60 -> 1.45f
            fps >= 30 -> 1.0f
            else -> 0.85f
        }
        return (baseBps * quality.bitrateMultiplier * fpsFactor).roundToInt().coerceIn(500_000, 80_000_000)
    }

    fun sanitizedMp4FileName(): String {
        val cleaned = outputFileName
            .trim()
            .removeSuffix(".mp4")
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.')
            .ifEmpty { "dxr_export" }
        return "$cleaned.mp4"
    }

    fun estimateFileSizeBytes(durationMs: Long): Long {
        val seconds = (durationMs.coerceAtLeast(1000L)) / 1000.0
        val vBytes = (resolvedVideoBitrateBps() / 8.0) * seconds
        val aBytes = if (includeAudio) (audioBitrateBps / 8.0) * seconds else 0.0
        return ((vBytes + aBytes) * 1.05).roundToLong()
    }
}

@JsonClass(generateAdapter = true)
data class DxrExportResult(
    val jobId: String = UUID.randomUUID().toString(),
    val status: ExportStatus = ExportStatus.IDLE,
    val outputUriString: String? = null,
    val outputFilePath: String? = null,
    val outputFileName: String? = null,
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val frameCount: Int = 0,
    val renderedFrames: Int = 0,
    val hasVideoTrack: Boolean = false,
    val hasAudioTrack: Boolean = false,
    val videoMime: String? = null,
    val audioMime: String? = null,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val fps: Int = 0,
    val verifiedReopenable: Boolean = false,
    val errorMessage: String? = null,
    val warnings: List<String> = emptyList(),
    val startedAtMs: Long = 0L,
    val completedAtMs: Long = 0L,
    val estimatedRemainingMs: Long = 0L,
    val encoderName: String? = null,
    val renderBackendName: String? = null,
) {
    val progress: Float
        get() = if (frameCount <= 0) 0f else (renderedFrames.toFloat() / frameCount.toFloat()).coerceIn(0f, 1f)

    val progressPercent: Int
        get() = (progress * 100f).roundToInt().coerceIn(0, 100)

    val elapsedMs: Long
        get() {
            if (startedAtMs <= 0L) return 0L
            val end = if (completedAtMs > startedAtMs) completedAtMs else System.currentTimeMillis()
            return (end - startedAtMs).coerceAtLeast(0L)
        }
}

data class DxrVideoProject(
    val projectId: String,
    val title: String,
    val widthPx: Int,
    val heightPx: Int,
    val fps: Int,
    val composition: DxrComposition,
    val exportSettings: DxrExportSettings,
)

/**
 * Deterministic fixed-interval frame schedule used by both offline MP4 export and preview stepping.
 * Avoids cumulative floating-point drift by always multiplying integer frameIndex * 1_000_000 / fps.
 */
data class DxrRenderSequence(
    val totalDurationMs: Long,
    val fps: Int,
) {
    val safeFps: Int = fps.coerceIn(1, 120)
    val safeDurationMs: Long = totalDurationMs.coerceAtLeast(0L)
    val frameCount: Int = expectedFrameCount(safeDurationMs, safeFps)
    val frameDurationUs: Long = (1_000_000L / safeFps).coerceAtLeast(1L)

    fun frameTimestampUs(frameIndex: Int): Long {
        val idx = frameIndex.coerceIn(0, (frameCount - 1).coerceAtLeast(0)).toLong()
        return (idx * 1_000_000L) / safeFps.toLong()
    }

    fun frameTimestampMs(frameIndex: Int): Long = frameTimestampUs(frameIndex) / 1_000L

    fun frameIndexAtMs(timeMs: Long): Int {
        if (frameCount <= 1 || timeMs <= 0L) return 0
        val idx = ((timeMs.coerceAtMost(safeDurationMs) * safeFps.toLong()) / 1_000L).toInt()
        return idx.coerceIn(0, frameCount - 1)
    }

    companion object {
        fun expectedFrameCount(durationMs: Long, fps: Int): Int {
            val safeFps = fps.coerceIn(1, 120)
            val safeDur = durationMs.coerceAtLeast(0L)
            if (safeDur == 0L) return 1
            return ceil((safeDur / 1000.0) * safeFps).toInt().coerceAtLeast(1)
        }
    }
}
