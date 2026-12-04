@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.wisam.pdftoolkit

import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.Path as APath
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class EditorKind { SIGN, ANNOTATE, REDACT }

private enum class EMode(val label: Int) {
    PEN(R.string.mode_pen),
    HIGHLIGHT(R.string.mode_highlight),
    TEXT(R.string.mode_text),
    SIGNATURE(R.string.mode_signature),
    MOVE(R.string.mode_move),
    REDACT(R.string.mode_redact),
}

private val penColors = intArrayOf(AColor.BLACK, AColor.rgb(20, 80, 200), AColor.rgb(200, 30, 30), AColor.rgb(20, 130, 50))

/** Renders hand-drawn [strokes] (pad coordinates) into a transparent bitmap that is cropped to the ink. */
private fun signatureBitmap(strokes: List<List<Offset>>): Bitmap? {
    val pts = strokes.flatten()
    if (pts.size < 2) return null
    val minX = pts.minOf { it.x }
    val minY = pts.minOf { it.y }
    val maxX = pts.maxOf { it.x }
    val maxY = pts.maxOf { it.y }
    val pad = 8f
    val scale = 3f
    val w = ((maxX - minX + 2 * pad) * scale).toInt().coerceAtLeast(8)
    val h = ((maxY - minY + 2 * pad) * scale).toInt().coerceAtLeast(8)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = ACanvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3.2f * scale
        color = AColor.rgb(10, 30, 120)
    }
    for (s in strokes) {
        if (s.isEmpty()) continue
        if (s.size == 1) {
            canvas.drawPoint((s[0].x - minX + pad) * scale, (s[0].y - minY + pad) * scale, paint)
            continue
        }
        val path = APath()
        path.moveTo((s[0].x - minX + pad) * scale, (s[0].y - minY + pad) * scale)
        for (k in 1 until s.size) path.lineTo((s[k].x - minX + pad) * scale, (s[k].y - minY + pad) * scale)
        canvas.drawPath(path, paint)
    }
    return bmp
}

@Composable
private fun SignaturePadDialog(onDone: (Bitmap?) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val current = remember { mutableStateListOf<Offset>() }
    Dialog(onDismissRequest = { onDone(null) }) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.sign_draw_here), style = MaterialTheme.typography.titleMedium)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { current.clear(); current.add(it) },
                                onDrag = { ch, _ -> ch.consume(); current.add(ch.position) },
                                onDragEnd = { if (current.isNotEmpty()) strokes.add(current.toList()); current.clear() },
                                onDragCancel = { current.clear() },
                            )
                        },
                ) {
                    val ink = Color(10, 30, 120)
                    val style = Stroke(width = 3.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    fun draw(list: List<Offset>) {
                        if (list.size < 2) return
                        val p = Path()
                        p.moveTo(list[0].x, list[0].y)
                        for (k in 1 until list.size) p.lineTo(list[k].x, list[k].y)
                        drawPath(p, ink, style = style)
                    }
                    strokes.forEach { draw(it) }
                    draw(current.toList())
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { strokes.clear(); current.clear() }) { Text(stringResource(R.string.action_clear)) }
                    TextButton(onClick = { onDone(null) }) { Text(stringResource(R.string.action_cancel)) }
                    TextButton(onClick = { onDone(signatureBitmap(strokes.toList())) }, enabled = strokes.isNotEmpty()) {
                        Text(stringResource(R.string.action_ok))
                    }
                }
            }
        }
    }
}

