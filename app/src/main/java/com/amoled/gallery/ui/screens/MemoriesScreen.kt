package com.amoled.gallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.amoled.gallery.data.CustomCollection
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.data.SmartCollectionsEngine
import com.amoled.gallery.phase2.Phase2Registry
import com.amoled.gallery.ui.GalleryUiState
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle

@Composable
fun MemoriesScreen(
    state: GalleryUiState,
    onOpenSmartCollection: (SmartCollectionType) -> Unit,
    onOpenCustomCollection: (CustomCollection) -> Unit,
    onAddCustomCollection: (name: String, keyword: String) -> Unit,
    onRemoveCustomCollection: (CustomCollection) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    val faceEngineAvailable = Phase2Registry.faceGroupingEngine.isAvailable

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
        // People & Faces row wired to Phase 2 FaceGroupingEngine stub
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
                    Text(
                        text = if (faceEngineAvailable) "Active" else "Phase 2 stub",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.Primary,
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val placeholders = listOf("M" to "Maya", "L" to "Liam", "A" to "Aria", "N" to "Noah")
                    items(placeholders) { (initial, name) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable {
                                onNotify("Face grouping runs in Phase 2 (stub interface ready)")
                            },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(AmoledPalette.SurfaceContainerHigh)
                                    .border(
                                        width = 1.dp,
                                        color = if (initial == "M") AmoledPalette.Primary else AmoledPalette.OutlineVariant,
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = initial,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmoledPalette.OnSurface,
                                )
                            }
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }
                    }
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable {
                                onNotify("Auto-group Faces uses Phase2Registry.faceGroupingEngine")
                            },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(AmoledPalette.PrimaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FaceRetouchingNatural,
                                    contentDescription = "Phase 2 Face Grouping",
                                    tint = AmoledPalette.OnPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = "P2 ML",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.Primary,
                            )
                        }
                    }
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

        // "+ Add Collection" button matching code.html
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
