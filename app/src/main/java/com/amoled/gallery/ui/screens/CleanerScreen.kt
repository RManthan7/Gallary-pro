package com.amoled.gallery.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.phase2.CleanerReport
import com.amoled.gallery.phase2.CleanerScanProgress
import com.amoled.gallery.ui.components.EmptyGalleryState
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.AmoledSpacing
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import java.util.Locale

@Composable
fun CleanerScreen(
    report: CleanerReport,
    progress: CleanerScanProgress,
    onBack: () -> Unit,
    onScan: () -> Unit,
    onCancelScan: () -> Unit,
    onPreviewItem: (MediaItem, List<MediaItem>) -> Unit,
    onMoveToTrash: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selectedUris by remember(report) { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirmTrash by remember { mutableStateOf(false) }

    fun toggleUri(uri: String) {
        val next = selectedUris.toMutableSet()
        if (!next.add(uri)) next.remove(uri)
        selectedUris = next
    }

    fun selectAllRecommended() {
        val recommended = buildSet {
            report.duplicateGroups.forEach { group ->
                group.items.forEach { item ->
                    if (item.uriString != group.bestItemUri) add(item.uriString)
                }
            }
            report.blurryItems.forEach { add(it.item.uriString) }
        }
        selectedUris = recommended
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Surface),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AmoledSpacing.PageMargin, vertical = 12.dp),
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
                    Text(
                        text = "Cleaner",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmoledPalette.OnSurface,
                    )
                    Text(
                        text = "Duplicates & blurry shots (${report.scannedCount} scanned)",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.OnSurfaceVariant,
                    )
                }
                if (progress.isRunning) {
                    Text(
                        text = "Stop",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledPalette.Error,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.ErrorContainer.copy(alpha = 0.6f))
                            .clickable(onClick = onCancelScan)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(AmoledPalette.PrimaryContainer)
                            .clickable(onClick = onScan),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Scan again",
                            tint = AmoledPalette.OnPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (progress.isRunning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AmoledSpacing.PageMargin, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (progress.totalCount > 0) {
                        LinearProgressIndicator(
                            progress = { (progress.processedCount.toFloat() / progress.totalCount).coerceIn(0f, 1f) },
                            color = AmoledPalette.Primary,
                            trackColor = AmoledPalette.SurfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Analyzing ${progress.processedCount}/${progress.totalCount} photos on-device...",
                            style = MonoSmTextStyle,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    } else {
                        LinearProgressIndicator(
                            color = AmoledPalette.Primary,
                            trackColor = AmoledPalette.SurfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Starting on-device duplicate & blur scan...",
                            style = MonoSmTextStyle,
                            color = AmoledPalette.OnSurfaceVariant,
                        )
                    }
                }
            }

            if (report.duplicateGroups.isEmpty() && report.blurryItems.isEmpty() && !progress.isRunning) {
                EmptyGalleryState(
                    title = if (report.scannedCount == 0) "Scan for cleanup candidates" else "All clean!",
                    description = if (report.scannedCount == 0) {
                        "Finds near-duplicate bursts (dHash) and blurry/motion-soft photos locally. Nothing is deleted without your review."
                    } else {
                        "No near-duplicates or blurry shots detected in the ${report.scannedCount} scanned photos."
                    },
                    actionLabel = "Scan Photos",
                    onAction = onScan,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AmoledSpacing.PageMargin,
                        end = AmoledSpacing.PageMargin,
                        top = 6.dp,
                        bottom = 104.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Quick Select Recommended button
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${report.totalFlaggedCount} flagged items",
                                style = MonoSmTextStyle,
                                color = AmoledPalette.Primary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Auto-select Extras",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmoledPalette.OnPrimaryContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(AmoledPalette.PrimaryContainer)
                                        .clickable { selectAllRecommended() }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                                if (selectedUris.isNotEmpty()) {
                                    Text(
                                        text = "Clear",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmoledPalette.OnSurfaceVariant,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(AmoledPalette.SurfaceContainerHigh)
                                            .clickable { selectedUris = emptySet() }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Near-Duplicate Groups
                    if (report.duplicateGroups.isNotEmpty()) {
                        item {
                            Text(
                                text = "Near-Duplicates (${report.duplicateGroups.size} groups)",
                                style = MaterialTheme.typography.titleMedium,
                                color = AmoledPalette.OnSurface,
                            )
                        }
                        items(report.duplicateGroups, key = { it.id }) { group ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(AmoledRadius.Md))
                                    .background(AmoledPalette.SurfaceContainer)
                                    .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${group.items.size} similar shots",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmoledPalette.OnSurface,
                                    )
                                    Text(
                                        text = "Keep best",
                                        style = MonoSmTextStyle,
                                        color = AmoledPalette.Primary,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(AmoledPalette.PrimaryContainer)
                                            .clickable {
                                                val extras = group.items
                                                    .map { it.uriString }
                                                    .filterNot { it == group.bestItemUri }
                                                selectedUris = (selectedUris - group.bestItemUri) + extras
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(group.items, key = { it.uriString }) { item ->
                                        val isBest = item.uriString == group.bestItemUri
                                        val isLowRes = group.lowResUris.contains(item.uriString)
                                        val isSelected = selectedUris.contains(item.uriString)
                                        CleanerThumbTile(
                                            item = item,
                                            badge = when {
                                                isBest -> "BEST"
                                                isLowRes -> "LOW-RES"
                                                else -> null
                                            },
                                            badgeIsPrimary = isBest,
                                            isSelected = isSelected,
                                            onToggle = { toggleUri(item.uriString) },
                                            onPreview = { onPreviewItem(item, group.items) },
                                            context = context,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Blurry / Out-of-Focus Shots
                    if (report.blurryItems.isNotEmpty()) {
                        item {
                            Text(
                                text = "Blurry / Soft Shots (${report.blurryItems.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = AmoledPalette.OnSurface,
                            )
                        }
                        val blurryList = report.blurryItems.map { it.item }
                        items(report.blurryItems.chunked(3), key = { row -> "blur_${row.first().item.id}" }) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                row.forEach { candidate ->
                                    val isSelected = selectedUris.contains(candidate.item.uriString)
                                    CleanerThumbTile(
                                        item = candidate.item,
                                        badge = String.format(Locale.US, "S:%.0f", candidate.sharpnessScore),
                                        badgeIsPrimary = false,
                                        isSelected = isSelected,
                                        onToggle = { toggleUri(candidate.item.uriString) },
                                        onPreview = { onPreviewItem(candidate.item, blurryList) },
                                        context = context,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - row.size) {
                                    Box(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom review-before-Trash action pill
        if (selectedUris.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .border(1.dp, AmoledPalette.Error.copy(alpha = 0.6f), CircleShape)
                    .clickable { showConfirmTrash = true }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = AmoledPalette.Error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = " Review & Move ${selectedUris.size} to Trash",
                    style = MaterialTheme.typography.labelLarge,
                    color = AmoledPalette.OnSurface,
                )
            }
        }
    }

    if (showConfirmTrash) {
        AlertDialog(
            onDismissRequest = { showConfirmTrash = false },
            containerColor = AmoledPalette.SurfaceContainer,
            title = { Text("Move ${selectedUris.size} item(s) to Trash?", color = AmoledPalette.OnSurface) },
            text = {
                Text(
                    "Selected photos will be moved to Gallary Trash where you can restore them anytime for 30 days.",
                    color = AmoledPalette.OnSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toTrash = selectedUris
                        showConfirmTrash = false
                        selectedUris = emptySet()
                        onMoveToTrash(toTrash)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmoledPalette.Error,
                        contentColor = AmoledPalette.OnError,
                    ),
                ) { Text("Move to Trash") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmTrash = false }) {
                    Text("Cancel", color = AmoledPalette.OnSurfaceVariant)
                }
            },
        )
    }
}

@Composable
private fun CleanerThumbTile(
    item: MediaItem,
    badge: String?,
    badgeIsPrimary: Boolean,
    isSelected: Boolean,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
    context: android.content.Context,
    modifier: Modifier = Modifier.size(104.dp),
) {
    val request = remember(item.uriString, item.dateModifiedSec) {
        ImageRequest.Builder(context)
            .data(item.uri)
            .size(280)
            .precision(Precision.INEXACT)
            .allowRgb565(true)
            .crossfade(false)
            .build()
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .background(AmoledPalette.SurfaceContainerHigh)
            .then(
                if (isSelected) Modifier.border(2.5.dp, AmoledPalette.Error, RoundedCornerShape(AmoledRadius.Sm))
                else if (badgeIsPrimary) Modifier.border(1.5.dp, AmoledPalette.Primary, RoundedCornerShape(AmoledRadius.Sm))
                else Modifier
            )
            .clickable(onClick = onToggle),
    ) {
        AsyncImage(
            model = request,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        if (badge != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(if (badgeIsPrimary) AmoledPalette.Primary else AmoledPalette.Surface.copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (badgeIsPrimary) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = AmoledPalette.OnPrimary,
                        modifier = Modifier.size(10.dp),
                    )
                }
                Text(
                    text = badge,
                    style = MonoSmTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                    color = if (badgeIsPrimary) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
                )
            }
        }

        // Top-right selection toggle badge
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(5.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (isSelected) AmoledPalette.Error else AmoledPalette.Surface.copy(alpha = 0.65f))
                .border(1.dp, if (isSelected) AmoledPalette.Error else AmoledPalette.OnSurface.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "Selected for trash",
                    tint = AmoledPalette.OnError,
                    modifier = Modifier.size(15.dp),
                )
            }
        }

        // Bottom-right quick preview tap target
        Text(
            text = "View",
            style = MaterialTheme.typography.labelSmall,
            color = AmoledPalette.OnSurface,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .clip(CircleShape)
                .background(AmoledPalette.Scrim.copy(alpha = 0.68f))
                .clickable(onClick = onPreview)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
