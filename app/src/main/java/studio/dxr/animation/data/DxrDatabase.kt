package studio.dxr.animation.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        AssetEntity::class,
        CharacterDraftEntity::class,
        ReconstructionEntity::class,
    ],
    version = 8,
    exportSchema = false,
)
abstract class DxrDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun assetDao(): AssetDao
    abstract fun characterDraftDao(): CharacterDraftDao
    abstract fun reconstructionDao(): ReconstructionDao

    companion object {
        @Volatile
        private var INSTANCE: DxrDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN sceneJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE projects ADD COLUMN schemaVersion INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE assets ADD COLUMN localFilePath TEXT")
                db.execSQL("ALTER TABLE assets ADD COLUMN widthPx INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE assets ADD COLUMN heightPx INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE assets ADD COLUMN hasAlpha INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE assets ADD COLUMN contentHash TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN depthPlaneCount INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE projects ADD COLUMN cameraKeyframeCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE projects SET schemaVersion = 3")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN model3DCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN animationClipCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN hasSkeleton INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE projects SET schemaVersion = 4")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN audioClipCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN beatMarkerCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN hasLipSync INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE projects SET schemaVersion = 5")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN compositionClipCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN lyricCueCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN effectCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN lastExportStatus TEXT NOT NULL DEFAULT 'IDLE'")
                db.execSQL("UPDATE projects SET schemaVersion = 6")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `character_drafts` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `style` TEXT NOT NULL,
                        `representationType` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `modifiedAtEpochMs` INTEGER NOT NULL,
                        `cutoutPngPath` TEXT,
                        `glbPreviewPath` TEXT,
                        `segmentationConfidence` REAL NOT NULL,
                        `poseConfidence` REAL NOT NULL,
                        `draftJson` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reconstructions` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `stylePreset` TEXT NOT NULL,
                        `providerType` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `primaryGlbPath` TEXT NOT NULL,
                        `textureAtlasPath` TEXT,
                        `vertexCount` INTEGER NOT NULL,
                        `triangleCount` INTEGER NOT NULL,
                        `overallConfidence` REAL NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `modifiedAtEpochMs` INTEGER NOT NULL,
                        `recordJson` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        fun getInstance(context: Context): DxrDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DxrDatabase::class.java,
                    "dxr_animation.db",
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                    )
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
