package studio.dxr.animation.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val projectVersion: Int,
    val createdAtEpochMs: Long,
    val modifiedAtEpochMs: Long,
    val workspaceMode: String,
    val renderMode: String,
    val widthPx: Int,
    val heightPx: Int,
    val frameRate: Int,
    val durationMs: Long,
    val thumbnailPath: String?,
    val assetIdsJson: String,
    val sceneJson: String = "",
    val schemaVersion: Int = 6,
    val depthPlaneCount: Int = 3,
    val cameraKeyframeCount: Int = 0,
    val model3DCount: Int = 0,
    val animationClipCount: Int = 0,
    val hasSkeleton: Boolean = false,
    val audioClipCount: Int = 0,
    val beatMarkerCount: Int = 0,
    val hasLipSync: Boolean = false,
    val compositionClipCount: Int = 0,
    val lyricCueCount: Int = 0,
    val effectCount: Int = 0,
    val lastExportStatus: String = "IDLE",
)

@Entity(tableName = "assets")
data class AssetEntity(
    @PrimaryKey val id: String,
    val projectId: String?,
    val displayName: String,
    val uriString: String,
    val mimeType: String,
    val assetType: String,
    val sizeBytes: Long,
    val importedAtEpochMs: Long,
    val localFilePath: String? = null,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val hasAlpha: Boolean = false,
    val contentHash: String? = null,
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY modifiedAtEpochMs DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ProjectEntity)

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProjectById(id: String)
}

@Dao
interface AssetDao {
    @Query("SELECT * FROM assets ORDER BY importedAtEpochMs DESC")
    fun observeAllAssets(): Flow<List<AssetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAsset(asset: AssetEntity)

    @Query("DELETE FROM assets WHERE id = :id")
    suspend fun deleteAssetById(id: String)
}
