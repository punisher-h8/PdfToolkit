package com.wisam.pdftoolkit

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/**
 * Colour palettes the user can choose from. Each palette works in light and dark mode.
 * [seed] is the main accent colour, [lightBg]/[darkBg] are the background tints.
 */
enum class Palette(
    @StringRes val label: Int,
    val seed: Long,
    val lightBg: Long,
    val darkBg: Long,
) {
    DYNAMIC(R.string.palette_dynamic, 0xFF1565C0, 0xFFF7F9FC, 0xFF101418),
    BLUE(R.string.palette_blue, 0xFF1565C0, 0xFFF7F9FC, 0xFF101418),
    OCEAN(R.string.palette_ocean, 0xFF00838F, 0xFFF2FAFB, 0xFF0A1C20),
    FOREST(R.string.palette_forest, 0xFF2E7D32, 0xFFF4FAF4, 0xFF0F1A11),
    SUNSET(R.string.palette_sunset, 0xFFE65100, 0xFFFFF8F3, 0xFF1D140E),
    ROYAL(R.string.palette_royal, 0xFF6A1B9A, 0xFFFAF6FC, 0xFF17101C),
    ROSE(R.string.palette_rose, 0xFFC2185B, 0xFFFFF6F9, 0xFF1D0F15),
    AMOLED(R.string.palette_amoled, 0xFF4FC3F7, 0xFFFFFFFF, 0xFF000000);
}

private fun readableOn(c: Color): Color = if (c.luminance() > 0.5f) Color(0xFF111111) else Color.White

private fun buildScheme(dark: Boolean, p: Palette): ColorScheme {
    val seed = Color(p.seed)
    // In dark mode lighten the accent so that it stays readable on dark backgrounds.
    val primary = if (dark && p != Palette.AMOLED) lerp(seed, Color.White, 0.45f) else seed
    val bg = Color(if (dark) p.darkBg else p.lightBg)
    val onBg = if (dark) Color(0xFFE6E8EB) else Color(0xFF191C1F)
    val secondary = lerp(primary, if (dark) Color(0xFFB0BEC5) else Color(0xFF546E7A), 0.55f)
    val tertiary = lerp(primary, Color(0xFFFF7043), 0.5f)
    val primaryContainer = lerp(bg, primary, if (dark) 0.35f else 0.18f)
    val secondaryContainer = lerp(bg, secondary, if (dark) 0.30f else 0.18f)
    val tertiaryContainer = lerp(bg, tertiary, if (dark) 0.30f else 0.18f)
    val surfaceVariant = lerp(bg, onBg, if (dark) 0.16f else 0.08f)
    val outline = lerp(bg, onBg, 0.5f)

    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = readableOn(primary),
        primaryContainer = primaryContainer,
        onPrimaryContainer = onBg,
        secondary = secondary,
        onSecondary = readableOn(secondary),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onBg,
        tertiary = tertiary,
        onTertiary = readableOn(tertiary),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onBg,
        background = bg,
        onBackground = onBg,
        surface = bg,
        onSurface = onBg,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = lerp(onBg, bg, 0.25f),
        surfaceTint = primary,
        outline = outline,
        outlineVariant = lerp(bg, onBg, 0.18f),
        surfaceContainerLowest = if (dark) lerp(bg, Color.Black, 0.3f) else Color.White,
        surfaceContainerLow = lerp(bg, primary, 0.03f),
        surfaceContainer = lerp(bg, primary, 0.06f),
        surfaceContainerHigh = lerp(bg, primary, 0.09f),
        surfaceContainerHighest = lerp(bg, primary, 0.12f),
        error = if (dark) Color(0xFFFFB4AB) else Color(0xFFBA1A1A),
        onError = if (dark) Color(0xFF690005) else Color.White,
    )
}

@Composable
fun AppTheme(mode: Int, palette: Palette, content: @Composable () -> Unit) {
    val dark = when {
        palette == Palette.AMOLED -> true
        mode == 1 -> false
        mode == 2 -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = if (palette == Palette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        buildScheme(dark, if (palette == Palette.DYNAMIC) Palette.BLUE else palette)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
