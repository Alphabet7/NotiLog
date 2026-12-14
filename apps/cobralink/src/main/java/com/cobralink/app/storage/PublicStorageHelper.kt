package com.cobralink.app.storage

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

data class PublicSaveResult(
    val success: Boolean,
    val fileName: String,
    val displayPath: String,
    val uri: Uri? = null,
    val error: String? = null
)

/**
 * Saves downloaded PSOC .bin logs, decoded .csv telemetry files, and debug .txt reports
 * directly to the public `Downloads/CobraLink/` folder (zero extra permissions on Android 10+)
 * and opens that folder directly in Android's file manager.
 */
object PublicStorageHelper {

    const val SUBFOLDER_NAME = "CobraLink"
    const val DISPLAY_FOLDER = "Downloads/$SUBFOLDER_NAME"

    fun saveToPublicDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): PublicSaveResult {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER_NAME/"

                // Delete any existing file with the exact same name in Downloads/CobraLink to avoid (1) duplicates
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
                val selectionArgs = arrayOf(fileName, relPath)
                try {
                    resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, selection, selectionArgs)
                } catch (_: Exception) {
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return PublicSaveResult(false, fileName, "$DISPLAY_FOLDER/$fileName", error = "MediaStore insert returned null")

                resolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: return PublicSaveResult(false, fileName, "$DISPLAY_FOLDER/$fileName", error = "Failed to open MediaStore output stream")

                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)

                PublicSaveResult(
                    success = true,
                    fileName = fileName,
                    displayPath = "$DISPLAY_FOLDER/$fileName",
                    uri = uri
                )
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    SUBFOLDER_NAME
                ).apply { mkdirs() }
                val outFile = File(dir, fileName)
                outFile.writeBytes(bytes)
                PublicSaveResult(
                    success = true,
                    fileName = fileName,
                    displayPath = "$DISPLAY_FOLDER/$fileName",
                    uri = Uri.fromFile(outFile)
                )
            }
        } catch (e: Exception) {
            PublicSaveResult(
                success = false,
                fileName = fileName,
                displayPath = "$DISPLAY_FOLDER/$fileName",
                error = e.message ?: e.javaClass.simpleName
            )
        }
    }

    /**
     * Opens `Downloads/CobraLink` directly in the system Files app / file explorer,
     * falling back cleanly to the Android Downloads viewer if a specific OEM documents UI
     * doesn't accept direct subfolder URIs.
     */
    fun openCobraLinkDownloadsFolder(context: Context): Boolean {
        // Attempt 1: Direct DocumentsUI URI pointing straight at Internal Storage/Download/CobraLink
        val directIntents = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                val docUri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:Download/$SUBFOLDER_NAME"
                )
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW).apply {
                val rootUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2F$SUBFOLDER_NAME")
                setDataAndType(rootUri, "vnd.android.document/directory")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        for (intent in directIntents) {
            try {
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    return true
                }
            } catch (_: Exception) {
            }
        }

        // Last-resort fallback without resolveActivity check (in case of Android 11+ package visibility filtering)
        return try {
            context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }
}
