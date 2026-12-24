package studio.dxr.animation

import android.app.Application
import studio.dxr.animation.data.AssetRepository
import studio.dxr.animation.data.DxrDatabase
import studio.dxr.animation.data.ProjectRepository
import studio.dxr.animation.human2char.CharacterDraftRepository
import studio.dxr.animation.recon3d.Recon3DRepository

class DxrApplication : Application() {
    val database: DxrDatabase by lazy { DxrDatabase.getInstance(this) }
    val projectRepository: ProjectRepository by lazy { ProjectRepository(database.projectDao()) }
    val assetRepository: AssetRepository by lazy { AssetRepository(database.assetDao()) }
    val characterDraftRepository: CharacterDraftRepository by lazy {
        CharacterDraftRepository(database.characterDraftDao())
    }
    val recon3DRepository: Recon3DRepository by lazy {
        Recon3DRepository(database.reconstructionDao())
    }
}
