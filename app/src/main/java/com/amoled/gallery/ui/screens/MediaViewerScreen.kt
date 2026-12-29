package com.amoled.gallery.ui.screens

import android.media.MediaPlayer
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun MediaViewerScreen(
    items: List<MediaItem>,
    initialItemUri: String,
    onBack: () -> Unit,
    onEdit: (MediaItem) -> Unit,
    onShare: (MediaItem) -> Unit,
    onDelete: (MediaItem) -> Unit,
    onCurrentItemChanged: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val initialIndex = remember(initialItemUri, items.size) {
        items.indexOfFirst { it.uriString == initialItemUri }.coerceIn(0, items.lastIndex)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { items.size }

    var chromeVisible by remember { mutableStateOf(true) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }

    // Video state hoisted so the bottom bar shows seekbar + play/pause cleanly
    var videoPlaying by remember { mutableStateOf(false) }
    var videoMuted by remember { mutableStateOf(false) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var videoDurationMs by remember { mutableLongStateOf(0L) }
    var activeVideoView by remember { mutableStateOf<VideoView?>(null) }

    val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()

    LaunchedEffect(currentItem.uriString) {
        isCurrentPageZoomed = false
        videoPlaying = false
        videoPositionMs = 0L
        videoDurationMs = currentItem.durationMs
        onCurrentItemChanged(currentItem)
    }

    // Intercept back press when Info sheet is open before leaving Viewer
    BackHandler(enabled = showInfoDialog) {
        showInfoDialog = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledPalette.Scrim),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isCurrentPageZoomed,
            key = { index -> items[index].uriString },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = items[page]
            val isActive = pagerState.currentPage == page
            if (item.isVideo) {
                VideoViewerPage(
                    item = item,
                    isActive = isActive,
                    isMuted = videoMuted,
                    onToggleChrome = { chromeVisible = !chromeVisible },
                    onVideoViewReady = { view ->
                        if (isActive) activeVideoView = view
                    },
                    onPlaybackStateChanged = { playing, posMs, durMs ->
                        if (isActive) {
                            videoPlaying = playing
                            videoPositionMs = posMs
                            if (durMs > 0L) videoDurationMs = durMs
                        }
                    },
                )
            } else {
                ZoomablePhotoPage(
                    item = item,
                    isActive = isActive,
                    onToggleChrome = { chromeVisible = !chromeVisible },
                    onZoomChanged = { zoomed ->
                        if (isActive) isCurrentPageZoomed = zoomed
                    },
                )
            }
        }

        // Top overlay chrome
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(AmoledPalette.Scrim.copy(alpha = 0.85f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.9f))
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
                        text = currentItem.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = AmoledPalette.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${items.size}" +
                            if (currentItem.badgeLabel.isNotEmpty()) " · ${currentItem.badgeLabel}" else "",
                        style = MonoSmTextStyle,
                        color = AmoledPalette.OnSurfaceVariant,
                        maxLines = 1,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.9f))
                        .clickable { showInfoDialog = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Media info",
                        tint = AmoledPalette.OnSurface,
                    )
                }
            }
        }

        // Center play/pause pill for active video when chrome is visible
        if (currentItem.isVideo && chromeVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(AmoledPalette.Surface.copy(alpha = 0.72f))
                    .border(1.5.dp, AmoledPalette.Primary.copy(alpha = 0.8f), CircleShape)
                    .clickable {
                        val vv = activeVideoView
                        if (vv != null) {
                            if (vv.isPlaying) {
                                vv.pause()
                                videoPlaying = false
                            } else {
                                vv.start()
                                videoPlaying = true
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (videoPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (videoPlaying) "Pause" else "Play",
                    tint = AmoledPalette.Primary,
                    modifier = Modifier.size(34.dp),
                )
            }
        }

        // Bottom overlay chrome: optional video seekbar + AMOLED action bar
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, AmoledPalette.Scrim.copy(alpha = 0.9f))
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Video seekbar + timestamps + mute button
                if (currentItem.isVideo) {
                    val safeDuration = maxOf(videoDurationMs, currentItem.durationMs, 1L)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Md))
                            .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.88f))
                            .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    val vv = activeVideoView
                                    if (vv != null) {
                                        if (vv.isPlaying) {
                                            vv.pause()
                                            videoPlaying = false
                                        } else {
                                            vv.start()
                                            videoPlaying = true
                                        }
                                    }
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (videoPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (videoPlaying) "Pause" else "Play",
                                    tint = AmoledPalette.Primary,
                                )
                            }
                            Text(
                                text = formatMs(videoPositionMs),
                                style = MonoSmTextStyle,
                                color = AmoledPalette.OnSurface,
                            )
                            Slider(
                                value = (videoPositionMs.toFloat() / safeDuration).coerceIn(0f, 1f),
                                onValueChange = { frac ->
                                    val targetMs = (frac * safeDuration).toLong()
                                    videoPositionMs = targetMs
                                    activeVideoView?.seekTo(targetMs.toInt())
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = AmoledPalette.Primary,
                                    activeTrackColor = AmoledPalette.Primary,
                                    inactiveTrackColor = AmoledPalette.SurfaceContainerHighest,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatMs(safeDuration),
                                style = MonoSmTextStyle,
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                            IconButton(
                                onClick = { videoMuted = !videoMuted },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (videoMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = if (videoMuted) "Unmute" else "Mute",
                                    tint = AmoledPalette.OnSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Refined AMOLED glass pill action bar: Edit · Share · Trash · Info
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.94f))
                        .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.25f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.Primary)
                            .clickable {
                                activeVideoView?.pause()
                                onEdit(currentItem)
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Edit",
                            tint = AmoledPalette.OnPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Edit",
                            style = MaterialTheme.typography.labelLarge,
                            color = AmoledPalette.OnPrimary,
                        )
                    }

                    ViewerIconAction(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        tint = AmoledPalette.OnSurface,
                        onClick = { onShare(currentItem) },
                    )
                    ViewerIconAction(
                        icon = Icons.Outlined.DeleteOutline,
                        label = "Trash",
                        tint = AmoledPalette.Error,
                        onClick = { onDelete(currentItem) },
                    )
                    ViewerIconAction(
                        icon = Icons.Outlined.Info,
                        label = "Info",
                        tint = AmoledPalette.OnSurfaceVariant,
                        onClick = { showInfoDialog = true },
                    )
                }
            }
        }
    }

    if (showInfoDialog) {
        MediaInfoDialog(
            item = currentItem,
            onDismiss = { showInfoDialog = false },
        )
    }
}

