package studio.dxr.animation.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.ProjectSerializer
import studio.dxr.animation.core.RenderMode
import studio.dxr.animation.core.WorkspaceMode

class ProjectRepository(private val dao: ProjectDao) {

    val projects: Flow<List<DxrProject>> = dao.observeAllProjects().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getById(id: String): DxrProject? = dao.getProjectById(id)?.toDomain()

    suspend fun save(project: DxrProject) {
        dao.insertProject(project.copy(modifiedAtEpochMs = System.currentTimeMillis()).toEntity())
    }

    suspend fun updateWorkspaceMode(project: DxrProject, mode: WorkspaceMode): DxrProject {
        val updated = project.copy(
            workspaceMode = mode,
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
        dao.updateProject(updated.toEntity())
        return updated
    }

    suspend fun deleteById(id: String) {
        dao.deleteProjectById(id)
    }

    private fun ProjectEntity.toDomain(): DxrProject = DxrProject(
        id = id,
        name = name,
        projectVersion = projectVersion,
        createdAtEpochMs = createdAtEpochMs,
        modifiedAtEpochMs = modifiedAtEpochMs,
        workspaceMode = runCatching { WorkspaceMode.valueOf(workspaceMode) }.getOrDefault(WorkspaceMode.MODE_2D),
        renderMode = runCatching { RenderMode.valueOf(renderMode) }.getOrDefault(RenderMode.BALANCED),
        widthPx = widthPx,
        heightPx = heightPx,
        frameRate = frameRate,
        durationMs = durationMs,
        thumbnailPath = thumbnailPath,
        assetIds = ProjectSerializer.assetIdsFromJson(assetIdsJson),
    )

    private fun DxrProject.toEntity(): ProjectEntity = ProjectEntity(
        id = id,
        name = name,
        projectVersion = projectVersion,
        createdAtEpochMs = createdAtEpochMs,
        modifiedAtEpochMs = modifiedAtEpochMs,
        workspaceMode = workspaceMode.name,
        renderMode = renderMode.name,
        widthPx = widthPx,
        heightPx = heightPx,
        frameRate = frameRate,
        durationMs = durationMs,
        thumbnailPath = thumbnailPath,
        assetIdsJson = ProjectSerializer.assetIdsToJson(assetIds),
    )
}

class AssetRepository(private val dao: AssetDao) {

    val assets: Flow<List<AssetReference>> = dao.observeAllAssets().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun save(asset: AssetReference) {
        dao.insertAsset(asset.toEntity())
    }

    suspend fun deleteById(id: String) {
        dao.deleteAssetById(id)
    }

    private fun AssetEntity.toDomain(): AssetReference = AssetReference(
        id = id,
        projectId = projectId,
        displayName = displayName,
        uriString = uriString,
        mimeType = mimeType,
        assetType = runCatching { AssetType.valueOf(assetType) }.getOrDefault(AssetType.OTHER),
        sizeBytes = sizeBytes,
        importedAtEpochMs = importedAtEpochMs,
    )

    private fun AssetReference.toEntity(): AssetEntity = AssetEntity(
        id = id,
        projectId = projectId,
        displayName = displayName,
        uriString = uriString,
        mimeType = mimeType,
        assetType = assetType.name,
        sizeBytes = sizeBytes,
        importedAtEpochMs = importedAtEpochMs,
    )
}
