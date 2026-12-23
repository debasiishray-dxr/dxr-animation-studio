package studio.dxr.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMath
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.LayerType
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.PropertyKeyframe
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.Transform2DMath
import studio.dxr.animation.core.CommandHistory
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.ImageFormatValidator
import studio.dxr.animation.core.ProjectSerializer
import studio.dxr.animation.core.WorkspaceMode

class Phase2EngineUnitTests {

    // --- Image format validation ---
    @Test
    fun imageFormatValidator_detectsPngJpegWebpAndRejectsGarbage() {
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val jpgHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val webpHeader = "RIFF1234WEBP".toByteArray()
        val invalidHeader = "NOTANIMAGE12".toByteArray()

        assertEquals("image/png", ImageFormatValidator.detectFormatFromHeader(pngHeader))
        assertEquals("image/jpeg", ImageFormatValidator.detectFormatFromHeader(jpgHeader))
        assertEquals("image/webp", ImageFormatValidator.detectFormatFromHeader(webpHeader))
        assertNull(ImageFormatValidator.detectFormatFromHeader(invalidHeader))

        assertTrue(ImageFormatValidator.isSupportedImage("image/png", "head.png"))
        assertTrue(ImageFormatValidator.isSupportedImage("image/jpeg", "body.jpg"))
        assertTrue(ImageFormatValidator.isSupportedImage(null, "hand.webp"))
        assertFalse(ImageFormatValidator.isSupportedImage("application/pdf", "doc.pdf"))
        assertEquals(2, ImageFormatValidator.calculateSampleSize(3200, 1800, 1600))
        assertEquals(1, ImageFormatValidator.calculateSampleSize(1280, 720, 1600))
    }

    // --- Layer hierarchy & transform math ---
    @Test
    fun transformMath_rotatesAroundPivotAndPropagatesParentToChild() {
        val upperArm = SceneLayer(
            id = "upper",
            name = "Upper Arm",
            posX = 100f,
            posY = 100f,
            rotationDeg = 90f,
            pivotX = 0f,
            pivotY = 0f,
            width = 100f,
            height = 20f,
        )
        val lowerArm = SceneLayer(
            id = "lower",
            name = "Lower Arm",
            parentId = "upper",
            posX = 100f, // Tip of upper arm in upper's local space
            posY = 0f,
            pivotX = 0f,
            pivotY = 0f,
            width = 80f,
            height = 20f,
        )
        val byId = listOf(upperArm, lowerArm).associateBy { it.id }
        val (wx, wy) = Transform2DMath.worldPivot(lowerArm, byId)

        // Rotating (100, 0) by +90 deg around (100, 100) puts child pivot at (100, 200)
        assertEquals(100f, wx, 0.01f)
        assertEquals(200f, wy, 0.01f)
    }

    @Test
    fun transformMath_hitTestRespectsTransformedBounds() {
        val layer = SceneLayer(
            id = "l1",
            name = "Head",
            posX = 500f,
            posY = 300f,
            width = 100f,
            height = 100f,
            pivotX = 0.5f,
            pivotY = 0.5f,
        )
        val byId = mapOf(layer.id to layer)
        assertTrue(Transform2DMath.hitTestLayer(layer, 500f, 300f, byId))
        assertTrue(Transform2DMath.hitTestLayer(layer, 540f, 340f, byId))
        assertFalse(Transform2DMath.hitTestLayer(layer, 700f, 300f, byId))
    }

    @Test
    fun hierarchy_preventsCircularParentChildRelationships() {
        val root = SceneLayer(id = "a", name = "Root")
        val child = SceneLayer(id = "b", name = "Child", parentId = "a")
        val grandchild = SceneLayer(id = "c", name = "Grandchild", parentId = "b")
        val layers = listOf(root, child, grandchild)

        assertTrue(Transform2DMath.wouldCreateCycle(layers, "a", "a"))
        assertTrue(Transform2DMath.wouldCreateCycle(layers, "a", "c"))
        assertFalse(Transform2DMath.wouldCreateCycle(layers, "c", "a"))
        assertFalse(Transform2DMath.wouldCreateCycle(layers, "c", null))
    }

    @Test
    fun puppetTemplate_createsFullEditableHierarchyWithoutCycles() {
        val puppet = Transform2DMath.createStandardPuppetHierarchy(1920f, 1080f)
        assertTrue(puppet.size >= 20)
        assertTrue(puppet.any { it.puppetPart == PuppetPartType.HEAD })
        assertTrue(puppet.any { it.puppetPart == PuppetPartType.LEFT_HAND })
        assertTrue(puppet.any { it.puppetPart == PuppetPartType.RIGHT_FOOT })
        assertTrue(puppet.any { it.puppetPart == PuppetPartType.MOUTH })
        val ids = puppet.map { it.id }.toSet()
        puppet.forEach { layer ->
            layer.parentId?.let { pid -> assertTrue("Missing parent $pid", pid in ids) }
        }
    }

    // --- Interpolation & Keyframe evaluation ---
    @Test
    fun interpolationMath_evaluatesStepLinearAndEasingCurves() {
        assertEquals(0f, InterpolationMath.interpolateScalar(0f, 100f, 0.5f, InterpolationMode.STEP), 0.001f)
        assertEquals(100f, InterpolationMath.interpolateScalar(0f, 100f, 1.0f, InterpolationMode.STEP), 0.001f)
        assertEquals(50f, InterpolationMath.interpolateScalar(0f, 100f, 0.5f, InterpolationMode.LINEAR), 0.001f)
        assertEquals(25f, InterpolationMath.interpolateScalar(0f, 100f, 0.5f, InterpolationMode.EASE_IN), 0.001f)
        assertEquals(75f, InterpolationMath.interpolateScalar(0f, 100f, 0.5f, InterpolationMode.EASE_OUT), 0.001f)
        assertEquals(50f, InterpolationMath.interpolateScalar(0f, 100f, 0.5f, InterpolationMode.EASE_IN_OUT), 0.001f)
    }

