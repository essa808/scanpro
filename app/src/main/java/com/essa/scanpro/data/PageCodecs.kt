package com.essa.scanpro.data

import com.essa.scanpro.imaging.QuadPoint

data class SignatureOverlayData(
    val xFrac: Float,
    val yFrac: Float,
    val widthFrac: Float,
    val rotation: Float,
    val fileName: String,
    /** ARGB ink tint; 0 keeps the pixels exactly as stored in the PNG. */
    val color: Int = 0
)

object PageCodecs {

    fun encodeCrop(points: List<QuadPoint>): String =
        points.joinToString(",") { "${it.x},${it.y}" }

    /**
     * Decodes a crop payload produced by [encodeCrop]. The payload must be exactly 8
     * comma-separated finite numbers (4 corners x, y); anything else — including `NaN` and
     * `Infinity`, which Kotlin happily parses but `coerceIn` does not reject — returns null.
     * Values are clamped into the unit square [0, 1].
     */
    fun decodeCrop(raw: String?): List<QuadPoint>? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(",")
        if (parts.size != 8) return null
        val values = parts.map { part ->
            val value = part.trim().toFloatOrNull() ?: return null
            if (!value.isFinite()) return null
            value
        }
        return (0 until 4).map {
            QuadPoint(
                values[it * 2].coerceIn(0f, 1f),
                values[it * 2 + 1].coerceIn(0f, 1f)
            )
        }
    }

    fun toPixels(points: List<QuadPoint>, width: Int, height: Int): List<QuadPoint> =
        points.map { QuadPoint(it.x * width, it.y * height) }

    fun encodeSignature(data: SignatureOverlayData): String {
        val base = "${data.xFrac},${data.yFrac},${data.widthFrac},${data.rotation},${data.fileName}"
        // Older payloads (5 fields) mean "keep the PNG colour", which is exactly colour 0.
        return if (data.color == 0) base else "$base,${data.color}"
    }

    fun decodeSignature(raw: String?): SignatureOverlayData? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(",", limit = 6)
        if (parts.size != 5 && parts.size != 6) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        val width = parts[2].toFloatOrNull() ?: return null
        val rotation = parts[3].toFloatOrNull() ?: return null
        // A damaged colour token must not hide the signature: fall back to the PNG's own ink.
        val color = if (parts.size == 6) parts[5].toIntOrNull() ?: 0 else 0
        return SignatureOverlayData(x, y, width, rotation, parts[4], color)
    }
}
