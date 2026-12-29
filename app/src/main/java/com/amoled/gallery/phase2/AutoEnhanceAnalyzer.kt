package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.amoled.gallery.util.HeifConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class AutoEnhanceSuggestion(
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val temperature: Float,
    val summary: String,
)

/**
 * Fast histogram/percentile lighting & color balance analyzer for one-tap Auto-Enhance.
 * Runs off the main thread with zero extra ML dependencies.
 */
object AutoEnhanceAnalyzer {

    suspend fun analyze(
        context: Context,
        uri: Uri,
        overrideBitmap: Bitmap? = null,
    ): AutoEnhanceSuggestion = withContext(Dispatchers.IO) {
        val raw = overrideBitmap ?: HeifConverter.decodeBitmap(context, uri)
            ?: return@withContext AutoEnhanceSuggestion(0.04f, 1.08f, 1.12f, 0f, "Balanced boost")
        val sample = OnDeviceSegmenter.downscaleIfNeeded(raw, maxSide = 256)
        val suggestion = analyzeBitmap(sample)
        if (sample !== raw) sample.recycle()
        if (overrideBitmap == null && raw !== sample) raw.recycle()
        suggestion
    }

    private fun analyzeBitmap(bitmap: Bitmap): AutoEnhanceSuggestion {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val lumaHist = IntArray(256)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumSat = 0.0

        for (px in pixels) {
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val lum = (0.299f * r + 0.587f * g + 0.114f * b).toInt().coerceIn(0, 255)
            lumaHist[lum]++
            sumR += r
            sumG += g
            sumB += b
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            if (maxC > 0) sumSat += (maxC - minC).toDouble() / maxC
        }

        val total = pixels.size.coerceAtLeast(1)
        val p5 = percentile(lumaHist, total, 0.05f)
        val p50 = percentile(lumaHist, total, 0.50f)
        val p95 = percentile(lumaHist, total, 0.95f)
        val spread = (p95 - p5).coerceAtLeast(1)

        // Target balanced mid-tone near 124/255
        val brightness = ((124f - p50) / 255f * 0.65f).coerceIn(-0.22f, 0.28f)

        // Stretch low-contrast images gently
        val contrast = when {
            spread < 130 -> 1.24f
            spread < 175 -> 1.14f
            spread > 235 -> 1.02f
            else -> 1.08f
        }

        // Lift muted saturation without oversaturating vivid shots
        val avgSat = (sumSat / total).toFloat()
        val saturation = when {
            avgSat < 0.16f -> 1.22f
            avgSat < 0.28f -> 1.14f
            avgSat > 0.52f -> 1.02f
            else -> 1.08f
        }

        // Gentle gray-world white-balance neutralization
        val avgR = (sumR / total).toFloat()
        val avgB = (sumB / total).toFloat()
        val rbDiff = (avgB - avgR) / 255f
        val temperature = (rbDiff * 1.4f).coerceIn(-0.35f, 0.35f)

        val notes = buildList {
            if (abs(brightness) >= 0.05f) add(if (brightness > 0) "brightened" else "deepened")
            if (contrast >= 1.12f) add("contrast")
            if (saturation >= 1.12f) add("color")
            if (abs(temperature) >= 0.1f) add(if (temperature > 0) "warmth" else "coolness")
        }
        val summary = if (notes.isEmpty()) "Subtle polish" else "Auto: ${notes.joinToString(" + ")}"

        return AutoEnhanceSuggestion(brightness, contrast, saturation, temperature, summary)
    }

    private fun percentile(hist: IntArray, total: Int, fraction: Float): Int {
        val target = (total * fraction).toInt()
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }
}