@Composable
private fun ViewerIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun ZoomablePhotoPage(
    item: MediaItem,
    isActive: Boolean,
    onToggleChrome: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    var scale by remember(item.uriString) { mutableFloatStateOf(1f) }
    var offset by remember(item.uriString) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isActive) {
        if (!isActive) {
            scale = 1f
            offset = Offset.Zero
            onZoomChanged(false)
        }
    }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.02f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.uriString) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(item.uriString) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val isMultiTouch = event.changes.size >= 2
                        if (isMultiTouch || scale > 1.02f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                            scale = newScale
                            if (newScale > 1.02f) {
                                val maxX = (size.width * (newScale - 1f)) / 2f
                                val maxY = (size.height * (newScale - 1f)) / 2f
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            } else {
                                offset = Offset.Zero
                            }
                            if (isMultiTouch || zoomChange != 1f || scale > 1.02f) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = item.uri,
            contentDescription = item.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

@Composable
private fun VideoViewerPage(
    item: MediaItem,
    isActive: Boolean,
    isMuted: Boolean,
    onToggleChrome: () -> Unit,
    onVideoViewReady: (VideoView) -> Unit,
    onPlaybackStateChanged: (playing: Boolean, positionMs: Long, durationMs: Long) -> Unit,
) {
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var preparedDuration by remember(item.uriString) { mutableIntStateOf(item.durationMs.toInt()) }

    LaunchedEffect(isMuted, mediaPlayerRef) {
        val vol = if (isMuted) 0f else 1f
        runCatching { mediaPlayerRef?.setVolume(vol, vol) }
    }

    LaunchedEffect(isActive, videoViewRef) {
        val vv = videoViewRef ?: return@LaunchedEffect
        if (isActive) {
            onVideoViewReady(vv)
            vv.start()
        } else {
            if (vv.isPlaying) vv.pause()
        }
    }

    LaunchedEffect(isActive, videoViewRef) {
        while (isActive) {
            val vv = videoViewRef
            if (vv != null) {
                val playing = runCatching { vv.isPlaying }.getOrDefault(false)
                val pos = runCatching { vv.currentPosition.toLong() }.getOrDefault(0L)
                val dur = runCatching { vv.duration.toLong() }.getOrDefault(preparedDuration.toLong())
                onPlaybackStateChanged(playing, pos, dur)
            }
            delay(250L)
        }
    }

    DisposableEffect(item.uriString) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            mediaPlayerRef = null
            videoViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onToggleChrome),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoURI(item.uri)
                    setOnPreparedListener { mp ->
                        mediaPlayerRef = mp
                        mp.isLooping = true
                        val vol = if (isMuted) 0f else 1f
                        mp.setVolume(vol, vol)
                        preparedDuration = mp.duration
                        if (isActive) start()
                        onPlaybackStateChanged(isActive, 0L, mp.duration.toLong())
                    }
                    videoViewRef = this
                    if (isActive) onVideoViewReady(this)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun MediaInfoDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a", Locale.getDefault())
    }
    val epochSec = maxOf(item.dateAddedSec, item.dateModifiedSec)
    val formattedDate = if (epochSec > 0L) {
        Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).format(dateFormatter)
    } else "Unknown"

    val megabytes = item.sizeBytes / (1024.0 * 1024.0)
    val sizeText = if (megabytes >= 1.0) {
        String.format(Locale.US, "%.2f MB", megabytes)
    } else {
        String.format(Locale.US, "%.0f KB", item.sizeBytes / 1024.0)
    }

    val dimsText = if (item.width > 0 && item.height > 0) {
        if (!item.isVideo) {
            val mp = (item.width.toLong() * item.height.toLong()) / 1_000_000.0
            "${item.width} × ${item.height} (${String.format(Locale.US, "%.1f", mp)} MP)"
        } else {
            "${item.width} × ${item.height}"
        }
    } else "Unknown"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledPalette.SurfaceContainer,
        title = { Text("Media Info", color = AmoledPalette.OnSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow("File", item.displayName)
                HorizontalDivider(color = AmoledPalette.OutlineVariant)
                InfoRow("Date", formattedDate)
                InfoRow("Dimensions", dimsText)
                InfoRow("Size", sizeText)
                InfoRow("Format", item.mimeType.ifBlank { "Unknown" })
                if (item.isVideo && item.durationMs > 0L) {
                    InfoRow("Duration", formatMs(item.durationMs))
                }
                InfoRow("Folder", item.relativePath.ifBlank { item.bucketName })
                if (item.badgeLabel.isNotEmpty()) {
                    InfoRow("Tag", item.badgeLabel)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = AmoledPalette.Primary)
            }
        },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = AmoledPalette.OnSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MonoSmTextStyle,
            color = AmoledPalette.OnSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}
