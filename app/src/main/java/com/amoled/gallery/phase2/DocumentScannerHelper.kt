package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import com.amoled.gallery.util.HeifConverter
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class DocEnhanceMode(val label: String) {
    ORIGINAL("Original"),
    MAGIC_COLOR("Magic Color"),
    BW_CRISP("B&W Crisp"),
}

data class QuadPoint(val x: Float, val y: Float)

data class DocumentScanResult(
    val croppedBitmap: Bitmap,
    val magicColorBitmap: Bitmap,
    val enhancedBwBitmap: Bitmap,
    val extractedText: String,
    val extractedLines: List<String>,
    val detectedBoundsFraction: String,
    val wasDeskewed: Boolean = false,
)

/**
 * Pure-Kotlin 4-corner quadrilateral ordering & perspective dimension math (JVM unit-testable).
 */
object DocumentQuadMath {
    /**
     * Orders 4 arbitrary corner points into clockwise [topLeft, topRight, bottomRight, bottomLeft].
     */
    fun orderCorners(points: List<QuadPoint>): List<QuadPoint> {
        if (points.size != 4) return points
        val sortedBySum = points.sortedBy { it.x + it.y }
        val sortedByDiff = points.sortedBy { it.y - it.x }
        val tl = sortedBySum.first()
        val br = sortedBySum.last()
        val tr = sortedByDiff.first()
        val bl = sortedByDiff.last()
        return listOf(tl, tr, br, bl)
    }

    /**
     * Computes deskewed flat output width/height from ordered [TL, TR, BR, BL] corners.
     */
    fun computeOutputSize(ordered: List<QuadPoint>, maxDim: Int = 1440): Pair<Int, Int> {
        if (ordered.size != 4) return 800 to 1000
        val (tl, tr, br, bl) = ordered
        val widthTop = hypot(tr.x - tl.x, tr.y - tl.y)
        val widthBottom = hypot(br.x - bl.x, br.y - bl.y)
        val heightLeft = hypot(bl.x - tl.x, bl.y - tl.y)
        val heightRight = hypot(br.x - tr.x, br.y - tr.y)

        var w = max(widthTop, widthBottom).coerceAtLeast(32f)
        var h = max(heightLeft, heightRight).coerceAtLeast(32f)
        val maxSide = max(w, h)
        if (maxSide > maxDim) {
            val scale = maxDim / maxSide
            w *= scale
            h *= scale
        }
        return w.toInt().coerceAtLeast(32) to h.toInt().coerceAtLeast(32)
    }

    /**
     * Returns true when the detected quad area covers a plausible document region (15%–98% of frame).
     */
    fun isValidQuad(ordered: List<QuadPoint>, srcW: Float, srcH: Float): Boolean {
        if (ordered.size != 4 || srcW <= 0f || srcH <= 0f) return false
        val area = abs(polygonArea(ordered))
        val frameArea = srcW * srcH
        val ratio = area / frameArea
        return ratio in 0.14f..0.98f
    }

    fun polygonArea(pts: List<QuadPoint>): Float {
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += (a.x * b.y - b.x * a.y)
        }
        return sum * 0.5f
    }
}

/**
 * Professional AI Document Scanner processing pipeline:
 * 1. Detects 4 document corners from bright/high-contrast page contour edges.
 * 2. Applies perspective correction & deskewing via Android Matrix.setPolyToPoly.
 * 3. Generates 3 clean scan enhancements: Original, Magic Color, and B&W Crisp.
 * 4. Extracts selectable, line-by-line OCR text with ML Kit Text Recognition.
 */
