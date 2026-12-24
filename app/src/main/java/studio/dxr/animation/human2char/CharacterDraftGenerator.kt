package studio.dxr.animation.human2char

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.AppearanceProfile
import studio.dxr.animation.character.CharacterGenerator
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CharacterValidator
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.HairStyle
import studio.dxr.animation.character.OutfitStyle
import studio.dxr.animation.character.PoseLandmarkSet
import studio.dxr.animation.character.RigBoneTransform
import studio.dxr.animation.d3.DxrMannequinGlbBuilder
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure-JVM helpers for building editable CharacterSpec defaults from extracted appearance
 * and assigning segmented cutout pixels to anatomical body regions via pose anchors.
 */
object CharacterDraftMath {

    data class RegionAnchor(
        val part: CharacterRigPart,
        val label: String,
        val x: Float,
        val y: Float,
        val zOrder: Int,
    )

    fun buildSpecFromAppearance(
        name: String,
        style: CharacterStyle,
        appearance: ExtractedAppearance,
    ): CustomCharacterSpec {
        val defaultOutfit = when (style) {
            CharacterStyle.INDIAN -> OutfitStyle.TRADITIONAL_MODERN
            CharacterStyle.AMERICAN -> OutfitStyle.CASUAL_HOODIE
            CharacterStyle.KOREAN -> OutfitStyle.STAGE_FIT
            CharacterStyle.GEN_Z -> OutfitStyle.STREETWEAR
            CharacterStyle.ANIME -> OutfitStyle.TECHWEAR
            CharacterStyle.SEMI_REALISTIC -> OutfitStyle.FORMAL_SUIT
            CharacterStyle.STYLIZED_3D -> OutfitStyle.TECHWEAR
        }
        val defaultHair = when (style) {
            CharacterStyle.ANIME -> HairStyle.SPIKED_ANIME
            CharacterStyle.KOREAN -> HairStyle.SIDE_PART
            CharacterStyle.STYLIZED_3D -> HairStyle.CURLY_CROP
            else -> HairStyle.SHORT_TEXTURED
        }
        val accent = when (style) {
            CharacterStyle.INDIAN -> 0xFFFF1E3CL
            CharacterStyle.AMERICAN -> 0xFF00E5FFL
            CharacterStyle.KOREAN -> 0xFFE0119DL
            CharacterStyle.GEN_Z -> 0xFF00E5FFL
            CharacterStyle.ANIME -> 0xFFFF1E3CL
            CharacterStyle.SEMI_REALISTIC -> 0xFF8B5CF6L
            CharacterStyle.STYLIZED_3D -> 0xFF00E5FFL
        }
        return CustomCharacterSpec(
            name = name.trim().ifEmpty { "Photo Character" },
            style = style,
            bodyType = appearance.proportions.estimatedBodyType,
            facialStructure = appearance.proportions.estimatedFacialStructure,
            hairStyle = defaultHair,
            outfitStyle = defaultOutfit,
            skinToneHex = appearance.skinColorHex ?: 0xFFD9B08CL,
            hairColorHex = appearance.hairColorHex ?: 0xFF1E1E28L,
            outfitColorHex = appearance.clothingPaletteHex.firstOrNull() ?: 0xFFFF1E3CL,
            accentColorHex = appearance.clothingPaletteHex.getOrNull(1) ?: accent,
        )
    }

    /**
     * Builds anatomical region anchors strictly from reliable detected pose landmarks.
     * Falls back cleanly to single full-body cutout if too few landmarks are reliable.
     */
    fun buildRegionAnchors(pose: PoseEstimationResult?): List<RegionAnchor> {
        val mapped = pose?.mappedJoints.orEmpty()
        val anchors = mutableListOf<RegionAnchor>()

        mapped[CharacterRigPart.HEAD]?.let {
            anchors.add(RegionAnchor(CharacterRigPart.HEAD, "Head", it.x, it.y, zOrder = 5))
        }
        mapped[CharacterRigPart.BODY]?.let {
            anchors.add(RegionAnchor(CharacterRigPart.BODY, "Torso", it.x, it.y, zOrder = 3))
        }
        mapped[CharacterRigPart.LEFT_ARM]?.let {
            anchors.add(RegionAnchor(CharacterRigPart.LEFT_ARM, "Left Arm", it.x, it.y, zOrder = 4))
        }
        mapped[CharacterRigPart.RIGHT_ARM]?.let {
            anchors.add(RegionAnchor(CharacterRigPart.RIGHT_ARM, "Right Arm", it.x, it.y, zOrder = 4))
        }
        mapped[CharacterRigPart.LEFT_LEG]?.let {
            anchors.add(RegionAnchor(CharacterRigPart.LEFT_LEG, "Left Leg", it.x, it.y, zOrder = 2))
        }
        mapped[CharacterRigPart.RIGHT_LEG]?.let {
            anchors.add(RegionAnchor(CharacterRigPart.RIGHT_LEG, "Right Leg", it.x, it.y, zOrder = 2))
        }
        return anchors
    }

