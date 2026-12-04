package com.wisam.pdftoolkit

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File
import kotlin.math.max
import kotlin.math.min
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix

/**
 * Places [perSheet] source pages (1, 2 or 4) on each A4 sheet. Text stays selectable;
 * annotations and form fields are not carried over. [rtl] fills the cells from right to left.
 */
fun PdfEngine.layoutOnA4(src: PdfSource, perSheet: Int, rtl: Boolean, progress: (Float) -> Unit = {}): List<File> {
    val dir = Files.newJobDir(ctx)
    val out = outFile(dir, src.name, if (perSheet == 1) "_a4" else "_${perSheet}up")
    openDoc(src).use { source ->
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { dest ->
            val layers = LayerUtility(dest)
            val total = source.numberOfPages
            (0 until total).chunked(perSheet).forEach { group ->
                val forms = group.map { layers.importPageAsForm(source, it) }
                val boxes = forms.map { visibleBounds(it) }
                val landscape = if (perSheet == 2) true else if (perSheet == 1) boxes[0][2] > boxes[0][3] else false
                val a4 = PDRectangle.A4
                val w = if (landscape) a4.height else a4.width
                val h = if (landscape) a4.width else a4.height
                val cols = if (perSheet == 1) 1 else 2
                val rows = if (perSheet == 4) 2 else 1
                val margin = if (perSheet == 1) 0f else 12f
                val cw = w / cols
                val ch = h / rows
                val page = PDPage(PDRectangle(w, h))
                dest.addPage(page)
                PDPageContentStream(dest, page).use { cs ->
                    forms.forEachIndexed { i, form ->
                        val b = boxes[i]
                        val col = if (rtl) cols - 1 - i % cols else i % cols
                        val row = i / cols
                        val scale = min((cw - 2 * margin) / b[2], (ch - 2 * margin) / b[3])
                        val x = col * cw + (cw - b[2] * scale) / 2f
                        val y = h - (row + 1) * ch + (ch - b[3] * scale) / 2f
                        cs.saveGraphicsState()
                        cs.transform(PdfMatrix(scale, 0f, 0f, scale, x - b[0] * scale, y - b[1] * scale))
                        cs.drawForm(form)
                        cs.restoreGraphicsState()
                    }
                }
                progress((group.last() + 1f) / total)
            }
            save(dest, out)
        }
    }
    return listOf(out)
}

/** Bounds (x, y, width, height) of a form after its own matrix, which holds the page rotation. */
private fun visibleBounds(form: PDFormXObject): FloatArray {
    val m = form.matrix
    val box = form.getBBox()
    val xs = ArrayList<Float>()
    val ys = ArrayList<Float>()
    for (x in floatArrayOf(box.lowerLeftX, box.upperRightX)) {
        for (y in floatArrayOf(box.lowerLeftY, box.upperRightY)) {
            xs.add(m.scaleX * x + m.shearX * y + m.translateX)
            ys.add(m.shearY * x + m.scaleY * y + m.translateY)
        }
    }
    val left = xs.minOf { it }
    val bottom = ys.minOf { it }
    return floatArrayOf(left, bottom, max(1f, xs.maxOf { it } - left), max(1f, ys.maxOf { it } - bottom))
}

/** Removes pages that render as (almost) completely white. */
fun PdfEngine.removeBlankPages(src: PdfSource, progress: (Float) -> Unit = {}): List<File> {
    val blank = ArrayList<Int>()
    withRenderer(renderable(src)) { renderer ->
        for (i in 0 until renderer.pageCount) {
            val bmp = renderPage(renderer, i, 1f, 600)
            try {
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                val ink = px.count { Color.red(it) < 235 || Color.green(it) < 235 || Color.blue(it) < 235 }
                // Very strict threshold: a page with only a page number is kept.
                if (ink <= px.size / 20000) blank.add(i)
            } finally {
                bmp.recycle()
            }
            progress((i + 1f) / renderer.pageCount)
        }
    }
    if (blank.isEmpty()) throw UserError(R.string.err_no_blank)
    val dir = Files.newJobDir(ctx)
    val out = outFile(dir, src.name, "_no_blank")
    openDoc(src).use { doc ->
        if (blank.size >= doc.numberOfPages) throw UserError(R.string.err_all_blank)
        blank.asReversed().forEach { doc.removePage(it) }
        save(doc, out)
    }
    return listOf(out)
}

/** Saves every picture embedded in the PDF as a PNG file. */
fun PdfEngine.extractImages(src: PdfSource, progress: (Float) -> Unit = {}): List<File> {
    val dir = Files.newJobDir(ctx)
    val result = ArrayList<File>()
    val seen = HashSet<COSBase>()
    openDoc(src).use { doc ->
        fun walk(res: PDResources?, depth: Int) {
            if (res == null || depth > 8) return
            for (name in res.xObjectNames) {
                val obj = runCatching { res.getXObject(name) }.getOrNull() ?: continue
                if (!seen.add(obj.cosObject)) continue
                if (obj is PDFormXObject) walk(obj.resources, depth + 1)
                if (obj is PDImageXObject) {
                    // Skip tiny decorations; a picture that cannot be decoded is skipped too.
                    if (obj.width < 32 || obj.height < 32) continue
                    val bmp = runCatching { obj.image }.getOrNull() ?: continue
                    val file = outFile(dir, src.name, "_image_%03d".format(result.size + 1), "png")
                    file.outputStream().buffered().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bmp.recycle()
                    result.add(file)
                }
            }
        }
        for (i in 0 until doc.numberOfPages) {
            walk(doc.getPage(i).resources, 0)
            progress((i + 1f) / doc.numberOfPages)
        }
    }
    if (result.isEmpty()) throw UserError(R.string.err_no_images)
    return result
}

/** Creates an A4 PDF from typed text. Uses the Android text engine, so Arabic is shaped correctly. */
fun PdfEngine.textToPdf(text: String, sizePt: Float): List<File> {
    if (text.isBlank()) throw UserError(R.string.err_text_empty)
    val dir = Files.newJobDir(ctx)
    val out = outFile(dir, "text", "")
    val pageW = 595
    val pageH = 842
    val margin = 48
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = sizePt; color = Color.BLACK }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, pageW - 2 * margin)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .setLineSpacing(0f, 1.2f)
        .build()
    val doc = PdfDocument()
    try {
        var line = 0
        var number = 1
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var end = line + 1
            while (end < layout.lineCount && layout.getLineBottom(end) - top <= pageH - 2 * margin) end++
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, number++).create())
            val c = page.canvas
            c.translate(margin.toFloat(), (margin - top).toFloat())
            c.clipRect(0, top, pageW - 2 * margin, layout.getLineBottom(end - 1))
            layout.draw(c)
            doc.finishPage(page)
            line = end
        }
        out.outputStream().buffered().use { doc.writeTo(it) }
    } finally {
        doc.close()
    }
    return listOf(out)
}
