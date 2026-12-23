package studio.dxr.animation.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProjectEntity::class, AssetEntity::class],
    version = 4,
    exportSchema = false,
)
abstract class DxrDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun assetDao(): AssetDao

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

        fun getInstance(context: Context): DxrDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DxrDatabase::class.java,
                    "dxr_animation.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