/** Shared page editor: signature, annotation (pen, highlighter, text) and redaction. */
@Composable
fun EditorScreen(kind: EditorKind, onBack: () -> Unit) {
    val engine = rememberEngine()
    val scope = rememberCoroutineScope()
    val job = rememberJob()
    var src by remember { mutableStateOf<PdfSource?>(null) }
    val pagesState = rememberPages(src)
    val pages = pagesState.value
    var page by remember { mutableIntStateOf(0) }
    val edits = remember { mutableStateMapOf<Int, List<EditItem>>() }
    val modes = when (kind) {
        EditorKind.SIGN -> listOf(EMode.SIGNATURE, EMode.MOVE, EMode.TEXT)
        EditorKind.ANNOTATE -> listOf(EMode.PEN, EMode.HIGHLIGHT, EMode.TEXT, EMode.MOVE)
        EditorKind.REDACT -> listOf(EMode.REDACT)
    }
    var mode by remember { mutableStateOf(modes.first()) }
    var colorIdx by remember { mutableIntStateOf(0) }
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    var showPad by remember { mutableStateOf(false) }
    var padTarget by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var textTarget by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var textValue by remember { mutableStateOf("") }
    val currentStroke = remember { mutableStateListOf<Pair<Float, Float>>() }
    var rectStart by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var rectEnd by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var movingIndex by remember { mutableIntStateOf(-1) }

    val title = when (kind) {
        EditorKind.SIGN -> R.string.tool_sign
        EditorKind.ANNOTATE -> R.string.tool_annotate
        EditorKind.REDACT -> R.string.tool_redact
    }

    fun addItem(item: EditItem) {
        edits[page] = edits[page].orEmpty() + item
        job.clear()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    if (src != null) {
                        IconButton(onClick = {
                            val list = edits[page].orEmpty()
                            if (list.size <= 1) {
                                edits.remove(page)
                            } else {
                                edits[page] = list.dropLast(1)
                            }
                        }, enabled = edits[page].orEmpty().isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.action_undo))
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            val s = src
            if (s == null) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PdfPickerCard(null, { src = it; page = 0; edits.clear() })
                    HintText(
                        when (kind) {
                            EditorKind.SIGN -> R.string.hint_sign
                            EditorKind.ANNOTATE -> R.string.hint_annotate
                            EditorKind.REDACT -> R.string.hint_redact
                        },
                    )
                }
            } else if (pages == null) {
                CenterBox { CircularProgressIndicator() }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    IconButton(onClick = { if (page > 0) page-- }, enabled = page > 0) { Icon(Icons.Filled.ChevronLeft, stringResource(R.string.action_prev)) }
                    Text("${page + 1} / ${pages.count}")
                    IconButton(onClick = { if (page < pages.count - 1) page++ }, enabled = page < pages.count - 1) { Icon(Icons.Filled.ChevronRight, stringResource(R.string.action_next)) }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    val ratio = pages.ratios.getOrElse(page) { 1.414f }
                    val w = min(maxWidth.value, maxHeight.value / ratio)
                    val widthDp = w.dp
                    val heightDp = (w * ratio).dp
                    val widthPx = with(LocalDensity.current) { widthDp.roundToPx() }
                    val items = edits[page].orEmpty()
                    Box(Modifier.size(widthDp, heightDp)) {
                        PageImage(pages, page, widthPx, Modifier.fillMaxSize(), ContentScale.Fit, useRatio = false)
                        Canvas(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(mode, page) {
                                    val sw = size.width.toFloat()
                                    val sh = size.height.toFloat()
                                    fun norm(o: Offset) = Pair((o.x / sw).coerceIn(0f, 1f), (o.y / sh).coerceIn(0f, 1f))
                                    when (mode) {
                                        EMode.PEN, EMode.HIGHLIGHT -> detectDragGestures(
                                            onDragStart = { currentStroke.clear(); currentStroke.add(norm(it)) },
                                            onDrag = { ch, _ -> ch.consume(); currentStroke.add(norm(ch.position)) },
                                            onDragEnd = {
                                                if (currentStroke.isNotEmpty()) {
                                                    val hl = mode == EMode.HIGHLIGHT
                                                    addItem(
                                                        StrokeItem(
                                                            currentStroke.toList(),
                                                            if (hl) AColor.rgb(255, 230, 0) else penColors[colorIdx],
                                                            if (hl) 0.03f else 0.004f,
                                                            if (hl) 0.4f else 1f,
                                                        ),
                                                    )
                                                }
                                                currentStroke.clear()
                                            },
                                            onDragCancel = { currentStroke.clear() },
                                        )
                                        EMode.REDACT -> detectDragGestures(
                                            onDragStart = { rectStart = norm(it); rectEnd = rectStart },
                                            onDrag = { ch, _ -> ch.consume(); rectEnd = norm(ch.position) },
                                            onDragEnd = {
                                                val a = rectStart
                                                val b = rectEnd
                                                if (a != null && b != null && kotlin.math.abs(a.first - b.first) > 0.01f && kotlin.math.abs(a.second - b.second) > 0.005f) {
                                                    addItem(RectItem(a.first, a.second, b.first, b.second))
                                                }
                                                rectStart = null
                                                rectEnd = null
                                            },
                                            onDragCancel = { rectStart = null; rectEnd = null },
                                        )
                                        EMode.MOVE -> detectDragGestures(
                                            onDragStart = { o ->
                                                val list = edits[page].orEmpty()
                                                var best = -1
                                                var bestD = 90f
                                                list.forEachIndexed { i, it ->
                                                    val c = when (it) {
                                                        is ImageItem -> Pair(it.cx, it.cy)
                                                        is TextItem -> Pair(it.cx, it.cy)
                                                        else -> null
                                                    }
                                                    if (c != null) {
                                                        val d = hypot(c.first * sw - o.x, c.second * sh - o.y).toFloat()
                                                        if (d < bestD) { bestD = d; best = i }
                                                    }
                                                }
                                                movingIndex = best
                                            },
                                            onDrag = { ch, delta ->
                                                ch.consume()
                                                val list = edits[page].orEmpty()
                                                val i = movingIndex
                                                if (i in list.indices) {
                                                    val it = list[i]
                                                    val updated: EditItem? = when (it) {
                                                        is ImageItem -> it.copy(cx = (it.cx + delta.x / sw).coerceIn(0f, 1f), cy = (it.cy + delta.y / sh).coerceIn(0f, 1f))
                                                        is TextItem -> it.copy(cx = (it.cx + delta.x / sw).coerceIn(0f, 1f), cy = (it.cy + delta.y / sh).coerceIn(0f, 1f))
                                                        else -> null
                                                    }
                                                    if (updated != null) edits[page] = list.toMutableList().also { l -> l[i] = updated }
                                                }
                                            },
                                            onDragEnd = { movingIndex = -1 },
                                            onDragCancel = { movingIndex = -1 },
                                        )
                                        EMode.TEXT, EMode.SIGNATURE -> detectTapGestures(onTap = { o ->
                                            val pos = norm(o)
                                            if (mode == EMode.TEXT) {
                                                textValue = ""
                                                textTarget = pos
                                            } else {
                                                val sig = signature
                                                if (sig == null) {
                                                    padTarget = pos
                                                    showPad = true
                                                } else addItem(ImageItem(sig, pos.first, pos.second, 0.28f))
                                            }
                                        })
                                    }
                                },
                        ) {
                            val preview = ArrayList<EditItem>(items)
                            if (currentStroke.isNotEmpty()) {
                                val hl = mode == EMode.HIGHLIGHT
                                preview.add(
                                    StrokeItem(
                                        currentStroke.toList(),
                                        if (hl) AColor.rgb(255, 230, 0) else penColors[colorIdx],
                                        if (hl) 0.03f else 0.004f,
                                        if (hl) 0.4f else 1f,
                                    ),
                                )
                            }
                            val a = rectStart
                            val b = rectEnd
                            if (a != null && b != null) preview.add(RectItem(a.first, a.second, b.first, b.second))
                            drawIntoCanvas { c -> EditRender.draw(c.nativeCanvas, size.width, size.height, preview) }
                        }
                    }
                }
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (modes.size > 1) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            modes.forEach { m ->
                                FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(stringResource(m.label)) })
                            }
                        }
                    }
                    if (mode == EMode.PEN || mode == EMode.TEXT) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            penColors.forEachIndexed { i, c ->
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(c))
                                        .border(if (i == colorIdx) 3.dp else 1.dp, if (i == colorIdx) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                                        .clickable { colorIdx = i },
                                )
                            }
                        }
                    }
                    if (kind == EditorKind.SIGN) {
                        OutlinedButton(onClick = { padTarget = null; showPad = true }) {
                            Text(stringResource(if (signature == null) R.string.sign_create else R.string.sign_redo))
                        }
                    }
                    if (kind == EditorKind.REDACT) HintText(R.string.hint_redact_burn)
                    Button(
                        onClick = {
                            val snapshot = edits.toMap()
                            job.run(scope) { p -> engine.applyEdits(s, snapshot, p) }
                        },
                        enabled = !job.running && edits.values.any { it.isNotEmpty() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(if (job.running) R.string.working else R.string.action_apply)) }
                    if (job.running) {
                        if (job.progress in 0f..1f) LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    ErrorText(job.errorRes, job.errorText)
                }
            }
        }
    }

    if (showPad) {
        SignaturePadDialog { bmp ->
            showPad = false
            if (bmp != null) {
                signature = bmp
                padTarget?.let { p -> addItem(ImageItem(bmp, p.first, p.second, 0.28f)) }
            }
            padTarget = null
        }
    }
    textTarget?.let { pos ->
        AlertDialog(
            onDismissRequest = { textTarget = null },
            title = { Text(stringResource(R.string.mode_text)) },
            text = { TextInput(R.string.field_text, textValue, { textValue = it }) },
            confirmButton = {
                TextButton(onClick = {
                    if (textValue.isNotBlank()) addItem(TextItem(textValue.trim(), pos.first, pos.second, 0.035f, penColors[colorIdx]))
                    textTarget = null
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { textTarget = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (job.results.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { job.clear() },
            confirmButton = { TextButton(onClick = { job.clear() }) { Text(stringResource(R.string.action_ok)) } },
            text = { ResultCard(job.results, job.note) },
        )
    }
}

@Suppress("unused")
private val unusedBorder = BorderStroke(1.dp, Color.Gray)

@Suppress("unused")
private fun clampPair(a: Float, b: Float) = Pair(max(a, 0f), min(b, 1f))
