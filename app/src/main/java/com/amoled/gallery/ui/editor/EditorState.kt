package com.amoled.gallery.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.amoled.gallery.ui.theme.AmoledPalette

enum class EditorTool(val label: String) {
    CROP("Crop"),
    ADJUST("Adjust"),
    TEXT("Text"),
    DRAW("Draw"),
    BLUR("Blur"),
    ERASE("Erase"),
    TRIM("Trim"),
    AI("AI"),
}

enum class PrivacyBlurMode(val label: String) {
    AUTO_PORTRAIT("Auto Portrait"),
    PIXELATE("Pixelate"),
    BLUR("Blur"),
}

enum class AdjustParam(val label: String, val range: ClosedFloatingPointRange<Float>) {
    BRIGHTNESS("Bright", -0.5f..0.5f),
    CONTRAST("Contrast", 0.5f..1.6f),
    SATURATION("Color", 0f..1.8f),
    TEMPERATURE("Warmth", -1f..1f),
}

enum class CropPreset(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    FOUR_FIVE("4:5", 4f / 5f),
    PORTRAIT("9:16", 9f / 16f),
    WIDE("16:9", 16f / 9f),
    FOUR_THREE("4:3", 4f / 3f),
}

enum class CropHandle {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT,
    LEFT, RIGHT, TOP, BOTTOM,
    MOVE,
}

object CropBoundsMath {
    /**
     * Computes centered normalized [left, top, right, bottom] bounds matching [targetRatio]
     * inside an image with aspect ratio [imageAspect] (width / height).
     */
    fun centeredCropForAspect(targetRatio: Float?, imageAspect: Float = 1f): List<Float> {
        if (targetRatio == null || targetRatio <= 0f || imageAspect <= 0f) {
            return listOf(0f, 0f, 1f, 1f)
        }
        val normalizedRatio = targetRatio / imageAspect
        return if (normalizedRatio >= 1f) {
            val cropH = (1f / normalizedRatio).coerceIn(0.1f, 1f)
            val top = (1f - cropH) / 2f
            listOf(0f, top, 1f, top + cropH)
        } else {
            val cropW = normalizedRatio.coerceIn(0.1f, 1f)
            val left = (1f - cropW) / 2f
            listOf(left, 0f, left + cropW, 1f)
        }
    }

