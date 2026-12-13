package com.essa.scanpro.imaging

import android.content.Context
import android.graphics.Bitmap
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.db.PageEntity

object PageRenderer {

    /**
     * Composes the visible form of [page] in a single, shared order:
     * decode (EXIF-aware, longest side capped to [maxDim]) -> user rotation -> perspective crop.
     *
     * Crop fractions are normalised against the *rotated* bitmap, which is exactly what the
     * review crop dialog produces, so a rotation that is applied later invalidates the crop and
     * must clear it rather than reinterpret it.
     *
     * Filters belong between the rotation and the crop; that step is added by the filters task
     * so both the review preview and PDF export keep composing pages identically.
     */
    fun render(context: Context, page: PageEntity, maxDim: Int): Bitmap? {
        val base = ImageOps.decodeSampled(page.originalPath, maxDim) ?: return null
        val rotated = ImageOps.rotate(base, page.rotation)
        // TODO(filters): apply FilterType.valueOf(page.filter) to `rotated` here.
        val crop = PageCodecs.decodeCrop(page.crop) ?: return rotated
        return ImageOps.cropToQuad(
            rotated,
            PageCodecs.toPixels(crop, rotated.width, rotated.height)
        )
    }
}
