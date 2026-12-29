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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.amoled.gallery.data.CustomCollection
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.data.SmartCollectionsEngine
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
    onOpenCustomCollection: (CustomCollection) -> Unit,
    onOpenFaceCluster: (FaceCluster) -> Unit,
    onScanFaces: () -> Unit,
    onRenameFaceCluster: (clusterId: String, newName: String) -> Unit,
    onAddCustomCollection: (name: String, keyword: String) -> Unit,
    onRemoveCustomCollection: (CustomCollection) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FaceCluster?>(null) }

    val progress = state.faceScanProgress

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = AmoledSpacing.PageMargin,
            end = AmoledSpacing.PageMargin,
            top = AmoledSpacing.GutterSm,
            bottom = 112.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterMd),
    ) {
        // Real on-device People & Faces carousel
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text(
                            text = "${state.faceClusters.size} recognized",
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
                            text = "Scanning ${progress.processedCount}/${progress.totalCount} (${progress.engineLabel})",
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
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(AmoledPalette.PrimaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FaceRetouchingNatural,
                                contentDescription = null,
                                tint = AmoledPalette.OnPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Scan faces on-device",
                                style = MaterialTheme.typography.titleMedium,
                                color = AmoledPalette.OnSurface,
                            )
                            Text(
                                text = "Tap to group photos by people locally (ML Kit + offline fallback).",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.faceClusters, key = { it.id }) { cluster ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .width(64.dp)
                                    .combinedClickable(
                                        onClick = { onOpenFaceCluster(cluster) },
                                        onLongClick = { renameTarget = cluster },
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(AmoledPalette.SurfaceContainerHigh)
                                        .border(1.5.dp, AmoledPalette.Primary, CircleShape),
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
                                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                Text(
                                    text = "Scan",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmoledPalette.Primary,
                                )
                            }
                        }
                    }
                    Text(
                        text = "Tap a person to view photos · Long-press to rename",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                }
            }
        }

        // On This Day banner when enabled in Settings
        if (state.settings.onThisDayEnabled) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .background(AmoledPalette.SurfaceContainerLow)
                        .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("On this day", style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)
                        Text(
                            text = if (state.onThisDayCount > 0) {
                                "${state.onThisDayCount} memories from previous years"
                            } else {
                                "No memories from this date in previous years"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    }
                    Text(
                        text = "${state.onThisDayCount}",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                    )
                }
            }
        }

        // Built-in Smart Collections matching code.html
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
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = summary.type.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = AmoledPalette.OnSurface,
                        )
                        Text(
                            text = summary.trailingBadge ?: summary.count.toString(),
                            style = MonoSmTextStyle,
                            color = if (isTrash) AmoledPalette.OnErrorContainer else AmoledPalette.OnSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Custom user collections with add/remove support
        if (state.settings.customCollections.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Custom Collections",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmoledPalette.OnSurface,
                    )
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

        // "+ Add Collection" button
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .clickable { showAddDialog = true }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    tint = AmoledPalette.Primary,
                    modifier = Modifier.size(18.dp),
                )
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
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
        },
    )
}
