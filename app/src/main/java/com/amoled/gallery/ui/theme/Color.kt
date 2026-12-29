package com.amoled.gallery.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Exact AMOLED dark color tokens derived from code.html Stitch design reference.
 */
object AmoledPalette {
    val Primary = Color(0xFF00F0FF)
    val OnPrimary = Color(0xFF002022)
    val PrimaryContainer = Color(0xFF00363A)
    val OnPrimaryContainer = Color(0xFF7DF4FF)

    val Secondary = Color(0xFF7BB5BB)
    val OnSecondary = Color(0xFF002022)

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

val AmoledColorScheme = darkColorScheme(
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
