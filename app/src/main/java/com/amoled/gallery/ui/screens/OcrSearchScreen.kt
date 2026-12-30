package com.amoled.gallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.amoled.gallery.data.GallerySettings
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.data.SmartTag
import com.amoled.gallery.data.SmartTagSummary
import com.amoled.gallery.phase2.OcrScanProgress
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle

@Composable
fun OcrSearchScreen(
    allMedia: List<MediaItem>,
    settings: GallerySettings,
    ocrMap: Map<String, String>,
    ocrProgress: OcrScanProgress,
    smartTags: List<SmartTagSummary>,
    onBack: () -> Unit,
    onReIndex: () -> Unit,
    onCancelScan: () -> Unit,
    onOpenTag: (SmartTag) -> Unit,
    onTapItem: (MediaItem, List<MediaItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf<SmartTag?>(null) }

    val matchingItems = remember(allMedia, settings, ocrMap, query, selectedTag) {
        val q = query.trim().lowercase()
        val base = if (selectedTag != null) {
            SmartCollectionsEngine.itemsForSmartTag(selectedTag!!, allMedia, settings, ocrMap)
        } else {
            allMedia.filter { item ->
                !item.isVideo && !SmartCollectionsEngine.isTrashed(item, settings) &&
                    (!settings.hiddenAlbumIds.contains(item.bucketId) || settings.showHiddenAlbums)
            }
        }
        val filtered = base.mapNotNull { item ->
            val ocrText = ocrMap[item.uriString].orEmpty()
            val matches = when {
                q.isNotEmpty() -> ocrText.contains(q) ||
                    item.displayName.lowercase().contains(q) ||
                    item.bucketName.lowercase().contains(q)
                selectedTag != null -> true
                else -> ocrText.isNotBlank()
            }
            if (matches) item to ocrText else null
        }
        filtered
    }

    val mediaListForViewer = remember(matchingItems) { matchingItems.map { it.first } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Surface),
    ) {
        // Header with Back, Title, and small Re-index icon
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AmoledSpacing.PageMargin, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainer)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = AmoledPalette.OnSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "OCR Search",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmoledPalette.OnSurface,
                )
                Text(
                    text = if (ocrProgress.isRunning) {
                        "Indexing ${ocrProgress.processedCount}/${ocrProgress.totalCount} in background"
                    } else {
                        "${ocrMap.size} scanned · ${matchingItems.size} matches"
                    },
                    style = MonoSmTextStyle,
                    color = AmoledPalette.OnSurfaceVariant,
                )
            }
            if (ocrProgress.isRunning) {
                Text(
                    text = "Stop",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmoledPalette.Error,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.ErrorContainer.copy(alpha = 0.65f))
                        .clickable(onClick = onCancelScan)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.PrimaryContainer)
                        .clickable(onClick = onReIndex),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Re-index OCR",
                        tint = AmoledPalette.OnPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (ocrProgress.isRunning && ocrProgress.totalCount > 0) {
            LinearProgressIndicator(
                progress = { (ocrProgress.processedCount.toFloat() / ocrProgress.totalCount).coerceIn(0f, 1f) },
                color = AmoledPalette.Primary,
                trackColor = AmoledPalette.SurfaceContainerHigh,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AmoledSpacing.PageMargin)
                    .height(4.dp)
                    .clip(CircleShape),
            )
        }

        // Instant inline search bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AmoledSpacing.PageMargin, vertical = 10.dp)
                .clip(CircleShape)
                .background(AmoledPalette.SurfaceContainerHigh)
                .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.35f), CircleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Search, null, tint = AmoledPalette.Primary, modifier = Modifier.size(18.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search text inside screenshots, receipts, notes...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmoledPalette.OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = AmoledPalette.OnSurface),
                    cursorBrush = SolidColor(AmoledPalette.Primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Clear",
                    tint = AmoledPalette.OnSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { query = "" },
                )
            }
        }

        // Smart Tags filter row (All Text, Screenshots, Receipts, Documents)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = AmoledSpacing.PageMargin, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TagChip(
                label = "All Text",
                count = ocrMap.values.count { it.isNotBlank() },
                selected = selectedTag == null,
                onClick = { selectedTag = null },
            )
            smartTags.forEach { summary ->
                TagChip(
                    label = summary.tag.title,
                    count = summary.count,
                    selected = selectedTag == summary.tag,
                    onClick = {
                        selectedTag = if (selectedTag == summary.tag) null else summary.tag
                    },
                )
            }
        }

        if (matchingItems.isEmpty()) {
            EmptyGalleryState(
                title = when {
                    query.isNotBlank() -> "No text matches \"$query\""
                    ocrMap.isEmpty() -> "No text indexed yet"
                    else -> "No text-bearing photos found"
                },
                description = "Background OCR indexing scans screenshots, notes, and receipts locally. Tap the refresh icon above to index new photos.",
                actionLabel = if (!ocrProgress.isRunning && ocrMap.isEmpty()) "Start OCR Indexing" else null,
                onAction = if (!ocrProgress.isRunning && ocrMap.isEmpty()) onReIndex else null,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AmoledSpacing.PageMargin,
                    end = AmoledSpacing.PageMargin,
                    top = 8.dp,
                    bottom = 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(matchingItems, key = { it.first.uriString }) { (item, ocrText) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Md))
                            .background(AmoledPalette.SurfaceContainerLow)
                            .border(0.5.dp, AmoledPalette.OutlineVariant.copy(alpha = 0.5f), RoundedCornerShape(AmoledRadius.Md))
                            .clickable { onTapItem(item, mediaListForViewer) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(AmoledRadius.Sm))
                                .background(AmoledPalette.SurfaceContainerHigh),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = AmoledPalette.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = ocrText.ifBlank { item.bucketName },
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.DocumentScanner,
                            contentDescription = null,
                            tint = AmoledPalette.Primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TagChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
        )
        Text(
            text = count.toString(),
            style = MonoSmTextStyle,
            color = if (selected) AmoledPalette.OnPrimary.copy(alpha = 0.85f) else AmoledPalette.Primary,
        )
    }
}