object DocumentScannerHelper {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun scanDocument(context: Context, imageUri: Uri): DocumentScanResult =
        withContext(Dispatchers.IO) {
            val raw = HeifConverter.decodeBoundedBitmap(context, imageUri, maxSide = 1280)
                ?: throw IllegalStateException("Could not decode image for document scan")
            val working = OnDeviceSegmenter.downscaleIfNeeded(raw, maxSide = 1280)
            if (working !== raw) raw.recycle()

            val quad = detectDocumentQuad(working)
            val deskewed: Bitmap
            val wasDeskewed: Boolean
            val boundsLabel: String

            if (quad != null && DocumentQuadMath.isValidQuad(quad, working.width.toFloat(), working.height.toFloat())) {
                deskewed = perspectiveWarp(working, quad)
                wasDeskewed = true
                val (outW, outH) = DocumentQuadMath.computeOutputSize(quad, maxDim = 1280)
                boundsLabel = "${(outW * 100 / working.width).coerceIn(10, 100)}% × ${(outH * 100 / working.height).coerceIn(10, 100)}% · Deskewed"
            } else {
                val rect = detectContentRect(working)
                deskewed = Bitmap.createBitmap(
                    working,
                    rect.left,
                    rect.top,
                    rect.width.coerceAtLeast(16),
                    rect.height.coerceAtLeast(16),
                )
                wasDeskewed = false
                boundsLabel = "${(rect.width * 100 / rect.srcW).coerceIn(10, 100)}% × ${(rect.height * 100 / rect.srcH).coerceIn(10, 100)}%"
            }
            if (deskewed !== working) working.recycle()

            val magicColor = applyMagicColorFilter(deskewed)
            val bwEnhanced = applyCrispDocumentFilter(deskewed)

            val lines = mutableListOf<String>()
            val fullText = try {
                val visionText = withTimeoutOrNull(4_500L) {
                    recognizer.process(InputImage.fromBitmap(magicColor, 0)).await()
                }
                visionText?.textBlocks?.forEach { block ->
                    block.lines.forEach { line ->
                        val clean = line.text.trim()
                        if (clean.isNotEmpty()) lines.add(clean)
                    }
                }
                visionText?.text?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }

            DocumentScanResult(
                croppedBitmap = deskewed,
                magicColorBitmap = magicColor,
                enhancedBwBitmap = bwEnhanced,
                extractedText = fullText,
                extractedLines = lines,
                detectedBoundsFraction = boundsLabel,
                wasDeskewed = wasDeskewed,
            )
        }

    /**
     * Detects 4 perspective document corners using bright-page + edge contour extrema
     * (minimum/maximum x+y and y-x over candidate document boundary pixels).
     */
    private fun detectDocumentQuad(source: Bitmap): List<QuadPoint>? {
        val sample = OnDeviceSegmenter.downscaleIfNeeded(source, maxSide = 160)
        val sw = sample.width
        val sh = sample.height
        val px = IntArray(sw * sh)
        sample.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (sample !== source) sample.recycle()

        val luma = FloatArray(sw * sh) { i ->
            val c = px[i]
            0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        }

        // Estimate background vs paper luminance using border vs center median-ish mean
        var borderSum = 0f; var borderCnt = 0
        var centerSum = 0f; var centerCnt = 0
        for (y in 0 until sh) {
            for (x in 0 until sw) {
                val v = luma[y * sw + x]
                val isBorder = x < sw / 10 || x >= sw - sw / 10 || y < sh / 10 || y >= sh - sh / 10
                if (isBorder) { borderSum += v; borderCnt++ }
                if (x in (sw / 4)..(3 * sw / 4) && y in (sh / 4)..(3 * sh / 4)) { centerSum += v; centerCnt++ }
            }
        }
        val borderMean = borderSum / borderCnt.coerceAtLeast(1)
        val centerMean = centerSum / centerCnt.coerceAtLeast(1)
        val paperIsBright = centerMean >= borderMean + 12f
        val threshold = (borderMean + centerMean) * 0.5f

        var minSum = Float.MAX_VALUE; var maxSum = -Float.MAX_VALUE
        var minDiff = Float.MAX_VALUE; var maxDiff = -Float.MAX_VALUE
        var tl = QuadPoint(0f, 0f)
        var br = QuadPoint(sw - 1f, sh - 1f)
        var tr = QuadPoint(sw - 1f, 0f)
        var bl = QuadPoint(0f, sh - 1f)
        var found = 0

        for (y in 2 until sh - 2) {
            for (x in 2 until sw - 2) {
                val i = y * sw + x
                val v = luma[i]
                val isPage = if (paperIsBright) v > threshold else {
                    // Fallback to strong local edge when background & page luminance are close
                    val gx = abs(luma[i + 1] - luma[i - 1])
                    val gy = abs(luma[i + sw] - luma[i - sw])
                    gx + gy > 46f
                }
                if (!isPage) continue
                // Require at least one neighbor transition so we pick outer boundary pixels
                val isEdge = if (paperIsBright) {
                    luma[i - 1] <= threshold || luma[i + 1] <= threshold ||
                        luma[i - sw] <= threshold || luma[i + sw] <= threshold
                } else true
                if (!isEdge) continue

                found++
                val sum = (x + y).toFloat()
                val diff = (y - x).toFloat()
                if (sum < minSum) { minSum = sum; tl = QuadPoint(x.toFloat(), y.toFloat()) }
                if (sum > maxSum) { maxSum = sum; br = QuadPoint(x.toFloat(), y.toFloat()) }
                if (diff < minDiff) { minDiff = diff; tr = QuadPoint(x.toFloat(), y.toFloat()) }
                if (diff > maxDiff) { maxDiff = diff; bl = QuadPoint(x.toFloat(), y.toFloat()) }
            }
        }

        if (found < 40) return null
        val sx = source.width.toFloat() / sw
        val sy = source.height.toFloat() / sh
        val scaled = listOf(tl, tr, br, bl).map {
            QuadPoint((it.x * sx).coerceIn(0f, source.width.toFloat()), (it.y * sy).coerceIn(0f, source.height.toFloat()))
        }
        return DocumentQuadMath.orderCorners(scaled)
    }

