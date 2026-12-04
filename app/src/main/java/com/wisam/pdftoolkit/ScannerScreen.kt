@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.wisam.pdftoolkit

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.min

private data class ScanPage(
    val id: Long,
    val file: File,
    /** TL, TR, BR, BL as x,y pairs, 0..1 on the photo. */
    val corners: List<Float> = listOf(0.05f, 0.05f, 0.95f, 0.05f, 0.95f, 0.95f, 0.05f, 0.95f),
    /** One of the [ScanFilters] constants. */
    val filter: Int = ScanFilters.AUTO,
)

private val filterLabels = listOf(
    R.string.scan_filter_color, R.string.scan_filter_auto, R.string.scan_filter_noshadow,
    R.string.scan_filter_light, R.string.scan_filter_gray, R.string.scan_filter_bw,
)

/** The corners of the sheet found in the photo, or null. Blocking. */
private fun detectCorners(ctx: Context, file: File): List<Float>? = runCatching {
    val bmp = ImageUtil.decode(ctx, Uri.fromFile(file), 900)
    PageDetector.detect(bmp).also { bmp.recycle() }
}.getOrNull()

/** Default name of a new scan, e.g. "Scan 2026-12-04 21-30". Latin digits so the file name sorts well. */
private fun defaultScanName(): String =
    "Scan " + SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(Date())

/** The name typed by the user, without a trailing ".pdf"; empty if nothing usable was typed. */
private fun cleanScanName(input: String): String {
    val n = input.trim()
    return (if (n.endsWith(".pdf", ignoreCase = true)) n.dropLast(4) else n).trim()
}

/** Renames the created PDF in place when the name is changed after creating it. */
private fun renameResult(job: JobState, name: String) {
    if (job.running || name.isEmpty()) return
    val file = job.results.singleOrNull() ?: return
    val target = File(file.parentFile, Files.baseName("$name.pdf") + ".pdf")
    if (target == file || target.exists()) return
    if (file.renameTo(target)) job.results = listOf(target)
}

private fun newPage(id: Long, file: File, filter: Int, corners: List<Float>?): ScanPage {
    val page = ScanPage(id, file, filter = filter)
    return if (corners == null) page else page.copy(corners = corners)
}

/** Cuts the page out of the photo and applies the chosen filter. Blocking. */
private fun renderScan(ctx: Context, page: ScanPage, maxSide: Int): Bitmap {
    val raw = ImageUtil.decode(ctx, Uri.fromFile(page.file), maxSide)
    val c = FloatArray(8) { k -> page.corners[k] * (if (k % 2 == 0) raw.width else raw.height) }
    val warped = ImageUtil.warp(raw, c)
    raw.recycle()
    return ScanFilters.apply(warped, page.filter).also { warped.recycle() }
}

