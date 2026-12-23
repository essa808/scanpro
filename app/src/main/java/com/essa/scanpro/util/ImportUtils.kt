package com.essa.scanpro.util

import android.content.ContentResolver
import android.net.Uri
import com.essa.scanpro.data.StoragePaths
import java.io.File

object ImportUtils {

    /** Copies [uri] into a fresh tmp file; returns null (and leaves nothing behind) on failure. */
    fun copyUriToTmp(contentResolver: ContentResolver, paths: StoragePaths, uri: Uri): File? {
        val file = paths.newTmpFile("import")
        return try {
            val copied = contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
                true
            }
            if (copied == true) {
                file
            } else {
                file.delete()
                null
            }
        } catch (t: Exception) {
            file.delete()
            null
        }
    }
}