    /**
     * Applies normalized drag delta ([dx], [dy]) to the active [handle] on [left, top, right, bottom],
     * clamping strictly inside 0..1 with a minimum crop span of [minSpan] and respecting [lockedRatio]
     * (in displayed canvas aspect units via [imageAspect]) when non-null.
     */
    fun dragCrop(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        dx: Float,
        dy: Float,
        handle: CropHandle,
        lockedRatio: Float? = null,
        imageAspect: Float = 1f,
        minSpan: Float = 0.14f,
    ): List<Float> {
        var l = left.coerceIn(0f, 1f)
        var t = top.coerceIn(0f, 1f)
        var r = right.coerceIn(0f, 1f)
        var b = bottom.coerceIn(0f, 1f)

        if (handle == CropHandle.MOVE) {
            val w = (r - l).coerceAtLeast(minSpan)
            val h = (b - t).coerceAtLeast(minSpan)
            l = (l + dx).coerceIn(0f, (1f - w).coerceAtLeast(0f))
            t = (t + dy).coerceIn(0f, (1f - h).coerceAtLeast(0f))
            return listOf(l, t, (l + w).coerceAtMost(1f), (t + h).coerceAtMost(1f))
        }

        val normAspect = if (lockedRatio != null && lockedRatio > 0f && imageAspect > 0f) {
            lockedRatio / imageAspect
        } else null

        when (handle) {
            CropHandle.LEFT -> l = (l + dx).coerceIn(0f, r - minSpan)
            CropHandle.RIGHT -> r = (r + dx).coerceIn(l + minSpan, 1f)
            CropHandle.TOP -> t = (t + dy).coerceIn(0f, b - minSpan)
            CropHandle.BOTTOM -> b = (b + dy).coerceIn(t + minSpan, 1f)
            CropHandle.TOP_LEFT -> {
                l = (l + dx).coerceIn(0f, r - minSpan)
                t = (t + dy).coerceIn(0f, b - minSpan)
            }
            CropHandle.TOP_RIGHT -> {
                r = (r + dx).coerceIn(l + minSpan, 1f)
                t = (t + dy).coerceIn(0f, b - minSpan)
            }
            CropHandle.BOTTOM_LEFT -> {
                l = (l + dx).coerceIn(0f, r - minSpan)
                b = (b + dy).coerceIn(t + minSpan, 1f)
            }
            CropHandle.BOTTOM_RIGHT -> {
                r = (r + dx).coerceIn(l + minSpan, 1f)
                b = (b + dy).coerceIn(t + minSpan, 1f)
            }
            CropHandle.MOVE -> Unit
        }

        if (normAspect != null) {
            // Re-lock width/height ratio strictly inside [0..1]
            val targetW = (r - l).coerceAtLeast(minSpan)
            val maxH = when (handle) {
                CropHandle.TOP_LEFT, CropHandle.TOP_RIGHT, CropHandle.TOP -> b
                CropHandle.BOTTOM_LEFT, CropHandle.BOTTOM_RIGHT, CropHandle.BOTTOM -> 1f - t
                else -> 1f
            }.coerceAtLeast(minSpan)
            val maxW = when (handle) {
                CropHandle.TOP_LEFT, CropHandle.BOTTOM_LEFT, CropHandle.LEFT -> r
                CropHandle.TOP_RIGHT, CropHandle.BOTTOM_RIGHT, CropHandle.RIGHT -> 1f - l
                else -> 1f
            }.coerceAtLeast(minSpan)

            val desiredH = targetW / normAspect
            val finalW: Float
            val finalH: Float
            if (desiredH <= maxH && targetW <= maxW) {
                finalW = targetW
                finalH = desiredH.coerceAtLeast(minSpan)
            } else {
                val scale = minOf(maxW / targetW.coerceAtLeast(1e-4f), maxH / desiredH.coerceAtLeast(1e-4f))
                finalW = (targetW * scale).coerceAtLeast(minSpan)
                finalH = (finalW / normAspect).coerceAtLeast(minSpan)
            }
            when (handle) {
                CropHandle.TOP_LEFT -> { l = (r - finalW).coerceAtLeast(0f); t = (b - finalH).coerceAtLeast(0f) }
                CropHandle.TOP_RIGHT -> { r = (l + finalW).coerceAtMost(1f); t = (b - finalH).coerceAtLeast(0f) }
                CropHandle.BOTTOM_LEFT -> { l = (r - finalW).coerceAtLeast(0f); b = (t + finalH).coerceAtMost(1f) }
                CropHandle.BOTTOM_RIGHT -> { r = (l + finalW).coerceAtMost(1f); b = (t + finalH).coerceAtMost(1f) }
                CropHandle.LEFT -> {
                    l = (r - finalW).coerceAtLeast(0f)
                    val cy = (t + b) * 0.5f
                    t = (cy - finalH * 0.5f).coerceIn(0f, (1f - finalH).coerceAtLeast(0f))
                    b = (t + finalH).coerceAtMost(1f)
                }
                CropHandle.RIGHT -> {
                    r = (l + finalW).coerceAtMost(1f)
                    val cy = (t + b) * 0.5f
                    t = (cy - finalH * 0.5f).coerceIn(0f, (1f - finalH).coerceAtLeast(0f))
                    b = (t + finalH).coerceAtMost(1f)
                }
                CropHandle.TOP -> {
                    t = (b - finalH).coerceAtLeast(0f)
                    val cx = (l + r) * 0.5f
                    l = (cx - finalW * 0.5f).coerceIn(0f, (1f - finalW).coerceAtLeast(0f))
                    r = (l + finalW).coerceAtMost(1f)
                }
                CropHandle.BOTTOM -> {
                    b = (t + finalH).coerceAtMost(1f)
                    val cx = (l + r) * 0.5f
                    l = (cx - finalW * 0.5f).coerceIn(0f, (1f - finalW).coerceAtLeast(0f))
                    r = (l + finalW).coerceAtMost(1f)
                }
                CropHandle.MOVE -> Unit
            }
        }

        return listOf(
            l.coerceIn(0f, 1f - minSpan),
            t.coerceIn(0f, 1f - minSpan),
            r.coerceIn(minSpan, 1f),
            b.coerceIn(minSpan, 1f),
        )
    }
}

