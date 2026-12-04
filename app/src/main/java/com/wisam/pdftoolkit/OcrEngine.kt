package com.wisam.pdftoolkit

import android.content.Context
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import java.io.File
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix

/**
 * Text recognition (Tesseract) for scanned PDFs. Works fully offline: the Arabic and English
 * models are bundled in the app. The result can be a searchable PDF (the original pages plus an
 * invisible text layer), a plain text file, or both.
 */
class OcrEngine(private val ctx: Context) {
    private val pdf = PdfEngine(ctx)

    /** Copies the bundled models to internal storage (once) and returns the folder that contains "tessdata". */
    private fun prepareData(): File {
        val root = File(ctx.filesDir, "ocr")
        val tessdata = File(root, "tessdata").also { it.mkdirs() }
        for (name in listOf("ara.traineddata", "eng.traineddata")) {
            val target = File(tessdata, name)
            if (!target.exists() || target.length() == 0L) {
                ctx.assets.open("tessdata/$name").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        return root
    }

    private fun loadFont(doc: PDDocument): PDFont? = try {
        ctx.assets.open("fonts/Amiri-Regular.ttf").use { PDType0Font.load(doc, it) }
    } catch (e: Exception) {
        null
    }

    /**
     * [languages]: "ara+eng", "eng" or "ara". [dpi]: rendering resolution for recognition.
     */
    fun ocr(
        src: PdfSource, languages: String, makePdf: Boolean, makeTxt: Boolean, dpi: Int,
        progress: (Float) -> Unit = {},
    ): List<File> {
        val dataDir = prepareData()
        val tess = TessBaseAPI()
        try {
            if (!tess.init(dataDir.absolutePath, languages, TessBaseAPI.OEM_LSTM_ONLY)) {
                throw UserError(R.string.err_ocr_init)
            }
            tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)

            val dir = Files.newJobDir(ctx)
            val result = ArrayList<File>()
            val text = StringBuilder()
            val doc: PDDocument? = if (makePdf) pdf.openDoc(src) else null
            try {
                val font: PDFont? = if (doc != null) (loadFont(doc) ?: throw UserError(R.string.err_ocr_font)) else null
                pdf.withRenderer(pdf.renderable(src)) { renderer ->
                    val count = renderer.pageCount
                    for (i in 0 until count) {
                        val bmp = pdf.renderPage(renderer, i, dpi / 72f, 3600)
                        try {
                            tess.setImage(bmp)
                            val pageText = tess.getUTF8Text() ?: ""
                            text.append(pageText).append("\n\n")
                            if (doc != null && font != null) {
                                addInvisibleText(doc, doc.getPage(i), font, tess, bmp.width, bmp.height)
                            }
                        } finally {
                            bmp.recycle()
                        }
                        progress((i + 1f) / count)
                    }
                }
                if (doc != null) {
                    val out = pdf.outFile(dir, src.name, "_ocr")
                    pdf.save(doc, out)
                    result.add(out)
                }
            } finally {
                doc?.close()
            }
            if (makeTxt) {
                if (text.isBlank()) throw UserError(R.string.err_no_text)
                val out = pdf.outFile(dir, src.name, "_ocr", "txt")
                out.writeText(text.toString().trim(), Charsets.UTF_8)
                result.add(out)
            }
            return result
        } finally {
            tess.recycle()
        }
    }

    private fun addInvisibleText(doc: PDDocument, page: PDPage, font: PDFont, tess: TessBaseAPI, bw: Int, bh: Int) {
        val iter = tess.getResultIterator() ?: return
        val geo = PageGeo(page)
        val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
        try {
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.beginText()
                cs.setRenderingMode(RenderingMode.NEITHER)
                iter.begin()
                do {
                    val word = iter.getUTF8Text(level)?.trim()
                    val rect: Rect? = iter.getBoundingRect(level)
                    if (!word.isNullOrEmpty() && rect != null && iter.confidence(level) >= 20f) {
                        writeWord(cs, font, geo, word, rect, bw, bh)
                    }
                } while (iter.next(level))
                cs.endText()
            }
        } finally {
            iter.delete()
        }
    }

    private fun writeWord(
        cs: PDPageContentStream, font: PDFont, geo: PageGeo,
        word: String, r: Rect, bw: Int, bh: Int,
    ) {
        try {
            val wFrac = r.width().toFloat() / bw
            val hFrac = r.height().toFloat() / bh
            val fontSize = max(4f, hFrac * geo.dispH * 0.75f)
            // The bottom of the word box includes the descender, so lift the baseline a little.
            val base = geo.toUser(r.left.toFloat() / bw, r.bottom.toFloat() / bh - hFrac * 0.2f)
            val naturalWidth = font.getStringWidth(word) / 1000f * fontSize
            val sx = if (naturalWidth > 0f) (wFrac * geo.dispW / naturalWidth).coerceIn(0.05f, 20f) else 1f
            val th = Math.toRadians(geo.rot.toDouble())
            val c = cos(th).toFloat()
            val s = sin(th).toFloat()
            cs.setFont(font, fontSize)
            cs.setTextMatrix(PdfMatrix(c * sx, s * sx, -s, c, base.first, base.second))
            cs.showText(word)
        } catch (e: IllegalArgumentException) {
            // A character that the font cannot draw: skip this word.
        }
    }
}
