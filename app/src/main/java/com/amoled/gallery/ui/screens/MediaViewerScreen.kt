package com.amoled.gallery.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.editor.EditorTool
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.util.MediaInspectorDetails
import com.amoled.gallery.util.MediaMetadataInspector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val FRAME_STEP_MS = 33L // ~1 frame at 30fps

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    items: List<MediaItem>,
    initialItemUri: String,
    onBack: () -> Unit,
    onEdit: (MediaItem, EditorTool?) -> Unit,
    onShare: (MediaItem, Boolean?) -> Unit,
    onDelete: (MediaItem) -> Unit,
    onFrameCaptured: (Uri) -> Unit,
    onNotify: (String) -> Unit,
    onCurrentItemChanged: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val initialIndex = remember(initialItemUri, items.size) {
        items.indexOfFirst { it.uriString == initialItemUri }.coerceIn(0, items.lastIndex)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { items.size }

    var chromeVisible by remember { mutableStateOf(true) }
    var showInspectorSheet by remember { mutableStateOf(false) }
    var showShareMenu by remember { mutableStateOf(false) }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var isCapturingFrame by remember { mutableStateOf(false) }

    // Video state hoisted so the bottom bar shows seekbar, frame-step, mute, and PNG capture
    var videoPlaying by remember { mutableStateOf(false) }
    var videoMuted by remember { mutableStateOf(false) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var videoDurationMs by remember { mutableLongStateOf(0L) }
    var activeVideoView by remember { mutableStateOf<VideoView?>(null) }
    var activeMediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()

    LaunchedEffect(currentItem.uriString) {
        isCurrentPageZoomed = false
        videoPlaying = false
        videoPositionMs = 0L
        videoDurationMs = currentItem.durationMs
        activeMediaPlayer = null
        showShareMenu = false
        onCurrentItemChanged(currentItem)
    }

    fun seekExact(targetMs: Long) {
        val dur = maxOf(videoDurationMs, currentItem.durationMs, 1L)
        val clamped = targetMs.coerceIn(0L, dur)
        videoPositionMs = clamped
        val mp = activeMediaPlayer
        val vv = activeVideoView
        if (mp != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { mp.seekTo(clamped, MediaPlayer.SEEK_CLOSEST) }
                .onFailure { vv?.seekTo(clamped.toInt()) }
        } else {
            vv?.seekTo(clamped.toInt())
        }
    }

    fun stepFrame(deltaMs: Long) {
        val vv = activeVideoView ?: return
        if (vv.isPlaying) {
            runCatching { vv.pause() }
            videoPlaying = false
        }
        val currentMs = runCatching { vv.currentPosition.toLong() }.getOrDefault(videoPositionMs)
        seekExact(currentMs + deltaMs)
    }

    fun captureCurrentFrame() {
        if (!currentItem.isVideo || isCapturingFrame) return
        val vv = activeVideoView
        if (vv != null && vv.isPlaying) {
            runCatching { vv.pause() }
            videoPlaying = false
        }
        val captureMs = runCatching { vv?.currentPosition?.toLong() ?: videoPositionMs }.getOrDefault(videoPositionMs)
        scope.launch {
            isCapturingFrame = true
            val res = MediaMetadataInspector.captureVideoFrameToPng(context, currentItem, captureMs)
            isCapturingFrame = false
            res.onSuccess { uri ->
                onNotify("Saved PNG frame at ${formatMsPrecise(captureMs)}")
                onFrameCaptured(uri)
            }.onFailure { err ->
                onNotify("Frame capture failed: ${err.message ?: "Error"}")
            }
        }
    }

    BackHandler(enabled = showInspectorSheet || showShareMenu) {
        when {
            showShareMenu -> showShareMenu = false
            showInspectorSheet -> showInspectorSheet = false
        }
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
                    onVideoViewReady = { view, mp ->
                        if (isActive) {
                            activeVideoView = view
                            if (mp != null) activeMediaPlayer = mp
                        }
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
                        .clickable { showInspectorSheet = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Inspector sheet",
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

        // Bottom overlay chrome: creator video bar + AMOLED action dock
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
                            colors = listOf(Color.Transparent, AmoledPalette.Scrim.copy(alpha = 0.92f))
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Creator Video Controls: seekbar + frame-step (-1f / +1f) + mute + exact PNG frame capture
                if (currentItem.isVideo) {
                    val safeDuration = maxOf(videoDurationMs, currentItem.durationMs, 1L)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AmoledRadius.Md))
                            .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.92f))
                            .border(1.dp, AmoledPalette.OutlineVariant, RoundedCornerShape(AmoledRadius.Md))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = formatMsPrecise(videoPositionMs),
                                style = MonoSmTextStyle.copy(fontSize = 11.sp),
                                color = AmoledPalette.Primary,
                            )
                            Slider(
                                value = (videoPositionMs.toFloat() / safeDuration).coerceIn(0f, 1f),
                                onValueChange = { frac -> seekExact((frac * safeDuration).toLong()) },
                                colors = SliderDefaults.colors(
                                    thumbColor = AmoledPalette.Primary,
                                    activeTrackColor = AmoledPalette.Primary,
                                    inactiveTrackColor = AmoledPalette.SurfaceContainerHighest,
                                ),
                                modifier = Modifier.weight(1f).height(26.dp),
                            )
                            Text(
                                text = formatMs(safeDuration),
                                style = MonoSmTextStyle.copy(fontSize = 11.sp),
                                color = AmoledPalette.OnSurfaceVariant,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                IconButton(onClick = { stepFrame(-FRAME_STEP_MS) }, modifier = Modifier.size(32.dp)) {
                                    Icon(
                                        imageVector = Icons.Outlined.SkipPrevious,
                                        contentDescription = "Previous frame",
                                        tint = AmoledPalette.OnSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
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
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(AmoledPalette.PrimaryContainer),
                                ) {
                                    Icon(
                                        imageVector = if (videoPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                        contentDescription = if (videoPlaying) "Pause" else "Play",
                                        tint = AmoledPalette.Primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(onClick = { stepFrame(FRAME_STEP_MS) }, modifier = Modifier.size(32.dp)) {
                                    Icon(
                                        imageVector = Icons.Outlined.SkipNext,
                                        contentDescription = "Next frame",
                                        tint = AmoledPalette.OnSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { videoMuted = !videoMuted },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (videoMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                                        contentDescription = if (videoMuted) "Unmute" else "Mute",
                                        tint = if (videoMuted) AmoledPalette.Error else AmoledPalette.OnSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AmoledPalette.PrimaryContainer)
                                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.45f), CircleShape)
                                    .clickable(enabled = !isCapturingFrame, onClick = ::captureCurrentFrame)
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isCapturingFrame) {
                                    CircularProgressIndicator(
                                        color = AmoledPalette.Primary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(13.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.CameraAlt,
                                        contentDescription = "Capture PNG frame",
                                        tint = AmoledPalette.Primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = "Frame PNG",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmoledPalette.OnPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                // Refined AMOLED glass pill action bar: Edit · Blur · Share (with clean no-EXIF) · Trash · Info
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
                                onEdit(currentItem, null)
                            }
                            .padding(horizontal = 15.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Edit",
                            tint = AmoledPalette.OnPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "Edit",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmoledPalette.OnPrimary,
                        )
                    }

                    if (!currentItem.isVideo) {
                        ViewerIconAction(
                            icon = Icons.Outlined.BlurOn,
                            label = "Blur",
                            tint = AmoledPalette.OnSurface,
                            onClick = { onEdit(currentItem, EditorTool.BLUR) },
                        )
                    }

                    Box {
                        ViewerIconAction(
                            icon = Icons.Outlined.Share,
                            label = "Share",
                            tint = AmoledPalette.OnSurface,
                            onClick = {
                                if (currentItem.isVideo) onShare(currentItem, null)
                                else showShareMenu = true
                            },
                        )
                        DropdownMenu(
                            expanded = showShareMenu,
                            onDismissRequest = { showShareMenu = false },
                            containerColor = AmoledPalette.SurfaceContainer,
                        ) {
                            DropdownMenuItem(
                                text = { Text("Share (Default)", color = AmoledPalette.OnSurface) },
                                leadingIcon = { Icon(Icons.Outlined.Share, null, tint = AmoledPalette.OnSurfaceVariant) },
                                onClick = {
                                    showShareMenu = false
                                    onShare(currentItem, null)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Share without EXIF", color = AmoledPalette.Primary) },
                                leadingIcon = { Icon(Icons.Outlined.Security, null, tint = AmoledPalette.Primary) },
                                onClick = {
                                    showShareMenu = false
                                    onShare(currentItem, true)
                                },
                            )
                        }
                    }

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
                        onClick = { showInspectorSheet = true },
                    )
                }
            }
        }
    }

    if (showInspectorSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showInspectorSheet = false },
            sheetState = sheetState,
            containerColor = AmoledPalette.SurfaceContainer,
            contentColor = AmoledPalette.OnSurface,
        ) {
            MediaInspectorSheetContent(
                item = currentItem,
                onCopyPath = { text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Media path", text))
                    onNotify("Path copied")
                },
                onShareNoExif = {
                    showInspectorSheet = false
                    onShare(currentItem, true)
                },
            )
        }
    }
}

