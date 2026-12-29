package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.util.HeifConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class GeneratedPrompts(
    val shortPrompt: String,
    val detailedPrompt: String,
    val stylizedPrompt: String,
    val tags: List<String>,
)

/**
 * On-device Image-to-Prompt analyzer inspecting lighting, composition, color palette,
 * mood, resolution/aspect cues, and OCR text to generate copyable prompts.
 */
object ImagePromptGenerator {

    suspend fun generate(
        context: Context,
        item: MediaItem,
        ocrText: String = "",
        faceCountHint: Int = 0,
    ): GeneratedPrompts = withContext(Dispatchers.IO) {
        val raw = HeifConverter.decodeBitmap(context, item.uri)
        val sample = raw?.let { OnDeviceSegmenter.downscaleIfNeeded(it, maxSide = 160) }
        val analysis = sample?.let { analyzeVisuals(it) }
        if (sample != null && sample !== raw) sample.recycle()
        raw?.recycle()

        val aspectLabel = when {
            item.width <= 0 || item.height <= 0 -> "balanced framing"
            item.width > item.height * 1.35 -> "wide cinematic landscape composition"
            item.height > item.width * 1.35 -> "vertical portrait composition"
            else -> "balanced square framing"
        }

        val subjectCue = when {
            item.displayName.contains("screenshot", ignoreCase = true) ||
                item.bucketName.contains("screenshot", ignoreCase = true) -> "clean modern UI screen capture"
            item.displayName.contains("selfie", ignoreCase = true) -> "expressive close-up self-portrait"
            faceCountHint >= 2 -> "candid group portrait of $faceCountHint people"
            faceCountHint == 1 || item.displayName.contains("portrait", ignoreCase = true) -> "shallow-depth-of-field portrait subject"
            ocrText.length > 35 -> "overhead editorial shot of printed document or note"
            item.isVideo -> "dynamic cinematic film still"
            else -> "crisp editorial photograph"
        }

        val lighting = analysis?.lighting ?: "natural balanced lighting"
        val mood = analysis?.mood ?: "atmospheric contemporary mood"
        val palette = analysis?.paletteLabel ?: "rich dark tones with subtle highlights"
        val colorTag = analysis?.dominantHex ?: "#00F0FF"

        val ocrSnippet = ocrText.trim().take(70).takeIf { it.isNotEmpty() }

        val shortPrompt = buildString {
            append(subjectCue)
            append(", ")
            append(palette)
            append(", ")
            append(lighting)
            if (ocrSnippet != null) append(", featuring text \"$ocrSnippet\"")
        }

        val detailedPrompt = buildString {
            append("A ")
            append(subjectCue)
            append(" captured in ")
            append(aspectLabel)
            append(". Illuminated by ")
            append(lighting)
            append(", evoking a ")
            append(mood)
            append(". Dominant color harmony of ")
            append(palette)
            append(" (accent ")
            append(colorTag)
            append("). ")
            if (ocrSnippet != null) {
                append("Visible text content: \"")
                append(ocrSnippet)
                append("\". ")
            }
            append("Crisp detail, natural texture, refined dynamic range, high fidelity.")
        }

        val stylizedPrompt = buildString {
            append(subjectCue)
            append(", ")
            append(lighting)
            append(", ")
            append(palette)
            append(", ")
            append(mood)
            append(", ")
            append(aspectLabel)
            if (ocrSnippet != null) append(", typography \"$ocrSnippet\"")
            append(", ultra-detailed, photorealistic, editorial color grading")
            val ar = when {
                item.width > item.height * 1.3 -> "--ar 16:9"
                item.height > item.width * 1.3 -> "--ar 9:16"
                else -> "--ar 1:1"
            }
            append(" $ar --style raw")
        }

        val tags = listOfNotNull(
            lighting.substringBefore(" "),
            mood.substringBefore(" "),
            colorTag,
            if (faceCountHint > 0) "$faceCountHint face(s)" else null,
            if (ocrSnippet != null) "OCR text" else null,
        )

        GeneratedPrompts(shortPrompt, detailedPrompt, stylizedPrompt, tags)
    }

    private data class VisualAnalysis(
        val lighting: String,
        val mood: String,
        val paletteLabel: String,
        val dominantHex: String,
    )

    private fun analyzeVisuals(bitmap: Bitmap): VisualAnalysis {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)

        var sumLuma = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumSat = 0.0
        var cyanNeonCount = 0
        var darkCount = 0

        for (c in px) {
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            sumLuma += lum
            sumR += r; sumG += g; sumB += b
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            if (maxC > 0) sumSat += (maxC - minC).toDouble() / maxC
            if (lum < 48) darkCount++
            if (b > 140 && g > 130 && r < 110) cyanNeonCount++
        }

        val n = px.size.coerceAtLeast(1)
        val avgLuma = sumLuma / n
        val avgR = (sumR / n).toInt()
        val avgG = (sumG / n).toInt()
        val avgB = (sumB / n).toInt()
        val avgSat = sumSat / n
        val darkRatio = darkCount.toDouble() / n

        val lighting = when {
            cyanNeonCount > n * 0.08 && darkRatio > 0.35 -> "dramatic neon rim lighting"
            avgLuma < 72 -> "low-key moody night lighting"
            avgLuma > 188 -> "bright high-key daylight"
            avgR - avgB > 26 -> "warm golden-hour lighting"
            avgB - avgR > 24 -> "cool twilight ambient light"
            else -> "soft balanced natural light"
        }

        val mood = when {
            avgLuma < 75 && avgSat > 0.35 -> "cinematic cyberpunk mood"
            avgLuma < 75 -> "minimalist dramatic mood"
            avgSat < 0.16 -> "calm editorial monochrome tone"
            avgR - avgB > 24 -> "nostalgic warm atmosphere"
            else -> "clean modern aesthetic"
        }

        val paletteLabel = when {
            avgSat < 0.14 -> "muted monochrome charcoal and silver"
            avgR > avgG + 20 && avgR > avgB + 25 -> "warm amber, terracotta, and shadow tones"
            avgB > avgR + 20 && avgG > avgR + 10 -> "cool electric cyan, teal, and deep slate"
            avgB > avgR + 24 -> "deep indigo, cobalt, and crisp highlights"
            avgG > avgR + 15 && avgG > avgB + 15 -> "lush emerald, sage, and natural earth tones"
            else -> "balanced natural hues with clean contrast"
        }

        val hex = String.format("#%02X%02X%02X", avgR, avgG, avgB)
        return VisualAnalysis(lighting, mood, paletteLabel, hex)
    }
}
