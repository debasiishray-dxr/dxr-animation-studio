package studio.dxr.animation.recon3d

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import studio.dxr.animation.data.ReconstructionDao
import studio.dxr.animation.data.ReconstructionEntity

object ReconAssetSerializer {
    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }
    private val adapter by lazy { moshi.adapter(ReconAssetRecord::class.java).indent("  ") }

    fun toJson(record: ReconAssetRecord): String = adapter.toJson(record)

    fun fromJson(json: String): Result<ReconAssetRecord> = runCatching {
        adapter.fromJson(json) ?: error("Invalid ReconAssetRecord JSON")
    }
}

/**
 * Room-backed metadata repository for Phase 8.2 3D character reconstructions.
 * Only structured metadata, provenance, settings, warnings, export history, and file paths
 * are persisted in SQLite — NEVER large meshes, textures, or photographs.
 */
class Recon3DRepository(
    private val dao: ReconstructionDao,
) {
    val records: Flow<List<ReconAssetRecord>> = dao.observeAllReconstructions().map { rows ->
        rows.mapNotNull { row ->
            ReconAssetSerializer.fromJson(row.recordJson).getOrNull()
        }
    }

    suspend fun getById(id: String): ReconAssetRecord? =
        dao.getReconstructionById(id)?.let { ReconAssetSerializer.fromJson(it.recordJson).getOrNull() }

    suspend fun save(record: ReconAssetRecord): ReconAssetRecord {
        val stamped = record.copy(modifiedAtEpochMs = System.currentTimeMillis())
        dao.insertReconstruction(
            ReconstructionEntity(
                id = stamped.id,
                name = stamped.name,
                mode = stamped.settings.mode.name,
                stylePreset = stamped.settings.stylePreset.name,
                providerType = stamped.provenance.providerType.name,
                modelId = stamped.provenance.modelId,
                primaryGlbPath = stamped.primaryGlbPath,
                textureAtlasPath = stamped.textureAtlasPath,
                vertexCount = stamped.vertexCount,
                triangleCount = stamped.triangleCount,
                overallConfidence = stamped.overallConfidence,
                createdAtEpochMs = stamped.createdAtEpochMs,
                modifiedAtEpochMs = stamped.modifiedAtEpochMs,
                recordJson = ReconAssetSerializer.toJson(stamped),
            ),
        )
        return stamped
    }

    suspend fun deleteById(id: String) {
        dao.deleteReconstructionById(id)
    }
}