    /**
     * Assigns each opaque pixel in the cutout bitmap to its nearest anatomical anchor (Voronoi partition).
     * Returns a map of rig part -> list of pixel indices inside that region.
     */
    fun partitionCutoutPixels(
        cutoutArgb: IntArray,
        width: Int,
        height: Int,
        anchors: List<RegionAnchor>,
        alphaThreshold: Int = 32,
    ): Map<CharacterRigPart, IntArray> {
        if (anchors.size < 2 || width <= 0 || height <= 0) return emptyMap()
        val buckets = anchors.associate { it.part to ArrayList<Int>(cutoutArgb.size / anchors.size) }
        val invW = 1f / width.toFloat()
        val invH = 1f / height.toFloat()

        for (y in 0 until height) {
            val ny = y * invH
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val alpha = (cutoutArgb[idx] ushr 24) and 0xFF
                if (alpha < alphaThreshold) continue
                val nx = x * invW
                var bestPart = anchors[0].part
                var bestDist = Float.MAX_VALUE
                for (a in anchors) {
                    val d = hypot((nx - a.x).toDouble(), (ny - a.y).toDouble()).toFloat()
                    if (d < bestDist) {
                        bestDist = d
                        bestPart = a.part
                    }
                }
                buckets[bestPart]?.add(idx)
            }
        }
        return buckets.mapValues { it.value.toIntArray() }
    }
}

/**
 * Real Phase 8.1 character generator producing editable 2D/2.5D layered character drafts
 * (transparent cutout PNG, pose-driven anatomical region PNGs, articulated joint pivots)
 * plus an honest, explicitly labeled parametric 3D mannequin GLB preview reusing
 * [DxrMannequinGlbBuilder].
 */
class CharacterDraftGenerator : CharacterGenerator, CharacterValidator {

    override suspend fun generate2D(profile: AppearanceProfile, pose: PoseLandmarkSet): Result<CustomCharacterSpec> {
        return Result.success(
            CustomCharacterSpec(
                skinToneHex = profile.preservedSkinHex,
                hairColorHex = profile.preservedHairHex,
                outfitColorHex = profile.preservedOutfitPalette.firstOrNull() ?: 0xFFFF1E3CL,
                accentColorHex = profile.preservedOutfitPalette.getOrNull(1) ?: 0xFF00E5FFL,
            ),
        )
    }

    override suspend fun generate3D(profile: AppearanceProfile, pose: PoseLandmarkSet): Result<String> {
        return Result.failure(
            UnsupportedOperationException(
                "Single-photo photorealistic 3D human reconstruction is not available in Phase 8.1. Use generateMannequinPreviewGlb() for a stylized preview rig.",
            ),
        )
    }

    override fun validateConsistency(spec: CustomCharacterSpec, profile: AppearanceProfile): Boolean {
        return spec.name.isNotBlank() && spec.skinToneHex != 0L && spec.outfitColorHex != 0L
    }

