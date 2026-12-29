package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.net.Uri
import com.amoled.gallery.util.HeifConverter
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Shared lightweight subject segmentation engine with mask refinement:
 * 1. Tries thin Play Services ML Kit Subject Segmentation first.
 * 2. Falls back to pure-Kotlin border flood-fill + center-saliency alpha matte.
 * 3. Runs alpha edge anti-aliasing, small-island noise cleanup, and halo decontamination
 *    so cutouts and stickers look crisp on dark AMOLED surfaces.
 */
object OnDeviceSegmenter {

    private val subjectSegmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        SubjectSegmentation.getClient(options)
    }

    suspend fun segmentForeground(
        context: Context,
        imageUri: Uri,
        focusPoint: PointF? = null,
    ): Bitmap = withContext(Dispatchers.IO) {
        val decoded = HeifConverter.decodeBitmap(context, imageUri)
            ?: throw IllegalStateException("Unable to decode photo")
        val working = downscaleIfNeeded(decoded, maxSide = 1280)
        if (working !== decoded) decoded.recycle()

        val mlKitResult = try {
            val image = InputImage.fromBitmap(working, 0)
            val result = subjectSegmenter.process(image).await()
            result.foregroundBitmap?.copy(Bitmap.Config.ARGB_8888, true)
        } catch (_: Exception) {
            null
        }

        if (mlKitResult != null) {
            working.recycle()
            val refined = refineMaskEdges(mlKitResult)
            if (refined !== mlKitResult) mlKitResult.recycle()
            return@withContext refined
        }

        val fallback = borderFloodFillCutout(working, focusPoint)
        working.recycle()
        val refined = refineMaskEdges(fallback)
        if (refined !== fallback) fallback.recycle()
        refined
    }

    /**
     * Smooths jagged perimeter alpha pixels with a 3x3 feathering pass and strips
     * isolated low-alpha dust pixels.
     */
    private fun refineMaskEdges(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val alpha = IntArray(w * h) { (pixels[it] ushr 24) and 0xFF }
        val refinedAlpha = alpha.copyOf()

        // 1. Remove isolated foreground specks & fill 1px pinholes
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val a = alpha[idx]
                var fgNeighbors = 0
                if (alpha[idx - 1] > 128) fgNeighbors++
                if (alpha[idx + 1] > 128) fgNeighbors++
                if (alpha[idx - w] > 128) fgNeighbors++
                if (alpha[idx + w] > 128) fgNeighbors++

                if (a > 128 && fgNeighbors == 0) {
                    refinedAlpha[idx] = 0
                } else if (a < 100 && fgNeighbors >= 3) {
                    refinedAlpha[idx] = 220
                }
            }
        }

        // 2. Soft anti-aliasing feather strictly on edge transition pixels
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val px = pixels[idx]
                if (y == 0 || y == h - 1 || x == 0 || x == w - 1) {
                    out[idx] = if (refinedAlpha[idx] < 24) Color.TRANSPARENT else px
                    continue
                }
                val a = refinedAlpha[idx]
                val isEdge = (a in 1..254) ||
                    (refinedAlpha[idx - 1] == 0) || (refinedAlpha[idx + 1] == 0) ||
                    (refinedAlpha[idx - w] == 0) || (refinedAlpha[idx + w] == 0)
                if (isEdge && a > 0) {
                    var sum = 0
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            sum += refinedAlpha[(y + dy) * w + (x + dx)]
                        }
                    }
                    val smoothA = (sum / 9).coerceIn(0, 255)
                    // Subtle color spill suppression on semi-transparent fringe pixels
                    val scale = if (smoothA < 180) 0.94f else 1f
                    val r = (Color.red(px) * scale).toInt().coerceIn(0, 255)
                    val g = (Color.green(px) * scale).toInt().coerceIn(0, 255)
                    val b = (Color.blue(px) * scale).toInt().coerceIn(0, 255)
                    out[idx] = if (smoothA < 12) Color.TRANSPARENT else Color.argb(smoothA, r, g, b)
                } else {
                    out[idx] = if (a < 12) Color.TRANSPARENT else Color.argb(a, Color.red(px), Color.green(px), Color.blue(px))
                }
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun borderFloodFillCutout(source: Bitmap, focusPoint: PointF?): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var borderCount = 0
        val step = max(1, min(w, h) / 40)
        for (x in 0 until w step step) {
            val top = pixels[x]
            val bot = pixels[(h - 1) * w + x]
            sumR += Color.red(top) + Color.red(bot)
            sumG += Color.green(top) + Color.green(bot)
            sumB += Color.blue(top) + Color.blue(bot)
            borderCount += 2
        }
        for (y in 0 until h step step) {
            val left = pixels[y * w]
            val right = pixels[y * w + (w - 1)]
            sumR += Color.red(left) + Color.red(right)
            sumG += Color.green(left) + Color.green(right)
            sumB += Color.blue(left) + Color.blue(right)
            borderCount += 2
        }
        val bgR = (sumR / borderCount).toInt()
        val bgG = (sumG / borderCount).toInt()
        val bgB = (sumB / borderCount).toInt()

        val focusX = ((focusPoint?.x ?: 0.5f).coerceIn(0.15f, 0.85f) * w).toInt()
        val focusY = ((focusPoint?.y ?: 0.5f).coerceIn(0.15f, 0.85f) * h).toInt()
        val protectRadius = min(w, h) * 0.16f

        val isBackground = BooleanArray(w * h)
        val visited = BooleanArray(w * h)
        val queue = ArrayDeque<Int>(w * 2 + h * 2)

        fun enqueue(x: Int, y: Int) {
            if (x < 0 || x >= w || y < 0 || y >= h) return
            val idx = y * w + x
            if (!visited[idx]) {
                visited[idx] = true
                queue.addLast(idx)
            }
        }

        for (x in 0 until w) {
            enqueue(x, 0)
            enqueue(x, h - 1)
        }
        for (y in 0 until h) {
            enqueue(0, y)
            enqueue(w - 1, y)
        }

        val colorTolerance = 46f
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % w
            val y = idx / w
            val px = pixels[idx]
            val dr = (Color.red(px) - bgR).toFloat()
            val dg = (Color.green(px) - bgG).toFloat()
            val db = (Color.blue(px) - bgB).toFloat()
            val dist = sqrt(dr * dr + dg * dg + db * db)

            val fx = x - focusX
            val fy = y - focusY
            val distFocus = sqrt((fx * fx + fy * fy).toFloat())
            val effectiveTol = if (distFocus < protectRadius) colorTolerance * 0.52f else colorTolerance

            if (dist <= effectiveTol) {
                isBackground[idx] = true
                enqueue(x - 1, y)
                enqueue(x + 1, y)
                enqueue(x, y - 1)
                enqueue(x, y + 1)
            }
        }

        val out = IntArray(w * h)
        var fgCount = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                if (isBackground[idx]) {
                    out[idx] = Color.TRANSPARENT
                } else {
                    val px = pixels[idx]
                    out[idx] = Color.argb(255, Color.red(px), Color.green(px), Color.blue(px))
                    fgCount++
                }
            }
        }

        if (fgCount < (w * h * 0.04f)) {
            val rx = w * 0.36f
            val ry = h * 0.40f
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    val nx = (x - focusX) / rx
                    val ny = (y - focusY) / ry
                    val d = sqrt(nx * nx + ny * ny)
                    val px = pixels[idx]
                    val alpha = when {
                        d <= 0.86f -> 255
                        d >= 1.0f -> 0
                        else -> ((1f - (d - 0.86f) / 0.14f) * 255f).toInt().coerceIn(0, 255)
                    }
                    out[idx] = Color.argb(alpha, Color.red(px), Color.green(px), Color.blue(px))
                }
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    fun trimTransparentMargins(bitmap: Bitmap, paddingPx: Int = 14): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1

        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                if ((row[x] ushr 24) > 20) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return bitmap

        val l = (minX - paddingPx).coerceAtLeast(0)
        val t = (minY - paddingPx).coerceAtLeast(0)
        val r = (maxX + paddingPx).coerceAtMost(w)
        val b = (maxY + paddingPx).coerceAtMost(h)
        return Bitmap.createBitmap(bitmap, l, t, max(1, r - l), max(1, b - t))
    }

    fun downscaleIfNeeded(source: Bitmap, maxSide: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxSide) return source
        val scale = maxSide.toFloat() / longest
        val newW = (source.width * scale).toInt().coerceAtLeast(1)
        val newH = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }
}
