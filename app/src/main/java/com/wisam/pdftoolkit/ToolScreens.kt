@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.wisam.pdftoolkit

import android.graphics.Color as AColor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun rememberEngine(): PdfEngine {
    val ctx = LocalContext.current
    return remember { PdfEngine(ctx) }
}

/** Routes a [Tool] to its screen. */
@Composable
fun ToolScreen(tool: Tool, onBack: () -> Unit) {
    when (tool) {
        Tool.ORGANIZE -> OrganizerScreen(onBack)
        Tool.MERGE -> MergeTool(onBack)
        Tool.SPLIT -> SplitTool(onBack)
        Tool.EXTRACT -> ExtractTool(onBack)
        Tool.DELETE -> DeleteTool(onBack)
        Tool.ROTATE -> RotateTool(onBack)
        Tool.CROP -> CropTool(onBack)
        Tool.SCAN -> ScannerScreen(onBack)
        Tool.IMAGES_TO_PDF -> ImagesToPdfTool(onBack)
        Tool.PDF_TO_IMAGES -> PdfToImagesTool(onBack)
        Tool.EXTRACT_TEXT -> ExtractTextTool(onBack)
        Tool.OCR -> OcrTool(onBack)
        Tool.TO_WORD -> OfficeTool(onBack, excel = false)
        Tool.TO_EXCEL -> OfficeTool(onBack, excel = true)
        Tool.SIGN -> EditorScreen(EditorKind.SIGN, onBack)
        Tool.ANNOTATE -> EditorScreen(EditorKind.ANNOTATE, onBack)
        Tool.REDACT -> EditorScreen(EditorKind.REDACT, onBack)
        Tool.FORMS -> FormsTool(onBack)
        Tool.WATERMARK -> WatermarkTool(onBack)
        Tool.PAGE_NUMBERS -> PageNumbersTool(onBack)
        Tool.HEADER_FOOTER -> HeaderFooterTool(onBack)
        Tool.COMPRESS -> CompressTool(onBack)
        Tool.GRAYSCALE -> GrayscaleTool(onBack)
        Tool.PROTECT -> ProtectTool(onBack)
        Tool.UNLOCK -> UnlockTool(onBack)
        Tool.INFO -> InfoTool(onBack)
        Tool.CLEAN_METADATA -> CleanMetadataTool(onBack)
        Tool.COMPARE -> CompareTool(onBack)
        Tool.BATCH -> BatchTool(onBack)
        Tool.NUP -> NupTool(onBack)
        Tool.RESIZE_A4 -> ResizeA4Tool(onBack)
        Tool.REMOVE_BLANK -> RemoveBlankTool(onBack)
        Tool.EXTRACT_IMAGES -> ExtractImagesTool(onBack)
        Tool.TEXT_TO_PDF -> TextToPdfTool(onBack)
    }
}

/** Pick one PDF, show [options], run [work] on a background thread. */
@Composable
private fun SingleTool(
    title: Int, onBack: () -> Unit, runLabel: Int = R.string.action_run,
    options: @Composable ColumnScope.(PdfSource) -> Unit = {},
    work: (PdfSource, (Float) -> Unit) -> List<File>,
) {
    ToolFrame(title, onBack) {
        var src by remember { mutableStateOf<PdfSource?>(null) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        PdfPickerCard(src, { src = it; job.clear() })
        val s = src
        if (s != null) options(s)
        JobSection(job, s != null, runLabel) { if (s != null) job.run(scope) { p -> work(s, p) } }
    }
}

@Composable
private fun RangesField(value: String, onChange: (String) -> Unit, src: PdfSource, required: Boolean = false) {
    TextInput(
        label = if (required) R.string.field_pages_required else R.string.field_pages,
        value = value, onChange = onChange, hint = R.string.hint_pages,
    )
    Text(stringResource(R.string.total_pages, src.pages), style = MaterialTheme.typography.bodySmall)
}

private fun number(s: String): Int = s.trim().toIntOrNull() ?: throw UserError(R.string.err_number)

// ------------------------------------------------------------------ organize

@Composable
private fun MergeTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    ToolFrame(R.string.tool_merge, onBack) {
        var items by remember { mutableStateOf(emptyList<PdfSource>()) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        MultiPdfCard(items, { items = it; job.clear() })
        HintText(R.string.hint_merge)
        JobSection(job, items.size >= 2) { job.run(scope) { p -> engine.merge(items, p) } }
    }
}

@Composable
private fun SplitTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var mode by remember { mutableIntStateOf(0) }
    var every by remember { mutableStateOf("1") }
    var ranges by remember { mutableStateOf("") }
    SingleTool(R.string.tool_split, onBack, options = { s ->
        ChipChoice(listOf(R.string.split_every, R.string.split_ranges), mode) { mode = it }
        if (mode == 0) TextInput(R.string.field_every_n, every, { every = it }, KeyboardType.Number)
        else {
            TextInput(R.string.field_groups, ranges, { ranges = it }, hint = R.string.hint_groups)
            Text(stringResource(R.string.total_pages, s.pages), style = MaterialTheme.typography.bodySmall)
        }
    }) { s, p ->
        if (mode == 0) engine.splitEvery(s, number(every).coerceAtLeast(1), p) else engine.splitByRanges(s, ranges, p)
    }
}