    @Test
    fun rotationInterpolation_takesShortestAngularPath() {
        assertEquals(20f, InterpolationMath.shortestAngleDelta(350f, 10f), 0.001f)
        assertEquals(-20f, InterpolationMath.shortestAngleDelta(10f, 350f), 0.001f)
        assertEquals(360f, InterpolationMath.interpolateAngle(350f, 10f, 0.5f, InterpolationMode.LINEAR), 0.001f)
    }

    @Test
    fun keyframeEvaluator_handlesBoundariesDuplicatesAndNegativeValues() {
        val layer = SceneLayer(id = "arm", name = "Arm", posX = 0f, rotationDeg = 0f)
        val keys = listOf(
            PropertyKeyframe(layerId = "arm", property = AnimatableProperty.POS_X, frame = 10, value = -50f),
            PropertyKeyframe(layerId = "arm", property = AnimatableProperty.POS_X, frame = 10, value = -20f), // duplicate frame -> last wins
            PropertyKeyframe(layerId = "arm", property = AnimatableProperty.POS_X, frame = 20, value = 80f),
        )
        assertEquals(-20f, InterpolationMath.evaluateLayerAtFrame(layer, keys, 0).posX, 0.001f)
        assertEquals(-20f, InterpolationMath.evaluateLayerAtFrame(layer, keys, 10).posX, 0.001f)
        assertEquals(30f, InterpolationMath.evaluateLayerAtFrame(layer, keys, 15).posX, 0.001f)
        assertEquals(80f, InterpolationMath.evaluateLayerAtFrame(layer, keys, 99).posX, 0.001f)
    }

    // --- Undo / Redo Command History ---
    @Test
    fun commandHistory_supportsUndoRedoWithoutMutatingSnapshots() {
        val history = CommandHistory(maxEntries = 10)
        val s0 = SceneData(layers = emptyList())
        val s1 = SceneData(layers = listOf(SceneLayer(id = "1", name = "Layer 1")))
        val s2 = SceneData(layers = s1.layers + SceneLayer(id = "2", name = "Layer 2"))

        history.record("Add L1", s0, s1)
        history.record("Add L2", s1, s2)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        val undone1 = history.undo()
        assertEquals(1, undone1?.layers?.size)
        assertTrue(history.canRedo)

        val undone2 = history.undo()
        assertEquals(0, undone2?.layers?.size)

        val redone = history.redo()
        assertEquals(1, redone?.layers?.size)
    }

    // --- Project v2 Serialization & Phase 1 Backward Compatibility ---
    @Test
    fun projectSerializer_roundTripsV2SceneAndLoadsLegacyPhase1Json() {
        val scene = SceneData(
            schemaVersion = 2,
            layers = listOf(
                SceneLayer(
                    id = "head",
                    name = "Head",
                    assetId = "asset_1",
                    layerType = LayerType.PUPPET_PART,
                    puppetPart = PuppetPartType.HEAD,
                    rotationDeg = 15f,
                    pivotX = 0.5f,
                    pivotY = 0.9f,
                ),
            ),
            keyframes = listOf(
                PropertyKeyframe(
                    layerId = "head",
                    property = AnimatableProperty.ROTATION,
                    frame = 12,
                    value = 45f,
                    interpolation = InterpolationMode.EASE_IN_OUT,
                ),
            ),
            playbackStartFrame = 0,
            playbackEndFrame = 120,
            loopPlayback = true,
            activeExpression = FacialExpressionState.HAPPY,
            activeMouth = MouthState.SMILE,
        )
        val projectV2 = DxrProject(
            id = "p2-test",
            name = "Puppet Scene",
            workspaceMode = WorkspaceMode.MODE_2D,
            assetIds = listOf("asset_1"),
            scene = scene,
        )

        val v2Json = ProjectSerializer.toJson(projectV2)
        val decodedV2 = ProjectSerializer.fromJson(v2Json).getOrThrow()
        assertEquals(projectV2, decodedV2)
        assertEquals(1, decodedV2.effectiveScene.layers.size)
        assertEquals(1, decodedV2.effectiveScene.keyframes.size)
        assertEquals(FacialExpressionState.HAPPY, decodedV2.effectiveScene.activeExpression)

        // Legacy Phase 1 JSON without "scene" field must deserialize cleanly
        val legacyJson = """
            {
              "id": "legacy-1",
              "name": "Phase 1 Draft",
              "projectVersion": 1,
              "createdAtEpochMs": 1700000000000,
              "modifiedAtEpochMs": 1700000000000,
              "workspaceMode": "MODE_2D",
              "renderMode": "BALANCED",
              "widthPx": 1920,
              "heightPx": 1080,
              "frameRate": 24,
              "durationMs": 10000,
              "assetIds": []
            }
        """.trimIndent()
        val loadedLegacy = ProjectSerializer.fromJson(legacyJson).getOrThrow()
        assertEquals("Phase 1 Draft", loadedLegacy.name)
        assertNotNull(loadedLegacy.scene)
        assertTrue(loadedLegacy.effectiveScene.layers.isEmpty())
    }
}
