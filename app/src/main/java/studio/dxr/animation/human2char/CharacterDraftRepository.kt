package studio.dxr.animation.human2char

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import studio.dxr.animation.data.CharacterDraftDao
import studio.dxr.animation.data.CharacterDraftEntity

object CharacterDraftSerializer {
    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }
    private val adapter by lazy { moshi.adapter(CharacterDraft::class.java).indent("  ") }

    fun toJson(draft: CharacterDraft): String = adapter.toJson(draft)

    fun fromJson(json: String): Result<CharacterDraft> = runCatching {
        adapter.fromJson(json) ?: error("Invalid CharacterDraft JSON")
    }
}

/**
 * Room-backed metadata repository for generated Human-to-Character drafts.
 * Only JSON metadata and file paths are stored in SQLite — NEVER large bitmaps.
 */
class CharacterDraftRepository(
    private val dao: CharacterDraftDao,
) {
    val drafts: Flow<List<CharacterDraft>> = dao.observeAllDrafts().map { rows ->
        rows.mapNotNull { row ->
            CharacterDraftSerializer.fromJson(row.draftJson).getOrNull()
        }
    }

    suspend fun getById(id: String): CharacterDraft? =
        dao.getDraftById(id)?.let { CharacterDraftSerializer.fromJson(it.draftJson).getOrNull() }

    suspend fun save(draft: CharacterDraft): CharacterDraft {
        val stamped = draft.copy(modifiedAtEpochMs = System.currentTimeMillis())
        dao.insertDraft(
            CharacterDraftEntity(
                id = stamped.id,
                name = stamped.name,
                style = stamped.spec.style.name,
                representationType = stamped.representationType.name,
                createdAtEpochMs = stamped.createdAtEpochMs,
                modifiedAtEpochMs = stamped.modifiedAtEpochMs,
                cutoutPngPath = stamped.cutoutPngPath,
                glbPreviewPath = stamped.glbPreviewPath,
                segmentationConfidence = stamped.segmentationConfidence,
                poseConfidence = stamped.poseConfidence,
                draftJson = CharacterDraftSerializer.toJson(stamped),
            ),
        )
        return stamped
    }

    suspend fun deleteById(id: String) {
        dao.deleteDraftById(id)
    }
}
