package com.amoled.gallery.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PointF
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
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
import com.amoled.gallery.phase2.AutoEnhanceAnalyzer
import com.amoled.gallery.phase2.DocumentScanResult
import com.amoled.gallery.phase2.DocumentScannerHelper
import com.amoled.gallery.phase2.ExtractedSticker
import com.amoled.gallery.phase2.GeneratedPrompts
import com.amoled.gallery.phase2.ImagePromptGenerator
import com.amoled.gallery.phase2.InpaintingObjectEraser
import com.amoled.gallery.phase2.OnDeviceStickerExtractor
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.phase2.Phase2Result
import com.amoled.gallery.phase2.SketchRenderResult
import com.amoled.gallery.phase2.SketchStyle
import com.amoled.gallery.phase2.SketchToImageEngine
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.util.HeifConverter
import com.amoled.gallery.util.MediaEditorExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EditorScreen(
    item: MediaItem,
    convertHeifToJpeg: Boolean,
    ocrText: String = "",
    sketchCloudEndpoint: String = "",
    sketchCloudApiKey: String = "",
    onRequestBack: () -> Unit,
    onUnsavedChangesChanged: (Boolean) -> Unit,
    onSaved: (Uri) -> Unit,
    onShare: (MediaItem) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember(item.uriString) {
        mutableStateOf(
            EditorState(activeTool = if (item.isVideo) EditorTool.TRIM else EditorTool.ADJUST)
        )
    }
    val activeStrokePoints = remember { mutableStateListOf<Offset>() }
    val activeErasePoints = remember { mutableStateListOf<Offset>() }

    // Undo / Redo stacks for Draw, Erase masks, and applied AI bitmaps
    val drawRedoStack = remember(item.uriString) { mutableStateListOf<EditorStroke>() }
    val eraseRedoStack = remember(item.uriString) { mutableStateListOf<EditorStroke>() }
    var workingBaseBitmap by remember(item.uriString) { mutableStateOf<Bitmap?>(null) }
    val bitmapUndoStack = remember(item.uriString) { mutableStateListOf<Bitmap?>() }
    val bitmapRedoStack = remember(item.uriString) { mutableStateListOf<Bitmap?>() }

    // Sketch-to-Image studio state
    var sketchStyle by remember(item.uriString) { mutableStateOf(SketchStyle.NEON_AMOLED) }
    var sketchPrompt by remember(item.uriString) { mutableStateOf("") }
    var sketchResult by remember { mutableStateOf<SketchRenderResult?>(null) }
    val isCloudSketchReady = sketchCloudEndpoint.isNotBlank() && sketchCloudApiKey.isNotBlank()

    var isSaving by remember { mutableStateOf(false) }
    var isProcessingAi by remember { mutableStateOf(false) }
    var processingLabel by remember { mutableStateOf("") }
    var showTextDialog by remember { mutableStateOf(false) }

    var stickerPreview by remember { mutableStateOf<ExtractedSticker?>(null) }
    var removeBgPreview by remember { mutableStateOf<Bitmap?>(null) }
    var generatedPrompts by remember { mutableStateOf<GeneratedPrompts?>(null) }
    var docScanResult by remember { mutableStateOf<DocumentScanResult?>(null) }

    val hasUnsavedChanges = state.hasVisualEdits || workingBaseBitmap != null
    LaunchedEffect(hasUnsavedChanges) {
        onUnsavedChangesChanged(hasUnsavedChanges)
    }

    val colorMatrixArray = remember(state.brightness, state.contrast, state.saturation, state.temperature) {
        MediaEditorExporter.buildColorMatrix(
            brightness = state.brightness,
            contrast = state.contrast,
            saturation = state.saturation,
            temperature = state.temperature,
        ).array
    }

    fun triggerAutoEnhance() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Analyzing lighting..."
            val suggestion = AutoEnhanceAnalyzer.analyze(context, item.uri, workingBaseBitmap)
            isProcessingAi = false
            state = state.copy(
                activeTool = EditorTool.ADJUST,
                activePreset = AdjustPreset.ORIGINAL,
                brightness = suggestion.brightness,
                contrast = suggestion.contrast,
                saturation = suggestion.saturation,
                temperature = suggestion.temperature,
            )
            onNotify(suggestion.summary)
        }
    }

    fun triggerSketchRender() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = if (isCloudSketchReady) "Rendering via Cloud BYOK..." else "Rendering ${sketchStyle.label}..."
            try {
                val res = SketchToImageEngine.render(
                    context = context,
                    baseUri = item.uri,
                    baseOverride = workingBaseBitmap,
                    sketchStrokes = state.strokes,
                    style = sketchStyle,
                    promptText = sketchPrompt,
                    cloudEndpoint = sketchCloudEndpoint,
                    cloudApiKey = sketchCloudApiKey,
                )
                sketchResult = res
            } catch (e: Exception) {
                onNotify("Sketch render failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    fun triggerPromptGenerator() {
        if (isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Generating image prompt..."
            generatedPrompts = ImagePromptGenerator.generate(context, item, ocrText = ocrText)
            isProcessingAi = false
        }
    }

    fun triggerDocumentScan() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Detecting document & OCR..."
            try {
                docScanResult = DocumentScannerHelper.scanDocument(context, item.uri)
            } catch (e: Exception) {
                onNotify("Doc scan failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    fun triggerStickerExtraction(point: PointF) {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Extracting sticker..."
            val result = Phase2Registry.stickerExtractor.extractAtPoint(item.uri, point)
            isProcessingAi = false
            when (result) {
                is Phase2Result.Success -> stickerPreview = result.value
                is Phase2Result.Unavailable -> onNotify(result.reason)
                is Phase2Result.NotImplemented -> onNotify(result.detail)
            }
        }
    }

    fun triggerRemoveBg() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Refining subject mask..."
            val result = Phase2Registry.backgroundRemover.removeBackground(item.uri)
            isProcessingAi = false
            when (result) {
                is Phase2Result.Success -> removeBgPreview = result.value
                is Phase2Result.Unavailable -> onNotify(result.reason)
                is Phase2Result.NotImplemented -> onNotify(result.detail)
            }
        }
    }

    fun applySmartErase() {
        if (item.isVideo || state.eraseStrokes.isEmpty() || isProcessingAi) return
        val eraser = Phase2Registry.objectEraser as? InpaintingObjectEraser
        if (eraser == null) {
            onNotify("Object eraser unavailable")
            return
        }
        scope.launch {
            isProcessingAi = true
            processingLabel = "Inpainting masked area..."
            try {
                val baseBitmap = withContext(Dispatchers.IO) {
                    workingBaseBitmap?.copy(Bitmap.Config.ARGB_8888, true)
                        ?: HeifConverter.decodeBitmap(context, item.uri)
                } ?: throw IllegalStateException("Could not decode image")

                val maskBitmap = withContext(Dispatchers.IO) {
                    buildEraseMaskBitmap(baseBitmap.width, baseBitmap.height, state.eraseStrokes)
                }
                val erased = eraser.eraseFromBitmap(baseBitmap, maskBitmap)
                maskBitmap.recycle()

                bitmapUndoStack.add(workingBaseBitmap)
                bitmapRedoStack.clear()
                eraseRedoStack.clear()
                workingBaseBitmap = erased
                state = state.copy(eraseStrokes = emptyList())
                onNotify("Object erased — tap Save to keep copy")
            } catch (e: Exception) {
                onNotify("Erase failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Scrim)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header (Back · filename · Share · Save)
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
                    .clickable(onClick = onRequestBack)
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
                    .padding(horizontal = 10.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                        .clickable(enabled = !isSaving && !isProcessingAi) {
                            scope.launch {
                                isSaving = true
                                val result = if (item.isVideo) {
                                    val duration = item.durationMs.coerceAtLeast(1000L)
                                    val startMs = (state.trimStartFraction * duration).toLong()
                                    val endMs = (state.trimEndFraction * duration).toLong()
                                    MediaEditorExporter.trimVideo(context, item, startMs, endMs)
                                } else {
                                    MediaEditorExporter.exportEditedImage(
                                        context = context,
                                        item = item,
                                        state = state,
                                        convertHeifToJpeg = convertHeifToJpeg,
                                        overrideBaseBitmap = workingBaseBitmap,
                                    )
                                }
                                isSaving = false
                                result.onSuccess { uri ->
                                    onUnsavedChangesChanged(false)
                                    onSaved(uri)
                                }.onFailure { onNotify("Export failed: ${it.message ?: "Error"}") }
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
                        Text("Save", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnPrimary)
                    }
                }
            }
        }

        // Main preview canvas + AI action chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                    if (workingBaseBitmap?.hasAlpha() == true) {
                        CheckerboardBackground(modifier = Modifier.fillMaxSize())
                    }

                    val imageModifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationZ = state.rotationDegrees.toFloat()
                            scaleX = if (state.flipHorizontal) -1f else 1f
                            scaleY = if (state.flipVertical) -1f else 1f
                        }

                    val baseOverride = workingBaseBitmap
                    if (baseOverride != null) {
                        Image(
                            bitmap = baseOverride.asImageBitmap(),
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix(colorMatrixArray)),
                            modifier = imageModifier,
                        )
                    } else {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix(colorMatrixArray)),
                            modifier = imageModifier,
                        )
                    }

                    val touchOverlayModifier = when (state.activeTool) {
                        EditorTool.DRAW -> Modifier.pointerInput(
                            state.activeTool,
                            state.brushColor,
                            state.brushStyle,
                            state.brushWidthFraction,
                        ) {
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
                                        drawRedoStack.clear()
                                    }
                                    activeStrokePoints.clear()
                                },
                            )
                        }

                        EditorTool.ERASE -> Modifier.pointerInput(state.activeTool, state.eraseBrushWidthFraction) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    activeErasePoints.clear()
                                    activeErasePoints.add(
                                        Offset(
                                            (offset.x / size.width).coerceIn(0f, 1f),
                                            (offset.y / size.height).coerceIn(0f, 1f),
                                        )
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activeErasePoints.add(
                                        Offset(
                                            (change.position.x / size.width).coerceIn(0f, 1f),
                                            (change.position.y / size.height).coerceIn(0f, 1f),
                                        )
                                    )
                                },
                                onDragEnd = {
                                    if (activeErasePoints.size >= 2) {
                                        val maskStroke = EditorStroke(
                                            points = activeErasePoints.toList(),
                                            color = AmoledPalette.Error,
                                            alpha = 0.55f,
                                            strokeWidthFraction = state.eraseBrushWidthFraction,
                                        )
                                        state = state.copy(eraseStrokes = state.eraseStrokes + maskStroke)
                                        eraseRedoStack.clear()
                                    }
                                    activeErasePoints.clear()
                                },
                            )
                        }

                        else -> Modifier.pointerInput(item.uriString) {
                            detectTapGestures(
                                onLongPress = { offset ->
                                    triggerStickerExtraction(
                                        PointF(
                                            (offset.x / size.width).coerceIn(0f, 1f),
                                            (offset.y / size.height).coerceIn(0f, 1f),
                                        )
                                    )
                                }
                            )
                        }
                    }

                    Canvas(modifier = Modifier.fillMaxSize().then(touchOverlayModifier)) {
                        // Quadratic Bézier smoothing eliminates jagged freehand brush corners
                        fun drawSmoothStroke(points: List<Offset>, color: Color, alpha: Float, widthFrac: Float) {
                            if (points.size < 2) return
                            val path = Path().apply {
                                val startX = points.first().x * size.width
                                val startY = points.first().y * size.height
                                moveTo(startX, startY)
                                for (i in 1 until points.size - 1) {
                                    val currX = points[i].x * size.width
                                    val currY = points[i].y * size.height
                                    val nextX = points[i + 1].x * size.width
                                    val nextY = points[i + 1].y * size.height
                                    quadraticTo(currX, currY, (currX + nextX) * 0.5f, (currY + nextY) * 0.5f)
                                }
                                lineTo(points.last().x * size.width, points.last().y * size.height)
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

                        state.strokes.forEach { s ->
                            drawSmoothStroke(s.points, s.color, s.alpha, s.strokeWidthFraction)
                        }
                        if (activeStrokePoints.size >= 2) {
                            drawSmoothStroke(
                                activeStrokePoints,
                                state.brushColor,
                                state.brushStyle.alpha,
                                state.brushWidthFraction * state.brushStyle.widthMultiplier,
                            )
                        }

                        state.eraseStrokes.forEach { s ->
                            drawSmoothStroke(s.points, AmoledPalette.Error, 0.55f, s.strokeWidthFraction)
                        }
                        if (activeErasePoints.size >= 2) {
                            drawSmoothStroke(
                                activeErasePoints,
                                AmoledPalette.Error,
                                0.55f,
                                state.eraseBrushWidthFraction,
                            )
                        }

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

                if (isProcessingAi) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AmoledPalette.Scrim.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(color = AmoledPalette.Primary)
                            Text(processingLabel, style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                        }
                    }
                }
            }

            // Crisp AI action chips (Auto-Enhance, Copy Sticker, Remove BG, Smart Erase, Undo/Redo AI)
            if (!item.isVideo) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.Primary.copy(alpha = 0.2f))
                            .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.6f), CircleShape)
                            .clickable(onClick = ::triggerAutoEnhance)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = AmoledPalette.Primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text("Auto-Enhance", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.Primary)
                    }
                    AiChip("Copy Sticker") { triggerStickerExtraction(PointF(0.5f, 0.5f)) }
                    AiChip("Remove BG") { triggerRemoveBg() }
                    AiChip("Sketch AI") { state = state.copy(activeTool = EditorTool.DRAW) }
                    AiChip("Smart Erase") { state = state.copy(activeTool = EditorTool.ERASE) }
                    AiChip("Prompt") { triggerPromptGenerator() }
                    AiChip("Doc Scan") { triggerDocumentScan() }
                    if (bitmapUndoStack.isNotEmpty()) {
                        AiChip("Undo AI") {
                            bitmapRedoStack.add(workingBaseBitmap)
                            workingBaseBitmap = bitmapUndoStack.removeAt(bitmapUndoStack.lastIndex)
                        }
                    }
                    if (bitmapRedoStack.isNotEmpty()) {
                        AiChip("Redo AI") {
                            bitmapUndoStack.add(workingBaseBitmap)
                            workingBaseBitmap = bitmapRedoStack.removeAt(bitmapRedoStack.lastIndex)
                        }
                    }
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
                .padding(10.dp),
        ) {
            when (state.activeTool) {
                EditorTool.CROP -> CropControls(state = state, onUpdate = { state = it })
                EditorTool.ADJUST -> AdjustControls(state = state, onUpdate = { state = it })
                EditorTool.TEXT -> TextControls(
                    state = state,
                    onAddText = { showTextDialog = true },
                    onUpdate = { state = it },
                )
                EditorTool.DRAW -> DrawControls(
                    state = state,
                    canRedo = drawRedoStack.isNotEmpty(),
                    sketchStyle = sketchStyle,
                    sketchPrompt = sketchPrompt,
                    isCloudConfigured = isCloudSketchReady,
                    onSelectSketchStyle = { sketchStyle = it },
                    onSketchPromptChange = { sketchPrompt = it },
                    onRenderSketch = ::triggerSketchRender,
                    onUpdate = { state = it },
                    onUndo = {
                        if (state.strokes.isNotEmpty()) {
                            drawRedoStack.add(state.strokes.last())
                            state = state.copy(strokes = state.strokes.dropLast(1))
                        }
                    },
                    onRedo = {
                        if (drawRedoStack.isNotEmpty()) {
                            val restored = drawRedoStack.removeAt(drawRedoStack.lastIndex)
                            state = state.copy(strokes = state.strokes + restored)
                        }
                    },
                    onClear = {
                        drawRedoStack.clear()
                        state = state.copy(strokes = emptyList())
                    },
                )
                EditorTool.ERASE -> EraseControls(
                    isVideo = item.isVideo,
                    state = state,
                    canUndo = state.eraseStrokes.isNotEmpty() || bitmapUndoStack.isNotEmpty(),
                    canRedo = eraseRedoStack.isNotEmpty() || bitmapRedoStack.isNotEmpty(),
                    onUpdate = { state = it },
                    onApplyErase = ::applySmartErase,
                    onUndo = {
                        if (state.eraseStrokes.isNotEmpty()) {
                            eraseRedoStack.add(state.eraseStrokes.last())
                            state = state.copy(eraseStrokes = state.eraseStrokes.dropLast(1))
                        } else if (bitmapUndoStack.isNotEmpty()) {
                            bitmapRedoStack.add(workingBaseBitmap)
                            workingBaseBitmap = bitmapUndoStack.removeAt(bitmapUndoStack.lastIndex)
                        }
                    },
                    onRedo = {
                        if (eraseRedoStack.isNotEmpty()) {
                            val restored = eraseRedoStack.removeAt(eraseRedoStack.lastIndex)
                            state = state.copy(eraseStrokes = state.eraseStrokes + restored)
                        } else if (bitmapRedoStack.isNotEmpty()) {
                            bitmapUndoStack.add(workingBaseBitmap)
                            workingBaseBitmap = bitmapRedoStack.removeAt(bitmapRedoStack.lastIndex)
                        }
                    },
                    onClear = {
                        eraseRedoStack.clear()
                        state = state.copy(eraseStrokes = emptyList())
                    },
                )
                EditorTool.TRIM -> TrimControls(item = item, state = state, onUpdate = { state = it })
            }
        }

        // Bottom tool bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            EditorTool.entries.forEach { tool ->
                val selected = state.activeTool == tool
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .background(
                            if (selected) AmoledPalette.Primary.copy(alpha = 0.22f)
                            else AmoledPalette.SurfaceContainerHigh
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) AmoledPalette.Primary.copy(alpha = 0.55f) else Color.Transparent,
                            shape = RoundedCornerShape(AmoledRadius.Md),
                        )
                        .clickable { state = state.copy(activeTool = tool) }
                        .padding(vertical = 9.dp),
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

    stickerPreview?.let { sticker ->
        StickerPreviewDialog(
            sticker = sticker,
            onDismiss = { stickerPreview = null },
            onCopy = {
                scope.launch {
                    val res = Phase2Registry.stickerExtractor.copyStickerToClipboard(sticker)
                    when (res) {
                        is Phase2Result.Success -> onNotify("Sticker copied to clipboard (PNG)")
                        is Phase2Result.Unavailable -> onNotify(res.reason)
                        is Phase2Result.NotImplemented -> onNotify(res.detail)
                    }
                    stickerPreview = null
                }
            },
            onSave = {
                scope.launch {
                    val extractor = Phase2Registry.stickerExtractor as? OnDeviceStickerExtractor
                    val res = extractor?.saveStickerToGallery(sticker)
                    stickerPreview = null
                    res?.onSuccess(onSaved)
                        ?.onFailure { onNotify("Save failed: ${it.message}") }
                }
            },
            onShare = {
                scope.launch {
                    val extractor = Phase2Registry.stickerExtractor as? OnDeviceStickerExtractor
                    extractor?.shareSticker(sticker)
                        ?.onFailure { onNotify("Share failed: ${it.message}") }
                    stickerPreview = null
                }
            },
        )
    }

    removeBgPreview?.let { cutout ->
        RemoveBgStudioDialog(
            originalUri = item.uri,
            cutout = cutout,
            onDismiss = { removeBgPreview = null },
            onApplyToCanvas = { composited ->
                bitmapUndoStack.add(workingBaseBitmap)
                bitmapRedoStack.clear()
                workingBaseBitmap = composited
                removeBgPreview = null
                onNotify("Cutout applied — tap Save to export PNG")
            },
            onSavePng = { composited ->
                scope.launch {
                    val res = Phase2Registry.backgroundRemover.exportTransparentPng(composited, item.displayName)
                    removeBgPreview = null
                    when (res) {
                        is Phase2Result.Success -> onSaved(res.value)
                        is Phase2Result.Unavailable -> onNotify(res.reason)
                        is Phase2Result.NotImplemented -> onNotify(res.detail)
                    }
                }
            },
        )
    }

    sketchResult?.let { rendered ->
        SketchResultDialog(
            result = rendered,
            onDismiss = { sketchResult = null },
            onApplyToCanvas = {
                bitmapUndoStack.add(workingBaseBitmap)
                bitmapRedoStack.clear()
                workingBaseBitmap = rendered.bitmap
                state = state.copy(strokes = emptyList())
                sketchResult = null
                onNotify("Applied ${rendered.sourceLabel}")
            },
        )
    }

    generatedPrompts?.let { prompts ->
        PromptGeneratorDialog(
            prompts = prompts,
            onDismiss = { generatedPrompts = null },
            onCopied = onNotify,
        )
    }

    docScanResult?.let { scan ->
        DocumentScanDialog(
            result = scan,
            onDismiss = { docScanResult = null },
            onSaveCropped = { bitmap ->
                scope.launch {
                    val res = Phase2Registry.backgroundRemover.exportTransparentPng(bitmap, "DOC_${item.displayName}")
                    docScanResult = null
                    when (res) {
                        is Phase2Result.Success -> onSaved(res.value)
                        is Phase2Result.Unavailable -> onNotify(res.reason)
                        is Phase2Result.NotImplemented -> onNotify(res.detail)
                    }
                }
            },
            onCopied = onNotify,
        )
    }
}