@Composable
private fun ViewerIconAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(AmoledRadius.Sm))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = tint)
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
    onVideoViewReady: (VideoView, MediaPlayer?) -> Unit,
    onPlaybackStateChanged: (playing: Boolean, positionMs: Long, durationMs: Long) -> Unit,
) {
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var preparedDuration by remember(item.uriString) { mutableIntStateOf(item.durationMs.toInt()) }

    LaunchedEffect(isMuted, mediaPlayerRef) {
        val vol = if (isMuted) 0f else 1f
        runCatching { mediaPlayerRef?.setVolume(vol, vol) }
    }

    LaunchedEffect(isActive, videoViewRef, mediaPlayerRef) {
        val vv = videoViewRef ?: return@LaunchedEffect
        if (isActive) {
            onVideoViewReady(vv, mediaPlayerRef)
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
            delay(180L)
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
                        if (isActive) {
                            onVideoViewReady(this, mp)
                            start()
                        }
                        onPlaybackStateChanged(isActive, 0L, mp.duration.toLong())
                    }
                    videoViewRef = this
                    if (isActive) onVideoViewReady(this, null)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun MediaInspectorSheetContent(
    item: MediaItem,
    onCopyPath: (String) -> Unit,
    onShareNoExif: () -> Unit,
) {
    val context = LocalContext.current
    var details by remember(item.uriString) { mutableStateOf<MediaInspectorDetails?>(null) }

    LaunchedEffect(item.uriString) {
        details = MediaMetadataInspector.inspect(context, item)
    }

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

    val fullPath = buildString {
        if (item.relativePath.isNotBlank()) {
            append(item.relativePath.trimEnd('/'))
            append('/')
        } else if (item.bucketName.isNotBlank()) {
            append(item.bucketName)
            append('/')
        }
        append(item.displayName)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Inspector", style = MaterialTheme.typography.titleLarge, color = AmoledPalette.OnSurface)
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledPalette.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (details?.hasSensitiveExif == true) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AmoledPalette.ErrorContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("EXIF Present", style = MonoSmTextStyle.copy(fontSize = 10.sp), color = AmoledPalette.OnErrorContainer)
                }
            }
        }

        // Core File Specs Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AmoledRadius.Md))
                .background(AmoledPalette.SurfaceContainerHigh)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InspectorRow("Resolution", dimsText)
            InspectorRow("Size", sizeText)
            InspectorRow("Format", item.mimeType.ifBlank { "Unknown" })
            InspectorRow("Modified", formattedDate)
            if (item.isVideo && item.durationMs > 0L) {
                InspectorRow("Duration", formatMs(item.durationMs))
            }
            InspectorRow("Path", fullPath)
        }

        // Camera / Video EXIF Card
        val info = details
        if (info != null) {
            val hasAnyExif = info.cameraMakeModel != null || info.lens != null ||
                info.aperture != null || info.shutterSpeed != null || info.iso != null ||
                info.focalLength != null || info.dateTaken != null || info.gpsCoordinates != null ||
                info.videoBitrateMbps != null || info.videoFrameRate != null

            if (hasAnyExif) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AmoledRadius.Md))
                        .background(AmoledPalette.SurfaceContainerHigh)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (item.isVideo) "Video Stream" else "Camera & EXIF",
                        style = MaterialTheme.typography.labelLarge,
                        color = AmoledPalette.Primary,
                    )
                    info.cameraMakeModel?.let { InspectorRow("Camera", it) }
                    info.lens?.let { InspectorRow("Lens", it) }
                    val exposureLine = listOfNotNull(info.aperture, info.shutterSpeed, info.iso, info.focalLength).joinToString(" · ")
                    if (exposureLine.isNotEmpty()) InspectorRow("Exposure", exposureLine)
                    info.dateTaken?.let { InspectorRow("Captured", it) }
                    info.orientation?.let { InspectorRow("Orientation", it) }
                    info.videoBitrateMbps?.let { InspectorRow("Bitrate", it) }
                    info.videoFrameRate?.let { InspectorRow("Frame Rate", it) }
                    info.gpsCoordinates?.let { InspectorRow("GPS", it) }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AmoledPalette.Primary)
                Spacer(Modifier.width(8.dp))
                Text("Reading EXIF metadata...", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
            }
        }

        // Quick actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .clickable { onCopyPath(fullPath) }
                    .padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.ContentCopy, null, tint = AmoledPalette.OnSurface, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Path", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnSurface)
            }

            if (!item.isVideo) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(AmoledPalette.Primary)
                        .clickable(onClick = onShareNoExif)
                        .padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Security, null, tint = AmoledPalette.OnPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share No EXIF", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnPrimary)
                }
            }
        }

        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun InspectorRow(label: String, value: String) {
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
            style = MonoSmTextStyle.copy(fontSize = 11.sp),
            color = AmoledPalette.OnSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}

private fun formatMsPrecise(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val totalSec = clamped / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val hundredths = (clamped % 1000L) / 10L
    return "$mins:${secs.toString().padStart(2, '0')}.${hundredths.toString().padStart(2, '0')}"
}
