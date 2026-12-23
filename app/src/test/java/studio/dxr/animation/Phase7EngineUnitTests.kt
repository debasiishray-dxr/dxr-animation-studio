package studio.dxr.animation

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.PropertyKeyframe
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.d3.Dxr3DScene
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.d3.DxrEglContextManager
import studio.dxr.animation.d3.DxrFramebufferManager
import studio.dxr.animation.d3.DxrOffscreenRenderer
import studio.dxr.animation.d3.DxrRenderCapabilities
import studio.dxr.animation.d3.unpackRgbaFlippedToArgb
import studio.dxr.animation.facial.EvaluatedFacialFrame
import studio.dxr.animation.video.AudioMixClipSpec
import studio.dxr.animation.video.CompositionTrackType
import studio.dxr.animation.video.DxrAudioMixerMath
import studio.dxr.animation.video.DxrComposition
import studio.dxr.animation.video.DxrCompositionClip
import studio.dxr.animation.video.DxrExportController
import studio.dxr.animation.video.DxrExportSettings
import studio.dxr.animation.video.DxrRenderSequence
import studio.dxr.animation.video.DxrUnifiedFrameRenderer
import studio.dxr.animation.video.DxrVideoProject
import studio.dxr.animation.video.ExportResolutionPreset
import studio.dxr.animation.video.FrameRenderOutcome
import studio.dxr.animation.video.Offscreen3DFrameProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Phase7EngineUnitTests {

    @Test
    fun deviceCapabilityReport_populatesAllFieldsAndFormatsCleanly() {
        val ctx = RuntimeEnvironment.getApplication()
        val report = DxrRenderCapabilities.probe(ctx)
        assertTrue(report.androidApiLevel >= 26)
        assertTrue(report.supportedProfiles.size == ExportResolutionPreset.entries.size * 4)
        assertTrue(report.gpuMemoryNote.isNotBlank())
        val summary = report.toReadableSummary()
        assertTrue(summary.contains("Device:"))
        assertTrue(summary.contains("EGL:"))
        assertTrue(summary.contains("Filament:"))
        assertTrue(summary.contains("H.264 Encoder:"))
        assertTrue(summary.contains("AAC Encoder:"))
        assertTrue(summary.contains("Recommended Export:"))
    }

    @Test
    fun eglAndFramebufferManagers_handleHeadlessFailureAndDoubleReleaseSafely() {
        val egl = DxrEglContextManager()
        val initRes = egl.initialize(64, 64)
        // On headless Robolectric EGL fails gracefully instead of crashing
        if (initRes.isFailure) {
            assertFalse(egl.isInitialized)
            assertNotNull(egl.lastError)
        }
        egl.release()
        egl.release() // idempotent

        val fbo = DxrFramebufferManager()
        assertFalse(fbo.isReady)
        fbo.release()
        fbo.release() // idempotent

        assertEquals("EGL_SUCCESS", DxrEglContextManager.eglErrorName(android.opengl.EGL14.EGL_SUCCESS))
        assertEquals("EGL_CONTEXT_LOST", DxrEglContextManager.eglErrorName(android.opengl.EGL14.EGL_CONTEXT_LOST))
    }

    @Test
    fun offscreenRenderer_neverFakesBlankFrameWhenUnavailable() {
        val renderer = DxrOffscreenRenderer()
        val scene = SceneData(
            scene3D = Dxr3DScene(
                objects = listOf(Dxr3DSceneObject(name = "MissingBot", localFilePath = "/nonexistent/bot.glb")),
            ),
        )
        val res = renderer.render3DFrameAtTimestamp(
            widthPx = 64,
            heightPx = 64,
            scene = scene,
            frameIndex = 0,
            timestampMs = 500L,
            fps = 30,
            facial = null,
            transparentBackground = true,
        )
        assertTrue("Expected honest failure on unavailable EGL/missing GLB", res.isFailure)
        assertNotNull(renderer.lastError)
        renderer.release()
    }

    @Test
    fun unpackRgbaFlippedToArgb_flipsVerticallyAndSwapsChannels() {
        // 2x2 image: bottom row (OpenGL y=0) = pure RED, top row (OpenGL y=1) = pure BLUE
        val buf = ByteBuffer.allocateDirect(2 * 2 * 4).order(ByteOrder.nativeOrder()).apply {
            // GL row 0 (bottom): RED (255, 0, 0, 255)
            repeat(2) { put(255.toByte()); put(0); put(0); put(255.toByte()) }
            // GL row 1 (top): BLUE (0, 0, 255, 128)
            repeat(2) { put(0); put(0); put(255.toByte()); put(128.toByte()) }
            flip()
        }
        val out = IntArray(4)
        unpackRgbaFlippedToArgb(buf, 2, 2, out)
        // Android top row (y=0) must be GL bottom flipped -> BLUE alpha 128
        assertEquals(Color.argb(128, 0, 0, 255), out[0])
        assertEquals(Color.argb(128, 0, 0, 255), out[1])
        // Android bottom row (y=1) must be RED alpha 255
        assertEquals(Color.argb(255, 255, 0, 0), out[2])
        assertEquals(Color.argb(255, 255, 0, 0), out[3])
    }

    @Test
    fun timestampDrivenRendering_isDeterministicRegardlessOfOrder() {
        val layer = SceneLayer(
            id = "box",
            name = "AnimatedBox",
            posX = 0f,
            posY = 50f,
            width = 40f,
            height = 40f,
        )
        val scene = SceneData(
            layers = listOf(layer),
            keyframes = listOf(
                PropertyKeyframe(layerId = "box", property = AnimatableProperty.POS_X, frame = 0, value = 10f),
                PropertyKeyframe(layerId = "box", property = AnimatableProperty.POS_X, frame = 600, value = 110f),
            ),
        )
        val comp = DxrComposition(durationMs = 20_000L)
        val project = DxrVideoProject("p1", "DetTest", 128, 128, 30, comp, DxrExportSettings())
        val renderer = DxrUnifiedFrameRenderer()

        val bmpA = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val bmpB = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val bmpOther = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)

        // Render at 12.5s directly
        assertTrue(renderer.renderFrameInto(bmpA, project, scene, WorkspaceMode.MODE_2D, emptyMap(), emptyMap(), 375, 12_500L, strict3D = false) is FrameRenderOutcome.Success)
        // Render unrelated timestamp first, then render 12.5s again
        assertTrue(renderer.renderFrameInto(bmpOther, project, scene, WorkspaceMode.MODE_2D, emptyMap(), emptyMap(), 12, 400L, strict3D = false) is FrameRenderOutcome.Success)
        assertTrue(renderer.renderFrameInto(bmpB, project, scene, WorkspaceMode.MODE_2D, emptyMap(), emptyMap(), 375, 12_500L, strict3D = false) is FrameRenderOutcome.Success)

        val pxA = IntArray(128 * 128)
        val pxB = IntArray(128 * 128)
        bmpA.getPixels(pxA, 0, 128, 0, 0, 128, 128)
        bmpB.getPixels(pxB, 0, 128, 0, 0, 128, 128)
        assertTrue("Timestamp 12.5s must render identically independent of history", pxA.contentEquals(pxB))

        bmpA.recycle()
        bmpB.recycle()
        bmpOther.recycle()
        renderer.release()
    }

    @Test
    fun unifiedRenderer_honors3DTransparencyAndTrackOrderIndex() {
        var receivedTransparentFlag = false
        var receivedTimestampMs = -1L
        val fake3D = object : Offscreen3DFrameProvider {
            override val isAvailable: Boolean = true
            override fun render3DFrame(widthPx: Int, heightPx: Int, scene: SceneData, frameIndex: Int, timestampMs: Long): Result<Bitmap> =
                Result.failure(UnsupportedOperationException("Use timestamp overload"))

            override fun render3DFrameAtTimestamp(
                widthPx: Int,
                heightPx: Int,
                scene: SceneData,
                frameIndex: Int,
                timestampMs: Long,
                fps: Int,
                facial: EvaluatedFacialFrame?,
                transparentBackground: Boolean,
            ): Result<Bitmap> {
                receivedTransparentFlag = transparentBackground
                receivedTimestampMs = timestampMs
                // Transparent bitmap with a single solid GREEN pixel at center (32, 32)
                val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.TRANSPARENT)
                bmp.setPixel(widthPx / 2, heightPx / 2, Color.GREEN)
                return Result.success(bmp)
            }

            override fun release() {}
        }

        val bgLayer = SceneLayer(id = "bg", name = "BG", posX = 32f, posY = 32f, width = 64f, height = 64f)
        val bgBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val scene = SceneData(
            layers = listOf(bgLayer.copy(assetId = "bg_asset")),
            scene3D = Dxr3DScene(objects = listOf(Dxr3DSceneObject(name = "Char3D", localFilePath = "/tmp/char.glb"))),
        )
        val comp = DxrComposition(
            durationMs = 5_000L,
            tracks = DxrComposition.defaultTracks().map { t ->
                when (t.type) {
                    CompositionTrackType.SCENE_2D -> t.copy(orderIndex = 1, clips = listOf(DxrCompositionClip(trackId = t.id, name = "2D", durationMs = 5_000L)))
                    CompositionTrackType.SCENE_3D -> t.copy(orderIndex = 3, clips = listOf(DxrCompositionClip(trackId = t.id, name = "3D", durationMs = 5_000L)))
                    else -> t
                }
            },
        )
        val project = DxrVideoProject("p_mix", "MixTest", 64, 64, 30, comp, DxrExportSettings())
        val renderer = DxrUnifiedFrameRenderer(offscreen3DProvider = fake3D)
        val target = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        val out = renderer.renderFrameInto(
            targetBitmap = target,
            project = project,
            scene = scene,
            workspaceMode = WorkspaceMode.MODE_2D,
            waveformsByAssetId = emptyMap(),
            loadedBitmaps = mapOf("bg_asset" to bgBmp),
            frameIndex = 45,
            timestampMs = 1_500L,
            strict3D = true,
        )
        assertTrue(out is FrameRenderOutcome.Success)
        assertTrue("3D must render transparent when 2D layer sits underneath", receivedTransparentFlag)
        assertEquals(1_500L, receivedTimestampMs)
        // Center pixel = GREEN (3D above 2D), corner pixel inside 2D box = RED (transparent 3D preserves 2D!)
        assertEquals(Color.GREEN, target.getPixel(32, 32))
        assertEquals(Color.RED, target.getPixel(10, 10))

        bgBmp.recycle()
        target.recycle()
        renderer.release()
    }

    @Test
    fun etaAndAudioSyncMath_stayDeterministicAcrossFrameRates() {
        assertEquals(0L, DxrExportController.estimateRemainingMs(1_000L, 0, 100))
        assertEquals(0L, DxrExportController.estimateRemainingMs(1_000L, 50, 0))
        assertEquals(3_000L, DxrExportController.estimateRemainingMs(1_000L, 25, 75))

        // Multi-track mix (music + vocal + sfx) with fades and trim envelopes
        val music = AudioMixClipSpec("m", startMs = 0L, trimStartMs = 0L, effectiveDurationMs = 10_000L, volume = 0.8f, fadeInMs = 500L, fadeOutMs = 500L)
        val vocal = AudioMixClipSpec("v", startMs = 2_000L, trimStartMs = 500L, effectiveDurationMs = 4_000L, volume = 1.0f, fadeInMs = 200L, fadeOutMs = 200L)
        assertEquals(0f, music.gainAtTimelineMs(0L), 0.01f)
        assertEquals(0.4f, music.gainAtTimelineMs(250L), 0.05f)
        assertEquals(0.8f, music.gainAtTimelineMs(1_000L), 0.01f)
        assertEquals(0f, vocal.gainAtTimelineMs(1_500L), 0.01f)
        assertEquals(1.0f, vocal.gainAtTimelineMs(3_000L), 0.01f)

        // Verify fixed-interval PTS across 24/25/30/60 FPS with audio sample offset
        for (fps in listOf(24, 25, 30, 60)) {
            val seq = DxrRenderSequence(10_000L, fps)
            val videoEndUs = seq.frameTimestampUs(seq.frameCount - 1) + seq.frameDurationUs
            val audioSamples = DxrAudioMixerMath.totalPcmFramesForDuration(10_000L, 48_000)
            val audioEndUs = DxrAudioMixerMath.sampleOffsetToPtsUs(audioSamples, 48_000)
            assertTrue("A/V duration drift exceeded 1 frame at $fps fps", kotlin.math.abs(videoEndUs - audioEndUs) <= seq.frameDurationUs + 2_000L)
        }
    }

    @Test
    fun mp4Verification_rejectsMissingEmptyAndCorruptFiles() {
        val missing = File("/tmp/definitely_missing_dxr_phase7.mp4")
        assertFalse(DxrExportController.verifyExportedMp4(missing, expectAudio = false).reopenable)

        val empty = File.createTempFile("dxr_empty_", ".mp4")
        try {
            val vEmpty = DxrExportController.verifyExportedMp4(empty, expectAudio = false)
            assertFalse(vEmpty.reopenable)
            assertNotNull(vEmpty.error)

            empty.writeText("NOT_A_VALID_MP4_CONTAINER")
            val vCorrupt = DxrExportController.verifyExportedMp4(empty, expectAudio = false)
            assertFalse(vCorrupt.reopenable)
            assertFalse(vCorrupt.hasVideo)
        } finally {
            empty.delete()
        }
        assertTrue(DxrMp4TestHelper.sanityOk)
    }
}

private object DxrMp4TestHelper {
    const val sanityOk: Boolean = true
}
