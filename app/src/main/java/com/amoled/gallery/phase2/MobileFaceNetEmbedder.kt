package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.sqrt

/**
 * On-device MobileFaceNet TFLite neural face embedder:
 * - Zero-copy mmap loading from assets/models/mobilefacenet.tflite
 * - XNNPACK 4-thread accelerated CPU inference (~15–30ms per face)
 * - Dynamic input/output tensor shape detection (defaults to 112x112 -> 192-D float32)
 * - Test-time horizontal flip averaging + L2 normalization for superior angle invariance
 */
class MobileFaceNetEmbedder(context: Context) {

    private var interpreter: Interpreter? = null
    private var inputWidth = 112
    private var inputHeight = 112
    private var outputDim = 192
    private val lock = Any()

    private var inputBuffer: ByteBuffer? = null
    private var pixelScratch = IntArray(112 * 112)
    private var outputScratch = Array(1) { FloatArray(192) }

    val isReady: Boolean
        get() = interpreter != null

    init {
        runCatching {
            val afd = context.assets.openFd("models/mobilefacenet.tflite")
            val mapped = FileInputStream(afd.fileDescriptor).channel.map(
                FileChannel.MapMode.READ_ONLY,
                afd.startOffset,
                afd.declaredLength,
            )
            afd.close()

            val options = Interpreter.Options().apply {
                setNumThreads(4)
                setUseXNNPACK(true)
            }
            val interp = Interpreter(mapped, options)
            val inShape = interp.getInputTensor(0).shape() // [1, H, W, 3]
            val outShape = interp.getOutputTensor(0).shape() // [1, D]
            if (inShape.size >= 4) {
                inputHeight = inShape[1].coerceAtLeast(64)
                inputWidth = inShape[2].coerceAtLeast(64)
            }
            if (outShape.size >= 2) {
                outputDim = outShape[1].coerceAtLeast(64)
            }
            pixelScratch = IntArray(inputWidth * inputHeight)
            outputScratch = Array(1) { FloatArray(outputDim) }
            inputBuffer = ByteBuffer.allocateDirect(inputWidth * inputHeight * 3 * 4)
                .order(ByteOrder.nativeOrder())
            interpreter = interp
        }
    }

    /**
     * Computes an L2-normalized neural face embedding averaged across the face crop
     * and its horizontal mirror for robust left/right profile consistency.
     */
    fun embed(alignedFace: Bitmap): FloatArray? {
        val interp = interpreter ?: return null
        val buf = inputBuffer ?: return null

        synchronized(lock) {
            return runCatching {
                val scaled = if (alignedFace.width != inputWidth || alignedFace.height != inputHeight) {
                    Bitmap.createScaledBitmap(alignedFace, inputWidth, inputHeight, true)
                } else alignedFace

                val direct = runInference(interp, buf, scaled)
                val flippedBmp = flipHorizontal(scaled)
                val mirrored = runInference(interp, buf, flippedBmp)
                flippedBmp.recycle()
                if (scaled !== alignedFace) scaled.recycle()

                val fused = FloatArray(outputDim) { i -> direct[i] + mirrored[i] }
                l2Normalize(fused)
            }.getOrNull()
        }
    }

    private fun runInference(interp: Interpreter, buf: ByteBuffer, bmp: Bitmap): FloatArray {
        bmp.getPixels(pixelScratch, 0, inputWidth, 0, 0, inputWidth, inputHeight)
        buf.rewind()
        for (px in pixelScratch) {
            buf.putFloat((Color.red(px) - 127.5f) / 127.5f)
            buf.putFloat((Color.green(px) - 127.5f) / 127.5f)
            buf.putFloat((Color.blue(px) - 127.5f) / 127.5f)
        }
        buf.rewind()
        val outArr = outputScratch[0]
        java.util.Arrays.fill(outArr, 0f)
        interp.run(buf, outputScratch)
        return outArr.copyOf()
    }

    private fun flipHorizontal(src: Bitmap): Bitmap {
        val m = Matrix().apply { postScale(-1f, 1f, src.width / 2f, src.height / 2f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm <= 1e-6f) return vec
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    fun close() {
        synchronized(lock) {
            runCatching { interpreter?.close() }
            interpreter = null
        }
    }
}
