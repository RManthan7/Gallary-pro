package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.amoled.gallery.util.HeifConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure-Kotlin iterative boundary-diffusion inpainting engine (zero extra native blobs).
 * Dilates the user's brush mask slightly, fills inward from perimeter neighbors,
 * runs harmonic Laplacian relaxation, and adds subtle boundary-matched micro-grain.
 */
class InpaintingObjectEraser(private val context: Context) : ObjectEraser {

    override val isAvailable: Boolean = true

    override suspend fun eraseMaskedRegion(request: EraseMaskRequest): Phase2Result<Bitmap> =
        withContext(Dispatchers.IO) {
            try {
                val baseBitmap = HeifConverter.decodeBitmap(context, request.sourceUri)
                    ?: return@withContext Phase2Result.Unavailable("Could not decode source image")
                val result = eraseFromBitmap(baseBitmap, request.maskBitmap)
                baseBitmap.recycle()
                Phase2Result.Success(result)
            } catch (e: Exception) {
                Phase2Result.Unavailable("Object erase failed: ${e.message ?: "Error"}")
            }
        }

    suspend fun eraseFromBitmap(sourceBitmap: Bitmap, maskBitmap: Bitmap): Bitmap =
        withContext(Dispatchers.IO) {
            val working = OnDeviceSegmenter.downscaleIfNeeded(sourceBitmap, maxSide = 960)
            val w = working.width
            val h = working.height
            val scaledMask = if (maskBitmap.width != w || maskBitmap.height != h) {
                Bitmap.createScaledBitmap(maskBitmap, w, h, false)
            } else maskBitmap

            val pixels = IntArray(w * h)
            val maskPx = IntArray(w * h)
            working.getPixels(pixels, 0, w, 0, 0, w, h)
            scaledMask.getPixels(maskPx, 0, w, 0, 0, w, h)

            // Build binary mask with 2px dilation for cleaner halo elimination
            var rawMask = BooleanArray(w * h) { (maskPx[it] ushr 24) > 26 }
            repeat(2) {
                val next = rawMask.copyOf()
                for (y in 1 until h - 1) {
                    for (x in 1 until w - 1) {
                        val idx = y * w + x
                        if (!rawMask[idx] && (rawMask[idx - 1] || rawMask[idx + 1] || rawMask[idx - w] || rawMask[idx + w])) {
                            next[idx] = true
                        }
                    }
                }
                rawMask = next
            }
            val mask = rawMask
            val maskedCount = mask.count { it }

            if (scaledMask !== maskBitmap) scaledMask.recycle()
            if (maskedCount == 0) {
                return@withContext working.copy(Bitmap.Config.ARGB_8888, true).also {
                    if (working !== sourceBitmap) working.recycle()
                }
            }

            // Estimate subtle luminance noise from perimeter ring to avoid plastic flat patches
            var ringSum = 0.0
            var ringSq = 0.0
            var ringCount = 0
            for (y in 1 until h - 1) {
                for (x in 1 until w - 1) {
                    val idx = y * w + x
                    if (!mask[idx] && (mask[idx - 1] || mask[idx + 1] || mask[idx - w] || mask[idx + w])) {
                        val lum = 0.299 * Color.red(pixels[idx]) + 0.587 * Color.green(pixels[idx]) + 0.114 * Color.blue(pixels[idx])
                        ringSum += lum
                        ringSq += lum * lum
                        ringCount++
                    }
                }
            }
            val ringStdDev = if (ringCount > 4) {
                val mean = ringSum / ringCount
                sqrt((ringSq / ringCount - mean * mean).coerceAtLeast(0.0)).toFloat().coerceIn(0f, 10f) * 0.28f
            } else 0f

            val known = BooleanArray(w * h) { !mask[it] }
            val rArr = FloatArray(w * h) { Color.red(pixels[it]).toFloat() }
            val gArr = FloatArray(w * h) { Color.green(pixels[it]).toFloat() }
            val bArr = FloatArray(w * h) { Color.blue(pixels[it]).toFloat() }

            // Phase 1: Onion-peel inward propagation weighted by proximity
            var remaining = maskedCount
            val nextKnown = known.copyOf()
            var guard = 0
            while (remaining > 0 && guard < max(w, h)) {
                guard++
                var filledThisPass = 0
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val idx = y * w + x
                        if (known[idx]) continue
                        var sumR = 0f
                        var sumG = 0f
                        var sumB = 0f
                        var wSum = 0f
                        for (dy in -1..1) {
                            val ny = y + dy
                            if (ny < 0 || ny >= h) continue
                            for (dx in -1..1) {
                                if (dx == 0 && dy == 0) continue
                                val nx = x + dx
                                if (nx < 0 || nx >= w) continue
                                val nIdx = ny * w + nx
                                if (known[nIdx]) {
                                    val weight = if (dx == 0 || dy == 0) 1.0f else 0.707f
                                    sumR += rArr[nIdx] * weight
                                    sumG += gArr[nIdx] * weight
                                    sumB += bArr[nIdx] * weight
                                    wSum += weight
                                }
                            }
                        }
                        if (wSum > 0f) {
                            rArr[idx] = sumR / wSum
                            gArr[idx] = sumG / wSum
                            bArr[idx] = sumB / wSum
                            nextKnown[idx] = true
                            filledThisPass++
                        }
                    }
                }
                if (filledThisPass == 0) break
                System.arraycopy(nextKnown, 0, known, 0, known.size)
                remaining -= filledThisPass
            }

            // Phase 2: 16-pass harmonic Laplacian relaxation inside mask
            val rTmp = rArr.copyOf()
            val gTmp = gArr.copyOf()
            val bTmp = bArr.copyOf()
            repeat(16) {
                for (y in 1 until h - 1) {
                    for (x in 1 until w - 1) {
                        val idx = y * w + x
                        if (!mask[idx]) continue
                        rTmp[idx] = (rArr[idx - 1] + rArr[idx + 1] + rArr[idx - w] + rArr[idx + w]) * 0.25f
                        gTmp[idx] = (gArr[idx - 1] + gArr[idx + 1] + gArr[idx - w] + gArr[idx + w]) * 0.25f
                        bTmp[idx] = (bArr[idx - 1] + bArr[idx + 1] + bArr[idx - w] + bArr[idx + w]) * 0.25f
                    }
                }
                System.arraycopy(rTmp, 0, rArr, 0, rArr.size)
                System.arraycopy(gTmp, 0, gArr, 0, gArr.size)
                System.arraycopy(bTmp, 0, bArr, 0, bArr.size)
            }

            val rng = Random(42)
            val outPixels = IntArray(w * h)
            for (i in outPixels.indices) {
                if (mask[i]) {
                    val grain = if (ringStdDev > 0.5f) (rng.nextFloat() - 0.5f) * 2f * ringStdDev else 0f
                    outPixels[i] = Color.argb(
                        255,
                        (rArr[i] + grain).toInt().coerceIn(0, 255),
                        (gArr[i] + grain).toInt().coerceIn(0, 255),
                        (bArr[i] + grain).toInt().coerceIn(0, 255),
                    )
                } else {
                    outPixels[i] = pixels[i]
                }
            }

            if (working !== sourceBitmap) working.recycle()
            Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
        }
}
