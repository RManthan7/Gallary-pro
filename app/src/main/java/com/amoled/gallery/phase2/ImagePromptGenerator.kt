package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.util.HeifConverter
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DominantSwatch(
    val name: String,
    val hex: String,
    val sharePercent: Int,
)

data class GeneratedPrompts(
    val shortPrompt: String,
    val detailedPrompt: String,
    val stylizedPrompt: String,
    val jsonPrompt: String,
    val tags: List<String>,
    val swatches: List<DominantSwatch>,
    val variationSeed: Int,
)

/**
 * Pixel-grounded Image-to-Prompt analyzer.
 * Computes actual dominant color histogram swatches, simplified aspect ratio, luminance/contrast
 * statistics, saturation, Sobel edge density, optional ML Kit face count, and live ML Kit OCR text.
 * Never injects hardcoded "UI screen capture" or "cyberpunk" templates unless mathematically detected.
 */
object ImagePromptGenerator {

    private val ocrRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.10f)
                .build()
        )
    }

    suspend fun generate(
        context: Context,
        item: MediaItem,
        cachedOcrText: String = "",
        variationSeed: Int = 0,
    ): GeneratedPrompts = withContext(Dispatchers.IO) {
        val raw = HeifConverter.decodeBoundedBitmap(context, item.uri, maxSide = 1024)
        val sample = raw?.let { OnDeviceSegmenter.downscaleIfNeeded(it, maxSide = 220) }

        val stats = sample?.let { analyzePixels(it) } ?: defaultStats()
        val liveOcr = cachedOcrText.trim().ifBlank {
            if (raw != null && !item.isVideo) runLiveOcr(raw) else ""
        }
        val faceCount = if (sample != null && !item.isVideo) detectFaceCount(sample) else 0

        if (sample != null && sample !== raw) sample.recycle()
        raw?.recycle()

        val aspect = simplifiedAspect(item.width, item.height)
        val orientation = when {
            item.width > item.height * 1.15 -> "horizontal"
            item.height > item.width * 1.15 -> "vertical"
            else -> "square"
        }

        val ocrSnippet = liveOcr.replace(Regex("\\s+"), " ").trim().take(120)
        val hasSubstantialText = ocrSnippet.length >= 16

        // Scene/subject description strictly derived from measured signals
        val subjectPhrase = when {
            faceCount >= 3 -> "group scene with $faceCount detected faces"
            faceCount == 2 -> "two-person portrait composition"
            faceCount == 1 -> if (stats.contrastStdDev > 52f) "portrait subject with defined contrast" else "single-subject portrait frame"
            hasSubstantialText && stats.edgeDensityPct > 22f && stats.avgSatPct < 24 -> "text-heavy printed page or document layout"
            hasSubstantialText && stats.flatRegionPct > 55 -> "minimal graphic/screen composition containing text"
            hasSubstantialText -> "photograph containing legible text"
            stats.flatRegionPct > 65 && stats.edgeDensityPct < 10f -> "minimalist low-detail composition with open negative space"
            stats.edgeDensityPct > 28f && stats.avgSatPct >= 30 -> "highly detailed vibrant scene"
            stats.edgeDensityPct > 26f -> "textured intricate scene with fine structural detail"
            item.isVideo -> "captured motion video frame"
            else -> "balanced photographic composition"
        }

        val lightingPhrase = when {
            stats.avgBrightnessPct < 24 && stats.highlightClipPct > 3 -> "high-contrast low-key lighting with specular highlights"
            stats.avgBrightnessPct < 28 -> "low-key dim ambient lighting with deep shadows"
            stats.avgBrightnessPct > 76 && stats.contrastStdDev < 42f -> "bright high-key diffused light"
            stats.avgBrightnessPct > 68 -> "well-lit daylight exposure"
            stats.warmCoolIndex > 18 -> "warm-toned lighting"
            stats.warmCoolIndex < -18 -> "cool-toned ambient lighting"
            stats.contrastStdDev > 62f -> "strong directional contrast lighting"
            else -> "even natural mid-tone exposure"
        }

        val toneWords = listOf(
            "crisp focus", "clean micro-contrast", "authentic dynamic range", "natural grain"
        )
        val moodOptions = when {
            stats.avgBrightnessPct < 30 -> listOf("understated low-light tone", "shadow-rich quiet tone", "deep-contrast tone")
            stats.avgSatPct < 15 -> listOf("muted monochrome-leaning tone", "restrained neutral tone", "calm desaturated tone")
            stats.avgSatPct > 45 -> listOf("vivid color-forward energy", "saturated expressive tone", "rich chromatic tone")
            else -> listOf("balanced true-to-life tone", "composed neutral tone", "clean documentary tone")
        }
        val mood = moodOptions[abs(variationSeed) % moodOptions.size]
        val polish = toneWords[abs(variationSeed + 1) % toneWords.size]

        val paletteSummary = if (stats.swatches.isNotEmpty()) {
            stats.swatches.take(3).joinToString(", ") { "${it.name} (${it.hex}, ${it.sharePercent}%)" }
        } else {
            "neutral dark tones"
        }

        val shortPrompt = buildString {
            append(subjectPhrase)
            append(", ")
            append(lightingPhrase)
            if (stats.swatches.isNotEmpty()) {
                append(", palette of ")
                append(stats.swatches.take(3).joinToString(" / ") { it.name })
            }
            append(", $orientation $aspect framing")
            if (ocrSnippet.isNotEmpty()) append(", text: \"$ocrSnippet\"")
        }

        val detailedPrompt = buildString {
            append("A $orientation ($aspect) $subjectPhrase with $lightingPhrase and $mood. ")
            append("Measured exposure sits at ${stats.avgBrightnessPct}% brightness, ")
            append("contrast σ=${stats.contrastStdDev.roundToInt()}, saturation ${stats.avgSatPct}%, ")
            append("edge density ${stats.edgeDensityPct.roundToInt()}%. ")
            append("Dominant color distribution: $paletteSummary. ")
            if (ocrSnippet.isNotEmpty()) {
                append("On-image OCR text detected: \"$ocrSnippet\". ")
            }
            append("Rendered with $polish.")
        }

        val stylizedPrompt = buildString {
            append(subjectPhrase)
            append(", ")
            append(stats.swatches.take(3).joinToString(", ") { "${it.name} ${it.hex}" })
            append(", ")
            append(lightingPhrase)
            append(", ")
            append(mood)
            append(", $polish")
            if (ocrSnippet.isNotEmpty()) append(", legible text \"$ocrSnippet\"")
            append(" --ar $aspect")
        }

        val jsonObj = JSONObject().apply {
            put("variation", variationSeed)
            put("subject", subjectPhrase)
            put("orientation", orientation)
            put("aspect_ratio", aspect)
            put("lighting", lightingPhrase)
            put("tone", mood)
            put("faces_detected", faceCount)
            put(
                "metrics",
                JSONObject().apply {
                    put("brightness_pct", stats.avgBrightnessPct)
                    put("contrast_stddev", stats.contrastStdDev.roundToInt())
                    put("saturation_pct", stats.avgSatPct)
                    put("edge_density_pct", stats.edgeDensityPct.roundToInt())
                    put("flat_region_pct", stats.flatRegionPct)
                    put("warm_cool_index", stats.warmCoolIndex)
                },
            )
            put(
                "dominant_colors",
                JSONArray().apply {
                    stats.swatches.forEach { s ->
                        put(JSONObject().apply {
                            put("name", s.name)
                            put("hex", s.hex)
                            put("share_pct", s.sharePercent)
                        })
                    }
                },
            )
            put("ocr_text", ocrSnippet)
        }

        val tags = buildList {
            add(aspect)
            add("${stats.avgBrightnessPct}% lum")
            add("${stats.avgSatPct}% sat")
            stats.swatches.firstOrNull()?.let { add(it.hex) }
            if (faceCount > 0) add("$faceCount face(s)")
            if (ocrSnippet.isNotEmpty()) add("OCR")
        }

        GeneratedPrompts(
            shortPrompt = shortPrompt,
            detailedPrompt = detailedPrompt,
            stylizedPrompt = stylizedPrompt,
            jsonPrompt = jsonObj.toString(2),
            tags = tags,
            swatches = stats.swatches,
            variationSeed = variationSeed,
        )
    }

    private suspend fun runLiveOcr(bitmap: Bitmap): String {
        val scaled = OnDeviceSegmenter.downscaleIfNeeded(bitmap, maxSide = 960)
        return try {
            ocrRecognizer.process(InputImage.fromBitmap(scaled, 0)).await().text.trim()
        } catch (_: Exception) {
            ""
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private suspend fun detectFaceCount(bitmap: Bitmap): Int {
        return try {
            faceDetector.process(InputImage.fromBitmap(bitmap, 0)).await().size
        } catch (_: Exception) {
            0
        }
    }

    data class PixelStats(
        val avgBrightnessPct: Int,
        val contrastStdDev: Float,
        val avgSatPct: Int,
        val warmCoolIndex: Int,
        val edgeDensityPct: Float,
        val flatRegionPct: Int,
        val highlightClipPct: Int,
        val swatches: List<DominantSwatch>,
    )

    private fun defaultStats() = PixelStats(50, 40f, 25, 0, 12f, 35, 0, emptyList())

    internal fun analyzePixels(bitmap: Bitmap): PixelStats {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val n = px.size.coerceAtLeast(1)

        val luma = FloatArray(n)
        var sumL = 0.0
        var sumSqL = 0.0
        var sumSat = 0.0
        var sumR = 0.0
        var sumB = 0.0
        var highlightClips = 0

        // 4-bit quantized RGB histogram (16x16x16=4096 max keys, fast and accurate for dominant swatches)
        val bins = HashMap<Int, IntArray>() // key -> [count, rSum, gSum, bSum]

        for (i in 0 until n) {
            val c = px[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = lum
            sumL += lum
            sumSqL += lum * lum
            sumR += r
            sumB += b
            if (lum >= 246f) highlightClips++

            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            if (maxC > 0) sumSat += (maxC - minC).toDouble() / maxC

            val qKey = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
            val bucket = bins.getOrPut(qKey) { IntArray(4) }
            bucket[0] += 1
            bucket[1] += r
            bucket[2] += g
            bucket[3] += b
        }

        var edgePixels = 0
        var flatPixels = 0
        var innerCount = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val gx = abs(luma[idx + 1] - luma[idx - 1])
                val gy = abs(luma[idx + w] - luma[idx - w])
                val mag = sqrt(gx * gx + gy * gy)
                if (mag > 42f) edgePixels++
                if (mag < 10f) flatPixels++
                innerCount++
            }
        }
        val safeInner = innerCount.coerceAtLeast(1)

        val meanL = sumL / n
        val stdDev = sqrt((sumSqL / n - meanL * meanL).coerceAtLeast(0.0)).toFloat()
        val avgSatPct = ((sumSat / n) * 100.0).roundToInt().coerceIn(0, 100)
        val warmCool = ((sumR - sumB) / n).roundToInt()

        val topSwatches = bins.values
            .sortedByDescending { it[0] }
            .take(4)
            .map { arr ->
                val count = arr[0].coerceAtLeast(1)
                val rr = (arr[1] / count).coerceIn(0, 255)
                val gg = (arr[2] / count).coerceIn(0, 255)
                val bb = (arr[3] / count).coerceIn(0, 255)
                val hex = String.format("#%02X%02X%02X", rr, gg, bb)
                DominantSwatch(
                    name = nearestColorName(rr, gg, bb),
                    hex = hex,
                    sharePercent = ((count * 100f) / n).roundToInt().coerceAtLeast(1),
                )
            }

        return PixelStats(
            avgBrightnessPct = ((meanL / 255.0) * 100.0).roundToInt().coerceIn(0, 100),
            contrastStdDev = stdDev,
            avgSatPct = avgSatPct,
            warmCoolIndex = warmCool,
            edgeDensityPct = (edgePixels * 100f) / safeInner,
            flatRegionPct = ((flatPixels * 100f) / safeInner).roundToInt(),
            highlightClipPct = ((highlightClips * 100f) / n).roundToInt(),
            swatches = topSwatches,
        )
    }

    internal fun nearestColorName(r: Int, g: Int, b: Int): String {
        val hsv = FloatArray(3)
        Color.RGBToHSV(r, g, b, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        return when {
            v < 0.14f -> "charcoal black"
            s < 0.12f && v > 0.85f -> "off-white"
            s < 0.14f && v > 0.55f -> "light gray"
            s < 0.15f -> "slate gray"
            h < 18f || h >= 342f -> if (v < 0.45f) "deep crimson" else "warm red"
            h < 42f -> if (v < 0.5f) "burnt sienna" else "amber orange"
            h < 68f -> if (v < 0.6f) "olive gold" else "golden yellow"
            h < 155f -> if (v < 0.45f) "forest green" else "sage green"
            h < 200f -> if (s > 0.45f) "cyan teal" else "muted teal"
            h < 252f -> if (v < 0.42f) "deep navy" else "sky blue"
            h < 292f -> "indigo violet"
            else -> "rose magenta"
        }
    }

    private fun simplifiedAspect(w: Int, h: Int): String {
        if (w <= 0 || h <= 0) return "1:1"
        val r = w.toFloat() / h
        return when {
            abs(r - 16f / 9f) < 0.12f -> "16:9"
            abs(r - 9f / 16f) < 0.08f -> "9:16"
            abs(r - 4f / 3f) < 0.1f -> "4:3"
            abs(r - 3f / 4f) < 0.08f -> "3:4"
            abs(r - 3f / 2f) < 0.1f -> "3:2"
            abs(r - 2f / 3f) < 0.08f -> "2:3"
            abs(r - 1f) < 0.08f -> "1:1"
            else -> "${(r * 10).roundToInt()}:10"
        }
    }
}
