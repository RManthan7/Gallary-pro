package com.amoled.gallery.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.amoled.gallery.data.CustomCollection
import com.amoled.gallery.data.EventHighlight
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.data.SmartTag
import com.amoled.gallery.phase2.FaceCluster
import com.amoled.gallery.ui.GalleryUiState
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MemoriesScreen(
    state: GalleryUiState,
    onOpenSmartCollection: (SmartCollectionType) -> Unit,
    onOpenSmartTag: (SmartTag) -> Unit,
    onOpenEventHighlight: (EventHighlight) -> Unit,
    onOpenCustomCollection: (CustomCollection) -> Unit,
    onOpenFaceCluster: (FaceCluster) -> Unit,
    onOpenCleaner: () -> Unit,
    onOpenOcrSearch: () -> Unit = {},
    onScanOcr: () -> Unit,
    onScanFaces: () -> Unit,
    onReIndexFaces: () -> Unit,
    onRenameFaceCluster: (clusterId: String, newName: String) -> Unit,
    onMergeFaceClusters: (sourceId: String, targetId: String) -> Unit,
    onSetFaceClusterHidden: (clusterId: String, hidden: Boolean) -> Unit,
    onToggleShowHiddenPeople: () -> Unit,
    onAddCustomCollection: (name: String, keyword: String) -> Unit,
    onRemoveCustomCollection: (CustomCollection) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var managePersonTarget by remember { mutableStateOf<FaceCluster?>(null) }
    var renameTarget by remember { mutableStateOf<FaceCluster?>(null) }
    var mergeSource by remember { mutableStateOf<FaceCluster?>(null) }

    val progress = state.faceScanProgress
    val ocrProg = state.ocrProgress

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = AmoledSpacing.PageMargin,
            end = AmoledSpacing.PageMargin,
            top = 6.dp,
            bottom = 108.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // People & Faces carousel (rename / merge / hide)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "People & Faces",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmoledPalette.OnSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.hiddenFaceCount > 0) {
                            Text(
                                text = if (state.showHiddenPeople) "Hide (${state.hiddenFaceCount})" else "Hidden (${state.hiddenFaceCount})",
                                style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                                color = AmoledPalette.OnSurfaceVariant,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AmoledPalette.SurfaceContainerHigh)
                                    .clickable(onClick = onToggleShowHiddenPeople)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = "Re-index",
                            style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                            color = AmoledPalette.Primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AmoledPalette.PrimaryContainer)
                                .clickable(enabled = !progress.isRunning, onClick = onReIndexFaces)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        Text(
                            text = "${state.faceClusters.size}",
                            style = MonoSmTextStyle,
                            color = AmoledPalette.Primary,
                        )
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Scan faces now",
                            tint = AmoledPalette.Primary,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !progress.isRunning, onClick = onScanFaces),
                        )
                    }
                }

                if (progress.isRunning && progress.totalCount > 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { (progress.processedCount.toFloat() / progress.totalCount).coerceIn(0f, 1f) },
                            color = AmoledPalette.Primary,
                            trackColor = AmoledPalette.SurfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Scanning faces ${progress.processedCount}/${progress.totalCount} (${progress.engineLabel})",
                            style = MonoSmTextStyle,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    }
                }

                if (state.faceClusters.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Md))
                            .background(AmoledPalette.SurfaceContainerLow)
                            .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                            .clickable(onClick = onScanFaces)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(AmoledPalette.PrimaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FaceRetouchingNatural,
                                contentDescription = null,
                                tint = AmoledPalette.OnPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Scan faces on-device", style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)
                            Text(
                                text = "Group photos locally with ML Kit + offline fallback.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.faceClusters, key = { it.id }) { cluster ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .width(64.dp)
                                    .alpha(if (cluster.isHidden) 0.5f else 1f)
                                    .combinedClickable(
                                        onClick = { onOpenFaceCluster(cluster) },
                                        onLongClick = { managePersonTarget = cluster },
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(AmoledPalette.SurfaceContainerHigh)
                                        .border(
                                            width = 1.5.dp,
                                            color = if (cluster.isHidden) AmoledPalette.Outline else AmoledPalette.Primary,
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val avatarModel = cluster.cropPath?.let { File(it) } ?: cluster.coverUri
                                    if (avatarModel != null) {
                                        AsyncImage(
                                            model = avatarModel,
                                            contentDescription = cluster.displayName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Text(
                                            text = cluster.displayName.take(1).uppercase(),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = AmoledPalette.OnSurface,
                                        )
                                    }
                                    if (cluster.isHidden) {
                                        Icon(
                                            imageVector = Icons.Outlined.VisibilityOff,
                                            contentDescription = "Hidden",
                                            tint = AmoledPalette.OnSurface,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(AmoledPalette.Scrim.copy(alpha = 0.8f))
                                                .padding(2.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = cluster.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledPalette.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${cluster.itemUris.size}",
                                    style = MonoSmTextStyle,
                                    color = AmoledPalette.OnSurfaceVariant,
                                )
                            }
                        }
                        item {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .width(64.dp)
                                    .clickable {
                                        if (!progress.isRunning) onScanFaces()
                                        else onNotify("Scan already running")
                                    },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(AmoledPalette.PrimaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = "Rescan",
                                        tint = AmoledPalette.OnPrimaryContainer,
                                    )
                                }
                                Text("Scan", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.Primary)
                            }
                        }
                    }
                    Text(
                        text = "Tap to view · Long-press to rename, merge, or hide",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                }
            }
        }

        // Quick AI Tools: Duplicate/Blurry Cleaner & OCR Text Search Index
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiToolCard(
                    icon = Icons.Outlined.CleaningServices,
                    title = "Cleaner",
                    subtitle = if (state.cleanerProgress.isRunning) {
                        "Scanning..."
                    } else if (state.cleanerReport.totalFlaggedCount > 0) {
                        "${state.cleanerReport.totalFlaggedCount} flagged"
                    } else {
                        "Dups & blurry"
                    },
                    onClick = onOpenCleaner,
                    modifier = Modifier.weight(1f),
                )
                AiToolCard(
                    icon = Icons.Outlined.DocumentScanner,
                    title = "OCR Search",
                    subtitle = if (ocrProg.isRunning) {
                        "${ocrProg.processedCount}/${ocrProg.totalCount}"
                    } else {
                        "${state.ocrIndexedCount} indexed"
                    },
                    onClick = onOpenOcrSearch,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (ocrProg.isRunning && ocrProg.totalCount > 0) {
            item {
                LinearProgressIndicator(
                    progress = { (ocrProg.processedCount.toFloat() / ocrProg.totalCount).coerceIn(0f, 1f) },
                    color = AmoledPalette.Primary,
                    trackColor = AmoledPalette.SurfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Optional Smart Album Tags (Receipts, Screenshots, Documents) powered by metadata + OCR
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Smart Tags",
                    style = MaterialTheme.typography.titleMedium,
                    color = AmoledPalette.OnSurface,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.smartTags, key = { it.tag.id }) { summary ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AmoledPalette.SurfaceContainerHigh)
                                .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.35f), CircleShape)
                                .clickable { onOpenSmartTag(summary.tag) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = summary.tag.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = AmoledPalette.OnSurface,
                            )
                            Text(
                                text = "${summary.count}",
                                style = MonoSmTextStyle,
                                color = AmoledPalette.Primary,
                            )
                        }
                    }
                }
            }
        }

        // Auto-grouped Trip & Event Highlights
        if (state.eventHighlights.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Highlights & Trips",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmoledPalette.OnSurface,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.eventHighlights, key = { it.id }) { highlight ->
                            Box(
                                modifier = Modifier
                                    .width(170.dp)
                                    .clip(RoundedCornerShape(AmoledRadius.Md))
                                    .background(AmoledPalette.SurfaceContainer)
                                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.25f), RoundedCornerShape(AmoledRadius.Md))
                                    .clickable { onOpenEventHighlight(highlight) },
                            ) {
                                Column {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .size(width = 170.dp, height = 88.dp)
                                            .background(AmoledPalette.SurfaceContainerHigh),
                                    ) {
                                        if (highlight.coverUriString != null) {
                                            AsyncImage(
                                                model = android.net.Uri.parse(highlight.coverUriString),
                                                contentDescription = highlight.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = highlight.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = AmoledPalette.OnSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = highlight.subtitle,
                                            style = MonoSmTextStyle,
                                            color = AmoledPalette.OnSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // On This Day banner when enabled
        if (state.settings.onThisDayEnabled) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .background(AmoledPalette.SurfaceContainerLow)
                        .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("On this day", style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)
                        Text(
                            text = if (state.onThisDayCount > 0) {
                                "${state.onThisDayCount} memories from previous years"
                            } else {
                                "No memories from this date yet"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    }
                    Text(text = "${state.onThisDayCount}", style = MonoSmTextStyle, color = AmoledPalette.Primary)
                }
            }
        }

        // Existing Smart Collections (unchanged!)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Smart Collections",
                    style = MaterialTheme.typography.titleMedium,
                    color = AmoledPalette.OnSurface,
                )
                state.smartCollections.forEach { summary ->
                    val isTrash = summary.type == SmartCollectionType.TRASH
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Md))
                            .background(
                                if (isTrash) AmoledPalette.ErrorContainer.copy(alpha = 0.5f)
                                else AmoledPalette.SurfaceContainer
                            )
                            .clickable { onOpenSmartCollection(summary.type) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = summary.type.title, style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                        Text(
                            text = summary.trailingBadge ?: summary.count.toString(),
                            style = MonoSmTextStyle,
                            color = if (isTrash) AmoledPalette.OnErrorContainer else AmoledPalette.OnSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Custom user collections
        if (state.settings.customCollections.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "Custom Collections", style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)
                    state.settings.customCollections.forEach { collection ->
                        val count = remember(state.allMedia, state.settings, collection) {
                            SmartCollectionsEngine.itemsForCustomCollection(collection, state.allMedia, state.settings).size
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AmoledRadius.Md))
                                .background(AmoledPalette.SurfaceContainer)
                                .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                                .clickable { onOpenCustomCollection(collection) }
                                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(collection.name, style = MaterialTheme.typography.bodyLarge, color = AmoledPalette.OnSurface)
                                Text(
                                    text = "Custom · matches \"${collection.keyword}\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledPalette.OnSurfaceVariant,
                                )
                            }
                            Text(
                                text = "$count",
                                style = MonoSmTextStyle,
                                color = AmoledPalette.Primary,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                            IconButton(onClick = { onRemoveCustomCollection(collection) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Remove collection",
                                    tint = AmoledPalette.OnSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .clickable { showAddDialog = true }
                    .padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = AmoledPalette.Primary, modifier = Modifier.size(18.dp))
                Text(
                    text = " Add Collection",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmoledPalette.Primary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    if (showAddDialog) {
        AddCollectionDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, keyword ->
                showAddDialog = false
                onAddCustomCollection(name, keyword)
            },
        )
    }

    managePersonTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { managePersonTarget = null },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text(target.displayName, color = AmoledPalette.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${target.itemUris.size} photo(s) in this cluster",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                    HorizontalDivider(color = AmoledPalette.OutlineVariant)
                    Text(
                        text = "Rename person",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AmoledPalette.OnSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Sm))
                            .clickable {
                                managePersonTarget = null
                                renameTarget = target
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                    )
                    if (state.faceClusters.size >= 2) {
                        Text(
                            text = "Merge with another person...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = AmoledPalette.Primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AmoledRadius.Sm))
                                .clickable {
                                    managePersonTarget = null
                                    mergeSource = target
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                        )
                    }
                    Text(
                        text = if (target.isHidden) "Show in People carousel" else "Hide from People carousel",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AmoledPalette.OnSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Sm))
                            .clickable {
                                managePersonTarget = null
                                onSetFaceClusterHidden(target.id, !target.isHidden)
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { managePersonTarget = null }) {
                    Text("Close", color = AmoledPalette.OnSurfaceVariant)
                }
            },
        )
    }

    renameTarget?.let { target ->
        RenamePersonDialog(
            currentName = target.displayName,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameFaceCluster(target.id, newName)
            },
        )
    }

    mergeSource?.let { src ->
        val candidates = state.faceClusters.filter { it.id != src.id }
        AlertDialog(
            onDismissRequest = { mergeSource = null },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Merge \"${src.displayName}\" into...", color = AmoledPalette.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    candidates.forEach { dst ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AmoledRadius.Sm))
                                .background(AmoledPalette.SurfaceContainerHigh)
                                .clickable {
                                    mergeSource = null
                                    onMergeFaceClusters(src.id, dst.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(dst.displayName, color = AmoledPalette.OnSurface)
                            Text("${dst.itemUris.size}", style = MonoSmTextStyle, color = AmoledPalette.Primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mergeSource = null }) {
                    Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
                }
            },
        )
    }
}

@Composable
private fun AiToolCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(AmoledRadius.Md))
            .background(AmoledPalette.SurfaceContainer)
            .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(AmoledPalette.PrimaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = AmoledPalette.OnPrimaryContainer, modifier = Modifier.size(18.dp))
        }
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface, maxLines = 1)
            Text(subtitle, style = MonoSmTextStyle, color = AmoledPalette.Primary, maxLines = 1)
        }
    }
}

@Composable
private fun RenamePersonDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = { Text("Rename Person", color = AmoledPalette.OnSurface) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
        },
    )
}

@Composable
private fun AddCollectionDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, keyword: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = { Text("New Collection", color = AmoledPalette.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Collection name (e.g. Trips)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text("Folder / filename keyword (optional)") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onAdd(name, keyword) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
        },
    )
}
