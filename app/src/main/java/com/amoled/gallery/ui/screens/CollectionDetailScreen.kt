package com.amoled.gallery.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.phase2.FaceCluster
import com.amoled.gallery.ui.GalleryDestination
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.components.MediaGridTile
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle

@Composable
fun CollectionDetailScreen(
    detail: GalleryDestination.CollectionDetail,
    items: List<MediaItem>,
    gridColumns: Int,
    selectedUris: Set<String>,
    selectMode: Boolean,
    allPeopleClusters: List<FaceCluster> = emptyList(),
    onBack: () -> Unit,
    onTapItem: (MediaItem) -> Unit,
    onLongPressItem: (MediaItem) -> Unit,
    onMoveItemFromPerson: ((sourceClusterId: String, targetClusterId: String?, item: MediaItem) -> Unit)? = null,
    onRestoreAll: () -> Unit,
    onEmptyTrash: () -> Unit,
    trashRetentionDays: Int = 30,
    modifier: Modifier = Modifier,
) {
    val isTrash = detail.smartType == SmartCollectionType.TRASH
    val faceClusterId = detail.faceClusterId
    var moveCandidate by remember { mutableStateOf<MediaItem?>(null) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AmoledSpacing.PageMargin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = AmoledPalette.OnSurface,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(detail.title, style = MaterialTheme.typography.headlineMedium, color = AmoledPalette.OnSurface)
                Text(
                    text = detail.subtitle.ifBlank { "${items.size} items" },
                    style = MonoSmTextStyle,
                    color = AmoledPalette.OnSurfaceVariant,
                )
            }
            if (isTrash && items.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Restore",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledPalette.Primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.PrimaryContainer)
                            .clickable(onClick = onRestoreAll)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    Text(
                        text = "Empty",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledPalette.OnErrorContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.ErrorContainer)
                            .clickable { showEmptyTrashConfirm = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        if (faceClusterId != null && onMoveItemFromPerson != null && items.isNotEmpty()) {
            Text(
                text = "Long-press a photo to mark \"Not This Person / Move\"",
                style = MaterialTheme.typography.bodySmall,
                color = AmoledPalette.OnSurfaceVariant,
                modifier = Modifier.padding(horizontal = AmoledSpacing.PageMargin, vertical = 2.dp),
            )
        }

        if (items.isEmpty()) {
            EmptyGalleryState(
                title = "Nothing in ${detail.title}",
                description = if (isTrash) {
                    "Items moved to Trash stay here for $trashRetentionDays days before clearing."
                } else {
                    "No media matched this collection yet."
                },
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns.coerceIn(3, 5)),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AmoledSpacing.PageMargin,
                    end = AmoledSpacing.PageMargin,
                    top = 6.dp,
                    bottom = 32.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
                verticalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
            ) {
                items(items, key = { it.uriString }) { item ->
                    MediaGridTile(
                        item = item,
                        isSelected = selectedUris.contains(item.uriString),
                        selectMode = selectMode,
                        onTap = { onTapItem(item) },
                        onLongPress = {
                            if (faceClusterId != null && onMoveItemFromPerson != null) {
                                moveCandidate = item
                            } else {
                                onLongPressItem(item)
                            }
                        },
                    )
                }
            }
        }
    }

    val candidate = moveCandidate
    if (candidate != null && faceClusterId != null && onMoveItemFromPerson != null) {
        val otherPeople = allPeopleClusters.filter { it.id != faceClusterId }
        AlertDialog(
            onDismissRequest = { moveCandidate = null },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Not ${detail.title}?", color = AmoledPalette.OnSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Move \"${candidate.displayName}\" to another person or split it out.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Sm))
                            .background(AmoledPalette.PrimaryContainer)
                            .clickable {
                                moveCandidate = null
                                onMoveItemFromPerson(faceClusterId, null, candidate)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Create new person group", color = AmoledPalette.OnPrimaryContainer)
                    }
                    otherPeople.forEach { person ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AmoledRadius.Sm))
                                .background(AmoledPalette.SurfaceContainerHigh)
                                .clickable {
                                    moveCandidate = null
                                    onMoveItemFromPerson(faceClusterId, person.id, candidate)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Move to ${person.displayName}", color = AmoledPalette.OnSurface)
                            Text("${person.itemUris.size}", style = MonoSmTextStyle, color = AmoledPalette.Primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveCandidate = null }) {
                    Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
                }
            },
        )
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            containerColor = AmoledPalette.SurfaceContainer,
            title = {
                Text("Empty Recycle Bin?", color = AmoledPalette.OnSurface)
            },
            text = {
                Text(
                    text = "Permanently delete ${items.size} item(s) from your device? This removes the files from MediaStore and cannot be undone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledPalette.OnSurfaceVariant,
                )
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = {
                        showEmptyTrashConfirm = false
                        onEmptyTrash()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = AmoledPalette.Error,
                        contentColor = AmoledPalette.OnError,
                    ),
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirm = false }) {
                    Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
                }
            },
        )
    }
}
