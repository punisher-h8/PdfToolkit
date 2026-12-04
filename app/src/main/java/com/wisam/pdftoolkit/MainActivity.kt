@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.wisam.pdftoolkit

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private var leftAt = 0L

    /** Kept only while the process lives, so a restart by the system asks to unlock again. */
    private companion object {
        var unlocked = false
    }
    private val locked = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = Prefs(this)
        if (prefs.appLock) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            locked.value = !unlocked
        }
        if (savedInstanceState == null) handleIntent(intent)
        setContent { Root() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (prefs.appLock && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000) {
            unlocked = false
            locked.value = true
        }
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) {
            i.data?.let {
                AppState.pendingUri = it
                AppState.navRequest = "viewer"
            }
        }
    }

    private fun authenticators(): Int =
        if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_WEAK or DEVICE_CREDENTIAL else BIOMETRIC_WEAK

    private fun canAuthenticate(): Boolean =
        BiometricManager.from(this).canAuthenticate(authenticators()) == BiometricManager.BIOMETRIC_SUCCESS

    private fun authenticate() {
        if (!canAuthenticate()) {
            // The phone no longer has a screen lock or fingerprint: do not lock the user out.
            prefs.appLock = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            locked.value = false
            return
        }
        val prompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocked = true
                    locked.value = false
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.lock_title))
            .setSubtitle(getString(R.string.lock_subtitle))
            .setAllowedAuthenticators(authenticators())
            .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText(getString(R.string.action_cancel)) }
            .build()
        prompt.authenticate(info)
    }

    private fun setLock(enabled: Boolean): Boolean {
        if (enabled) {
            if (!canAuthenticate()) {
                Toast.makeText(this, R.string.err_lock_unavailable, Toast.LENGTH_LONG).show()
                return false
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        prefs.appLock = enabled
        // Whoever turns the lock on is already using the app.
        if (enabled) unlocked = true
        return true
    }

    @Composable
    private fun Root() {
        var mode by remember { mutableIntStateOf(prefs.mode) }
        var palette by remember { mutableStateOf(runCatching { Palette.valueOf(prefs.palette) }.getOrDefault(Palette.BLUE)) }
        var appLock by remember { mutableStateOf(prefs.appLock) }
        AppTheme(mode, palette) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (locked.value) {
                    LockScreen(onUnlock = { authenticate() })
                } else {
                    Navigator(
                        mode = mode, palette = palette, appLock = appLock,
                        onMode = { mode = it; prefs.mode = it },
                        onPalette = { palette = it; prefs.palette = it.name },
                        onLock = { want -> if (setLock(want)) appLock = want },
                    )
                }
            }
        }
    }

    @Composable
    private fun LockScreen(onUnlock: () -> Unit) {
        LaunchedEffect(Unit) { onUnlock() }
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            Text(stringResource(R.string.lock_subtitle), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
            Button(onClick = onUnlock) { Text(stringResource(R.string.lock_unlock)) }
        }
    }

    @Composable
    private fun Navigator(
        mode: Int, palette: Palette, appLock: Boolean,
        onMode: (Int) -> Unit, onPalette: (Palette) -> Unit, onLock: (Boolean) -> Unit,
    ) {
        var screen by rememberSaveable { mutableStateOf("home") }
        val request = AppState.navRequest
        LaunchedEffect(request) {
            if (request != null) {
                screen = request
                AppState.navRequest = null
            }
        }
        BackHandler(enabled = screen != "home") { screen = "home" }
        when (screen) {
            "home" -> HomeScreen(onOpen = { screen = it })
            "settings" -> SettingsScreen(
                mode = mode, palette = palette, appLock = appLock,
                onMode = onMode, onPalette = onPalette, onLock = onLock,
                onLanguage = { applyLanguage(it) },
                onBack = { screen = "home" },
            )
            "viewer" -> ViewerScreen { screen = "home" }
            else -> {
                val tool = runCatching { Tool.valueOf(screen) }.getOrNull()
                if (tool == null) screen = "home" else ToolScreen(tool) { screen = "home" }
            }
        }
    }

    private fun applyLanguage(tag: String) {
        AppCompatDelegate.setApplicationLocales(
            if (tag == "system") LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
        )
    }
}

// ------------------------------------------------------------------ home

