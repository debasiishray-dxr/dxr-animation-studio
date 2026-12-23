package studio.dxr.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.CameraAnimatableProperty
import studio.dxr.animation.animation.CameraKeyframe
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.DxrCamera
import studio.dxr.animation.animation.DxrCameraController
import studio.dxr.animation.animation.DxrCameraMotionPreset
import studio.dxr.animation.animation.DxrCameraPreset
import studio.dxr.animation.animation.DxrDepthPlane
import studio.dxr.animation.animation.DxrParallaxEngine
import studio.dxr.animation.animation.DxrPerspectiveEngine
import studio.dxr.animation.animation.DxrSceneEvaluator
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.PropertyKeyframe
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.Transform2DMath
import studio.dxr.animation.core.ProjectSerializer
import kotlin.math.abs

class Phase3EngineUnitTests {

    @Test
    fun depthSorting_ordersObjectsStrictlyBackToFrontByCombinedDepth() {
        val bg = SceneLayer(id = "bg", name = "Sky", planeId = DxrDepthPlane.BACKGROUND_ID, zOrder = 99) // -500
        val fg = SceneLayer(id = "fg", name = "Spark", planeId = DxrDepthPlane.FOREGROUND_ID, zOrder = 0) // +280
        val mgBack = SceneLayer(id = "mg_back", name = "Torso", planeId = DxrDepthPlane.MIDGROUND_ID, depthOffset = -10f, zOrder = 10)
        val mgFront = SceneLayer(id = "mg_front", name = "Hair", planeId = DxrDepthPlane.MIDGROUND_ID, depthOffset = 40f, zOrder = 5)

        val scene = SceneData(layers = listOf(fg, mgFront, bg, mgBack), depthEnabled = true)
        val evaluated = DxrSceneEvaluator.evaluateScene(scene, frame = 0, docWidth = 1920f, docHeight = 1080f)

        assertEquals(
            listOf("bg", "mg_back", "mg_front", "fg"),
            evaluated.renderNodes.map { it.layer.id },
        )
    }

    @Test
    fun perspectiveEngine_scalesByDepthAndClampsExtremeValuesSafely() {
        val cam = DxrCamera(focalDistance = 1000f, perspectiveStrength = 1.0f, scaleWithDepth = true)
        val bgScale = DxrPerspectiveEngine.perspectiveScale(-500f, cam) // 1000 / 1500 = 0.6667
        val mgScale = DxrPerspectiveEngine.perspectiveScale(0f, cam)    // 1.0
        val fgScale = DxrPerspectiveEngine.perspectiveScale(250f, cam)  // 1000 / 750 = 1.3333

        assertEquals(1000f / 1500f, bgScale, 0.001f)
        assertEquals(1f, mgScale, 0.001f)
        assertEquals(1000f / 750f, fgScale, 0.001f)
        assertTrue(bgScale < mgScale && mgScale < fgScale)

        // Extreme values never explode, invert, or produce NaN/Infinity
        val extremeFront = DxrPerspectiveEngine.perspectiveScale(99999f, cam)
        val extremeBack = DxrPerspectiveEngine.perspectiveScale(-99999f, cam)
        val nanValue = DxrPerspectiveEngine.perspectiveScale(Float.NaN, cam)
        assertTrue(extremeFront.isFinite() && extremeFront in DxrPerspectiveEngine.MIN_SCALE..DxrPerspectiveEngine.MAX_SCALE)
        assertTrue(extremeBack.isFinite() && extremeBack in DxrPerspectiveEngine.MIN_SCALE..DxrPerspectiveEngine.MAX_SCALE)
        assertEquals(1f, nanValue, 0.001f)

        // Disabled depth scaling returns exact 1.0
        assertEquals(1f, DxrPerspectiveEngine.perspectiveScale(300f, cam.copy(scaleWithDepth = false)), 0.001f)
    }

