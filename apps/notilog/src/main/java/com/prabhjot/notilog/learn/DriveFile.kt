package com.prabhjot.notilog.learn

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * The file in Google Drive, reached through Android's own file picker: the owner picks the spot once and
 * the app may only touch that one file. No Google sign-in, no access to the rest of Drive.
 */
object DriveFile {
    fun choose(context: Context, uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val prefs = LearnPrefs(context)
        prefs.fileUri?.takeIf { it != uri }?.let { runCatching { context.contentResolver.releasePersistableUriPermission(it, flags) } }
        context.contentResolver.takePersistableUriPermission(uri, flags)
        prefs.fileUri = uri
        prefs.savedAt = 0
        prefs.pendingSave = true
    }

    fun isDrive(uri: Uri?) = uri?.authority?.startsWith("com.google.android.apps.docs") == true

    /** Rebuilds the file and overwrites it. Returns null when saved, or what went wrong. */
    @Synchronized
    fun save(context: Context): String? {
        val prefs = LearnPrefs(context)
        val uri = prefs.fileUri ?: return null
        val text = ProfileFile.render(LearnStore.get(context).facts().first, LearnStore.today())
        return try {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("The file can't be opened")
            out.use { it.write(text.toByteArray()) }
            prefs.savedAt = System.currentTimeMillis()
            prefs.pendingSave = false
            null
        } catch (e: Exception) {
            prefs.pendingSave = true
            if (e is SecurityException || e is java.io.FileNotFoundException) "The file was moved or deleted. Choose a place for it again."
            else "Couldn't save the file yet. It will try again."
        }
    }
}