@Composable
private fun ExtractTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    SingleTool(R.string.tool_extract, onBack, options = { s -> RangesField(ranges, { ranges = it }, s, true) }) { s, _ ->
        if (ranges.isBlank()) throw UserError(R.string.err_range)
        engine.extractPages(s, ranges)
    }
}

@Composable
private fun DeleteTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    SingleTool(R.string.tool_delete, onBack, options = { s -> RangesField(ranges, { ranges = it }, s, true) }) { s, _ ->
        if (ranges.isBlank()) throw UserError(R.string.err_range)
        engine.deletePages(s, ranges)
    }
}

@Composable
private fun RotateTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    var deg by remember { mutableIntStateOf(0) }
    SingleTool(R.string.tool_rotate, onBack, options = { s ->
        RangesField(ranges, { ranges = it }, s)
        ChipChoice(listOf(R.string.rot_90, R.string.rot_180, R.string.rot_270), deg) { deg = it }
    }) { s, _ -> engine.rotate(s, ranges, intArrayOf(90, 180, 270)[deg]) }
}

@Composable
private fun CropTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    var l by remember { mutableFloatStateOf(0f) }
    var t by remember { mutableFloatStateOf(0f) }
    var r by remember { mutableFloatStateOf(0f) }
    var b by remember { mutableFloatStateOf(0f) }
    SingleTool(R.string.tool_crop, onBack, options = { s ->
        RangesField(ranges, { ranges = it }, s)
        SliderRow(R.string.crop_left, l, 0f..45f, 44, "${l.toInt()}%") { l = it }
        SliderRow(R.string.crop_top, t, 0f..45f, 44, "${t.toInt()}%") { t = it }
        SliderRow(R.string.crop_right, r, 0f..45f, 44, "${r.toInt()}%") { r = it }
        SliderRow(R.string.crop_bottom, b, 0f..45f, 44, "${b.toInt()}%") { b = it }
    }) { s, _ -> engine.crop(s, ranges, l, t, r, b) }
}

@Composable
private fun NupTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var idx by remember { mutableIntStateOf(0) }
    var rtl by remember { mutableStateOf(false) }
    SingleTool(R.string.tool_nup, onBack, options = {
        ChipChoice(listOf(R.string.nup_2, R.string.nup_4), idx) { idx = it }
        SwitchRow(R.string.opt_rtl_order, rtl) { rtl = it }
        HintText(R.string.hint_layout)
    }) { s, p -> engine.layoutOnA4(s, if (idx == 0) 2 else 4, rtl, p) }
}

@Composable
private fun ResizeA4Tool(onBack: () -> Unit) {
    val engine = rememberEngine()
    SingleTool(R.string.tool_a4, onBack, options = { HintText(R.string.hint_layout) }) { s, p -> engine.layoutOnA4(s, 1, false, p) }
}

@Composable
private fun RemoveBlankTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    SingleTool(R.string.tool_blank, onBack) { s, p -> engine.removeBlankPages(s, p) }
}

@Composable
private fun ExtractImagesTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    SingleTool(R.string.tool_images, onBack) { s, p -> engine.extractImages(s, p) }
}

