package com.essa.scanpro.imaging

import android.content.Context
import android.graphics.Bitmap
import com.essa.scanpro.data.FilterType
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.db.PageEntity

object PageRenderer {

    /**
     * Composes the visible form of [page] in a single, shared order:
     * decode (EXIF-aware, longest side capped to [maxDim]) -> user rotation -> perspective crop
     * -> page filter.
     *
     * Crop fractions are normalised against the *rotated* bitmap, which is exactly what the
     * review crop dialog produces, so a rotation that is applied later invalidates the crop and
     * must clear it rather than reinterpret it.
     *
     * The filter runs last, on the already rotated and cropped result, so the review preview and
     * PDF export keep composing pages identically.
     *
     * Each stage supersedes the previous bitmap, so every intermediate full-size allocation is
     * recycled as soon as its successor exists. Only the returned bitmap stays alive.
     */
    fun render(context: Context, page: PageEntity, maxDim: Int): Bitmap? {
        val base = ImageOps.decodeSampled(page.originalPath, maxDim) ?: return null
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
        return filtered
    }

    /** Unknown stored filter names degrade to [FilterType.ORIGINAL] instead of throwing. */
    private fun filterTypeOf(stored: String): FilterType =
        FilterType.entries.firstOrNull { it.name == stored } ?: FilterType.ORIGINAL
}