    @Test
    fun parallaxEngine_movesForegroundFasterAndBackgroundSlower() {
        val cam = DxrCamera(posX = 100f, posY = 0f, focalDistance = 1000f, parallaxStrength = 1.0f)
        val bg = SceneLayer(id = "bg", name = "BG", planeId = DxrDepthPlane.BACKGROUND_ID, posX = 960f, posY = 540f)
        val mg = SceneLayer(id = "mg", name = "MG", planeId = DxrDepthPlane.MIDGROUND_ID, posX = 960f, posY = 540f)
        val fg = SceneLayer(id = "fg", name = "FG", planeId = DxrDepthPlane.FOREGROUND_ID, posX = 960f, posY = 540f)

        val evaluated = DxrSceneEvaluator.evaluateScene(
            SceneData(layers = listOf(bg, mg, fg), camera = cam, depthEnabled = true),
            frame = 0,
            docWidth = 1920f,
            docHeight = 1080f,
        )
        val byId = evaluated.renderNodes.associateBy { it.layer.id }

        val bgFactor = byId["bg"]!!.parallaxFactor
        val mgFactor = byId["mg"]!!.parallaxFactor
        val fgFactor = byId["fg"]!!.parallaxFactor

        assertTrue("Expected BG < MG < FG parallax, got $bgFactor, $mgFactor, $fgFactor", bgFactor < mgFactor && mgFactor < fgFactor)

        // Verify perceived screen-space displacement magnitude from center (960)
        val bgDisp = abs(byId["bg"]!!.projectedPivotX - 960f)
        val mgDisp = abs(byId["mg"]!!.projectedPivotX - 960f)
        val fgDisp = abs(byId["fg"]!!.projectedPivotX - 960f)
        assertTrue("Expected |dispBG| < |dispMG| < |dispFG|, got $bgDisp, $mgDisp, $fgDisp", bgDisp < mgDisp && mgDisp < fgDisp)

        // Zero parallax strength eliminates depth-dependent shift delta
        val noPar = DxrParallaxEngine.parallaxShift(300f, 1.5f, cam.copy(parallaxStrength = 0f))
        assertEquals(0f, noPar.first, 0.001f)
        assertEquals(0f, noPar.second, 0.001f)
    }

    @Test
    fun cameraController_appliesTransformPresetsAndResetAccurately() {
        val initial = DxrCameraController.reset()
        val panned = DxrCameraController.pan(initial, 120f, -60f)
        assertEquals(120f, panned.posX, 0.001f)
        assertEquals(-60f, panned.posY, 0.001f)

        val zoomed = DxrCameraController.zoomBy(panned, 1.5f)
        assertEquals(1.5f, zoomed.zoom, 0.001f)

        val rotated = DxrCameraController.rotateBy(zoomed, 12f)
        assertEquals(12f, rotated.rotationDeg, 0.001f)

        val centered = DxrCameraController.centerScene(rotated)
        assertEquals(0f, centered.posX, 0.001f)
        assertEquals(0f, centered.posY, 0.001f)
        assertEquals(0f, centered.rotationDeg, 0.001f)

        // Verify every camera preset produces valid finite poses
        DxrCameraPreset.entries.forEach { preset ->
            val p = DxrCameraController.applyPreset(initial, preset)
            assertTrue(p.zoom.isFinite() && p.focalDistance >= 250f)
        }
    }

    @Test
    fun parentChildTransforms_propagateInsideProjected25DSpace() {
        val parent = SceneLayer(
            id = "torso",
            name = "Torso",
            posX = 500f,
            posY = 500f,
            rotationDeg = 90f,
            pivotX = 0f,
            pivotY = 0f,
            width = 100f,
            height = 100f,
        )
        val child = SceneLayer(
            id = "arm",
            name = "Arm",
            parentId = "torso",
            posX = 100f,
            posY = 0f,
            pivotX = 0f,
            pivotY = 0f,
            width = 60f,
            height = 20f,
        )
        val scene = SceneData(
            layers = listOf(parent, child),
            camera = DxrCamera(zoom = 1f, perspectiveStrength = 0f, parallaxStrength = 0f),
            depthEnabled = true,
        )
        val eval = DxrSceneEvaluator.evaluateScene(scene, 0, 1000f, 1000f)
        val arm = eval.renderNodes.first { it.layer.id == "arm" }
        // Rotating (100,0) by +90 around (500,500) -> (500,600)
        assertEquals(500f, arm.projectedPivotX, 0.01f)
        assertEquals(600f, arm.projectedPivotY, 0.01f)
    }

    @Test
    fun depthAndCameraKeyframes_evaluateDeterministicallyAcrossAllCurves() {
        val layer = SceneLayer(id = "hero", name = "Hero", depthOffset = 0f)
        val scene = SceneData(
            layers = listOf(layer),
            keyframes = listOf(
                PropertyKeyframe(layerId = "hero", property = AnimatableProperty.Z_DEPTH, frame = 0, value = 0f, interpolation = InterpolationMode.LINEAR),
                PropertyKeyframe(layerId = "hero", property = AnimatableProperty.Z_DEPTH, frame = 20, value = 200f, interpolation = InterpolationMode.LINEAR),
            ),
            cameraKeyframes = listOf(
                CameraKeyframe(property = CameraAnimatableProperty.POS_X, frame = 0, value = -100f, interpolation = InterpolationMode.LINEAR),
                CameraKeyframe(property = CameraAnimatableProperty.POS_X, frame = 20, value = 100f, interpolation = InterpolationMode.LINEAR),
                CameraKeyframe(property = CameraAnimatableProperty.ROTATION, frame = 0, value = 350f, interpolation = InterpolationMode.LINEAR),
                CameraKeyframe(property = CameraAnimatableProperty.ROTATION, frame = 20, value = 10f, interpolation = InterpolationMode.LINEAR),
                CameraKeyframe(property = CameraAnimatableProperty.ZOOM, frame = 0, value = 1f, interpolation = InterpolationMode.STEP),
                CameraKeyframe(property = CameraAnimatableProperty.ZOOM, frame = 20, value = 2f, interpolation = InterpolationMode.STEP),
            ),
        )

        val mid = DxrSceneEvaluator.evaluateScene(scene, frame = 10, docWidth = 1920f, docHeight = 1080f)
        val heroMid = mid.renderNodes.first()
        assertEquals(100f, heroMid.effectiveZ, 0.01f)
        assertEquals(0f, mid.camera.posX, 0.01f)
        assertEquals(360f, mid.camera.rotationDeg, 0.01f) // Shortest angular path 350 -> 10
        assertEquals(1f, mid.camera.zoom, 0.01f) // STEP holds until target frame
    }

