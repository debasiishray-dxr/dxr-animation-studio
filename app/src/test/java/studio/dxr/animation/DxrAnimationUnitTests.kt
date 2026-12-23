package studio.dxr.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.dxr.animation.animation.InterpolationType
import studio.dxr.animation.animation.Keyframe
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.animation.TrackType
import studio.dxr.animation.character.BuiltInCharacterTemplates
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.ProjectSerializer
import studio.dxr.animation.core.ProjectValidator
import studio.dxr.animation.core.RenderMode
import studio.dxr.animation.core.ValidationResult
import studio.dxr.animation.core.WorkspaceMode

class DxrAnimationUnitTests {

    @Test
    fun projectCreation_validatesMetadataAndDefaults() {
        val project = DxrProject(
            name = "DXR Launch Teaser",
            workspaceMode = WorkspaceMode.MODE_2_5D,
            renderMode = RenderMode.STUDIO_HIGH,
            widthPx = 1920,
            heightPx = 1080,
            frameRate = 24,
            durationMs = 12_000L,
        )
        assertTrue(ProjectValidator.validateProject(project) is ValidationResult.Valid)
        assertEquals("1920×1080", project.resolutionLabel)
        assertEquals(288, project.totalFrames)
        assertEquals(6, project.projectVersion)
    }

    @Test
    fun projectValidation_rejectsBlankNameAndBadFps() {
        val emptyName = DxrProject(name = "   ")
        assertTrue(ProjectValidator.validateProject(emptyName) is ValidationResult.Invalid)

        val badFps = DxrProject(name = "Bad FPS", frameRate = 99)
        assertTrue(ProjectValidator.validateProject(badFps) is ValidationResult.Invalid)

        val badDuration = DxrProject(name = "Too Short", durationMs = 200L)
        assertTrue(ProjectValidator.validateProject(badDuration) is ValidationResult.Invalid)
    }

    @Test
    fun projectSerialization_roundTripsJsonCleanly() {
        val original = DxrProject(
            id = "proj-test-001",
            name = "Music Video Opener",
            workspaceMode = WorkspaceMode.MODE_3D,
            renderMode = RenderMode.BALANCED,
            widthPx = 3840,
            heightPx = 2160,
            frameRate = 30,
            durationMs = 45_000L,
            assetIds = listOf("asset-a", "asset-b"),
        )
        val json = ProjectSerializer.toJson(original)
        val decoded = ProjectSerializer.fromJson(json).getOrThrow()
        assertEquals(original.copy(scene = original.effectiveScene), decoded)
    }

    @Test
    fun assetIdsSerialization_handlesEmptyAndPopulatedLists() {
        val emptyJson = ProjectSerializer.assetIdsToJson(emptyList())
        assertEquals(emptyList<String>(), ProjectSerializer.assetIdsFromJson(emptyJson))

        val ids = listOf("img-1", "aud-2", "glb-3")
        val json = ProjectSerializer.assetIdsToJson(ids)
        assertEquals(ids, ProjectSerializer.assetIdsFromJson(json))
    }

    @Test
    fun assetValidationAndClassification_recognizesSupportedMedia() {
        assertEquals(AssetType.IMAGE, ProjectValidator.classifyAssetType("image/png", "hero.png"))
        assertEquals(AssetType.AUDIO, ProjectValidator.classifyAssetType("audio/flac", "beat.flac"))
        assertEquals(AssetType.AUDIO, ProjectValidator.classifyAssetType(null, "track.wav"))
        assertEquals(AssetType.AUDIO, ProjectValidator.classifyAssetType(null, "vocal.m4a"))
        assertEquals(AssetType.AUDIO, ProjectValidator.classifyAssetType(null, "loop.ogg"))
        assertEquals(AssetType.MODEL_3D, ProjectValidator.classifyAssetType("model/gltf-binary", "rig.glb"))
        assertEquals(AssetType.MODEL_3D, ProjectValidator.classifyAssetType(null, "scene.gltf"))

        val validAsset = AssetReference(
            displayName = "intro.mp3",
            uriString = "content://media/audio/1",
            mimeType = "audio/mpeg",
            assetType = AssetType.AUDIO,
            sizeBytes = 2048L,
        )
        assertTrue(ProjectValidator.validateAsset(validAsset) is ValidationResult.Valid)

        val invalidAsset = validAsset.copy(sizeBytes = -10L)
        assertTrue(ProjectValidator.validateAsset(invalidAsset) is ValidationResult.Invalid)
    }

    @Test
    fun timelineMath_convertsFramesAndTimecodesAccurately() {
        assertEquals(240, TimelineMath.durationToTotalFrames(10_000L, 24))
        assertEquals(1000L, TimelineMath.frameToMs(24, 24))
        assertEquals(60, TimelineMath.msToFrame(2_000L, 30))
        assertEquals(0, TimelineMath.clampFrame(-5, 100))
        assertEquals(99, TimelineMath.clampFrame(150, 100))
        assertEquals("00:01:06", TimelineMath.formatTimecode(30, 24))
        assertEquals(0.5f, TimelineMath.frameProgress(50, 101), 0.001f)
    }

    @Test
    fun timelineTracksAndKeyframes_includeAllRequiredTracks() {
        val state = TimelineState()
        assertEquals(TrackType.entries.size, state.tracks.size)
        val key = Keyframe(frame = 12, label = "F12", value = 1.0f, interpolation = InterpolationType.EASE_IN_OUT)
        assertEquals(12, key.frame)
        assertEquals(InterpolationType.EASE_IN_OUT, key.interpolation)
    }

    @Test
    fun characterDomain_containsAllRigPartsAndTemplates() {
        assertTrue(CharacterRigPart.entries.size >= 13)
        assertEquals(7, BuiltInCharacterTemplates.size)
    }
}
