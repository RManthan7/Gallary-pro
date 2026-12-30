package com.amoled.gallery.ui.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.amoled.gallery.phase2.CutoutBackdrop
import com.amoled.gallery.phase2.DocumentScanResult
import com.amoled.gallery.phase2.GeneratedPrompts
import com.amoled.gallery.phase2.OnDeviceSegmenter
import com.amoled.gallery.phase2.SketchRenderResult
import com.amoled.gallery.ui.theme.AccentPresets
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle

@Composable
fun CheckerboardSurface(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cell = 12.dp.toPx()
        val cols = (size.width / cell).toInt() + 1
        val rows = (size.height / cell).toInt() + 1
        val light = Color(0xFF2D2D2D)
        val dark = Color(0xFF1A1A1A)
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
fun RemoveBgStudioDialog(
    originalUri: Uri,
    cutout: Bitmap,
    engineLabel: String = "On-Device AI",
    statusNote: String? = null,
    onDismiss: () -> Unit,
    onApplyToCanvas: (Bitmap) -> Unit,
    onSavePng: (Bitmap) -> Unit,
) {
    var selectedBackdrop by remember { mutableStateOf(CutoutBackdrop.TRANSPARENT) }
    var splitFraction by remember { mutableFloatStateOf(0.55f) }
    var containerWidthPx by remember { mutableFloatStateOf(1f) }

    val previewBitmap = remember(cutout, selectedBackdrop) {
        OnDeviceSegmenter.compositeWithBackdrop(cutout, selectedBackdrop)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Remove BG Studio", color = AmoledPalette.OnSurface, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = engineLabel,
                    style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                    color = AmoledPalette.Primary,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!statusNote.isNullOrBlank()) {
                    Text(
                        text = statusNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.45f), RoundedCornerShape(AmoledRadius.Md))
                        .onSizeChanged { containerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                splitFraction = (splitFraction + dragAmount / containerWidthPx).coerceIn(0.05f, 0.95f)
                            }
                        },
                ) {
                    CheckerboardSurface(modifier = Modifier.fillMaxSize())
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Cutout preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                    // Clip full-size BEFORE image precisely via clipRect so it NEVER shifts or squishes!
                    AsyncImage(
                        model = originalUri,
                        contentDescription = "Original photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp)
                            .drawWithContent {
                                clipRect(right = size.width * splitFraction) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                    )
                    Box(
                        modifier = Modifier.fillMaxHeight().fillMaxWidth(splitFraction),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(AmoledPalette.Primary))
                    }
                    Text(
                        text = "BEFORE",
                        style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = AmoledPalette.OnSurface,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(CircleShape)
                            .background(AmoledPalette.Scrim.copy(alpha = 0.72f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Text(
                        text = "AFTER",
                        style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = AmoledPalette.Primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(CircleShape)
                            .background(AmoledPalette.Scrim.copy(alpha = 0.72f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CutoutBackdrop.entries.forEach { backdrop ->
                        val selected = selectedBackdrop == backdrop
                        Text(
                            text = backdrop.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                                .clickable { selectedBackdrop = backdrop }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSavePng(previewBitmap) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Save PNG") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onApplyToCanvas(previewBitmap) }) {
                    Text("Edit", color = AmoledPalette.Primary)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
                }
            }
        },
    )
}

@Composable
fun SketchResultDialog(
    result: SketchRenderResult,
    onDismiss: () -> Unit,
    onApplyToCanvas: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Sketch Rendered", color = AmoledPalette.OnSurface, style = MaterialTheme.typography.titleLarge)
                Text(text = result.sourceLabel, style = MonoSmTextStyle, color = AmoledPalette.Primary)
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.Scrim)
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.45f), RoundedCornerShape(AmoledRadius.Md)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = result.bitmap.asImageBitmap(),
                    contentDescription = "Rendered sketch result",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onApplyToCanvas,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Discard", color = AmoledPalette.OnSurfaceVariant) }
        },
    )
}

