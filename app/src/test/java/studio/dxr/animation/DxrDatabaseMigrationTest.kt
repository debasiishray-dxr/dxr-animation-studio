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
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4, DxrDatabase.MIGRATION_4_5, DxrDatabase.MIGRATION_5_6, DxrDatabase.MIGRATION_6_7, DxrDatabase.MIGRATION_7_8)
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
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4, DxrDatabase.MIGRATION_4_5, DxrDatabase.MIGRATION_5_6, DxrDatabase.MIGRATION_6_7, DxrDatabase.MIGRATION_7_8)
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
            assertEquals(6, reopened!!.projectVersion)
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
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4, DxrDatabase.MIGRATION_4_5, DxrDatabase.MIGRATION_5_6, DxrDatabase.MIGRATION_6_7, DxrDatabase.MIGRATION_7_8)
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
            assertEquals(6, reopened!!.projectVersion)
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

    @Test
    fun migration4To5_preservesPhase4SceneAndAddsAudioSummaryColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_4_5.db"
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
                `schemaVersion` INTEGER NOT NULL DEFAULT 4,
                `depthPlaneCount` INTEGER NOT NULL DEFAULT 3,
                `cameraKeyframeCount` INTEGER NOT NULL DEFAULT 0,
                `model3DCount` INTEGER NOT NULL DEFAULT 0,
                `animationClipCount` INTEGER NOT NULL DEFAULT 0,
                `hasSkeleton` INTEGER NOT NULL DEFAULT 0,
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
                'p4-proj', 'Phase 4 3D', 4, 1700000000000, 1700000005000,
                'MODE_3D', 'BALANCED', 1920, 1080, 24, 10000, NULL, '[]',
                '{"schemaVersion":4}', 4, 3, 0, 1, 1, 1
            )
            """.trimIndent(),
        )
        rawDb.version = 4
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(DxrDatabase.MIGRATION_1_2, DxrDatabase.MIGRATION_2_3, DxrDatabase.MIGRATION_3_4, DxrDatabase.MIGRATION_4_5, DxrDatabase.MIGRATION_5_6, DxrDatabase.MIGRATION_6_7, DxrDatabase.MIGRATION_7_8)
            .build()

        try {
            val repo = ProjectRepository(migratedDb.projectDao())
            val loaded = repo.getById("p4-proj")
            assertNotNull(loaded)
            assertEquals("Phase 4 3D", loaded!!.name)
            assertEquals(3, loaded.effectiveScene.audioScene.tracks.size)
            assertTrue(loaded.effectiveScene.audioScene.beatMarkers.isEmpty())
            assertEquals(studio.dxr.animation.audio.LipSyncMode.MANUAL, loaded.effectiveScene.facialTimeline.lipSyncMode)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun repositoryRoundTrip_persistsFullAudioClipsBeatsVisemesExpressionsEyesAndLipSync() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DxrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ProjectRepository(db.projectDao())
            val audioScene = studio.dxr.animation.audio.DxrAudioScene(
                clips = listOf(
                    studio.dxr.animation.audio.AudioClip(
                        id = "clip-vox",
                        assetId = "asset-vox",
                        displayName = "lead_vocal.wav",
                        localFilePath = "/tmp/lead_vocal.wav",
                        role = studio.dxr.animation.audio.AudioTrackRole.VOCAL,
                        trackId = studio.dxr.animation.audio.DxrAudioScene.VOCAL_TRACK_ID,
                        startMs = 250L,
                        trimStartMs = 100L,
                        trimEndMs = 4500L,
                        durationMs = 5000L,
                        volume = 0.85f,
                    ),
                ),
                selectedClipId = "clip-vox",
                beatMarkers = listOf(
                    studio.dxr.animation.audio.AudioBeatMarker(id = "b1", timeMs = 500L, strength = 0.9f, isManual = true),
                ),
                singingModeEnabled = true,
                singingIntensity = 0.88f,
                snapToBeats = true,
            )
            val facial = studio.dxr.animation.facial.DxrFacialTimeline(
                lipSyncMode = studio.dxr.animation.audio.LipSyncMode.AMPLITUDE,
                visemeKeyframes = listOf(
                    studio.dxr.animation.facial.VisemeKeyframe(frame = 12, viseme = studio.dxr.animation.facial.DxrViseme.A_I),
                ),
                expressionKeyframes = listOf(
                    studio.dxr.animation.facial.ExpressionKeyframe(frame = 0, expression = studio.dxr.animation.facial.UnifiedExpression.SINGING, intensity = 0.9f),
                ),
                eyeKeyframes = listOf(
                    studio.dxr.animation.facial.EyeKeyframe(frame = 6, lookX = -0.5f, blinkLeft = 1f, blinkRight = 1f),
                ),
                phonemeSegments = listOf(
                    studio.dxr.animation.facial.PhonemeSegment(phoneme = "AA", startMs = 200L, endMs = 420L),
                ),
            )
            val saved = repo.save(
                DxrProject(
                    id = "proj-p5-rt",
                    name = "Music Video v5",
                    workspaceMode = WorkspaceMode.MODE_2_5D,
                    scene = SceneData(schemaVersion = 5, audioScene = audioScene, facialTimeline = facial),
                ),
            )
            val reopened = repo.getById(saved.id)
            assertNotNull(reopened)
            assertEquals(6, reopened!!.projectVersion)
            assertEquals(1, reopened.effectiveScene.audioScene.clips.size)
            assertEquals(250L, reopened.effectiveScene.audioScene.clips.first().startMs)
            assertTrue(reopened.effectiveScene.audioScene.singingModeEnabled)
            assertEquals(studio.dxr.animation.audio.LipSyncMode.AMPLITUDE, reopened.effectiveScene.facialTimeline.lipSyncMode)
            assertEquals(1, reopened.effectiveScene.facialTimeline.visemeKeyframes.size)
            assertEquals(1, reopened.effectiveScene.facialTimeline.expressionKeyframes.size)
            assertEquals(1, reopened.effectiveScene.facialTimeline.eyeKeyframes.size)
            assertEquals(1, reopened.effectiveScene.facialTimeline.phonemeSegments.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun migration5To6_preservesPhase5SceneAndAddsCompositionSummaryColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_5_6.db"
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
                `schemaVersion` INTEGER NOT NULL DEFAULT 5,
                `depthPlaneCount` INTEGER NOT NULL DEFAULT 3,
                `cameraKeyframeCount` INTEGER NOT NULL DEFAULT 0,
                `model3DCount` INTEGER NOT NULL DEFAULT 0,
                `animationClipCount` INTEGER NOT NULL DEFAULT 0,
                `hasSkeleton` INTEGER NOT NULL DEFAULT 0,
                `audioClipCount` INTEGER NOT NULL DEFAULT 0,
                `beatMarkerCount` INTEGER NOT NULL DEFAULT 0,
                `hasLipSync` INTEGER NOT NULL DEFAULT 0,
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
                'p5-proj', 'Phase 5 Audio', 5, 1700000000000, 1700000005000,
                'MODE_2_5D', 'BALANCED', 1920, 1080, 30, 10000, NULL, '[]',
                '{"schemaVersion":5}', 5, 3, 0, 0, 0, 0, 1, 4, 1
            )
            """.trimIndent(),
        )
        rawDb.version = 5
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(
                DxrDatabase.MIGRATION_1_2,
                DxrDatabase.MIGRATION_2_3,
                DxrDatabase.MIGRATION_3_4,
                DxrDatabase.MIGRATION_4_5,
                DxrDatabase.MIGRATION_5_6,
                DxrDatabase.MIGRATION_6_7,
                DxrDatabase.MIGRATION_7_8,
            )
            .build()

        try {
            val repo = ProjectRepository(migratedDb.projectDao())
            val loaded = repo.getById("p5-proj")
            assertNotNull(loaded)
            assertEquals("Phase 5 Audio", loaded!!.name)
            assertEquals(7, loaded.effectiveScene.composition.tracks.size)
            assertTrue(loaded.effectiveScene.composition.lyrics.isEmpty())
            assertEquals(studio.dxr.animation.video.ExportResolutionPreset.P1080, loaded.effectiveScene.exportSettings.resolution)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun repositoryRoundTrip_persistsFullCompositionLyricsTransitionsEffectsAndExportSettings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DxrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ProjectRepository(db.projectDao())
            val comp = studio.dxr.animation.video.DxrComposition(
                id = "comp-mv",
                name = "Music Video Final",
                durationMs = 15_000L,
                lyrics = listOf(
                    studio.dxr.animation.video.DxrLyricCue(
                        id = "l1",
                        text = "DXR Studios Live",
                        startMs = 500L,
                        endMs = 4_000L,
                        animation = studio.dxr.animation.video.TextAnimationType.WORD_REVEAL,
                    ),
                ),
                transitions = listOf(
                    studio.dxr.animation.video.DxrTransitionSpec(
                        id = "t1",
                        type = studio.dxr.animation.video.DxrTransitionType.FADE_TO_BLACK,
                        startMs = 0L,
                        durationMs = 800L,
                    ),
                ),
                globalEffects = listOf(
                    studio.dxr.animation.video.DxrEffectSpec(
                        id = "fx1",
                        type = studio.dxr.animation.video.DxrEffectType.SPEED_LINES,
                        intensity = 0.72f,
                        keyframes = listOf(studio.dxr.animation.video.DxrEffectKeyframe(timeMs = 1000L, value = 0.9f)),
                    ),
                ),
            )
            val exp = studio.dxr.animation.video.DxrExportSettings(
                outputFileName = "my_music_video",
                resolution = studio.dxr.animation.video.ExportResolutionPreset.P720,
                fps = 24,
                quality = studio.dxr.animation.video.ExportQualityPreset.HIGH,
                includeAudio = true,
            )
            val saved = repo.save(
                DxrProject(
                    id = "proj-p6-rt",
                    name = "Music Video v6",
                    workspaceMode = WorkspaceMode.MODE_2_5D,
                    scene = SceneData(schemaVersion = 6, composition = comp, exportSettings = exp),
                ),
            )
            val reopened = repo.getById(saved.id)
            assertNotNull(reopened)
            assertEquals(6, reopened!!.projectVersion)
            assertEquals(1, reopened.effectiveScene.composition.lyrics.size)
            assertEquals("DXR Studios Live", reopened.effectiveScene.composition.lyrics.first().text)
            assertEquals(studio.dxr.animation.video.TextAnimationType.WORD_REVEAL, reopened.effectiveScene.composition.lyrics.first().animation)
            assertEquals(studio.dxr.animation.video.DxrTransitionType.FADE_TO_BLACK, reopened.effectiveScene.composition.transitions.first().type)
            assertEquals(studio.dxr.animation.video.DxrEffectType.SPEED_LINES, reopened.effectiveScene.composition.globalEffects.first().type)
            assertEquals(1, reopened.effectiveScene.composition.globalEffects.first().keyframes.size)
            assertEquals(studio.dxr.animation.video.ExportResolutionPreset.P720, reopened.effectiveScene.exportSettings.resolution)
            assertEquals(24, reopened.effectiveScene.exportSettings.fps)
        } finally {
            db.close()
        }
    }

    @Test
    fun migration6To7_preservesPhase6ProjectsAndPersistsCharacterDrafts() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_6_7.db"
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
                `schemaVersion` INTEGER NOT NULL DEFAULT 6,
                `depthPlaneCount` INTEGER NOT NULL DEFAULT 3,
                `cameraKeyframeCount` INTEGER NOT NULL DEFAULT 0,
                `model3DCount` INTEGER NOT NULL DEFAULT 0,
                `animationClipCount` INTEGER NOT NULL DEFAULT 0,
                `hasSkeleton` INTEGER NOT NULL DEFAULT 0,
                `audioClipCount` INTEGER NOT NULL DEFAULT 0,
                `beatMarkerCount` INTEGER NOT NULL DEFAULT 0,
                `hasLipSync` INTEGER NOT NULL DEFAULT 0,
                `compositionClipCount` INTEGER NOT NULL DEFAULT 0,
                `lyricCueCount` INTEGER NOT NULL DEFAULT 0,
                `effectCount` INTEGER NOT NULL DEFAULT 0,
                `lastExportStatus` TEXT NOT NULL DEFAULT 'IDLE',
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
                'p6-proj', 'Phase 6 Video', 6, 1700000000000, 1700000010000,
                'MODE_3D', 'BALANCED', 1920, 1080, 30, 12000, NULL, '[]', '', 6,
                3, 0, 1, 1, 1, 1, 4, 1, 2, 1, 1, 'SUCCEEDED'
            )
            """.trimIndent(),
        )
        rawDb.version = 6
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(
                DxrDatabase.MIGRATION_1_2,
                DxrDatabase.MIGRATION_2_3,
                DxrDatabase.MIGRATION_3_4,
                DxrDatabase.MIGRATION_4_5,
                DxrDatabase.MIGRATION_5_6,
                DxrDatabase.MIGRATION_6_7,
                DxrDatabase.MIGRATION_7_8,
            )
            .build()

        try {
            val projRepo = ProjectRepository(migratedDb.projectDao())
            val loadedProj = projRepo.getById("p6-proj")
            assertNotNull(loadedProj)
            assertEquals("Phase 6 Video", loadedProj!!.name)
            assertEquals(WorkspaceMode.MODE_3D, loadedProj.workspaceMode)

            val draftRepo = studio.dxr.animation.human2char.CharacterDraftRepository(migratedDb.characterDraftDao())
            val draft = studio.dxr.animation.human2char.CharacterDraft(
                id = "migrated-draft-1",
                name = "Migrated Character",
                spec = studio.dxr.animation.character.CustomCharacterSpec(name = "Migrated Character"),
                segmentationConfidence = 0.8f,
                poseConfidence = 0.72f,
            )
            draftRepo.save(draft)
            val drafts = draftRepo.drafts.first()
            assertEquals(1, drafts.size)
            assertEquals("Migrated Character", drafts.first().name)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun migration7To8_preservesPhase7DataAndPersistsReconstructions(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_dxr_7_8.db"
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
                `schemaVersion` INTEGER NOT NULL DEFAULT 6,
                `depthPlaneCount` INTEGER NOT NULL DEFAULT 3,
                `cameraKeyframeCount` INTEGER NOT NULL DEFAULT 0,
                `model3DCount` INTEGER NOT NULL DEFAULT 0,
                `animationClipCount` INTEGER NOT NULL DEFAULT 0,
                `hasSkeleton` INTEGER NOT NULL DEFAULT 0,
                `audioClipCount` INTEGER NOT NULL DEFAULT 0,
                `beatMarkerCount` INTEGER NOT NULL DEFAULT 0,
                `hasLipSync` INTEGER NOT NULL DEFAULT 0,
                `compositionClipCount` INTEGER NOT NULL DEFAULT 0,
                `lyricCueCount` INTEGER NOT NULL DEFAULT 0,
                `effectCount` INTEGER NOT NULL DEFAULT 0,
                `lastExportStatus` TEXT NOT NULL DEFAULT 'IDLE',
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
            CREATE TABLE IF NOT EXISTS `character_drafts` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `style` TEXT NOT NULL,
                `representationType` TEXT NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                `modifiedAtEpochMs` INTEGER NOT NULL,
                `segmentationConfidence` REAL NOT NULL,
                `poseConfidence` REAL NOT NULL,
                `glbPreviewPath` TEXT,
                `cutoutPngPath` TEXT,
                `draftJson` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO `character_drafts` VALUES (
                'p7-draft-1', 'Existing 8.1 Draft', 'MODERN_GEN_Z', 'CUTOUT_2_5D',
                1700000000000, 1700000010000, 0.88, 0.81, NULL, NULL, '{}'
            )
            """.trimIndent(),
        )
        rawDb.version = 7
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, DxrDatabase::class.java, dbName)
            .addMigrations(
                DxrDatabase.MIGRATION_1_2,
                DxrDatabase.MIGRATION_2_3,
                DxrDatabase.MIGRATION_3_4,
                DxrDatabase.MIGRATION_4_5,
                DxrDatabase.MIGRATION_5_6,
                DxrDatabase.MIGRATION_6_7,
                DxrDatabase.MIGRATION_7_8,
            )
            .build()

        try {
            val draftDao = migratedDb.characterDraftDao()
            assertEquals("Existing 8.1 Draft", draftDao.getDraftById("p7-draft-1")?.name)

            val reconRepo = studio.dxr.animation.recon3d.Recon3DRepository(migratedDb.reconstructionDao())
            val record = studio.dxr.animation.recon3d.ReconAssetRecord(
                id = "migrated-recon-1",
                name = "Migrated 3D Hero",
                primaryGlbPath = "/files/dxr_recon3d/migrated-recon-1/character_lod0.glb",
                vertexCount = 640,
                triangleCount = 920,
                overallConfidence = 0.72f,
                geometrySourceLabel = "Silhouette Lofted (Non-Neural)",
                provenance = studio.dxr.animation.recon3d.ReconProvenance(
                    providerType = studio.dxr.animation.recon3d.ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY,
                    modelId = studio.dxr.animation.recon3d.ImageTo3DModelRegistry.LOCAL_SILHOUETTE_LOFTER.id,
                    modelVersion = "1.0.0",
                    license = "Apache-2.0 + DXR internal",
                    isNeuralAiReconstruction = false,
                    processedLocally = true,
                ),
            )
            reconRepo.save(record)
            val loaded = reconRepo.getById("migrated-recon-1")
            assertNotNull(loaded)
            assertEquals("Migrated 3D Hero", loaded!!.name)
            assertEquals(920, loaded.triangleCount)
            assertEquals(false, loaded.provenance.isNeuralAiReconstruction)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
