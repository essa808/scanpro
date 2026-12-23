package com.essa.scanpro.export

import android.content.Context
import android.graphics.Bitmap
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.imaging.PageRenderer
import com.essa.scanpro.pdf.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Renders pages through [PageRenderer] (same pipeline and print budget as the PDF export, so the
 * signature is stamped on top) and writes one JPEG per page into a directory.
 */
object ImageExporter {

    /** Single page: `<base>.jpg`; several pages: `<base>-1.jpg`, `<base>-2.jpg`, ... */
    fun pageName(base: String, index: Int, total: Int): String =
        if (total <= 1) "$base.jpg" else "$base-${index + 1}.jpg"

    /**
     * First stem in [directory] for which none of the [count] output names exists, so an earlier
     * export is never overwritten: "doc", then "doc (2)", "doc (3)", ...
     */
    fun uniqueStem(directory: File, baseName: String, count: Int): String {
        var suffix = 1
        while (true) {
            val candidate = if (suffix == 1) baseName else "$baseName ($suffix)"
            val taken = (0 until count).any { index ->
                File(directory, pageName(candidate, index, count)).exists()
            }
            if (!taken) return candidate
            suffix++
        }
    }

    /**
     * Writes every page as its own JPEG ([quality] 0-100) and returns the files in page order.
     * A page that cannot be rendered or encoded fails the whole export and removes the files
     * already written, so no partial set is left behind.
     */
    suspend fun export(
        context: Context,
        pages: List<PageEntity>,
        directory: File,
        baseName: String,
        quality: Int
    ): List<File> = withContext(Dispatchers.IO) {
        val total = pages.size
        val stem = uniqueStem(directory, baseName, total)
        val written = ArrayList<File>(total)
        try {
            directory.mkdirs()
            pages.forEachIndexed { index, page ->
                currentCoroutineContext().ensureActive()
                val bitmap: Bitmap =
                    PageRenderer.render(context, page, PdfExporter.RENDER_MAX_DIM, upscale = true)
                        ?: throw IllegalStateException("Page ${page.id} could not be rendered")
                val file = File(directory, pageName(stem, index, total))
                try {
                    file.outputStream().use { stream ->
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                            "Could not encode page ${page.id} as JPEG"
                        }
                    }
                } catch (t: Throwable) {
                    file.delete()
                    throw t
                } finally {
                    bitmap.recycle()
                }
                written.add(file)
            }
            written
        } catch (t: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) {
                written.forEach { it.delete() }
            }
            throw t
        }
    }
}