private fun buildEraseMaskBitmap(width: Int, height: Int, strokes: List<EditorStroke>): Bitmap {
    val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(mask)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }
    strokes.forEach { stroke ->
        if (stroke.points.size < 2) return@forEach
        val path = AndroidPath().apply {
            val first = stroke.points.first()
            moveTo(first.x * width, first.y * height)
            for (i in 1 until stroke.points.size - 1) {
                val curr = stroke.points[i]
                val next = stroke.points[i + 1]
                quadTo(
                    curr.x * width,
                    curr.y * height,
                    (curr.x + next.x) * 0.5f * width,
                    (curr.y + next.y) * 0.5f * height,
                )
            }
            lineTo(stroke.points.last().x * width, stroke.points.last().y * height)
        }
        paint.strokeWidth = (stroke.strokeWidthFraction * width).coerceAtLeast(10f)
        canvas.drawPath(path, paint)
    }
    return mask
}

@Composable
private fun CheckerboardBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cell = 14.dp.toPx()
        val cols = (size.width / cell).toInt() + 1
        val rows = (size.height / cell).toInt() + 1
        val light = Color(0xFF2F2F2F)
        val dark = Color(0xFF1E1E1E)
        for (r in 0..rows) {
            for (c in 0..cols) {
                drawRect(
                    color = if ((r + c) % 2 == 0) light else dark,
                    topLeft = Offset(c * cell, r * cell),
                    size = Size(cell, cell),
                )
            }
        }
    }
}