@Composable
private fun TextToPdfTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    ToolFrame(R.string.tool_txt2pdf, onBack) {
        var text by remember { mutableStateOf("") }
        var size by remember { mutableFloatStateOf(14f) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        TextInput(R.string.field_text, text, { text = it; job.clear() }, singleLine = false)
        SliderRow(R.string.opt_font_size, size, 8f..32f, 23, "${size.toInt()} pt") { size = it }
        JobSection(job, text.isNotBlank()) { job.run(scope) { _ -> engine.textToPdf(text, size) } }
    }
}

// ------------------------------------------------------------------ convert

@Composable
private fun ImagesToPdfTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    ToolFrame(R.string.tool_img2pdf, onBack) {
        var uris by remember { mutableStateOf(emptyList<android.net.Uri>()) }
        var a4 by remember { mutableStateOf(true) }
        var quality by remember { mutableFloatStateOf(0.85f) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        ImagesCard(uris, { uris = it; job.clear() })
        SwitchRow(R.string.opt_fit_a4, a4) { a4 = it }
        SliderRow(R.string.opt_quality, quality, 0.4f..1f, 11, "${(quality * 100).toInt()}%") { quality = it }
        JobSection(job, uris.isNotEmpty()) { job.run(scope) { p -> engine.imagesToPdf(uris, a4, quality, p) } }
    }
}

@Composable
private fun PdfToImagesTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    var fmt by remember { mutableIntStateOf(0) }
    var dpiIdx by remember { mutableIntStateOf(1) }
    val dpis = intArrayOf(72, 150, 200, 300)
    SingleTool(R.string.tool_pdf2img, onBack, options = { s ->
        RangesField(ranges, { ranges = it }, s)
        ChipChoice(listOf(R.string.fmt_png, R.string.fmt_jpg), fmt) { fmt = it }
        SectionLabel(stringResource(R.string.opt_resolution))
        ChipChoice(listOf(R.string.dpi_72, R.string.dpi_150, R.string.dpi_200, R.string.dpi_300), dpiIdx) { dpiIdx = it }
    }) { s, p -> engine.pdfToImages(s, ranges, fmt == 0, dpis[dpiIdx], p) }
}

@Composable
private fun ExtractTextTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    SingleTool(R.string.tool_text, onBack, options = { HintText(R.string.hint_text_scanned) }) { s, _ -> engine.extractText(s) }
}

@Composable
private fun OcrTool(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val ocr = remember { OcrEngine(ctx) }
    var lang by remember { mutableIntStateOf(0) }
    var makePdf by remember { mutableStateOf(true) }
    var makeTxt by remember { mutableStateOf(false) }
    var dpiIdx by remember { mutableIntStateOf(1) }
    val dpis = intArrayOf(150, 200, 300)
    val langs = arrayOf("ara+eng", "eng", "ara")
    SingleTool(R.string.tool_ocr, onBack, options = {
        SectionLabel(stringResource(R.string.ocr_language))
        ChipChoice(listOf(R.string.ocr_lang_both, R.string.ocr_lang_en, R.string.ocr_lang_ar), lang) { lang = it }
        SwitchRow(R.string.ocr_out_pdf, makePdf) { makePdf = it }
        SwitchRow(R.string.ocr_out_txt, makeTxt) { makeTxt = it }
        SectionLabel(stringResource(R.string.opt_resolution))
        ChipChoice(listOf(R.string.dpi_150, R.string.dpi_200, R.string.dpi_300), dpiIdx) { dpiIdx = it }
        HintText(R.string.hint_ocr)
    }) { s, p ->
        if (!makePdf && !makeTxt) throw UserError(R.string.err_ocr_nothing)
        ocr.ocr(s, langs[lang], makePdf, makeTxt, dpis[dpiIdx], p)
    }
}

@Composable
private fun OfficeTool(onBack: () -> Unit, excel: Boolean) {
    val ctx = LocalContext.current
    val office = remember { OfficeExport(ctx) }
    SingleTool(if (excel) R.string.tool_excel else R.string.tool_word, onBack, options = {
        HintText(if (excel) R.string.hint_excel else R.string.hint_word)
    }) { s, p -> if (excel) office.toXlsx(s, p) else office.toDocx(s, p) }
}

// ------------------------------------------------------------------ stamps

