package com.amoled.gallery.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

private val AmoledShapes = Shapes(
    small = RoundedCornerShape(AmoledRadius.Sm),
    medium = RoundedCornerShape(AmoledRadius.Md),
    large = RoundedCornerShape(AmoledRadius.Lg),
    extraLarge = RoundedCornerShape(AmoledRadius.Xl),
)

@Composable
fun AmoledGalleryTheme(
    accentHex: String = AccentPresets.DEFAULT_HEX,
    content: @Composable () -> Unit,
) {
    AmoledPalette.applyAccent(accentHex)
    SideEffect { AmoledPalette.applyAccent(accentHex) }
    MaterialTheme(
        colorScheme = buildAmoledColorScheme(),
        typography = AmoledTypography,
        shapes = AmoledShapes,
        content = content,
    )
}
