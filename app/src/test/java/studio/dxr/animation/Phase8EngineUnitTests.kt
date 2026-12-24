package studio.dxr.animation

import android.content.Context
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import studio.dxr.animation.character.BodyType
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.data.DxrDatabase
import studio.dxr.animation.human2char.AppearanceMath
import studio.dxr.animation.human2char.CharacterAssetExporter
import studio.dxr.animation.human2char.CharacterDraft
import studio.dxr.animation.human2char.CharacterDraftMath
import studio.dxr.animation.human2char.CharacterDraftRepository
import studio.dxr.animation.human2char.CharacterDraftSerializer
import studio.dxr.animation.human2char.CharacterExportValidator
import studio.dxr.animation.human2char.CropPreset
import studio.dxr.animation.human2char.CropRectNormalized
import studio.dxr.animation.human2char.ExtractedAppearance
import studio.dxr.animation.human2char.HumanPhotoRepository
import studio.dxr.animation.human2char.ImagePreprocessingMath
import studio.dxr.animation.human2char.MediaPipeImageSegmenterEngine
import studio.dxr.animation.human2char.MediaPipeModelRegistry
import studio.dxr.animation.human2char.MediaPipePoseLandmarkerEngine
import studio.dxr.animation.human2char.ModelAvailabilityStatus
import studio.dxr.animation.human2char.ModelDescriptor
import studio.dxr.animation.human2char.ModelUnavailableException
import studio.dxr.animation.human2char.PoseLandmarkProcessor
import studio.dxr.animation.human2char.SegmentationClass
import studio.dxr.animation.human2char.SegmentationMaskProcessor
import studio.dxr.animation.human2char.SegmentationResult
import studio.dxr.animation.d3.DxrMannequinGlbBuilder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase8EngineUnitTests {

    @Test
    fun exifTransformFor_handlesAllEightStandardOrientations() {
        val rot90 = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(90f, rot90.rotationDeg, 0.01f)
        assertTrue(rot90.swapsDimensions)
        assertFalse(rot90.flipHorizontal)

        val rot180 = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_ROTATE_180)
        assertEquals(180f, rot180.rotationDeg, 0.01f)
        assertFalse(rot180.swapsDimensions)

        val rot270 = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(270f, rot270.rotationDeg, 0.01f)
        assertTrue(rot270.swapsDimensions)

        val flipH = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        assertTrue(flipH.flipHorizontal)
        assertFalse(flipH.swapsDimensions)

        val flipV = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_FLIP_VERTICAL)
        assertTrue(flipV.flipHorizontal)
        assertEquals(180f, flipV.rotationDeg, 0.01f)

        val transpose = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_TRANSPOSE)
        assertTrue(transpose.flipHorizontal)
        assertTrue(transpose.swapsDimensions)

        val transverse = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_TRANSVERSE)
        assertTrue(transverse.flipHorizontal)
        assertTrue(transverse.swapsDimensions)

        val normal = ImagePreprocessingMath.exifTransformFor(ExifInterface.ORIENTATION_NORMAL)
        assertEquals(0f, normal.rotationDeg, 0.01f)
        assertFalse(normal.flipHorizontal)
    }

    @Test
    fun preprocessingMath_sampleSizeCropAndLightingNormalization() {
        assertEquals(1, ImagePreprocessingMath.calculateSampleSize(800, 600, 1024))
        assertEquals(4, ImagePreprocessingMath.calculateSampleSize(4000, 3000, 1024))
        assertEquals(8, ImagePreprocessingMath.calculateSampleSize(6000, 4000, 1024))

        val squareCrop = ImagePreprocessingMath.computeAspectPresetCrop(1600, 800, CropPreset.SQUARE_1_1)
        assertEquals(0.5f, squareCrop.width, 0.02f)
        assertEquals(1.0f, squareCrop.height, 0.02f)

        val upperCrop = ImagePreprocessingMath.computeAspectPresetCrop(1000, 2000, CropPreset.UPPER_BODY)
        assertTrue(upperCrop.bottom <= 0.75f)

        val clamped = ImagePreprocessingMath.computeCropPixelRect(100, 200, CropRectNormalized(-0.5f, -0.5f, 2.0f, 2.0f))
        assertEquals(0, clamped.left)
        assertEquals(0, clamped.top)
        assertEquals(100, clamped.width)
        assertEquals(200, clamped.height)

        // Low-contrast pixel buffer should receive gentle contrast lift
        val lowContrast = IntArray(256) { i ->
            val v = 80 + (i % 60)
            Color.argb(255, v, v, v)
        }
        assertTrue(ImagePreprocessingMath.normalizeLightingGentle(lowContrast))
        val spreadAfter = (lowContrast.maxOf { Color.red(it) }) - (lowContrast.minOf { Color.red(it) })
        assertTrue("Expected expanded contrast span, got $spreadAfter", spreadAfter > 65)
    }

    @Test
    fun segmentationMaskProcessor_validatesCountsAndFeathersAlphaCutout() {
        val validMap = byteArrayOf(0, 0, 1, 3, 4, 4, 2, 5, 0)
        val bgConf = floatArrayOf(0.95f, 0.90f, 0.10f, 0.05f, 0.08f, 0.12f, 0.20f, 0.15f, 0.98f)
        assertTrue(SegmentationMaskProcessor.validateMask(3, 3, validMap, bgConf).valid)
        assertFalse(SegmentationMaskProcessor.validateMask(4, 3, validMap, bgConf).valid)
        assertFalse(SegmentationMaskProcessor.validateMask(3, 3, validMap, FloatArray(2)).valid)

        val fgConf = SegmentationMaskProcessor.combineMulticlassForegroundConfidence(validMap, bgConf)
        assertEquals(0.05f, fgConf[0], 0.001f)
        assertEquals(0.95f, fgConf[3], 0.001f)

        val counts = SegmentationMaskProcessor.computeClassPixelCounts(validMap)
        assertEquals(3, counts[SegmentationClass.BACKGROUND])
        assertEquals(1, counts[SegmentationClass.HAIR])
        assertEquals(1, counts[SegmentationClass.FACE_SKIN])
        assertEquals(2, counts[SegmentationClass.CLOTHES])
        assertEquals(1, counts[SegmentationClass.BODY_SKIN])
        assertEquals(1, counts[SegmentationClass.ACCESSORIES])

        val (meanConf, coverage) = SegmentationMaskProcessor.computeForegroundStats(validMap, fgConf)
        assertEquals(6f / 9f, coverage, 0.001f)
        assertTrue(meanConf > 0.8f)

        // Ensure background pixel becomes transparent and hair pixel preserves strong alpha
        val src = IntArray(9) { Color.argb(255, 180, 120, 90) }
        val cutout = SegmentationMaskProcessor.applyForegroundAlphaToPixels(
            srcArgb = src,
            srcWidth = 3,
            srcHeight = 3,
            classMap = validMap,
            fgConfMap = fgConf,
            maskWidth = 3,
            maskHeight = 3,
        )
        assertEquals(0, Color.alpha(cutout[0]))
        assertTrue(Color.alpha(cutout[2]) >= 220) // HAIR pixel preserved
        assertTrue(Color.alpha(cutout[3]) >= 240) // FACE_SKIN pixel preserved
    }

    @Test
    fun poseLandmarkProcessor_handlesClampingNaNMissingJointsAndAngles() {
        val badPoint = PoseLandmarkProcessor.buildLandmarkPoint(0, Float.NaN, 2.5f, 0f, 0.9f, 0.9f)
        assertEquals(0f, badPoint.x, 0.001f)
        assertEquals(1f, badPoint.y, 0.001f)
        assertFalse(badPoint.isReliable)

        val landmarks = listOf(
            PoseLandmarkProcessor.buildLandmarkPoint(0, 0.50f, 0.14f, 0f, 0.95f, 0.95f), // nose
            PoseLandmarkProcessor.buildLandmarkPoint(11, 0.42f, 0.30f, 0f, 0.92f, 0.92f), // left shoulder
            PoseLandmarkProcessor.buildLandmarkPoint(12, 0.58f, 0.30f, 0f, 0.91f, 0.91f), // right shoulder
            PoseLandmarkProcessor.buildLandmarkPoint(13, 0.34f, 0.48f, 0f, 0.85f, 0.85f), // left elbow
            PoseLandmarkProcessor.buildLandmarkPoint(23, 0.44f, 0.56f, 0f, 0.88f, 0.88f), // left hip
            PoseLandmarkProcessor.buildLandmarkPoint(24, 0.56f, 0.56f, 0f, 0.87f, 0.87f), // right hip
            // Low-confidence knees (should NOT be mapped as reliable legs)
            PoseLandmarkProcessor.buildLandmarkPoint(25, 0.44f, 0.78f, 0f, 0.20f, 0.20f),
            PoseLandmarkProcessor.buildLandmarkPoint(26, 0.56f, 0.78f, 0f, 0.15f, 0.15f),
        )
        val summary = PoseLandmarkProcessor.summarizeLandmarks(landmarks, "pose_landmarker_lite", 18L)
        assertTrue(summary.includesFaceLandmarks)
        assertTrue(CharacterRigPart.NECK in summary.mappedJoints)
        assertTrue(CharacterRigPart.BODY in summary.mappedJoints)
        assertTrue(CharacterRigPart.LEFT_LEG in summary.missingReliableParts)
        assertTrue(CharacterRigPart.RIGHT_LEG in summary.missingReliableParts)
        assertTrue(summary.warnings.isNotEmpty())

        val initialJoints = PoseLandmarkProcessor.inferInitialJointTransforms(landmarks)
        assertTrue(CharacterRigPart.LEFT_ARM.name in initialJoints)
        assertTrue(abs(initialJoints[CharacterRigPart.LEFT_ARM.name]!!.rotationDeg) > 1f)
        assertNull(initialJoints[CharacterRigPart.LEFT_LEG.name]) // missing stays neutral
    }

    @Test
    fun appearanceMath_extractsDominantColorPaletteBoxAndUpperBodyProportions() {
        val skinColor = Color.argb(255, 204, 154, 120)
        val skinPixels = IntArray(120) { skinColor }
        val dominant = AppearanceMath.estimateDominantColor(skinPixels)
        assertNotNull(dominant)
        val dr = ((dominant!! shr 16) and 0xFF).toInt()
        assertTrue(abs(dr - 204) <= 8)

        val garmentPixels = IntArray(180) { i ->
            when {
                i < 90 -> Color.argb(255, 220, 40, 60)
                i < 150 -> Color.argb(255, 24, 180, 220)
                else -> Color.argb(255, 30, 30, 40)
            }
        }
        val palette = AppearanceMath.extractPalette(garmentPixels, maxColors = 3)
        assertEquals(3, palette.size)

        // Mask bounding box check
        val mask = ByteArray(100)
        for (y in 2..5) for (x in 3..6) mask[y * 10 + x] = SegmentationClass.FACE_SKIN.classId.toByte()
        val box = AppearanceMath.computeMaskBoundingBox(mask, 10, 10, SegmentationClass.FACE_SKIN.classId, minPixels = 8)
        assertNotNull(box)
        assertEquals(0.3f, box!!.left, 0.01f)
        assertEquals(0.2f, box.top, 0.01f)
        assertEquals(0.7f, box.right, 0.01f)
        assertEquals(0.6f, box.bottom, 0.01f)

        // Upper-body pose should NOT fabricate leg ratios
        val upperPose = PoseLandmarkProcessor.summarizeLandmarks(
            listOf(
                PoseLandmarkProcessor.buildLandmarkPoint(11, 0.36f, 0.30f, 0f, 0.9f, 0.9f),
                PoseLandmarkProcessor.buildLandmarkPoint(12, 0.64f, 0.30f, 0f, 0.9f, 0.9f),
                PoseLandmarkProcessor.buildLandmarkPoint(23, 0.42f, 0.62f, 0f, 0.9f, 0.9f),
                PoseLandmarkProcessor.buildLandmarkPoint(24, 0.58f, 0.62f, 0f, 0.9f, 0.9f),
            ),
            modelId = "test",
            inferenceMs = 5L,
        )
        val props = AppearanceMath.estimateProportions(upperPose, box)
        assertTrue(props.isUpperBodyOnly)
        assertNotNull(props.shoulderToHipRatio)
        assertNull(props.torsoToLegRatio)
        assertEquals(BodyType.BROAD, props.estimatedBodyType)
    }

    @Test
    fun characterDraftMath_supportsAllStylesPartitionsAndBuildsValidStyledGlb() {
        val appearance = ExtractedAppearance(
            skinColorHex = 0xFFC89B7BL,
            hairColorHex = 0xFF2B1D14L,
            clothingPaletteHex = listOf(0xFFE0119DL, 0xFF00E5FFL),
        )
        CharacterStyle.entries.forEach { style ->
            val spec = CharacterDraftMath.buildSpecFromAppearance("Hero $style", style, appearance)
            assertEquals(style, spec.style)
            assertEquals(0xFFC89B7BL, spec.skinToneHex)
            assertEquals(0xFF2B1D14L, spec.hairColorHex)
            assertEquals(0xFFE0119DL, spec.outfitColorHex)
        }

        val anchors = listOf(
            CharacterDraftMath.RegionAnchor(CharacterRigPart.HEAD, "Head", 0.5f, 0.2f, 5),
            CharacterDraftMath.RegionAnchor(CharacterRigPart.BODY, "Torso", 0.5f, 0.6f, 3),
        )
        val px = IntArray(100) { Color.argb(255, 100, 100, 200) }
        val partitions = CharacterDraftMath.partitionCutoutPixels(px, 10, 10, anchors)
        assertEquals(50, partitions[CharacterRigPart.HEAD]?.size)
        assertEquals(50, partitions[CharacterRigPart.BODY]?.size)

        val glb = DxrMannequinGlbBuilder.buildStyledGlbBytes(
            outfitHex = 0xFFE0119DL,
            pantsHex = 0xFF222638L,
            skinHex = 0xFFC89B7BL,
            accentHex = 0xFF00E5FFL,
            bodyScaleX = 1.05f,
            bodyScaleY = 0.95f,
        )
        assertTrue(glb.size > 1000)
        val header = ByteBuffer.wrap(glb, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, header.int) // "glTF" magic
        assertEquals(2, header.int) // GLB v2
        assertEquals(glb.size, header.int)
    }

    @Test
    fun serializerRoomRepositoryAndExportValidator_roundTripAndValidateZip(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DxrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = CharacterDraftRepository(db.characterDraftDao())
            val draft = CharacterDraft(
                id = "draft-p8-01",
                name = "Riya Studio",
                spec = CustomCharacterSpec(name = "Riya Studio", style = CharacterStyle.INDIAN),
                segmentationConfidence = 0.84f,
                poseConfidence = 0.77f,
                isReconstructed3DMesh = false,
            )
            val json = CharacterDraftSerializer.toJson(draft)
            val parsed = CharacterDraftSerializer.fromJson(json).getOrThrow()
            assertEquals(draft.name, parsed.name)
            assertEquals(CharacterStyle.INDIAN, parsed.spec.style)
            assertFalse(parsed.isReconstructed3DMesh)

            repo.save(draft)
            val savedList = repo.drafts.first()
            assertEquals(1, savedList.size)
            assertEquals("draft-p8-01", savedList.first().id)

            val outDir = File(context.cacheDir, "dxr_p8_export_test").apply { mkdirs() }
            val exporter = CharacterAssetExporter()
            val exportRes = exporter.exportDraftBundle(draft, outDir).getOrThrow()
            val zipFile = File(exportRes.zipFilePath)
            assertTrue(CharacterExportValidator.validateZipPackage(zipFile))
            assertTrue("character_manifest.json" in exportRes.includedFiles)

            // Reject empty/corrupt file
            val badFile = File(outDir, "corrupt.zip").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertFalse(CharacterExportValidator.validateZipPackage(badFile))

            assertEquals("riya_studio_hero", CharacterExportValidator.sanitizeFileName("Riya Studio: Hero!"))

            repo.deleteById("draft-p8-01")
            assertTrue(repo.drafts.first().isEmpty())
            outDir.deleteRecursively()
        } finally {
            db.close()
        }
    }

    @Test
    fun missingModelAndInvalidPhoto_reportHonestErrorsWithoutFakingResults(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val missingModel = ModelDescriptor(
            id = "missing_test",
            displayName = "Missing Model",
            assetPath = "models/does_not_exist.tflite",
            precision = "float32",
            byteSize = 0L,
            sourceUrl = "local",
            license = "Apache-2.0",
            sha256 = "",
        )
        val segEngine = MediaPipeImageSegmenterEngine(context, missingModel)
        assertEquals(ModelAvailabilityStatus.MODEL_MISSING, segEngine.checkAvailability().status)
        val segRes = segEngine.segmentPhoto(
            photo = studio.dxr.animation.human2char.PreprocessedPhoto(
                workingFilePath = "/tmp/none.png",
                widthPx = 64,
                heightPx = 64,
                originalWidthPx = 64,
                originalHeightPx = 64,
                exifOrientation = 1,
                exifTransformLabel = "Normal",
                cropRect = CropRectNormalized.FULL,
                lightingNormalized = false,
            ),
            outputDir = context.cacheDir,
        )
        assertTrue(segRes.isFailure)
        assertTrue(segRes.exceptionOrNull() is ModelUnavailableException)

        val poseEngine = MediaPipePoseLandmarkerEngine(context, missingModel)
        assertEquals(ModelAvailabilityStatus.MODEL_MISSING, poseEngine.checkAvailability().status)

        val photoRepo = HumanPhotoRepository(context)
        val emptyRes = photoRepo.collectPhotos(emptyList())
        assertTrue(emptyRes.isFailure)

        val missingUriRes = photoRepo.importPhoto("bad-draft", Uri.parse("file:///does/not/exist/photo.jpg"))
        assertTrue(missingUriRes.isFailure)
        assertTrue(MediaPipeModelRegistry.POSE_LANDMARKER_LITE.assetPath.endsWith(".task"))
        assertTrue(MediaPipeModelRegistry.SELFIE_MULTICLASS_SEGMENTER.assetPath.endsWith(".tflite"))
    }
}