private val inkColors = intArrayOf(
    AColor.rgb(120, 120, 120), AColor.rgb(200, 30, 30), AColor.rgb(20, 80, 200), AColor.BLACK,
)
private val inkLabels = listOf(R.string.color_gray, R.string.color_red, R.string.color_blue, R.string.color_black)

@Composable
private fun WatermarkTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var size by remember { mutableFloatStateOf(60f) }
    var opacity by remember { mutableFloatStateOf(0.3f) }
    var angle by remember { mutableFloatStateOf(45f) }
    var color by remember { mutableIntStateOf(0) }
    SingleTool(R.string.tool_watermark, onBack, options = { s ->
        TextInput(R.string.field_watermark_text, text, { text = it })
        RangesField(ranges, { ranges = it }, s)
        SliderRow(R.string.opt_size, size, 20f..150f, 0, "${size.toInt()}") { size = it }
        SliderRow(R.string.opt_opacity, opacity, 0.1f..1f, 8, "${(opacity * 100).toInt()}%") { opacity = it }
        SliderRow(R.string.opt_angle, angle, -90f..90f, 17, "${angle.toInt()}°") { angle = it }
        SectionLabel(stringResource(R.string.opt_color))
        ChipChoice(inkLabels, color) { color = it }
    }) { s, _ -> engine.watermark(s, ranges, text, size, opacity, angle, inkColors[color]) }
}

@Composable
private fun PageNumbersTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    var pos by remember { mutableIntStateOf(1) }
    var total by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf("1") }
    var arabic by remember { mutableStateOf(false) }
    var size by remember { mutableFloatStateOf(12f) }
    SingleTool(R.string.tool_numbers, onBack, options = { s ->
        RangesField(ranges, { ranges = it }, s)
        SectionLabel(stringResource(R.string.opt_position))
        ChipChoice(listOf(R.string.pos_left, R.string.pos_center, R.string.pos_right), pos) { pos = it }
        SwitchRow(R.string.opt_with_total, total) { total = it }
        SwitchRow(R.string.opt_arabic_digits, arabic) { arabic = it }
        TextInput(R.string.field_start_at, start, { start = it }, KeyboardType.Number)
        SliderRow(R.string.opt_size, size, 8f..30f, 21, "${size.toInt()}") { size = it }
    }) { s, _ -> engine.pageNumbers(s, ranges, pos, total, number(start), arabic, size) }
}

@Composable
private fun HeaderFooterTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var ranges by remember { mutableStateOf("") }
    var header by remember { mutableStateOf("") }
    var footer by remember { mutableStateOf("") }
    var pos by remember { mutableIntStateOf(1) }
    var size by remember { mutableFloatStateOf(11f) }
    SingleTool(R.string.tool_header, onBack, options = { s ->
        TextInput(R.string.field_header, header, { header = it })
        TextInput(R.string.field_footer, footer, { footer = it }, hint = R.string.hint_tokens)
        RangesField(ranges, { ranges = it }, s)
        SectionLabel(stringResource(R.string.opt_position))
        ChipChoice(listOf(R.string.pos_left, R.string.pos_center, R.string.pos_right), pos) { pos = it }
        SliderRow(R.string.opt_size, size, 8f..30f, 21, "${size.toInt()}") { size = it }
    }) { s, _ -> engine.headerFooter(s, ranges, header, footer, pos, size) }
}

// ------------------------------------------------------------------ optimize and security

@Composable
private fun CompressTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var strong by remember { mutableIntStateOf(0) }
    var dpi by remember { mutableFloatStateOf(110f) }
    var quality by remember { mutableFloatStateOf(0.6f) }
    SingleTool(R.string.tool_compress, onBack, options = {
        ChipChoice(listOf(R.string.compress_light, R.string.compress_strong), strong) { strong = it }
        if (strong == 1) {
            HintText(R.string.hint_compress_strong)
            SliderRow(R.string.opt_resolution, dpi, 72f..200f, 0, "${dpi.toInt()} dpi") { dpi = it }
            SliderRow(R.string.opt_quality, quality, 0.3f..0.95f, 12, "${(quality * 100).toInt()}%") { quality = it }
        } else HintText(R.string.hint_compress_light)
    }) { s, p ->
        val out = engine.compress(s, strong == 1, dpi.toInt(), quality, p)
        out
    }
}

