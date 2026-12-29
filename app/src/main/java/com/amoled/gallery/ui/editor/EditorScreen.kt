package com.amoled.gallery.ui.editor

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.phase2.Phase2Result
import com.amoled.gallery.util.MediaEditorExporter
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import kotlinx.coroutines.launch

@Composable
fun EditorScreen(
    item: MediaItem,
    convertHeifToJpeg: Boolean,
    onBack: () -> Unit,
    onSaved: (Uri) -> Unit,
    onShare: (MediaItem) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember(item.uri) {
        mutableStateOf(
            EditorState(
                activeTool = if (item.isVideo) EditorTool.TRIM else EditorTool.ADJUST
            )
        )
    }
    val activeStrokePoints = remember { mutableStateListOf<Offset>() }
    var isSaving by remember { mutableStateOf(false) }
    var showTextDialog by remember { mutableStateOf(false) }

    val colorMatrixArray = remember(state.brightness, state.contrast, state.saturation, state.temperature) {
        MediaEditorExporter.buildColorMatrix(
            brightness = state.brightness,
            contrast = state.contrast,
            saturation = state.saturation,
            temperature = state.temperature,
        ).array
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Scrim)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header matching code.html (Back · filename · Save)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Back",
                style = MaterialTheme.typography.labelMedium,
                color = AmoledPalette.OnSurface,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
            Text(
                text = item.displayName,
                style = MonoSmTextStyle,
                color = AmoledPalette.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = { onShare(item) },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerHigh),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share securely",
                        tint = AmoledPalette.Primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.Primary)
                        .clickable(enabled = !isSaving) {
                            scope.launch {
                                isSaving = true
                                val result = if (item.isVideo) {
                                    val duration = item.durationMs.coerceAtLeast(1000L)
                                    val startMs = (state.trimStartFraction * duration).toLong()
                                    val endMs = (state.trimEndFraction * duration).toLong()
                                    MediaEditorExporter.trimVideo(context, item, startMs, endMs)
                                } else {
                                    MediaEditorExporter.exportEditedImage(context, item, state, convertHeifToJpeg)
                                }
                                isSaving = false
                                result.onSuccess(onSaved)
                                    .onFailure { onNotify("Export failed: ${it.message ?: "Error"}") }
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            color = AmoledPalette.OnPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            text = "Save",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmoledPalette.OnPrimary,
                        )
                    }
                }
            }
        }

        // Main preview canvas + Phase 2 AI chips matching code.html
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .aspectRatio(3f / 4f, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(AmoledRadius.Lg))
                    .background(AmoledPalette.SurfaceContainer)
                    .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Lg)),
                contentAlignment = Alignment.Center,
            ) {
                if (item.isVideo) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(item.uri)
                                setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.colorMatrix(ColorMatrix(colorMatrixArray)),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = state.rotationDegrees.toFloat()
                                scaleX = if (state.flipHorizontal) -1f else 1f
                                scaleY = if (state.flipVertical) -1f else 1f
                            },
                    )

                    // Freehand draw layer (Marker / Brush)
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(state.activeTool, state.brushColor, state.brushStyle, state.brushWidthFraction) {
                                if (state.activeTool != EditorTool.DRAW) return@pointerInput
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        activeStrokePoints.clear()
                                        activeStrokePoints.add(
                                            Offset(
                                                (offset.x / size.width).coerceIn(0f, 1f),
                                                (offset.y / size.height).coerceIn(0f, 1f),
                                            )
                                        )
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        activeStrokePoints.add(
                                            Offset(
                                                (change.position.x / size.width).coerceIn(0f, 1f),
                                                (change.position.y / size.height).coerceIn(0f, 1f),
                                            )
                                        )
                                    },
                                    onDragEnd = {
                                        if (activeStrokePoints.size >= 2) {
                                            val newStroke = EditorStroke(
                                                points = activeStrokePoints.toList(),
                                                color = state.brushColor,
                                                alpha = state.brushStyle.alpha,
                                                strokeWidthFraction = state.brushWidthFraction * state.brushStyle.widthMultiplier,
                                            )
                                            state = state.copy(strokes = state.strokes + newStroke)
                                        }
                                        activeStrokePoints.clear()
                                    },
                                )
                            },
                    ) {
                        fun drawNormalizedStroke(points: List<Offset>, color: Color, alpha: Float, widthFrac: Float) {
                            if (points.size < 2) return
                            val path = Path().apply {
                                moveTo(points.first().x * size.width, points.first().y * size.height)
                                points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                            }
                            drawPath(
                                path = path,
                                color = color.copy(alpha = alpha),
                                style = Stroke(
                                    width = (widthFrac * size.width).coerceAtLeast(3f),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }
                        state.strokes.forEach { stroke ->
                            drawNormalizedStroke(stroke.points, stroke.color, stroke.alpha, stroke.strokeWidthFraction)
                        }
                        if (activeStrokePoints.size >= 2) {
                            drawNormalizedStroke(
                                activeStrokePoints,
                                state.brushColor,
                                state.brushStyle.alpha,
                                state.brushWidthFraction * state.brushStyle.widthMultiplier,
                            )
                        }

                        // Crop guide frame when Crop tool is selected
                        if (state.activeTool == EditorTool.CROP) {
                            val left = state.cropLeft * size.width
                            val top = state.cropTop * size.height
                            val right = state.cropRight * size.width
                            val bottom = state.cropBottom * size.height
                            drawRect(
                                color = AmoledPalette.Primary,
                                topLeft = Offset(left, top),
                                size = Size(right - left, bottom - top),
                                style = Stroke(width = 3f),
                            )
                            val thirdW = (right - left) / 3f
                            val thirdH = (bottom - top) / 3f
                            for (i in 1..2) {
                                drawLine(
                                    color = AmoledPalette.Primary.copy(alpha = 0.45f),
                                    start = Offset(left + thirdW * i, top),
                                    end = Offset(left + thirdW * i, bottom),
                                    strokeWidth = 1.5f,
                                )
                                drawLine(
                                    color = AmoledPalette.Primary.copy(alpha = 0.45f),
                                    start = Offset(left, top + thirdH * i),
                                    end = Offset(right, top + thirdH * i),
                                    strokeWidth = 1.5f,
                                )
                            }
                        }
                    }

                    // Draggable text overlays
                    state.textOverlays.forEach { overlay ->
                        Text(
                            text = overlay.text,
                            color = overlay.color,
                            fontSize = overlay.sizeSp.sp,
                            fontFamily = when (overlay.font) {
                                EditorTextFont.SANS -> FontFamily.SansSerif
                                EditorTextFont.BOLD_DISPLAY -> FontFamily.SansSerif
                                EditorTextFont.SERIF -> FontFamily.Serif
                                EditorTextFont.MONO -> FontFamily.Monospace
                            },
                            fontWeight = if (overlay.font == EditorTextFont.BOLD_DISPLAY) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .graphicsLayer {
                                    translationX = (overlay.xFraction - 0.5f) * 320f
                                    translationY = (overlay.yFraction - 0.5f) * 420f
                                }
                                .pointerInput(overlay.id) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        state = state.copy(
                                            selectedTextId = overlay.id,
                                            textOverlays = state.textOverlays.map { current ->
                                                if (current.id == overlay.id) {
                                                    current.copy(
                                                        xFraction = (current.xFraction + dragAmount.x / 320f).coerceIn(0.1f, 0.9f),
                                                        yFraction = (current.yFraction + dragAmount.y / 420f).coerceIn(0.1f, 0.9f),
                                                    )
                                                } else current
                                            }
                                        )
                                    }
                                }
                                .clickable { state = state.copy(selectedTextId = overlay.id) },
                        )
                    }
                }
            }

            // Phase 2 AI Action Chips matching code.html
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                Phase2Chip("Copy Sticker (P2)") {
                    scope.launch {
                        val res = Phase2Registry.stickerExtractor.extractAtPoint(item.uri, android.graphics.PointF(0.5f, 0.5f))
                        if (res is Phase2Result.NotImplemented) onNotify(res.detail)
                    }
                }
                Phase2Chip("Remove BG (P2)") {
                    scope.launch {
                        val res = Phase2Registry.backgroundRemover.removeBackground(item.uri)
                        if (res is Phase2Result.NotImplemented) onNotify(res.detail)
                    }
                }
                Phase2Chip("Erase (P2)") {
                    onNotify("Smart Object Erase is wired via Phase2Registry.objectEraser (Phase 2)")
                }
            }
        }

        // Active tool controls panel
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AmoledRadius.Md))
                .background(AmoledPalette.SurfaceContainerLow)
                .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                .padding(12.dp),
        ) {
            when (state.activeTool) {
                EditorTool.CROP -> CropControls(
                    state = state,
                    onUpdate = { state = it },
                )
                EditorTool.ADJUST -> AdjustControls(
                    state = state,
                    onUpdate = { state = it },
                )
                EditorTool.TEXT -> TextControls(
                    state = state,
                    onAddText = { showTextDialog = true },
                    onUpdate = { state = it },
                )
                EditorTool.DRAW -> DrawControls(
                    state = state,
                    onUpdate = { state = it },
                )
                EditorTool.TRIM -> TrimControls(
                    item = item,
                    state = state,
                    onUpdate = { state = it },
                )
            }
        }

        // Bottom 5-tool bar matching code.html
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EditorTool.entries.forEach { tool ->
                val selected = state.activeTool == tool
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .background(
                            if (selected) AmoledPalette.Primary.copy(alpha = 0.2f)
                            else AmoledPalette.SurfaceContainerHigh
                        )
                        .clickable { state = state.copy(activeTool = tool) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tool.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.Primary else AmoledPalette.OnSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    if (showTextDialog) {
        AddTextOverlayDialog(
            onDismiss = { showTextDialog = false },
            onConfirm = { text, font, sizeSp, color ->
                showTextDialog = false
                val overlay = EditorTextOverlay(
                    id = System.currentTimeMillis(),
                    text = text,
                    font = font,
                    sizeSp = sizeSp,
                    color = color,
                )
                state = state.copy(
                    textOverlays = state.textOverlays + overlay,
                    selectedTextId = overlay.id,
                )
            },
        )
    }
}

@Composable
private fun Phase2Chip(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = AmoledPalette.OnPrimaryContainer,
        modifier = Modifier
            .clip(CircleShape)
            .background(AmoledPalette.PrimaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun CropControls(state: EditorState, onUpdate: (EditorState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CropPreset.entries.forEach { preset ->
                val selected = state.cropPreset == preset
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                        .clickable {
                            val bounds = when (preset) {
                                CropPreset.FREE -> listOf(0f, 0f, 1f, 1f)
                                CropPreset.SQUARE -> listOf(0.1f, 0.1f, 0.9f, 0.9f)
                                CropPreset.FOUR_THREE -> listOf(0.05f, 0.15f, 0.95f, 0.85f)
                                CropPreset.THREE_FOUR -> listOf(0.15f, 0.05f, 0.85f, 0.95f)
                                CropPreset.WIDE -> listOf(0.02f, 0.25f, 0.98f, 0.75f)
                            }
                            onUpdate(
                                state.copy(
                                    cropPreset = preset,
                                    cropLeft = bounds[0],
                                    cropTop = bounds[1],
                                    cropRight = bounds[2],
                                    cropBottom = bounds[3],
                                )
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onUpdate(state.copy(rotationDegrees = (state.rotationDegrees + 90) % 360)) },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh),
            ) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotate 90°", tint = AmoledPalette.Primary)
            }
            IconButton(
                onClick = { onUpdate(state.copy(flipHorizontal = !state.flipHorizontal)) },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh),
            ) {
                Icon(Icons.Outlined.Flip, contentDescription = "Flip horizontal", tint = AmoledPalette.OnSurface)
            }
            Text(
                text = "Reset",
                style = MaterialTheme.typography.labelSmall,
                color = AmoledPalette.OnSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .clickable {
                        onUpdate(
                            state.copy(
                                cropPreset = CropPreset.FREE,
                                cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f,
                                rotationDegrees = 0, flipHorizontal = false, flipVertical = false,
                            )
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Text(
                text = "${state.rotationDegrees}°",
                style = MonoSmTextStyle,
                color = AmoledPalette.Primary,
            )
        }
    }
}

@Composable
private fun AdjustControls(state: EditorState, onUpdate: (EditorState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AdjustPreset.entries.forEach { preset ->
                val selected = state.activePreset == preset
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                        .clickable {
                            onUpdate(
                                state.copy(
                                    activePreset = preset,
                                    brightness = preset.brightness,
                                    contrast = preset.contrast,
                                    saturation = preset.saturation,
                                    temperature = preset.temperature,
                                )
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        LabeledSlider("Bright", state.brightness, -0.5f..0.5f) { onUpdate(state.copy(brightness = it)) }
        LabeledSlider("Contrast", state.contrast, 0.5f..1.6f) { onUpdate(state.copy(contrast = it)) }
        LabeledSlider("Color", state.saturation, 0f..1.8f) { onUpdate(state.copy(saturation = it)) }
        LabeledSlider("Warmth", state.temperature, -1f..1f) { onUpdate(state.copy(temperature = it)) }
    }
}

@Composable
private fun TextControls(
    state: EditorState,
    onAddText: () -> Unit,
    onUpdate: (EditorState) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(AmoledPalette.Primary)
                .clickable(onClick = onAddText)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = AmoledPalette.OnPrimary, modifier = Modifier.size(16.dp))
            Text("Add Text", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnPrimary)
        }
        Text(
            text = "${state.textOverlays.size} layer(s) · drag to move",
            style = MaterialTheme.typography.bodySmall,
            color = AmoledPalette.OnSurfaceVariant,
        )
        if (state.textOverlays.isNotEmpty()) {
            IconButton(
                onClick = {
                    val targetId = state.selectedTextId ?: state.textOverlays.last().id
                    onUpdate(state.copy(textOverlays = state.textOverlays.filterNot { it.id == targetId }))
                }
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove text", tint = AmoledPalette.Error)
            }
        }
    }
}

@Composable
private fun DrawControls(state: EditorState, onUpdate: (EditorState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BrushStyle.entries.forEach { style ->
                    val selected = state.brushStyle == style
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                            .clickable { onUpdate(state.copy(brushStyle = style)) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row {
                IconButton(
                    onClick = { if (state.strokes.isNotEmpty()) onUpdate(state.copy(strokes = state.strokes.dropLast(1))) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo stroke", tint = AmoledPalette.OnSurface)
                }
                IconButton(
                    onClick = { onUpdate(state.copy(strokes = emptyList())) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear strokes", tint = AmoledPalette.Error)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            EditorState.ColorSwatches.forEach { swatch ->
                val selected = state.brushColor == swatch
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) AmoledPalette.Primary else AmoledPalette.Outline,
                            shape = CircleShape,
                        )
                        .clickable { onUpdate(state.copy(brushColor = swatch)) },
                )
            }
        }
        LabeledSlider("Size", state.brushWidthFraction, 0.005f..0.035f) {
            onUpdate(state.copy(brushWidthFraction = it))
        }
    }
}

@Composable
private fun TrimControls(item: MediaItem, state: EditorState, onUpdate: (EditorState) -> Unit) {
    if (!item.isVideo) {
        Text(
            text = "Open a video to use Trim. Keyframe-accurate lossless MP4 trimming is active for videos.",
            style = MaterialTheme.typography.bodySmall,
            color = AmoledPalette.OnSurfaceVariant,
        )
        return
    }
    val totalSec = (item.durationMs / 1000f).coerceAtLeast(1f)
    val startSec = state.trimStartFraction * totalSec
    val endSec = state.trimEndFraction * totalSec
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Trim range", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnSurface)
            Text(
                text = String.format("%.1fs – %.1fs (%.1fs)", startSec, endSec, (endSec - startSec).coerceAtLeast(0f)),
                style = MonoSmTextStyle,
                color = AmoledPalette.Primary,
            )
        }
        RangeSlider(
            value = state.trimStartFraction..state.trimEndFraction,
            onValueChange = { range ->
                val start = range.start.coerceIn(0f, 0.95f)
                val end = range.endInclusive.coerceIn(start + 0.05f, 1f)
                onUpdate(state.copy(trimStartFraction = start, trimEndFraction = end))
            },
            colors = SliderDefaults.colors(
                thumbColor = AmoledPalette.Primary,
                activeTrackColor = AmoledPalette.Primary,
                inactiveTrackColor = AmoledPalette.SurfaceContainerHigh,
            ),
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = AmoledPalette.OnSurfaceVariant,
            modifier = Modifier.size(width = 56.dp, height = 18.dp),
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AmoledPalette.Primary,
                activeTrackColor = AmoledPalette.Primary,
                inactiveTrackColor = AmoledPalette.SurfaceContainerHigh,
            ),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AddTextOverlayDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, EditorTextFont, Float, Color) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var font by remember { mutableStateOf(EditorTextFont.BOLD_DISPLAY) }
    var sizeSp by remember { mutableStateOf(24f) }
    var color by remember { mutableStateOf(AmoledPalette.Primary) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = { Text("Add Text Layer", color = AmoledPalette.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Text") },
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    EditorTextFont.entries.forEach { candidate ->
                        val selected = font == candidate
                        Text(
                            text = candidate.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                                .clickable { font = candidate }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                LabeledSlider("Size", sizeSp, 14f..48f) { sizeSp = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorState.ColorSwatches.forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(
                                    width = if (color == swatch) 2.5.dp else 1.dp,
                                    color = if (color == swatch) AmoledPalette.Primary else AmoledPalette.Outline,
                                    shape = CircleShape,
                                )
                                .clickable { color = swatch },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim(), font, sizeSp, color) },
                enabled = text.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = AmoledPalette.OnSurfaceVariant) }
        },
    )
}
