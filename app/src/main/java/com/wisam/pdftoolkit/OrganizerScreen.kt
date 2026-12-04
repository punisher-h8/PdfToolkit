@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.wisam.pdftoolkit

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.SwapVert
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class OrgPage(val id: Long, val spec: PageSpec)

/** Page organizer: thumbnails that can be dragged into a new order, rotated, duplicated or deleted. */
@Composable
fun OrganizerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val engine = rememberEngine()
    val scope = rememberCoroutineScope()
    val job = rememberJob()
    val pool = remember { mutableStateMapOf<File, PdfPages>() }
    val pages = remember { mutableStateListOf<OrgPage>() }
    var nextId by remember { mutableLongStateOf(1L) }
    var loadError by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(Unit) { onDispose { pool.values.forEach { it.close() } } }

    val loader = rememberPdfLoader { src ->
        scope.launch {
            val p = withContext(Dispatchers.IO) { runCatching { PdfPages.open(ctx, src) }.getOrNull() }
            if (p == null) {
                loadError = R.string.err_open_file
            } else {
                pool[src.file] = p
                for (i in 0 until src.pages) pages.add(OrgPage(nextId++, PageSpec(src, i, 0)))
                job.clear()
            }
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) loader.load(uri) }
    LaunchedEffect(Unit) {
        val u = AppState.pendingUri
        if (u != null && pages.isEmpty()) {
            AppState.pendingUri = null
            loader.load(u)
        }
    }
    loader.Dialogs()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tool_organize), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    if (pages.isNotEmpty()) {
                        IconButton(onClick = { launcher.launch(arrayOf("application/pdf")) }) { Icon(Icons.Filled.PostAdd, stringResource(R.string.org_insert_pdf)) }
                        IconButton(onClick = { pages.add(OrgPage(nextId++, PageSpec(null, 0, 0))) }) { Icon(Icons.Filled.NoteAdd, stringResource(R.string.org_add_blank)) }
                        IconButton(onClick = { val r = pages.reversed(); pages.clear(); pages.addAll(r) }) { Icon(Icons.Filled.SwapVert, stringResource(R.string.org_reverse)) }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (pages.isEmpty()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    androidx.compose.material3.Button(onClick = { launcher.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_choose))
                    }
                    if (loader.busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    loader.errorRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    Text(stringResource(R.string.hint_organize), style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text(
                    stringResource(R.string.hint_organize_drag),
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                val gridState = rememberLazyGridState()
                var dragId by remember { mutableStateOf<Long?>(null) }
                var lastSwap by remember { mutableLongStateOf(0L) }

                fun hit(x: Float, y: Float) = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                    x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    state = gridState,
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { off -> dragId = hit(off.x, off.y)?.key as? Long },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val id = dragId
                                    if (id != null) {
                                        val over = hit(change.position.x, change.position.y)
                                        val now = System.currentTimeMillis()
                                        if (over != null && over.key != id && now - lastSwap > 130) {
                                            val from = pages.indexOfFirst { it.id == id }
                                            val to = pages.indexOfFirst { it.id == over.key }
                                            if (from >= 0 && to >= 0) {
                                                pages.add(to, pages.removeAt(from))
                                                lastSwap = now
                                            }
                                        }
                                        val h = gridState.layoutInfo.viewportSize.height
                                        if (change.position.y < 90f) scope.launch { gridState.scrollBy(-26f) }
                                        else if (change.position.y > h - 90f) scope.launch { gridState.scrollBy(26f) }
                                    }
                                },
                                onDragEnd = { dragId = null },
                                onDragCancel = { dragId = null },
                            )
                        },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(pages, key = { it.id }) { page ->
                        val index = pages.indexOfFirst { it.id == page.id }
                        val dragging = dragId == page.id
                        Card(Modifier.animateItem()) {
                            Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.72f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(
                                            if (dragging) 3.dp else 1.dp,
                                            if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(6.dp),
                                        )
                                        .background(Color.White),
                                ) {
                                    val source = page.spec.source
                                    val p = if (source != null) pool[source.file] else null
                                    if (p != null) {
                                        PageImage(
                                            p, page.spec.index, 260,
                                            Modifier.fillMaxSize().graphicsLayer { rotationZ = page.spec.rotation.toFloat() },
                                            ContentScale.Fit, useRatio = false,
                                        )
                                    } else if (source == null) {
                                        Text(stringResource(R.string.org_blank), Modifier.align(Alignment.Center), color = Color.Gray, fontSize = 12.sp)
                                    }
                                    Text(
                                        "${index + 1}",
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(bottomEnd = 6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontSize = 11.sp,
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    IconButton(modifier = Modifier.size(34.dp), onClick = {
                                        val i = pages.indexOfFirst { it.id == page.id }
                                        if (i >= 0) pages[i] = page.copy(spec = page.spec.copy(rotation = (page.spec.rotation + 90) % 360))
                                    }) { Icon(Icons.Filled.RotateRight, stringResource(R.string.tool_rotate), Modifier.size(18.dp)) }
                                    IconButton(modifier = Modifier.size(34.dp), onClick = {
                                        val i = pages.indexOfFirst { it.id == page.id }
                                        if (i >= 0) pages.add(i + 1, OrgPage(nextId++, page.spec))
                                    }) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.org_duplicate), Modifier.size(18.dp)) }
                                    IconButton(modifier = Modifier.size(34.dp), onClick = { pages.removeAll { it.id == page.id } }) {
                                        Icon(Icons.Filled.Delete, stringResource(R.string.tool_delete), Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.padding(12.dp)) {
                    JobSection(job, pages.isNotEmpty(), R.string.action_save_pdf) {
                        val specs = pages.map { it.spec }
                        job.run(scope) { p -> engine.assemble(specs, p) }
                    }
                }
            }
        }
    }
    loadError?.let {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { loadError = null },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { loadError = null }) { Text(stringResource(R.string.action_ok)) } },
            text = { Text(stringResource(it)) },
        )
    }
}
