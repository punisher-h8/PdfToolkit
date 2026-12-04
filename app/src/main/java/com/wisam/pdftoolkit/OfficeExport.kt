package com.wisam.pdftoolkit

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max

/**
 * PDF to Word (.docx) and PDF to Excel (.xlsx). The files are written directly (they are zip
 * files with a little XML), so no heavy office library is needed.
 * Only text is converted; layout, images and fonts are not.
 */
class OfficeExport(private val ctx: Context) {
    private val pdf = PdfEngine(ctx)

    private fun isArabic(c: Char): Boolean =
        c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'

    private fun mostlyArabic(s: String): Boolean {
        var letters = 0
        var arabic = 0
        for (c in s) {
            if (c.isLetter()) {
                letters++
                if (isArabic(c)) arabic++
            }
        }
        return letters > 0 && arabic * 2 > letters
    }

    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (c in s) {
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> {}
                c.code == 0xFFFE || c.code == 0xFFFF -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun writeZip(out: File, parts: List<Pair<String, String>>) {
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            for ((name, content) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    private val xmlHead = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

    // ------------------------------------------------------------------ Word

    fun toDocx(src: PdfSource, progress: (Float) -> Unit = {}): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = pdf.outFile(dir, src.name, "", "docx")
        val body = StringBuilder()
        var anyText = false
        pdf.openDoc(src).use { doc ->
            val total = doc.numberOfPages
            for (p in 1..total) {
                val stripper = PDFTextStripper()
                stripper.setSortByPosition(true)
                stripper.setStartPage(p)
                stripper.setEndPage(p)
                val lines = stripper.getText(doc).lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (p > 1) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
                for (line in lines) {
                    anyText = true
                    val rtl = mostlyArabic(line)
                    body.append("<w:p>")
                    if (rtl) body.append("<w:pPr><w:bidi/></w:pPr>")
                    body.append("<w:r>")
                    if (rtl) body.append("<w:rPr><w:rtl/></w:rPr>")
                    body.append("<w:t xml:space=\"preserve\">").append(esc(line)).append("</w:t></w:r></w:p>")
                }
                progress(p.toFloat() / total)
            }
        }
        if (!anyText) throw UserError(R.string.err_no_text_ocr)
        val ns = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        val document = xmlHead + "<w:document $ns><w:body>" + body +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"
        val contentTypes = xmlHead +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "</Types>"
        val rels = xmlHead +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
            "</Relationships>"
        writeZip(
            out,
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rels,
                "word/document.xml" to document,
            ),
        )
        return listOf(out)
    }

    // ------------------------------------------------------------------ Excel

    private class Cell(val x: Float, var text: String)

    /** Collects the words of every page with their horizontal positions and groups them into rows of cells. */
    private class RowStripper : PDFTextStripper() {
        val pages = ArrayList<List<List<Cell>>>()
        private var rows = ArrayList<List<Cell>>()
        private var line = ArrayList<Cell>()
        private var lastEnd = Float.NaN

        override fun startPage(page: PDPage) {
            rows = ArrayList()
            line = ArrayList()
            lastEnd = Float.NaN
            super.startPage(page)
        }

        override fun endPage(page: PDPage) {
            flush()
            pages.add(rows)
            super.endPage(page)
        }

        override fun writeString(text: String, textPositions: List<TextPosition>) {
            if (textPositions.isEmpty() || text.isBlank()) return
            val first = textPositions.first()
            val last = textPositions.last()
            val x = first.xDirAdj
            val end = last.xDirAdj + last.widthDirAdj
            val threshold = max(first.widthOfSpace * 3f, first.fontSizeInPt * 1.2f)
            if (line.isNotEmpty() && !lastEnd.isNaN() && x - lastEnd < threshold) {
                line.last().text += " " + text
            } else {
                line.add(Cell(x, text))
            }
            lastEnd = end
        }

        override fun writeLineSeparator() {
            flush()
        }

        private fun flush() {
            if (line.isNotEmpty()) rows.add(line)
            line = ArrayList()
            lastEnd = Float.NaN
        }
    }

    private fun columnName(index: Int): String {
        var n = index
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + n % 26))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.toString()
    }

    private val numberRegex = Regex("^-?\\d{1,15}(\\.\\d+)?$")

    private fun isNumber(s: String): Boolean {
        if (!numberRegex.matches(s)) return false
        val digits = s.removePrefix("-")
        // Keep codes such as 007 as text.
        return !(digits.length > 1 && digits.startsWith("0") && !digits.startsWith("0."))
    }

    fun toXlsx(src: PdfSource, progress: (Float) -> Unit = {}): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = pdf.outFile(dir, src.name, "", "xlsx")
        val stripper = RowStripper()
        stripper.setSortByPosition(true)
        pdf.openDoc(src).use { doc: PDDocument ->
            stripper.getText(doc)
        }
        val pages = stripper.pages
        if (pages.none { it.isNotEmpty() }) throw UserError(R.string.err_no_text_ocr)

        val ns = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
        val sheets = ArrayList<Pair<String, String>>()
        pages.forEachIndexed { pageIndex, rows ->
            // Group the cell start positions into columns.
            val xs = rows.flatMap { r -> r.map { it.x } }.sorted()
            val cols = ArrayList<Float>()
            for (x in xs) if (cols.isEmpty() || x - cols.last() > 14f) cols.add(x)
            val allText = rows.joinToString(" ") { r -> r.joinToString(" ") { it.text } }
            val sb = StringBuilder()
            sb.append(xmlHead).append("<worksheet $ns>")
            if (mostlyArabic(allText)) sb.append("<sheetViews><sheetView rightToLeft=\"1\" workbookViewId=\"0\"/></sheetViews>")
            sb.append("<sheetData>")
            rows.forEachIndexed { rowIndex, row ->
                val byColumn = java.util.TreeMap<Int, String>()
                for (cell in row) {
                    var best = 0
                    var bestDist = Float.MAX_VALUE
                    cols.forEachIndexed { ci, cx ->
                        val d = abs(cx - cell.x)
                        if (d < bestDist) {
                            bestDist = d
                            best = ci
                        }
                    }
                    byColumn[best] = (byColumn[best]?.let { "$it " } ?: "") + cell.text
                }
                sb.append("<row r=\"").append(rowIndex + 1).append("\">")
                for ((ci, value) in byColumn) {
                    val ref = columnName(ci) + (rowIndex + 1)
                    val v = value.trim()
                    if (isNumber(v)) {
                        sb.append("<c r=\"").append(ref).append("\"><v>").append(v).append("</v></c>")
                    } else {
                        sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                            .append(esc(value)).append("</t></is></c>")
                    }
                }
                sb.append("</row>")
            }
            sb.append("</sheetData></worksheet>")
            sheets.add("xl/worksheets/sheet${pageIndex + 1}.xml" to sb.toString())
            progress((pageIndex + 1f) / pages.size)
        }

        val workbook = StringBuilder(xmlHead)
        workbook.append("<workbook $ns xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>")
        val wbRels = StringBuilder(xmlHead)
        wbRels.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        val types = StringBuilder(xmlHead)
        types.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        types.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        types.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        types.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        for (i in sheets.indices) {
            val n = i + 1
            workbook.append("<sheet name=\"Page $n\" sheetId=\"$n\" r:id=\"rId$n\"/>")
            wbRels.append("<Relationship Id=\"rId$n\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet$n.xml\"/>")
            types.append("<Override PartName=\"/xl/worksheets/sheet$n.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        workbook.append("</sheets></workbook>")
        wbRels.append("</Relationships>")
        types.append("</Types>")
        val rels = xmlHead +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

        val parts = ArrayList<Pair<String, String>>()
        parts.add("[Content_Types].xml" to types.toString())
        parts.add("_rels/.rels" to rels)
        parts.add("xl/workbook.xml" to workbook.toString())
        parts.add("xl/_rels/workbook.xml.rels" to wbRels.toString())
        parts.addAll(sheets)
        writeZip(out, parts)
        return listOf(out)
    }
}
