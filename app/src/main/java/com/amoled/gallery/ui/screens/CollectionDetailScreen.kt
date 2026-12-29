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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.SmartCollectionType
import com.amoled.gallery.ui.GalleryDestination
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.components.MediaGridTile
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle

@Composable
fun CollectionDetailScreen(
    detail: GalleryDestination.CollectionDetail,
    items: List<MediaItem>,
    gridColumns: Int,
    selectedUris: Set<String>,
    selectMode: Boolean,
    onBack: () -> Unit,
    onTapItem: (MediaItem) -> Unit,
    onLongPressItem: (MediaItem) -> Unit,
    onRestoreAll: () -> Unit,
    onEmptyTrash: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTrash = detail.smartType == SmartCollectionType.TRASH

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
                            .clickable(onClick = onEmptyTrash)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        if (items.isEmpty()) {
            EmptyGalleryState(
                title = "Nothing in ${detail.title}",
                description = if (isTrash) {
                    "Items moved to Trash stay here for 30 days before clearing."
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
                    bottom = 32.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
                verticalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterXs),
            ) {
                items(items, key = { it.uri.toString() }) { item ->
                    MediaGridTile(
                        item = item,
                        isSelected = selectedUris.contains(item.uri.toString()),
                        selectMode = selectMode,
                        onTap = { onTapItem(item) },
                        onLongPress = { onLongPressItem(item) },
                    )
                }
            }
        }
    }
}
