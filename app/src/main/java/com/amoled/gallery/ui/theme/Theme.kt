package com.amoled.gallery.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable

private val AmoledShapes = Shapes(
    small = RoundedCornerShape(AmoledRadius.Sm),
    medium = RoundedCornerShape(AmoledRadius.Md),
    large = RoundedCornerShape(AmoledRadius.Lg),
    extraLarge = RoundedCornerShape(AmoledRadius.Xl),
)

@Composable
fun AmoledGalleryTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmoledColorScheme,
        typography = AmoledTypography,
        shapes = AmoledShapes,
        content = content
    )
}