enum class AdjustPreset(
    val label: String,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val temperature: Float,
) {
    ORIGINAL("Original", 0f, 1f, 1f, 0f),
    VIVID("Vivid", 0.06f, 1.15f, 1.35f, 0.05f),
    AMOLED_POP("AMOLED Pop", -0.05f, 1.32f, 1.25f, -0.05f),
    MONO("Mono", 0.02f, 1.18f, 0f, 0f),
    WARM("Warm", 0.04f, 1.05f, 1.12f, 0.6f),
    COOL("Cool", 0.02f, 1.06f, 1.08f, -0.55f),
    MATTE("Matte", 0.12f, 0.85f, 0.82f, 0.1f),
}

enum class EditorTextFont(val label: String) {
    SANS("Sans"),
    BOLD_DISPLAY("Display"),
    SERIF("Serif"),
    MONO("Mono"),
}

enum class BrushStyle(val label: String, val alpha: Float, val widthMultiplier: Float) {
    PEN("Pen", 1f, 1f),
    MARKER("Marker", 0.45f, 2.4f),
    NEON("Neon", 0.92f, 1.5f),
}

data class EditorStroke(
    val points: List<Offset>,
    val color: Color,
    val alpha: Float,
    val strokeWidthFraction: Float,
)

data class EditorTextOverlay(
    val id: Long,
    val text: String,
    val font: EditorTextFont,
    val sizeSp: Float,
    val color: Color,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.5f,
)

data class EditorState(
    val activeTool: EditorTool = EditorTool.ADJUST,
    // Crop & transform
    val cropPreset: CropPreset = CropPreset.FREE,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    // Adjust
    val activePreset: AdjustPreset = AdjustPreset.ORIGINAL,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val temperature: Float = 0f,
    // Text
    val textOverlays: List<EditorTextOverlay> = emptyList(),
    val selectedTextId: Long? = null,
    // Draw
    val brushStyle: BrushStyle = BrushStyle.PEN,
    val brushColor: Color = AmoledPalette.Primary,
    val brushWidthFraction: Float = 0.012f,
    val strokes: List<EditorStroke> = emptyList(),
    // Privacy Blur / Pixelate brush
    val privacyBlurMode: PrivacyBlurMode = PrivacyBlurMode.PIXELATE,
    val blurBrushWidthFraction: Float = 0.055f,
    val blurIntensity: Float = 0.65f,
    val blurStrokes: List<EditorStroke> = emptyList(),
    // Smart Object Erase brush mask
    val eraseBrushWidthFraction: Float = 0.045f,
    val eraseStrokes: List<EditorStroke> = emptyList(),
    // Video Trim
    val trimStartFraction: Float = 0f,
    val trimEndFraction: Float = 1f,
) {
    val hasVisualEdits: Boolean
        get() = cropPreset != CropPreset.FREE ||
            cropLeft != 0f || cropTop != 0f || cropRight != 1f || cropBottom != 1f ||
            rotationDegrees != 0 || flipHorizontal || flipVertical ||
            brightness != 0f || contrast != 1f || saturation != 1f || temperature != 0f ||
            textOverlays.isNotEmpty() || strokes.isNotEmpty() ||
            blurStrokes.isNotEmpty() || eraseStrokes.isNotEmpty() ||
            trimStartFraction != 0f || trimEndFraction != 1f

    companion object {
        val ColorSwatches = listOf(
            Color(0xFF00F0FF), // AMOLED Cyan Primary
            Color(0xFFF4F0EF), // On Surface White
            Color(0xFFFF5449), // Error Red
            Color(0xFFFFD166), // Warm Amber
            Color(0xFF7DF4FF), // Ice Cyan
            Color(0xFF000000), // Pure Black
        )
    }
}
