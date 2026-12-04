package com.wisam.pdftoolkit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Compares two PDFs: text differences per page (line by line) and a visual pixel difference. Produces a PDF report. */
class PdfCompare(private val ctx: Context) {
    private val pdf = PdfEngine(ctx)

    private class PageResult(
        val page: Int,
        val removed: List<String>,
        val added: List<String>,
        val visualPercent: Float?,
    )

    private fun pageLines(src: PdfSource): List<List<String>> =
        pdf.openDoc(src).use { doc ->
            (1..doc.numberOfPages).map { p ->
                val s = PDFTextStripper()
                s.setSortByPosition(true)
                s.setStartPage(p)
                s.setEndPage(p)
                s.getText(doc).lines().map { it.trim() }.filter { it.isNotEmpty() }
            }
        }

    /** Returns (removed from a, added in b) using the longest common subsequence of lines. */
    private fun diff(a: List<String>, b: List<String>): Pair<List<String>, List<String>> {
        if (a.size.toLong() * b.size > 4_000_000L) {
            val sb = b.toHashSet()
            val sa = a.toHashSet()
            return Pair(a.filter { it !in sb }, b.filter { it !in sa })
        }
        val n = a.size
        val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else max(dp[i + 1][j], dp[i][j + 1])
        }
        val removed = ArrayList<String>()
        val added = ArrayList<String>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> removed.add(a[i++])
                else -> added.add(b[j++])
            }
        }
        while (i < n) removed.add(a[i++])
        while (j < m) added.add(b[j++])
        return Pair(removed, added)
    }

    private fun visualDiff(ra: android.graphics.pdf.PdfRenderer, rb: android.graphics.pdf.PdfRenderer, i: Int): Float? {
        if (i >= ra.pageCount || i >= rb.pageCount) return null
        val a = pdf.renderPage(ra, i, 0.6f, 1000)
        val b = pdf.renderPage(rb, i, 0.6f, 1000)
        try {
            val w = min(a.width, b.width)
            val h = min(a.height, b.height)
            if (w <= 0 || h <= 0) return null
            val pa = IntArray(w * h)
            val pb = IntArray(w * h)
            a.getPixels(pa, 0, w, 0, 0, w, h)
            b.getPixels(pb, 0, w, 0, 0, w, h)
            var diff = 0
            for (k in pa.indices) {
                val x = pa[k]
                val y = pb[k]
                val d = abs(Color.red(x) - Color.red(y)) + abs(Color.green(x) - Color.green(y)) + abs(Color.blue(x) - Color.blue(y))
                if (d > 60) diff++
            }
            var percent = diff * 100f / (w * h)
            // Different page sizes count as a difference too.
            if (abs(a.width - b.width) > 4 || abs(a.height - b.height) > 4) percent = max(percent, 100f)
            return percent
        } finally {
            a.recycle()
            b.recycle()
        }
    }

    /** @return the report, and the number of pages that differ. */
    fun compare(a: PdfSource, b: PdfSource, progress: (Float) -> Unit = {}): Pair<File, Int> {
        val la = pageLines(a)
        val lb = pageLines(b)
        val total = max(la.size, lb.size)
        val results = ArrayList<PageResult>()
        pdf.withRenderer(pdf.renderable(a)) { ra ->
            pdf.withRenderer(pdf.renderable(b)) { rb ->
                for (i in 0 until total) {
                    val (removed, added) = diff(la.getOrElse(i) { emptyList() }, lb.getOrElse(i) { emptyList() })
                    results.add(PageResult(i + 1, removed, added, visualDiff(ra, rb, i)))
                    progress((i + 1f) / total)
                }
            }
        }
        val different = results.count { it.removed.isNotEmpty() || it.added.isNotEmpty() || (it.visualPercent ?: 0f) > 0.5f }
        val dir = Files.newJobDir(ctx)
        val out = File(dir, "comparison_report.pdf")
        writeReport(out, a.name, b.name, la.size, lb.size, results, different)
        return Pair(out, different)
    }

    private fun writeReport(
        out: File, nameA: String, nameB: String, pagesA: Int, pagesB: Int,
        results: List<PageResult>, different: Int,
    ) {
        val pageW = 595
        val pageH = 842
        val margin = 40
        val width = pageW - margin * 2
        val red = Color.rgb(190, 30, 30)
        val green = Color.rgb(20, 130, 50)
        val base = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        val head = TextPaint(base).apply { textSize = 16f; typeface = Typeface.DEFAULT_BOLD }

        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            canvas = page!!.canvas
            y = margin.toFloat()
        }

        fun block(text: CharSequence, paint: TextPaint, gap: Float = 6f) {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .build()
            var line = 0
            while (line < layout.lineCount) {
                if (page == null || y + 16f > pageH - margin) newPage()
                val room = pageH - margin - y
                var end = line
                val startTop = layout.getLineTop(line)
                while (end < layout.lineCount && layout.getLineBottom(end) - startTop <= room) end++
                if (end == line) end = line + 1
                canvas!!.save()
                canvas!!.translate(margin.toFloat(), y - startTop)
                canvas!!.clipRect(0f, startTop.toFloat(), width.toFloat(), layout.getLineBottom(end - 1).toFloat())
                layout.draw(canvas!!)
                canvas!!.restore()
                y += layout.getLineBottom(end - 1) - startTop
                line = end
            }
            y += gap
        }

        newPage()
        block(ctx.getString(R.string.cmp_title), head, 10f)
        block("A: $nameA ($pagesA)\nB: $nameB ($pagesB)", base, 10f)
        block(ctx.getString(R.string.cmp_summary, different, results.size), head.apply { textSize = 13f }, 12f)

        for (r in results) {
            val changed = r.removed.isNotEmpty() || r.added.isNotEmpty() || (r.visualPercent ?: 0f) > 0.5f
            val title = ctx.getString(R.string.cmp_page, r.page) + " — " +
                if (changed) ctx.getString(R.string.cmp_differs) else ctx.getString(R.string.cmp_same)
            block(title, TextPaint(base).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 12f }, 3f)
            if (!changed) continue
            if (r.visualPercent != null) {
                block(ctx.getString(R.string.cmp_visual, r.visualPercent), base, 3f)
            }
            val sb = SpannableStringBuilder()
            fun addAll(prefix: String, items: List<String>, color: Int) {
                for (item in items.take(200)) {
                    val start = sb.length
                    sb.append(prefix).append(item).append('\n')
                    sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (items.size > 200) sb.append("…\n")
            }
            addAll("− ", r.removed, red)
            addAll("+ ", r.added, green)
            if (sb.isNotEmpty()) block(sb.trimEnd(), base, 10f) else y += 6f
        }
        page?.let { doc.finishPage(it) }
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
    }
}