@Composable
private fun GrayscaleTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var bw by remember { mutableIntStateOf(0) }
    var dpi by remember { mutableFloatStateOf(150f) }
    var quality by remember { mutableFloatStateOf(0.7f) }
    SingleTool(R.string.tool_gray, onBack, options = {
        ChipChoice(listOf(R.string.gray_gray, R.string.gray_bw), bw) { bw = it }
        HintText(R.string.hint_gray)
        SliderRow(R.string.opt_resolution, dpi, 72f..300f, 0, "${dpi.toInt()} dpi") { dpi = it }
        SliderRow(R.string.opt_quality, quality, 0.3f..0.95f, 12, "${(quality * 100).toInt()}%") { quality = it }
    }) { s, p -> engine.grayscale(s, bw == 1, dpi.toInt(), quality, p) }
}

@Composable
private fun ProtectTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    SingleTool(R.string.tool_protect, onBack, options = {
        TextInput(R.string.field_password, pw, { pw = it }, password = true)
        TextInput(R.string.field_password_again, pw2, { pw2 = it }, password = true)
        HintText(R.string.hint_password)
    }) { s, _ ->
        if (pw != pw2) throw UserError(R.string.err_password_mismatch)
        engine.protect(s, pw)
    }
}

@Composable
private fun UnlockTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    SingleTool(R.string.tool_unlock, onBack, options = { HintText(R.string.hint_unlock) }) { s, _ -> engine.unlock(s) }
}

@Composable
private fun CleanMetadataTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    SingleTool(R.string.tool_clean, onBack, options = { HintText(R.string.hint_clean) }) { s, _ -> engine.cleanMetadata(s) }
}

@Composable
private fun InfoTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var keywords by remember { mutableStateOf("") }
    SingleTool(R.string.tool_info, onBack, options = { s ->
        LaunchedEffect(s) {
            val info = withContext(Dispatchers.IO) { runCatching { engine.readInfo(s) }.getOrNull() }
            if (info != null) {
                title = info.title; author = info.author; subject = info.subject; keywords = info.keywords
            }
        }
        TextInput(R.string.info_title, title, { title = it })
        TextInput(R.string.info_author, author, { author = it })
        TextInput(R.string.info_subject, subject, { subject = it })
        TextInput(R.string.info_keywords, keywords, { keywords = it })
    }) { s, _ -> engine.writeInfo(s, PdfEngine.Info(title, author, subject, keywords)) }
}

// ------------------------------------------------------------------ forms

@Composable
private fun FormsTool(onBack: () -> Unit) {
    val engine = rememberEngine()
    ToolFrame(R.string.tool_forms, onBack) {
        var src by remember { mutableStateOf<PdfSource?>(null) }
        var fields by remember { mutableStateOf<List<FormField>?>(null) }
        val values = remember { mutableStateOf(mapOf<String, String>()) }
        var flatten by remember { mutableStateOf(false) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        PdfPickerCard(src, { src = it; fields = null; values.value = emptyMap(); job.clear() })
        val s = src
        LaunchedEffect(s) {
            if (s != null) fields = withContext(Dispatchers.IO) { runCatching { engine.readForm(s) }.getOrDefault(emptyList()) }
        }
        val list = fields
        if (s != null && list != null) {
            if (list.isEmpty()) {
                ErrorText(R.string.err_no_form, null)
            } else {
                list.forEach { f ->
                    val current = values.value[f.name] ?: f.value
                    when (f.kind) {
                        FormField.CHECK -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(f.name, Modifier.weight(1f))
                            androidx.compose.material3.Switch(
                                checked = current == "true", enabled = !f.readOnly,
                                onCheckedChange = { values.value = values.value + (f.name to it.toString()) },
                            )
                        }
                        FormField.CHOICE -> Column {
                            Text(f.name, style = MaterialTheme.typography.bodySmall)
                            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                f.options.forEach { opt ->
                                    androidx.compose.material3.FilterChip(
                                        selected = current == opt, enabled = !f.readOnly,
                                        onClick = { values.value = values.value + (f.name to opt) },
                                        label = { Text(opt) },
                                    )
                                }
                            }
                        }
                        else -> androidx.compose.material3.OutlinedTextField(
                            value = current, enabled = !f.readOnly,
                            onValueChange = { values.value = values.value + (f.name to it) },
                            label = { Text(f.name) }, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        )
                    }
                }
                SwitchRow(R.string.form_flatten, flatten) { flatten = it }
                HintText(R.string.hint_form_flatten)
            }
        }
        JobSection(job, s != null && !list.isNullOrEmpty()) {
            if (s != null) job.run(scope) { engine.fillForm(s, values.value, flatten) }
        }
    }
}

