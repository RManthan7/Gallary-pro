package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.amoled.gallery.util.HeifConverter
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class DocumentScanResult(
    val croppedBitmap: Bitmap,
    val enhancedBwBitmap: Bitmap,
    val extractedText: String,
    val extractedLines: List<String>,
    val detectedBoundsFraction: String,
)

/**
 * Smart Document / Receipt / Screenshot Crop & OCR extractor returning both
 * full text and individually copyable lines with crisp B&W enhancement.
 */
object DocumentScannerHelper {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun scanDocument(context: Context, imageUri: Uri): DocumentScanResult =
        withContext(Dispatchers.IO) {
            val raw = HeifConverter.decodeBitmap(context, imageUri)
                ?: throw IllegalStateException("Could not decode image for document scan")
            val working = OnDeviceSegmenter.downscaleIfNeeded(raw, maxSide = 1440)
            if (working !== raw) raw.recycle()

            val bounds = detectContentRect(working)
            val cropped = Bitmap.createBitmap(
                working,
                bounds.left,
                bounds.top,
                bounds.width.coerceAtLeast(16),
                bounds.height.coerceAtLeast(16),
            )
            if (cropped !== working) working.recycle()

            val bwEnhanced = applyCrispDocumentFilter(cropped)
            val lines = mutableListOf<String>()
            val fullText = try {
                val visionText = recognizer.process(InputImage.fromBitmap(cropped, 0)).await()
                visionText.textBlocks.forEach { block ->
                    block.lines.forEach { line ->
                        val clean = line.text.trim()
                        if (clean.isNotEmpty()) lines.add(clean)
                    }
                }
                visionText.text.trim()
            } catch (_: Exception) {
                ""
            }

            val pct = "${(bounds.width * 100 / bounds.srcW).coerceIn(10, 100)}% × ${(bounds.height * 100 / bounds.srcH).coerceIn(10, 100)}%"
            DocumentScanResult(
                croppedBitmap = cropped,
                enhancedBwBitmap = bwEnhanced,
                extractedText = fullText,
                extractedLines = lines,
                detectedBoundsFraction = pct,
            )
        }

    private data class CropBounds(val left: Int, val top: Int, val width: Int, val height: Int, val srcW: Int, val srcH: Int)

    private fun detectContentRect(source: Bitmap): CropBounds {
        val sample = OnDeviceSegmenter.downscaleIfNeeded(source, maxSide = 220)
        val sw = sample.width
        val sh = sample.height
        val px = IntArray(sw * sh)
        sample.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (sample !== source) sample.recycle()

        val rowScore = FloatArray(sh)
        val colScore = FloatArray(sw)
        for (y in 1 until sh - 1) {
            for (x in 1 until sw - 1) {
                val c = px[y * sw + x]
                val lum = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                val r = px[y * sw + x + 1]
                val lumR = 0.299f * Color.red(r) + 0.587f * Color.green(r) + 0.114f * Color.blue(r)
                val b = px[(y + 1) * sw + x]
                val lumB = 0.299f * Color.red(b) + 0.587f * Color.green(b) + 0.114f * Color.blue(b)
                val edge = kotlin.math.abs(lum - lumR) + kotlin.math.abs(lum - lumB)
                val bright = if (lum > 165f) 18f else 0f
                val s = edge + bright
                rowScore[y] += s
                colScore[x] += s
            }
        }

        val maxRow = rowScore.maxOrNull()?.coerceAtLeast(1f) ?: 1f
        val maxCol = colScore.maxOrNull()?.coerceAtLeast(1f) ?: 1f
        val rowThr = maxRow * 0.28f
        val colThr = maxCol * 0.28f

        var top = 0; while (top < sh - 1 && rowScore[top] < rowThr) top++
        var bottom = sh - 1; while (bottom > top && rowScore[bottom] < rowThr) bottom--
        var left = 0; while (left < sw - 1 && colScore[left] < colThr) left++
        var right = sw - 1; while (right > left && colScore[right] < colThr) right--

        val sx = source.width.toFloat() / sw
        val sy = source.height.toFloat() / sh
        val l = ((left - 2).coerceAtLeast(0) * sx).toInt()
        val t = ((top - 2).coerceAtLeast(0) * sy).toInt()
        val r = ((right + 3).coerceAtMost(sw) * sx).toInt()
        val b = ((bottom + 3).coerceAtMost(sh) * sy).toInt()

        val w = r - l
        val h = b - t
        return if (w > source.width * 0.3f && h > source.height * 0.3f) {
            CropBounds(l, t, w, h, source.width, source.height)
        } else {
            CropBounds(0, 0, source.width, source.height, source.width, source.height)
        }
    }

    private fun applyCrispDocumentFilter(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        for (i in src.indices) {
            val c = src[i]
            val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c))
            val boosted = (((lum - 128f) * 1.65f) + 148f).toInt().coerceIn(0, 255)
            val v = if (boosted > 220) 255 else if (boosted < 36) 0 else boosted
            out[i] = Color.rgb(v, v, v)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