/** Camera / gallery document scanner: crop each photo to the page corners, pick a filter, build a PDF. */
@Composable
fun ScannerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val engine = rememberEngine()
    val scope = rememberCoroutineScope()
    val job = rememberJob()
    val pages = remember { mutableStateListOf<ScanPage>() }
    var nextId by remember { mutableLongStateOf(1L) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Long?>(null) }
    var a4 by remember { mutableStateOf(true) }
    var defaultFilter by remember { mutableStateOf(ScanFilters.AUTO) }
    val defaultName = rememberSaveable { defaultScanName() }
    var fileName by rememberSaveable { mutableStateOf(defaultName) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraPath?.let { File(it) }
        if (ok && f != null && f.exists() && f.length() > 0) {
            scope.launch {
                val corners = withContext(Dispatchers.Default) { detectCorners(ctx, f) }
                pages.add(newPage(nextId++, f, defaultFilter, corners))
                job.clear()
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                uris.mapNotNull { u ->
                    runCatching {
                        val f = File(Files.scanDir(ctx), "pick_${System.nanoTime()}.jpg")
                        ctx.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                        f
                    }.getOrNull()
                }
            }
            copied.forEach { file ->
                val corners = withContext(Dispatchers.Default) { detectCorners(ctx, file) }
                pages.add(newPage(nextId++, file, defaultFilter, corners))
            }
            job.clear()
        }
    }

    val current = pages.firstOrNull { it.id == editing }
    if (current != null) {
        CropScreen(
            page = current,
            onDismiss = { editing = null },
            onDone = { updated ->
                val i = pages.indexOfFirst { it.id == updated.id }
                if (i >= 0) pages[i] = updated
                editing = null
                job.clear()
            },
        )
        return
    }

    ToolFrame(R.string.tool_scan, onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                val f = File(Files.scanDir(ctx), "shot_${System.currentTimeMillis()}.jpg")
                cameraPath = f.absolutePath
                camera.launch(Files.uriFor(ctx, f))
            }) {
                Icon(Icons.Filled.CameraAlt, null, Modifier.size(18.dp))
                Text(stringResource(R.string.scan_camera), Modifier.padding(start = 6.dp))
            }
            FilledTonalButton(onClick = { gallery.launch(arrayOf("image/*")) }) {
                Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp))
                Text(stringResource(R.string.scan_gallery), Modifier.padding(start = 6.dp))
            }
        }
        HintText(R.string.hint_scan)
        SectionLabel(stringResource(R.string.scan_filter))
        ChipChoice(filterLabels, defaultFilter) { f ->
            defaultFilter = f
            for (i in pages.indices) pages[i] = pages[i].copy(filter = f)
        }
        pages.forEachIndexed { i, pg ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val thumb by produceState<Bitmap?>(null, pg) {
                        value = withContext(Dispatchers.Default) { runCatching { renderScan(ctx, pg, 400) }.getOrNull() }
                    }
                    Box(Modifier.size(72.dp).background(Color.LightGray)) {
                        thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.cmp_page, i + 1), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(filterLabels[pg.filter]), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { editing = pg.id }) { Icon(Icons.Filled.Crop, stringResource(R.string.scan_crop)) }
                    IconButton(onClick = { if (i > 0) pages.add(i - 1, pages.removeAt(i)) }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, stringResource(R.string.action_up)) }
                    IconButton(onClick = { if (i < pages.size - 1) pages.add(i + 1, pages.removeAt(i)) }, enabled = i < pages.size - 1) { Icon(Icons.Filled.ArrowDownward, stringResource(R.string.action_down)) }
                    IconButton(onClick = { pages.removeAt(i) }) { Icon(Icons.Filled.Close, stringResource(R.string.action_remove)) }
                }
            }
        }
        SwitchRow(R.string.opt_fit_a4, a4) { a4 = it }
        TextInput(R.string.scan_file_name, fileName, { value ->
            fileName = value
            renameResult(job, cleanScanName(value))
        }, hint = R.string.scan_file_name_hint)
        JobSection(job, pages.isNotEmpty(), R.string.action_create_pdf) {
            val list = pages.toList()
            val name = cleanScanName(fileName).ifEmpty { defaultName }
            job.run(scope) { progress ->
                val files = ArrayList<Uri>()
                val stamp = System.currentTimeMillis()
                list.forEachIndexed { i, pg ->
                    val finalBmp = renderScan(ctx, pg, 2600)
                    val out = File(Files.scanDir(ctx), "page_${stamp}_$i.jpg")
                    out.outputStream().buffered().use { finalBmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    finalBmp.recycle()
                    files.add(Uri.fromFile(out))
                    progress((i + 1f) / (2f * list.size))
                }
                engine.imagesToPdf(files, a4, 0.9f, { p -> progress(0.5f + p / 2f) }, baseName = name)
            }
        }
    }
}