@Composable
private fun StickerPreviewDialog(
    sticker: ExtractedSticker,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = { Text("Sticker Ready", color = AmoledPalette.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.5f), RoundedCornerShape(AmoledRadius.Md)),
                    contentAlignment = Alignment.Center,
                ) {
                    CheckerboardBackground(modifier = Modifier.fillMaxSize())
                    Image(
                        bitmap = sticker.bitmap.asImageBitmap(),
                        contentDescription = "Extracted sticker preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onSave, modifier = Modifier.weight(1f)) {
                        Text("Save PNG", color = AmoledPalette.Primary, maxLines = 1)
                    }
                    OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                        Text("Share", color = AmoledPalette.OnSurface, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onCopy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Copy PNG") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = AmoledPalette.OnSurfaceVariant) }
        },
    )
}

@Composable
private fun RemoveBgPreviewDialog(
    originalUri: Uri,
    cutout: Bitmap,
    onDismiss: () -> Unit,
    onApplyToCanvas: () -> Unit,
    onSavePng: () -> Unit,
) {
    var showOriginal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Remove BG Preview", color = AmoledPalette.OnSurface, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = if (showOriginal) "Original" else "Cutout",
                    style = MonoSmTextStyle,
                    color = AmoledPalette.Primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.PrimaryContainer)
                        .clickable { showOriginal = !showOriginal }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md)),
                contentAlignment = Alignment.Center,
            ) {
                CheckerboardBackground(modifier = Modifier.fillMaxSize())
                if (showOriginal) {
                    AsyncImage(
                        model = originalUri,
                        contentDescription = "Original",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp),
                    )
                } else {
                    Image(
                        bitmap = cutout.asImageBitmap(),
                        contentDescription = "Background removed preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSavePng,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Save PNG") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onApplyToCanvas) { Text("Edit", color = AmoledPalette.Primary) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = AmoledPalette.OnSurfaceVariant) }
            }
        },
    )
}

