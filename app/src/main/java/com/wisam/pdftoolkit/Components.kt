@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.wisam.pdftoolkit

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** App-wide hand-over of a file the user wants to open (recent files, "open with" from another app). */
object AppState {
    var pendingUri by mutableStateOf<Uri?>(null)
    var navRequest by mutableStateOf<String?>(null)
}

// ------------------------------------------------------------------ running jobs

/** State of one background operation: progress, results and a possible error. */
class JobState {
    var running by mutableStateOf(false)
    var progress by mutableFloatStateOf(-1f)
    var results by mutableStateOf<List<File>>(emptyList())
    var errorRes by mutableStateOf<Int?>(null)
    var errorText by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)

    fun clear() {
        results = emptyList()
        errorRes = null
        errorText = null
        note = null
    }

    fun run(scope: CoroutineScope, work: (progress: (Float) -> Unit) -> List<File>) {
        if (running) return
        scope.launch {
            clear()
            running = true
            progress = -1f
            try {
                results = withContext(Dispatchers.Default) { work { progress = it } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UserError) {
                errorRes = e.res
            } catch (e: InvalidPasswordException) {
                errorRes = R.string.err_password_wrong
            } catch (e: OutOfMemoryError) {
                errorRes = R.string.err_memory
            } catch (e: Exception) {
                errorText = e.message ?: e.javaClass.simpleName
            } finally {
                running = false
            }
        }
    }
}

@Composable
fun rememberJob(): JobState = remember { JobState() }

