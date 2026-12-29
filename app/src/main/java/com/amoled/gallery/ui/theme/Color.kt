package com.amoled.gallery.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

@Immutable
data class AccentPreset(
    val name: String,
    val hex: String,
    val color: Color,
)

object AccentPresets {
    const val DEFAULT_HEX = "#00F0FF"

    val All = listOf(
        AccentPreset("Cyan", "#00F0FF", Color(0xFF00F0FF)),
        AccentPreset("Electric Violet", "#9D4EDD", Color(0xFF9D4EDD)),
        AccentPreset("Neon Lime", "#A3FF12", Color(0xFFA3FF12)),
        AccentPreset("Sunset Coral", "#FF5A5F", Color(0xFFFF5A5F)),
        AccentPreset("Amber Gold", "#FFB703", Color(0xFFFFB703)),
        AccentPreset("Ice Blue", "#38BDF8", Color(0xFF38BDF8)),
    )

    fun parseHexOrNull(raw: String): Color? {
        val clean = raw.trim().removePrefix("#")
        if (clean.length != 6 || !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return runCatching { Color(("FF$clean").toLong(16)) }.getOrNull()
    }

    fun normalizeHex(raw: String): String {
        val clean = raw.trim().removePrefix("#").uppercase()
        return if (parseHexOrNull("#$clean") != null) "#$clean" else DEFAULT_HEX
    }

    fun colorForHex(raw: String): Color = parseHexOrNull(raw) ?: Color(0xFF00F0FF)
}

/**
 * Pure AMOLED dark surface tokens with reactive multi-color accent state.
 * Updating [applyAccent] immediately recomposes every button, slider, pill, ring, and progress bar.
 */
object AmoledPalette {
    private var primaryState by mutableStateOf(Color(0xFF00F0FF))
    private var onPrimaryState by mutableStateOf(Color(0xFF002022))
    private var primaryContainerState by mutableStateOf(Color(0xFF00363A))
    private var onPrimaryContainerState by mutableStateOf(Color(0xFF7DF4FF))
    private var secondaryState by mutableStateOf(Color(0xFF7BB5BB))

    val Primary: Color get() = primaryState
    val OnPrimary: Color get() = onPrimaryState
    val PrimaryContainer: Color get() = primaryContainerState
    val OnPrimaryContainer: Color get() = onPrimaryContainerState

    val Secondary: Color get() = secondaryState
    val OnSecondary: Color get() = onPrimaryState

    val Surface = Color(0xFF131313)
    val SurfaceContainerLow = Color(0xFF1C1B1B)
    val SurfaceContainer = Color(0xFF201F1F)
    val SurfaceContainerHigh = Color(0xFF2A2A2A)
    val SurfaceContainerHighest = Color(0xFF313030)

    val OnSurface = Color(0xFFF4F0EF)
    val OnSurfaceVariant = Color(0xFFAEAAAA)

    val Outline = Color(0xFF797676)
    val OutlineVariant = Color(0xFF313030)

    val Error = Color(0xFFFF5449)
    val OnError = Color(0xFF410002)
    val ErrorContainer = Color(0xFF690005)
    val OnErrorContainer = Color(0xFFFFDAD6)

    val Scrim = Color(0xFF000000)

    fun applyAccent(hex: String) {
        val accent = AccentPresets.colorForHex(hex)
        primaryState = accent
        onPrimaryState = if (accent.luminance() > 0.36f) Color(0xFF0A0D0E) else Color(0xFFFFFFFF)
        primaryContainerState = lerp(Color(0xFF0B0B0C), accent, 0.22f)
        onPrimaryContainerState = lerp(accent, Color.White, 0.52f)
        secondaryState = lerp(accent, Color(0xFFAEAAAA), 0.38f)
    }
}

@Immutable
object AmoledSpacing {
    val GutterXs = 4.dp
    val GutterSm = 8.dp
    val GutterMd = 16.dp
    val GutterLg = 24.dp
    val GutterXl = 32.dp
    val PageMargin = 16.dp
}

@Immutable
object AmoledRadius {
    val Sm = 8.dp
    val Default = 12.dp
    val Md = 16.dp
    val Lg = 24.dp
    val Xl = 28.dp
}

fun buildAmoledColorScheme(): ColorScheme = darkColorScheme(
    primary = AmoledPalette.Primary,
    onPrimary = AmoledPalette.OnPrimary,
    primaryContainer = AmoledPalette.PrimaryContainer,
    onPrimaryContainer = AmoledPalette.OnPrimaryContainer,
    secondary = AmoledPalette.Secondary,
    onSecondary = AmoledPalette.OnSecondary,
    background = AmoledPalette.Surface,
    onBackground = AmoledPalette.OnSurface,
    surface = AmoledPalette.Surface,
    onSurface = AmoledPalette.OnSurface,
    surfaceVariant = AmoledPalette.SurfaceContainerHigh,
    onSurfaceVariant = AmoledPalette.OnSurfaceVariant,
    surfaceContainerLowest = AmoledPalette.Scrim,
    surfaceContainerLow = AmoledPalette.SurfaceContainerLow,
    surfaceContainer = AmoledPalette.SurfaceContainer,
    surfaceContainerHigh = AmoledPalette.SurfaceContainerHigh,
    surfaceContainerHighest = AmoledPalette.SurfaceContainerHighest,
    outline = AmoledPalette.Outline,
    outlineVariant = AmoledPalette.OutlineVariant,
    error = AmoledPalette.Error,
    onError = AmoledPalette.OnError,
    errorContainer = AmoledPalette.ErrorContainer,
    onErrorContainer = AmoledPalette.OnErrorContainer,
    scrim = AmoledPalette.Scrim,
)
