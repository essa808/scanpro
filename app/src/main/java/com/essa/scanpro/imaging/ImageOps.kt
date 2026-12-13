package com.essa.scanpro.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

object ImageOps {

    /**
     * Decodes the image at [path] into a bitmap whose longest side is [maxDim] (at most, unless
     * [allowUpscale] asks for an exact fit), honouring the EXIF orientation so camera/gallery
     * images are upright.
     *
     * [allowUpscale] exists for the PDF export: a page rendered below the print budget draws
     * the signature overlay at that lower resolution, so small sources are interpolated up to
     * the budget first and the stamp stays crisp.
     *
     * The power-of-two [BitmapFactory.Options.inSampleSize] pass can leave the decoded bitmap up
     * to 2x above the request, so a final precise scale lands on the target size either way.
     */
    fun decodeSampled(path: String, maxDim: Int, allowUpscale: Boolean = false): Bitmap? {
        if (maxDim <= 0) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        return applyExifOrientation(path, capToMaxDim(decoded, maxDim, allowUpscale))
    }

    /**
     * Size [width] x [height] should have with its longest side at [maxDim]: downscaled when it
     * is larger, left alone when smaller unless [allowUpscale] demands the exact budget.
     */
    fun targetSize(width: Int, height: Int, maxDim: Int, allowUpscale: Boolean): Pair<Int, Int> {
        if (maxDim <= 0 || width <= 0 || height <= 0) return width to height
        val longest = max(width, height)
        if (longest == maxDim) return width to height
        if (longest < maxDim && !allowUpscale) return width to height
        return if (width >= height) {
            maxDim to max(1, (height * (maxDim.toFloat() / width)).roundToInt())
        } else {
            max(1, (width * (maxDim.toFloat() / height)).roundToInt()) to maxDim
        }
    }

    /**
     * Trims fully transparent margins so the visible ink fills the bitmap. Old signatures were
     * saved with the whole pad canvas, which shrank the stamp to a thin fraction of the box;
     * trimming at draw time fixes those without rewriting the stored files.
     */
    fun trimTransparent(bitmap: Bitmap, alphaThreshold: Int = 8): Bitmap {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val bounds = inkBounds(pixels, bitmap.width, bitmap.height, alphaThreshold)
            ?: return bitmap
        val (left, top, right, bottom) = bounds.toList()
        if (left == 0 && top == 0 && right == bitmap.width - 1 && bottom == bitmap.height - 1) {
            return bitmap
        }
        val trimmed = Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1)
        if (trimmed !== bitmap) bitmap.recycle()
        return trimmed
    }

    /** Tight [left, top, right, bottom] (inclusive) box of pixels above [alphaThreshold]. */
    fun inkBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int
    ): IntArray? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (pixels[row + x] ushr 24 > alphaThreshold) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        return if (right < 0) null else intArrayOf(left, top, right, bottom)
    }

    /**
     * Returns [source] rotated clockwise by [degrees].
     *
     * The result is always a distinct bitmap owned by the caller (which may recycle it);
     * [source] is never returned and is left untouched, including for 0 degree rotations.
     */
    fun rotate(source: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized != 0) {
            val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
            return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }
        source.copy(Bitmap.Config.ARGB_8888, false)?.let { return it }
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(output).drawBitmap(source, 0f, 0f, null)
        return output
    }

    fun cropToQuad(source: Bitmap, pixelQuad: List<QuadPoint>): Bitmap {
        val ordered = QuadGeometry.orderCorners(pixelQuad)
        val (outWidth, outHeight) = QuadGeometry.outputSize(ordered)

        val sourcePoints = floatArrayOf(
            ordered[0].x, ordered[0].y,
            ordered[1].x, ordered[1].y,
            ordered[2].x, ordered[2].y,
            ordered[3].x, ordered[3].y
        )
        val destinationPoints = floatArrayOf(
            0f, 0f,
            outWidth.toFloat(), 0f,
            outWidth.toFloat(), outHeight.toFloat(),
            0f, outHeight.toFloat()
        )

        val matrix = Matrix()
        matrix.setPolyToPoly(sourcePoints, 0, destinationPoints, 0, 4)

        val output = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return output
    }

    fun saveJpeg(source: Bitmap, target: File, quality: Int) {
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { stream ->
            source.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        }
    }

    /**
     * Scales [bitmap] so its longest side is exactly [maxDim] (down or up, see [targetSize]).
     * Returns [bitmap] itself (without copying or recycling) when it already fits, and recycles
     * the pre-scale bitmap when a new instance is produced.
     */
    private fun capToMaxDim(bitmap: Bitmap, maxDim: Int, allowUpscale: Boolean): Bitmap {
        val (targetWidth, targetHeight) =
            targetSize(bitmap.width, bitmap.height, maxDim, allowUpscale)
        if (targetWidth == bitmap.width && targetHeight == bitmap.height) return bitmap
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    /**
     * Applies the EXIF orientation stored in the file at [path] to [bitmap]. Returns [bitmap]
     * untouched when the tag is missing/identity or cannot be read. Recycles the input bitmap
     * when a rotated/flipped copy is produced.
     */
    private fun applyExifOrientation(path: String, bitmap: Bitmap): Bitmap {
        val orientation = try {
            ExifInterface(path)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: IOException) {
            return bitmap
        } catch (e: RuntimeException) {
            // Some devices throw on malformed EXIF blocks; the pixels are still usable.
            return bitmap
        }
        val matrix = orientationMatrix(orientation) ?: return bitmap
        val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (oriented !== bitmap) bitmap.recycle()
        return oriented
    }

    /** Standard 8-value EXIF orientation mapping; null means "no transform needed". */
    private fun orientationMatrix(orientation: Int): Matrix? {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return null
        }
        return matrix
    }
}
