package com.essa.scanpro.ui.main

import android.graphics.Bitmap
import android.util.LruCache
import com.essa.scanpro.imaging.ImageOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ThumbLoader {

    /**
     * A decoded 400px thumbnail can reach ~600KB in ARGB_8888, so the cache is kept small:
     * 16 entries is roughly 10MB worst case instead of ~30MB on a low-end device.
     */
    private const val MAX_ENTRIES = 16

    private val cache = LruCache<String, Bitmap>(MAX_ENTRIES)

    suspend fun load(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        cache.get(path)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) { ImageOps.decodeSampled(path, 400) }
        if (bitmap != null) cache.put(path, bitmap)
        return bitmap
    }
}
