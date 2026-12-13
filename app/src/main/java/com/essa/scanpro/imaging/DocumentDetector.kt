package com.essa.scanpro.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Heuristic page-boundary detector for camera shots: the page is usually a bright quadrilateral
 * on a darker surface. Detection runs on a downscaled copy, segments the brightest (Otsu) region,
 * keeps the largest connected component and reads its four extreme corners. It is a starting
 * suggestion for the crop handles, never a final decision — the user can always drag them.
 */
object DocumentDetector {

    private const val MAX_SIDE = 480

    /** Masks covering nearly the whole frame or almost nothing cannot describe a page. */
    private const val MIN_COVERAGE = 0.08f
    private const val MAX_COVERAGE = 0.96f

    /** A suggestion smaller than this share of the frame is noise, not a page. */
    private const val MIN_AREA_FRACTION = 0.12f

    fun detect(bitmap: Bitmap): List<QuadPoint>? {
        val longest = max(bitmap.width, bitmap.height)
        val scale = if (longest > MAX_SIDE) MAX_SIDE.toFloat() / longest else 1f
        val w = max(1, (bitmap.width * scale).toInt())
        val h = max(1, (bitmap.height * scale).toInt())
        val small = if (w != bitmap.width || h != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } else {
            bitmap
        }
        return try {
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            detectFractions(pixels, w, h)?.map { QuadPoint(it.x, it.y) }
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }

    /**
     * Detector core over raw ARGB pixels, returning normalised (0..1) corners in
     * TL, TR, BR, BL order. Pure function so it is unit-testable without Android graphics.
     */
    fun detectFractions(pixels: IntArray, width: Int, height: Int): List<QuadPoint>? {
        if (width < 8 || height < 8 || pixels.size != width * height) return null
        val luma = IntArray(pixels.size)
        for (i in pixels.indices) {
            val color = pixels[i]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            luma[i] = (r * 299 + g * 587 + b * 114) / 1000
        }
        val threshold = otsu(luma)
        // Try the bright mask first (white page on a desk), then the inverse (dark page).
        return quadForMask(luma, threshold, width, height, bright = true)
            ?: quadForMask(luma, threshold, width, height, bright = false)
    }

    private fun quadForMask(
        luma: IntArray,
        threshold: Int,
        width: Int,
        height: Int,
        bright: Boolean
    ): List<QuadPoint>? {
        val total = width * height
        val mask = BooleanArray(total)
        var covered = 0
        for (i in 0 until total) {
            val isMask = if (bright) luma[i] > threshold else luma[i] <= threshold
            mask[i] = isMask
            if (isMask) covered++
        }
        val coverage = covered.toFloat() / total
        if (coverage < MIN_COVERAGE || coverage > MAX_COVERAGE) return null

        val component = largestComponent(mask, width, height) ?: return null
        return extremesQuad(component, width, height)
    }

    /** Iterative 4-connected flood fill; returns pixel indices of the largest component. */
    private fun largestComponent(mask: BooleanArray, width: Int, height: Int): IntArray? {
        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var best = IntArray(0)
        var bestSize = 0
        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                if (x > 0) {
                    val n = index - 1
                    if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (x < width - 1) {
                    val n = index + 1
                    if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (y > 0) {
                    val n = index - width
                    if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (y < height - 1) {
                    val n = index + width
                    if (mask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
            }
            if (tail > bestSize) {
                bestSize = tail
                best = queue.copyOf(tail)
            }
        }
        return if (bestSize == 0) null else best
    }

    /**
     * Four corners of a convex-ish component via the rotated-calipers extremes:
     * TL = min(x+y), TR = max(x−y), BR = max(x+y), BL = min(x−y). Exact for a rotated
     * rectangle, a close approximation for a perspective quad.
     */
    private fun extremesQuad(component: IntArray, width: Int, height: Int): List<QuadPoint>? {
        var tl = 0; var tr = 0; var br = 0; var bl = 0
        var minSum = Int.MAX_VALUE; var maxDiff = Int.MIN_VALUE
        var maxSum = Int.MIN_VALUE; var minDiff = Int.MAX_VALUE
        for (index in component) {
            val x = index % width
            val y = index / width
            val sum = x + y
            val diff = x - y
            if (sum < minSum) { minSum = sum; tl = index }
            if (diff > maxDiff) { maxDiff = diff; tr = index }
            if (sum > maxSum) { maxSum = sum; br = index }
            if (diff < minDiff) { minDiff = diff; bl = index }
        }
        fun point(index: Int) = floatArrayOf((index % width).toFloat(), (index / width).toFloat())
        val corners = listOf(point(tl), point(tr), point(br), point(bl))

        val minSpan = min(width, height) * 0.1f
        val distinct = corners.indices.all { a ->
            corners.indices.all { b ->
                a == b || hypot(
                    (corners[a][0] - corners[b][0]).toDouble(),
                    (corners[a][1] - corners[b][1]).toDouble()
                ) >= minSpan
            }
        }
        if (!distinct) return null

        val area = abs(
            corners[0][0] * corners[1][1] - corners[1][0] * corners[0][1] +
                corners[1][0] * corners[2][1] - corners[2][0] * corners[1][1] +
                corners[2][0] * corners[3][1] - corners[3][0] * corners[2][1] +
                corners[3][0] * corners[0][1] - corners[0][0] * corners[3][1]
        ) / 2f
        if (area < MIN_AREA_FRACTION * width * height) return null
        // A component whose extremes span the whole frame is the background ring, not a page.
        if (area >= 0.98f * width * height) return null

        return corners.map { QuadPoint(it[0] / width, it[1] / height) }
    }

    /** Otsu's method: the luma threshold that maximises between-class variance. */
    private fun otsu(luma: IntArray): Int {
        val hist = IntArray(256)
        for (value in luma) hist[value]++
        val total = luma.size.toDouble()
        var sumAll = 0.0
        for (i in 0..255) sumAll += i * hist[i]
        var sumBack = 0.0
        var weightBack = 0
        var best = -1.0
        var threshold = 128
        for (t in 0..255) {
            weightBack += hist[t]
            if (weightBack == 0) continue
            val weightFore = luma.size - weightBack
            if (weightFore == 0) break
            sumBack += t * hist[t]
            val meanBack = sumBack / weightBack
            val meanFore = (sumAll - sumBack) / weightFore
            val between = weightBack.toDouble() * weightFore * (meanBack - meanFore) * (meanBack - meanFore)
            if (between > best) {
                best = between
                threshold = t
            }
        }
        return threshold
    }
}
