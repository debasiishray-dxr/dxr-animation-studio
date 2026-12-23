package studio.dxr.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.core.ProjectSerializer
import studio.dxr.animation.d3.BoneKeyframe
import studio.dxr.animation.d3.BoneTransform
import studio.dxr.animation.d3.Camera3DAnimChannel
import studio.dxr.animation.d3.Camera3DKeyframe
import studio.dxr.animation.d3.ClipPresetType
import studio.dxr.animation.d3.Dxr3DAnimationEvaluator
import studio.dxr.animation.d3.Dxr3DCamera
import studio.dxr.animation.d3.Dxr3DCameraMode
import studio.dxr.animation.d3.Dxr3DCameraPreset
import studio.dxr.animation.d3.DxrAnimationClip
import studio.dxr.animation.d3.DxrFacialController
import studio.dxr.animation.d3.DxrHumanoidRig
import studio.dxr.animation.d3.DxrMannequinGlbBuilder
import studio.dxr.animation.d3.FacialAnimationState3D
import studio.dxr.animation.d3.FacialControlChannel
import studio.dxr.animation.d3.FacialKeyframe
import studio.dxr.animation.d3.FacialPreset3D
import studio.dxr.animation.d3.GlbGltfParser
import studio.dxr.animation.d3.HumanoidBone
import studio.dxr.animation.d3.Mat4
import studio.dxr.animation.d3.Model3DFormat
import studio.dxr.animation.d3.Quat
import studio.dxr.animation.d3.SkeletonPose
import studio.dxr.animation.d3.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Phase4EngineUnitTests {

    @Test
    fun glbBuilderAndParser_roundTripValidMannequinWith20BonesAndMaterials() {
        val bytes = DxrMannequinGlbBuilder.buildGlbBytes()
        val parsed = GlbGltfParser.parse("dxr_starter_mannequin.glb", bytes).getOrThrow()

        assertEquals(Model3DFormat.GLB, parsed.format)
        assertEquals("2.0", parsed.version)
        assertEquals(20, parsed.nodes.size)
        assertEquals(17, parsed.meshCount)
        assertEquals(17 * 24, parsed.vertexCount)
        assertEquals(4, parsed.materialOverrides.size)
        assertEquals(20, parsed.boneMappingReport.mappedCount)
        assertTrue(parsed.warnings.isEmpty())
    }

    @Test
    fun glbParser_rejectsMalformedTruncatedAndUnsupportedVersions() {
        assertTrue(GlbGltfParser.parse("empty.glb", ByteArray(0)).isFailure)
        assertTrue(GlbGltfParser.parse("tiny.glb", ByteArray(8)).isFailure)
        assertTrue(GlbGltfParser.parse("bad.txt", "hello world".toByteArray()).isFailure)

        // GLB version 1 must fail cleanly
        val v1 = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x46546C67)
            putInt(1)
            putInt(24)
            putInt(4)
            putInt(0x4E4F534A)
            put("{}".toByteArray())
        }.array()
        val err = GlbGltfParser.parse("old.glb", v1).exceptionOrNull()
        assertNotNull(err)
        assertTrue(err!!.message.orEmpty().contains("version", ignoreCase = true))
    }

    @Test
    fun gltfJsonParser_extractsSkinsIbmsMorphTargetsExternalTexturesAndClips() {
        val json = """
            {
              "asset": { "version": "2.0", "generator": "Test Rig" },
              "images": [ { "uri": "albedo.png" } ],
              "textures": [ { "source": 0 } ],
              "accessors": [ { "count": 420 } ],
              "materials": [ { "name": "Skin", "pbrMetallicRoughness": { "baseColorFactor": [0.9, 0.7, 0.6, 1.0], "metallicFactor": 0.0, "roughnessFactor": 0.45 } } ],
              "meshes": [ { "extras": { "targetNames": ["eyeBlinkLeft", "eyeBlinkRight", "jawOpen", "smile"] }, "primitives": [ { "attributes": { "POSITION": 0 }, "targets": [ {}, {}, {}, {} ] } ] } ],
              "nodes": [
                { "name": "mixamorig:Hips", "children": [1] },
                { "name": "mixamorig:Head", "translation": [0, 0.6, 0] }
              ],
              "skins": [ { "inverseBindMatrices": 1, "joints": [0, 1] } ],
              "animations": [ { "name": "WalkCycle" } ]
            }
        """.trimIndent()
        val parsed = GlbGltfParser.parse("character.gltf", json.toByteArray()).getOrThrow()

        assertEquals(Model3DFormat.GLTF, parsed.format)
        assertEquals(420, parsed.vertexCount)
        assertEquals(listOf("albedo.png"), parsed.externalTextureUris)
        assertTrue(parsed.hasSkinning)
        assertTrue(parsed.hasInverseBindMatrices)
        assertEquals(listOf("eyeBlinkLeft", "eyeBlinkRight", "jawOpen", "smile"), parsed.morphTargetNames)
        assertEquals(listOf("WalkCycle"), parsed.animationClipNames)
        assertEquals(HumanoidBone.HIPS, parsed.boneMappingReport.mappedBones.entries.firstOrNull { it.key == HumanoidBone.HIPS }?.key)
        assertTrue(parsed.warnings.any { it.contains("external texture", ignoreCase = true) })
    }

    @Test
    fun math3D_quatSlerpAndMat4InverseAndTrsWorkDeterministically() {
        val a = Quat.fromEulerDeg(0f, 0f, 0f)
        val b = Quat.fromEulerDeg(0f, 90f, 0f)
        val mid = Quat.slerp(a, b, 0.5f).toEulerDeg()
        assertEquals(45f, mid.y, 0.5f)

        val trs = Mat4.trsEulerDeg(Vec3(2f, 3f, -4f), Vec3(0f, 90f, 0f), Vec3(2f, 2f, 2f))
        val inv = trs.invert()
        assertNotNull(inv)
        val roundTrip = (trs * inv!!).transformPoint(Vec3(1f, 2f, 3f))
        assertEquals(1f, roundTrip.x, 0.001f)
        assertEquals(2f, roundTrip.y, 0.001f)
        assertEquals(3f, roundTrip.z, 0.001f)
    }

    @Test
    fun humanoidRig_enforcesJointLimitsForwardKinematicsAndSkinMatrices() {
        val skel = DxrHumanoidRig.buildStandardSkeleton()
        assertEquals(20, skel.size)

        // Bind pose skin matrix = world * inverseBindMatrix = IDENTITY
        val bindSkins = DxrHumanoidRig.computeSkinMatrices(SkeletonPose(), skel)
        val headSkin = bindSkins[HumanoidBone.HEAD]!!
        val pt = headSkin.transformPoint(Vec3(1f, 2f, 3f))
        assertEquals(1f, pt.x, 0.001f)
        assertEquals(2f, pt.y, 0.001f)
        assertEquals(3f, pt.z, 0.001f)

        // Rotating shoulder must move child hand position in world space
        val restWorld = DxrHumanoidRig.computeWorldMatrices(SkeletonPose(), skel)
        val posed = SkeletonPose().withBoneTransform(
            HumanoidBone.RIGHT_UPPER_ARM,
            BoneTransform(rotZDeg = -90f),
        )
        val posedWorld = DxrHumanoidRig.computeWorldMatrices(posed, skel)
        val handRest = restWorld[HumanoidBone.RIGHT_HAND]!!.translation()
        val handPosed = posedWorld[HumanoidBone.RIGHT_HAND]!!.translation()
        assertTrue("Expected child hand to move when upper arm rotates", handRest.distanceTo(handPosed) > 0.3f)

        // Joint limit clamp prevents impossible knee hyper-extension
        val clamped = SkeletonPose(enforceJointLimits = true).withBoneTransform(
            HumanoidBone.LEFT_LOWER_LEG,
            BoneTransform(rotXDeg = -90f),
        )
        assertEquals(0f, clamped.transformFor(HumanoidBone.LEFT_LOWER_LEG).rotXDeg, 0.001f)
    }

    @Test
    fun facialController_mapsMorphTargetsAndGeneratesWeightArray() {
        val targets = listOf("eyeBlinkLeft", "eyeBlinkRight", "jawOpen", "smile")
        val resolved = DxrFacialController.resolveMorphTargetIndices(targets)
        assertEquals(0, resolved[FacialControlChannel.BLINK_LEFT])
        assertEquals(2, resolved[FacialControlChannel.MOUTH_OPEN])
        assertEquals(3, resolved[FacialControlChannel.SMILE])

        val state = FacialAnimationState3D(
            weights = DxrFacialController.presetWeights(FacialPreset3D.SURPRISED),
            activePreset = FacialPreset3D.SURPRISED,
            useImportedMorphTargets = true,
        )
        val arr = DxrFacialController.computeMorphWeightArray(state, targets)
        assertEquals(4, arr.size)
        assertEquals(0.65f, arr[2], 0.01f)
    }

    @Test
    fun animationEvaluator_handlesInterpolationCurvesBoneSlerpFacialAndCamera() {
        val clip = DxrAnimationClip(
            name = "Test",
            durationFrames = 40,
            loop = false,
            boneKeyframes = listOf(
                BoneKeyframe(bone = HumanoidBone.HEAD, frame = 0, transform = BoneTransform(rotYDeg = 0f), interpolation = InterpolationMode.LINEAR),
                BoneKeyframe(bone = HumanoidBone.HEAD, frame = 20, transform = BoneTransform(rotYDeg = 60f), interpolation = InterpolationMode.STEP),
            ),
            facialKeyframes = listOf(
                FacialKeyframe(channel = FacialControlChannel.SMILE, frame = 0, weight = 0f, interpolation = InterpolationMode.EASE_IN_OUT),
                FacialKeyframe(channel = FacialControlChannel.SMILE, frame = 20, weight = 1f),
            ),
            cameraKeyframes = listOf(
                Camera3DKeyframe(channel = Camera3DAnimChannel.DISTANCE, frame = 0, value = 2f, interpolation = InterpolationMode.LINEAR),
                Camera3DKeyframe(channel = Camera3DAnimChannel.DISTANCE, frame = 20, value = 6f),
            ),
        )
        val mid = Dxr3DAnimationEvaluator.evaluateClipAtFrame(clip, SkeletonPose(), FacialAnimationState3D(), Dxr3DCamera(), 10)
        assertEquals(30f, mid.pose.transformFor(HumanoidBone.HEAD).rotYDeg, 0.5f)
        assertEquals(0.5f, mid.facialState.weightOf(FacialControlChannel.SMILE), 0.01f)
        assertEquals(4f, mid.camera.distance, 0.01f)

        // All 9 preset clips generate real editable keyframe data
        for (preset in ClipPresetType.entries) {
            val pClip = Dxr3DAnimationEvaluator.createPresetClip(preset)
            assertTrue("${preset.label} must contain real keyframes", pClip.boneKeyframes.isNotEmpty() || pClip.facialKeyframes.isNotEmpty())
            assertFalse(pClip.isImported)
        }
    }

    @Test
    fun camera3D_supportsPerspectiveOrthoPresetsAndFocalLengthEquivalent() {
        val cam = Dxr3DCamera().withPreset(Dxr3DCameraPreset.CLOSE_UP)
        assertEquals(Dxr3DCameraPreset.CLOSE_UP.fovDeg, cam.fovDeg, 0.01f)
        assertTrue(cam.equivalentFocalLengthMm() > 25f)
        val persp = cam.projectionMatrix(16f / 9f)
        val ortho = cam.copy(mode = Dxr3DCameraMode.ORTHOGRAPHIC).projectionMatrix(16f / 9f)
        assertFalse(persp == ortho)
    }

    @Test
    fun phase3JsonPayload_loadsCleanlyWithDefault3DScene() {
        val legacyPhase3 = """
            {
              "id": "p3-legacy",
              "name": "Phase 3 File",
              "projectVersion": 3,
              "workspaceMode": "MODE_2_5D",
              "scene": {
                "schemaVersion": 3,
                "depthEnabled": true
              }
            }
        """.trimIndent()
        val parsed = ProjectSerializer.fromJson(legacyPhase3).getOrThrow()
        assertEquals("Phase 3 File", parsed.name)
        assertTrue(parsed.effectiveScene.scene3D.objects.isEmpty())
        assertEquals(3, parsed.effectiveScene.scene3D.lights.size)
        assertEquals(3, parsed.effectiveScene.depthPlanes.size)
    }
}
