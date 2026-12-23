package studio.dxr.animation

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.CameraAnimatableProperty
import studio.dxr.animation.animation.CameraKeyframe
import studio.dxr.animation.animation.DepthPlaneCategory
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.DxrCamera
import studio.dxr.animation.animation.DxrDepthPlane
import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.LayerType
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.PropertyKeyframe
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.data.AssetRepository
import studio.dxr.animation.data.DxrDatabase
import studio.dxr.animation.data.ProjectRepository

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DxrDatabaseMigrationTest {

    @Test
    fun migration1To3_preservesExistingPhase1ProjectsAndAssets() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_1_3.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `projects` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `projectVersion` INTEGER NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                `modifiedAtEpochMs` INTEGER NOT NULL,
                `workspaceMode` TEXT NOT NULL,
                `renderMode` TEXT NOT NULL,
                `widthPx` INTEGER NOT NULL,
                `heightPx` INTEGER NOT NULL,
                `frameRate` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `thumbnailPath` TEXT,
                `assetIdsJson` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `assets` (
                `id` TEXT NOT NULL,
                `projectId` TEXT,
                `displayName` TEXT NOT NULL,
                `uriString` TEXT NOT NULL,
                `mimeType` TEXT NOT NULL,
                `assetType` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `importedAtEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO `projects` VALUES (
                'legacy-p1', 'Legacy Hero', 1, 1700000000000, 1700000001000,
                'MODE_2D', 'BALANCED', 1920, 1080, 24, 10000, NULL, '["legacy-a1"]'
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO `assets` VALUES (
                'legacy-a1', 'legacy-p1', 'hero.png', 'content://legacy/1', 'image/png',
                'IMAGE', 4096, 1700000000500
            )
            """.trimIndent(),
        )
        rawDb.version = 1
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4)
            .build()

        try {
            val projectRepo = ProjectRepository(migratedDb.projectDao())
            val assetRepo = AssetRepository(migratedDb.assetDao())

            val loadedProject = projectRepo.getById("legacy-p1")
            assertNotNull(loadedProject)
            assertEquals("Legacy Hero", loadedProject!!.name)
            assertEquals(listOf("legacy-a1"), loadedProject.assetIds)
            assertTrue(loadedProject.effectiveScene.layers.isEmpty())
            assertEquals(3, loadedProject.effectiveScene.depthPlanes.size)

            val loadedAssets = assetRepo.assets.first()
            assertEquals(1, loadedAssets.size)
            assertEquals("hero.png", loadedAssets.first().displayName)
            assertEquals(null, loadedAssets.first().localFilePath)
            assertEquals(0, loadedAssets.first().widthPx)
            assertEquals(false, loadedAssets.first().hasAlpha)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun migration2To3_preservesPhase2SceneAndAddsDefaultDepthPlanes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_2_3.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val phase2SceneJson = """
            {
              "schemaVersion": 2,
              "layers": [
                {
                  "id": "p2-head",
                  "name": "Head",
                  "posX": 960,
                  "posY": 540,
                  "rotationDeg": 10,
                  "scaleX": 1,
                  "scaleY": 1,
                  "pivotX": 0.5,
                  "pivotY": 0.85,
                  "width": 160,
                  "height": 180,
                  "opacity": 1,
                  "isVisible": true,
                  "isLocked": false,
                  "zOrder": 2,
                  "layerType": "PUPPET_PART",
                  "puppetPart": "HEAD",
                  "depthOffset": 12
                }
              ],
              "keyframes": [],
              "playbackStartFrame": 0,
              "loopPlayback": true,
              "backgroundColorHex": 4278979602,
              "activeExpression": "NEUTRAL",
              "activeMouth": "NEUTRAL"
            }
        """.trimIndent().replace("'", "''")

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `projects` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `projectVersion` INTEGER NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                `modifiedAtEpochMs` INTEGER NOT NULL,
                `workspaceMode` TEXT NOT NULL,
                `renderMode` TEXT NOT NULL,
                `widthPx` INTEGER NOT NULL,
                `heightPx` INTEGER NOT NULL,
                `frameRate` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `thumbnailPath` TEXT,
                `assetIdsJson` TEXT NOT NULL,
                `sceneJson` TEXT NOT NULL DEFAULT '',
                `schemaVersion` INTEGER NOT NULL DEFAULT 2,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `assets` (
                `id` TEXT NOT NULL,
                `projectId` TEXT,
                `displayName` TEXT NOT NULL,
                `uriString` TEXT NOT NULL,
                `mimeType` TEXT NOT NULL,
                `assetType` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `importedAtEpochMs` INTEGER NOT NULL,
                `localFilePath` TEXT,
                `widthPx` INTEGER NOT NULL DEFAULT 0,
                `heightPx` INTEGER NOT NULL DEFAULT 0,
                `hasAlpha` INTEGER NOT NULL DEFAULT 0,
                `contentHash` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO `projects` VALUES (
                'p2-proj', 'Phase 2 Puppet', 2, 1700000000000, 1700000005000,
                'MODE_2D', 'BALANCED', 1920, 1080, 24, 10000, NULL, '[]',
                '$phase2SceneJson', 2
            )
            """.trimIndent(),
        )
        rawDb.version = 2
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4)
            .build()

        try {
            val repo = ProjectRepository(migratedDb.projectDao())
            val loaded = repo.getById("p2-proj")
            assertNotNull(loaded)
            assertEquals("Phase 2 Puppet", loaded!!.name)
            assertEquals(1, loaded.effectiveScene.layers.size)
            assertEquals("p2-head", loaded.effectiveScene.layers.first().id)
            assertEquals(12f, loaded.effectiveScene.layers.first().depthOffset, 0.001f)
            assertEquals(DxrDepthPlane.MIDGROUND_ID, loaded.effectiveScene.layers.first().planeId)
            assertEquals(DxrBlendMode.NORMAL, loaded.effectiveScene.layers.first().blendMode)
            assertEquals(3, loaded.effectiveScene.depthPlanes.size)
            assertTrue(loaded.effectiveScene.cameraKeyframes.isEmpty())
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun repositoryRoundTrip_persistsFull25DScenePlanesCameraKeyframesAndAssetMetadata() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DxrDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val projectRepo = ProjectRepository(db.projectDao())
            val assetRepo = AssetRepository(db.assetDao())

            val asset = AssetReference(
                id = "img-head",
                projectId = "proj-rt",
                displayName = "head_clean.png",
                uriString = "file:///managed/head_clean.png",
                mimeType = "image/png",
                assetType = AssetType.IMAGE,
                sizeBytes = 12345L,
                localFilePath = "/data/user/0/studio.dxr.animation/files/assets/abc.png",
                widthPx = 512,
                heightPx = 512,
                hasAlpha = true,
                contentHash = "sha256-abc",
            )
            assetRepo.save(asset)

            val planes = DxrDepthPlane.defaultPlanes() + DxrDepthPlane(
                id = "plane_fx",
                name = "Atmosphere",
                category = DepthPlaneCategory.CUSTOM,
                baseDepthZ = 180f,
                opacity = 0.72f,
                parallaxMultiplier = 1.25f,
                sortOrder = 3,
            )

            val scene = SceneData(
                schemaVersion = 3,
                layers = listOf(
                    SceneLayer(id = "root", name = "Root", layerType = LayerType.GROUP_ROOT, puppetPart = PuppetPartType.ROOT),
                    SceneLayer(
                        id = "head",
                        name = "Head",
                        parentId = "root",
                        assetId = asset.id,
                        layerType = LayerType.PUPPET_PART,
                        puppetPart = PuppetPartType.HEAD,
                        planeId = "plane_fx",
                        blendMode = DxrBlendMode.SCREEN,
                        depthOffset = 35f,
                        pivotX = 0.5f,
                        pivotY = 0.85f,
                        rotationDeg = -12f,
                        zOrder = 3,
                    ),
                ),
                keyframes = listOf(
                    PropertyKeyframe(
                        layerId = "head",
                        property = AnimatableProperty.Z_DEPTH,
                        frame = 24,
                        value = 120f,
                        interpolation = InterpolationMode.EASE_OUT,
                    ),
                ),
                playbackStartFrame = 4,
                playbackEndFrame = 60,
                loopPlayback = false,
                activeExpression = FacialExpressionState.SURPRISED,
                activeMouth = MouthState.SINGING,
                depthPlanes = planes,
                camera = DxrCamera(
                    posX = -45f,
                    posY = 20f,
                    posZ = 90f,
                    zoom = 1.28f,
                    rotationDeg = -2f,
                    focalDistance = 950f,
                    perspectiveStrength = 0.9f,
                    parallaxStrength = 1.15f,
                    manualParallaxOffsetX = 12f,
                    manualParallaxOffsetY = -8f,
                    scaleWithDepth = true,
                ),
                cameraKeyframes = listOf(
                    CameraKeyframe(
                        property = CameraAnimatableProperty.POS_X,
                        frame = 0,
                        value = -100f,
                        interpolation = InterpolationMode.EASE_IN_OUT,
                    ),
                    CameraKeyframe(
                        property = CameraAnimatableProperty.POS_X,
                        frame = 48,
                        value = 100f,
                        interpolation = InterpolationMode.LINEAR,
                    ),
                ),
                depthEnabled = true,
            )

            val saved = projectRepo.save(
                DxrProject(
                    id = "proj-rt",
                    name = "Round Trip 2.5D",
                    workspaceMode = WorkspaceMode.MODE_2_5D,
                    frameRate = 24,
                    assetIds = listOf(asset.id),
                    scene = scene,
                ),
            )

            val reopened = projectRepo.getById(saved.id)
            assertNotNull(reopened)
            assertEquals(4, reopened!!.projectVersion)
            assertEquals(WorkspaceMode.MODE_2_5D, reopened.workspaceMode)
            assertEquals(scene, reopened.effectiveScene)

            val reopenedAssets = assetRepo.assets.first()
            assertEquals(1, reopenedAssets.size)
            assertEquals(asset, reopenedAssets.first())
        } finally {
            db.close()
        }
    }

    @Test
    fun migration3To4_preservesPhase3SceneAndAdds3DSummaryColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_3_4.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `projects` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `projectVersion` INTEGER NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                `modifiedAtEpochMs` INTEGER NOT NULL,
                `workspaceMode` TEXT NOT NULL,
                `renderMode` TEXT NOT NULL,
                `widthPx` INTEGER NOT NULL,
                `heightPx` INTEGER NOT NULL,
                `frameRate` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `thumbnailPath` TEXT,
                `assetIdsJson` TEXT NOT NULL,
                `sceneJson` TEXT NOT NULL DEFAULT '',
                `schemaVersion` INTEGER NOT NULL DEFAULT 3,
                `depthPlaneCount` INTEGER NOT NULL DEFAULT 3,
                `cameraKeyframeCount` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `assets` (
                `id` TEXT NOT NULL,
                `projectId` TEXT,
                `displayName` TEXT NOT NULL,
                `uriString` TEXT NOT NULL,
                `mimeType` TEXT NOT NULL,
                `assetType` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `importedAtEpochMs` INTEGER NOT NULL,
                `localFilePath` TEXT,
                `widthPx` INTEGER NOT NULL DEFAULT 0,
                `heightPx` INTEGER NOT NULL DEFAULT 0,
                `hasAlpha` INTEGER NOT NULL DEFAULT 0,
                `contentHash` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO `projects` VALUES (
                'p3-proj', 'Phase 3 Parallax', 3, 1700000000000, 1700000005000,
                'MODE_2_5D', 'BALANCED', 1920, 1080, 24, 10000, NULL, '[]',
                '{"schemaVersion":3,"depthEnabled":true}', 3, 3, 2
            )
            """.trimIndent(),
        )
        rawDb.version = 3
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4)
            .build()

        try {
            val repo = ProjectRepository(migratedDb.projectDao())
            val loaded = repo.getById("p3-proj")
            assertNotNull(loaded)
            assertEquals("Phase 3 Parallax", loaded!!.name)
            assertEquals(WorkspaceMode.MODE_2_5D, loaded.workspaceMode)
            assertTrue(loaded.effectiveScene.scene3D.objects.isEmpty())
            assertTrue(loaded.effectiveScene.scene3D.lights.isNotEmpty())
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun repositoryRoundTrip_persistsFull3DSceneObjectsRigFacialClipsAndLights() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DxrDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val projectRepo = ProjectRepository(db.projectDao())
            val clip = studio.dxr.animation.d3.Dxr3DAnimationEvaluator.createPresetClip(
                studio.dxr.animation.d3.ClipPresetType.HAND_WAVE,
                fps = 24,
            )
            val scene3D = studio.dxr.animation.d3.Dxr3DScene(
                objects = listOf(
                    studio.dxr.animation.d3.Dxr3DSceneObject(
                        id = "obj_hero",
                        name = "Hero GLB",
                        localFilePath = "/tmp/hero.glb",
                        posX = 0.5f,
                        rotYDeg = 35f,
                        hasSkinning = true,
                        hasInverseBindMatrices = true,
                        skeletonPose = studio.dxr.animation.d3.SkeletonPose().withBoneTransform(
                            studio.dxr.animation.d3.HumanoidBone.HEAD,
                            studio.dxr.animation.d3.BoneTransform(rotYDeg = 22f),
                        ),
                        facialState = studio.dxr.animation.d3.FacialAnimationState3D(
                            weights = mapOf(studio.dxr.animation.d3.FacialControlChannel.SMILE.name to 0.85f),
                            activePreset = studio.dxr.animation.d3.FacialPreset3D.HAPPY,
                        ),
                    ),
                ),
                selectedObjectId = "obj_hero",
                selectedBone = studio.dxr.animation.d3.HumanoidBone.HEAD,
                clips = listOf(clip),
                activeClipId = clip.id,
                qualityPreset = studio.dxr.animation.d3.Dxr3DQualityPreset.STUDIO,
            )
            val saved = projectRepo.save(
                DxrProject(
                    id = "proj-3d-rt",
                    name = "3D Studio Scene",
                    workspaceMode = WorkspaceMode.MODE_3D,
                    scene = SceneData(schemaVersion = 4, scene3D = scene3D),
                ),
            )
            val reopened = projectRepo.getById(saved.id)
            assertNotNull(reopened)
            assertEquals(4, reopened!!.projectVersion)
            assertEquals(WorkspaceMode.MODE_3D, reopened.workspaceMode)
            assertEquals(1, reopened.effectiveScene.scene3D.objects.size)
            assertEquals(22f, reopened.effectiveScene.scene3D.objects.first().skeletonPose.transformFor(studio.dxr.animation.d3.HumanoidBone.HEAD).rotYDeg, 0.01f)
            assertEquals(0.85f, reopened.effectiveScene.scene3D.objects.first().facialState.weightOf(studio.dxr.animation.d3.FacialControlChannel.SMILE), 0.01f)
            assertEquals(clip.id, reopened.effectiveScene.scene3D.activeClipId)
            assertEquals(studio.dxr.animation.d3.Dxr3DQualityPreset.STUDIO, reopened.effectiveScene.scene3D.qualityPreset)
        } finally {
            db.close()
        }
    }
}
