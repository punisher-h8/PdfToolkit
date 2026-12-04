@file:OptIn(ExperimentalMaterial3Api::class)

package com.wisam.pdftoolkit

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Renders pages of one PDF file (platform PdfRenderer), with a small bitmap cache. Thread safe. */
class PdfPages private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    /** height / width of every page. */
    val ratios: List<Float>,
) : Closeable {
    private val lock = Any()
    private var closed = false
    private val cache = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceAtLeast(4096),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    val count: Int get() = ratios.size

    /** Page [index] rendered [widthPx] pixels wide. */
    fun render(index: Int, widthPx: Int): Bitmap {
        val key = "$index@$widthPx"
        val cached: Bitmap? = cache.get(key)
        if (cached != null) return cached
        return synchronized(lock) {
            if (closed) throw CancellationException("closed")
            cache.get(key) ?: renderer.openPage(index).use { page ->
                val w = widthPx.coerceIn(16, 3000)
                val h = (w * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(AColor.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(key, bmp)
                bmp
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { renderer.close() }
            runCatching { pfd.close() }
            cache.evictAll()
        }
    }

    companion object {
        /** Blocking: call from a background thread. */
        fun open(file: File): PdfPages {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                val renderer = PdfRenderer(pfd)
                val ratios = ArrayList<Float>()
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { ratios.add(it.height.toFloat() / it.width) }
                }
                return PdfPages(pfd, renderer, ratios)
            } catch (e: Exception) {
                pfd.close()
                throw e
            }
        }

        /** Opens the pages of [src] (a decrypted copy is used when it has a password). Blocking. */
        fun open(ctx: android.content.Context, src: PdfSource): PdfPages = open(PdfEngine(ctx).renderable(src))
    }
}

/** Opens [src] for rendering and closes it when it is replaced or leaves the screen. */
@Composable
fun rememberPages(src: PdfSource?): State<PdfPages?> {
    val ctx = LocalContext.current
    return produceState<PdfPages?>(null, src) {
        value = null
        if (src == null) return@produceState
        val p = withContext(Dispatchers.IO) { runCatching { PdfPages.open(ctx, src) }.getOrNull() }
        value = p
        awaitDispose { p?.close() }
    }
}

/** One page image. While it renders, a white placeholder with the right proportions is shown. */
@Composable
fun PageImage(
    pages: PdfPages, index: Int, widthPx: Int, modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
    useRatio: Boolean = true,
) {
    val bmp by produceState<Bitmap?>(null, pages, index, widthPx) {
        value = withContext(Dispatchers.Default) { runCatching { pages.render(index, widthPx) }.getOrNull() }
    }
    val ratio = pages.ratios.getOrElse(index) { 1.414f }
    val box = if (useRatio) modifier.aspectRatio(1f / ratio) else modifier
    Box(box.background(Color.White), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = contentScale)
    }
}

@Composable
fun ViewerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var src by remember { mutableStateOf<PdfSource?>(null) }
    val pages by rememberPages(src)
    var zoomIndex by remember { mutableIntStateOf(0) }
    val zooms = listOf(1f, 1.5f, 2f, 3f)
    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(src?.name ?: stringResource(R.string.tool_viewer), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    if (src != null) {
                        IconButton(onClick = { if (zoomIndex > 0) zoomIndex-- }, enabled = zoomIndex > 0) { Icon(Icons.Filled.Remove, stringResource(R.string.action_zoom_out)) }
                        IconButton(onClick = { if (zoomIndex < zooms.size - 1) zoomIndex++ }, enabled = zoomIndex < zooms.size - 1) { Icon(Icons.Filled.Add, stringResource(R.string.action_zoom_in)) }
                        IconButton(onClick = { src?.let {
                            runCatching {
                                // The working copy is not exposed by the FileProvider: share a copy from the results folder.
                                val copy = File(Files.newJobDir(ctx), Files.baseName(it.name) + ".pdf")
                                it.file.copyTo(copy)
                                Files.share(ctx, listOf(copy))
                            }
                        } }) { Icon(Icons.Filled.Share, stringResource(R.string.action_share)) }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (src == null) {
                Column(Modifier.padding(16.dp)) { PdfPickerCard(src, { src = it }) }
            } else {
                val p = pages
                if (p == null) {
                    CenterBox { Text(stringResource(R.string.working)) }
                } else {
                    Box(Modifier.fillMaxSize()) {
                        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                            val density = LocalDensity.current
                            val widthDp = maxWidth * zooms[zoomIndex]
                            val widthPx = with(density) { widthDp.roundToPx() }
                            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                                LazyColumn(
                                    Modifier.width(widthDp),
                                    state = listState,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(p.count, key = { it }) { i ->
                                        PageImage(p, i, widthPx, Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                        Card(Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                            Text(
                                "${listState.firstVisibleItemIndex + 1} / ${p.count}",
                                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
