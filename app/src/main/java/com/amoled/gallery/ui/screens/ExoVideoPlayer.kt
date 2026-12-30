package com.amoled.gallery.ui.screens

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.annotation.OptIn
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.theme.AmoledPalette
import com.amoled.gallery.ui.theme.AmoledRadius
import com.amoled.gallery.ui.theme.MonoSmTextStyle
import com.amoled.gallery.video.AudioBalanceMath
import com.amoled.gallery.video.AudioBalanceProcessor
import com.amoled.gallery.video.ExternalVideoPlayerHelper
import com.amoled.gallery.video.PlaybackSpeedPresets
import com.amoled.gallery.video.VideoAspectMode
import com.amoled.gallery.video.VideoLoopMode
import com.amoled.gallery.video.VideoTrackOption
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class ExoPlayerHandle(
    val player: ExoPlayer,
    val balanceProcessor: AudioBalanceProcessor,
) {
    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun pause() {
        player.pause()
    }

    fun seekExact(targetMs: Long) {
        val dur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(targetMs.coerceIn(0L, dur))
    }

    fun stepFrame(deltaMs: Long) {
        player.pause()
        seekExact(player.currentPosition + deltaMs)
    }

    fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    fun extractTracks(isAudio: Boolean): List<VideoTrackOption> {
        val desiredType = if (isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val out = ArrayList<VideoTrackOption>()
        val groups = player.currentTracks.groups
        for (gIdx in groups.indices) {
            val group = groups[gIdx]
            if (group.type != desiredType) continue
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                val label = fmt.label?.takeIf { it.isNotBlank() }
                    ?: lang?.let { Locale(it).displayLanguage }
                    ?: if (isAudio) "Audio ${out.size + 1}" else "Subtitle ${out.size + 1}"
                val extra = if (isAudio && fmt.channelCount > 0) " (${fmt.channelCount}ch)" else ""
                out.add(
                    VideoTrackOption(
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        label = "$label$extra",
                        language = lang,
                        isSelected = group.isTrackSelected(tIdx),
                        isAudio = isAudio,
                    )
                )
            }
        }
        return out
    }

    fun selectTrack(option: VideoTrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val params = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(if (option.isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        player.trackSelectionParameters = params
    }

    fun disableSubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }
}

@OptIn(UnstableApi::class)
@Composable
fun ExoVideoPlayerPage(
    item: MediaItem,
    isActive: Boolean,
    isMuted: Boolean,
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    loopMode: VideoLoopMode,
    loopAMs: Long?,
    loopBMs: Long?,
    audioBalance: Float,
    monoAudioEnabled: Boolean,
    onToggleChrome: () -> Unit,
    onUserInteraction: () -> Unit = {},
    onZoomChanged: (Boolean) -> Unit = {},
    onPlayerReady: (ExoPlayerHandle) -> Unit,
    onTracksChanged: () -> Unit,
    onPlaybackStateChanged: (playing: Boolean, positionMs: Long, durationMs: Long) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val balanceProcessor = remember(item.uriString) {
        AudioBalanceProcessor().apply {
            balance = audioBalance
            monoEnabled = monoAudioEnabled
        }
    }

    var useSoftwareFirst by remember(item.uriString) { mutableStateOf(false) }

    val exoPlayer = remember(item.uriString, useSoftwareFirst) {
        val codecSelector = MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
            val infos = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
            if (useSoftwareFirst) {
                infos.sortedByDescending { info ->
                    val n = info.name.lowercase(Locale.US)
                    n.startsWith("c2.android.") || n.startsWith("omx.google.") || info.softwareOnly
                }
            } else {
                infos
            }
        }

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(balanceProcessor))
                    .build()
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(codecSelector)

        // Enable wide container & seeking flags across MP4, MKV, WebM, MOV, AVI, FLV, MPEG-TS
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
            .setMp4ExtractorFlags(Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS)
            .setFragmentedMp4ExtractorFlags(
                FragmentedMp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS or
                    FragmentedMp4Extractor.FLAG_WORKAROUND_IGNORE_TFDT_BOX
            )
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setAdtsExtractorFlags(AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context, extractorsFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .build()
            .apply {
                setMediaItem(Media3Item.fromUri(item.uri))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
            }
    }

    val handle = remember(exoPlayer) { ExoPlayerHandle(exoPlayer, balanceProcessor) }

    val likelyPlayitLocked = remember(item.uriString, item.displayName, item.relativePath, item.mimeType, item.durationMs) {
        ExternalVideoPlayerHelper.isLikelyPlayitLocked(
            displayName = item.displayName,
            relativePath = item.relativePath,
            mimeType = item.mimeType,
            durationMs = item.durationMs,
        )
    }

    var playerError by remember(item.uriString) {
        mutableStateOf<String?>(
            if (likelyPlayitLocked) {
                "This file appears to use a proprietary PLAYit-locked format that standard Android codecs cannot decode."
            } else null
        )
    }
    var unsupportedTrackHint by remember(item.uriString) { mutableStateOf<String?>(null) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIconIsVolume by remember { mutableStateOf(false) }
    var doubleTapFeedback by remember { mutableStateOf<String?>(null) }
    var boxWidthPx by remember { mutableFloatStateOf(1f) }
    var boxHeightPx by remember { mutableFloatStateOf(1f) }

    // Smooth pinch-to-zoom & pan state
    var zoomScale by remember(item.uriString) { mutableFloatStateOf(1f) }
    var panOffset by remember(item.uriString) { mutableStateOf(Offset.Zero) }
    var showZoomToast by remember(item.uriString) { mutableStateOf(false) }

    LaunchedEffect(isActive) {
        if (!isActive) {
            zoomScale = 1f
            panOffset = Offset.Zero
            showZoomToast = false
            onZoomChanged(false)
        }
    }

    LaunchedEffect(zoomScale) {
        onZoomChanged(zoomScale > 1.04f)
        if (zoomScale > 1.04f) {
            showZoomToast = true
            delay(1100L)
            showZoomToast = false
        } else {
            showZoomToast = false
        }
    }

    // Live DSP balance & mono updates (zero audio dropout)
    LaunchedEffect(audioBalance, monoAudioEnabled) {
        balanceProcessor.balance = audioBalance
        balanceProcessor.monoEnabled = monoAudioEnabled
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed.coerceIn(0.5f, 2.0f))
    }

    LaunchedEffect(loopMode) {
        exoPlayer.repeatMode = when (loopMode) {
            VideoLoopMode.OFF -> Player.REPEAT_MODE_OFF
            VideoLoopMode.SINGLE, VideoLoopMode.AB -> Player.REPEAT_MODE_ONE
        }
    }

    LaunchedEffect(isActive, handle) {
        if (isActive) {
            onPlayerReady(handle)
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.playWhenReady = false
            exoPlayer.pause()
        }
    }

    // Lifecycle-safe pause/resume (continues smoothly in PiP mode)
    DisposableEffect(lifecycleOwner, exoPlayer, isActive) {
        val observer = LifecycleEventObserver { _, event ->
            val inPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                activity?.isInPictureInPictureMode == true
            } else false
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (!inPip) exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> if (isActive && playerError == null) exoPlayer.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val isDecoderErr = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                if (isDecoderErr && !useSoftwareFirst) {
                    useSoftwareFirst = true
                    return
                }
                val hint = when {
                    isDecoderErr ->
                        "Unsupported codec on this device (tried software fallback). Open in PLAYit, VLC, or MX Player."
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                        "Proprietary or unsupported container (e.g. PLAYit-locked). Open with an external player."
                    else -> error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
                }
                playerError = hint
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                    onPlaybackStateChanged(exoPlayer.isPlaying, exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // Warn gracefully if a container has video/audio tracks whose codec is unsupported
                var hasAnyAudio = false
                var hasSupportedAudio = false
                var hasAnyVideo = false
                var hasSupportedVideo = false
                for (g in tracks.groups) {
                    if (g.type == C.TRACK_TYPE_AUDIO) {
                        hasAnyAudio = true
                        if (g.isSupported) hasSupportedAudio = true
                    } else if (g.type == C.TRACK_TYPE_VIDEO) {
                        hasAnyVideo = true
                        if (g.isSupported) hasSupportedVideo = true
                    }
                }
                unsupportedTrackHint = when {
                    hasAnyVideo && !hasSupportedVideo -> "Video codec unsupported"
                    hasAnyAudio && !hasSupportedAudio -> "Audio codec unsupported"
                    else -> null
                }
                onTracksChanged()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Polling loop for smooth seekbar + exact A-B loop enforcement
    LaunchedEffect(isActive, exoPlayer, loopMode, loopAMs, loopBMs) {
        while (isActive) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.takeIf { it > 0L } ?: item.durationMs
            if (loopMode == VideoLoopMode.AB && loopAMs != null && loopBMs != null && loopBMs > loopAMs + 200L) {
                if (pos >= loopBMs || pos < loopAMs - 250L) {
                    exoPlayer.seekTo(loopAMs)
                }
            }
            onPlaybackStateChanged(exoPlayer.isPlaying, pos, dur)
            delay(150L)
        }
    }

    LaunchedEffect(doubleTapFeedback) {
        if (doubleTapFeedback != null) {
            delay(650L)
            doubleTapFeedback = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                boxWidthPx = it.width.toFloat().coerceAtLeast(1f)
                boxHeightPx = it.height.toFloat().coerceAtLeast(1f)
            }
            // Tap to toggle chrome · Double-tap left/right to seek ±10s, center to play/pause
            .pointerInput(exoPlayer) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = { offset ->
                        onUserInteraction()
                        val isLeft = offset.x < boxWidthPx * 0.38f
                        val isRight = offset.x > boxWidthPx * 0.62f
                        when {
                            isLeft -> {
                                handle.seekExact(exoPlayer.currentPosition - 10_000L)
                                doubleTapFeedback = "-10s"
                            }
                            isRight -> {
                                handle.seekExact(exoPlayer.currentPosition + 10_000L)
                                doubleTapFeedback = "+10s"
                            }
                            zoomScale > 1.05f -> {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            }
                            else -> handle.togglePlayPause()
                        }
                    },
                )
            }
            // Combined Pinch-to-Zoom + Pan + 1-finger Brightness (left) / Volume (right) drag
            .pointerInput(activity, audioManager) {
                var isVerticalGesture = false
                var gestureDecided = false
                var adjustingBrightness = true
                var startBrightness = 0.5f
                var startVol = 0f
                var maxVol = 15

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    isVerticalGesture = false
                    gestureDecided = false
                    adjustingBrightness = down.position.x < boxWidthPx * 0.5f
                    if (adjustingBrightness) {
                        val current = activity?.window?.attributes?.screenBrightness ?: -1f
                        startBrightness = if (current in 0f..1f) current else 0.5f
                    } else if (audioManager != null) {
                        maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        startVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                    }

                    var totalDx = 0f
                    var totalDy = 0f
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            // Actual multi-touch pinch-to-zoom + pan
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val rawScale = zoomScale * zoomChange
                            val newScale = if (rawScale < 1.04f) 1f else rawScale.coerceIn(1f, 4f)
                            zoomScale = newScale
                            if (newScale > 1.04f) {
                                val maxX = (boxWidthPx * (newScale - 1f)) / 2f
                                val maxY = (boxHeightPx * (newScale - 1f)) / 2f
                                panOffset = Offset(
                                    x = (panOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (panOffset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            } else {
                                panOffset = Offset.Zero
                            }
                            gestureHudLabel = null
                            event.changes.forEach { it.consume() }
                        } else if (pressedCount == 1 && zoomScale > 1.04f) {
                            // Single-finger panning ONLY while zoomed (never alters zoomScale!)
                            val change = event.changes.first()
                            val pan = change.position - change.previousPosition
                            val maxX = (boxWidthPx * (zoomScale - 1f)) / 2f
                            val maxY = (boxHeightPx * (zoomScale - 1f)) / 2f
                            panOffset = Offset(
                                x = (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (panOffset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                            change.consume()
                        } else if (pressedCount == 1) {
                            val change = event.changes.first()
                            val delta = change.position - change.previousPosition
                            totalDx += delta.x
                            totalDy += delta.y
                            if (!gestureDecided && (abs(totalDy) > 18f || abs(totalDx) > 18f)) {
                                gestureDecided = true
                                isVerticalGesture = abs(totalDy) > abs(totalDx) * 1.25f
                            }
                            if (isVerticalGesture) {
                                change.consume()
                                val fracDelta = -delta.y / (boxHeightPx * 0.7f)
                                if (adjustingBrightness && activity != null) {
                                    startBrightness = (startBrightness + fracDelta).coerceIn(0.05f, 1f)
                                    val lp = activity.window.attributes
                                    lp.screenBrightness = startBrightness
                                    activity.window.attributes = lp
                                    gestureHudIconIsVolume = false
                                    gestureHudLabel = "Brightness ${(startBrightness * 100).roundToInt()}%"
                                } else if (audioManager != null) {
                                    startVol = (startVol + fracDelta).coerceIn(0f, 1f)
                                    val targetInt = (startVol * maxVol).roundToInt().coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetInt, 0)
                                    gestureHudIconIsVolume = true
                                    gestureHudLabel = "Volume ${(startVol * 100).roundToInt()}%"
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    gestureHudLabel = null
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = aspectMode.resizeMode
                    keepScreenOn = true
                }
            },
            update = { view ->
                view.resizeMode = aspectMode.resizeMode
                if (view.player !== exoPlayer) view.player = exoPlayer
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                },
        )

        // Transient centered toast shown ONLY while actively zooming (fades out after 1.1s)
        AnimatedVisibility(
            visible = showZoomToast,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Text(
                text = String.format(Locale.US, "%.1f×", zoomScale),
                style = MaterialTheme.typography.titleMedium,
                color = AmoledPalette.Primary,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.Scrim.copy(alpha = 0.74f))
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.5f), CircleShape)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }

        // Non-intrusive warning pill positioned safely near top edge (never over video center)
        val trackWarn = unsupportedTrackHint
        if (trackWarn != null && playerError == null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.86f))
                    .border(1.dp, AmoledPalette.Error.copy(alpha = 0.5f), CircleShape)
                    .clickable {
                        ExternalVideoPlayerHelper.openInPlayitOrExternal(context, item.uri, item.mimeType, preferPlayit = true)
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = AmoledPalette.Error, modifier = Modifier.size(14.dp))
                Text(
                    text = "$trackWarn · Open in PLAYit",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmoledPalette.OnSurface,
                )
            }
        }

        // Double-tap seek indicator
        AnimatedVisibility(
            visible = doubleTapFeedback != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.Scrim.copy(alpha = 0.78f))
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (doubleTapFeedback?.startsWith("-") == true) Icons.Outlined.FastRewind else Icons.Outlined.FastForward,
                    contentDescription = null,
                    tint = AmoledPalette.Primary,
                )
                Text(doubleTapFeedback.orEmpty(), style = MaterialTheme.typography.titleMedium, color = AmoledPalette.OnSurface)
            }
        }

        // Brightness / Volume gesture HUD
        AnimatedVisibility(
            visible = gestureHudLabel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 68.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh.copy(alpha = 0.88f))
                    .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (gestureHudIconIsVolume) Icons.AutoMirrored.Outlined.VolumeUp else Icons.Outlined.Brightness6,
                    contentDescription = null,
                    tint = AmoledPalette.Primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(gestureHudLabel.orEmpty(), style = MonoSmTextStyle, color = AmoledPalette.OnSurface)
            }
        }

        // Clean, non-intrusive error banner with Retry & Open in PLAYit / External Player
        val err = playerError
        if (err != null) {
            val hasPlayit = remember(context) { ExternalVideoPlayerHelper.isPlayitInstalled(context) }
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(AmoledRadius.Lg))
                    .background(AmoledPalette.SurfaceContainer.copy(alpha = 0.94f))
                    .border(1.dp, AmoledPalette.Error.copy(alpha = 0.5f), RoundedCornerShape(AmoledRadius.Lg))
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = AmoledPalette.Error, modifier = Modifier.size(30.dp))
                Text(
                    text = if (likelyPlayitLocked) "PLAYit-protected / unsupported stream" else "Can't decode this video natively",
                    style = MaterialTheme.typography.titleMedium,
                    color = AmoledPalette.OnSurface,
                )
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = AmoledPalette.OnSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        playerError = null
                        exoPlayer.prepare()
                        exoPlayer.play()
                    }) {
                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                    Button(
                        onClick = {
                            ExternalVideoPlayerHelper.openInPlayitOrExternal(
                                context = context,
                                uri = item.uri,
                                mimeType = item.mimeType,
                                preferPlayit = hasPlayit || likelyPlayitLocked,
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AmoledPalette.Primary, contentColor = AmoledPalette.OnPrimary),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (hasPlayit) "Open in PLAYit" else "External Player")
                    }
                }
            }
        }
    }
}