    suspend fun generateDraft(
        draftId: String,
        name: String,
        style: CharacterStyle,
        sourcePhotoPath: String,
        preprocessed: PreprocessedPhoto,
        segmentation: SegmentationResult,
        pose: PoseEstimationResult,
        appearance: ExtractedAppearance,
        outputDir: File,
        onProgress: ((Float, String) -> Unit)? = null,
    ): Result<CharacterDraft> = withContext(Dispatchers.Default) {
        runCatching {
            coroutineContext.ensureActive()
            onProgress?.invoke(0.15f, "Building character spec from extracted traits...")
            val spec = CharacterDraftMath.buildSpecFromAppearance(name, style, appearance)
            val initialJoints: Map<String, RigBoneTransform> = PoseLandmarkProcessor.inferInitialJointTransforms(pose.landmarks)

            val cutoutFile = File(segmentation.cutoutPngPath)
            if (!cutoutFile.exists()) {
                throw IllegalStateException("Segmentation cutout PNG is missing.")
            }

            onProgress?.invoke(0.45f, "Separating pose-guided character regions...")
            val cutoutBmp = BitmapFactory.decodeFile(cutoutFile.absolutePath)
                ?: throw IllegalStateException("Could not decode transparent cutout.")
            val w = cutoutBmp.width
            val h = cutoutBmp.height
            val cutoutPx = IntArray(w * h)
            cutoutBmp.getPixels(cutoutPx, 0, w, 0, 0, w, h)
            cutoutBmp.recycle()

            val anchors = CharacterDraftMath.buildRegionAnchors(pose)
            val regionsDir = File(outputDir, "regions").apply { mkdirs() }
            regionsDir.listFiles()?.forEach { it.delete() }

            val regions = mutableListOf<CharacterDraftRegion>()
            val representation = if (anchors.size >= 3) {
                val partitions = CharacterDraftMath.partitionCutoutPixels(cutoutPx, w, h, anchors)
                for (anchor in anchors) {
                    coroutineContext.ensureActive()
                    val indices = partitions[anchor.part] ?: continue
                    if (indices.size < 40) continue
                    var minX = w
                    var minY = h
                    var maxX = -1
                    var maxY = -1
                    for (idx in indices) {
                        val x = idx % w
                        val y = idx / w
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                    if (maxX < minX || maxY < minY) continue
                    val rw = (maxX - minX + 1).coerceAtLeast(1)
                    val rh = (maxY - minY + 1).coerceAtLeast(1)
                    val regionPx = IntArray(rw * rh)
                    for (idx in indices) {
                        val x = idx % w
                        val y = idx / w
                        regionPx[(y - minY) * rw + (x - minX)] = cutoutPx[idx]
                    }
                    val regBmp = Bitmap.createBitmap(regionPx, rw, rh, Bitmap.Config.ARGB_8888)
                    val regFile = File(regionsDir, "region_${anchor.part.name.lowercase()}.png")
                    FileOutputStream(regFile).use { regBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    regBmp.recycle()

                    regions.add(
                        CharacterDraftRegion(
                            part = anchor.part,
                            label = anchor.label,
                            regionPngPath = regFile.absolutePath,
                            pivotNormalizedX = anchor.x,
                            pivotNormalizedY = anchor.y,
                            boundsLeft = minX.toFloat() / w.toFloat(),
                            boundsTop = minY.toFloat() / h.toFloat(),
                            boundsRight = (maxX + 1).toFloat() / w.toFloat(),
                            boundsBottom = (maxY + 1).toFloat() / h.toFloat(),
                            zOrder = anchor.zOrder,
                            pixelCount = indices.size,
                        ),
                    )
                }
                if (regions.size >= 2) CharacterRepresentationType.LAYERED_2_5D else CharacterRepresentationType.CUTOUT_2D
            } else {
                CharacterRepresentationType.CUTOUT_2D
            }

            onProgress?.invoke(0.9f, "Finalizing draft metadata...")
            val warnings = buildList {
                addAll(segmentation.warnings)
                addAll(pose.warnings)
                addAll(appearance.notes)
                if (representation == CharacterRepresentationType.CUTOUT_2D) {
                    add("Saved as unified 2D cutout because fewer than 3 body regions were reliably posed.")
                }
            }

            onProgress?.invoke(1.0f, "Character draft ready")
            CharacterDraft(
                id = draftId,
                name = spec.name,
                spec = spec,
                sourcePhotoPath = sourcePhotoPath,
                croppedPhotoPath = preprocessed.workingFilePath,
                cutoutPngPath = cutoutFile.absolutePath,
                maskPngPath = segmentation.maskPngPath,
                segmentationModelId = segmentation.modelId,
                poseModelId = pose.modelId,
                segmentationConfidence = segmentation.overallForegroundConfidence,
                poseConfidence = pose.overallConfidence,
                poseLandmarks = pose.landmarks,
                appearance = appearance,
                regions = regions.sortedBy { it.zOrder },
                jointTransforms = initialJoints,
                representationType = representation,
                isReconstructed3DMesh = false,
                future3DRequest = MultiView3DReconstructionRequest(
                    draftId = draftId,
                    referenceImagePaths = listOf(preprocessed.workingFilePath),
                ),
                warnings = warnings,
            )
        }
    }

    /**
     * Generates a valid GLB v2 stylized mannequin preview colored using the draft's extracted
     * or manually customized skin/outfit/accent palette, reusing [DxrMannequinGlbBuilder].
     * Explicitly labeled as a parametric mannequin preview — NOT a single-photo 3D human reconstruction.
     */
    suspend fun generateMannequinPreviewGlb(
        draft: CharacterDraft,
        outputDir: File,
    ): Result<File> = withContext(Dispatchers.Default) {
        runCatching {
            val pantsHex = draft.appearance.clothingPaletteHex.getOrNull(1) ?: 0xFF222638L
            val scaleX = when (draft.spec.bodyType) {
                studio.dxr.animation.character.BodyType.SLIM -> 0.88f
                studio.dxr.animation.character.BodyType.BROAD -> 1.15f
                studio.dxr.animation.character.BodyType.ATHLETIC -> 1.04f
                studio.dxr.animation.character.BodyType.COMPACT -> 1.05f
                studio.dxr.animation.character.BodyType.AVERAGE -> 1.0f
            }
            val scaleY = when (draft.spec.bodyType) {
                studio.dxr.animation.character.BodyType.COMPACT -> 0.90f
                else -> 1.0f
            }
            val glbBytes = DxrMannequinGlbBuilder.buildStyledGlbBytes(
                outfitHex = draft.spec.outfitColorHex,
                pantsHex = pantsHex,
                skinHex = draft.spec.skinToneHex,
                accentHex = draft.spec.accentColorHex,
                bodyScaleX = scaleX,
                bodyScaleY = scaleY,
            )
            outputDir.mkdirs()
            val outFile = File(outputDir, "mannequin_preview.glb")
            FileOutputStream(outFile).use { it.write(glbBytes) }
            outFile
        }
    }

    @Suppress("unused")
    internal fun roundPercent(v: Float): Int = (v.coerceIn(0f, 1f) * 100f).roundToInt()
}
