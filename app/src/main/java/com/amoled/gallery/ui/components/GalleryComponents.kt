package com.amoled.gallery.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.data.SearchDateRange
import com.amoled.gallery.data.SearchFilterState
import com.amoled.gallery.data.SearchMediaType
import com.amoled.gallery.data.StartupTab
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.util.BatchRenamePattern

/**
 * Shared top shell header matching code.html (title + Search / Select / Settings circular icon buttons
 * plus expandable inline search bar with combined OCR, album, media type, and date range filter chips).
 */
@Composable
fun GalleryShellHeader(
    title: String,
    searchOpen: Boolean,
    searchQuery: String,
    searchFilters: SearchFilterState = SearchFilterState(query = searchQuery),
    searchResultCount: Int = 0,
    activeAlbumFilterName: String? = null,
    selectMode: Boolean,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchMediaTypeChange: (SearchMediaType) -> Unit = {},
    onSearchDateRangeChange: (SearchDateRange) -> Unit = {},
    onClearAlbumFilter: () -> Unit = {},
    onClearSearchFilters: () -> Unit = {},
    onToggleSelectMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDocScanner: (() -> Unit)? = null,
    ocrIndexedCount: Int = 0,
    ocrScanning: Boolean = false,
    onScanOcr: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(AmoledPalette.Surface)
            .padding(
                horizontal = AmoledSpacing.PageMargin,
                vertical = 6.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = AmoledPalette.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onOpenDocScanner != null) {
                    HeaderCircleButton(
                        icon = Icons.Outlined.DocumentScanner,
                        contentDescription = "Scan document",
                        highlighted = false,
                        onClick = onOpenDocScanner,
                    )
                }
                HeaderCircleButton(
                    icon = Icons.Outlined.Search,
                    contentDescription = "Search gallery",
                    highlighted = searchOpen,
                    onClick = onToggleSearch,
                )
                HeaderCircleButton(
                    icon = Icons.Outlined.CheckCircle,
                    contentDescription = "Select items",
                    highlighted = selectMode,
                    onClick = onToggleSelectMode,
                )
                HeaderCircleButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = "Gallery settings",
                    highlighted = false,
                    onClick = onOpenSettings,
                )
            }
        }

        if (searchOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.35f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = AmoledPalette.Primary,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search OCR text, folder, filename...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmoledPalette.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = AmoledPalette.OnSurface),
                        cursorBrush = SolidColor(AmoledPalette.Primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (onScanOcr != null) {
                    Text(
                        text = if (ocrScanning) "OCR..." else if (ocrIndexedCount > 0) "OCR $ocrIndexedCount" else "Scan OCR",
                        style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = AmoledPalette.Primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.PrimaryContainer)
                            .clickable(enabled = !ocrScanning, onClick = onScanOcr)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close search",
                    tint = AmoledPalette.OnSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onToggleSearch() },
                )
            }

            // Combined filter strip: Media Type · Date Range · Album chip · Count
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (searchFilters.hasActiveFilters) {
                    Text(
                        text = "$searchResultCount",
                        style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = AmoledPalette.Primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.PrimaryContainer)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (!activeAlbumFilterName.isNullOrBlank()) {
                    SearchFilterChip(
                        label = "$activeAlbumFilterName ×",
                        selected = true,
                        onClick = onClearAlbumFilter,
                    )
                }
                SearchMediaType.entries.forEach { type ->
                    SearchFilterChip(
                        label = type.label,
                        selected = searchFilters.mediaType == type && type != SearchMediaType.ALL,
                        onClick = { onSearchMediaTypeChange(type) },
                    )
                }
                SearchDateRange.entries.filter { it != SearchDateRange.ALL }.forEach { range ->
                    SearchFilterChip(
                        label = range.label,
                        selected = searchFilters.dateRange == range,
                        onClick = {
                            onSearchDateRangeChange(
                                if (searchFilters.dateRange == range) SearchDateRange.ALL else range
                            )
                        },
                    )
                }
                if (searchFilters.hasActiveFilters) {
                    SearchFilterChip(
                        label = "Reset",
                        selected = false,
                        onClick = onClearSearchFilters,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
            .border(
                width = 1.dp,
                color = if (selected) AmoledPalette.Primary else AmoledPalette.OutlineVariant,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun HeaderCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(AmoledPalette.SurfaceContainerHigh)
            .then(
                if (highlighted) Modifier.border(2.dp, AmoledPalette.Primary, CircleShape)
                else Modifier
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (highlighted) AmoledPalette.Primary else AmoledPalette.OnSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Floating pill bottom nav bar matching code.html (`Photos`, `Albums`, `Memories`).
 */
@Composable
fun FloatingBottomNav(
    activeTab: StartupTab,
    onSelectTab: (StartupTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AmoledSpacing.PageMargin, vertical = AmoledSpacing.GutterMd)
            .clip(CircleShape)
            .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.96f))
            .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StartupTab.entries.forEach { tab ->
            val selected = tab == activeTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) AmoledPalette.Primary else Color.Transparent)
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Contextual multi-select bar replacing the bottom nav when items are selected.
 */
@Composable
fun MultiSelectActionBar(
    selectedCount: Int,
    canEditSingle: Boolean,
    onSelectAll: () -> Unit,
    onRename: (() -> Unit)? = null,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onTrash: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AmoledSpacing.PageMargin, vertical = AmoledSpacing.GutterMd)
            .clip(CircleShape)
            .background(AmoledPalette.SurfaceContainerHigh)
            .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) {
                Icon(Icons.Outlined.Close, contentDescription = "Clear selection", tint = AmoledPalette.OnSurface)
            }
            Text(
                text = "$selectedCount",
                style = MonoSmTextStyle,
                color = AmoledPalette.Primary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onSelectAll) {
                Icon(Icons.Outlined.SelectAll, contentDescription = "Select all", tint = AmoledPalette.OnSurface)
            }
            if (onRename != null && selectedCount > 0) {
                IconButton(onClick = onRename) {
                    Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "Batch rename", tint = AmoledPalette.OnSurface)
                }
            }
            if (canEditSingle) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit", tint = AmoledPalette.OnSurface)
                }
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Outlined.Share, contentDescription = "Share securely", tint = AmoledPalette.Primary)
            }
            IconButton(onClick = onTrash) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Move to trash", tint = AmoledPalette.Error)
            }
        }
    }
}

