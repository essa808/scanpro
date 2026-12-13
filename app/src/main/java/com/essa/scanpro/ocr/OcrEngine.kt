package com.essa.scanpro.ocr

import android.content.Context
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.imaging.PageRenderer
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Fully offline OCR over the rendered page, using the traineddata bundled in assets.
 *
 * Tesseract needs its language data on the filesystem, so the first run copies it into
 * app-private storage; nothing is downloaded and nothing leaves the device.
 */
object OcrEngine {

    private const val LANGUAGES = "ara+eng"

    /** A short file means a previous copy was interrupted, never a usable model. */
    private const val MIN_TRAINEDDATA_BYTES = 500_000L

    /**
     * Bumped whenever the bundled traineddata change. The installed copies are only re-checked
     * by size, so without a marker an updated model of the same size would never be reinstalled.
     */
    private const val MODEL_VERSION = "1"

    /** Records which [MODEL_VERSION] the installed traineddata came from. */
    private const val MODEL_VERSION_FILE = ".model_version"

    /**
     * OCR renders above the review preview (1600 px) so glyphs are more legible to Tesseract,
     * while staying well below a full sensor frame so recognition remains affordable.
     */
    private const val RENDER_MAX_DIM = 2400

    private val TRAINEDDATA = listOf("ara.traineddata", "eng.traineddata")

    /** One native Tesseract instance at a time: TessBaseAPI is not thread-safe. */
    private val mutex = Mutex()

    /**
     * Recognises the text of [page], off the main thread. Returns an empty string only when
     * Tesseract genuinely found no text; failures to prepare or initialise throw instead, so a
     * broken engine is never reported to the user as "this page has no text".
     */
    @OptIn(InternalCoroutinesApi::class)
    suspend fun recognize(context: Context, page: PageEntity): String =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                copyAssets(context)

                val bitmap = PageRenderer.render(context, page, RENDER_MAX_DIM)
                    ?: throw IllegalStateException("page ${page.id} could not be rendered")

                // Outer finally: the bitmap must be released even when the native constructor
                // itself fails, before an api reference exists to recycle.
                try {
                    val api = TessBaseAPI()
                    var stopOnCancel: DisposableHandle? = null
                    try {
                        if (!api.init(context.filesDir.absolutePath, LANGUAGES)) {
                            throw IllegalStateException("Tesseract could not initialise $LANGUAGES")
                        }
                        // getUTF8Text blocks in native code and never observes cancellation, so
                        // stopping the engine from the job's cancellation handler is the only way
                        // to abort it. The handler fires on the cancelling thread while that call
                        // is still blocked. (onCancelling = true is kotlinx-coroutines' cancellation
                        // handler; Job exposes no public invokeOnCancellation in the pinned 1.9.0.)
                        stopOnCancel = coroutineContext[Job]
                            ?.invokeOnCompletion(onCancelling = true) {
                                runCatching { api.stop() }
                            }
                        api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                        api.setImage(bitmap)
                        api.utF8Text ?: ""
                    } finally {
                        // Disposed before recycle: completion also runs a cancellation handler,
                        // and stop() on a recycled instance would be a use-after-free.
                        stopOnCancel?.dispose()
                        api.recycle()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        }

    /**
     * Installs the bundled traineddata into `<filesDir>/tessdata`, where [TessBaseAPI] looks for
     * them after init(datapath).
     */
    private fun copyAssets(context: Context) {
        val targetDir = File(context.filesDir, "tessdata").apply { mkdirs() }
        val marker = File(targetDir, MODEL_VERSION_FILE)
        // A version change means the bundled models differ from whatever is installed, and their
        // size check alone would keep the stale pair, so force a full reinstall.
        // Marker trouble must never fail a run whose models are actually fine; an unreadable
        // marker simply means "outdated" and the models get reinstalled.
        val outdated = runCatching {
            !marker.isFile || marker.readText().trim() != MODEL_VERSION
        }.getOrDefault(true)

        TRAINEDDATA.forEach { name ->
            val target = File(targetDir, name)
            if (!outdated && target.length() >= MIN_TRAINEDDATA_BYTES) return@forEach

            // Copy aside and rename over the target: a process killed mid-copy would otherwise
            // leave a truncated model that could pass a later size check by coincidence.
            val partial = File(targetDir, "$name.part")
            try {
                context.assets.open("tessdata/$name").use { input ->
                    partial.outputStream().use { output -> input.copyTo(output) }
                }
                if (!partial.renameTo(target)) {
                    throw IOException("could not install $name")
                }
            } finally {
                // Rename consumed the partial; a leftover means the copy failed.
                if (partial.exists()) partial.delete()
            }
        }

        // Written last: an interrupted reinstall leaves no marker and so retries next run.
        if (outdated) runCatching { marker.writeText(MODEL_VERSION) }
    }
}
