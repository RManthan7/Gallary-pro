package com.amoled.gallery.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PointF
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.amoled.gallery.phase2.OnDeviceBackgroundRemover
import com.amoled.gallery.phase2.OnDeviceStickerExtractor
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.phase2.Phase2Result
import com.amoled.gallery.phase2.SegmentationOutput
import com.amoled.gallery.phase2.SketchRenderResult
import com.amoled.gallery.phase2.SketchStyle
import com.amoled.gallery.phase2.SketchToImageEngine
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.util.HeifConverter
import com.amoled.gallery.util.MediaEditorExporter
import com.amoled.gallery.util.PrivacyBlurRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun EditorScreen(
    item: MediaItem,
    convertHeifToJpeg: Boolean,
    initialTool: EditorTool? = null,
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

    var state by remember(item.uriString, initialTool) {
        val defaultTool = when {
            item.isVideo -> EditorTool.TRIM
            initialTool != null -> initialTool
            else -> EditorTool.ADJUST
        }
        mutableStateOf(EditorState(activeTool = defaultTool))
    }
    var activeAdjustParam by remember { mutableStateOf(AdjustParam.BRIGHTNESS) }
    var isComparingOriginal by remember { mutableStateOf(false) }
    var loadedImageAspect by remember(item.uriString) {
        mutableFloatStateOf(
            if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height.toFloat() else 0f
        )
    }

    val activeStrokePoints = remember { mutableStateListOf<Offset>() }
    val activeBlurPoints = remember { mutableStateListOf<Offset>() }
    val activeErasePoints = remember { mutableStateListOf<Offset>() }

    // Undo / Redo stacks
    val drawRedoStack = remember(item.uriString) { mutableStateListOf<EditorStroke>() }
    val blurRedoStack = remember(item.uriString) { mutableStateListOf<EditorStroke>() }
    val eraseRedoStack = remember(item.uriString) { mutableStateListOf<EditorStroke>() }
    var workingBaseBitmap by remember(item.uriString) { mutableStateOf<Bitmap?>(null) }
    val bitmapUndoStack = remember(item.uriString) { mutableStateListOf<Bitmap?>() }
    val bitmapRedoStack = remember(item.uriString) { mutableStateListOf<Bitmap?>() }

    // Auto Portrait (AI Background Blur) cached state for instant slider preview
    var portraitBaseCache by remember(item.uriString) { mutableStateOf<Bitmap?>(null) }
    var portraitCutoutCache by remember(item.uriString) { mutableStateOf<Bitmap?>(null) }
    var portraitPreviewBitmap by remember(item.uriString) { mutableStateOf<Bitmap?>(null) }
    var isSegmentingPortrait by remember(item.uriString) { mutableStateOf(false) }
    var portraitEngineLabel by remember(item.uriString) { mutableStateOf("") }

    // Sketch-to-Image studio state
    var sketchStyle by remember(item.uriString) { mutableStateOf(SketchStyle.NEON_AMOLED) }
    var sketchPrompt by remember(item.uriString) { mutableStateOf("") }
    var sketchResult by remember { mutableStateOf<SketchRenderResult?>(null) }
    val isCloudSketchReady = remember(sketchCloudEndpoint, sketchCloudApiKey) {
        com.amoled.gallery.phase2.ByokCloudClient.isConfigured(sketchCloudEndpoint, sketchCloudApiKey)
    }
    var preferCloudSketch by remember(item.uriString, isCloudSketchReady) { mutableStateOf(isCloudSketchReady) }

    var isSaving by remember { mutableStateOf(false) }
    var isProcessingAi by remember { mutableStateOf(false) }
    var isGeneratingPrompt by remember { mutableStateOf(false) }
    var processingLabel by remember { mutableStateOf("") }
    var showTextDialog by remember { mutableStateOf(false) }
    var showSketchPromptBar by remember(item.uriString) { mutableStateOf(false) }

    var stickerPreview by remember { mutableStateOf<ExtractedSticker?>(null) }
    var removeBgOutput by remember { mutableStateOf<SegmentationOutput?>(null) }
    var generatedPrompts by remember { mutableStateOf<GeneratedPrompts?>(null) }
    var promptVariationSeed by remember { mutableIntStateOf(0) }
    var docScanResult by remember { mutableStateOf<DocumentScanResult?>(null) }

    val hasUnsavedChanges = state.hasVisualEdits || workingBaseBitmap != null || portraitPreviewBitmap != null
    LaunchedEffect(hasUnsavedChanges) {
        onUnsavedChangesChanged(hasUnsavedChanges)
    }

    // Release cached Auto Portrait bitmaps cleanly when leaving Editor
    DisposableEffect(item.uriString) {
        onDispose {
            val base = portraitBaseCache
            val cutout = portraitCutoutCache
            val preview = portraitPreviewBitmap
            if (base != null && base !== workingBaseBitmap && !base.isRecycled) base.recycle()
            if (cutout != null && cutout !== workingBaseBitmap && !cutout.isRecycled) cutout.recycle()
            if (preview != null && preview !== workingBaseBitmap && !preview.isRecycled) preview.recycle()
        }
    }

    // Run subject segmentation once on background dispatcher when entering Auto Portrait mode
    LaunchedEffect(state.activeTool, state.privacyBlurMode, workingBaseBitmap, item.uriString) {
        if (item.isVideo || state.activeTool != EditorTool.BLUR || state.privacyBlurMode != PrivacyBlurMode.AUTO_PORTRAIT) {
            return@LaunchedEffect
        }
        if (portraitCutoutCache != null && portraitBaseCache != null) return@LaunchedEffect
        isSegmentingPortrait = true
        try {
            val base = withContext(Dispatchers.IO) {
                workingBaseBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                    ?: HeifConverter.decodeBoundedBitmap(context, item.uri, maxSide = 1280)
            } ?: throw IllegalStateException("Could not decode image")
            val segOutput = com.amoled.gallery.phase2.OnDeviceSegmenter.segmentForegroundDetailed(
                context = context,
                imageUri = item.uri,
                sourceBitmapOverride = base,
            )
            val oldBase = portraitBaseCache
            val oldCutout = portraitCutoutCache
            portraitBaseCache = base
            portraitCutoutCache = segOutput.bitmap
            portraitEngineLabel = segOutput.engineLabel
            if (oldBase != null && oldBase !== base && !oldBase.isRecycled) oldBase.recycle()
            if (oldCutout != null && oldCutout !== segOutput.bitmap && !oldCutout.isRecycled) oldCutout.recycle()
        } catch (e: Exception) {
            onNotify("Auto Portrait failed: ${e.message ?: "Error"}")
        } finally {
            isSegmentingPortrait = false
        }
    }

    // Instant debounced live bokeh preview while sliding Power
    LaunchedEffect(portraitBaseCache, portraitCutoutCache, state.blurIntensity, state.activeTool, state.privacyBlurMode) {
        val base = portraitBaseCache ?: return@LaunchedEffect
        val cutout = portraitCutoutCache ?: return@LaunchedEffect
        if (base.isRecycled || cutout.isRecycled) return@LaunchedEffect
        if (state.activeTool != EditorTool.BLUR || state.privacyBlurMode != PrivacyBlurMode.AUTO_PORTRAIT) {
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(40L)
        val preview = withContext(Dispatchers.Default) {
            PrivacyBlurRenderer.applyAutoPortraitBlur(
                source = base,
                subjectCutout = cutout,
                strength = state.blurIntensity,
            )
        }
        val old = portraitPreviewBitmap
        portraitPreviewBitmap = preview
        if (old != null && old !== preview && old !== workingBaseBitmap && !old.isRecycled) old.recycle()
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
            try {
                val suggestion = AutoEnhanceAnalyzer.analyze(context, item.uri, workingBaseBitmap)
                state = state.copy(
                    activeTool = EditorTool.ADJUST,
                    activePreset = AdjustPreset.ORIGINAL,
                    brightness = suggestion.brightness,
                    contrast = suggestion.contrast,
                    saturation = suggestion.saturation,
                    temperature = suggestion.temperature,
                )
                onNotify(suggestion.summary)
            } catch (e: Exception) {
                onNotify("Auto-Enhance failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    fun triggerSketchRender() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            val useCloudNow = preferCloudSketch && isCloudSketchReady
            processingLabel = if (useCloudNow) "Rendering via Cloud BYOK..." else "Stylizing (${sketchStyle.label})..."
            try {
                sketchResult = SketchToImageEngine.render(
                    context = context,
                    baseUri = item.uri,
                    baseOverride = workingBaseBitmap,
                    sketchStrokes = state.strokes,
                    style = sketchStyle,
                    promptText = sketchPrompt,
                    cloudEndpoint = sketchCloudEndpoint,
                    cloudApiKey = sketchCloudApiKey,
                    rotationDegrees = state.rotationDegrees,
                    flipHorizontal = state.flipHorizontal,
                    flipVertical = state.flipVertical,
                    preferCloud = preferCloudSketch,
                )
            } catch (e: Exception) {
                onNotify("Sketch render failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    fun triggerPromptGenerator(seed: Int = 0, customInstruction: String = "") {
        if (isProcessingAi || isGeneratingPrompt) return
        val dialogAlreadyOpen = generatedPrompts != null
        scope.launch {
            if (dialogAlreadyOpen) {
                isGeneratingPrompt = true
            } else {
                isProcessingAi = true
                processingLabel = if (isCloudSketchReady) "Analyzing with Cloud Vision..." else "Analyzing photo with Vision AI..."
            }
            try {
                promptVariationSeed = seed
                generatedPrompts = ImagePromptGenerator.generate(
                    context = context,
                    item = item,
                    cachedOcrText = ocrText,
                    variationSeed = seed,
                    customInstruction = customInstruction,
                    cloudEndpoint = sketchCloudEndpoint,
                    cloudApiKey = sketchCloudApiKey,
                )
            } catch (e: Exception) {
                onNotify("Prompt generator failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
                isGeneratingPrompt = false
            }
        }
    }

    fun triggerDocumentScan() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Detecting bounds & OCR..."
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
            processingLabel = "Extracting subject..."
            try {
                when (val result = Phase2Registry.stickerExtractor.extractAtPoint(item.uri, point)) {
                    is Phase2Result.Success -> stickerPreview = result.value
                    is Phase2Result.Unavailable -> onNotify(result.reason)
                    is Phase2Result.NotImplemented -> onNotify(result.detail)
                }
            } catch (e: Exception) {
                onNotify("Sticker failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    fun triggerRemoveBg() {
        if (item.isVideo || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = "Segmenting subject..."
            try {
                val remover = Phase2Registry.backgroundRemover as? OnDeviceBackgroundRemover
                if (remover != null) {
                    when (val result = remover.removeBackgroundWithInfo(item.uri)) {
                        is Phase2Result.Success -> removeBgOutput = result.value
                        is Phase2Result.Unavailable -> onNotify(result.reason)
                        is Phase2Result.NotImplemented -> onNotify(result.detail)
                    }
                } else {
                    when (val result = Phase2Registry.backgroundRemover.removeBackground(item.uri)) {
                        is Phase2Result.Success -> removeBgOutput = SegmentationOutput(result.value, false, "On-Device AI")
                        is Phase2Result.Unavailable -> onNotify(result.reason)
                        is Phase2Result.NotImplemented -> onNotify(result.detail)
                    }
                }
            } catch (e: Exception) {
                onNotify("Background removal failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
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
                onNotify("Object erased — hold image to compare")
            } catch (e: Exception) {
                onNotify("Erase failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    fun resetAutoPortrait() {
        val oldBase = portraitBaseCache
        val oldCutout = portraitCutoutCache
        val oldPreview = portraitPreviewBitmap
        portraitBaseCache = null
        portraitCutoutCache = null
        portraitPreviewBitmap = null
        portraitEngineLabel = ""
        if (oldBase != null && oldBase !== workingBaseBitmap && !oldBase.isRecycled) oldBase.recycle()
        if (oldCutout != null && oldCutout !== workingBaseBitmap && !oldCutout.isRecycled) oldCutout.recycle()
        if (oldPreview != null && oldPreview !== workingBaseBitmap && !oldPreview.isRecycled) oldPreview.recycle()
    }

    fun applyAutoPortrait() {
        val preview = portraitPreviewBitmap
        if (item.isVideo || preview == null || preview.isRecycled || isProcessingAi) return
        val oldBase = portraitBaseCache
        val oldCutout = portraitCutoutCache
        bitmapUndoStack.add(workingBaseBitmap)
        bitmapRedoStack.clear()
        workingBaseBitmap = preview
        portraitPreviewBitmap = null
        portraitBaseCache = null
        portraitCutoutCache = null
        if (oldBase != null && oldBase !== preview && !oldBase.isRecycled) oldBase.recycle()
        if (oldCutout != null && oldCutout !== preview && !oldCutout.isRecycled) oldCutout.recycle()
        onNotify("Auto Portrait blur applied — hold image to compare")
    }

    fun applyPrivacyBlur() {
        if (state.privacyBlurMode == PrivacyBlurMode.AUTO_PORTRAIT) {
            applyAutoPortrait()
            return
        }
        if (item.isVideo || state.blurStrokes.isEmpty() || isProcessingAi) return
        scope.launch {
            isProcessingAi = true
            processingLabel = if (state.privacyBlurMode == PrivacyBlurMode.PIXELATE) {
                "Pixelating sensitive areas..."
            } else {
                "Blurring sensitive areas..."
            }
            try {
                val baseBitmap = withContext(Dispatchers.IO) {
                    workingBaseBitmap?.copy(Bitmap.Config.ARGB_8888, true)
                        ?: HeifConverter.decodeBitmap(context, item.uri)
                } ?: throw IllegalStateException("Could not decode image")
                val redacted = withContext(Dispatchers.IO) {
                    PrivacyBlurRenderer.applyPrivacyStrokes(
                        source = baseBitmap,
                        strokes = state.blurStrokes,
                        mode = state.privacyBlurMode,
                        strength = state.blurIntensity,
                    )
                }
                if (redacted !== baseBitmap) baseBitmap.recycle()

                bitmapUndoStack.add(workingBaseBitmap)
                bitmapRedoStack.clear()
                blurRedoStack.clear()
                workingBaseBitmap = redacted
                state = state.copy(blurStrokes = emptyList())
                onNotify("Privacy redaction applied — hold image to compare")
            } catch (e: Exception) {
                onNotify("Blur failed: ${e.message ?: "Error"}")
            } finally {
                isProcessingAi = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Scrim)
            .imePadding(),
    ) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Sleek minimal top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerLow)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .clickable(onClick = onRequestBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = AmoledPalette.OnSurface,
                    modifier = Modifier.size(18.dp),
                )
            }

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
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerLow)
                        .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                        .clickable { onShare(item) },
                    contentAlignment = Alignment.Center,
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
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            color = AmoledPalette.OnPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text("Save", style = MaterialTheme.typography.labelLarge, color = AmoledPalette.OnPrimary)
                    }
                }
            }
        }

        // Unobstructed, clean, centered AMOLED preview canvas sized EXACTLY to the photo's aspect ratio
        // so Erase / Privacy Blur / Draw / Crop coordinates map 1:1 to real bitmap pixels!
        val rawBaseAspect = when {
            workingBaseBitmap != null && workingBaseBitmap!!.height > 0 ->
                workingBaseBitmap!!.width.toFloat() / workingBaseBitmap!!.height.toFloat()
            loadedImageAspect > 0f -> loadedImageAspect
            item.width > 0 && item.height > 0 -> item.width.toFloat() / item.height.toFloat()
            else -> 1f
        }.coerceIn(0.35f, 3.0f)

        val canvasAspect = if (!isComparingOriginal && !item.isVideo && state.rotationDegrees % 180 != 0) {
            (1f / rawBaseAspect).coerceIn(0.35f, 3.0f)
        } else rawBaseAspect

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .aspectRatio(canvasAspect, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(AmoledRadius.Lg))
                    .background(Color(0xFF0A0A0A))
                    .border(
                        width = 1.dp,
                        color = if (isComparingOriginal) AmoledPalette.Primary.copy(alpha = 0.7f) else AmoledPalette.OutlineVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(AmoledRadius.Lg),
                    ),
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
                    if (!isComparingOriginal && workingBaseBitmap?.hasAlpha() == true) {
                        CheckerboardSurface(modifier = Modifier.fillMaxSize())
                    }

                    val imageModifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (!isComparingOriginal) {
                                rotationZ = state.rotationDegrees.toFloat()
                                scaleX = if (state.flipHorizontal) -1f else 1f
                                scaleY = if (state.flipVertical) -1f else 1f
                            }
                        }

                    val isAutoPortraitPreviewActive = !isComparingOriginal &&
                        state.activeTool == EditorTool.BLUR &&
                        state.privacyBlurMode == PrivacyBlurMode.AUTO_PORTRAIT &&
                        portraitPreviewBitmap != null &&
                        portraitPreviewBitmap?.isRecycled == false
                    val baseOverride = when {
                        isComparingOriginal -> null
                        isAutoPortraitPreviewActive -> portraitPreviewBitmap
                        else -> workingBaseBitmap
                    }
                    val activeFilter = if (isComparingOriginal) null else ColorFilter.colorMatrix(ColorMatrix(colorMatrixArray))

                    if (baseOverride != null) {
                        Image(
                            bitmap = baseOverride.asImageBitmap(),
                            contentDescription = item.displayName,
                            contentScale = ContentScale.FillBounds,
                            colorFilter = activeFilter,
                            modifier = imageModifier,
                        )
                    } else {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.FillBounds,
                            colorFilter = activeFilter,
                            onSuccess = { success ->
                                val d = success.result.drawable
                                if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                                    loadedImageAspect = d.intrinsicWidth.toFloat() / d.intrinsicHeight.toFloat()
                                }
                            },
                            modifier = imageModifier,
                        )
                    }

                    // Touch layer: Draw/Erase strokes OR press-and-hold Before/After compare
                    val touchModifier = when {
                        state.activeTool == EditorTool.DRAW -> Modifier.pointerInput(
                            state.activeTool, state.brushColor, state.brushStyle, state.brushWidthFraction,
                        ) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    activeStrokePoints.clear()
                                    activeStrokePoints.add(
                                        Offset((offset.x / size.width).coerceIn(0f, 1f), (offset.y / size.height).coerceIn(0f, 1f))
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activeStrokePoints.add(
                                        Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
                                    )
                                },
                                onDragEnd = {
                                    if (activeStrokePoints.size >= 2) {
                                        state = state.copy(
                                            strokes = state.strokes + EditorStroke(
                                                points = activeStrokePoints.toList(),
                                                color = state.brushColor,
                                                alpha = state.brushStyle.alpha,
                                                strokeWidthFraction = state.brushWidthFraction * state.brushStyle.widthMultiplier,
                                            )
                                        )
                                        drawRedoStack.clear()
                                    }
                                    activeStrokePoints.clear()
                                },
                            )
                        }

                        state.activeTool == EditorTool.BLUR && state.privacyBlurMode != PrivacyBlurMode.AUTO_PORTRAIT -> Modifier.pointerInput(state.activeTool, state.blurBrushWidthFraction) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    activeBlurPoints.clear()
                                    activeBlurPoints.add(
                                        Offset((offset.x / size.width).coerceIn(0f, 1f), (offset.y / size.height).coerceIn(0f, 1f))
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activeBlurPoints.add(
                                        Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
                                    )
                                },
                                onDragEnd = {
                                    if (activeBlurPoints.size >= 2) {
                                        state = state.copy(
                                            blurStrokes = state.blurStrokes + EditorStroke(
                                                points = activeBlurPoints.toList(),
                                                color = AmoledPalette.Primary,
                                                alpha = 0.45f,
                                                strokeWidthFraction = state.blurBrushWidthFraction,
                                            )
                                        )
                                        blurRedoStack.clear()
                                    }
                                    activeBlurPoints.clear()
                                },
                            )
                        }

                        state.activeTool == EditorTool.ERASE -> Modifier.pointerInput(state.activeTool, state.eraseBrushWidthFraction) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    activeErasePoints.clear()
                                    activeErasePoints.add(
                                        Offset((offset.x / size.width).coerceIn(0f, 1f), (offset.y / size.height).coerceIn(0f, 1f))
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activeErasePoints.add(
                                        Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
                                    )
                                },
                                onDragEnd = {
                                    if (activeErasePoints.size >= 2) {
                                        state = state.copy(
                                            eraseStrokes = state.eraseStrokes + EditorStroke(
                                                points = activeErasePoints.toList(),
                                                color = AmoledPalette.Error,
                                                alpha = 0.55f,
                                                strokeWidthFraction = state.eraseBrushWidthFraction,
                                            )
                                        )
                                        eraseRedoStack.clear()
                                    }
                                    activeErasePoints.clear()
                                },
                            )
                        }

                        else -> Modifier.pointerInput(hasUnsavedChanges) {
                            detectTapGestures(
                                onPress = {
                                    if (hasUnsavedChanges) {
                                        isComparingOriginal = true
                                        tryAwaitRelease()
                                        isComparingOriginal = false
                                    }
                                },
                            )
                        }
                    }

                    Canvas(modifier = Modifier.fillMaxSize().then(touchModifier)) {
                        if (!isComparingOriginal) {
                            fun drawSmoothStroke(points: List<Offset>, color: Color, alpha: Float, widthFrac: Float) {
                                if (points.size < 2) return
                                val path = Path().apply {
                                    moveTo(points.first().x * size.width, points.first().y * size.height)
                                    for (i in 1 until points.size - 1) {
                                        val c = points[i]
                                        val nxt = points[i + 1]
                                        quadraticTo(
                                            c.x * size.width, c.y * size.height,
                                            (c.x + nxt.x) * 0.5f * size.width, (c.y + nxt.y) * 0.5f * size.height,
                                        )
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

                            state.strokes.forEach { drawSmoothStroke(it.points, it.color, it.alpha, it.strokeWidthFraction) }
                            if (activeStrokePoints.size >= 2) {
                                drawSmoothStroke(activeStrokePoints, state.brushColor, state.brushStyle.alpha, state.brushWidthFraction * state.brushStyle.widthMultiplier)
                            }
                            if (state.privacyBlurMode != PrivacyBlurMode.AUTO_PORTRAIT) {
                                val blurPreviewColor = if (state.privacyBlurMode == PrivacyBlurMode.PIXELATE) AmoledPalette.Primary else Color(0xFFB388FF)
                                state.blurStrokes.forEach { drawSmoothStroke(it.points, blurPreviewColor, 0.55f, it.strokeWidthFraction) }
                                if (activeBlurPoints.size >= 2) {
                                    drawSmoothStroke(activeBlurPoints, blurPreviewColor, 0.55f, state.blurBrushWidthFraction)
                                }
                            }
                            state.eraseStrokes.forEach { drawSmoothStroke(it.points, AmoledPalette.Error, 0.55f, it.strokeWidthFraction) }
                            if (activeErasePoints.size >= 2) {
                                drawSmoothStroke(activeErasePoints, AmoledPalette.Error, 0.55f, state.eraseBrushWidthFraction)
                            }
                        }
                    }

                    if (!isComparingOriginal) {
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

                    if (isComparingOriginal) {
                        Text(
                            text = "ORIGINAL",
                            style = MonoSmTextStyle,
                            color = AmoledPalette.OnPrimary,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(CircleShape)
                                .background(AmoledPalette.Primary)
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }

                // Shared interactive Crop overlay for BOTH Photo and Video editors
                if (state.activeTool == EditorTool.CROP && !isComparingOriginal) {
                    InteractiveCropOverlay(
                        cropLeft = state.cropLeft,
                        cropTop = state.cropTop,
                        cropRight = state.cropRight,
                        cropBottom = state.cropBottom,
                        lockedRatio = state.cropPreset.ratio,
                        canvasAspect = canvasAspect,
                        onCropChange = { l, t, r, b ->
                            state = state.copy(cropLeft = l, cropTop = t, cropRight = r, cropBottom = b)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (isProcessingAi) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AmoledPalette.Scrim.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(color = AmoledPalette.Primary, strokeWidth = 2.5.dp)
                            Text(processingLabel, style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                        }
                    }
                }
            }
        }

        // Compact floating glass/AMOLED dock (zero bloated stacked cards)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(AmoledRadius.Lg))
                .background(AmoledPalette.SurfaceContainerLow.copy(alpha = 0.96f))
                .border(1.dp, AmoledPalette.OutlineVariant.copy(alpha = 0.7f), RoundedCornerShape(AmoledRadius.Lg))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedContent(
                targetState = state.activeTool,
                transitionSpec = {
                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith fadeOut(tween(100))
                },
                label = "editor_dock_panel",
            ) { activeTool ->
                when (activeTool) {
                    EditorTool.CROP -> CompactCropDock(
                        state = state,
                        imageAspect = canvasAspect,
                        onUpdate = { state = it },
                    )

                    EditorTool.ADJUST -> CompactAdjustDock(
                        state = state,
                        activeParam = activeAdjustParam,
                        onSelectParam = { activeAdjustParam = it },
                        onUpdate = { state = it },
                    )

                    EditorTool.TEXT -> CompactTextDock(
                        state = state,
                        onAddText = { showTextDialog = true },
                        onUpdate = { state = it },
                    )

                    EditorTool.DRAW -> CompactDrawDock(
                        state = state,
                        canRedo = drawRedoStack.isNotEmpty(),
                        sketchStyle = sketchStyle,
                        sketchPrompt = sketchPrompt,
                        isCloudConfigured = isCloudSketchReady,
                        preferCloud = preferCloudSketch,
                        onTogglePreferCloud = {
                            if (isCloudSketchReady) preferCloudSketch = !preferCloudSketch
                            else onNotify("Configure BYOK API in Settings → On-Device AI to use cloud")
                        },
                        onSelectSketchStyle = { sketchStyle = it },
                        onOpenPromptBar = { showSketchPromptBar = true },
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
                                state = state.copy(strokes = state.strokes + drawRedoStack.removeAt(drawRedoStack.lastIndex))
                            }
                        },
                        onClear = {
                            drawRedoStack.clear()
                            state = state.copy(strokes = emptyList())
                        },
                    )

                    EditorTool.BLUR -> CompactBlurDock(
                        isVideo = item.isVideo,
                        state = state,
                        canUndo = state.blurStrokes.isNotEmpty() || bitmapUndoStack.isNotEmpty(),
                        canRedo = blurRedoStack.isNotEmpty() || bitmapRedoStack.isNotEmpty(),
                        isSegmentingPortrait = isSegmentingPortrait,
                        portraitReady = portraitPreviewBitmap != null,
                        portraitEngineLabel = portraitEngineLabel,
                        onUpdate = { state = it },
                        onApplyBlur = ::applyPrivacyBlur,
                        onResetPortrait = ::resetAutoPortrait,
                        onUndo = {
                            if (state.blurStrokes.isNotEmpty()) {
                                blurRedoStack.add(state.blurStrokes.last())
                                state = state.copy(blurStrokes = state.blurStrokes.dropLast(1))
                            } else if (bitmapUndoStack.isNotEmpty()) {
                                bitmapRedoStack.add(workingBaseBitmap)
                                workingBaseBitmap = bitmapUndoStack.removeAt(bitmapUndoStack.lastIndex)
                            }
                        },
                        onRedo = {
                            if (blurRedoStack.isNotEmpty()) {
                                state = state.copy(blurStrokes = state.blurStrokes + blurRedoStack.removeAt(blurRedoStack.lastIndex))
                            } else if (bitmapRedoStack.isNotEmpty()) {
                                bitmapUndoStack.add(workingBaseBitmap)
                                workingBaseBitmap = bitmapRedoStack.removeAt(bitmapRedoStack.lastIndex)
                            }
                        },
                        onClear = {
                            if (state.privacyBlurMode == PrivacyBlurMode.AUTO_PORTRAIT) {
                                resetAutoPortrait()
                            } else {
                                blurRedoStack.clear()
                                state = state.copy(blurStrokes = emptyList())
                            }
                        },
                    )

                    EditorTool.ERASE -> CompactEraseDock(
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
                                state = state.copy(eraseStrokes = state.eraseStrokes + eraseRedoStack.removeAt(eraseRedoStack.lastIndex))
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

                    EditorTool.TRIM -> CompactTrimDock(item = item, state = state, onUpdate = { state = it })

                    EditorTool.AI -> CompactAiStrip(
                        isVideo = item.isVideo,
                        hasUndo = bitmapUndoStack.isNotEmpty(),
                        hasRedo = bitmapRedoStack.isNotEmpty(),
                        isCloudConfigured = isCloudSketchReady,
                        onAutoEnhance = ::triggerAutoEnhance,
                        onRemoveBg = ::triggerRemoveBg,
                        onCopySticker = { triggerStickerExtraction(PointF(0.5f, 0.5f)) },
                        onSketchAi = { state = state.copy(activeTool = EditorTool.DRAW) },
                        onSmartErase = { state = state.copy(activeTool = EditorTool.ERASE) },
                        onPrompt = { triggerPromptGenerator(0) },
                        onDocScan = ::triggerDocumentScan,
                        onUndoAi = {
                            bitmapRedoStack.add(workingBaseBitmap)
                            workingBaseBitmap = bitmapUndoStack.removeAt(bitmapUndoStack.lastIndex)
                        },
                        onRedoAi = {
                            bitmapUndoStack.add(workingBaseBitmap)
                            workingBaseBitmap = bitmapRedoStack.removeAt(bitmapRedoStack.lastIndex)
                        },
                    )
                }
            }

            // Sleek 8-tool bottom dock with crisp icons & active accent border
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorTool.entries.forEach { tool ->
                    val selected = state.activeTool == tool
                    val icon = when (tool) {
                        EditorTool.CROP -> Icons.Outlined.Crop
                        EditorTool.ADJUST -> Icons.Outlined.Tune
                        EditorTool.TEXT -> Icons.Outlined.TextFields
                        EditorTool.DRAW -> Icons.Outlined.Brush
                        EditorTool.BLUR -> Icons.Outlined.BlurOn
                        EditorTool.ERASE -> Icons.Outlined.AutoFixHigh
                        EditorTool.TRIM -> Icons.Outlined.ContentCut
                        EditorTool.AI -> Icons.Outlined.AutoAwesome
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) AmoledPalette.Primary.copy(alpha = 0.16f) else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (selected) AmoledPalette.Primary.copy(alpha = 0.55f) else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable { state = state.copy(activeTool = tool) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = tool.label,
                            tint = if (selected) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = tool.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = if (selected) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (showTextDialog) {
        FloatingTextInputBar(
            onDismiss = { showTextDialog = false },
            onConfirm = { text, font, sizeSp, color ->
                showTextDialog = false
                val overlay = EditorTextOverlay(
                    id = System.currentTimeMillis(),
                    text = text, font = font, sizeSp = sizeSp, color = color,
                )
                state = state.copy(textOverlays = state.textOverlays + overlay, selectedTextId = overlay.id)
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showSketchPromptBar) {
        FloatingSketchPromptBar(
            initialPrompt = sketchPrompt,
            isCloudMode = isCloudSketchReady && preferCloudSketch,
            onDismiss = { showSketchPromptBar = false },
            onDone = { updated ->
                sketchPrompt = updated
                showSketchPromptBar = false
            },
            onRender = { updated ->
                sketchPrompt = updated
                showSketchPromptBar = false
                triggerSketchRender()
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    } // end imePadding root Box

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
                    res?.onSuccess(onSaved)?.onFailure { onNotify("Save failed: ${it.message}") }
                }
            },
            onShare = {
                scope.launch {
                    val extractor = Phase2Registry.stickerExtractor as? OnDeviceStickerExtractor
                    extractor?.shareSticker(sticker)?.onFailure { onNotify("Share failed: ${it.message}") }
                    stickerPreview = null
                }
            },
        )
    }

    removeBgOutput?.let { output ->
        RemoveBgStudioDialog(
            originalUri = item.uri,
            cutout = output.bitmap,
            engineLabel = output.engineLabel,
            statusNote = output.note,
            onDismiss = { removeBgOutput = null },
            onApplyToCanvas = { composited ->
                bitmapUndoStack.add(workingBaseBitmap)
                bitmapRedoStack.clear()
                workingBaseBitmap = composited
                removeBgOutput = null
                onNotify("Cutout applied (${output.engineLabel}) — hold image to compare")
            },
            onSavePng = { composited ->
                scope.launch {
                    val res = Phase2Registry.backgroundRemover.exportTransparentPng(composited, item.displayName)
                    removeBgOutput = null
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
            isGenerating = isGeneratingPrompt,
            onDismiss = { generatedPrompts = null },
            onRegenerate = { customInstruction ->
                triggerPromptGenerator(promptVariationSeed + 1, customInstruction)
            },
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

@Composable
private fun CompactAdjustDock(
    state: EditorState,
    activeParam: AdjustParam,
    onSelectParam: (AdjustParam) -> Unit,
    onUpdate: (EditorState) -> Unit,
) {
    val activeValue = when (activeParam) {
        AdjustParam.BRIGHTNESS -> state.brightness
        AdjustParam.CONTRAST -> state.contrast
        AdjustParam.SATURATION -> state.saturation
        AdjustParam.TEMPERATURE -> state.temperature
    }
    val readout = when (activeParam) {
        AdjustParam.BRIGHTNESS, AdjustParam.TEMPERATURE -> String.format(Locale.US, "%+.2f", activeValue)
        AdjustParam.CONTRAST, AdjustParam.SATURATION -> String.format(Locale.US, "%.2f×", activeValue)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Filter preset pills row with soft edge padding
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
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
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                )
            }
        }

        // Single active adjustment parameter selector + Reset icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AdjustParam.entries.forEach { param ->
                    val selected = activeParam == param
                    Text(
                        text = param.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AmoledPalette.PrimaryContainer else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (selected) AmoledPalette.Primary.copy(alpha = 0.5f) else AmoledPalette.OutlineVariant,
                                shape = CircleShape,
                            )
                            .clickable { onSelectParam(param) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            IconButton(
                onClick = {
                    onUpdate(
                        state.copy(
                            activePreset = AdjustPreset.ORIGINAL,
                            brightness = 0f, contrast = 1f, saturation = 1f, temperature = 0f,
                        )
                    )
                },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Reset adjustments", tint = AmoledPalette.OnSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }

        // Single active slider with numeric readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Slider(
                value = activeValue,
                onValueChange = { v ->
                    onUpdate(
                        when (activeParam) {
                            AdjustParam.BRIGHTNESS -> state.copy(brightness = v)
                            AdjustParam.CONTRAST -> state.copy(contrast = v)
                            AdjustParam.SATURATION -> state.copy(saturation = v)
                            AdjustParam.TEMPERATURE -> state.copy(temperature = v)
                        }
                    )
                },
                valueRange = activeParam.range,
                colors = SliderDefaults.colors(
                    thumbColor = AmoledPalette.Primary,
                    activeTrackColor = AmoledPalette.Primary,
                    inactiveTrackColor = AmoledPalette.SurfaceContainerHigh,
                ),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = readout,
                style = MonoSmTextStyle,
                color = AmoledPalette.Primary,
                modifier = Modifier.width(48.dp),
            )
        }
    }
}

@Composable
private fun CompactAiStrip(
    isVideo: Boolean,
    hasUndo: Boolean,
    hasRedo: Boolean,
    isCloudConfigured: Boolean,
    onAutoEnhance: () -> Unit,
    onRemoveBg: () -> Unit,
    onCopySticker: () -> Unit,
    onSketchAi: () -> Unit,
    onSmartErase: () -> Unit,
    onPrompt: () -> Unit,
    onDocScan: () -> Unit,
    onUndoAi: () -> Unit,
    onRedoAi: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("AI Studio", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnSurface)
            Text(
                text = if (isCloudConfigured) "Local + Cloud BYOK" else "On-Device Local",
                style = MonoSmTextStyle.copy(fontSize = 10.sp),
                color = AmoledPalette.Primary,
            )
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isVideo) {
                    AiActionChip("Enhance", Icons.Outlined.AutoAwesome, highlighted = true, onClick = onAutoEnhance)
                    AiActionChip("Remove BG", Icons.Outlined.Palette, onClick = onRemoveBg)
                    AiActionChip("Sticker", Icons.Outlined.ContentCut, onClick = onCopySticker)
                    AiActionChip("Sketch AI", Icons.Outlined.Brush, onClick = onSketchAi)
                    AiActionChip("Erase", Icons.Outlined.AutoFixHigh, onClick = onSmartErase)
                    AiActionChip("Doc OCR", Icons.Outlined.DocumentScanner, onClick = onDocScan)
                }
                AiActionChip("Prompt", Icons.Outlined.AutoAwesome, onClick = onPrompt)
                if (hasUndo) AiActionChip("Undo", Icons.AutoMirrored.Outlined.Undo, onClick = onUndoAi)
                if (hasRedo) AiActionChip("Redo", Icons.AutoMirrored.Outlined.Redo, onClick = onRedoAi)
            }
            // Subtle fade scroll indicators on both edges so chips never look clipped
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(12.dp)
                    .height(34.dp)
                    .background(Brush.horizontalGradient(listOf(AmoledPalette.SurfaceContainerLow, Color.Transparent))),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(14.dp)
                    .height(34.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, AmoledPalette.SurfaceContainerLow))),
            )
        }
    }
}