@Composable
fun BatchRenameDialog(
    items: List<MediaItem>,
    onDismiss: () -> Unit,
    onConfirm: (prefix: String) -> Unit,
) {
    var prefix by remember { mutableStateOf("Gallary") }
    val previews = remember(prefix, items) {
        BatchRenamePattern.preview(prefix, items, limit = 3)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = { Text("Batch Rename (${items.size})", color = AmoledPalette.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Files will be numbered sequentially while preserving extensions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledPalette.OnSurfaceVariant,
                )
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it.take(40) },
                    label = { Text("Base name / prefix") },
                    singleLine = true,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Sm))
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Preview", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.Primary)
                    previews.forEach { name ->
                        Text(name, style = MonoSmTextStyle, color = AmoledPalette.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (items.size > previews.size) {
                        Text("… +${items.size - previews.size} more", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(BatchRenamePattern.sanitizePrefix(prefix)) },
                enabled = items.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
        },
    )
}

/**
 * Square media tile matching code.html with rounded-sm corners, duration/format badge,
 * and cyan selection ring in multi-select mode.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaGridTile(
    item: MediaItem,
    isSelected: Boolean,
    selectMode: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    cellSizePx: Int = 280,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val thumbPx = cellSizePx.coerceIn(140, 384)
    val imageRequest = remember(item.uriString, item.dateModifiedSec, item.isVideo, thumbPx) {
        coil.request.ImageRequest.Builder(context)
            .data(
                com.amoled.gallery.util.GridThumbnailKey(
                    uri = item.uri,
                    isVideo = item.isVideo,
                    durationMs = item.durationMs,
                    targetSizePx = thumbPx,
                )
            )
            .size(thumbPx)
            .precision(coil.size.Precision.INEXACT)
            .memoryCacheKey("${item.uriString}_${item.dateModifiedSec}_${thumbPx}")
            .diskCacheKey("${item.uriString}_${item.dateModifiedSec}_${thumbPx}")
            .crossfade(false)
            .build()
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .background(AmoledPalette.SurfaceContainer)
            .then(
                if (isSelected) Modifier.border(2.5.dp, AmoledPalette.Primary, RoundedCornerShape(AmoledRadius.Sm))
                else Modifier
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress,
            ),
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        if (item.isVideo || item.badgeLabel.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, AmoledPalette.Scrim.copy(alpha = 0.8f))
                        )
                    )
                    .padding(6.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.Surface.copy(alpha = 0.82f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (item.isVideo) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = AmoledPalette.Primary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    Text(
                        text = if (item.isVideo) item.formattedDuration.ifEmpty { "VID" } else item.badgeLabel,
                        style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = AmoledPalette.OnSurface,
                        maxLines = 1,
                    )
                }
            }
        }

        if (selectMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) AmoledPalette.Primary
                        else AmoledPalette.Surface.copy(alpha = 0.65f)
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (isSelected) AmoledPalette.Primary else AmoledPalette.OnSurface.copy(alpha = 0.85f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = "Selected",
                        tint = AmoledPalette.OnPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun VaultPinDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> String?, // Return error message or null on success
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        titleContentColor = AmoledPalette.OnSurface,
        textContentColor = AmoledPalette.OnSurfaceVariant,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it; error = null },
                    label = { Text("4–6 digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null,
                    supportingText = error?.let { { Text(it, color = AmoledPalette.Error) } },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (pin.length < 4) {
                        error = "Enter at least 4 digits"
                    } else {
                        error = onSubmitPin(pin)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmoledPalette.Primary,
                    contentColor = AmoledPalette.OnPrimary,
                ),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
            }
        },
    )
}

@Composable
fun EmptyGalleryState(
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(AmoledSpacing.PageMargin),
        color = AmoledPalette.SurfaceContainer,
        shape = RoundedCornerShape(AmoledRadius.Md),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = AmoledPalette.OnSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = AmoledPalette.OnSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmoledPalette.Primary,
                        contentColor = AmoledPalette.OnPrimary,
                    ),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
