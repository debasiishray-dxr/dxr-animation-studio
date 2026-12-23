package studio.dxr.animation.audio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import kotlin.math.max

/**
 * Interactive, zoomable, horizontally scrollable waveform timeline rendering actual peak/RMS bars,
 * trimmed clip bounds, silence regions, onset/beat markers, and the synced red playhead.
 */
@Composable
fun AudioWaveformTimeline(
    audioScene: DxrAudioScene,
    waveformsByAssetId: Map<String, WaveformData>,
    totalDurationMs: Long,
    currentTimeMs: Long,
    zoom: Float,
    onSeekMs: (Long) -> Unit,
    onSelectClip: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeDurMs = maxOf(
        totalDurationMs,
        audioScene.clips.maxOfOrNull { it.endMs } ?: 10_000L,
        1_000L,
    )
    val dpPerSecond = (72f * zoom.coerceIn(0.4f, 4.0f))
    val totalWidthDp = ((safeDurMs / 1000f) * dpPerSecond).coerceIn(320f, 3600f).dp
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("audio_waveform_timeline"),
    ) {
        if (audioScene.clips.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No audio clips imported. Import WAV, MP3, FLAC, M4A/AAC, or OGG via SAF to see live waveforms & beats.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Surface
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(vertical = 4.dp),
        ) {
            // Time ruler + beat ticks
            val totalWidthPx = with(density) { totalWidthDp.toPx() }.coerceAtLeast(1f)
            Canvas(
                modifier = Modifier
                    .width(totalWidthDp)
                    .height(22.dp)
                    .pointerInput(safeDurMs, totalWidthPx) {
                        detectTapGestures { offset ->
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekMs((frac * safeDurMs).toLong())
                        }
                    },
            ) {
                drawRect(Color(0xFF14141D))
                val secCount = (safeDurMs / 1000L).toInt()
                for (s in 0..secCount) {
                    val x = size.width * ((s * 1000f) / safeDurMs.toFloat())
                    drawLine(
                        color = Color(0xFF4C4C63),
                        start = Offset(x, size.height * 0.45f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.5f,
                    )
                }
                // Beat markers along ruler
                for (beat in audioScene.beatMarkers) {
                    val bx = size.width * (beat.timeMs.toFloat() / safeDurMs.toFloat()).coerceIn(0f, 1f)
                    drawCircle(
                        color = if (beat.isManual) DxrWarning else DxrCyan,
                        radius = if (beat.isManual) 4.dp.toPx() else 3.dp.toPx(),
                        center = Offset(bx, size.height * 0.35f),
                    )
                }
                val px = size.width * (currentTimeMs.toFloat() / safeDurMs.toFloat()).coerceIn(0f, 1f)
                drawLine(DxrRed, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.5f)
            }

            // Clip waveform lanes
            val visibleClips = audioScene.clips
            visibleClips.forEach { clip ->
                val isSelected = clip.id == audioScene.selectedClipId
                val track = audioScene.tracks.firstOrNull { it.id == clip.trackId }
                val baseColor = track?.colorHex?.let { Color(it) }
                    ?: if (clip.role == AudioTrackRole.VOCAL) DxrMagenta else DxrCyan
                val effMuted = audioScene.masterMuted || clip.muted || track?.muted == true
                val waveColor = if (effMuted) Color(0xFF5A5A6A) else baseColor
                val waveform = waveformsByAssetId[clip.assetId]
                val analysis = audioScene.analysisByAssetId[clip.assetId]

                Box(
                    modifier = Modifier
                        .width(totalWidthDp)
                        .height(52.dp)
                        .padding(vertical = 2.dp)
                        .background(if (isSelected) baseColor.copy(alpha = 0.08f) else Color(0xFF0E0E15))
                        .pointerInput(clip.id, safeDurMs) {
                            detectTapGestures { offset ->
                                onSelectClip(clip.id)
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                onSeekMs((frac * safeDurMs).toLong())
                            }
                        },
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val midY = h / 2f

                        // Silence highlight shading
                        if (analysis != null && clip.effectiveDurationMs > 0L) {
                            for (sil in analysis.silenceRanges) {
                                val sTimeline = clip.startMs + (sil.startMs - clip.trimStartMs)
                                val eTimeline = clip.startMs + (sil.endMs - clip.trimStartMs)
                                val sx = (sTimeline.toFloat() / safeDurMs) * w
                                val ex = (eTimeline.toFloat() / safeDurMs) * w
                                if (ex > sx) {
                                    drawRect(
                                        color = Color.White.copy(alpha = 0.04f),
                                        topLeft = Offset(sx.coerceIn(0f, w), 0f),
                                        size = Size((ex - sx).coerceAtLeast(1f), h),
                                    )
                                }
                            }
                        }

                        // Clip container rectangle
                        val clipX0 = ((clip.startMs.toFloat() / safeDurMs) * w).coerceIn(0f, w)
                        val clipX1 = ((clip.endMs.toFloat() / safeDurMs) * w).coerceIn(clipX0, w)
                        val clipW = (clipX1 - clipX0).coerceAtLeast(4f)
                        drawRect(
                            color = waveColor.copy(alpha = if (isSelected) 0.16f else 0.08f),
                            topLeft = Offset(clipX0, 2f),
                            size = Size(clipW, h - 4f),
                        )

                        // Actual waveform peaks & RMS bars
                        if (waveform != null && waveform.peaks.isNotEmpty()) {
                            val stepPx = 3f
                            var x = clipX0
                            while (x < clipX1) {
                                val fracInClip = ((x - clipX0) / clipW).coerceIn(0f, 1f)
                                val timelineMs = clip.startMs + (fracInClip * clip.effectiveDurationMs).toLong()
                                val srcMs = clip.mapTimelineMsToSourceMs(timelineMs)
                                val peak = waveform.samplePeakAtMs(srcMs)
                                val rms = waveform.sampleRmsAtMs(srcMs)
                                val peakHalfH = max(1.5f, peak * (h * 0.44f))
                                val rmsHalfH = max(1f, rms * (h * 0.44f))
                                drawLine(
                                    color = waveColor.copy(alpha = 0.42f),
                                    start = Offset(x, midY - peakHalfH),
                                    end = Offset(x, midY + peakHalfH),
                                    strokeWidth = 2f,
                                )
                                drawLine(
                                    color = waveColor.copy(alpha = 0.92f),
                                    start = Offset(x, midY - rmsHalfH),
                                    end = Offset(x, midY + rmsHalfH),
                                    strokeWidth = 2f,
                                )
                                x += stepPx
                            }
                        } else {
                            // Center reference line when waveform is still decoding
                            drawLine(
                                color = waveColor.copy(alpha = 0.5f),
                                start = Offset(clipX0, midY),
                                end = Offset(clipX1, midY),
                                strokeWidth = 1.5f,
                                pathEffect = dashEffect,
                            )
                        }

                        // Beat marker vertical lines across clip
                        for (beat in audioScene.beatMarkers) {
                            val bx = (beat.timeMs.toFloat() / safeDurMs) * w
                            if (bx in 0f..w) {
                                drawLine(
                                    color = (if (beat.isManual) DxrWarning else DxrCyan).copy(alpha = 0.55f),
                                    start = Offset(bx, 0f),
                                    end = Offset(bx, h),
                                    strokeWidth = if (beat.isManual) 2f else 1f,
                                )
                            }
                        }

                        // Clip selection outline
                        if (isSelected) {
                            drawRect(
                                color = waveColor,
                                topLeft = Offset(clipX0, 1f),
                                size = Size(clipW, h - 2f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f),
                            )
                        }

                        // Playhead
                        val px = (currentTimeMs.toFloat() / safeDurMs).coerceIn(0f, 1f) * w
                        drawLine(DxrRed, Offset(px, 0f), Offset(px, h), strokeWidth = 2.5f)
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${clip.role.label}: ${clip.displayName.take(22)}" + if (effMuted) " (M)" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrInkPrimary.copy(alpha = 0.88f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