@Composable
fun ErrorText(res: Int?, text: String?) {
    val msg = when {
        res != null -> stringResource(res)
        text != null -> stringResource(R.string.err_generic, text)
        else -> return
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(msg, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

/** Run button, progress bar, error message and result card for a [JobState]. */
@Composable
fun JobSection(job: JobState, enabled: Boolean, label: Int = R.string.action_run, onRun: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onRun, enabled = enabled && !job.running, modifier = Modifier.fillMaxWidth()) {
            if (job.running) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Text(stringResource(R.string.working), Modifier.padding(start = 8.dp))
            } else {
                Text(stringResource(label))
            }
        }
        if (job.running) {
            if (job.progress in 0f..1f) LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        ErrorText(job.errorRes, job.errorText)
        if (job.results.isNotEmpty()) ResultCard(job.results, job.note)
    }
}

@Composable
fun ResultCard(files: List<File>, note: String? = null) {
    val ctx = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.result_done), style = MaterialTheme.typography.titleMedium)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium)
            files.take(8).forEach {
                Text(
                    "${it.name}  (${Files.formatSize(it.length())})",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (files.size > 8) Text(stringResource(R.string.result_more, files.size - 8), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (files.size == 1) {
                    FilledTonalButton(onClick = {
                        if (!Files.open(ctx, files[0])) Toast.makeText(ctx, R.string.err_no_app, Toast.LENGTH_SHORT).show()
                    }) { Text(stringResource(R.string.action_open)) }
                }
                FilledTonalButton(onClick = { runCatching { Files.share(ctx, files) } }) { Text(stringResource(R.string.action_share)) }
                FilledTonalButton(onClick = {
                    val n = Files.saveToDownloads(ctx, files)
                    Toast.makeText(ctx, ctx.getString(R.string.saved_n, n), Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
}

// ------------------------------------------------------------------ frame and inputs

@Composable
fun ToolFrame(title: Int, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
fun HintText(res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun TextInput(
    label: Int, value: String, onChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true,
    hint: Int? = null, password: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun ChipChoice(options: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, res ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) }, label = { Text(stringResource(res)) })
        }
    }
}

@Composable
fun SliderRow(label: Int, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, valueText: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(label))
            Text(valueText, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
fun SwitchRow(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ------------------------------------------------------------------ opening PDFs

internal class PendingPassword(val file: File, val name: String, val uri: Uri)

/** Copies PDFs into the cache, asks for a password when needed and reports each loaded [PdfSource]. */
class PdfLoader(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val onLoaded: (PdfSource) -> Unit,
) {
    private val engine = PdfEngine(ctx)
    private val queue = ArrayDeque<Uri>()
    private var pending by mutableStateOf<PendingPassword?>(null)
    var wrongPassword by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var errorRes by mutableStateOf<Int?>(null)

    fun load(uri: Uri) {
        queue.addLast(uri)
        if (!busy && pending == null) next()
    }

    fun loadAll(uris: List<Uri>) {
        uris.forEach { queue.addLast(it) }
        if (!busy && pending == null) next()
    }

    private fun next() {
        val uri = queue.removeFirstOrNull() ?: return
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        scope.launch {
            busy = true
            errorRes = null
            try {
                val (name, file) = withContext(Dispatchers.IO) { Files.displayName(ctx, uri) to Files.copyToCache(ctx, uri) }
                try {
                    val src = withContext(Dispatchers.IO) { engine.probe(file, name, "") }
                    done(uri, src)
                } catch (e: InvalidPasswordException) {
                    wrongPassword = false
                    pending = PendingPassword(file, name, uri)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UserError) {
                Recents.remove(ctx, uri.toString())
                errorRes = e.res
                next()
            } catch (e: Exception) {
                Recents.remove(ctx, uri.toString())
                errorRes = R.string.err_open_file
                next()
            } finally {
                busy = false
            }
        }
    }

    private fun done(uri: Uri, src: PdfSource) {
        Recents.add(ctx, uri, src.name)
        onLoaded(src)
        next()
    }

    fun submitPassword(password: String) {
        val p = pending ?: return
        scope.launch {
            busy = true
            try {
                val src = withContext(Dispatchers.IO) { engine.probe(p.file, p.name, password) }
                pending = null
                done(p.uri, src)
            } catch (e: InvalidPasswordException) {
                wrongPassword = true
            } catch (e: Exception) {
                pending = null
                errorRes = R.string.err_open_file
                next()
            } finally {
                busy = false
            }
        }
    }

    fun cancelPassword() {
        pending = null
        next()
    }

    @Composable
    fun Dialogs() {
        val p = pending ?: return
        var password by remember(p) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { cancelPassword() },
            title = { Text(stringResource(R.string.password_needed)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.name, style = MaterialTheme.typography.bodySmall)
                    TextInput(R.string.field_password, password, { password = it; wrongPassword = false }, password = true)
                    if (wrongPassword) Text(stringResource(R.string.err_password_wrong), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(onClick = { submitPassword(password) }, enabled = password.isNotEmpty() && !busy) { Text(stringResource(R.string.action_ok)) } },
            dismissButton = { TextButton(onClick = { cancelPassword() }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
fun rememberPdfLoader(onLoaded: (PdfSource) -> Unit): PdfLoader {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest = androidx.compose.runtime.rememberUpdatedState(onLoaded)
    return remember { PdfLoader(ctx, scope) { latest.value(it) } }
}

/** One PDF: shows a "choose" button, or the chosen file with its page count. */
@Composable
fun PdfPickerCard(
    source: PdfSource?, onSource: (PdfSource?) -> Unit,
    title: Int = R.string.pick_pdf, acceptPending: Boolean = true,
) {
    val loader = rememberPdfLoader { onSource(it) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) loader.load(uri) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val u = AppState.pendingUri
        if (acceptPending && u != null && source == null) {
            AppState.pendingUri = null
            loader.load(u)
        }
    }
    loader.Dialogs()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                if (source == null) {
                    Text(stringResource(title), Modifier.weight(1f))
                } else {
                    Column(Modifier.weight(1f)) {
                        Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.pages_size, source.pages, Files.formatSize(source.file.length())),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (loader.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            loader.errorRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { launcher.launch(arrayOf("application/pdf")) }) {
                Text(stringResource(if (source == null) R.string.action_choose else R.string.action_change))
            }
        }
    }
}

/** A list of PDFs that can be reordered (used by merge and batch). */
@Composable
fun MultiPdfCard(items: List<PdfSource>, onChange: (List<PdfSource>) -> Unit, reorder: Boolean = true) {
    val loader = rememberPdfLoader { onChange(items + it) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> loader.loadAll(uris) }
    loader.Dialogs()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (items.isEmpty()) Text(stringResource(R.string.pick_pdfs))
            items.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${i + 1}. ${s.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.pages_size, s.pages, Files.formatSize(s.file.length())), style = MaterialTheme.typography.bodySmall)
                    }
                    if (reorder) {
                        IconButton(onClick = { if (i > 0) onChange(items.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) }) }, enabled = i > 0) {
                            Icon(Icons.Filled.ArrowUpward, stringResource(R.string.action_up))
                        }
                        IconButton(onClick = { if (i < items.size - 1) onChange(items.toMutableList().also { l -> l.add(i + 1, l.removeAt(i)) }) }, enabled = i < items.size - 1) {
                            Icon(Icons.Filled.ArrowDownward, stringResource(R.string.action_down))
                        }
                    }
                    IconButton(onClick = { onChange(items.filterIndexed { k, _ -> k != i }) }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.action_remove))
                    }
                }
            }
            loader.errorRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { launcher.launch(arrayOf("application/pdf")) }) { Text(stringResource(R.string.action_add_pdfs)) }
        }
    }
}

/** A list of images (images to PDF). */
@Composable
fun ImagesCard(uris: List<Uri>, onChange: (List<Uri>) -> Unit) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked ->
        onChange(uris + picked)
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (uris.isEmpty()) Text(stringResource(R.string.pick_images))
            uris.forEachIndexed { i, u ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${Files.displayName(ctx, u)}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { if (i > 0) onChange(uris.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) }) }, enabled = i > 0) {
                        Icon(Icons.Filled.ArrowUpward, stringResource(R.string.action_up))
                    }
                    IconButton(onClick = { if (i < uris.size - 1) onChange(uris.toMutableList().also { l -> l.add(i + 1, l.removeAt(i)) }) }, enabled = i < uris.size - 1) {
                        Icon(Icons.Filled.ArrowDownward, stringResource(R.string.action_down))
                    }
                    IconButton(onClick = { onChange(uris.filterIndexed { k, _ -> k != i }) }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.action_remove))
                    }
                }
            }
            OutlinedButton(onClick = { launcher.launch(arrayOf("image/*")) }) { Text(stringResource(R.string.action_add_images)) }
        }
    }
}

/** Centers [content] in a box (used for empty states). */
@Composable
fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
