package com.wisam.pdftoolkit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix

/**
 * All PDF operations. Every function is blocking and must be called from a background thread.
 * Results are written into a fresh folder inside the app cache and returned as [File]s.
 */
class PdfEngine(internal val ctx: Context) {

    companion object {
        const val PRODUCER = "PDF Toolkit - Wisam Al-Kinany"
    }

    // ---------------------------------------------------------------- helpers

    fun openDoc(src: PdfSource): PDDocument =
        PDDocument.load(src.file, src.password, MemoryUsageSetting.setupTempFileOnly())

    /** Opens the file to read its page count. Throws InvalidPasswordException if a password is needed. */
    fun probe(file: File, name: String, password: String): PdfSource {
        return PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            PdfSource(file, name, doc.numberOfPages, password)
        }
    }

    internal fun save(doc: PDDocument, out: File, brand: Boolean = true) {
        doc.setAllSecurityToBeRemoved(true)
        if (brand) doc.documentInformation.setProducer(PRODUCER)
        out.outputStream().buffered().use { doc.save(it) }
    }

    internal fun outFile(dir: File, base: String, suffix: String, ext: String = "pdf"): File {
        var f = File(dir, "${Files.baseName(base)}$suffix.$ext")
        var n = 2
        while (f.exists()) {
            f = File(dir, "${Files.baseName(base)}$suffix ($n).$ext")
            n++
        }
        return f
    }

    /** Returns a file PdfRenderer can read: a decrypted copy if the source has a password. */
    fun renderable(src: PdfSource): File {
        if (src.password.isEmpty()) return src.file
        val dir = File(ctx.cacheDir, "plain").also { it.mkdirs() }
        val f = File(dir, UUID.randomUUID().toString() + ".pdf")
        openDoc(src).use { save(it, f, brand = false) }
        return f
    }

    internal fun <T> withRenderer(file: File, block: (PdfRenderer) -> T): T {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val renderer = PdfRenderer(pfd)
            try {
                return block(renderer)
            } finally {
                renderer.close()
            }
        } finally {
            pfd.close()
        }
    }

    internal fun renderPage(renderer: PdfRenderer, index: Int, scale: Float, maxSide: Int): Bitmap {
        return renderer.openPage(index).use { page ->
            var s = scale
            val longest = max(page.width, page.height) * s
            if (longest > maxSide) s *= maxSide / longest
            val w = max(1, (page.width * s).toInt())
            val h = max(1, (page.height * s).toInt())
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    /**
     * Parses page ranges such as "1-3, 5, 8-" into groups of 0-based page indexes.
     * Each comma separated token becomes one group. Arabic digits and separators are accepted.
     */
    fun parseGroups(raw: String, maxPage: Int): List<List<Int>> {
        val sb = StringBuilder()
        for (ch in raw) {
            val d = Character.digit(ch, 10)
            when {
                d >= 0 -> sb.append(d)
                ch.isWhitespace() -> {}
                ch == ',' || ch == '،' || ch == ';' || ch == '؛' -> sb.append(',')
                ch == '-' || ch == '–' || ch == '—' || ch == '−' -> sb.append('-')
                else -> throw UserError(R.string.err_range)
            }
        }
        val groups = ArrayList<List<Int>>()
        for (token in sb.split(',')) {
            if (token.isEmpty()) continue
            val parts = token.split('-')
            val group: List<Int> = try {
                when (parts.size) {
                    1 -> listOf(parts[0].toInt())
                    2 -> {
                        val a = if (parts[0].isEmpty()) 1 else parts[0].toInt()
                        val b = if (parts[1].isEmpty()) maxPage else parts[1].toInt()
                        if (a <= b) (a..b).toList() else (a downTo b).toList()
                    }
                    else -> throw UserError(R.string.err_range)
                }
            } catch (e: NumberFormatException) {
                throw UserError(R.string.err_range)
            }
            if (group.any { it < 1 || it > maxPage }) throw UserError(R.string.err_range_out)
            groups.add(group.map { it - 1 })
        }
        if (groups.isEmpty()) throw UserError(R.string.err_range)
        return groups
    }

    fun parseRanges(raw: String, maxPage: Int): List<Int> = parseGroups(raw, maxPage).flatten()

    /** Selected pages: all pages when [raw] is blank. */
    internal fun pagesOrAll(raw: String, total: Int): List<Int> =
        if (raw.isBlank()) (0 until total).toList() else parseRanges(raw, total)

    private fun extractInto(doc: PDDocument, indices: List<Int>, out: File) {
        val target = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        try {
            for (i in indices) target.importPage(doc.getPage(i))
            save(target, out)
        } finally {
            target.close()
        }
    }

    // ---------------------------------------------------------------- organize

    fun merge(sources: List<PdfSource>, progress: (Float) -> Unit = {}): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, "merged", "")
        val dest = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        val opened = ArrayList<PDDocument>()
        try {
            val merger = PDFMergerUtility()
            sources.forEachIndexed { i, s ->
                val d = openDoc(s)
                opened.add(d)
                merger.appendDocument(dest, d)
                progress((i + 1f) / sources.size)
            }
            save(dest, out)
        } finally {
            opened.forEach { runCatching { it.close() } }
            runCatching { dest.close() }
        }
        return listOf(out)
    }

    fun splitEvery(src: PdfSource, n: Int, progress: (Float) -> Unit = {}): List<File> {
        if (n < 1) throw UserError(R.string.err_number)
        val dir = Files.newJobDir(ctx)
        val result = ArrayList<File>()
        openDoc(src).use { doc ->
            val total = doc.numberOfPages
            val parts = (total + n - 1) / n
            var start = 0
            var part = 1
            while (start < total) {
                val end = min(start + n, total)
                val out = outFile(dir, src.name, "_part$part")
                extractInto(doc, (start until end).toList(), out)
                result.add(out)
                progress(part.toFloat() / parts)
                start = end
                part++
            }
        }
        return result
    }

    /** Each comma separated range in [ranges] becomes its own PDF file. */
    fun splitByRanges(src: PdfSource, ranges: String, progress: (Float) -> Unit = {}): List<File> {
        val dir = Files.newJobDir(ctx)
        val result = ArrayList<File>()
        openDoc(src).use { doc ->
            val groups = parseGroups(ranges, doc.numberOfPages)
            groups.forEachIndexed { i, g ->
                val out = outFile(dir, src.name, "_part${i + 1}")
                extractInto(doc, g, out)
                result.add(out)
                progress((i + 1f) / groups.size)
            }
        }
        return result
    }

    /** Keeps the listed pages, in the order given (also reorders and duplicates). */
    fun extractPages(src: PdfSource, ranges: String): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_extracted")
        openDoc(src).use { doc ->
            extractInto(doc, parseRanges(ranges, doc.numberOfPages), out)
        }
        return listOf(out)
    }

    fun deletePages(src: PdfSource, ranges: String): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_edited")
        openDoc(src).use { doc ->
            val del = parseRanges(ranges, doc.numberOfPages).toSortedSet().toList().reversed()
            if (del.size >= doc.numberOfPages) throw UserError(R.string.err_delete_all)
            del.forEach { doc.removePage(it) }
            save(doc, out)
        }
        return listOf(out)
    }

    fun rotate(src: PdfSource, ranges: String, degrees: Int): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_rotated")
        openDoc(src).use { doc ->
            for (i in pagesOrAll(ranges, doc.numberOfPages).toSet()) {
                val p = doc.getPage(i)
                p.setRotation(((p.rotation + degrees) % 360 + 360) % 360)
            }
            save(doc, out)
        }
        return listOf(out)
    }

    /** Crops [leftPct]..[bottomPct] percent from each side of the selected pages. */
    fun crop(
        src: PdfSource, ranges: String,
        leftPct: Float, topPct: Float, rightPct: Float, bottomPct: Float,
    ): List<File> {
        if (leftPct + rightPct >= 90f || topPct + bottomPct >= 90f) throw UserError(R.string.err_crop)
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_cropped")
        openDoc(src).use { doc ->
            for (i in pagesOrAll(ranges, doc.numberOfPages).toSet()) {
                val p = doc.getPage(i)
                val box = p.cropBox ?: p.mediaBox
                val w = box.width
                val h = box.height
                val newBox = PDRectangle(
                    box.lowerLeftX + w * leftPct / 100f,
                    box.lowerLeftY + h * bottomPct / 100f,
                    w * (1f - (leftPct + rightPct) / 100f),
                    h * (1f - (topPct + bottomPct) / 100f),
                )
                p.setCropBox(newBox)
            }
            save(doc, out)
        }
        return listOf(out)
    }

    /**
     * Builds a PDF from the pages the user arranged: pages can come from several PDFs, be rotated,
     * duplicated, reordered, or be blank ([PageSpec.source] == null).
     */
    fun assemble(specs: List<PageSpec>, progress: (Float) -> Unit = {}): List<File> {
        if (specs.isEmpty()) throw UserError(R.string.err_delete_all)
        val dir = Files.newJobDir(ctx)
        val firstSource = specs.firstOrNull { it.source != null }?.source
        val out = outFile(dir, firstSource?.name ?: "document", "_organized")
        val dest = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        val opened = HashMap<File, PDDocument>()
        try {
            var blankW = PDRectangle.A4.width
            var blankH = PDRectangle.A4.height
            if (firstSource != null) {
                val first = specs.first { it.source != null }
                val d = openDoc(firstSource).also { opened[firstSource.file] = it }
                val box = d.getPage(first.index).mediaBox
                blankW = box.width
                blankH = box.height
            }
            specs.forEachIndexed { i, spec ->
                val s = spec.source
                if (s == null) {
                    dest.addPage(PDPage(PDRectangle(blankW, blankH)))
                } else {
                    val d = opened.getOrPut(s.file) { openDoc(s) }
                    val imported = dest.importPage(d.getPage(spec.index))
                    if (spec.rotation != 0) {
                        imported.setRotation(((imported.rotation + spec.rotation) % 360 + 360) % 360)
                    }
                }
                progress((i + 1f) / specs.size)
            }
            save(dest, out)
        } finally {
            opened.values.forEach { runCatching { it.close() } }
            runCatching { dest.close() }
        }
        return listOf(out)
    }

    // ---------------------------------------------------------------- convert

    /**
     * Builds a PDF from images. [fitA4] true: A4 pages (landscape for wide images);
     * false: each page has the size of its image.
     */
    fun imagesToPdf(
        uris: List<Uri>, fitA4: Boolean, quality: Float,
        progress: (Float) -> Unit = {},
        baseName: String = "images",
    ): List<File> {
        val dir = Files.newJobDir(ctx)
        // "$baseName.pdf" so that a dot inside the chosen name is kept by Files.baseName.
        val out = outFile(dir, "$baseName.pdf", "")
        val doc = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        try {
            uris.forEachIndexed { i, uri ->
                val bmp = ImageUtil.decode(ctx, uri, 2600)
                try {
                    val bw = bmp.width.toFloat()
                    val bh = bmp.height.toFloat()
                    val pageW: Float
                    val pageH: Float
                    if (fitA4) {
                        val a4 = PDRectangle.A4
                        if (bw > bh) {
                            pageW = a4.height; pageH = a4.width
                        } else {
                            pageW = a4.width; pageH = a4.height
                        }
                    } else {
                        pageW = bw * 72f / 150f
                        pageH = bh * 72f / 150f
                    }
                    val scale = min(pageW / bw, pageH / bh)
                    val w = bw * scale
                    val h = bh * scale
                    val page = PDPage(PDRectangle(pageW, pageH))
                    doc.addPage(page)
                    val img = JPEGFactory.createFromImage(doc, bmp, quality)
                    PDPageContentStream(doc, page).use { cs ->
                        cs.drawImage(img, (pageW - w) / 2f, (pageH - h) / 2f, w, h)
                    }
                } finally {
                    bmp.recycle()
                }
                progress((i + 1f) / uris.size)
            }
            save(doc, out)
        } finally {
            doc.close()
        }
        return listOf(out)
    }

    /** Renders pages to PNG or JPEG files. */
    fun pdfToImages(
        src: PdfSource, ranges: String, png: Boolean, dpi: Int,
        progress: (Float) -> Unit = {},
    ): List<File> {
        val dir = Files.newJobDir(ctx)
        val result = ArrayList<File>()
        withRenderer(renderable(src)) { renderer ->
            val pages = pagesOrAll(ranges, renderer.pageCount)
            pages.forEachIndexed { n, index ->
                val bmp = renderPage(renderer, index, dpi / 72f, 4096)
                try {
                    val out = outFile(dir, src.name, "_page_%03d".format(index + 1), if (png) "png" else "jpg")
                    out.outputStream().buffered().use {
                        bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it)
                    }
                    result.add(out)
                } finally {
                    bmp.recycle()
                }
                progress((n + 1f) / pages.size)
            }
        }
        return result
    }

    fun extractText(src: PdfSource): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "", "txt")
        openDoc(src).use { doc ->
            val stripper = PDFTextStripper()
            stripper.setSortByPosition(true)
            val text = stripper.getText(doc)
            if (text.isBlank()) throw UserError(R.string.err_no_text)
            out.writeText(text, Charsets.UTF_8)
        }
        return listOf(out)
    }

    // ---------------------------------------------------------------- optimize

    /** Re-renders every page as an image (optionally transformed) and rebuilds the PDF from those images. */
    private fun rasterize(
        src: PdfSource, out: File, dpi: Int, quality: Float, maxSide: Int,
        transform: ((Bitmap) -> Bitmap)?, progress: (Float) -> Unit,
    ) {
        val doc = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        try {
            withRenderer(renderable(src)) { renderer ->
                val count = renderer.pageCount
                for (i in 0 until count) {
                    var wPt = 0f
                    var hPt = 0f
                    renderer.openPage(i).use { p -> wPt = p.width.toFloat(); hPt = p.height.toFloat() }
                    val raw = renderPage(renderer, i, dpi / 72f, maxSide)
                    val bmp = if (transform != null) transform(raw) else raw
                    if (bmp !== raw) raw.recycle()
                    try {
                        val page = PDPage(PDRectangle(wPt, hPt))
                        doc.addPage(page)
                        val img = JPEGFactory.createFromImage(doc, bmp, quality)
                        PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, 0f, 0f, wPt, hPt) }
                    } finally {
                        bmp.recycle()
                    }
                    progress((i + 1f) / count)
                }
            }
            runCatching { doc.setDocumentInformation(openDoc(src).use { it.documentInformation }) }
            save(doc, out)
        } finally {
            doc.close()
        }
    }

    /**
     * Compression. [strong] false: rewrite the file only (keeps text, small savings).
     * [strong] true: every page is re-rendered as a JPEG image (large savings, text is no longer selectable).
     */
    fun compress(
        src: PdfSource, strong: Boolean, dpi: Int, quality: Float,
        progress: (Float) -> Unit = {},
    ): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_compressed")
        if (!strong) {
            openDoc(src).use { save(it, out) }
        } else {
            rasterize(src, out, dpi, quality, 3000, null, progress)
        }
        return listOf(out)
    }

    /** Grayscale (or pure black and white) version of the PDF. Pages become images. */
    fun grayscale(
        src: PdfSource, blackWhite: Boolean, dpi: Int, quality: Float,
        progress: (Float) -> Unit = {},
    ): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, if (blackWhite) "_bw" else "_gray")
        rasterize(src, out, dpi, quality, 3500, { ImageUtil.toGray(it, blackWhite) }, progress)
        return listOf(out)
    }

    fun cleanMetadata(src: PdfSource): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_clean")
        openDoc(src).use { doc ->
            doc.setDocumentInformation(PDDocumentInformation())
            doc.documentCatalog.setMetadata(null)
            save(doc, out, brand = false)
        }
        return listOf(out)
    }

    class Info(val title: String, val author: String, val subject: String, val keywords: String)

    fun readInfo(src: PdfSource): Info =
        openDoc(src).use { doc ->
            val i = doc.documentInformation
            Info(i.title ?: "", i.author ?: "", i.subject ?: "", i.keywords ?: "")
        }

    fun writeInfo(src: PdfSource, info: Info): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_info")
        openDoc(src).use { doc ->
            val i = doc.documentInformation
            i.setTitle(info.title.ifBlank { null })
            i.setAuthor(info.author.ifBlank { null })
            i.setSubject(info.subject.ifBlank { null })
            i.setKeywords(info.keywords.ifBlank { null })
            save(doc, out, brand = false)
        }
        return listOf(out)
    }

    fun protect(src: PdfSource, password: String): List<File> {
        if (password.length < 4) throw UserError(R.string.err_password_short)
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_protected")
        openDoc(src).use { doc ->
            if (doc.isEncrypted) throw UserError(R.string.err_already_protected)
            doc.documentInformation.setProducer(PRODUCER)
            val policy = StandardProtectionPolicy(UUID.randomUUID().toString(), password, AccessPermission())
            policy.setEncryptionKeyLength(128)
            policy.setPreferAES(true)
            doc.protect(policy)
            out.outputStream().buffered().use { doc.save(it) }
        }
        return listOf(out)
    }

    fun unlock(src: PdfSource): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_unlocked")
        openDoc(src).use { save(it, out) }
        return listOf(out)
    }

    // ---------------------------------------------------------------- stamps

    fun watermark(
        src: PdfSource, ranges: String, text: String,
        sizePt: Float, opacity: Float, angle: Float, color: Int,
    ): List<File> {
        if (text.isBlank()) throw UserError(R.string.err_text_empty)
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_watermark")
        openDoc(src).use { doc ->
            val quality = 4f // bitmap pixels per PDF point, for a sharp result
            val bmp = ImageUtil.textBitmap(text.trim(), sizePt * quality, color, true)
            try {
                val img = LosslessFactory.createFromImage(doc, bmp)
                val w = bmp.width / quality
                val h = bmp.height / quality
                val gs = PDExtendedGraphicsState()
                gs.setNonStrokingAlphaConstant(opacity)
                for (i in pagesOrAll(ranges, doc.numberOfPages).toSet()) {
                    val page = doc.getPage(i)
                    val box = page.mediaBox
                    val cx = box.lowerLeftX + box.width / 2f
                    val cy = box.lowerLeftY + box.height / 2f
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        cs.setGraphicsStateParameters(gs)
                        cs.transform(PdfMatrix.getRotateInstance(Math.toRadians(angle.toDouble()), cx, cy))
                        cs.drawImage(img, -w / 2f, -h / 2f, w, h)
                    }
                }
            } finally {
                bmp.recycle()
            }
            save(doc, out)
        }
        return listOf(out)
    }

    /** [position]: 0 = left, 1 = center, 2 = right (bottom of the page). */
    fun pageNumbers(
        src: PdfSource, ranges: String, position: Int, withTotal: Boolean,
        startAt: Int, arabicDigits: Boolean, sizePt: Float,
    ): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_numbered")
        openDoc(src).use { doc ->
            val total = doc.numberOfPages
            val selected = pagesOrAll(ranges, total)
            for (i in selected.toSet()) {
                val label = if (withTotal) {
                    digits(startAt + i, arabicDigits) + " / " + digits(startAt + total - 1, arabicDigits)
                } else digits(startAt + i, arabicDigits)
                stampText(doc, doc.getPage(i), label, position, top = false, sizePt = sizePt)
            }
            save(doc, out)
        }
        return listOf(out)
    }

    private fun digits(n: Int, arabic: Boolean): String {
        val s = n.toString()
        return if (arabic) s.map { ('٠' + (it - '0')) }.joinToString("") else s
    }

    /** Draws a line of text near the top or the bottom edge of [page]. [position]: 0 left, 1 center, 2 right. */
    private fun stampText(doc: PDDocument, page: PDPage, label: String, position: Int, top: Boolean, sizePt: Float) {
        val scale = 4f
        val bmp = ImageUtil.textBitmap(label, sizePt * scale, Color.DKGRAY, false)
        try {
            val w = bmp.width / scale
            val h = bmp.height / scale
            // Positions are measured on the page as displayed, so rotated pages are stamped correctly.
            val geo = PageGeo(page)
            val margin = 24f
            val x = when (position) {
                0 -> margin
                2 -> geo.dispW - margin - w
                else -> (geo.dispW - w) / 2f
            }
            val fromEdge = margin / 2f + h / 2f
            val cy = if (top) fromEdge else geo.dispH - fromEdge
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                placeBitmap(doc, cs, geo, bmp, (x + w / 2f) / geo.dispW, cy / geo.dispH, w, h)
            }
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Adds a header and/or footer. The texts may contain {page}, {total} and {date}.
     * [position]: 0 left, 1 center, 2 right.
     */
    fun headerFooter(
        src: PdfSource, ranges: String, header: String, footer: String,
        position: Int, sizePt: Float,
    ): List<File> {
        if (header.isBlank() && footer.isBlank()) throw UserError(R.string.err_text_empty)
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_header")
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date())
        openDoc(src).use { doc ->
            val total = doc.numberOfPages
            for (i in pagesOrAll(ranges, total).toSet()) {
                fun fill(t: String) = t.replace("{page}", (i + 1).toString())
                    .replace("{total}", total.toString())
                    .replace("{date}", date)
                val page = doc.getPage(i)
                if (header.isNotBlank()) stampText(doc, page, fill(header), position, top = true, sizePt = sizePt)
                if (footer.isNotBlank()) stampText(doc, page, fill(footer), position, top = false, sizePt = sizePt)
            }
            save(doc, out)
        }
        return listOf(out)
    }

    // ---------------------------------------------------------------- forms

    fun readForm(src: PdfSource): List<FormField> =
        openDoc(src).use { doc ->
            val form = doc.documentCatalog.acroForm ?: return@use emptyList<FormField>()
            val list = ArrayList<FormField>()
            for (f in form.fieldTree) {
                if (f is PDNonTerminalField) continue
                val name = f.fullyQualifiedName ?: continue
                when (f) {
                    is PDTextField ->
                        list.add(FormField(name, FormField.TEXT, f.value ?: "", emptyList(), f.isReadOnly))
                    is PDCheckBox ->
                        list.add(FormField(name, FormField.CHECK, if (f.isChecked) "true" else "false", emptyList(), f.isReadOnly))
                    is PDRadioButton ->
                        list.add(FormField(name, FormField.CHOICE, f.value ?: "", f.onValues.toList(), f.isReadOnly))
                    is PDChoice -> {
                        val options = f.optionsExportValues.ifEmpty { f.options }
                        list.add(FormField(name, FormField.CHOICE, f.value.firstOrNull() ?: "", options, f.isReadOnly))
                    }
                    else -> {}
                }
            }
            list
        }

    /** [values] holds only the fields the user changed. */
    fun fillForm(src: PdfSource, values: Map<String, String>, flatten: Boolean): List<File> {
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_filled")
        openDoc(src).use { doc ->
            val form = doc.documentCatalog.acroForm ?: throw UserError(R.string.err_no_form)
            var failed = 0
            for ((name, value) in values) {
                val f = form.getField(name) ?: continue
                try {
                    when (f) {
                        is PDCheckBox -> if (value == "true") f.check() else f.unCheck()
                        is PDRadioButton -> if (value.isNotEmpty()) f.setValue(value)
                        is PDChoice -> if (value.isNotEmpty()) f.setValue(value)
                        is PDTextField -> f.setValue(value)
                        else -> {}
                    }
                } catch (e: Exception) {
                    // Usually: the form font has no glyph for a character (for example Arabic).
                    failed++
                }
            }
            if (failed > 0) {
                // The values are stored; viewers are asked to draw the fields themselves.
                form.setNeedAppearances(true)
                if (flatten) throw UserError(R.string.err_form_font)
            } else if (flatten) {
                form.flatten()
            }
            save(doc, out)
        }
        return listOf(out)
    }

    // ---------------------------------------------------------------- page editor (sign / annotate / redact)

    /** [edits]: page index -> items. Pages with a [RectItem] are flattened to an image. */
    fun applyEdits(
        src: PdfSource, edits: Map<Int, List<EditItem>>,
        progress: (Float) -> Unit = {},
    ): List<File> {
        if (edits.values.all { it.isEmpty() }) throw UserError(R.string.err_no_edits)
        val dir = Files.newJobDir(ctx)
        val out = outFile(dir, src.name, "_edited")
        val needRaster = edits.values.any { items -> items.any { it is RectItem } }
        val plain = if (needRaster) renderable(src) else null
        openDoc(src).use { doc ->
            val dest = PDDocument(MemoryUsageSetting.setupTempFileOnly())
            try {
                val total = doc.numberOfPages
                val body = { renderer: PdfRenderer? ->
                    for (i in 0 until total) {
                        val items = edits[i].orEmpty()
                        if (renderer != null && items.any { it is RectItem }) {
                            rasterEditedPage(dest, renderer, i, items)
                        } else {
                            val page = dest.importPage(doc.getPage(i))
                            if (items.isNotEmpty()) drawVector(dest, page, items)
                        }
                        progress((i + 1f) / total)
                    }
                }
                if (plain != null) withRenderer(plain) { body(it) } else body(null)
                dest.setDocumentInformation(doc.documentInformation)
                save(dest, out)
            } finally {
                dest.close()
            }
        }
        return listOf(out)
    }

    private fun rasterEditedPage(dest: PDDocument, renderer: PdfRenderer, index: Int, items: List<EditItem>) {
        var wPt = 0f
        var hPt = 0f
        renderer.openPage(index).use { p -> wPt = p.width.toFloat(); hPt = p.height.toFloat() }
        val bmp = renderPage(renderer, index, 200f / 72f, 3500)
        try {
            EditRender.draw(Canvas(bmp), bmp.width.toFloat(), bmp.height.toFloat(), items)
            val page = PDPage(PDRectangle(wPt, hPt))
            dest.addPage(page)
            val img = JPEGFactory.createFromImage(dest, bmp, 0.88f)
            PDPageContentStream(dest, page).use { cs -> cs.drawImage(img, 0f, 0f, wPt, hPt) }
        } finally {
            bmp.recycle()
        }
    }

    private fun drawVector(doc: PDDocument, page: PDPage, items: List<EditItem>) {
        val geo = PageGeo(page)
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for (item in items) {
                when (item) {
                    is StrokeItem -> {
                        val pts = item.points
                        if (pts.isEmpty()) continue
                        val gs = PDExtendedGraphicsState()
                        gs.setStrokingAlphaConstant(item.alpha)
                        gs.setNonStrokingAlphaConstant(item.alpha)
                        cs.saveGraphicsState()
                        cs.setGraphicsStateParameters(gs)
                        cs.setStrokingColor(Color.red(item.color), Color.green(item.color), Color.blue(item.color))
                        cs.setLineWidth(max(0.5f, item.widthFrac * geo.dispW))
                        cs.setLineCapStyle(1)
                        cs.setLineJoinStyle(1)
                        val first = geo.toUser(pts[0].first, pts[0].second)
                        cs.moveTo(first.first, first.second)
                        if (pts.size == 1) {
                            cs.lineTo(first.first + 0.01f, first.second)
                        } else {
                            for (k in 1 until pts.size) {
                                val p = geo.toUser(pts[k].first, pts[k].second)
                                cs.lineTo(p.first, p.second)
                            }
                        }
                        cs.stroke()
                        cs.restoreGraphicsState()
                    }
                    is ImageItem -> {
                        val wPt = item.wFrac * geo.dispW
                        val hPt = wPt * item.bitmap.height / item.bitmap.width
                        placeBitmap(doc, cs, geo, item.bitmap, item.cx, item.cy, wPt, hPt)
                    }
                    is TextItem -> {
                        val scale = 4f
                        val sizePt = item.sizeFrac * geo.dispW
                        val tb = ImageUtil.textBitmap(item.text, sizePt * scale, item.color, false)
                        try {
                            placeBitmap(doc, cs, geo, tb, item.cx, item.cy, tb.width / scale, tb.height / scale)
                        } finally {
                            tb.recycle()
                        }
                    }
                    is RectItem -> {}
                }
            }
        }
    }

    private fun placeBitmap(
        doc: PDDocument, cs: PDPageContentStream, geo: PageGeo, bmp: Bitmap,
        cx: Float, cy: Float, wPt: Float, hPt: Float,
    ) {
        val img = LosslessFactory.createFromImage(doc, bmp)
        val c = geo.toUser(cx, cy)
        cs.saveGraphicsState()
        // The page is shown rotated by geo.rot, so the content is turned back by the same angle.
        cs.transform(PdfMatrix.getRotateInstance(Math.toRadians(geo.rot.toDouble()), c.first, c.second))
        cs.drawImage(img, -wPt / 2f, -hPt / 2f, wPt, hPt)
        cs.restoreGraphicsState()
    }
}
