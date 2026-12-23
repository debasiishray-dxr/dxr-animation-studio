package studio.dxr.animation.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import studio.dxr.animation.animation.SceneData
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

    suspend fun save(project: DxrProject): DxrProject {
        val scene = project.scene ?: SceneData()
        val stamped = project.copy(
            projectVersion = maxOf(project.projectVersion, 6),
            modifiedAtEpochMs = System.currentTimeMillis(),
            scene = scene,
        )
        dao.insertProject(stamped.toEntity())
        return stamped
    }

    suspend fun updateWorkspaceMode(project: DxrProject, mode: WorkspaceMode): DxrProject {
        val updated = project.copy(
            workspaceMode = mode,
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
        dao.updateProject(updated.toEntity())
        return updated
    }

    suspend fun updateScene(project: DxrProject, scene: SceneData, assetIds: List<String> = project.assetIds): DxrProject {
        val updated = project.copy(
            projectVersion = maxOf(project.projectVersion, 6),
            modifiedAtEpochMs = System.currentTimeMillis(),
            assetIds = assetIds.distinct(),
            scene = scene,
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
        scene = ProjectSerializer.sceneFromJson(sceneJson),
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
        sceneJson = ProjectSerializer.sceneToJson(scene ?: SceneData()),
        schemaVersion = 6,
        depthPlaneCount = (scene?.depthPlanes?.size ?: 3),
        cameraKeyframeCount = (scene?.cameraKeyframes?.size ?: 0),
        model3DCount = (scene?.scene3D?.objects?.size ?: 0),
        animationClipCount = (scene?.scene3D?.clips?.size ?: 0),
        hasSkeleton = (scene?.scene3D?.objects?.any { it.hasSkinning || it.nodes.any { n -> n.mappedBone != null } } == true),
        audioClipCount = (scene?.audioScene?.clips?.size ?: 0),
        beatMarkerCount = (scene?.audioScene?.beatMarkers?.size ?: 0),
        hasLipSync = (scene?.facialTimeline?.let { ft ->
            ft.visemeKeyframes.isNotEmpty() || ft.phonemeSegments.isNotEmpty() || ft.lipSyncMode == studio.dxr.animation.audio.LipSyncMode.AMPLITUDE
        } == true),
        compositionClipCount = (scene?.composition?.tracks?.sumOf { it.clips.size } ?: 0),
        lyricCueCount = (scene?.composition?.lyrics?.size ?: 0),
        effectCount = (scene?.composition?.globalEffects?.size ?: 0),
        lastExportStatus = "IDLE",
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
        localFilePath = localFilePath,
        widthPx = widthPx,
        heightPx = heightPx,
        hasAlpha = hasAlpha,
        contentHash = contentHash,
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
        localFilePath = localFilePath,
        widthPx = widthPx,
        heightPx = heightPx,
        hasAlpha = hasAlpha,
        contentHash = contentHash,
    )
}
