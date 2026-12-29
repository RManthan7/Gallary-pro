package com.amoled.gallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.amoled.gallery.data.MediaFilter
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.GalleryUiState
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.components.MediaGridTile
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import java.text.NumberFormat

@Composable
fun PhotosScreen(
    state: GalleryUiState,
    onSelectFilter: (MediaFilter) -> Unit,
    onRequestPermission: () -> Unit,
    onTapItem: (MediaItem) -> Unit,
    onLongPressItem: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = state.settings.gridColumns.coerceIn(3, 5)
    val countFormatted = NumberFormat.getIntegerInstance().format(state.filteredPhotos.size)

    Column(modifier = modifier.fillMaxSize()) {
        // Filter pills ("All" / "Camera") + item count matching code.html
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AmoledSpacing.PageMargin, vertical = AmoledSpacing.GutterSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainer)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterPill(
                    label = "All",
                    selected = state.filter == MediaFilter.ALL,
                    onClick = { onSelectFilter(MediaFilter.ALL) },
                )
                FilterPill(
                    label = "Camera",
                    selected = state.filter == MediaFilter.CAMERA,
                    onClick = { onSelectFilter(MediaFilter.CAMERA) },
                )
            }
            Text(
                text = "$countFormatted items",
                style = MonoSmTextStyle,
                color = AmoledPalette.OnSurfaceVariant,
            )
        }

        when {
            !state.hasMediaPermission -> {
                EmptyGalleryState(
                    title = "Grant media access",
                    description = "Allow access to photos and videos so AMOLED Gallery can load your MediaStore library locally.",
                    actionLabel = "Allow Photos & Videos",
                    onAction = onRequestPermission,
                )
            }
            state.isLoading && state.allMedia.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AmoledPalette.Primary)
                }
            }
            state.photoDateGroups.isEmpty() -> {
                EmptyGalleryState(
                    title = if (state.searchQuery.isNotBlank()) "No matches found" else "No photos or videos yet",
                    description = if (state.searchQuery.isNotBlank()) {
                        "Try clearing your search term or switching back to the All filter."
                    } else {
                        "Captured photos and videos from your device will appear here grouped by date."
                    },
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AmoledSpacing.PageMargin,
                        end = AmoledSpacing.PageMargin,
                        top = AmoledSpacing.GutterSm,
                        bottom = 112.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterMd),
                ) {
                    state.photoDateGroups.forEach { group ->
                        item(key = "header_${group.key}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = AmoledSpacing.GutterXs),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Text(
                                    text = group.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AmoledPalette.OnSurface,
                                )
                                Text(
                                    text = group.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmoledPalette.OnSurfaceVariant,
                                )
                            }
                        }

                        val chunkedRows = group.items.chunked(columns)
                        items(
                            items = chunkedRows,
                            key = { row -> "${group.key}_${row.first().id}" },
                        ) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
                            ) {
                                rowItems.forEach { item ->
                                    MediaGridTile(
                                        item = item,
                                        isSelected = state.selectedUris.contains(item.uri.toString()),
                                        selectMode = state.selectMode,
                                        onTap = { onTapItem(item) },
                                        onLongPress = { onLongPressItem(item) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
        )
    }
}