// ------------------------------------------------------------------ compare

@Composable
private fun CompareTool(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val cmp = remember { PdfCompare(ctx) }
    ToolFrame(R.string.tool_compare, onBack) {
        var a by remember { mutableStateOf<PdfSource?>(null) }
        var b by remember { mutableStateOf<PdfSource?>(null) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        SectionLabel(stringResource(R.string.compare_a))
        PdfPickerCard(a, { a = it; job.clear() })
        SectionLabel(stringResource(R.string.compare_b))
        PdfPickerCard(b, { b = it; job.clear() }, acceptPending = false)
        HintText(R.string.hint_compare)
        JobSection(job, a != null && b != null) {
            val x = a
            val y = b
            if (x != null && y != null) job.run(scope) { p ->
                val (file, differing) = cmp.compare(x, y, p)
                job.note = ctx.getString(R.string.compare_result, differing)
                listOf(file)
            }
        }
    }
}

// ------------------------------------------------------------------ batch

@Composable
private fun BatchTool(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val engine = rememberEngine()
    val ocr = remember { OcrEngine(ctx) }
    ToolFrame(R.string.tool_batch, onBack) {
        var items by remember { mutableStateOf(emptyList<PdfSource>()) }
        var op by remember { mutableIntStateOf(0) }
        var text by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var dpi by remember { mutableFloatStateOf(110f) }
        var quality by remember { mutableFloatStateOf(0.6f) }
        val job = rememberJob()
        val scope = rememberCoroutineScope()
        MultiPdfCard(items, { items = it; job.clear() }, reorder = false)
        SectionLabel(stringResource(R.string.batch_operation))
        ChipChoice(
            listOf(
                R.string.compress_light, R.string.compress_strong, R.string.gray_gray, R.string.tool_watermark,
                R.string.tool_numbers, R.string.tool_protect, R.string.tool_clean, R.string.tool_ocr,
            ),
            op,
        ) { op = it }
        when (op) {
            1, 2 -> {
                SliderRow(R.string.opt_resolution, dpi, 72f..200f, 0, "${dpi.toInt()} dpi") { dpi = it }
                SliderRow(R.string.opt_quality, quality, 0.3f..0.95f, 12, "${(quality * 100).toInt()}%") { quality = it }
            }
            3 -> TextInput(R.string.field_watermark_text, text, { text = it })
            5 -> TextInput(R.string.field_password, password, { password = it }, password = true)
            7 -> HintText(R.string.hint_ocr)
        }
        JobSection(job, items.isNotEmpty()) {
            val list = items
            job.run(scope) { progress ->
                val out = ArrayList<File>()
                var failed = 0
                var firstError: Exception? = null
                list.forEachIndexed { i, src ->
                    val sub: (Float) -> Unit = { f -> progress((i + f) / list.size) }
                    try {
                        out += when (op) {
                            0 -> engine.compress(src, false, 110, 0.6f, sub)
                            1 -> engine.compress(src, true, dpi.toInt(), quality, sub)
                            2 -> engine.grayscale(src, false, dpi.toInt(), quality, sub)
                            3 -> engine.watermark(src, "", text, 60f, 0.3f, 45f, inkColors[0])
                            4 -> engine.pageNumbers(src, "", 1, false, 1, false, 12f)
                            5 -> engine.protect(src, password)
                            6 -> engine.cleanMetadata(src)
                            else -> ocr.ocr(src, "ara+eng", true, false, 200, sub)
                        }
                    } catch (e: Exception) {
                        failed++
                        if (firstError == null) firstError = e
                    }
                    progress((i + 1f) / list.size)
                }
                if (out.isEmpty()) throw (firstError ?: UserError(R.string.err_generic_short))
                if (failed > 0) job.note = ctx.getString(R.string.batch_failed, failed, list.size)
                out
            }
        }
    }
}

@Suppress("unused")
private fun fmt(v: Float) = String.format(Locale.US, "%.1f", v)
