package com.amoled.gallery.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.amoled.gallery.ui.theme.AmoledPalette

enum class EditorTool(val label: String) {
    CROP("Crop"),
    ADJUST("Adjust"),
    TEXT("Text"),
    DRAW("Draw"),
    ERASE("Erase"),
    TRIM("Trim"),
    AI("AI"),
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
    FOUR_THREE("4:3", 4f / 3f),
    THREE_FOUR("3:4", 3f / 4f),
    WIDE("16:9", 16f / 9f),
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
            textOverlays.isNotEmpty() || strokes.isNotEmpty() || eraseStrokes.isNotEmpty() ||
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