@Composable
fun VideoPlayerControlsSheet(
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    loopMode: VideoLoopMode,
    loopAMs: Long?,
    loopBMs: Long?,
    currentPositionMs: Long,
    audioBalance: Float,
    monoAudioEnabled: Boolean,
    audioTracks: List<VideoTrackOption>,
    subtitleTracks: List<VideoTrackOption>,
    onSpeedChange: (Float) -> Unit,
    onAspectModeChange: (VideoAspectMode) -> Unit,
    onLoopModeChange: (VideoLoopMode) -> Unit,
    onSetLoopA: (Long) -> Unit,
    onSetLoopB: (Long) -> Unit,
    onClearLoopAB: () -> Unit,
    onAudioBalanceChange: (Float) -> Unit,
    onMonoToggle: (Boolean) -> Unit,
    onSelectTrack: (VideoTrackOption) -> Unit,
    onDisableSubtitles: () -> Unit,
    onOpenSystemBalance: () -> Unit,
    onOpenExternal: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Tune, null, tint = AmoledPalette.Primary, modifier = Modifier.size(20.dp))
                Text("Player & Audio Controls", style = MaterialTheme.typography.titleLarge, color = AmoledPalette.OnSurface)
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .clickable(onClick = onOpenExternal)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = AmoledPalette.Primary, modifier = Modifier.size(13.dp))
                Text("External", style = MaterialTheme.typography.labelSmall, color = AmoledPalette.Primary)
            }
        }

        // Earbud Left/Right Balance Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AmoledRadius.Md))
                .background(AmoledPalette.SurfaceContainerHigh)
                .border(1.dp, AmoledPalette.Primary.copy(alpha = 0.25f), RoundedCornerShape(AmoledRadius.Md))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Headphones, null, tint = AmoledPalette.Primary, modifier = Modifier.size(18.dp))
                    Text("Earbud L / R Balance", style = MaterialTheme.typography.titleSmall, color = AmoledPalette.OnSurface)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(AudioBalanceMath.formatBalanceLabel(audioBalance), style = MonoSmTextStyle, color = AmoledPalette.Primary)
                    Text(
                        text = "Center",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmoledPalette.OnPrimaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AmoledPalette.PrimaryContainer)
                            .clickable { onAudioBalanceChange(0f) }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("L", style = MonoSmTextStyle, color = AmoledPalette.OnSurfaceVariant)
                Slider(
                    value = audioBalance,
                    onValueChange = onAudioBalanceChange,
                    valueRange = -1f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = AmoledPalette.Primary,
                        activeTrackColor = AmoledPalette.Primary,
                        inactiveTrackColor = AmoledPalette.SurfaceContainerHighest,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text("R", style = MonoSmTextStyle, color = AmoledPalette.OnSurfaceVariant)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mono Audio Downmix", style = MaterialTheme.typography.bodyMedium, color = AmoledPalette.OnSurface)
                    Text("Combine stereo L+R for single earbud", style = MaterialTheme.typography.bodySmall, color = AmoledPalette.OnSurfaceVariant)
                }
                Switch(
                    checked = monoAudioEnabled,
                    onCheckedChange = onMonoToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AmoledPalette.OnPrimary,
                        checkedTrackColor = AmoledPalette.Primary,
                        uncheckedThumbColor = AmoledPalette.Outline,
                        uncheckedTrackColor = AmoledPalette.SurfaceContainerHighest,
                    ),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(AmoledPalette.SurfaceContainer)
                    .border(1.dp, AmoledPalette.OutlineVariant, CircleShape)
                    .clickable(onClick = onOpenSystemBalance)
                    .padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.GraphicEq, null, tint = AmoledPalette.Primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("System Audio Balance (Bluetooth)", style = MaterialTheme.typography.labelMedium, color = AmoledPalette.Primary)
            }
        }

        // Playback Speed
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Playback Speed", style = MaterialTheme.typography.labelLarge, color = AmoledPalette.OnSurface)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlaybackSpeedPresets.All.forEach { spd ->
                    SheetChoiceChip(
                        label = PlaybackSpeedPresets.format(spd),
                        selected = abs(playbackSpeed - spd) < 0.01f,
                        onClick = { onSpeedChange(spd) },
                    )
                }
            }
        }

        // Aspect Ratio & Loop Mode
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge, color = AmoledPalette.OnSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoAspectMode.entries.forEach { mode ->
                        SheetChoiceChip(label = mode.label, selected = aspectMode == mode, onClick = { onAspectModeChange(mode) })
                    }
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Loop", style = MaterialTheme.typography.labelLarge, color = AmoledPalette.OnSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoLoopMode.entries.forEach { mode ->
                        SheetChoiceChip(label = mode.label, selected = loopMode == mode, onClick = { onLoopModeChange(mode) })
                    }
                }
            }
        }

        // A-B Loop markers
        if (loopMode == VideoLoopMode.AB) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AmoledRadius.Sm))
                    .background(AmoledPalette.SurfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "A: ${loopAMs?.let { formatTimeShort(it) } ?: "--"}  ·  B: ${loopBMs?.let { formatTimeShort(it) } ?: "--"}",
                    style = MonoSmTextStyle,
                    color = AmoledPalette.Primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SheetChoiceChip("Set A", selected = loopAMs != null, onClick = { onSetLoopA(currentPositionMs) })
                    SheetChoiceChip("Set B", selected = loopBMs != null, onClick = { onSetLoopB(currentPositionMs) })
                    SheetChoiceChip("Clear", selected = false, onClick = onClearLoopAB)
                }
            }
        }

        // Audio & Subtitle Tracks
        if (audioTracks.isNotEmpty()) {
            HorizontalDivider(color = AmoledPalette.OutlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Audiotrack, null, tint = AmoledPalette.Primary, modifier = Modifier.size(16.dp))
                    Text("Audio Tracks", style = MaterialTheme.typography.labelLarge, color = AmoledPalette.OnSurface)
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    audioTracks.forEach { track ->
                        SheetChoiceChip(label = track.label, selected = track.isSelected, onClick = { onSelectTrack(track) })
                    }
                }
            }
        }

        if (subtitleTracks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Subtitles, null, tint = AmoledPalette.Primary, modifier = Modifier.size(16.dp))
                    Text("Subtitles", style = MaterialTheme.typography.labelLarge, color = AmoledPalette.OnSurface)
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val noneSelected = subtitleTracks.none { it.isSelected }
                    SheetChoiceChip(label = "Off", selected = noneSelected, onClick = onDisableSubtitles)
                    subtitleTracks.forEach { track ->
                        SheetChoiceChip(label = track.label, selected = track.isSelected, onClick = { onSelectTrack(track) })
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun SheetChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
        color = if (selected) AmoledPalette.OnPrimary else AmoledPalette.OnSurface,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AmoledPalette.Primary else AmoledPalette.SurfaceContainerHigh)
            .border(1.dp, if (selected) AmoledPalette.Primary else AmoledPalette.OutlineVariant, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

private fun formatTimeShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "${totalSec / 60L}:${(totalSec % 60L).toString().padStart(2, '0')}"
}
