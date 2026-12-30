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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import kotlin.coroutines.coroutineContext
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

data class SegmentationOutput(
    val bitmap: Bitmap,
    val usedMlKit: Boolean,
    val engineLabel: String,
    val note: String? = null,
)

/**
 * Reliable on-device subject segmentation engine with continuous hair/edge alpha feathering:
 * 1. Decodes bounded ARGB_8888 bitmap (never OOMs on 50MP+ photos).
 * 2. Runs Play Services ML Kit Subject Segmentation with confidence mask validation.
 * 3. If the optional ML Kit module is not yet downloaded or fails, runs an upgraded
 *    4-zone border-color flood-fill + center-saliency fallback and reports the engine clearly.
 */
object OnDeviceSegmenter {

    private val subjectSegmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundConfidenceMask()
            .enableForegroundBitmap()
            .build()
        SubjectSegmentation.getClient(options)
    }

    @Volatile
    private var tfliteEngine: TfliteSegmentationEngine? = null

    private fun getTfliteEngine(context: Context): TfliteSegmentationEngine {
        return tfliteEngine ?: synchronized(this) {
            tfliteEngine ?: TfliteSegmentationEngine(context.applicationContext).also { tfliteEngine = it }
        }
    }

    suspend fun segmentForeground(
        context: Context,
        imageUri: Uri,
        focusPoint: PointF? = null,
    ): Bitmap = segmentForegroundDetailed(context, imageUri, focusPoint).bitmap

    suspend fun segmentForegroundDetailed(
        context: Context,
        imageUri: Uri,
        focusPoint: PointF? = null,
        sourceBitmapOverride: Bitmap? = null,
    ): SegmentationOutput = withContext(Dispatchers.IO) {
        val working: Bitmap = if (sourceBitmapOverride != null && !sourceBitmapOverride.isRecycled) {
            val down = downscaleIfNeeded(sourceBitmapOverride, maxSide = 1280)
            if (down === sourceBitmapOverride || sourceBitmapOverride.config != Bitmap.Config.ARGB_8888) {
                val copy = down.copy(Bitmap.Config.ARGB_8888, false)
                if (down !== sourceBitmapOverride) down.recycle()
                copy
            } else {
                down
            }
        } else {
            val decoded = HeifConverter.decodeBoundedBitmap(context, imageUri, maxSide = 1280)
                ?: throw IllegalStateException("Unable to decode photo")
            val argb = if (decoded.config != Bitmap.Config.ARGB_8888) {
                val copy = decoded.copy(Bitmap.Config.ARGB_8888, false)
                decoded.recycle()
                copy
            } else decoded
            val down = downscaleIfNeeded(argb, maxSide = 1280)
            if (down !== argb) argb.recycle()
            down
        }
        coroutineContext.ensureActive()

        // 1. Try bundled offline TFLite Selfie Segmenter / DeepLab-v3 first (zero download wait!)
        val tfliteResult = runCatching { getTfliteEngine(context).segment(working) }.getOrNull()
        if (tfliteResult != null) {
            val (rawCutout, label) = tfliteResult
            working.recycle()
            val refined = refineMaskEdges(rawCutout)
            if (refined !== rawCutout) rawCutout.recycle()
            return@withContext SegmentationOutput(
                bitmap = refined,
                usedMlKit = true,
                engineLabel = label,
            )
        }

        // 2. Try Play Services ML Kit Subject Segmentation
        var mlKitFailureNote: String? = null
        val mlKitBitmap: Bitmap? = try {
            val image = InputImage.fromBitmap(working, 0)
            val result = kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                subjectSegmenter.process(image).await()
            }
            if (result != null) {
                val expectedCount = working.width * working.height
                val mask = result.foregroundConfidenceMask
                val candidate = when {
                    mask != null && mask.capacity() >= expectedCount -> applyConfidenceMask(working, mask)
                    result.foregroundBitmap != null -> ensureArgbWithAlpha(result.foregroundBitmap!!)
                    else -> null
                }
                if (candidate != null && hasMeaningfulTransparency(candidate)) {
                    candidate
                } else {
                    candidate?.recycle()
                    mlKitFailureNote = "ML Kit returned empty mask — used local cutout"
                    null
                }
            } else {
                mlKitFailureNote = "ML Kit timed out — used local cutout"
                null
            }
        } catch (e: Exception) {
            mlKitFailureNote = when {
                e.message?.contains("Waiting for the", ignoreCase = true) == true ->
                    "ML Kit model downloading — used local cutout"
                else -> "Used local cutout (${e.message?.take(48) ?: "ML unavailable"})"
            }
            null
        }

        if (mlKitBitmap != null) {
            working.recycle()
            val refined = refineMaskEdges(mlKitBitmap)
            if (refined !== mlKitBitmap) mlKitBitmap.recycle()
            return@withContext SegmentationOutput(
                bitmap = refined,
                usedMlKit = true,
                engineLabel = "ML Kit Subject AI",
            )
        }

        coroutineContext.ensureActive()
        val fallback = multiZoneBorderCutout(working, focusPoint)
        working.recycle()
        val refined = refineMaskEdges(fallback)
        if (refined !== fallback) fallback.recycle()
        SegmentationOutput(
            bitmap = refined,
            usedMlKit = false,
            engineLabel = "Local Saliency Cutout",
            note = mlKitFailureNote,
        )
    }

    private fun ensureArgbWithAlpha(bitmap: Bitmap): Bitmap {
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        copy.setHasAlpha(true)
        return copy
    }

    private fun hasMeaningfulTransparency(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val stepX = max(1, w / 32)
        val stepY = max(1, h / 32)
        var transparentCount = 0
        var opaqueCount = 0
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val a = Color.alpha(bitmap.getPixel(x, y))
                if (a < 40) transparentCount++
                else if (a > 200) opaqueCount++
            }
        }
        val total = max(1, transparentCount + opaqueCount)
        return transparentCount > total * 0.03f && opaqueCount > total * 0.03f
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
        maskBuffer.position(0)

        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            val rawConf = if (maskBuffer.hasRemaining()) maskBuffer.get() else 0f
            val conf = when {
                rawConf <= 0.16f -> 0f
                rawConf >= 0.84f -> 1f
                else -> ((rawConf - 0.16f) / 0.68f).pow(0.90f).coerceIn(0f, 1f)
            }
            val a = (conf * 255f).toInt().coerceIn(0, 255)
            val px = pixels[i]
            out[i] = if (a == 0) Color.TRANSPARENT else Color.argb(a, Color.red(px), Color.green(px), Color.blue(px))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).apply { setHasAlpha(true) }
    }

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

        // 5x5 color-guided bilateral feathering along edges for crisp hair & clothing cutouts
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val px = pixels[idx]
                if (y < 2 || y >= h - 2 || x < 2 || x >= w - 2) {
                    out[idx] = if (refinedAlpha[idx] < 20) Color.TRANSPARENT else px
                    continue
                }
                val a = refinedAlpha[idx]
                val isEdge = (a in 1..254) ||
                    (refinedAlpha[idx - 1] == 0) || (refinedAlpha[idx + 1] == 0) ||
                    (refinedAlpha[idx - w] == 0) || (refinedAlpha[idx + w] == 0)
                if (isEdge && a > 0) {
                    val cr = Color.red(px)
                    val cg = Color.green(px)
                    val cb = Color.blue(px)
                    var aSum = 0f
                    var wSum = 0f
                    for (dy in -2..2) {
                        val ny = y + dy
                        val rowOff = ny * w
                        for (dx in -2..2) {
                            val nIdx = rowOff + (x + dx)
                            val npx = pixels[nIdx]
                            val dr = Color.red(npx) - cr
                            val dg = Color.green(npx) - cg
                            val db = Color.blue(npx) - cb
                            val colorDist2 = (dr * dr + dg * dg + db * db).toFloat()
                            val spatialW = 1f / (1f + (dx * dx + dy * dy) * 0.45f)
                            val rangeW = 1f / (1f + colorDist2 / 900f)
                            val wt = spatialW * rangeW
                            aSum += refinedAlpha[nIdx] * wt
                            wSum += wt
                        }
                    }
                    val smoothA = (aSum / max(1e-4f, wSum)).toInt().coerceIn(0, 255)
                    val spillFactor = if (smoothA < 185) 0.93f else 1f
                    val r = (cr * spillFactor).toInt().coerceIn(0, 255)
                    val g = (cg * spillFactor).toInt().coerceIn(0, 255)
                    val b = (cb * spillFactor).toInt().coerceIn(0, 255)
                    out[idx] = if (smoothA < 10) Color.TRANSPARENT else Color.argb(smoothA, r, g, b)
                } else {
                    out[idx] = if (a < 10) Color.TRANSPARENT else Color.argb(a, Color.red(px), Color.green(px), Color.blue(px))
                }
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).apply { setHasAlpha(true) }
    }

    /**
     * Multi-zone border flood fill sampling 4 distinct border regions (top-left, top-right,
     * bottom-left, bottom-right) so gradients and two-tone backgrounds are cleanly removed
     * while protecting the central subject.
     */
    private fun multiZoneBorderCutout(source: Bitmap, focusPoint: PointF?): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val zoneColors = ArrayList<IntArray>(4)
        val patch = max(4, min(w, h) / 24)
        fun sampleCorner(startX: Int, startY: Int): IntArray {
            var r = 0L; var g = 0L; var b = 0L; var c = 0
            for (y in startY until min(h, startY + patch)) {
                for (x in startX until min(w, startX + patch)) {
                    val px = pixels[y * w + x]
                    r += Color.red(px); g += Color.green(px); b += Color.blue(px)
                    c++
                }
            }
            val n = max(1, c)
            return intArrayOf((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }
        zoneColors.add(sampleCorner(0, 0))
        zoneColors.add(sampleCorner(max(0, w - patch), 0))
        zoneColors.add(sampleCorner(0, max(0, h - patch)))
        zoneColors.add(sampleCorner(max(0, w - patch), max(0, h - patch)))

        fun minBgDistance(px: Int): Float {
            val r = Color.red(px).toFloat()
            val g = Color.green(px).toFloat()
            val b = Color.blue(px).toFloat()
            var best = Float.MAX_VALUE
            for (bg in zoneColors) {
                val dr = r - bg[0]; val dg = g - bg[1]; val db = b - bg[2]
                val d = sqrt(dr * dr + dg * dg + db * db)
                if (d < best) best = d
            }
            return best
        }

        val focusX = ((focusPoint?.x ?: 0.5f).coerceIn(0.15f, 0.85f) * w).toInt()
        val focusY = ((focusPoint?.y ?: 0.5f).coerceIn(0.15f, 0.85f) * h).toInt()
        val protectRadius = min(w, h) * 0.17f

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

        val baseTolerance = 44f
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % w; val y = idx / w
            val dist = minBgDistance(pixels[idx])

            val fx = x - focusX; val fy = y - focusY
            val distFocus = sqrt((fx * fx + fy * fy).toFloat())
            val effectiveTol = if (distFocus < protectRadius) baseTolerance * 0.45f else baseTolerance

            if (dist <= effectiveTol) {
                isBackground[idx] = true
                enqueue(x - 1, y); enqueue(x + 1, y); enqueue(x, y - 1); enqueue(x, y + 1)
            }
        }

        val out = IntArray(w * h)
        var fgCount = 0
        for (i in 0 until w * h) {
            if (isBackground[i]) {
                out[i] = Color.TRANSPARENT
            } else {
                val px = pixels[i]
                out[i] = Color.argb(255, Color.red(px), Color.green(px), Color.blue(px))
                fgCount++
            }
        }

        if (fgCount < (w * h * 0.05f) || fgCount > (w * h * 0.96f)) {
            val rx = w * 0.36f; val ry = h * 0.42f
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    val nx = (x - focusX) / rx; val ny = (y - focusY) / ry
                    val d = sqrt(nx * nx + ny * ny)
                    val px = pixels[idx]
                    val alpha = when {
                        d <= 0.84f -> 255
                        d >= 1.0f -> 0
                        else -> ((1f - (d - 0.84f) / 0.16f) * 255f).toInt().coerceIn(0, 255)
                    }
                    out[idx] = Color.argb(alpha, Color.red(px), Color.green(px), Color.blue(px))
                }
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).apply { setHasAlpha(true) }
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
        return Bitmap.createBitmap(bitmap, l, t, max(1, r - l), max(1, b - t)).apply { setHasAlpha(true) }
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