@Composable
private fun AiActionChip(
    label: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (highlighted) AmoledPalette.Primary else AmoledPalette.PrimaryContainer)
            .border(
                width = 1.dp,
                color = if (highlighted) AmoledPalette.Primary else AmoledPalette.Primary.copy(alpha = 0.35f),
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlighted) AmoledPalette.OnPrimary else AmoledPalette.Primary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) AmoledPalette.OnPrimary else AmoledPalette.OnPrimaryContainer,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompactCropDock(
    state: EditorState,
    imageAspect: Float,
    onUpdate: (EditorState) -> Unit,
) {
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
                            val bounds = CropBoundsMath.centeredCropForAspect(preset.ratio, imageAspect)
                            onUpdate(state.copy(cropPreset = preset, cropLeft = bounds[0], cropTop = bounds[1], cropRight = bounds[2], cropBottom = bounds[3]))
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(
                onClick = { onUpdate(state.copy(rotationDegrees = (state.rotationDegrees + 90) % 360)) },
                modifier = Modifier.size(34.dp).clip(CircleShape).background(AmoledPalette.SurfaceContainerHigh),
            ) { Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotate", tint = AmoledPalette.Primary, modifier = Modifier.size(18.dp)) }
            IconButton(
                onClick = { onUpdate(state.copy(flipHorizontal = !state.flipHorizontal)) },
                modifier = Modifier.size(34.dp).clip(CircleShape).background(AmoledPalette.SurfaceContainerHigh),
            ) { Icon(Icons.Outlined.Flip, contentDescription = "Flip", tint = AmoledPalette.OnSurface, modifier = Modifier.size(18.dp)) }
            Text(
                text = "Reset",
                style = MaterialTheme.typography.labelSmall,
                color = AmoledPalette.OnSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .clickable { onUpdate(state.copy(cropPreset = CropPreset.FREE, cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f, rotationDegrees = 0, flipHorizontal = false, flipVertical = false)) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
            Text("${state.rotationDegrees}°", style = MonoSmTextStyle, color = AmoledPalette.Primary)
        }
    }
}

@Composable
private fun CompactTextDock(state: EditorState, onAddText: () -> Unit, onUpdate: (EditorState) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.clip(CircleShape).background(AmoledPalette.Primary).clickable(onClick = onAddText).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = AmoledPalette.OnPrimary, modifier = Modifier.size(16.dp))
            Text("Add Text", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnPrimary)
        }
        Text("${state.textOverlays.size} layer(s) · drag to move", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
        if (state.textOverlays.isNotEmpty()) {
            IconButton(
                onClick = {
                    val targetId = state.selectedTextId ?: state.textOverlays.last().id
                    onUpdate(state.copy(textOverlays = state.textOverlays.filterNot { it.id == targetId }))
                },
                modifier = Modifier.size(32.dp),
            ) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete text", tint = AmoledPalette.Error) }
        }
    }
}