@Composable
fun PromptGeneratorDialog(
    prompts: GeneratedPrompts,
    onDismiss: () -> Unit,
    onRegenerate: () -> Unit,
    onCopied: (String) -> Unit,
) {
    val context = LocalContext.current
    var tabIndex by remember { mutableIntStateOf(1) }
    val activeText = when (tabIndex) {
        0 -> prompts.shortPrompt
        1 -> prompts.detailedPrompt
        2 -> prompts.stylizedPrompt
        else -> prompts.jsonPrompt
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Image Prompt", color = AmoledPalette.OnSurface, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = prompts.engineLabel,
                        style = MonoSmTextStyle.copy(fontSize = 10.sp),
                        color = AmoledPalette.Primary,
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.PrimaryContainer)
                        .clickable(onClick = onRegenerate)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Regenerate", tint = AmoledPalette.Primary, modifier = Modifier.size(14.dp))
                    Text("Regen", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.Primary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("Short", "Detailed", "Stylized", "JSON").forEachIndexed { idx, label ->
                        val selected = tabIndex == idx
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                                .clickable { tabIndex = idx }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                // Semantic detected labels (ML Kit Image Labeling + Face + Aspect)
                if (prompts.tags.isNotEmpty() && tabIndex != 3) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        prompts.tags.forEach { tag ->
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = AmoledPalette.Primary,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AmoledPalette.PrimaryContainer.copy(alpha = 0.7f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                // Real measured dominant color swatches (names in prose tabs, hex/% in JSON tab)
                if (prompts.swatches.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        prompts.swatches.forEach { swatch ->
                            val dotColor = AccentPresets.parseHexOrNull(swatch.hex) ?: AmoledPalette.Primary
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AmoledPalette.SurfaceContainerHigh)
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                        .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                                )
                                Text(
                                    text = if (tabIndex == 3) "${swatch.hex} ${swatch.sharePercent}%" else swatch.name,
                                    style = if (tabIndex == 3) MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize) else MaterialTheme.typography.labelSmall,
                                    color = AmoledPalette.OnSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.SurfaceContainerLow)
                        .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Sm))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = activeText,
                            style = if (tabIndex == 3) MonoSmTextStyle else MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Gallary Prompt", activeText))
                    onCopied("Prompt copied to clipboard")
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Copy") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = AmoledPalette.OnSurfaceVariant) }
        },
    )
}

@Composable
fun DocumentScanDialog(
    result: DocumentScanResult,
    onDismiss: () -> Unit,
    onSaveCropped: (Bitmap) -> Unit,
    onCopied: (String) -> Unit,
) {
    val context = LocalContext.current
    var enhanceMode by remember { mutableStateOf(com.amoled.gallery.phase2.DocEnhanceMode.MAGIC_COLOR) }
    val preview = when (enhanceMode) {
        com.amoled.gallery.phase2.DocEnhanceMode.ORIGINAL -> result.croppedBitmap
        com.amoled.gallery.phase2.DocEnhanceMode.MAGIC_COLOR -> result.magicColorBitmap
        com.amoled.gallery.phase2.DocEnhanceMode.BW_CRISP -> result.enhancedBwBitmap
    }

    fun copyText(label: String, text: String) {
        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText(label, text))
        onCopied("Copied to clipboard")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI Document Scan", color = AmoledPalette.OnSurface, style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.amoled.gallery.phase2.DocEnhanceMode.entries.forEach { mode ->
                        val selected = enhanceMode == mode
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                                .clickable { enhanceMode = mode }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.Scrim)
                        .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Sm)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "Deskewed document preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                }
                Text(
                    text = "${result.detectedBoundsFraction} · ${result.extractedLines.size} line(s)",
                    style = MonoSmTextStyle,
                    color = if (result.wasDeskewed) AmoledPalette.Primary else AmoledPalette.OnSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.SurfaceContainerLow)
                        .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Sm))
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                ) {
                    if (result.extractedLines.isEmpty()) {
                        Text(
                            text = result.extractedText.ifBlank { "No text recognized in this crop." },
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            result.extractedLines.forEachIndexed { idx, line ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { copyText("OCR Line", line) }
                                        .padding(vertical = 3.dp, horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmoledPalette.OnSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy line",
                                        tint = AmoledPalette.Primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                if (idx < result.extractedLines.lastIndex) {
                                    HorizontalDivider(color = AmoledPalette.OutlineVariant.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
                if (result.extractedText.isNotBlank()) {
                    OutlinedButton(
                        onClick = { copyText("Gallary OCR Text", result.extractedText) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Copy All Text", color = AmoledPalette.Primary)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveCropped(preview) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Save Crop") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = AmoledPalette.OnSurfaceVariant) }
        },
    )
}