@Composable
private fun AiChip(label: String, onClick: () -> Unit) {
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
private fun EraseControls(
    isVideo: Boolean,
    state: EditorState,
    canUndo: Boolean,
    canRedo: Boolean,
    onUpdate: (EditorState) -> Unit,
    onApplyErase: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
) {
    if (isVideo) {
        Text(
            text = "Smart Object Erase works on photos. Use Trim for videos.",
            style = MaterialTheme.typography.bodySmall,
            color = AmoledPalette.OnSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Paint over an object to remove it locally via smooth inpainting.",
            style = MaterialTheme.typography.bodySmall,
            color = AmoledPalette.OnSurfaceVariant,
        )
        LabeledSlider("Brush", state.eraseBrushWidthFraction, 0.02f..0.10f) {
            onUpdate(state.copy(eraseBrushWidthFraction = it))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo", tint = if (canUndo) AmoledPalette.OnSurface else AmoledPalette.Outline)
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo", tint = if (canRedo) AmoledPalette.OnSurface else AmoledPalette.Outline)
                }
                IconButton(onClick = onClear, enabled = state.eraseStrokes.isNotEmpty(), modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear mask", tint = if (state.eraseStrokes.isNotEmpty()) AmoledPalette.Error else AmoledPalette.Outline)
                }
            }
            Button(
                onClick = onApplyErase,
                enabled = state.eraseStrokes.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) {
                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Apply Erase", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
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
                modifier = Modifier.clip(CircleShape).background(AmoledPalette.SurfaceContainerHigh),
            ) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotate 90°", tint = AmoledPalette.Primary)
            }
            IconButton(
                onClick = { onUpdate(state.copy(flipHorizontal = !state.flipHorizontal)) },
                modifier = Modifier.clip(CircleShape).background(AmoledPalette.SurfaceContainerHigh),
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
            Text(text = "${state.rotationDegrees}°", style = MonoSmTextStyle, color = AmoledPalette.Primary)
        }
    }
}

