package com.amoled.gallery.video

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class VideoAspectMode(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("Fill", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    CROP("Zoom", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
}

enum class VideoLoopMode(val label: String) {
    OFF("Off"),
    SINGLE("Loop 1"),
    AB("A–B"),
}

data class VideoTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val isSelected: Boolean,
    val isAudio: Boolean,
)

object PlaybackSpeedPresets {
    val All = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    fun format(speed: Float): String {
        val rounded = (speed * 100f).roundToInt() / 100f
        return if (rounded == rounded.toInt().toFloat()) {
            "${rounded.toInt()}.0×"
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.') + "×"
        }
    }
}

/**
 * Pure-Kotlin Left/Right earbud balance math & label formatting (unit-testable on JVM).
 */
object AudioBalanceMath {

    /**
     * Converts balance in [-1.0 (full Left) .. 0.0 (Center) .. +1.0 (full Right)]
     * into linear (leftGain, rightGain) multipliers in [0.0 .. 1.0].
     */
    fun channelGains(balance: Float): Pair<Float, Float> {
        val b = balance.coerceIn(-1f, 1f)
        val left = if (b > 0f) (1f - b).coerceIn(0f, 1f) else 1f
        val right = if (b < 0f) (1f + b).coerceIn(0f, 1f) else 1f
        return left to right
    }

    fun formatBalanceLabel(balance: Float): String {
        val b = balance.coerceIn(-1f, 1f)
        if (abs(b) < 0.03f) return "Center"
        val pct = (abs(b) * 100f).roundToInt().coerceIn(1, 100)
        return if (b < 0f) "L $pct%" else "R $pct%"
    }

    /**
     * Opens Android's Accessibility / Hearing Audio Balance settings so the user can
     * also apply system-wide Left/Right balance across Bluetooth earbuds & other apps.
     */
    fun openSystemAudioBalanceSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent("android.settings.HEARING_AID_SETTINGS"),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SOUND_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching {
                intent.resolveActivity(context.packageManager) != null
            }.getOrDefault(false)
            if (resolved) {
                return runCatching { context.startActivity(intent); true }.getOrDefault(false)
            }
        }
        return false
    }
}

object ExternalVideoPlayerHelper {
    const val PLAYIT_PACKAGE = "com.playit.videoplayer"

    /**
     * Pure-Kotlin heuristic to spot proprietary PLAYit-locked/cached video streams
     * that standard Android MediaCodec/Media3 cannot decode directly.
     */
    fun isLikelyPlayitLocked(
        displayName: String,
        relativePath: String,
        mimeType: String,
        durationMs: Long = 0L,
    ): Boolean {
        val name = displayName.lowercase(Locale.US)
        val path = relativePath.lowercase(Locale.US)
        val mime = mimeType.lowercase(Locale.US)
        val inPlayitDir = path.contains("playit")
        val looksLikePlaceholder = inPlayitDir && durationMs in 1L..8_000L &&
            (name.contains("playit") || name.contains("protect") || name.contains("notice") || mime == "application/octet-stream")
        return name.endsWith(".playit") ||
            name.endsWith(".pdl") ||
            name.contains("_playit") ||
            name.contains("playit_") ||
            (inPlayitDir && (mime == "application/octet-stream" || name.endsWith(".bin") || name.endsWith(".dat"))) ||
            looksLikePlaceholder ||
            mime == "application/octet-stream"
    }

    fun isPlayitInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(PLAYIT_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun openInPlayitOrExternal(
        context: Context,
        uri: Uri,
        mimeType: String,
        preferPlayit: Boolean = false,
    ): Boolean {
        val resolvedMime = mimeType.ifBlank { "video/*" }
        if (preferPlayit && isPlayitInstalled(context)) {
            val direct = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                setPackage(PLAYIT_PACKAGE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching { context.startActivity(direct); true }.getOrDefault(false)
            if (started) return true
        }
        return openExternal(context, uri, resolvedMime)
    }

    fun openExternal(context: Context, uri: Uri, mimeType: String): Boolean {
        val resolvedMime = mimeType.ifBlank { "video/*" }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            val chooser = Intent.createChooser(intent, "Open in PLAYit / External Player")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }.getOrElse {
            runCatching {
                val fallback = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "video/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(
                    Intent.createChooser(fallback, "Open in PLAYit / External Player")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
        }
    }
}

/**
 * Real-time ExoPlayer PCM DSP [AudioProcessor] providing live Left/Right earbud balance
 * (-1.0L .. 0.0 .. +1.0R) and Stereo/Mono downmix with zero player rebuild or audio dropout.
 */
@UnstableApi
class AudioBalanceProcessor : BaseAudioProcessor() {

    @Volatile
    var balance: Float = 0f
        set(value) { field = value.coerceIn(-1f, 1f) }

    @Volatile
    var monoEnabled: Boolean = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.channelCount >= 2 && (
            inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
                inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            )
        return if (supported) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - pos
        if (size <= 0) return

        val bal = balance
        val mono = monoEnabled
        val (leftGain, rightGain) = AudioBalanceMath.channelGains(bal)

        // Fast bypass when completely neutral (zero DSP overhead)
        if (!mono && abs(bal) < 0.01f) {
            val out = replaceOutputBuffer(size)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val out = replaceOutputBuffer(size)

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frameBytes = channels * 2
                var offset = pos
                while (offset + frameBytes <= limit) {
                    val lSample = inputBuffer.getShort(offset).toFloat()
                    val rSample = inputBuffer.getShort(offset + 2).toFloat()
                    val baseL = if (mono) (lSample + rSample) * 0.5f else lSample
                    val baseR = if (mono) baseL else rSample
                    val outL = (baseL * leftGain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    val outR = (baseR * rightGain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    out.putShort(outL)
                    out.putShort(outR)
                    for (ch in 2 until channels) {
                        out.putShort(inputBuffer.getShort(offset + ch * 2))
                    }
                    offset += frameBytes
                }
                inputBuffer.position(limit)
            }

            C.ENCODING_PCM_FLOAT -> {
                val frameBytes = channels * 4
                var offset = pos
                while (offset + frameBytes <= limit) {
                    val lSample = inputBuffer.getFloat(offset)
                    val rSample = inputBuffer.getFloat(offset + 4)
                    val baseL = if (mono) (lSample + rSample) * 0.5f else lSample
                    val baseR = if (mono) baseL else rSample
                    out.putFloat((baseL * leftGain).coerceIn(-1f, 1f))
                    out.putFloat((baseR * rightGain).coerceIn(-1f, 1f))
                    for (ch in 2 until channels) {
                        out.putFloat(inputBuffer.getFloat(offset + ch * 4))
                    }
                    offset += frameBytes
                }
                inputBuffer.position(limit)
            }

            else -> {
                out.put(inputBuffer)
            }
        }
        out.flip()
    }
}
