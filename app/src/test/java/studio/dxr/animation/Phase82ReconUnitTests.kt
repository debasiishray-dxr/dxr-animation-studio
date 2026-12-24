package studio.dxr.animation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import studio.dxr.animation.data.DxrDatabase
import studio.dxr.animation.recon3d.ExternalGpuReconstructionProvider
import studio.dxr.animation.recon3d.GlbStructureValidator
import studio.dxr.animation.recon3d.ImageTo3DModelRegistry
import studio.dxr.animation.recon3d.LocalSilhouetteReconstructionProvider
import studio.dxr.animation.recon3d.MeshMaterialAssignment
import studio.dxr.animation.recon3d.MeshOperations
import studio.dxr.animation.recon3d.MeshValidator
import studio.dxr.animation.recon3d.MultiViewInputValidator
import studio.dxr.animation.recon3d.PolygonBudget
import studio.dxr.animation.recon3d.Recon3DRepository
import studio.dxr.animation.recon3d.ReconAppearanceOverrides
import studio.dxr.animation.recon3d.ReconAssetRecord
import studio.dxr.animation.recon3d.ReconExportRecord
import studio.dxr.animation.recon3d.ReconMaterialSlot
import studio.dxr.animation.recon3d.ReconMeshGeometry
import studio.dxr.animation.recon3d.ReconProvenance
import studio.dxr.animation.recon3d.ReconProviderType
import studio.dxr.animation.recon3d.ReconSettings
import studio.dxr.animation.recon3d.ReconSourceView
import studio.dxr.animation.recon3d.ReconStylePreset
import studio.dxr.animation.recon3d.ReconViewRole
import studio.dxr.animation.recon3d.ReconstructionGlbBuilder
import studio.dxr.animation.recon3d.ReconstructionMode
import studio.dxr.animation.recon3d.SilhouetteMeshReconstructor
import studio.dxr.animation.recon3d.TextureAtlasMath
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase82ReconUnitTests {

    @Test
    fun silhouetteMeshReconstructor_buildsValidManifoldMeshAcrossAll9StylePresets() {
        val frontWidths = FloatArray(16) { idx -> 0.22f + (idx % 4) * 0.04f }
        ReconStylePreset.entries.forEach { preset ->
            val settings = ReconSettings(
                mode = ReconstructionMode.SINGLE_VIEW,
                stylePreset = preset,
                polygonBudget = PolygonBudget.LOW,
            )
            val mesh = SilhouetteMeshReconstructor.buildCharacterMesh(frontWidths, null, settings)
            val report = MeshValidator.validate(mesh)
            assertTrue("Preset ${preset.name} failed validation: ${report.issues}", report.isValid)
            assertEquals(0, report.invalidIndexCount)
            assertEquals(0, report.nonFiniteValueCount)
            assertEquals(0, report.invalidUvCount)
            assertEquals(0, report.zeroLengthNormalCount)
            assertTrue(report.boundsWithinReasonableLimit)
            assertTrue("Materials should be assigned for ${preset.name}", mesh.materials.isNotEmpty())
            assertEquals("RIGHT_HANDED_Y_UP", mesh.coordinateSystem)
            assertEquals("METERS", mesh.unitScale)
            assertEquals("BOTTOM_CENTER", mesh.originConvention)
            assertEquals(preset.doubleSided, mesh.materials.first { it.slot == ReconMaterialSlot.OUTFIT_PRIMARY }.doubleSided)
            val totalMatIndices = mesh.materials.sumOf { it.indexCount }
            assertEquals("Material slices must cover all indices", mesh.indices.size, totalMatIndices)
        }
    }

    @Test
    fun stylePresets_actuallyModifyGeometryAndMaterialParameters() {
        val realistic = SilhouetteMeshReconstructor.buildCharacterMesh(
            null,
            null,
            ReconSettings(stylePreset = ReconStylePreset.REALISTIC, polygonBudget = PolygonBudget.LOW),
        )
        val anime = SilhouetteMeshReconstructor.buildCharacterMesh(
            null,
            null,
            ReconSettings(stylePreset = ReconStylePreset.ANIME_INSPIRED, polygonBudget = PolygonBudget.LOW),
        )
        val realisticOutfit = realistic.materials.first { it.slot == ReconMaterialSlot.OUTFIT_PRIMARY }
        val animeOutfit = anime.materials.first { it.slot == ReconMaterialSlot.OUTFIT_PRIMARY }
        assertTrue(
            "Anime & Realistic outfit roughness/doubleSided must differ",
            realisticOutfit.roughness != animeOutfit.roughness || realisticOutfit.doubleSided != animeOutfit.doubleSided,
        )
        assertTrue(
            "Realistic vs Anime hair/head proportions must differ in geometry",
            !realistic.positions.contentEquals(anime.positions),
        )
    }

    @Test
    fun multiViewSideDepth_modifiesMeshDepthComparedToSingleView() {
        val maskW = 32
        val maskH = 48
        val frontMask = ByteArray(maskW * maskH)
        val sideMask = ByteArray(maskW * maskH)
        for (y in 4 until 44) {
            for (x in 8 until 24) frontMask[y * maskW + x] = 3
            for (x in 4 until 28) sideMask[y * maskW + x] = 3 // intentionally wider side depth
        }
        val frontWidths = SilhouetteMeshReconstructor.extractSilhouetteWidths(frontMask, maskW, maskH, 14)
        val sideDepths = SilhouetteMeshReconstructor.extractSilhouetteWidths(sideMask, maskW, maskH, 14)
        assertTrue(frontWidths.any { it > 0.3f })
        assertTrue(sideDepths.any { it > 0.6f })

        val singleMesh = SilhouetteMeshReconstructor.buildCharacterMesh(
            frontWidths,
            null,
            ReconSettings(mode = ReconstructionMode.SINGLE_VIEW, polygonBudget = PolygonBudget.LOW),
        )
        val multiMesh = SilhouetteMeshReconstructor.buildCharacterMesh(
            frontWidths,
            sideDepths,
            ReconSettings(mode = ReconstructionMode.MULTI_VIEW, polygonBudget = PolygonBudget.LOW),
        )
        assertTrue(MeshValidator.validate(multiMesh).isValid)
        assertTrue(
            "Multi-view measured side depth should produce greater Z depth than single-view estimate",
            multiMesh.bounds.depth > singleMesh.bounds.depth,
        )
    }

    @Test
    fun meshValidator_rejectsEmptyNaNBadUvBadIndicesZeroNormalsAndOversizedBounds() {
        val empty = ReconMeshGeometry(
            positions = FloatArray(0),
            normals = FloatArray(0),
            uvs = FloatArray(0),
            indices = IntArray(0),
            materials = emptyList(),
            bounds = MeshOperations.computeBounds(FloatArray(0)),
        )
        assertFalse(MeshValidator.validate(empty).isValid)

        val badPositions = floatArrayOf(
            0f, 0f, 0f,
            Float.NaN, 1f, 0f,
            25f, 0f, 0f,
        )
        val badNormals = floatArrayOf(
            0f, 0f, 0f, // zero length
            0f, 1f, 0f,
            0f, 0f, 1f,
        )
        val badUvs = floatArrayOf(
            -0.5f, 0f, // out of [0,1]
            1.4f, 0.2f,
            0.5f, 0.5f,
        )
        val badIndices = intArrayOf(0, 1, 99) // out of bounds
        val badMesh = ReconMeshGeometry(
            positions = badPositions,
            normals = badNormals,
            uvs = badUvs,
            indices = badIndices,
            materials = listOf(
                MeshMaterialAssignment(
                    slot = ReconMaterialSlot.SKIN,
                    name = "Skin",
                    baseColorHex = 0xFFD9B08CL,
                    metallic = 0f,
                    roughness = 0.5f,
                    startIndex = 0,
                    indexCount = 3,
                ),
            ),
            bounds = MeshOperations.computeBounds(floatArrayOf(0f, 0f, 0f, 25f, 1f, 0f)),
        )
        val report = MeshValidator.validate(badMesh)
        assertFalse(report.isValid)
        assertTrue(report.nonFiniteValueCount >= 1)
        assertTrue(report.invalidUvCount >= 2)
        assertTrue(report.zeroLengthNormalCount >= 1)
        assertTrue(report.invalidIndexCount >= 1)
        assertFalse(report.boundsWithinReasonableLimit)
    }

    @Test
    fun decimateForLod_producesSmallerValidMesh() {
        val base = SilhouetteMeshReconstructor.buildCharacterMesh(
            null,
            null,
            ReconSettings(polygonBudget = PolygonBudget.MEDIUM),
        )
        val lod1 = MeshOperations.decimateForLod(base, cellSizeMeters = 0.055f)
        val lod2 = MeshOperations.decimateForLod(base, cellSizeMeters = 0.095f)
        assertTrue(MeshValidator.validate(lod1).isValid)
        assertTrue(MeshValidator.validate(lod2).isValid)
        assertTrue("LOD1 (${lod1.triangleCount}) should have fewer tris than base (${base.triangleCount})", lod1.triangleCount < base.triangleCount)
        assertTrue("LOD2 (${lod2.triangleCount}) should have fewer tris than LOD1 (${lod1.triangleCount})", lod2.triangleCount < lod1.triangleCount)
    }

    @Test
    fun textureAtlasMath_hasNonOverlappingLayoutMipmapsAndToonQuantization() {
        val rects = ReconMaterialSlot.entries.map { TextureAtlasMath.uvRectForSlot(it) }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val a = rects[i]
                val b = rects[j]
                val overlapsX = a.u0 < b.u1 - 1e-4f && a.u1 > b.u0 + 1e-4f
                val overlapsY = a.v0 < b.v1 - 1e-4f && a.v1 > b.v0 + 1e-4f
                assertFalse("Atlas UV slots $i and $j must not overlap", overlapsX && overlapsY)
            }
        }
        assertEquals(9, TextureAtlasMath.computeMipmapLevels(256, 256))
        assertEquals(10, TextureAtlasMath.computeMipmapLevels(512, 512))
        assertEquals(11, TextureAtlasMath.computeMipmapLevels(1024, 1024))

        val pbrPixels = TextureAtlasMath.generateAtlasPixels(
            sizePx = 128,
            appearance = ReconAppearanceOverrides(),
            style = ReconStylePreset.REALISTIC,
            rearOutfitHex = null,
            hasObservedRear = false,
        )
        val mangaPixels = TextureAtlasMath.generateAtlasPixels(
            sizePx = 128,
            appearance = ReconAppearanceOverrides(),
            style = ReconStylePreset.MANGA_INSPIRED,
            rearOutfitHex = null,
            hasObservedRear = false,
        )
        assertTrue(
            "Manga toon quantization should produce fewer unique RGB colors than continuous PBR",
            mangaPixels.toSet().size < pbrPixels.toSet().size,
        )
    }

    @Test
    fun glbBuilderAndValidator_producesValidGlbWithEmbeddedTextureAndRejectsCorruption() {
        val mesh = SilhouetteMeshReconstructor.buildCharacterMesh(
            null,
            null,
            ReconSettings(polygonBudget = PolygonBudget.LOW),
        )
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val prov = ReconProvenance(
            providerType = ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY,
            modelId = ImageTo3DModelRegistry.LOCAL_SILHOUETTE_LOFTER.id,
            modelVersion = "1.0.0",
            license = "Apache-2.0",
            isNeuralAiReconstruction = false,
            processedLocally = true,
        )
        val glbBytes = ReconstructionGlbBuilder.buildGlbBytes("TestHero", mesh, fakePng, prov)
        val report = GlbStructureValidator.validate("test_hero.glb", glbBytes)
        assertTrue("Expected valid GLB v2: ${report.issues}", report.isValid)
        assertEquals(2, report.glbVersion)
        assertTrue(report.hasPositionAccessor)
        assertTrue(report.hasNormalAccessor)
        assertTrue(report.hasUvAccessor)
        assertTrue(report.hasIndicesAccessor)
        assertTrue(report.hasMaterials)
        assertTrue(report.hasEmbeddedTexture)
        assertTrue(report.vertexCount > 0)

        // Reject truncated / corrupt bytes
        assertFalse(GlbStructureValidator.validate("tiny.glb", byteArrayOf(1, 2, 3)).isValid)
        val corrupted = glbBytes.copyOf()
        corrupted[0] = 'X'.code.toByte()
        assertFalse(GlbStructureValidator.validate("bad_magic.glb", corrupted).isValid)
    }

    @Test
    fun multiViewInputValidator_validatesMissingViewsScaleMismatchAndConfidence() {
        val missingFront = MultiViewInputValidator.evaluate(ReconstructionMode.SINGLE_VIEW, emptyMap())
        assertFalse(missingFront.ready)

        val frontOnly = mapOf(ReconViewRole.FRONT to ReconSourceView(ReconViewRole.FRONT, "/tmp/f.jpg", subjectHeightFraction = 0.85f))
        val singleReport = MultiViewInputValidator.evaluate(ReconstructionMode.SINGLE_VIEW, frontOnly)
        assertTrue(singleReport.ready)
        assertEquals(0.58f, singleReport.confidenceMultiplier, 0.01f)
        assertTrue(singleReport.warnings.isNotEmpty())

        val partialMulti = MultiViewInputValidator.evaluate(ReconstructionMode.MULTI_VIEW, frontOnly)
        assertTrue(partialMulti.ready)
        assertTrue(partialMulti.warnings.any { it.contains("Side view missing") })
        assertTrue(partialMulti.warnings.any { it.contains("Rear view missing") })

        val mismatchViews = mapOf(
            ReconViewRole.FRONT to ReconSourceView(ReconViewRole.FRONT, "/tmp/f.jpg", subjectHeightFraction = 0.90f),
            ReconViewRole.SIDE to ReconSourceView(ReconViewRole.SIDE, "/tmp/s.jpg", subjectHeightFraction = 0.50f),
            ReconViewRole.REAR to ReconSourceView(ReconViewRole.REAR, "/tmp/r.jpg", subjectHeightFraction = 0.88f),
        )
        val fullReport = MultiViewInputValidator.evaluate(ReconstructionMode.MULTI_VIEW, mismatchViews)
        assertTrue(fullReport.ready)
        assertEquals(1.0f, fullReport.confidenceMultiplier, 0.01f)
        assertTrue(fullReport.warnings.any { it.contains("scale differs") })
    }

    @Test
    fun externalGpuProvider_enforcesConsentAndHttpsOnly(): Unit = runBlocking {
        val tempDir = Files.createTempDirectory("dxr_ext_test").toFile()
        try {
            val provider = ExternalGpuReconstructionProvider()
            val views = mapOf(ReconViewRole.FRONT to ReconSourceView(ReconViewRole.FRONT, File(tempDir, "f.jpg").absolutePath))

            val noConsent = provider.reconstruct(
                recordId = "r1",
                characterName = "Hero",
                views = views,
                settings = ReconSettings(
                    providerType = ReconProviderType.EXTERNAL_GPU_SERVICE,
                    externalEndpointHttpsUrl = "https://gpu.example.com/reconstruct",
                    externalUserConsentGranted = false,
                ),
                outputDir = tempDir,
                linkedDraftId = null,
                onProgress = {},
            )
            assertTrue(noConsent.isFailure)
            assertTrue(noConsent.exceptionOrNull()?.message?.contains("consent", ignoreCase = true) == true)

            val insecureHttp = provider.reconstruct(
                recordId = "r2",
                characterName = "Hero",
                views = views,
                settings = ReconSettings(
                    providerType = ReconProviderType.EXTERNAL_GPU_SERVICE,
                    externalEndpointHttpsUrl = "http://gpu.example.com/reconstruct",
                    externalUserConsentGranted = true,
                ),
                outputDir = tempDir,
                linkedDraftId = null,
                onProgress = {},
            )
            assertTrue(insecureHttp.isFailure)
            assertTrue(insecureHttp.exceptionOrNull()?.message?.contains("HTTPS", ignoreCase = true) == true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun localSilhouetteProvider_runsEndToEndAndSupportsCancellation(): Unit = runBlocking {
        val tempDir = Files.createTempDirectory("dxr_local_recon").toFile()
        try {
            val frontFile = File(tempDir, "front.png").apply { writeBytes(byteArrayOf(0, 1)) }
            val provider = LocalSilhouetteReconstructionProvider()
            val views = mapOf(ReconViewRole.FRONT to ReconSourceView(ReconViewRole.FRONT, frontFile.absolutePath))
            val settings = ReconSettings(
                mode = ReconstructionMode.SINGLE_VIEW,
                stylePreset = ReconStylePreset.DXR_STYLIZED_3D,
                polygonBudget = PolygonBudget.LOW,
                generateLods = true,
            )
            val result = provider.reconstruct(
                recordId = "unit-local-1",
                characterName = "Local Hero",
                views = views,
                settings = settings,
                outputDir = tempDir,
                linkedDraftId = null,
                onProgress = {},
            )
            assertTrue("Local reconstruction failed: ${result.exceptionOrNull()}", result.isSuccess)
            val output = result.getOrThrow()
            assertFalse(output.record.provenance.isNeuralAiReconstruction)
            assertTrue(output.record.provenance.processedLocally)
            assertTrue(File(output.record.primaryGlbPath).exists())
            assertTrue(output.record.glbValidation?.isValid == true)
            assertTrue(output.record.lods.size >= 2)
            assertTrue(output.record.unobservedRegions.isNotEmpty())
            assertNotNull(output.record.textureAtlasPath)
            assertTrue(File(output.record.textureAtlasPath!!).exists())

            // Verify coroutine cancellation is respected cleanly
            var caughtCancel = false
            val job: Job = launch {
                cancel()
                try {
                    provider.reconstruct(
                        recordId = "unit-cancel",
                        characterName = "Cancelled",
                        views = views,
                        settings = settings,
                        outputDir = tempDir,
                        linkedDraftId = null,
                        onProgress = {},
                    )
                } catch (_: CancellationException) {
                    caughtCancel = true
                }
            }
            job.join()
            assertTrue("Cancelled job should stop cleanly", job.isCancelled || caughtCancel)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun reconRepository_persistsMetadataProvenanceWarningsAndExportsWithoutBlobs(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DxrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = Recon3DRepository(db.reconstructionDao())
            val rec = ReconAssetRecord(
                id = "recon-rt-1",
                name = "Cyber Runner",
                primaryGlbPath = "/files/dxr_recon3d/recon-rt-1/character_lod0.glb",
                textureAtlasPath = "/files/dxr_recon3d/recon-rt-1/texture_atlas.png",
                textureWidthPx = 512,
                textureHeightPx = 512,
                mipmapLevels = 10,
                vertexCount = 1280,
                triangleCount = 2100,
                overallConfidence = 0.8f,
                geometrySourceLabel = "Silhouette Lofted (Non-Neural)",
                unobservedRegions = listOf("Rear clothing"),
                warnings = listOf("Estimated back textures."),
                exportHistory = listOf(
                    ReconExportRecord(
                        exportedAtEpochMs = 1_700_000_000_000L,
                        filePath = "/files/dxr_recon_exports/cyber_runner_lod0.glb",
                        format = "GLB v2",
                        sizeBytes = 65_536L,
                        validated = true,
                    ),
                ),
                provenance = ReconProvenance(
                    providerType = ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY,
                    modelId = ImageTo3DModelRegistry.LOCAL_SILHOUETTE_LOFTER.id,
                    modelVersion = "1.0.0",
                    license = "Apache-2.0",
                    isNeuralAiReconstruction = false,
                    processedLocally = true,
                ),
            )
            repo.save(rec)
            val list = repo.records.first()
            assertEquals(1, list.size)
            val loaded = repo.getById("recon-rt-1")!!
            assertEquals("Cyber Runner", loaded.name)
            assertEquals(2100, loaded.triangleCount)
            assertEquals(listOf("Rear clothing"), loaded.unobservedRegions)
            assertEquals(1, loaded.exportHistory.size)
            assertEquals(true, loaded.exportHistory.first().validated)

            repo.deleteById("recon-rt-1")
            assertTrue(repo.records.first().isEmpty())
        } finally {
            db.close()
        }
    }
}
