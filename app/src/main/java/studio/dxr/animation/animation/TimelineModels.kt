package studio.dxr.animation.animation

import java.util.UUID
import kotlin.math.roundToInt

enum class TrackType(val displayName: String) {
    CHARACTER("Character"),
    BODY_MOVEMENT("Body Movement"),
    FACIAL_ANIMATION("Facial Animation"),
    CAMERA("Camera"),
    EFFECTS("Effects"),
    TEXT("Text"),
    AUDIO("Audio"),
}

enum class InterpolationType {
    LINEAR,
    EASE_IN_OUT,
    STEPPED,
    BEZIER,
}

data class Keyframe(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val label: String = "Key",
    val value: Float = 0f,
    val interpolation: InterpolationType = InterpolationType.LINEAR,
)

data class TimelineTrack(
    val id: String = UUID.randomUUID().toString(),
    val type: TrackType,
    val name: String = type.displayName,
    val isMuted: Boolean = false,
    val isLocked: Boolean = false,
    val keyframes: List<Keyframe> = emptyList(),
)

enum class PlaybackState {
    STOPPED,
    PLAYING,
    PAUSED,
}

enum class EditorTool(val label: String) {
    SELECT("Select"),
    MOVE("Move"),
    ROTATE("Rotate"),
    SCALE("Scale"),
    TRANSFORM("Transform"),
    RIG("Rig"),
    FACE("Face"),
    MOTION("Motion"),
    CAMERA("Camera"),
    TEXT("Text"),
}

object TimelineMath {
    fun durationToTotalFrames(durationMs: Long, fps: Int): Int {
        val safeFps = fps.coerceAtLeast(1)
        return ((durationMs.coerceAtLeast(0L) / 1000.0) * safeFps).roundToInt().coerceAtLeast(1)
    }

    fun frameToMs(frame: Int, fps: Int): Long {
        val safeFps = fps.coerceAtLeast(1)
        return ((frame.coerceAtLeast(0).toDouble() / safeFps) * 1000.0).toLong()
    }

    fun msToFrame(ms: Long, fps: Int): Int {
        val safeFps = fps.coerceAtLeast(1)
        return ((ms.coerceAtLeast(0L) / 1000.0) * safeFps).roundToInt()
    }

    fun clampFrame(frame: Int, totalFrames: Int): Int =
        frame.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))

    fun formatTimecode(frame: Int, fps: Int): String {
        val safeFps = fps.coerceAtLeast(1)
        val safeFrame = frame.coerceAtLeast(0)
        val totalSeconds = safeFrame / safeFps
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val remainderFrames = safeFrame % safeFps
        return "%02d:%02d:%02d".format(minutes, seconds, remainderFrames)
    }

    fun frameProgress(currentFrame: Int, totalFrames: Int): Float {
        if (totalFrames <= 1) return 0f
        return (currentFrame.toFloat() / (totalFrames - 1).toFloat()).coerceIn(0f, 1f)
    }
}

data class TimelineState(
    val fps: Int = 24,
    val totalFrames: Int = 240,
    val currentFrame: Int = 0,
    val playbackState: PlaybackState = PlaybackState.STOPPED,
    val zoom: Float = 1.0f, // 0.5x .. 3.0x
    val selectedTrackId: String? = null,
    val tracks: List<TimelineTrack> = defaultTracks(),
) {
    val timecode: String
        get() = TimelineMath.formatTimecode(currentFrame, fps)

    companion object {
        fun defaultTracks(): List<TimelineTrack> = TrackType.entries.map { type ->
            TimelineTrack(
                id = "track_${type.name.lowercase()}",
                type = type,
                name = type.displayName,
            )
        }
    }
}
