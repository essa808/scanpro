package com.essa.scanpro.pdf

import android.content.Context
import android.graphics.Bitmap
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.imaging.PageRenderer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Renders pages through [PageRenderer] (decode -> rotate -> crop -> filter) and writes them into
 * a PDF, one page per rendered bitmap.
 */
/** The PDF revision-6 password rules rejected the password (e.g. mixed Arabic + Latin). */
class PasswordRejectedException(message: String?) : Exception(message)

object PdfExporter {

    /**
     * Longest side each page is rendered at. 2000 px keeps an A4 page around 170 dpi, which stays
     * readable without inflating the file the way a full sensor frame would.
     */
    const val RENDER_MAX_DIM = 2000

    private const val A4_WIDTH = 595f
    private const val A4_HEIGHT = 842f

    // PDFBox-Android loads fonts/resources from its own assets and needs a Context once, before
    // its first use. Guarded here so no caller has to sequence that itself.
    @Volatile
    private var resourcesReady = false

    private fun ensureResources(context: Context) {
        if (resourcesReady) return
        synchronized(this) {
            if (resourcesReady) return
            PDFBoxResourceLoader.init(context.applicationContext)
            resourcesReady = true
        }
    }

    /**
     * First free `<baseName>.<extension>` in [directory]: an existing file is never overwritten,
     * the new one gets a " (2)", " (3)", ... suffix instead. The caller still owns name sanitising.
     */
    fun uniqueOutput(directory: File, baseName: String, extension: String = "pdf"): File {
        val first = File(directory, "$baseName.$extension")
        if (!first.exists()) return first
        var index = 2
        while (true) {
            val candidate = File(directory, "$baseName ($index).$extension")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    /**
     * Writes [pages] to [output] and returns it.
     *
     * A page that cannot be rendered fails the whole export instead of being skipped, so a PDF
     * never silently loses pages. Every intermediate bitmap is recycled in a `finally`, and a
     * failure (cancellation included) removes the `.part` side file; [output] itself is only
     * renamed into place after a complete save.
     */
    suspend fun export(
        context: Context,
        pages: List<PageEntity>,
        output: File,
        a4: Boolean,
        quality: Int,
        password: String?
    ): File = withContext(Dispatchers.IO) {
        ensureResources(context)
        val document = PDDocument()
        try {
            pages.forEach { page ->
                // Cheap cancellation point: a rotated-away screen stops mid-document.
                currentCoroutineContext().ensureActive()

                // Upscaling a small source to the budget keeps the page at ~170 dpi on A4 and
                // — more visibly — lets the signature overlay be stamped at full resolution.
                val bitmap: Bitmap =
                    PageRenderer.render(context, page, RENDER_MAX_DIM, upscale = true)
                        ?: throw IllegalStateException("Page ${page.id} could not be rendered")

                try {
                    val jpeg = ByteArrayOutputStream().also { stream ->
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                            "Could not encode page ${page.id} as JPEG"
                        }
                    }.toByteArray()

                    val (pageWidth, pageHeight) = if (a4) {
                        A4_WIDTH to A4_HEIGHT
                    } else {
                        PdfPageLayout.autoPageSize(bitmap.width, bitmap.height)
                    }

                    val pdfPage = PDPage(PDRectangle(pageWidth, pageHeight))
                    document.addPage(pdfPage)
                    val image = PDImageXObject.createFromByteArray(document, jpeg, "page")
                    PDPageContentStream(document, pdfPage).use { stream ->
                        val rect = PdfPageLayout.fit(
                            bitmap.width, bitmap.height, pageWidth, pageHeight
                        )
                        stream.drawImage(image, rect.x, rect.y, rect.width, rect.height)
                    }
                } finally {
                    // Runs even if encoding or the PDF write above threw.
                    bitmap.recycle()
                }
            }

            if (!password.isNullOrBlank()) {
                val policy = StandardProtectionPolicy(password, password, AccessPermission())
                // 256-bit keys select revision 6 (AES-256), which also encodes the password as
                // UTF-8; the 128-bit path would be RC4 and mangle non-Latin passwords to '?'.
                policy.encryptionKeyLength = 256
                try {
                    document.protect(policy)
                } catch (e: IllegalArgumentException) {
                    // Revision 6 runs SASLprep, which rejects some mixed-script passwords.
                    throw PasswordRejectedException(e.message)
                }
            }

            currentCoroutineContext().ensureActive()
            output.parentFile?.mkdirs()
            // Save to a side file and rename, so a cancelled or failed write can never leave a
            // truncated PDF at the final path (or delete a complete one written earlier).
            val partial = File(output.parentFile, "${output.name}.part")
            document.save(partial)
            if (!partial.renameTo(output)) {
                partial.delete()
                throw java.io.IOException("Could not finalize ${output.name}")
            }
        } catch (t: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { File(output.parentFile, "${output.name}.part").delete() }
            }
            throw t
        } finally {
            // close() must not mask the failure already propagating out of the try block.
            runCatching { document.close() }
        }
        output
    }
}