@Composable
private fun HomeScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var recents by remember { mutableStateOf(Recents.list(ctx)) }
    val prefs = remember { Prefs(ctx) }
    var favorites by remember { mutableStateOf(prefs.favorites) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(-1) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { onOpen("settings") }) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val scheme = MaterialTheme.colorScheme
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.tertiaryContainer)))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Image(painterResource(R.drawable.app_logo), null, Modifier.size(56.dp))
                        Column {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Button(onClick = { onOpen("viewer") }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_open_pdf)) }
                }
            }
            if (recents.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.recent_files), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { Recents.clear(ctx); recents = emptyList() }) { Text(stringResource(R.string.action_clear)) }
                    }
                }
                items(recents.take(5).size) { i ->
                    val e = recents[i]
                    Card(Modifier.fillMaxWidth().clickable {
                        AppState.pendingUri = Uri.parse(e.uri)
                        onOpen("viewer")
                    }) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                            Text(e.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { Recents.remove(ctx, e.uri); recents = Recents.list(ctx) }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.action_remove))
                            }
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    placeholder = { Text(stringResource(R.string.home_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.action_clear)) } }
                    },
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = filter < 0, onClick = { filter = -1 }, label = { Text(stringResource(R.string.cat_all)) }) }
                    items(Category.entries.size) { i ->
                        FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(stringResource(Category.entries[i].label)) })
                    }
                }
            }
            val q = query.trim()
            val matches = Tool.entries.filter { t ->
                (filter < 0 || t.category.ordinal == filter) &&
                    (q.isEmpty() || ctx.getString(t.title).contains(q, true) || ctx.getString(t.desc).contains(q, true))
            }
            val pinned = matches.filter { it.name in favorites }
            val sections = buildList {
                if (pinned.isNotEmpty()) add(R.string.cat_favorites to pinned)
                Category.entries.forEach { c ->
                    val list = matches.filter { it.category == c }
                    if (list.isNotEmpty()) add(c.label to list)
                }
            }
            if (matches.isEmpty()) {
                item { Text(stringResource(R.string.home_no_results), Modifier.fillMaxWidth().padding(24.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
            sections.forEach { (label, tools) ->
                item { Text(stringResource(label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                val rows = tools.chunked(2)
                items(rows.size) { r ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rows[r].forEach { t ->
                            ToolTile(t, t.name in favorites, Modifier.weight(1f).fillMaxHeight(), onFavorite = {
                                favorites = if (t.name in favorites) favorites - t.name else favorites + t.name
                                prefs.favorites = favorites
                            }) { onOpen(t.name) }
                        }
                        if (rows[r].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.developed_by, stringResource(R.string.developer_name)),
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ToolTile(tool: Tool, favorite: Boolean, modifier: Modifier, onFavorite: () -> Unit, onClick: () -> Unit) {
    val accent = Color(tool.category.accent)
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(tool.icon, null, tint = accent) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onFavorite, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        stringResource(R.string.action_favorite), Modifier.size(20.dp),
                        tint = if (favorite) Color(0xFFF9A825) else MaterialTheme.colorScheme.outline,
                    )
                }
            }
            Text(stringResource(tool.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(tool.desc), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ------------------------------------------------------------------ settings

@Composable
private fun SettingsScreen(
    mode: Int, palette: Palette, appLock: Boolean,
    onMode: (Int) -> Unit, onPalette: (Palette) -> Unit, onLock: (Boolean) -> Unit,
    onLanguage: (String) -> Unit, onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',').substringBefore('-')
    val langIndex = when (currentTag) { "en" -> 1; "ar" -> 2; else -> 0 }
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    ToolFrame(R.string.settings, onBack) {
        SectionLabel(stringResource(R.string.settings_language))
        ChipChoice(listOf(R.string.lang_system, R.string.lang_english, R.string.lang_arabic), langIndex) {
            onLanguage(arrayOf("system", "en", "ar")[it])
        }
        SectionLabel(stringResource(R.string.settings_theme))
        ChipChoice(listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark), mode, onMode)
        SectionLabel(stringResource(R.string.settings_palette))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Palette.entries.filter { it != Palette.DYNAMIC || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }.forEach { p ->
                FilterChip(
                    selected = palette == p,
                    onClick = { onPalette(p) },
                    label = { Text(stringResource(p.label)) },
                    leadingIcon = { Box(Modifier.size(16.dp).clip(CircleShape).background(Color(p.seed))) },
                )
            }
        }
        SectionLabel(stringResource(R.string.settings_security))
        SwitchRow(R.string.settings_app_lock, appLock, onLock)
        HintText(R.string.settings_app_lock_hint)
        OutlinedButton(onClick = {
            Recents.clear(ctx)
            Toast.makeText(ctx, R.string.recent_cleared, Toast.LENGTH_SHORT).show()
        }) { Text(stringResource(R.string.settings_clear_recent)) }
        SectionLabel(stringResource(R.string.settings_about))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.about_version, version))
                Text(stringResource(R.string.developed_by, stringResource(R.string.developer_name)))
                Text(stringResource(R.string.about_offline), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.about_libs), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
