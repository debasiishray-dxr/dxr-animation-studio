package studio.dxr.animation

import android.app.Application
import studio.dxr.animation.data.AssetRepository
import studio.dxr.animation.data.DxrDatabase
import studio.dxr.animation.data.ProjectRepository

class DxrApplication : Application() {
    val database: DxrDatabase by lazy { DxrDatabase.getInstance(this) }
    val projectRepository: ProjectRepository by lazy { ProjectRepository(database.projectDao()) }
    val assetRepository: AssetRepository by lazy { AssetRepository(database.assetDao()) }
}