@Composable
private fun AdjustControls(state: EditorState, onUpdate: (EditorState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
private fun DrawControls(
    state: EditorState,
    canRedo: Boolean,
    sketchStyle: SketchStyle,
    sketchPrompt: String,
    isCloudConfigured: Boolean,
    onSelectSketchStyle: (SketchStyle) -> Unit,
    onSketchPromptChange: (String) -> Unit,
    onRenderSketch: () -> Unit,
    onUpdate: (EditorState) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Row 1: Brush styles + Undo/Redo/Clear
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
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Row {
                IconButton(onClick = onUndo, enabled = state.strokes.isNotEmpty(), modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo stroke", tint = if (state.strokes.isNotEmpty()) AmoledPalette.OnSurface else AmoledPalette.Outline)
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo stroke", tint = if (canRedo) AmoledPalette.OnSurface else AmoledPalette.Outline)
                }
                IconButton(onClick = onClear, enabled = state.strokes.isNotEmpty(), modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear strokes", tint = if (state.strokes.isNotEmpty()) AmoledPalette.Error else AmoledPalette.Outline)
                }
            }
        }

        // Row 2: Color swatches + brush size slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EditorState.ColorSwatches.forEach { swatch ->
                val selected = state.brushColor == swatch
                Box(
                    modifier = Modifier
                        .size(22.dp)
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
            Slider(
                value = state.brushWidthFraction,
                onValueChange = { onUpdate(state.copy(brushWidthFraction = it)) },
                valueRange = 0.005f..0.035f,
                colors = SliderDefaults.colors(
                    thumbColor = AmoledPalette.Primary,
                    activeTrackColor = AmoledPalette.Primary,
                    inactiveTrackColor = AmoledPalette.SurfaceContainerHigh,
                ),
                modifier = Modifier.weight(1f),
            )
        }

        // Row 3: Sketch-to-Image style strip
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SketchStyle.entries.forEach { style ->
                val selected = sketchStyle == style
                Text(
                    text = style.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnPrimaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) AmoledPalette.Primary else AmoledPalette.PrimaryContainer)
                        .clickable { onSelectSketchStyle(style) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        // Row 4: Optional prompt guidance + mode badge + Render button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = sketchPrompt,
                onValueChange = onSketchPromptChange,
                placeholder = { Text("Optional prompt...", style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = AmoledPalette.OnSurface),
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.Primary)
                        .clickable(onClick = onRenderSketch)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Render", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnPrimary)
                }
                Text(
                    text = if (isCloudConfigured) "BYOK" else "Local",
                    style = MonoSmTextStyle.copy(fontSize = 9.sp),
                    color = AmoledPalette.Primary,
                )
            }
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
