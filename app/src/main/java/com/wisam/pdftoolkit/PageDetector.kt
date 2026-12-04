package com.wisam.pdftoolkit

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * Finds the four corners of a sheet of paper in a photo, without any extra library:
 * strong edges are collected, straight lines are found with a Hough transform, and the
 * best supported quadrilateral made of two "horizontal" and two "vertical" lines wins.
 */
object PageDetector {
    private const val SIDE = 320
    private const val ANGLES = 35

    /** y = rho + slope * (x - centre) for horizontal lines; x and y swapped for vertical ones. */
    private class Line(val rho: Float, val angle: Int) {
        val slope = tan(Math.toRadians(angle.toDouble())).toFloat()
    }

    /** TL, TR, BR, BL as x,y pairs in 0..1, or null when no sheet is found. Blocking. */
    fun detect(src: Bitmap): List<Float>? {
        val scale = SIDE.toFloat() / max(src.width, src.height)
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        if (w < 32 || h < 32) return null
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        var gray = IntArray(w * h) { i ->
            val p = px[i]
            (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8
        }
        gray = blur(blur(gray, w, h), w, h)

        val gx = IntArray(w * h)
        val gy = IntArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            gx[i] = (gray[i - w + 1] + 2 * gray[i + 1] + gray[i + w + 1]) - (gray[i - w - 1] + 2 * gray[i - 1] + gray[i + w - 1])
            gy[i] = (gray[i + w - 1] + 2 * gray[i + w] + gray[i + w + 1]) - (gray[i - w - 1] + 2 * gray[i - w] + gray[i - w + 1])
        }
        val mag = IntArray(w * h) { abs(gx[it]) + abs(gy[it]) }
        val sorted = mag.copyOf().also { it.sort() }
        val threshold = sorted[(sorted.size * 0.88f).toInt()].coerceIn(24, 45)

        // Thin edges, split by their main direction.
        val hor = BooleanArray(w * h)
        val ver = BooleanArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val m = mag[i]
            if (m < threshold) continue
            if (abs(gy[i]) >= abs(gx[i])) {
                if (m >= mag[i - w] && m >= mag[i + w]) hor[i] = true
            } else if (m >= mag[i - 1] && m >= mag[i + 1]) {
                ver[i] = true
            }
        }

        val hs = lines(hor, w, h, true)
        val vs = lines(ver, w, h, false)
        var best: FloatArray? = null
        var bestScore = 0f
        for (top in hs) for (bottom in hs) {
            if (bottom.rho - top.rho < h * 0.25f) continue
            for (left in vs) for (right in vs) {
                if (right.rho - left.rho < w * 0.25f) continue
                val c = FloatArray(8)
                cross(top, left, w, h, c, 0)
                cross(top, right, w, h, c, 2)
                cross(bottom, right, w, h, c, 4)
                cross(bottom, left, w, h, c, 6)
                if ((0 until 4).any { c[it * 2] < -0.03f * w || c[it * 2] > 1.03f * w || c[it * 2 + 1] < -0.03f * h || c[it * 2 + 1] > 1.03f * h }) continue
                var area = 0f
                for (k in 0 until 4) {
                    val n = (k + 1) % 4
                    area += c[k * 2] * c[n * 2 + 1] - c[n * 2] * c[k * 2 + 1]
                }
                if (abs(area) / 2f < 0.2f * w * h) continue
                val sides = floatArrayOf(
                    support(c, 0, 1, hor, w, h, true), support(c, 1, 2, ver, w, h, false),
                    support(c, 3, 2, hor, w, h, true), support(c, 0, 3, ver, w, h, false),
                )
                if (sides.minOf { it } < 0.4f || sides.sum() / 4f < 0.6f) continue
                val ends = arrayOf(0 to 1, 1 to 2, 3 to 2, 0 to 3)
                var score = 0f
                for (k in 0 until 4) {
                    val (a, b) = ends[k]
                    score += hypot(c[b * 2] - c[a * 2], c[b * 2 + 1] - c[a * 2 + 1]) * (sides[k] - 0.55f)
                }
                if (score > bestScore) {
                    bestScore = score
                    best = c
                }
            }
        }
        val found = best ?: return null
        return List(8) { (found[it] / (if (it % 2 == 0) w else h)).coerceIn(0f, 1f) }
    }

    private fun blur(g: IntArray, w: Int, h: Int) = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        var sum = 0
        for (j in -1..1) for (k in -1..1) sum += g[(y + j).coerceIn(0, h - 1) * w + (x + k).coerceIn(0, w - 1)]
        sum / 9
    }

    /** The strongest distinct lines among the edge pixels in [mask]. */
    private fun lines(mask: BooleanArray, w: Int, h: Int, horizontal: Boolean): List<Line> {
        val length = if (horizontal) w else h
        val across = if (horizontal) h else w
        val bins = 3 * across / 2 + 2
        val count = 2 * ANGLES + 1
        val acc = IntArray(count * bins)
        val slopes = FloatArray(count) { tan(Math.toRadians((it - ANGLES).toDouble())).toFloat() }
        for (i in mask.indices) {
            if (!mask[i]) continue
            val u = if (horizontal) i % w else i / w
            val v = if (horizontal) i / w else i % w
            for (a in 0 until count) {
                val rho = v - slopes[a] * (u - length / 2f)
                val bin = floor((rho + across) / 2f).toInt()
                if (bin in 0 until bins) acc[a * bins + bin]++
            }
        }
        val minimum = length * 0.12f
        val candidates = acc.indices.filter { acc[it] >= minimum }.sortedByDescending { acc[it] }
        val result = ArrayList<Line>()
        for (f in candidates) {
            val line = Line((f % bins) * 2f + 1f - across, f / bins - ANGLES)
            if (result.any { abs(it.rho - line.rho) < 8f && abs(it.angle - line.angle) < 12 }) continue
            result.add(line)
            if (result.size == 14) break
        }
        return result
    }

    private fun cross(hor: Line, ver: Line, w: Int, h: Int, out: FloatArray, at: Int) {
        val y = (hor.rho + hor.slope * (ver.rho - ver.slope * h / 2f - w / 2f)) / (1f - hor.slope * ver.slope)
        out[at] = ver.rho + ver.slope * (y - h / 2f)
        out[at + 1] = y
    }

    /** Share of the side from corner [a] to corner [b] that lies on real edge pixels. */
    private fun support(c: FloatArray, a: Int, b: Int, mask: BooleanArray, w: Int, h: Int, horizontal: Boolean): Float {
        val samples = 60
        var hits = 0
        for (k in 0 until samples) {
            val t = (k + 0.5f) / samples
            val x = (c[a * 2] + (c[b * 2] - c[a * 2]) * t).roundToInt()
            val y = (c[a * 2 + 1] + (c[b * 2 + 1] - c[a * 2 + 1]) * t).roundToInt()
            for (d in -2..2) {
                val xx = if (horizontal) x else x + d
                val yy = if (horizontal) y + d else y
                if (xx >= 0 && xx < w && yy >= 0 && yy < h && mask[min(yy * w + xx, mask.size - 1)]) {
                    hits++
                    break
                }
            }
        }
        return hits.toFloat() / samples
    }
}
