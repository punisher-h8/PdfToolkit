package com.wisam.pdftoolkit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDPage

/**
 * Things the user adds on top of a page in the editor. All coordinates are normalized (0..1)
 * and measured on the page as it is displayed (top-left origin, after the page rotation).
 */
sealed class EditItem

data class StrokeItem(
    val points: List<Pair<Float, Float>>,
    val color: Int,
    /** Line width as a fraction of the page width. */
    val widthFrac: Float,
    val alpha: Float,
) : EditItem()

data class ImageItem(
    val bitmap: Bitmap,
    val cx: Float,
    val cy: Float,
    /** Width as a fraction of the page width. */
    val wFrac: Float,
) : EditItem()

data class TextItem(
    val text: String,
    val cx: Float,
    val cy: Float,
    /** Font size as a fraction of the page width. */
    val sizeFrac: Float,
    val color: Int,
) : EditItem()

/** A black box. Pages that contain one are flattened to an image, so the covered content is really gone. */
data class RectItem(val x0: Float, val y0: Float, val x1: Float, val y1: Float) : EditItem()

/** Maps positions on the displayed page to PDF user space, taking page rotation and crop box into account. */
class PageGeo(page: PDPage) {
    private val box = page.cropBox ?: page.mediaBox
    val rot: Int = ((page.rotation % 360) + 360) % 360
    private val w = box.width
    private val h = box.height
    val dispW: Float = if (rot == 90 || rot == 270) h else w
    val dispH: Float = if (rot == 90 || rot == 270) w else h

    /** [u], [v]: 0..1 on the displayed page, origin top-left. */
    fun toUser(u: Float, v: Float): Pair<Float, Float> {
        val dx = u * dispW
        val dy = v * dispH
        val x0 = box.lowerLeftX
        val y0 = box.lowerLeftY
        return when (rot) {
            0 -> Pair(x0 + dx, y0 + h - dy)
            90 -> Pair(x0 + dy, y0 + dx)
            180 -> Pair(x0 + w - dx, y0 + dy)
            else -> Pair(x0 + w - dy, y0 + h - dx)
        }
    }
}

/** Draws edit items onto a bitmap-sized canvas (used for pages that are flattened, e.g. after redaction). */
object EditRender {
    fun draw(canvas: Canvas, w: Float, h: Float, items: List<EditItem>) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (item in items) {
            when (item) {
                is StrokeItem -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeJoin = Paint.Join.ROUND
                    paint.strokeWidth = item.widthFrac * w
                    paint.color = item.color
                    paint.alpha = (item.alpha * 255f).toInt().coerceIn(0, 255)
                    val pts = item.points
                    if (pts.size == 1) {
                        canvas.drawPoint(pts[0].first * w, pts[0].second * h, paint)
                    } else if (pts.size > 1) {
                        val path = Path()
                        path.moveTo(pts[0].first * w, pts[0].second * h)
                        for (k in 1 until pts.size) path.lineTo(pts[k].first * w, pts[k].second * h)
                        canvas.drawPath(path, paint)
                    }
                }
                is ImageItem -> {
                    val iw = item.wFrac * w
                    val ih = iw * item.bitmap.height / item.bitmap.width
                    val r = RectF(item.cx * w - iw / 2f, item.cy * h - ih / 2f, item.cx * w + iw / 2f, item.cy * h + ih / 2f)
                    paint.style = Paint.Style.FILL
                    paint.alpha = 255
                    canvas.drawBitmap(item.bitmap, null, r, paint)
                }
                is TextItem -> {
                    val tb = ImageUtil.textBitmap(item.text, item.sizeFrac * w, item.color, false)
                    paint.alpha = 255
                    canvas.drawBitmap(tb, item.cx * w - tb.width / 2f, item.cy * h - tb.height / 2f, paint)
                    tb.recycle()
                }
                is RectItem -> {}
            }
        }
        // Black boxes last, so nothing is drawn on top of them.
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        paint.alpha = 255
        for (item in items) {
            if (item is RectItem) {
                canvas.drawRect(
                    minOf(item.x0, item.x1) * w, minOf(item.y0, item.y1) * h,
                    maxOf(item.x0, item.x1) * w, maxOf(item.y0, item.y1) * h, paint,
                )
            }
        }
    }
}

/** One page of the organizer. [source] null = blank page. */
data class PageSpec(val source: PdfSource?, val index: Int, val rotation: Int)

/** A field of a fillable PDF form. */
class FormField(
    val name: String,
    val kind: Int,
    val value: String,
    val options: List<String>,
    val readOnly: Boolean,
) {
    companion object {
        const val TEXT = 0
        const val CHECK = 1
        const val CHOICE = 2
    }
}

/** Convenience used by the scanner: a bitmap with an unused-alpha flag cleared. */
fun Bitmap.flatCopy(): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(Color.WHITE)
    c.drawBitmap(this, 0f, 0f, null)
    out.setHasAlpha(false)
    return out
}
