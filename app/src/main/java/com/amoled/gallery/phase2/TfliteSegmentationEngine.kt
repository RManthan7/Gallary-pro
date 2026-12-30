package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Bundled offline TFLite neural segmentation engine:
 * - Primary: Google MediaPipe Selfie Segmenter (256x256 portrait/hair alpha mask)
 * - Secondary: Google MediaPipe DeepLab-v3 (257x257 21-class general objects/pets/products)
 * Returns a bilinearly upscaled continuous float confidence mask matching the source bitmap.
 */
class TfliteSegmentationEngine(context: Context) {

    private var selfieInterpreter: Interpreter? = null
    private var deeplabInterpreter: Interpreter? = null
    private val lock = Any()

    // Reusable direct buffers & scratch arrays to avoid multi-MB allocations per call
    private var selfieInBuf: ByteBuffer? = null
    private var selfieOutBuf: ByteBuffer? = null
    private var selfiePixels: IntArray? = null
    private var selfieMask: FloatArray? = null

    private var deeplabInBuf: ByteBuffer? = null
    private var deeplabOutBuf: ByteBuffer? = null
    private var deeplabPixels: IntArray? = null
    private var deeplabMask: FloatArray? = null
    private var deeplabLogits: FloatArray? = null

    init {
        selfieInterpreter = loadInterpreter(context, "models/selfie_segmenter.tflite")
        deeplabInterpreter = loadInterpreter(context, "models/deeplab_v3.tflite")
    }

    val isSelfieReady: Boolean get() = selfieInterpreter != null
    val isDeepLabReady: Boolean get() = deeplabInterpreter != null

    private fun ensureDirectBuffer(existing: ByteBuffer?, byteSize: Int): ByteBuffer {
        if (existing != null && existing.capacity() >= byteSize) {
            existing.clear()
            return existing
        }
        return ByteBuffer.allocateDirect(byteSize).order(ByteOrder.nativeOrder())
    }

    private fun loadInterpreter(context: Context, assetPath: String): Interpreter? {
        return runCatching {
            val afd = context.assets.openFd(assetPath)
            val mapped = FileInputStream(afd.fileDescriptor).channel.map(
                FileChannel.MapMode.READ_ONLY,
                afd.startOffset,
                afd.declaredLength,
            )
            afd.close()
            Interpreter(mapped, Interpreter.Options().setNumThreads(4).setUseXNNPACK(true))
        }.getOrNull()
    }

    /**
     * Runs bundled TFLite segmentation returning (cutoutBitmap, engineLabel), or null if unavailable.
     */
    fun segment(source: Bitmap): Pair<Bitmap, String>? = synchronized(lock) {
        // 1. Try Selfie Segmenter (super crisp on people/hair/portraits)
        val selfie = selfieInterpreter
        if (selfie != null) {
            val mask = runSelfieModel(selfie, source)
            if (mask != null) {
                val fgRatio = foregroundRatio(mask)
                if (fgRatio in 0.06f..0.94f) {
                    val cutout = applyUpscaledMask(source, mask.data, mask.width, mask.height, lowCut = 0.14f, highCut = 0.86f)
                    return@synchronized cutout to "TFLite Selfie AI"
                }
            }
        }

        // 2. Fallback to DeepLab-v3 (cars, pets, bottles, furniture, general objects)
        val deeplab = deeplabInterpreter
        if (deeplab != null) {
            val mask = runDeepLabModel(deeplab, source)
            if (mask != null) {
                val fgRatio = foregroundRatio(mask)
                if (fgRatio in 0.04f..0.95f) {
                    val cutout = applyUpscaledMask(source, mask.data, mask.width, mask.height, lowCut = 0.22f, highCut = 0.78f)
                    return@synchronized cutout to "TFLite DeepLab-v3"
                }
            }
        }
        null
    }

    private data class FloatMask(val data: FloatArray, val width: Int, val height: Int)

    private fun foregroundRatio(mask: FloatMask): Float {
        var fg = 0
        for (v in mask.data) if (v > 0.5f) fg++
        return fg.toFloat() / max(1, mask.data.size)
    }

    private fun runSelfieModel(interp: Interpreter, source: Bitmap): FloatMask? = runCatching {
        val inShape = interp.getInputTensor(0).shape() // [1, H, W, 3]
        val h = inShape[1]
        val w = inShape[2]
        val count = w * h
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        val px = selfiePixels?.takeIf { it.size == count } ?: IntArray(count).also { selfiePixels = it }
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== source) scaled.recycle()

        val inBuf = ensureDirectBuffer(selfieInBuf, count * 3 * 4).also { selfieInBuf = it }
        for (c in px) {
            inBuf.putFloat(Color.red(c) / 255f)
            inBuf.putFloat(Color.green(c) / 255f)
            inBuf.putFloat(Color.blue(c) / 255f)
        }
        inBuf.rewind()

        val outShape = interp.getOutputTensor(0).shape() // [1, H, W, 1] or [1, H, W]
        val channels = if (outShape.size >= 4) outShape[3] else 1
        val outBuf = ensureDirectBuffer(selfieOutBuf, count * channels * 4).also { selfieOutBuf = it }
        interp.run(inBuf, outBuf)
        outBuf.rewind()

