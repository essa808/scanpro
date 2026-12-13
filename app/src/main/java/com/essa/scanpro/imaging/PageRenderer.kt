package com.essa.scanpro.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import com.essa.scanpro.data.FilterType
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.StoragePaths
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.signature.OverlayMath

object PageRenderer {

    /**
     * Composes the visible form of [page] in a single, shared order:
     * decode (EXIF-aware, longest side landed on [maxDim]; [upscale] interpolates small sources
     * up to it for the PDF export) -> user rotation -> perspective crop
     * -> page filter -> signature overlay.
     *
     * With [includeSignature] false the signature is left out; the review pager draws it as a
     * separate moveable view so a finger drag or pinch can move it without re-decoding the page.
     *
     * Crop fractions are normalised against the *rotated* bitmap, which is exactly what the
     * review crop dialog produces, so a rotation that is applied later invalidates the crop and
     * must clear it rather than reinterpret it.
     *
     * The filter and the signature run last, on the already rotated and cropped result, so the
     * review preview and PDF export keep composing pages identically. The overlay is a page-space
     * stamp: a later crop does not perspective-remap it (accepted in v1; re-place it manually).
     *
     * Each stage supersedes the previous bitmap, so every intermediate full-size allocation is
     * recycled as soon as its successor exists. Only the returned bitmap stays alive.
     */
    fun render(
        context: Context,
        page: PageEntity,
        maxDim: Int,
        includeSignature: Boolean = true,
        upscale: Boolean = false
    ): Bitmap? {
        val base = ImageOps.decodeSampled(page.originalPath, maxDim, upscale) ?: return null
        val rotated = ImageOps.rotate(base, page.rotation)
        // ImageOps.rotate never recycles its input, so base is dead as soon as rotated exists;
        // the guard only protects us if that contract ever changes to "may return the input".
        if (rotated !== base) base.recycle()
        val crop = PageCodecs.decodeCrop(page.crop)
        val cropped = if (crop != null) {
            ImageOps.cropToQuad(rotated, PageCodecs.toPixels(crop, rotated.width, rotated.height))
        } else rotated
        if (cropped !== rotated) rotated.recycle()
        val filtered = Filters.apply(cropped, filterTypeOf(page.filter))
        if (filtered !== cropped) cropped.recycle()
        if (!includeSignature) return filtered
        val overlay = PageCodecs.decodeSignature(page.signature) ?: return filtered
        val signatureFile = StoragePaths(context.filesDir).signatureFile(overlay.fileName)
        // Old PNGs kept the whole pad canvas; trimming here lets every stored signature fill
        // its placement box at the same scale the preview shows.
        val signature = BitmapFactory.decodeFile(signatureFile.absolutePath)
            ?.let(ImageOps::trimTransparent) ?: return filtered
        // A missing/failed copy leaves the page exactly as it was without the signature.
        val result = filtered.copy(Bitmap.Config.ARGB_8888, true) ?: run {
            signature.recycle()
            return filtered
        }
        val canvas = Canvas(result)
        val placement = OverlayMath.placement(
            overlay,
            result.width,
            result.height,
            signature.width,
            signature.height
        )
        canvas.save()
        canvas.rotate(overlay.rotation, placement.centerX, placement.centerY)
        val rect = RectF(
            placement.centerX - placement.width / 2f,
            placement.centerY - placement.height / 2f,
            placement.centerX + placement.width / 2f,
            placement.centerY + placement.height / 2f
        )
        canvas.drawBitmap(signature, null, rect, signaturePaint(overlay.color))
        canvas.restore()
        // The composite owns the pixels from here on; both inputs are dead.
        signature.recycle()
        filtered.recycle()
        return result
    }

    /** Unknown stored filter names degrade to [FilterType.ORIGINAL] instead of throwing. */
    private fun filterTypeOf(stored: String): FilterType =
        FilterType.entries.firstOrNull { it.name == stored } ?: FilterType.ORIGINAL

    /** Recolours the ink (the PNG's alpha is the mask) when the overlay carries a colour. */
    private fun signaturePaint(color: Int): Paint =
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            if (color != 0) colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
}