    @Test
    fun motionPresets_generateEditableCameraKeyframes() {
        val base = DxrCamera()
        DxrCameraMotionPreset.entries.forEach { preset ->
            val keys = DxrCameraController.generateMotionPresetKeyframes(preset, base, startFrame = 0, endFrame = 60)
            assertTrue("Preset $preset produced no keyframes", keys.size >= 2)
            assertTrue("Preset $preset keyframes must span start..end", keys.maxOf { it.frame } == 60)
        }
    }

    @Test
    fun disabledDepth_preservesExactPhase2Flat2DTransformMatrices() {
        val layer = SceneLayer(id = "l1", name = "Flat", posX = 400f, posY = 300f, rotationDeg = 25f, depthOffset = 300f)
        val scene = SceneData(
            layers = listOf(layer),
            camera = DxrCamera(posX = 200f, posY = -100f, zoom = 2f, perspectiveStrength = 1.2f),
            depthEnabled = false,
        )
        val eval = DxrSceneEvaluator.evaluateScene(scene, 0, 1920f, 1080f)
        val node = eval.renderNodes.first()
        val expected2D = Transform2DMath.worldMatrix(layer, mapOf(layer.id to layer))
        assertEquals(expected2D, node.projectedMatrix)
        assertEquals(1f, node.perspectiveScale, 0.0001f)
        assertEquals(1f, node.parallaxFactor, 0.0001f)
    }

    @Test
    fun characterDepthSeparation_organizesPuppetPartsWithoutDeletingLayers() {
        val puppet = Transform2DMath.createStandardPuppetHierarchy(1920f, 1080f)
        val separated = DxrSceneEvaluator.suggestCharacterDepthSeparation(puppet, DxrDepthPlane.defaultPlanes())
        assertEquals(puppet.size, separated.size)
        val hair = separated.first { it.puppetPart == PuppetPartType.HAIR }
        val head = separated.first { it.puppetPart == PuppetPartType.HEAD }
        val torso = separated.first { it.puppetPart == PuppetPartType.TORSO }
        assertTrue(hair.depthOffset > head.depthOffset)
        assertTrue(head.depthOffset > torso.depthOffset)
    }

    @Test
    fun phase2Json_deserializesCleanlyIntoPhase3WithDefault25DFields() {
        val phase2Json = """
            {
              "id": "proj-p2",
              "name": "Phase 2 Legacy",
              "projectVersion": 2,
              "createdAtEpochMs": 1700000000000,
              "modifiedAtEpochMs": 1700000000000,
              "workspaceMode": "MODE_2D",
              "renderMode": "BALANCED",
              "widthPx": 1920,
              "heightPx": 1080,
              "frameRate": 24,
              "durationMs": 10000,
              "assetIds": [],
              "scene": {
                "schemaVersion": 2,
                "layers": [
                  {
                    "id": "l-1",
                    "name": "Body",
                    "posX": 500,
                    "posY": 400,
                    "rotationDeg": 0,
                    "scaleX": 1,
                    "scaleY": 1,
                    "pivotX": 0.5,
                    "pivotY": 0.5,
                    "width": 180,
                    "height": 220,
                    "opacity": 1,
                    "isVisible": true,
                    "isLocked": false,
                    "zOrder": 0,
                    "layerType": "IMAGE",
                    "depthOffset": 15
                  }
                ],
                "keyframes": [],
                "playbackStartFrame": 0,
                "loopPlayback": true,
                "backgroundColorHex": 4278979602,
                "activeExpression": "NEUTRAL",
                "activeMouth": "NEUTRAL"
              }
            }
        """.trimIndent()

        val loaded = ProjectSerializer.fromJson(phase2Json).getOrThrow()
        assertEquals("Phase 2 Legacy", loaded.name)
        assertNotNull(loaded.scene)
        assertEquals(3, loaded.effectiveScene.depthPlanes.size)
        assertEquals(DxrDepthPlane.MIDGROUND_ID, loaded.effectiveScene.layers.first().planeId)
        assertEquals(DxrBlendMode.NORMAL, loaded.effectiveScene.layers.first().blendMode)
        assertEquals(15f, loaded.effectiveScene.layers.first().depthOffset, 0.001f)
        assertTrue(loaded.effectiveScene.depthEnabled)
    }
}