        val mask = selfieMask?.takeIf { it.size == count } ?: FloatArray(count).also { selfieMask = it }
        for (i in 0 until count) {
            val raw = outBuf.float
            for (ch in 1 until channels) outBuf.float
            mask[i] = raw.coerceIn(0f, 1f)
        }
        FloatMask(mask, w, h)
    }.getOrNull()

    private fun runDeepLabModel(interp: Interpreter, source: Bitmap): FloatMask? = runCatching {
        val inShape = interp.getInputTensor(0).shape() // [1, 257, 257, 3]
        val h = inShape[1]
        val w = inShape[2]
        val count = w * h
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        val px = deeplabPixels?.takeIf { it.size == count } ?: IntArray(count).also { deeplabPixels = it }
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== source) scaled.recycle()

        val inBuf = ensureDirectBuffer(deeplabInBuf, count * 3 * 4).also { deeplabInBuf = it }
        for (c in px) {
            inBuf.putFloat((Color.red(c) - 127.5f) / 127.5f)
            inBuf.putFloat((Color.green(c) - 127.5f) / 127.5f)
            inBuf.putFloat((Color.blue(c) - 127.5f) / 127.5f)
        }
        inBuf.rewind()

        val outShape = interp.getOutputTensor(0).shape() // [1, 257, 257, 21]
        val classes = if (outShape.size >= 4) outShape[3] else 21
        val outBuf = ensureDirectBuffer(deeplabOutBuf, count * classes * 4).also { deeplabOutBuf = it }
        interp.run(inBuf, outBuf)
        outBuf.rewind()

        val mask = deeplabMask?.takeIf { it.size == count } ?: FloatArray(count).also { deeplabMask = it }
        val logits = deeplabLogits?.takeIf { it.size == classes } ?: FloatArray(classes).also { deeplabLogits = it }
        for (i in 0 until count) {
            var maxL = -Float.MAX_VALUE
            for (ch in 0 until classes) {
                val v = outBuf.float
                logits[ch] = v
                if (v > maxL) maxL = v
            }
            // Softmax probability of background (class 0) -> foreground = 1 - P(bg)
            var sumExp = 0f
            for (ch in 0 until classes) {
                sumExp += exp((logits[ch] - maxL).toDouble()).toFloat()
            }
            val pBg = exp((logits[0] - maxL).toDouble()).toFloat() / max(1e-6f, sumExp)
            mask[i] = (1f - pBg).coerceIn(0f, 1f)
        }
        // Smooth stride-8 blockiness from DeepLab-v3 with a fast 3x3 Gaussian kernel (1-2-1)
        val smoothed = smoothMask3x3(mask, w, h)
        FloatMask(smoothed, w, h)
    }.getOrNull()

    private fun smoothMask3x3(src: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until h) {
            val y0 = max(0, y - 1)
            val y2 = min(h - 1, y + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - 1)
                val x2 = min(w - 1, x + 1)
                val sum =
                    src[y0 * w + x0] + src[y0 * w + x] * 2f + src[y0 * w + x2] +
                    src[y * w + x0] * 2f + src[y * w + x] * 4f + src[y * w + x2] * 2f +
                    src[y2 * w + x0] + src[y2 * w + x] * 2f + src[y2 * w + x2]
                out[y * w + x] = (sum / 16f).coerceIn(0f, 1f)
            }
        }
        return out
    }

    private fun applyUpscaledMask(
        source: Bitmap,
        mask: FloatArray,
        mw: Int,
        mh: Int,
        lowCut: Float = 0.16f,
        highCut: Float = 0.84f,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)

        val sx = (mw - 1).toFloat() / max(1, w - 1)
        val sy = (mh - 1).toFloat() / max(1, h - 1)
        val span = max(0.05f, highCut - lowCut)

        for (y in 0 until h) {
            val fy = y * sy
            val y0 = fy.toInt().coerceIn(0, mh - 1)
            val y1 = min(mh - 1, y0 + 1)
            val dy = fy - y0
            val rowOff = y * w
            val mRow0 = y0 * mw
            val mRow1 = y1 * mw
            for (x in 0 until w) {
                val fx = x * sx
                val x0 = fx.toInt().coerceIn(0, mw - 1)
                val x1 = min(mw - 1, x0 + 1)
                val dx = fx - x0
                val top = mask[mRow0 + x0] * (1f - dx) + mask[mRow0 + x1] * dx
                val bot = mask[mRow1 + x0] * (1f - dx) + mask[mRow1 + x1] * dx
                val conf = top * (1f - dy) + bot * dy
                // Smoothstep curve produces softer hair/shoulder feathering without halo steps
                val shaped = when {
                    conf <= lowCut -> 0f
                    conf >= highCut -> 1f
                    else -> {
                        val t = ((conf - lowCut) / span).coerceIn(0f, 1f)
                        t * t * (3f - 2f * t)
                    }
                }
                val a = (shaped * 255f).toInt().coerceIn(0, 255)
                val px = src[rowOff + x]
                out[rowOff + x] = if (a < 8) Color.TRANSPARENT else Color.argb(a, Color.red(px), Color.green(px), Color.blue(px))
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).apply { setHasAlpha(true) }
    }
}