@Composable
private fun CropScreen(page: ScanPage, onDismiss: () -> Unit, onDone: (ScanPage) -> Unit) {
    val ctx = LocalContext.current
    val corners = remember(page.id) { mutableStateListOf<Float>().also { it.addAll(page.corners) } }
    var filter by remember(page.id) { mutableStateOf(page.filter) }
    val bmp by produceState<Bitmap?>(null, page.file) {
        value = withContext(Dispatchers.IO) { runCatching { ImageUtil.decode(ctx, Uri.fromFile(page.file), 1400) }.getOrNull() }
    }
    // The filtered preview of the whole photo, so the corners stay where they are.
    val preview by produceState<Bitmap?>(null, bmp, filter) {
        val source = bmp
        value = if (source == null) null else withContext(Dispatchers.Default) { runCatching { ScanFilters.apply(source, filter) }.getOrNull() }
    }
    val save = { onDone(page.copy(corners = corners.toList(), filter = filter)) }
    BackHandler(onBack = onDismiss)
    val scope = rememberCoroutineScope()
    // A full screen of its own: the Scaffold keeps the buttons clear of the system bars.
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_crop)) },
                navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.action_cancel)) } },
                actions = { IconButton(onClick = save) { Icon(Icons.Filled.Check, stringResource(R.string.scan_save)) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        filterLabels.forEachIndexed { i, label ->
                            FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(stringResource(label)) })
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            val source = bmp ?: return@FilledTonalButton
                            scope.launch {
                                val found = withContext(Dispatchers.Default) { runCatching { PageDetector.detect(source) }.getOrNull() }
                                if (found == null) Toast.makeText(ctx, R.string.scan_not_found, Toast.LENGTH_SHORT).show()
                                else for (i in 0 until 8) corners[i] = found[i]
                            }
                        },
                        enabled = bmp != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.scan_detect)) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val d = listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                            for (i in 0 until 8) corners[i] = d[i]
                        }) { Text(stringResource(R.string.scan_full)) }
                        Button(onClick = save, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.scan_save)) }
                    }
                }
            }
        },
    ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.scan_crop_hint), style = MaterialTheme.typography.bodySmall)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val b = preview ?: bmp
                    if (b != null) {
                        val ratio = b.height.toFloat() / b.width
                        val w = min(maxWidth.value, maxHeight.value / ratio)
                        Box(Modifier.size(w.dp, (w * ratio).dp)) {
                            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            var active by remember { mutableStateOf(-1) }
                            Canvas(
                                Modifier.fillMaxSize().pointerInput(Unit) {
                                    val w = size.width.toFloat()
                                    val h = size.height.toFloat()
                                    detectDragGestures(
                                        onDragStart = { o ->
                                            var best = -1
                                            var bestD = 70f
                                            for (k in 0 until 4) {
                                                val d = hypot(corners[k * 2] * w - o.x, corners[k * 2 + 1] * h - o.y).toFloat()
                                                if (d < bestD) { bestD = d; best = k }
                                            }
                                            active = best
                                        },
                                        onDrag = { ch, delta ->
                                            ch.consume()
                                            val k = active
                                            if (k >= 0) {
                                                corners[k * 2] = (corners[k * 2] + delta.x / w).coerceIn(0f, 1f)
                                                corners[k * 2 + 1] = (corners[k * 2 + 1] + delta.y / h).coerceIn(0f, 1f)
                                            }
                                        },
                                        onDragEnd = { active = -1 },
                                        onDragCancel = { active = -1 },
                                    )
                                },
                            ) {
                                val pts = (0 until 4).map { Offset(corners[it * 2] * size.width, corners[it * 2 + 1] * size.height) }
                                val path = Path().apply {
                                    moveTo(pts[0].x, pts[0].y)
                                    for (k in 1..3) lineTo(pts[k].x, pts[k].y)
                                    close()
                                }
                                drawPath(path, Color(0x331E88E5))
                                drawPath(path, Color(0xFF1E88E5), style = Stroke(width = 3.dp.toPx()))
                                pts.forEachIndexed { k, p ->
                                    drawCircle(Color.White, 13.dp.toPx(), p)
                                    drawCircle(if (k == active) Color(0xFFFF7043) else Color(0xFF1E88E5), 10.dp.toPx(), p)
                                }
                            }
                        }
                    }
                }
            }
    }
}