    /**
     * Warps an angled 4-corner quadrilateral straight into a flat, deskewed rectangle.
     */
    private fun perspectiveWarp(source: Bitmap, ordered: List<QuadPoint>): Bitmap {
        val (outW, outH) = DocumentQuadMath.computeOutputSize(ordered, maxDim = 1440)
        val (tl, tr, br, bl) = ordered
        val srcPts = floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y)
        val dstPts = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        if (!ok) return source

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, matrix, paint)
        return out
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
                val edge = abs(lum - lumR) + abs(lum - lumB)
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

    /**
     * Magic Color enhancement: whitens uneven shadows/paper background while preserving
     * vivid stamp, signature, and highlighter colors (clean CamScanner/Samsung Doc style).
     */
    private fun applyMagicColorFilter(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)

        // Coarse white-paper normalization from 90th-percentile luminance
        val hist = IntArray(256)
        for (i in src.indices step 4) {
            val c = src[i]
            val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)).toInt().coerceIn(0, 255)
            hist[lum]++
        }
        val target = (src.size / 4) * 90 / 100
        var acc = 0
        var p90 = 225f
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= target) {
                p90 = v.toFloat().coerceAtLeast(155f)
                break
            }
        }
        val gain = (250f / p90).coerceIn(1.0f, 1.6f)
        val lut = IntArray(256) { v ->
            val boosted = (v * gain).coerceIn(0f, 255f)
            (((boosted - 128f) * 1.24f) + 134f).toInt().coerceIn(0, 255)
        }

        for (i in src.indices) {
            val c = src[i]
            val r = lut[Color.red(c)]
            val g = lut[Color.green(c)]
            val b = lut[Color.blue(c)]
            val lum = (r * 77 + g * 150 + b * 29) shr 8
            if (lum > 235) {
                val nr = (lum + ((r - lum) * 2) / 5).coerceIn(0, 255)
                val ng = (lum + ((g - lum) * 2) / 5).coerceIn(0, 255)
                val nb = (lum + ((b - lum) * 2) / 5).coerceIn(0, 255)
                out[i] = Color.rgb(nr, ng, nb)
            } else {
                val nr = (lum + ((r - lum) * 118) / 100).coerceIn(0, 255)
                val ng = (lum + ((g - lum) * 118) / 100).coerceIn(0, 255)
                val nb = (lum + ((b - lum) * 118) / 100).coerceIn(0, 255)
                out[i] = Color.rgb(nr, ng, nb)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * B&W Crisp filter: adaptive contrast thresholding for razor-sharp receipts, notes, and IDs.
     */
    private fun applyCrispDocumentFilter(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val luma = IntArray(w * h) { i ->
            val c = src[i]
            (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)).toInt().coerceIn(0, 255)
        }

        // Fast integral image for adaptive local mean (removes diagonal shadows!)
        val iw = w + 1
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            for (x in 0 until w) {
                rowSum += luma[y * w + x]
                integral[(y + 1) * iw + (x + 1)] = integral[y * iw + (x + 1)] + rowSum
            }
        }

        val radius = max(12, min(w, h) / 28)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y1 = (y - radius).coerceAtLeast(0)
            val y2 = (y + radius).coerceAtMost(h - 1)
            for (x in 0 until w) {
                val x1 = (x - radius).coerceAtLeast(0)
                val x2 = (x + radius).coerceAtMost(w - 1)
                val area = ((x2 - x1 + 1) * (y2 - y1 + 1)).toFloat()
                val sum = integral[(y2 + 1) * iw + (x2 + 1)] -
                    integral[y1 * iw + (x2 + 1)] -
                    integral[(y2 + 1) * iw + x1] +
                    integral[y1 * iw + x1]
                val localMean = sum / area
                val v = luma[y * w + x]
                val diff = v - localMean
                val outV = when {
                    diff < -14f -> (v * 0.35f).toInt().coerceIn(0, 48)
                    diff < -6f -> 105
                    else -> 255
                }
                out[y * w + x] = Color.rgb(outV, outV, outV)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
