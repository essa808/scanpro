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
     * Decodes the image at [path] into a bitmap whose longest side is at most [maxDim]
     * (never upscaled), honouring the EXIF orientation so camera/gallery images are upright.
     *
     * The power-of-two [BitmapFactory.Options.inSampleSize] pass only guarantees that the
     * decoded bitmap is no smaller than the request (it can be up to 2x larger), so the
     * result is downscaled afterwards when it still exceeds [maxDim].
     */
    fun decodeSampled(path: String, maxDim: Int): Bitmap? {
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
        return applyExifOrientation(path, capToMaxDim(decoded, maxDim))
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
     * Scales [bitmap] down so its longest side is exactly [maxDim]. Returns [bitmap] itself
     * (without copying or recycling) when it already fits, and recycles the pre-scale bitmap
     * when a new instance is produced. Never upscales.
     */
    private fun capToMaxDim(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val targetWidth: Int
        val targetHeight: Int
        if (bitmap.width >= bitmap.height) {
            targetWidth = maxDim
            targetHeight = max(1, (bitmap.height * (maxDim.toFloat() / bitmap.width)).roundToInt())
        } else {
            targetWidth = max(1, (bitmap.width * (maxDim.toFloat() / bitmap.height)).roundToInt())
            targetHeight = maxDim
        }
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