@Composable
private fun CompactDrawDock(
    state: EditorState,
    canRedo: Boolean,
    sketchStyle: SketchStyle,
    sketchPrompt: String,
    isCloudConfigured: Boolean,
    preferCloud: Boolean,
    onTogglePreferCloud: () -> Unit,
    onSelectSketchStyle: (SketchStyle) -> Unit,
    onOpenPromptBar: () -> Unit,
    onRenderSketch: () -> Unit,
    onUpdate: (EditorState) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                BrushStyle.entries.forEach { style ->
                    val selected = state.brushStyle == style
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                            .clickable { onUpdate(state.copy(brushStyle = style)) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
                if (state.strokes.isNotEmpty()) {
                    Text(
                        text = "${state.strokes.size}",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                }
            }
            Row {
                IconButton(onClick = onUndo, enabled = state.strokes.isNotEmpty(), modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo", tint = if (state.strokes.isNotEmpty()) AmoledPalette.OnSurface else AmoledPalette.Outline, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo", tint = if (canRedo) AmoledPalette.OnSurface else AmoledPalette.Outline, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onClear, enabled = state.strokes.isNotEmpty(), modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear", tint = if (state.strokes.isNotEmpty()) AmoledPalette.Error else AmoledPalette.Outline, modifier = Modifier.size(16.dp))
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EditorState.ColorSwatches.forEach { swatch ->
                val selected = state.brushColor == swatch
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(if (selected) 2.dp else 1.dp, if (selected) AmoledPalette.Primary else AmoledPalette.Outline, CircleShape)
                        .clickable { onUpdate(state.copy(brushColor = swatch)) },
                )
            }
            Slider(
                value = state.brushWidthFraction,
                onValueChange = { onUpdate(state.copy(brushWidthFraction = it)) },
                valueRange = 0.005f..0.035f,
                colors = SliderDefaults.colors(thumbColor = AmoledPalette.Primary, activeTrackColor = AmoledPalette.Primary, inactiveTrackColor = AmoledPalette.SurfaceContainerHigh),
                modifier = Modifier.weight(1f).height(28.dp),
            )
        }
        // Horizontal style chips with generous inner scroll padding and edge fades so text is never clipped
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isCloudConfigured && preferCloud) "BYOK" else "Local",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCloudConfigured && preferCloud) AmoledPalette.OnPrimary else AmoledPalette.Primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isCloudConfigured && preferCloud) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                        .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.5f), CircleShape)
                        .clickable(onClick = onTogglePreferCloud)
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                )
                SketchStyle.entries.forEach { style ->
                    val selected = sketchStyle == style
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AmoledPalette.Primary else AmoledPalette.PrimaryContainer)
                            .clickable { onSelectSketchStyle(style) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(8.dp)
                    .height(28.dp)
                    .background(Brush.horizontalGradient(listOf(AmoledPalette.SurfaceContainerLow, Color.Transparent))),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(14.dp)
                    .height(28.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, AmoledPalette.SurfaceContainerLow))),
            )
        }
        // Compact clickable prompt bar that opens the floating keyboard-aware input bar directly above IME
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                    .clickable(onClick = onOpenPromptBar)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit style prompt",
                    tint = if (sketchPrompt.isBlank()) AmoledPalette.OnSurfaceVariant else AmoledPalette.Primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = sketchPrompt.ifBlank { "Optional style prompt..." },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (sketchPrompt.isBlank()) AmoledPalette.OnSurfaceVariant else AmoledPalette.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.Primary)
                    .clickable(onClick = onRenderSketch)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(
                    text = if (isCloudConfigured && preferCloud) "Cloud" else "Render",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmoledPalette.OnPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CompactBlurDock(
    isVideo: Boolean,
    state: EditorState,
    canUndo: Boolean,
    canRedo: Boolean,
    isSegmentingPortrait: Boolean,
    portraitReady: Boolean,
    portraitEngineLabel: String,
    onUpdate: (EditorState) -> Unit,
    onApplyBlur: () -> Unit,
    onResetPortrait: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
) {
    if (isVideo) {
        Text("Privacy Blur works on photos. Use Frame PNG in Viewer to blur a frame.", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
        return
    }
    val isAutoPortrait = state.privacyBlurMode == PrivacyBlurMode.AUTO_PORTRAIT
    val shortEngineLabel = remember(portraitEngineLabel) {
        when {
            portraitEngineLabel.contains("Selfie", ignoreCase = true) -> "Selfie AI"
            portraitEngineLabel.contains("DeepLab", ignoreCase = true) -> "DeepLab AI"
            portraitEngineLabel.contains("ML Kit", ignoreCase = true) -> "ML Kit AI"
            portraitEngineLabel.isNotBlank() -> portraitEngineLabel.take(14)
            else -> "AI Ready"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PrivacyBlurMode.entries.forEach { mode ->
                    val selected = state.privacyBlurMode == mode
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                            .clickable { onUpdate(state.copy(privacyBlurMode = mode)) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo", tint = if (canUndo) AmoledPalette.OnSurface else AmoledPalette.Outline, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo", tint = if (canRedo) AmoledPalette.OnSurface else AmoledPalette.Outline, modifier = Modifier.size(17.dp))
                }
                if (!isAutoPortrait) {
                    IconButton(onClick = onClear, enabled = state.blurStrokes.isNotEmpty(), modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear", tint = if (state.blurStrokes.isNotEmpty()) AmoledPalette.Error else AmoledPalette.Outline, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isAutoPortrait) {
                Text("Size", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.OnSurfaceVariant)
                Slider(
                    value = state.blurBrushWidthFraction,
                    onValueChange = { onUpdate(state.copy(blurBrushWidthFraction = it)) },
                    valueRange = 0.025f..0.11f,
                    colors = SliderDefaults.colors(thumbColor = AmoledPalette.Primary, activeTrackColor = AmoledPalette.Primary, inactiveTrackColor = AmoledPalette.SurfaceContainerHigh),
                    modifier = Modifier.weight(1f).height(26.dp),
                )
            }
            Text("Power", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.OnSurfaceVariant)
            Slider(
                value = state.blurIntensity,
                onValueChange = { onUpdate(state.copy(blurIntensity = it)) },
                valueRange = if (isAutoPortrait) 0.1f..1f else 0.2f..1f,
                colors = SliderDefaults.colors(thumbColor = AmoledPalette.Primary, activeTrackColor = AmoledPalette.Primary, inactiveTrackColor = AmoledPalette.SurfaceContainerHigh),
                modifier = Modifier.weight(if (isAutoPortrait) 1f else 0.8f).height(26.dp),
            )
            if (isAutoPortrait) {
                Text(
                    text = "${(state.blurIntensity * 100).toInt()}%",
                    style = MonoSmTextStyle,
                    color = AmoledPalette.Primary,
                )
            }
        }
        if (isAutoPortrait) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isSegmentingPortrait) {
                        CircularProgressIndicator(
                            color = AmoledPalette.Primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    Text(
                        text = when {
                            isSegmentingPortrait -> "Segmenting subject..."
                            portraitReady -> "$shortEngineLabel · Hold to compare"
                            else -> "Tap Reset to retry"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = AmoledPalette.OnSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onResetPortrait,
                    enabled = !isSegmentingPortrait && portraitReady,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp),
                ) {
                    Text("Reset", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.OnSurface, maxLines = 1)
                }
                Button(
                    onClick = onApplyBlur,
                    enabled = !isSegmentingPortrait && portraitReady,
                    colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp),
                ) {
                    Icon(Icons.Outlined.BlurOn, contentDescription = null, modifier = Modifier.size(14.dp))
                    Text(" Apply", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Brush faces, plates, or text to redact",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledPalette.OnSurfaceVariant,
                )
                Button(
                    onClick = onApplyBlur,
                    enabled = state.blurStrokes.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.BlurOn, contentDescription = null, modifier = Modifier.size(15.dp))
                    Text(" Apply", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun CompactEraseDock(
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
        Text("Magic Erase works on photos. Use Trim for videos.", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Brush", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.OnSurfaceVariant)
            Slider(
                value = state.eraseBrushWidthFraction,
                onValueChange = { onUpdate(state.copy(eraseBrushWidthFraction = it)) },
                valueRange = 0.02f..0.10f,
                colors = SliderDefaults.colors(thumbColor = AmoledPalette.Primary, activeTrackColor = AmoledPalette.Primary, inactiveTrackColor = AmoledPalette.SurfaceContainerHigh),
                modifier = Modifier.weight(1f).height(28.dp),
            )
            Text("${(state.eraseBrushWidthFraction * 1000).toInt()}px", style = MonoSmTextStyle, color = AmoledPalette.Primary)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo", tint = if (canUndo) AmoledPalette.OnSurface else AmoledPalette.Outline, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo", tint = if (canRedo) AmoledPalette.OnSurface else AmoledPalette.Outline, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onClear, enabled = state.eraseStrokes.isNotEmpty(), modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear", tint = if (state.eraseStrokes.isNotEmpty()) AmoledPalette.Error else AmoledPalette.Outline, modifier = Modifier.size(18.dp))
                }
            }
            Button(
                onClick = onApplyErase,
                enabled = state.eraseStrokes.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                Text(" Erase", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun CompactTrimDock(item: MediaItem, state: EditorState, onUpdate: (EditorState) -> Unit) {
    if (!item.isVideo) {
        Text("Open a video to use Trim. Lossless keyframe MP4 trimming is active for videos.", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
        return
    }
    val totalSec = (item.durationMs / 1000f).coerceAtLeast(1f)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Trim range", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnSurface)
            Text(
                text = String.format(Locale.US, "%.1fs – %.1fs", state.trimStartFraction * totalSec, state.trimEndFraction * totalSec),
                style = MonoSmTextStyle,
                color = AmoledPalette.Primary,
            )
        }
        RangeSlider(
            value = state.trimStartFraction..state.trimEndFraction,
            onValueChange = { r ->
                val s = r.start.coerceIn(0f, 0.95f)
                val e = r.endInclusive.coerceIn(s + 0.05f, 1f)
                onUpdate(state.copy(trimStartFraction = s, trimEndFraction = e))
            },
            colors = SliderDefaults.colors(thumbColor = AmoledPalette.Primary, activeTrackColor = AmoledPalette.Primary, inactiveTrackColor = AmoledPalette.SurfaceContainerHigh),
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
                quadTo(curr.x * width, curr.y * height, (curr.x + next.x) * 0.5f * width, (curr.y + next.y) * 0.5f * height)
            }
            lineTo(stroke.points.last().x * width, stroke.points.last().y * height)
        }
        paint.strokeWidth = (stroke.strokeWidthFraction * width).coerceAtLeast(10f)
        canvas.drawPath(path, paint)
    }
    return mask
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
                    CheckerboardSurface(modifier = Modifier.fillMaxSize())
                    Image(bitmap = sticker.bitmap.asImageBitmap(), contentDescription = "Sticker preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(12.dp))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onSave, modifier = Modifier.weight(1f)) { Text("Save PNG", color = AmoledPalette.Primary, maxLines = 1) }
                    OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) { Text("Share", color = AmoledPalette.OnSurface, maxLines = 1) }
                }
            }
        },
        confirmButton = {
            Button(onClick = onCopy, colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary)) { Text("Copy PNG") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = AmoledPalette.OnSurfaceVariant) }
        },
    )
}

@Composable
private fun InteractiveCropOverlay(
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float,
    lockedRatio: Float?,
    canvasAspect: Float,
    onCropChange: (Float, Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestL by rememberUpdatedState(cropLeft)
    val latestT by rememberUpdatedState(cropTop)
    val latestR by rememberUpdatedState(cropRight)
    val latestB by rememberUpdatedState(cropBottom)
    val latestRatio by rememberUpdatedState(lockedRatio)
    val latestAspect by rememberUpdatedState(canvasAspect)
    val latestOnChange by rememberUpdatedState(onCropChange)
    var activeHandle by remember { mutableStateOf<CropHandle?>(null) }

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { start ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val l = latestL * w
                    val t = latestT * h
                    val r = latestR * w
                    val b = latestB * h
                    val cornerRadius = 36.dp.toPx()
                    val edgeTol = 28.dp.toPx()

                    fun near(ax: Float, ay: Float): Boolean {
                        val dx = start.x - ax
                        val dy = start.y - ay
                        return dx * dx + dy * dy <= cornerRadius * cornerRadius
                    }

                    activeHandle = when {
                        near(l, t) -> CropHandle.TOP_LEFT
                        near(r, t) -> CropHandle.TOP_RIGHT
                        near(l, b) -> CropHandle.BOTTOM_LEFT
                        near(r, b) -> CropHandle.BOTTOM_RIGHT
                        start.y in (t - edgeTol)..(b + edgeTol) && kotlin.math.abs(start.x - l) <= edgeTol -> CropHandle.LEFT
                        start.y in (t - edgeTol)..(b + edgeTol) && kotlin.math.abs(start.x - r) <= edgeTol -> CropHandle.RIGHT
                        start.x in (l - edgeTol)..(r + edgeTol) && kotlin.math.abs(start.y - t) <= edgeTol -> CropHandle.TOP
                        start.x in (l - edgeTol)..(r + edgeTol) && kotlin.math.abs(start.y - b) <= edgeTol -> CropHandle.BOTTOM
                        start.x in l..r && start.y in t..b -> CropHandle.MOVE
                        else -> null
                    }
                },
                onDragEnd = { activeHandle = null },
                onDragCancel = { activeHandle = null },
                onDrag = { change, dragAmount ->
                    val handle = activeHandle ?: return@detectDragGestures
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val next = CropBoundsMath.dragCrop(
                        left = latestL,
                        top = latestT,
                        right = latestR,
                        bottom = latestB,
                        dx = dragAmount.x / w,
                        dy = dragAmount.y / h,
                        handle = handle,
                        lockedRatio = latestRatio,
                        imageAspect = latestAspect,
                    )
                    latestOnChange(next[0], next[1], next[2], next[3])
                },
            )
        },
    ) {
        val left = (cropLeft * size.width).coerceIn(0f, size.width)
        val top = (cropTop * size.height).coerceIn(0f, size.height)
        val right = (cropRight * size.width).coerceIn(left, size.width)
        val bottom = (cropBottom * size.height).coerceIn(top, size.height)
        val boxW = (right - left).coerceAtLeast(1f)
        val boxH = (bottom - top).coerceAtLeast(1f)

        // 1. Crisp darkened scrim outside crop box (4 solid rects work reliably over VideoView & Compose Image)
        val scrim = Color.Black.copy(alpha = 0.62f)
        if (top > 0f) drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, top))
        if (bottom < size.height) drawRect(scrim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
        if (left > 0f) drawRect(scrim, topLeft = Offset(0f, top), size = Size(left, boxH))
        if (right < size.width) drawRect(scrim, topLeft = Offset(right, top), size = Size(size.width - right, boxH))

        // 2. Rule-of-thirds grid strictly inside crop box
        val thirdW = boxW / 3f
        val thirdH = boxH / 3f
        val gridColor = Color.White.copy(alpha = if (activeHandle != null) 0.55f else 0.35f)
        for (i in 1..2) {
            drawLine(gridColor, Offset(left + thirdW * i, top), Offset(left + thirdW * i, bottom), strokeWidth = 1.dp.toPx())
            drawLine(gridColor, Offset(left, top + thirdH * i), Offset(right, top + thirdH * i), strokeWidth = 1.dp.toPx())
        }

        // 3. Bold bright crop border with thin dark halo for visibility on bright skies & white docs
        drawRect(
            color = Color.Black.copy(alpha = 0.5f),
            topLeft = Offset(left, top),
            size = Size(boxW, boxH),
            style = Stroke(width = 3.5.dp.toPx()),
        )
        drawRect(
            color = AmoledPalette.Primary,
            topLeft = Offset(left, top),
            size = Size(boxW, boxH),
            style = Stroke(width = 2.dp.toPx()),
        )

        // 4. Bold L-shaped corner drag handles
        val handleLen = minOf(24.dp.toPx(), boxW * 0.28f, boxH * 0.28f)
        val handleStroke = 4.dp.toPx()
        val handleColor = Color.White
        // Top-left
        drawLine(handleColor, Offset(left, top), Offset(left + handleLen, top), handleStroke, cap = StrokeCap.Round)
        drawLine(handleColor, Offset(left, top), Offset(left, top + handleLen), handleStroke, cap = StrokeCap.Round)
        // Top-right
        drawLine(handleColor, Offset(right - handleLen, top), Offset(right, top), handleStroke, cap = StrokeCap.Round)
        drawLine(handleColor, Offset(right, top), Offset(right, top + handleLen), handleStroke, cap = StrokeCap.Round)
        // Bottom-left
        drawLine(handleColor, Offset(left, bottom), Offset(left + handleLen, bottom), handleStroke, cap = StrokeCap.Round)
        drawLine(handleColor, Offset(left, bottom - handleLen), Offset(left, bottom), handleStroke, cap = StrokeCap.Round)
        // Bottom-right
        drawLine(handleColor, Offset(right - handleLen, bottom), Offset(right, bottom), handleStroke, cap = StrokeCap.Round)
        drawLine(handleColor, Offset(right, bottom - handleLen), Offset(right, bottom), handleStroke, cap = StrokeCap.Round)

        // 5. Crisp midpoint edge grip bars
        val edgeBarLen = minOf(22.dp.toPx(), boxW * 0.25f, boxH * 0.25f)
        val edgeStroke = 3.dp.toPx()
        val midX = (left + right) * 0.5f
        val midY = (top + bottom) * 0.5f
        drawLine(AmoledPalette.Primary, Offset(midX - edgeBarLen / 2f, top), Offset(midX + edgeBarLen / 2f, top), edgeStroke, cap = StrokeCap.Round)
        drawLine(AmoledPalette.Primary, Offset(midX - edgeBarLen / 2f, bottom), Offset(midX + edgeBarLen / 2f, bottom), edgeStroke, cap = StrokeCap.Round)
        drawLine(AmoledPalette.Primary, Offset(left, midY - edgeBarLen / 2f), Offset(left, midY + edgeBarLen / 2f), edgeStroke, cap = StrokeCap.Round)
        drawLine(AmoledPalette.Primary, Offset(right, midY - edgeBarLen / 2f), Offset(right, midY + edgeBarLen / 2f), edgeStroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun FloatingTextInputBar(
    onDismiss: () -> Unit,
    onConfirm: (String, EditorTextFont, Float, Color) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    var font by remember { mutableStateOf(EditorTextFont.BOLD_DISPLAY) }
    var sizeSp by remember { mutableFloatStateOf(24f) }
    var color by remember { mutableStateOf(AmoledPalette.Primary) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60L)
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AmoledPalette.SurfaceContainer.copy(alpha = 0.98f))
            .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.35f), RoundedCornerShape(topStart = AmoledRadius.Lg, topEnd = AmoledRadius.Lg))
            .clip(RoundedCornerShape(topStart = AmoledRadius.Lg, topEnd = AmoledRadius.Lg))
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                EditorTextFont.entries.forEach { candidate ->
                    val selected = font == candidate
                    Text(
                        text = candidate.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                            .clickable { font = candidate }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim(), font, sizeSp, color) },
                enabled = text.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.height(34.dp),
            ) {
                Text("Done", style = MaterialTheme.typography.labelMedium)
            }
        }

        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("Type text overlay...") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = { if (text.isNotBlank()) onConfirm(text.trim(), font, sizeSp, color) }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EditorState.ColorSwatches.forEach { swatch ->
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(if (color == swatch) 2.5.dp else 1.dp, if (color == swatch) AmoledPalette.Primary else AmoledPalette.Outline, CircleShape)
                        .clickable { color = swatch },
                )
            }
            Slider(
                value = sizeSp,
                onValueChange = { sizeSp = it },
                valueRange = 14f..48f,
                colors = SliderDefaults.colors(
                    thumbColor = AmoledPalette.Primary,
                    activeTrackColor = AmoledPalette.Primary,
                    inactiveTrackColor = AmoledPalette.SurfaceContainerHigh,
                ),
                modifier = Modifier.weight(1f).height(26.dp),
            )
            Text("${sizeSp.toInt()}sp", style = MonoSmTextStyle, color = AmoledPalette.Primary)
        }
    }
}

@Composable
private fun FloatingSketchPromptBar(
    initialPrompt: String,
    isCloudMode: Boolean,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
    onRender: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember(initialPrompt) { mutableStateOf(initialPrompt) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60L)
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AmoledPalette.SurfaceContainer.copy(alpha = 0.98f))
            .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.35f), RoundedCornerShape(topStart = AmoledRadius.Lg, topEnd = AmoledRadius.Lg))
            .clip(RoundedCornerShape(topStart = AmoledRadius.Lg, topEnd = AmoledRadius.Lg))
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
            Text(
                text = if (isCloudMode) "Cloud Style Prompt" else "Style Prompt",
                style = MaterialTheme.typography.labelLarge,
                color = AmoledPalette.OnSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { onDone(text.trim()) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text("Done", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.OnSurface)
                }
                Button(
                    onClick = { onRender(text.trim()) },
                    colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text(if (isCloudMode) "Cloud" else "Render", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("Describe the look, e.g. neon sunset reflections...") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone(text.trim()) }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
    }
}
