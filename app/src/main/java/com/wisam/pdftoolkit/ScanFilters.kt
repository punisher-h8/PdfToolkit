package com.wisam.pdftoolkit

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Document filters of the scanner. The order matches the chips shown to the user. */
object ScanFilters {
    const val ORIGINAL = 0
    const val AUTO = 1
    const val NO_SHADOW = 2
    const val LIGHTEN = 3
    const val GRAY = 4
    const val BLACK_WHITE = 5

    /** Returns a new bitmap; [src] is left untouched. Blocking: call from a background thread. */
    fun apply(src: Bitmap, filter: Int): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        when (filter) {
            ORIGINAL -> {}
            LIGHTEN -> lighten(px)
            else -> flatten(px, w, h, filter)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        out.setHasAlpha(false)
        return out
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun lighten(px: IntArray) {
        val lut = IntArray(256) { (255.0 * (it / 255.0).pow(0.65)).toInt().coerceIn(0, 255) }
        for (i in px.indices) {
            val p = px[i]
            px[i] = rgb(lut[(p shr 16) and 255], lut[(p shr 8) and 255], lut[p and 255])
        }
    }

    /**
     * The colour of the paper is estimated on a coarse grid, separately per channel. Dividing every
     * pixel by it removes shadows, uneven light and colour casts. A tone curve then finishes the look.
     */
    private fun flatten(px: IntArray, w: Int, h: Int, filter: Int) {
        val cell = max(8, max(w, h) / 160)
        val gw = (w + cell - 1) / cell
        val gh = (h + cell - 1) / cell
        val paper = Array(3) { c -> smooth(estimate(px, w, h, cell, gw, gh, 16 - 8 * c), gw, gh) }

        val black = when (filter) { NO_SHADOW -> 8; BLACK_WHITE -> 165; else -> 55 }
        val white = when (filter) { NO_SHADOW -> 248; BLACK_WHITE -> 215; else -> 232 }
        val curve = IntArray(256) { ((it - black) * 255 / (white - black)).coerceIn(0, 255) }

        val value = IntArray(3)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, gh - 1f)
            val y0 = fy.toInt()
            val y1 = min(y0 + 1, gh - 1)
            val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, gw - 1f)
                val x0 = fx.toInt()
                val x1 = min(x0 + 1, gw - 1)
                val tx = fx - x0
                val p = px[y * w + x]
                for (c in 0 until 3) {
                    val g = paper[c]
                    val top = g[y0 * gw + x0] * (1 - tx) + g[y0 * gw + x1] * tx
                    val bottom = g[y1 * gw + x0] * (1 - tx) + g[y1 * gw + x1] * tx
                    // The floor keeps large dark areas (photos, stamps) from being washed out.
                    val bg = max(70f, top * (1 - ty) + bottom * ty)
                    value[c] = min(255, (((p shr (16 - 8 * c)) and 255) * 255f / bg).toInt())
                }
                val lum = (value[0] * 77 + value[1] * 150 + value[2] * 29) shr 8
                px[y * w + x] = if (filter == GRAY || filter == BLACK_WHITE) {
                    val v = curve[lum]
                    rgb(v, v, v)
                } else {
                    // AUTO also makes inks and stamps a little more vivid.
                    val boost = if (filter == AUTO) 1.2f else 1f
                    val l = curve[lum]
                    for (c in 0 until 3) value[c] = (l + (curve[value[c]] - l) * boost).toInt().coerceIn(0, 255)
                    rgb(value[0], value[1], value[2])
                }
            }
        }
    }

    /** The bright level (90th percentile) of one channel in every grid cell. */
    private fun estimate(px: IntArray, w: Int, h: Int, cell: Int, gw: Int, gh: Int, shift: Int): FloatArray {
        val out = FloatArray(gw * gh)
        val hist = IntArray(256)
        for (cy in 0 until gh) {
            for (cx in 0 until gw) {
                hist.fill(0)
                var n = 0
                for (y in cy * cell until min(h, (cy + 1) * cell)) {
                    for (x in cx * cell until min(w, (cx + 1) * cell)) {
                        hist[(px[y * w + x] shr shift) and 255]++
                        n++
                    }
                }
                var seen = 0
                var v = 255
                while (v > 0) {
                    seen += hist[v]
                    if (seen * 10 >= n) break
                    v--
                }
                out[cy * gw + cx] = v.toFloat()
            }
        }
        return out
    }

    /** A 3x3 maximum (skips thick letters) followed by two box blurs. */
    private fun smooth(grid: FloatArray, gw: Int, gh: Int): FloatArray {
        fun pass(src: FloatArray, radius: Int, maximum: Boolean): FloatArray {
            val out = FloatArray(src.size)
            for (y in 0 until gh) for (x in 0 until gw) {
                var acc = 0f
                var n = 0
                for (j in max(0, y - radius)..min(gh - 1, y + radius)) {
                    for (i in max(0, x - radius)..min(gw - 1, x + radius)) {
                        val v = src[j * gw + i]
                        acc = if (maximum) max(acc, v) else acc + v
                        n++
                    }
                }
                out[y * gw + x] = if (maximum) acc else acc / n
            }
            return out
        }
        return pass(pass(pass(grid, 1, true), 2, false), 2, false)
    }
}
