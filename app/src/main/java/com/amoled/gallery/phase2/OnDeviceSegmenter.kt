package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Shader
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
import kotlin.math.pow
import kotlin.math.sqrt

enum class CutoutBackdrop(val label: String) {
    TRANSPARENT("Transparent"),
    AMOLED_BLACK("AMOLED"),
    CARBON_DARK("Carbon"),
    STUDIO_WHITE("White"),
    CYAN_GLOW("Cyan Glow"),
    NEON_GRADIENT("Neon"),
    SUNSET_GRADIENT("Sunset"),
}

/**
 * Upgraded subject segmentation engine with continuous hair/edge alpha feathering:
 * 1. Requests ML Kit Subject Segmentation foreground confidence mask (0..1 float alpha)
 *    for much smoother hair/fur/clothing edges than a hard binary cutout.
 * 2. Falls back cleanly to a pure-Kotlin border-seeded flood-fill + center-saliency matte.
 * 3. Runs edge-aware alpha refinement, pinhole closing, speck cleanup, and fringe decontamination.
 */
object OnDeviceSegmenter {

    private val subjectSegmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundConfidenceMask()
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
            val mask = result.foregroundConfidenceMask
            if (mask != null) {
                applyConfidenceMask(working, mask)
            } else {
                result.foregroundBitmap?.copy(Bitmap.Config.ARGB_8888, true)
            }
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
     * Composites a transparent cutout over a solid AMOLED, white, or gradient studio backdrop.
     */
    fun compositeWithBackdrop(cutout: Bitmap, backdrop: CutoutBackdrop): Bitmap {
        if (backdrop == CutoutBackdrop.TRANSPARENT) return cutout
        val w = cutout.width
        val h = cutout.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (backdrop) {
            CutoutBackdrop.TRANSPARENT -> Unit
            CutoutBackdrop.AMOLED_BLACK -> bgPaint.color = Color.BLACK
            CutoutBackdrop.CARBON_DARK -> bgPaint.color = Color.parseColor("#131313")
            CutoutBackdrop.STUDIO_WHITE -> bgPaint.color = Color.parseColor("#F5F5F7")
            CutoutBackdrop.CYAN_GLOW -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(Color.parseColor("#001A1E"), Color.parseColor("#00525A"), Color.parseColor("#00A9B5")),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            CutoutBackdrop.NEON_GRADIENT -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(Color.parseColor("#00F0FF"), Color.parseColor("#3B28CC"), Color.parseColor("#110022")),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            CutoutBackdrop.SUNSET_GRADIENT -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(Color.parseColor("#FF5449"), Color.parseColor("#8A1C7C"), Color.parseColor("#131313")),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        canvas.drawBitmap(cutout, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun applyConfidenceMask(source: Bitmap, maskBuffer: java.nio.FloatBuffer): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        maskBuffer.rewind()

        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            val rawConf = if (maskBuffer.hasRemaining()) maskBuffer.get() else 0f
            // Soft S-curve keeps crisp hair wisps while dropping noisy background haze
            val conf = when {
                rawConf <= 0.14f -> 0f
                rawConf >= 0.86f -> 1f
                else -> ((rawConf - 0.14f) / 0.72f).pow(0.92f).coerceIn(0f, 1f)
            }
            val a = (conf * 255f).toInt().coerceIn(0, 255)
            val px = pixels[i]
            out[i] = if (a == 0) Color.TRANSPARENT else Color.argb(a, Color.red(px), Color.green(px), Color.blue(px))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Multi-pass hair/edge alpha refinement: removes detached dust specks, closes 1px pinholes,
     * applies edge-only 3x3 feathering, and suppresses semi-transparent background fringe spill.
     */
    private fun refineMaskEdges(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val alpha = IntArray(w * h) { (pixels[it] ushr 24) and 0xFF }
        val refinedAlpha = alpha.copyOf()

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val a = alpha[idx]
                var strongNeighbors = 0
                if (alpha[idx - 1] > 140) strongNeighbors++
                if (alpha[idx + 1] > 140) strongNeighbors++
                if (alpha[idx - w] > 140) strongNeighbors++
                if (alpha[idx + w] > 140) strongNeighbors++

                if (a > 120 && strongNeighbors == 0) {
                    refinedAlpha[idx] = 0
                } else if (a < 80 && strongNeighbors >= 3) {
                    refinedAlpha[idx] = 225
                }
            }
        }

        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val px = pixels[idx]
                if (y == 0 || y == h - 1 || x == 0 || x == w - 1) {
                    out[idx] = if (refinedAlpha[idx] < 20) Color.TRANSPARENT else px
                    continue
                }
                val a = refinedAlpha[idx]
                val isEdge = (a in 1..254) ||
                    (refinedAlpha[idx - 1] == 0) || (refinedAlpha[idx + 1] == 0) ||
                    (refinedAlpha[idx - w] == 0) || (refinedAlpha[idx + w] == 0)
                if (isEdge && a > 0) {
                    // Weighted Gaussian-like 3x3 feathering (center 4, axial 2, diag 1 -> /16)
                    val sum = refinedAlpha[idx] * 4 +
                        (refinedAlpha[idx - 1] + refinedAlpha[idx + 1] + refinedAlpha[idx - w] + refinedAlpha[idx + w]) * 2 +
                        refinedAlpha[idx - w - 1] + refinedAlpha[idx - w + 1] +
                        refinedAlpha[idx + w - 1] + refinedAlpha[idx + w + 1]
                    val smoothA = (sum / 16).coerceIn(0, 255)
                    val spillFactor = if (smoothA < 190) 0.94f else 1f
                    val r = (Color.red(px) * spillFactor).toInt().coerceIn(0, 255)
                    val g = (Color.green(px) * spillFactor).toInt().coerceIn(0, 255)
                    val b = (Color.blue(px) * spillFactor).toInt().coerceIn(0, 255)
                    out[idx] = if (smoothA < 10) Color.TRANSPARENT else Color.argb(smoothA, r, g, b)
                } else {
                    out[idx] = if (a < 10) Color.TRANSPARENT else Color.argb(a, Color.red(px), Color.green(px), Color.blue(px))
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

        var sumR = 0L; var sumG = 0L; var sumB = 0L; var borderCount = 0
        val step = max(1, min(w, h) / 40)
        for (x in 0 until w step step) {
            val top = pixels[x]; val bot = pixels[(h - 1) * w + x]
            sumR += Color.red(top) + Color.red(bot)
            sumG += Color.green(top) + Color.green(bot)
            sumB += Color.blue(top) + Color.blue(bot)
            borderCount += 2
        }
        for (y in 0 until h step step) {
            val left = pixels[y * w]; val right = pixels[y * w + (w - 1)]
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

        for (x in 0 until w) { enqueue(x, 0); enqueue(x, h - 1) }
        for (y in 0 until h) { enqueue(0, y); enqueue(w - 1, y) }

        val colorTolerance = 46f
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % w; val y = idx / w
            val px = pixels[idx]
            val dr = (Color.red(px) - bgR).toFloat()
            val dg = (Color.green(px) - bgG).toFloat()
            val db = (Color.blue(px) - bgB).toFloat()
            val dist = sqrt(dr * dr + dg * dg + db * db)

            val fx = x - focusX; val fy = y - focusY
            val distFocus = sqrt((fx * fx + fy * fy).toFloat())
            val effectiveTol = if (distFocus < protectRadius) colorTolerance * 0.52f else colorTolerance

            if (dist <= effectiveTol) {
                isBackground[idx] = true
                enqueue(x - 1, y); enqueue(x + 1, y); enqueue(x, y - 1); enqueue(x, y + 1)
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
            val rx = w * 0.36f; val ry = h * 0.40f
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    val nx = (x - focusX) / rx; val ny = (y - focusY) / ry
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
        val w = bitmap.width; val h = bitmap.height
        val row = IntArray(w)
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                if ((row[x] ushr 24) > 20) {
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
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
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }
}
