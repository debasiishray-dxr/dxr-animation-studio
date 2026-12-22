package studio.dxr.animation.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Coordinates Android Storage Access Framework (SAF) metadata inspection
 * and app-private project directory paths without requesting broad storage permissions.
 */
object FileStorageManager {

    data class SafDocumentInfo(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
    )

    fun inspectDocument(context: Context, uri: Uri): SafDocumentInfo {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment ?: "imported_asset"
        var sizeBytes = 0L

        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx)
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
        }

        val mimeType = resolver.getType(uri) ?: "application/octet-stream"
        return SafDocumentInfo(displayName = displayName, mimeType = mimeType, sizeBytes = sizeBytes)
    }

    fun tryTakePersistableReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    suspend fun readUtf8Text(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                } ?: error("Unable to open document input stream")
            }
        }

    suspend fun writeUtf8Text(context: Context, uri: Uri, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(content)
                } ?: error("Unable to open document output stream")
                Unit
            }
        }

    fun getProjectFolder(context: Context, projectId: String): File =
        File(File(context.filesDir, "dxr_projects"), projectId).apply { mkdirs() }
}
