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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.amoled.gallery.data.AlbumFolder
import com.amoled.gallery.ui.GalleryUiState
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle

@Composable
fun AlbumsScreen(
    state: GalleryUiState,
    onOpenAlbum: (AlbumFolder) -> Unit,
    onTogglePinned: (String) -> Unit,
    onSetInOthers: (String, Boolean) -> Unit,
    onResetAlbumDefaults: () -> Unit,
    onSetHidden: (String, Boolean) -> Unit,
    onToggleOthersDrawer: () -> Unit,
    onRequestUnlockHidden: () -> Unit,
    onLockHidden: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var customizeOpen by remember { mutableStateOf(false) }

    val allToggleableFolders = remember(state.pinnedAlbums, state.regularAlbums, state.othersAlbums) {
        (state.pinnedAlbums + state.regularAlbums + state.othersAlbums).sortedBy { it.name.lowercase() }
    }
    val othersFolderCount = state.othersAlbums.size
    val othersItemCount = state.othersAlbums.sumOf { it.itemCount }
    val hiddenFolderCount = state.settings.hiddenAlbumIds.size

    if (allToggleableFolders.isEmpty() && state.hiddenAlbums.isEmpty()) {
        EmptyGalleryState(
            title = if (!state.hasMediaPermission) "Media permission required" else "No albums found",
            description = "Folders from your device MediaStore will appear here with smart Main Albums, automatic Others grouping, and gallery-only hiding.",
        )
        return
    }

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
        // Header row ("Pinned Albums" / "Main Albums" + "Customize Albums")
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (state.pinnedAlbums.isNotEmpty()) "Pinned Albums" else "Main Albums",
                    style = MaterialTheme.typography.titleMedium,
                    color = AmoledPalette.OnSurface,
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (customizeOpen) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
                        .clickable {
                            customizeOpen = !customizeOpen
                            if (customizeOpen && !state.othersDrawerExpanded) onToggleOthersDrawer()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (customizeOpen) "Done" else "Customize Albums",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (customizeOpen) AmoledPalette.OnPrimary else AmoledPalette.Primary,
                    )
                }
            }
        }

        // User-pinned albums 2-column grid
        if (state.pinnedAlbums.isNotEmpty()) {
            val rows = state.pinnedAlbums.chunked(2)
            items(rows.size) { idx ->
                AlbumCardRow(
                    albums = rows[idx],
                    onOpenAlbum = onOpenAlbum,
                    onTogglePinned = onTogglePinned,
                    onSetInOthers = onSetInOthers,
                    onSetHidden = onSetHidden,
                )
            }
        }

        // Smart Main Albums (Camera, Screenshots, WhatsApp Images/Video, Instagram, Downloads, Pictures, Snapchat, or top active fallback)
        if (state.regularAlbums.isNotEmpty()) {
            if (state.pinnedAlbums.isNotEmpty()) {
                item {
                    Text(
                        text = "Main Albums",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmoledPalette.OnSurface,
                    )
                }
            }
            val rows = state.regularAlbums.chunked(2)
            items(rows.size) { idx ->
                AlbumCardRow(
                    albums = rows[idx],
                    onOpenAlbum = onOpenAlbum,
                    onTogglePinned = onTogglePinned,
                    onSetInOthers = onSetInOthers,
                    onSetHidden = onSetHidden,
                )
            }
        }

        // Automatic & Customizable "Others" bucket card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainerLow)
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.4f), RoundedCornerShape(AmoledRadius.Md))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleOthersDrawer() },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(AmoledRadius.Sm))
                                .background(AmoledPalette.PrimaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = AmoledPalette.Primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "Others",
                                style = MaterialTheme.typography.titleMedium,
                                color = AmoledPalette.Primary,
                            )
                            Text(
                                text = "$othersFolderCount folder(s) · $othersItemCount items",
                                style = MonoSmTextStyle,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }
                    }
                    Icon(
                        imageVector = if (state.othersDrawerExpanded || customizeOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (state.othersDrawerExpanded) "Collapse Others" else "Expand Others",
                        tint = AmoledPalette.Primary,
                    )
                }

                if (state.othersDrawerExpanded || customizeOpen) {
                    HorizontalDivider(color = AmoledPalette.OutlineVariant)

                    if (customizeOpen) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Checked = inside Others",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                            Text(
                                text = "Reset defaults",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmoledPalette.Primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AmoledPalette.PrimaryContainer)
                                    .clickable(onClick = onResetAlbumDefaults)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        allToggleableFolders.forEach { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSetInOthers(folder.bucketId, !folder.isInOthers) }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmoledPalette.OnSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append("${folder.itemCount} items")
                                            if (folder.isPinned) append(" · Pinned")
                                        },
                                        style = MonoSmTextStyle,
                                        color = AmoledPalette.OnSurfaceVariant,
                                    )
                                }
                                Checkbox(
                                    checked = folder.isInOthers,
                                    onCheckedChange = { checked -> onSetInOthers(folder.bucketId, checked) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = AmoledPalette.Primary,
                                        checkmarkColor = AmoledPalette.OnPrimary,
                                        uncheckedColor = AmoledPalette.Outline,
                                    ),
                                )
                            }
                        }
                    } else if (state.othersAlbums.isEmpty()) {
                        Text(
                            text = "All active folders are currently shown in Main Albums. Move any folder here via its ⋮ menu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    } else {
                        state.othersAlbums.forEach { folder ->
                            OthersFolderRow(
                                folder = folder,
                                onOpen = { onOpenAlbum(folder) },
                                onTogglePinned = { onTogglePinned(folder.bucketId) },
                                onMoveToMain = { onSetInOthers(folder.bucketId, false) },
                                onHide = { onSetHidden(folder.bucketId, true) },
                            )
                        }
                    }
                }
            }
        }

        // Gallery-only Hidden Albums section (gated by PIN / Biometric)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Md))
                    .background(AmoledPalette.SurfaceContainer)
                    .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = AmoledPalette.Primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Hidden Albums",
                            style = MaterialTheme.typography.titleMedium,
                            color = AmoledPalette.OnSurface,
                        )
                    }
                    Text(
                        text = if (state.hiddenUnlockedThisSession && state.settings.showHiddenAlbums) "Lock" else "Unlock ($hiddenFolderCount)",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledPalette.Primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.SurfaceContainerHigh)
                            .clickable {
                                if (state.hiddenUnlockedThisSession && state.settings.showHiddenAlbums) {
                                    onLockHidden()
                                } else {
                                    onRequestUnlockHidden()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }

                Text(
                    text = "Gallery-only hiding. Device folders and .nomedia files stay untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledPalette.OnSurfaceVariant,
                )

                if (state.hiddenUnlockedThisSession && state.settings.showHiddenAlbums) {
                    if (state.hiddenAlbums.isEmpty()) {
                        Text(
                            text = "No hidden albums yet. Use any album menu to hide it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    } else {
                        state.hiddenAlbums.forEach { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(AmoledRadius.Sm))
                                    .clickable { onOpenAlbum(folder) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(folder.name, style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                                    Text("${folder.itemCount} items", style = MonoSmTextStyle, color = AmoledPalette.OnSurfaceVariant)
                                }
                                Text(
                                    text = "Unhide",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmoledPalette.Primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(AmoledPalette.PrimaryContainer)
                                        .clickable { onSetHidden(folder.bucketId, false) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OthersFolderRow(
    folder: AlbumFolder,
    onOpen: () -> Unit,
    onTogglePinned: () -> Unit,
    onMoveToMain: () -> Unit,
    onHide: () -> Unit,
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    val thumbRequest = remember(folder.coverUri) {
        folder.coverUri?.let { uri ->
            ImageRequest.Builder(context)
                .data(uri)
                .size(160)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .clickable(onClick = onOpen)
            .padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(AmoledRadius.Sm))
                .background(AmoledPalette.SurfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbRequest != null) {
                AsyncImage(
                    model = thumbRequest,
                    contentDescription = folder.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = AmoledPalette.OnSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.name,
                style = MaterialTheme.typography.bodyMedium,
                color = AmoledPalette.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${folder.itemCount} items",
                style = MonoSmTextStyle,
                color = AmoledPalette.OnSurfaceVariant,
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "Folder options",
                    tint = AmoledPalette.OnSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = AmoledPalette.SurfaceContainerHigh,
            ) {
                DropdownMenuItem(
                    text = { Text("Move to Main Albums") },
                    onClick = {
                        menuExpanded = false
                        onMoveToMain()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Pin folder") },
                    onClick = {
                        menuExpanded = false
                        onTogglePinned()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Hide in gallery") },
                    onClick = {
                        menuExpanded = false
                        onHide()
                    },
                )
            }
        }
    }
}

@Composable
private fun AlbumCardRow(
    albums: List<AlbumFolder>,
    onOpenAlbum: (AlbumFolder) -> Unit,
    onTogglePinned: (String) -> Unit,
    onSetInOthers: (String, Boolean) -> Unit,
    onSetHidden: (String, Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AmoledSpacing.GutterSm),
    ) {
        albums.forEach { album ->
            AlbumCard(
                album = album,
                onClick = { onOpenAlbum(album) },
                onTogglePinned = { onTogglePinned(album.bucketId) },
                onMoveToOthers = { onSetInOthers(album.bucketId, !album.isInOthers) },
                onToggleHidden = { onSetHidden(album.bucketId, !album.isHidden) },
                modifier = Modifier.weight(1f),
            )
        }
        if (albums.size == 1) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun AlbumCard(
    album: AlbumFolder,
    onClick: () -> Unit,
    onTogglePinned: () -> Unit,
    onMoveToOthers: () -> Unit,
    onToggleHidden: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    val coverRequest = remember(album.coverUri) {
        album.coverUri?.let { uri ->
            ImageRequest.Builder(context)
                .data(uri)
                .size(320)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(AmoledRadius.Md))
            .background(AmoledPalette.SurfaceContainer)
            .border(
                width = 1.dp,
                color = if (album.isPinned) AmoledPalette.Primary.copy(alpha = 0.45f) else AmoledPalette.OutlineVariant,
                shape = RoundedCornerShape(AmoledRadius.Md),
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(AmoledRadius.Sm))
                .background(AmoledPalette.SurfaceContainerHigh),
        ) {
            if (coverRequest != null) {
                AsyncImage(
                    model = coverRequest,
                    contentDescription = album.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (album.isPinned) {
                Icon(
                    imageVector = Icons.Outlined.PushPin,
                    contentDescription = "Pinned",
                    tint = AmoledPalette.Primary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.Surface.copy(alpha = 0.8f))
                        .padding(2.dp),
                )
            }
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Album options",
                        tint = AmoledPalette.OnSurface,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(AmoledPalette.Surface.copy(alpha = 0.7f)),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = AmoledPalette.SurfaceContainerHigh,
                ) {
                    DropdownMenuItem(
                        text = { Text(if (album.isPinned) "Unpin folder" else "Pin folder") },
                        onClick = {
                            menuExpanded = false
                            onTogglePinned()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (album.isInOthers) "Move to Main Albums" else "Move to Others") },
                        onClick = {
                            menuExpanded = false
                            onMoveToOthers()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Hide in gallery") },
                        onClick = {
                            menuExpanded = false
                            onToggleHidden()
                        },
                    )
                }
            }
        }

        Column {
            Text(
                text = album.name,
                style = MaterialTheme.typography.titleMedium,
                color = AmoledPalette.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${album.itemCount}",
                style = MonoSmTextStyle,
                color = AmoledPalette.OnSurfaceVariant,
            )
        }
    }
}
