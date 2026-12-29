package com.amoled.gallery.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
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
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import coil.compose.AsyncImage
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.editor.EditorTool
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.util.MediaInspectorDetails
import com.amoled.gallery.util.MediaMetadataInspector
import com.amoled.gallery.video.AudioBalanceMath
import com.amoled.gallery.video.PlaybackSpeedPresets
import com.amoled.gallery.video.VideoAspectMode
import com.amoled.gallery.video.VideoLoopMode
import com.amoled.gallery.video.VideoTrackOption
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
    audioBalance: Float = 0f,
    monoAudioEnabled: Boolean = false,
    onAudioBalanceChange: (Float) -> Unit = {},
    onMonoToggle: (Boolean) -> Unit = {},
    onEnterPip: () -> Unit = {},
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
    var showPlayerControlsSheet by remember { mutableStateOf(false) }
    var showShareMenu by remember { mutableStateOf(false) }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var isCapturingFrame by remember { mutableStateOf(false) }

    // Media3 ExoPlayer creator controls state
    var videoPlaying by remember { mutableStateOf(false) }
    var videoMuted by remember { mutableStateOf(false) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var videoDurationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf(VideoAspectMode.FIT) }
    var loopMode by remember { mutableStateOf(VideoLoopMode.SINGLE) }
    var loopAMs by remember { mutableStateOf<Long?>(null) }
    var loopBMs by remember { mutableStateOf<Long?>(null) }
    var tracksVersion by remember { mutableIntStateOf(0) }
    var activeExoHandle by remember { mutableStateOf<ExoPlayerHandle?>(null) }

    val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()

    LaunchedEffect(currentItem.uriString) {
        isCurrentPageZoomed = false
        videoPlaying = false
        videoPositionMs = 0L
        videoDurationMs = currentItem.durationMs
        loopAMs = null
        loopBMs = null
        activeExoHandle = null
        showShareMenu = false
        showPlayerControlsSheet = false
        onCurrentItemChanged(currentItem)
    }

    fun captureCurrentFrame() {
        if (!currentItem.isVideo || isCapturingFrame) return
        activeExoHandle?.pause()
        videoPlaying = false
        val captureMs = activeExoHandle?.currentPositionMs() ?: videoPositionMs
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

    BackHandler(enabled = showInspectorSheet || showPlayerControlsSheet || showShareMenu) {
        when {
            showShareMenu -> showShareMenu = false
            showPlayerControlsSheet -> showPlayerControlsSheet = false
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
                ExoVideoPlayerPage(
                    item = item,
                    isActive = isActive,
                    isMuted = videoMuted,
                    playbackSpeed = playbackSpeed,
                    aspectMode = aspectMode,
                    loopMode = loopMode,
                    loopAMs = loopAMs,
                    loopBMs = loopBMs,
                    audioBalance = audioBalance,
                    monoAudioEnabled = monoAudioEnabled,
                    onToggleChrome = { chromeVisible = !chromeVisible },
                    onPlayerReady = { handle ->
                        if (isActive) {
                            activeExoHandle = handle
                            tracksVersion++
                        }
                    },
                    onTracksChanged = { if (isActive) tracksVersion++ },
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
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        text = buildString {
                            append("${pagerState.currentPage + 1} / ${items.size}")
                            if (currentItem.badgeLabel.isNotEmpty()) append(" · ${currentItem.badgeLabel}")
                            if (currentItem.isVideo && kotlin.math.abs(audioBalance) >= 0.03f) {
                                append(" · ${AudioBalanceMath.formatBalanceLabel(audioBalance)}")
                            }
                        },
                        style = MonoSmTextStyle,
                        color = AmoledPalette.OnSurfaceVariant,
                        maxLines = 1,
                    )
                }

                if (currentItem.isVideo) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.9f))
                            .clickable(onClick = onEnterPip),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PictureInPictureAlt,
                            contentDescription = "Picture in Picture",
                            tint = AmoledPalette.OnSurface,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.9f))
                            .clickable { showPlayerControlsSheet = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "Audio & player controls",
                            tint = AmoledPalette.Primary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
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
                            colors = listOf(Color.Transparent, AmoledPalette.Scrim.copy(alpha = 0.94f))
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                                onValueChange = { frac ->
                                    val target = (frac * safeDuration).toLong()
                                    videoPositionMs = target
                                    activeExoHandle?.seekExact(target)
                                },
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
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                IconButton(
                                    onClick = { activeExoHandle?.stepFrame(-FRAME_STEP_MS) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Outlined.SkipPrevious, "Previous frame", tint = AmoledPalette.OnSurface, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { activeExoHandle?.togglePlayPause() },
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
                                IconButton(
                                    onClick = { activeExoHandle?.stepFrame(FRAME_STEP_MS) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Outlined.SkipNext, "Next frame", tint = AmoledPalette.OnSurface, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { videoMuted = !videoMuted },
                                    modifier = Modifier.size(30.dp),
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
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                // Quick Speed chip
                                Text(
                                    text = PlaybackSpeedPresets.format(playbackSpeed),
                                    style = MonoSmTextStyle.copy(fontSize = 10.sp),
                                    color = AmoledPalette.Primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(AmoledPalette.SurfaceContainer)
                                        .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                                        .clickable {
                                            val idx = PlaybackSpeedPresets.All.indexOfFirst { kotlin.math.abs(it - playbackSpeed) < 0.01f }
                                            playbackSpeed = PlaybackSpeedPresets.All[(idx + 1) % PlaybackSpeedPresets.All.size]
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                                // Quick Aspect Ratio toggle
                                IconButton(
                                    onClick = {
                                        val modes = VideoAspectMode.entries
                                        aspectMode = modes[(modes.indexOf(aspectMode) + 1) % modes.size]
                                        onNotify("Aspect: ${aspectMode.label}")
                                    },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Outlined.AspectRatio, "Aspect ratio", tint = AmoledPalette.OnSurfaceVariant, modifier = Modifier.size(17.dp))
                                }
                                // Frame PNG capture
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(AmoledPalette.PrimaryContainer)
                                        .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.45f), CircleShape)
                                        .clickable(enabled = !isCapturingFrame, onClick = ::captureCurrentFrame)
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isCapturingFrame) {
                                        CircularProgressIndicator(color = AmoledPalette.Primary, strokeWidth = 2.dp, modifier = Modifier.size(12.dp))
                                    } else {
                                        Icon(Icons.Outlined.CameraAlt, "Capture PNG frame", tint = AmoledPalette.Primary, modifier = Modifier.size(13.dp))
                                    }
                                    Text("PNG", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = AmoledPalette.OnPrimaryContainer)
                                }
                            }
                        }
                    }
                }

                // AMOLED glass pill action bar: Edit · Blur · Share (with clean no-EXIF) · Trash · Info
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
                                activeExoHandle?.pause()
                                onEdit(currentItem, null)
                            }
                            .padding(horizontal = 15.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Outlined.Edit, "Edit", tint = AmoledPalette.OnPrimary, modifier = Modifier.size(17.dp))
                        Text("Edit", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.OnPrimary)
                    }

                    if (!currentItem.isVideo) {
                        ViewerIconAction(
                            icon = Icons.Outlined.BlurOn,
                            label = "Blur",
                            tint = AmoledPalette.OnSurface,
                            onClick = { onEdit(currentItem, EditorTool.BLUR) },
                        )
                    } else {
                        ViewerIconAction(
                            icon = Icons.Outlined.Tune,
                            label = "Audio",
                            tint = AmoledPalette.Primary,
                            onClick = { showPlayerControlsSheet = true },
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
                                onClick = { showShareMenu = false; onShare(currentItem, null) },
                            )
                            DropdownMenuItem(
                                text = { Text("Share without EXIF", color = AmoledPalette.Primary) },
                                leadingIcon = { Icon(Icons.Outlined.Security, null, tint = AmoledPalette.Primary) },
                                onClick = { showShareMenu = false; onShare(currentItem, true) },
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

    if (showPlayerControlsSheet && currentItem.isVideo) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val audioTracks = remember(activeExoHandle, tracksVersion) {
            activeExoHandle?.extractTracks(isAudio = true).orEmpty()
        }
        val subtitleTracks = remember(activeExoHandle, tracksVersion) {
            activeExoHandle?.extractTracks(isAudio = false).orEmpty()
        }
        ModalBottomSheet(
            onDismissRequest = { showPlayerControlsSheet = false },
            sheetState = sheetState,
            containerColor = AmoledPalette.SurfaceContainer,
            contentColor = AmoledPalette.OnSurface,
        ) {
            VideoPlayerControlsSheet(
                playbackSpeed = playbackSpeed,
                aspectMode = aspectMode,
                loopMode = loopMode,
                loopAMs = loopAMs,
                loopBMs = loopBMs,
                currentPositionMs = videoPositionMs,
                audioBalance = audioBalance,
                monoAudioEnabled = monoAudioEnabled,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                onSpeedChange = { playbackSpeed = it },
                onAspectModeChange = { aspectMode = it },
                onLoopModeChange = { loopMode = it },
                onSetLoopA = { loopAMs = it; onNotify("Loop A set at ${formatMs(it)}") },
                onSetLoopB = { loopBMs = it; onNotify("Loop B set at ${formatMs(it)}") },
                onClearLoopAB = { loopAMs = null; loopBMs = null; loopMode = VideoLoopMode.SINGLE },
                onAudioBalanceChange = onAudioBalanceChange,
                onMonoToggle = onMonoToggle,
                onSelectTrack = { track: VideoTrackOption ->
                    activeExoHandle?.selectTrack(track)
                    tracksVersion++
                },
                onDisableSubtitles = {
                    activeExoHandle?.disableSubtitles()
                    tracksVersion++
                },
                onOpenSystemBalance = {
                    if (!AudioBalanceMath.openSystemAudioBalanceSettings(context)) {
                        onNotify("Open Android Settings → Accessibility → Audio balance")
                    }
                },
            )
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
