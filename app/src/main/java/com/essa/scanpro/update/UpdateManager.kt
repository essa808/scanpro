package com.essa.scanpro.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 5

    /** Returns the newer release, or null when the app is already up to date. Throws on network errors. */
    suspend fun fetchLatest(currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = open(UpdateChecker.LATEST_RELEASE_URL)
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            UpdateChecker.parseRelease(body, currentVersion)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "updates").apply { mkdirs() }
            val target = File(dir, UpdateChecker.ASSET_NAME)
            val part = File(dir, "download.part")
            val connection = open(info.downloadUrl)
            try {
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                val total = connection.contentLengthLong
                var copied = 0L
                var lastPercent = -1
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (total > 0) {
                                val percent = (copied * 100 / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
                if (total > 0 && copied != total) throw IOException("Truncated download")
                if (part.length() < 1024L) throw IOException("Empty download")
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) throw IOException("Cannot move download")
                target
            } finally {
                connection.disconnect()
                if (part.exists()) part.delete()
            }
        }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Opens a connection following redirects manually so GitHub's asset redirects work on all APIs. */
    private fun open(url: String): HttpURLConnection {
        var current = URL(url)
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "ScanPro")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrEmpty() || redirects >= MAX_REDIRECTS) {
                    throw IOException("Bad redirect")
                }
                current = URL(current, location)
                redirects++
                continue
            }
            return connection
        }
    }
}
