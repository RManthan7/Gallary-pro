package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.util.HeifConverter
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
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
    val engineLabel: String = "ML Kit Vision AI",
    val customInstruction: String = "",
    val cloudError: String? = null,
)

/**
 * Semantic Image-to-Prompt analyzer powered by:
 * 1. Gemini / OpenAI-compatible BYOK Vision LLM (when configured in Settings via [ByokCloudClient]),
 *    following the user's custom instruction closely and falling back cleanly on error/offline.
 * 2. Bundled offline ML Kit Image Labeling (real objects, food, scenes, nature, indoor/outdoor cues).
 * 3. ML Kit Face Detection (portrait count + smiling cue).
 * 4. ML Kit OCR text extraction (only quoted when substantial legible text is present).
 * 5. Natural dominant color names (zero raw sigma/edge-density math dumps in Short/Detailed/Stylized).
 *
 * Raw technical image metrics are kept strictly inside the JSON tab.
 */
object ImagePromptGenerator {

    private val imageLabeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
        )
    }

    private val ocrRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.09f)
                .build()
        )
    }

    private data class FaceSummary(val count: Int, val smilingCount: Int)

    suspend fun generate(
        context: Context,
        item: MediaItem,
        cachedOcrText: String = "",
        variationSeed: Int = 0,
        customInstruction: String = "",
        cloudEndpoint: String = "",
        cloudApiKey: String = "",
    ): GeneratedPrompts = withContext(Dispatchers.IO) {
        val raw = HeifConverter.decodeBoundedBitmap(context, item.uri, maxSide = 1024)
        val sample = raw?.let { OnDeviceSegmenter.downscaleIfNeeded(it, maxSide = 256) }

        val stats = sample?.let { analyzePixels(it) } ?: defaultStats()
        val liveOcr = cachedOcrText.trim().ifBlank {
            if (raw != null && !item.isVideo) runLiveOcr(raw) else ""
        }
        val faceSummary = if (raw != null && !item.isVideo) detectFaces(raw) else FaceSummary(0, 0)
        val labels = if (raw != null && !item.isVideo) detectSemanticLabels(raw) else emptyList()

        val aspect = simplifiedAspect(item.width, item.height)
        val orientation = when {
            item.width > item.height * 1.15 -> "horizontal"
            item.height > item.width * 1.15 -> "vertical"
            else -> "square"
        }

        val cleanInstruction = customInstruction.trim()

        // Try Gemini / OpenAI-compatible BYOK Vision when configured (follows custom instruction directly)
        var cloudStructured: Triple<String, String, String>? = null
        var cloudEngineLabel: String? = null
        var cloudFailureReason: String? = null
        if (raw != null && !item.isVideo && ByokCloudClient.isConfigured(cloudEndpoint, cloudApiKey)) {
            when (
                val res = ByokCloudClient.requestVisionPrompt(
                    bitmap = raw,
                    endpoint = cloudEndpoint,
                    apiKey = cloudApiKey,
                    customInstruction = cleanInstruction,
                    labels = labels,
                    ocrText = liveOcr,
                    variationSeed = variationSeed,
                )
            ) {
                is CloudTextResult.Success -> {
                    cloudEngineLabel = res.engineLabel
                    cloudStructured = ByokCloudClient.parseStructuredPrompts(res.text) ?: Triple(
                        res.text.take(180).trim(),
                        res.text.trim(),
                        "${res.text.trim()} --ar $aspect",
                    )
                }
                is CloudTextResult.Failure -> {
                    cloudFailureReason = res.reason
                }
            }
        }

        if (sample != null && sample !== raw) sample.recycle()
        raw?.recycle()

        val ocrSnippet = liveOcr.replace(Regex("\\s+"), " ").trim().take(120)
        val hasSubstantialText = ocrSnippet.length >= 14

        val topLabelNames = labels.map { it.first.lowercase() }.distinct()
        val naturalColors = stats.swatches.take(3).map { it.name }.distinct()
        val colorPhrase = when (naturalColors.size) {
            0 -> "neutral tones"
            1 -> naturalColors[0]
            2 -> "${naturalColors[0]} and ${naturalColors[1]}"
            else -> "${naturalColors[0]}, ${naturalColors[1]}, and ${naturalColors[2]}"
        }

        val subjectPhrase = buildSubjectPhrase(
            faceSummary = faceSummary,
            labels = topLabelNames,
            hasSubstantialText = hasSubstantialText,
            isVideo = item.isVideo,
            stats = stats,
        )

        val settingPhrase = inferSettingPhrase(topLabelNames, stats)
        val lightingPhrase = inferLightingPhrase(topLabelNames, stats)
        val moodPhrase = inferMoodPhrase(topLabelNames, faceSummary, stats, variationSeed)
        val styleFinish = listOf(
            "natural depth of field, authentic camera grain",
            "crisp editorial clarity, balanced dynamic range",
            "cinematic candid framing, soft highlight roll-off",
            "clean photorealistic texture, true-to-life skin and color tones",
        )[abs(variationSeed) % 4]

        val localShort = buildString {
            append(subjectPhrase.replaceFirstChar { it.uppercaseChar() })
            if (settingPhrase != null) append(" $settingPhrase")
            append(", $lightingPhrase")
            append(", tones of $colorPhrase")
            if (cleanInstruction.isNotEmpty()) append(", $cleanInstruction")
            if (ocrSnippet.isNotEmpty()) append(", showing text \"$ocrSnippet\"")
        }

        val localDetailed = buildString {
            append("A $orientation ($aspect) photograph capturing $subjectPhrase")
            if (settingPhrase != null) append(" $settingPhrase")
            append(". Illuminated by $lightingPhrase, the scene carries $moodPhrase anchored in $colorPhrase hues. ")
            if (topLabelNames.isNotEmpty()) {
                val extras = topLabelNames.take(5).joinToString(", ")
                append("Key visual elements include $extras. ")
            }
            if (cleanInstruction.isNotEmpty()) {
                append("Creative direction: $cleanInstruction. ")
            }
            if (ocrSnippet.isNotEmpty()) {
                append("Readable text in frame reads: \"$ocrSnippet\". ")
            }
            append("Shot with $styleFinish.")
        }

        val localStylized = buildString {
            append(subjectPhrase)
            if (settingPhrase != null) append(", $settingPhrase")
            if (topLabelNames.isNotEmpty()) {
                append(", ${topLabelNames.take(4).joinToString(", ")}")
            }
            append(", $lightingPhrase, $colorPhrase color palette, $moodPhrase")
            if (cleanInstruction.isNotEmpty()) append(", $cleanInstruction")
            append(", $styleFinish")
            if (ocrSnippet.isNotEmpty()) append(", crisp text \"$ocrSnippet\"")
            append(" --ar $aspect")
        }

        val shortPrompt = cloudStructured?.first ?: localShort
        val detailedPrompt = cloudStructured?.second ?: localDetailed
        val stylizedPrompt = cloudStructured?.third ?: localStylized
        val engineLabel = cloudEngineLabel ?: "ML Kit Vision AI"

        // Technical metrics live strictly in the JSON tab
        val jsonObj = JSONObject().apply {
            put("engine", cloudEngineLabel ?: "mlkit_image_labeling")
            put("variation", variationSeed)
            if (cleanInstruction.isNotEmpty()) put("custom_instruction", cleanInstruction)
            if (cloudFailureReason != null) put("cloud_fallback_reason", cloudFailureReason)
            put("subject", subjectPhrase)
            put("setting", settingPhrase ?: "unspecified")
            put("orientation", orientation)
            put("aspect_ratio", aspect)
            put("lighting", lightingPhrase)
            put("mood", moodPhrase)
            put("faces_detected", faceSummary.count)
            put("smiling_faces", faceSummary.smilingCount)
            put(
                "labels",
                JSONArray().apply {
                    labels.forEach { (label, conf) ->
                        put(JSONObject().apply {
                            put("label", label)
                            put("confidence", (conf * 100f).roundToInt() / 100.0)
                        })
                    }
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
        }

        val tags = buildList {
            labels.take(4).forEach { add(it.first) }
            if (faceSummary.count > 0 && none { it.equals("Portrait", true) || it.equals("Person", true) }) {
                add(if (faceSummary.count == 1) "Portrait" else "${faceSummary.count} People")
            }
            if (ocrSnippet.isNotEmpty()) add("Text")
            add(aspect)
        }.distinct()

        GeneratedPrompts(
            shortPrompt = shortPrompt,
            detailedPrompt = detailedPrompt,
            stylizedPrompt = stylizedPrompt,
            jsonPrompt = jsonObj.toString(2),
            tags = tags,
            swatches = stats.swatches,
            variationSeed = variationSeed,
            engineLabel = engineLabel,
            customInstruction = cleanInstruction,
            cloudError = cloudFailureReason,
        )
    }

    private fun buildSubjectPhrase(
        faceSummary: FaceSummary,
        labels: List<String>,
        hasSubstantialText: Boolean,
        isVideo: Boolean,
        stats: PixelStats,
    ): String {
        val peopleDescriptors = labels.filter { it in setOf("selfie", "smile", "crowd", "fashion", "glasses", "hair", "beard") }
        val nonGenericLabels = labels.filterNot {
            it in setOf(
                "sky", "light", "shadow", "darkness", "color", "room", "floor", "wall",
                "fun", "event", "happiness", "smile", "selfie", "snapshot", "photography",
                "night", "day", "morning", "evening",
            )
        }
        return when {
            faceSummary.count >= 3 -> "a candid group shot of ${faceSummary.count} people" +
                if (faceSummary.smilingCount >= 2) " smiling together" else ""
            faceSummary.count == 2 -> "a two-person portrait" +
                if (faceSummary.smilingCount > 0) " with warm smiles" else ""
            faceSummary.count == 1 -> {
                val expression = if (faceSummary.smilingCount >= 1) "smiling " else ""
                val extra = nonGenericLabels.firstOrNull { it !in setOf("person", "human", "face", "man", "woman", "portrait") }
                if (extra != null) "a ${expression}portrait of a person with $extra"
                else if (peopleDescriptors.contains("selfie")) "a close-up ${expression}selfie portrait"
                else "a natural ${expression}portrait of a person"
            }
            labels.any { it in setOf("food", "meal", "dish", "cuisine", "dessert", "drink", "coffee", "cake", "pizza", "fruit") } -> {
                val foodItems = nonGenericLabels.take(3).joinToString(", ")
                "an appetizing close-up of ${foodItems.ifBlank { "freshly served food" }}"
            }
            labels.any { it in setOf("dog", "cat", "puppy", "kitten", "bird", "pet", "animal") } -> {
                val pet = nonGenericLabels.firstOrNull() ?: "pet"
                "an expressive photo of a $pet"
            }
            hasSubstantialText && stats.edgeDensityPct > 20f -> {
                "a clear capture of a printed document, note, or sign"
            }
            nonGenericLabels.isNotEmpty() -> {
                val main = nonGenericLabels.take(2).joinToString(" and ")
                if (isVideo) "a video frame featuring $main" else "a crisp photograph featuring $main"
            }
            hasSubstantialText -> "a photo featuring readable text"
            isVideo -> "a candid motion video frame"
            else -> "a clean, balanced everyday photograph"
        }
    }

    private fun inferSettingPhrase(labels: List<String>, stats: PixelStats): String? {
        return when {
            labels.any { it in setOf("beach", "ocean", "sea", "coast", "sand") } -> "by the shoreline"
            labels.any { it in setOf("mountain", "hill", "valley", "forest", "tree", "park", "garden", "nature", "plant") } -> "in an outdoor natural setting"
            labels.any { it in setOf("street", "road", "city", "urban", "building", "architecture", "bridge", "car", "vehicle") } -> "in an outdoor urban environment"
            labels.any { it in setOf("indoor", "room", "furniture", "table", "kitchen", "office", "bed", "living room", "restaurant", "cafe") } -> "in a cozy indoor setting"
            labels.any { it in setOf("sky", "cloud", "sunset", "sunrise") } -> "under an open sky"
            stats.avgBrightnessPct < 24 -> "in a dimly lit environment"
            else -> null
        }
    }

    private fun inferLightingPhrase(labels: List<String>, stats: PixelStats): String {
        return when {
            labels.any { it in setOf("sunset", "sunrise") } -> "golden-hour warm sunset light"
            labels.any { it in setOf("night", "neon", "cityscape") } || stats.avgBrightnessPct < 24 ->
                "moody low-key night lighting with soft highlights"
            stats.avgBrightnessPct < 34 -> "dim ambient indoor lighting with rich shadows"
            stats.avgBrightnessPct > 76 && stats.contrastStdDev < 42f -> "bright, softly diffused daylight"
            stats.avgBrightnessPct > 66 -> "clean natural daylight"
            stats.warmCoolIndex > 18 -> "warm golden ambient light"
            stats.warmCoolIndex < -18 -> "cool atmospheric twilight lighting"
            stats.contrastStdDev > 62f -> "dramatic directional lighting with crisp shadows"
            else -> "soft, even natural lighting"
        }
    }

    private fun inferMoodPhrase(
        labels: List<String>,
        faceSummary: FaceSummary,
        stats: PixelStats,
        variationSeed: Int,
    ): String {
        val options = when {
            faceSummary.smilingCount > 0 || labels.contains("smile") || labels.contains("happiness") ->
                listOf("a cheerful, welcoming warmth", "an uplifting candid energy", "a relaxed joyful atmosphere")
            stats.avgBrightnessPct < 30 ->
                listOf("a quiet, moody cinematic feel", "an intimate low-light atmosphere", "a calm evening stillness")
            stats.avgSatPct > 45 ->
                listOf("a lively, vibrant energy", "a bold expressive atmosphere", "a rich colorful presence")
            stats.avgSatPct < 15 ->
                listOf("a timeless, understated feel", "a calm minimalist tone", "a quiet neutral elegance")
            else ->
                listOf("a natural true-to-life mood", "a calm, composed atmosphere", "an authentic everyday warmth")
        }
        return options[abs(variationSeed) % options.size]
    }

    private suspend fun detectSemanticLabels(bitmap: Bitmap): List<Pair<String, Float>> {
        val scaled = OnDeviceSegmenter.downscaleIfNeeded(bitmap, maxSide = 640)
        return try {
            imageLabeler.process(InputImage.fromBitmap(scaled, 0)).await()
                .sortedByDescending { it.confidence }
                .take(8)
                .map { it.text to it.confidence }
        } catch (_: Exception) {
            emptyList()
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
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

    private suspend fun detectFaces(bitmap: Bitmap): FaceSummary {
        val scaled = OnDeviceSegmenter.downscaleIfNeeded(bitmap, maxSide = 640)
        return try {
            val faces = faceDetector.process(InputImage.fromBitmap(scaled, 0)).await()
            val smiling = faces.count { (it.smilingProbability ?: 0f) >= 0.55f }
            FaceSummary(faces.size, smiling)
        } catch (_: Exception) {
            FaceSummary(0, 0)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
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

        val bins = HashMap<Int, IntArray>()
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
