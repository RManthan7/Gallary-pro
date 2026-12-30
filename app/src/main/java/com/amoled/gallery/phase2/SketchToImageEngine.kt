package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.util.Base64
import com.amoled.gallery.ui.editor.EditorStroke
import com.amoled.gallery.util.HeifConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class SketchStyle(val label: String, val promptSuffix: String) {
    PHOTOREALISTIC("Photorealistic", "photorealistic studio lighting, rich textures, sharp focus, 8k"),
    ANIME_COMIC("Anime / Comic", "vibrant anime comic illustration, crisp ink linework, cel shading"),
    WATERCOLOR("Watercolor", "delicate watercolor painting on textured paper, soft wet-edge blooms"),
    NEON_AMOLED("Neon AMOLED", "pure black AMOLED background, glowing electric cyan and magenta neon outlines"),
    RENDER_3D("3D Render", "glossy stylized 3D clay render, global illumination, rim light, octane"),
    CYBERPUNK("Cyberpunk", "futuristic cyberpunk neon rain aesthetic, teal and magenta split toning"),
}

data class SketchRenderResult(
    val bitmap: Bitmap,
    val sourceLabel: String,
    val usedCloud: Boolean,
    val strokeCount: Int = 0,
)

/**
 * Samsung Galaxy AI style Sketch-to-Image engine:
 * 1. Applies current Editor rotation/flip FIRST so normalized [0..1] sketch strokes map 1:1.
 * 2. Renders visible style-aware sketch strokes (neon glow halo / ink / soft bloom) onto the base.
 * 3. When preferCloud is true and optional BYOK endpoint + API key are set, sends over HTTPS.
 * 4. Otherwise runs a vivid, unmistakable, multi-pass procedural stylizer completely on-device.
 */
object SketchToImageEngine {

    suspend fun render(
        context: Context,
        baseUri: Uri,
        baseOverride: Bitmap?,
        sketchStrokes: List<EditorStroke>,
        style: SketchStyle,
        promptText: String,
        cloudEndpoint: String,
        cloudApiKey: String,
        rotationDegrees: Int = 0,
        flipHorizontal: Boolean = false,
        flipVertical: Boolean = false,
        preferCloud: Boolean = true,
    ): SketchRenderResult = withContext(Dispatchers.IO) {
        val decoded = baseOverride?.copy(Bitmap.Config.ARGB_8888, true)
            ?: HeifConverter.decodeBitmap(context, baseUri)
            ?: throw IllegalStateException("Could not decode base image")
        val scaled = OnDeviceSegmenter.downscaleIfNeeded(decoded, maxSide = 960)
        if (scaled !== decoded) decoded.recycle()

        val transformed = applyTransform(scaled, rotationDegrees, flipHorizontal, flipVertical)
        if (transformed !== scaled) scaled.recycle()

        val composited = transformed.copy(Bitmap.Config.ARGB_8888, true)
        if (transformed !== composited) transformed.recycle()
        drawSketchOntoBitmap(composited, sketchStrokes, style)

        // Optional BYOK cloud fallback (cleanly skipped when unconfigured or Local mode selected)
        val cloudConfigured = cloudEndpoint.isNotBlank() && cloudApiKey.isNotBlank()
        val attemptedCloud = preferCloud && cloudConfigured
        if (attemptedCloud) {
            val cloudBitmap = runCatching {
                callByokEndpoint(
                    endpoint = cloudEndpoint,
                    apiKey = cloudApiKey,
                    composited = composited,
                    prompt = buildString {
                        if (promptText.isNotBlank()) append(promptText.trim()).append(", ")
                        append(style.promptSuffix)
                    },
                )
            }.getOrNull()
            if (cloudBitmap != null) {
                composited.recycle()
                return@withContext SketchRenderResult(
                    bitmap = cloudBitmap,
                    sourceLabel = "Cloud BYOK · ${style.label}",
                    usedCloud = true,
                    strokeCount = sketchStrokes.size,
                )
            }
        }

        // Vivid offline procedural on-device stylization
        val stylized = stylizeOnDevice(composited, style)
        // Re-overlay subtle bright sketch accent for Neon/Cyberpunk so drawn lines truly glow!
        if (sketchStrokes.isNotEmpty() && (style == SketchStyle.NEON_AMOLED || style == SketchStyle.CYBERPUNK)) {
            drawSketchOntoBitmap(stylized, sketchStrokes, style, glowOnlyBoost = true)
        }
        composited.recycle()

        val label = when {
            attemptedCloud -> "Local fallback · ${style.label} (Cloud unreachable)"
            sketchStrokes.isEmpty() -> "On-Device · ${style.label} (Full photo)"
            else -> "On-Device · ${style.label} (${sketchStrokes.size} stroke${if (sketchStrokes.size == 1) "" else "s"})"
        }
        SketchRenderResult(stylized, label, usedCloud = false, strokeCount = sketchStrokes.size)
    }

    private fun applyTransform(
        source: Bitmap,
        rotationDegrees: Int,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
    ): Bitmap {
        val rot = ((rotationDegrees % 360) + 360) % 360
        if (rot == 0 && !flipHorizontal && !flipVertical) return source
        val matrix = Matrix().apply {
            if (flipHorizontal || flipVertical) {
                postScale(if (flipHorizontal) -1f else 1f, if (flipVertical) -1f else 1f)
            }
            if (rot != 0) postRotate(rot.toFloat())
        }
        return runCatching {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }.getOrDefault(source)
    }

    private fun drawSketchOntoBitmap(
        target: Bitmap,
        strokes: List<EditorStroke>,
        style: SketchStyle,
        glowOnlyBoost: Boolean = false,
    ) {
        if (strokes.isEmpty()) return
        val canvas = Canvas(target)
        val w = target.width.toFloat()
        val h = target.height.toFloat()

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        for (stroke in strokes) {
            if (stroke.points.size < 2) continue
            val path = Path().apply {
                val p0 = stroke.points.first()
                moveTo(p0.x * w, p0.y * h)
                for (i in 1 until stroke.points.size - 1) {
                    val cur = stroke.points[i]
                    val nxt = stroke.points[i + 1]
                    quadTo(
                        cur.x * w,
                        cur.y * h,
                        (cur.x + nxt.x) * 0.5f * w,
                        (cur.y + nxt.y) * 0.5f * h,
                    )
                }
                val last = stroke.points.last()
                lineTo(last.x * w, last.y * h)
            }

            val baseWidth = max(6f, stroke.strokeWidthFraction * w * 1.15f)
            val r = (stroke.color.red * 255).toInt().coerceIn(0, 255)
            val g = (stroke.color.green * 255).toInt().coerceIn(0, 255)
            val b = (stroke.color.blue * 255).toInt().coerceIn(0, 255)
            val a = (stroke.alpha * 255).toInt().coerceIn(110, 255)

            if (glowOnlyBoost || style == SketchStyle.NEON_AMOLED || style == SketchStyle.CYBERPUNK) {
                haloPaint.color = Color.argb(135, r, g, b)
                haloPaint.strokeWidth = baseWidth * 2.8f
                haloPaint.maskFilter = BlurMaskFilter(max(8f, baseWidth * 1.2f), BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(path, haloPaint)

                corePaint.color = Color.argb(245, min(255, r + 90), min(255, g + 90), min(255, b + 90))
                corePaint.strokeWidth = baseWidth * 0.72f
                corePaint.maskFilter = null
                canvas.drawPath(path, corePaint)
            } else if (style == SketchStyle.ANIME_COMIC) {
                haloPaint.color = Color.argb(220, 16, 14, 24)
                haloPaint.strokeWidth = baseWidth + 4f
                haloPaint.maskFilter = null
                canvas.drawPath(path, haloPaint)

                corePaint.color = Color.argb(a, r, g, b)
                corePaint.strokeWidth = baseWidth
                canvas.drawPath(path, corePaint)
            } else if (style == SketchStyle.WATERCOLOR) {
                haloPaint.color = Color.argb(85, r, g, b)
                haloPaint.strokeWidth = baseWidth * 2.1f
                haloPaint.maskFilter = BlurMaskFilter(max(6f, baseWidth * 0.9f), BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(path, haloPaint)

                corePaint.color = Color.argb((a * 0.78f).toInt().coerceIn(60, 210), r, g, b)
                corePaint.strokeWidth = baseWidth * 0.95f
                canvas.drawPath(path, corePaint)
            } else {
                corePaint.color = Color.argb(a, r, g, b)
                corePaint.strokeWidth = baseWidth
                corePaint.maskFilter = null
                canvas.drawPath(path, corePaint)
            }
        }
    }

    private fun stylizeOnDevice(source: Bitmap, style: SketchStyle): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)

        val luma = FloatArray(w * h) {
            val c = src[it]
            0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        }

        fun sobel(x: Int, y: Int): Float {
            if (x <= 0 || x >= w - 1 || y <= 0 || y >= h - 1) return 0f
            val i = y * w + x
            val gx = -luma[i - w - 1] + luma[i - w + 1] - 2f * luma[i - 1] + 2f * luma[i + 1] - luma[i + w - 1] + luma[i + w + 1]
            val gy = -luma[i - w - 1] - 2f * luma[i - w] - luma[i - w + 1] + luma[i + w - 1] + 2f * luma[i + w] + luma[i + w + 1]
            return sqrt(gx * gx + gy * gy)
        }

        when (style) {
            SketchStyle.PHOTOREALISTIC -> {
                val blur = boxBlur3x3(src, w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = src[i]
                        val b = blur[i]
                        // Clarity unsharp mask + rich filmic S-curve + warm studio key lift
                        val usmR = (Color.red(c) - Color.red(b)) * 1.15f
                        val usmG = (Color.green(c) - Color.green(b)) * 1.15f
                        val usmB = (Color.blue(c) - Color.blue(b)) * 1.15f
                        val r = sCurve(Color.red(c) + usmR) * 1.07f + 4f
                        val g = sCurve(Color.green(c) + usmG) * 1.03f + 1f
                        val bl = sCurve(Color.blue(c) + usmB) * 0.94f
                        out[i] = Color.rgb(
                            r.toInt().coerceIn(0, 255),
                            g.toInt().coerceIn(0, 255),
                            bl.toInt().coerceIn(0, 255),
                        )
                    }
                }
            }

            SketchStyle.ANIME_COMIC -> {
                val smooth = boxBlur3x3(src, w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val edge = sobel(x, y)
                        if (edge > 78f) {
                            out[i] = Color.rgb(14, 12, 22) // Bold comic ink linework
                        } else {
                            val c = smooth[i]
                            val r = quantize(Color.red(c), 48)
                            val g = quantize(Color.green(c), 48)
                            val b = quantize(Color.blue(c), 48)
                            val boost = 1.32f
                            val mean = (r + g + b) / 3f
                            out[i] = Color.rgb(
                                (mean + (r - mean) * boost).toInt().coerceIn(0, 255),
                                (mean + (g - mean) * boost).toInt().coerceIn(0, 255),
                                (mean + (b - mean) * boost).toInt().coerceIn(0, 255),
                            )
                        }
                    }
                }
            }

            SketchStyle.WATERCOLOR -> {
                val pass1 = boxBlur3x3(src, w, h)
                val blur = boxBlur3x3(pass1, w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = blur[i]
                        val wetEdge = (sobel(x, y) / 210f).coerceIn(0f, 0.38f)
                        val paperGrain = (((x * 13 + y * 29) and 15) - 7) * 0.9f
                        val paper = 1f - wetEdge
                        val r = ((Color.red(c) * 1.08f + 16f) * paper + paperGrain).toInt().coerceIn(0, 255)
                        val g = ((Color.green(c) * 1.03f + 12f) * paper + paperGrain).toInt().coerceIn(0, 255)
                        val b = ((Color.blue(c) * 0.95f + 8f) * paper + paperGrain).toInt().coerceIn(0, 255)
                        out[i] = Color.rgb(r, g, b)
                    }
                }
            }

            SketchStyle.NEON_AMOLED -> {
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val edge = (sobel(x, y) / 115f).coerceIn(0f, 1.65f)
                        val c = src[i]
                        val t = x.toFloat() / max(1, w)
                        val neonR = (Color.red(c) * 0.08f + edge * (25f + t * 230f)).toInt().coerceIn(0, 255)
                        val neonG = (Color.green(c) * 0.08f + edge * (245f - t * 155f)).toInt().coerceIn(0, 255)
                        val neonB = (Color.blue(c) * 0.12f + edge * 255f).toInt().coerceIn(0, 255)
                        out[i] = Color.rgb(neonR, neonG, neonB)
                    }
                }
            }

            SketchStyle.RENDER_3D -> {
                val smooth = boxBlur3x3(boxBlur3x3(src, w, h), w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = smooth[i]
                        val dx = if (x in 1 until w - 1) (luma[i + 1] - luma[i - 1]) else 0f
                        val dy = if (y in 1 until h - 1) (luma[i + w] - luma[i - w]) else 0f
                        val bevel = ((dx * -0.58f + dy * -0.58f) * 0.95f).coerceIn(-46f, 54f)
                        val spec = if (bevel > 18f) (bevel - 18f) * 1.8f else 0f
                        out[i] = Color.rgb(
                            (Color.red(c) * 1.02f + bevel + spec).toInt().coerceIn(0, 255),
                            (Color.green(c) * 1.01f + bevel + spec).toInt().coerceIn(0, 255),
                            (Color.blue(c) * 1.04f + bevel + spec * 1.18f).toInt().coerceIn(0, 255),
                        )
                    }
                }
            }

            SketchStyle.CYBERPUNK -> {
                for (y in 0 until h) {
                    val scan = if (y % 4 == 0) 0.86f else 1.0f
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = src[i]
                        val edge = (sobel(x, y) / 145f).coerceIn(0f, 1.15f)
                        val lum = luma[i] / 255f
                        val r = ((Color.red(c) * 0.65f + lum * 155f + edge * 225f) * scan).toInt().coerceIn(0, 255)
                        val g = ((Color.green(c) * 0.55f + (1f - lum) * 85f + edge * 245f) * scan).toInt().coerceIn(0, 255)
                        val b = ((Color.blue(c) * 0.80f + 85f + edge * 255f) * scan).toInt().coerceIn(0, 255)
                        out[i] = Color.rgb(r, g, b)
                    }
                }
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun sCurve(v: Float): Float {
        val n = (v / 255f).coerceIn(0f, 1f)
        val curved = n * n * (3f - 2f * n)
        return (n * 0.35f + curved * 0.65f) * 255f
    }

    private fun quantize(value: Int, step: Int): Int =
        ((value / step) * step + step / 2).coerceIn(0, 255)

    private fun boxBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0; var g = 0; var b = 0; var count = 0
                for (dy in -1..1) {
                    val ny = min(max(y + dy, 0), h - 1)
                    for (dx in -1..1) {
                        val nx = min(max(x + dx, 0), w - 1)
                        val c = src[ny * w + nx]
                        r += Color.red(c); g += Color.green(c); b += Color.blue(c)
                        count++
                    }
                }
                out[y * w + x] = Color.rgb(r / count, g / count, b / count)
            }
        }
        return out
    }

    private fun callByokEndpoint(
        endpoint: String,
        apiKey: String,
        composited: Bitmap,
        prompt: String,
    ): Bitmap? {
        val baos = ByteArrayOutputStream()
        composited.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val payload = JSONObject().apply {
            put("prompt", prompt)
            put("image_base64", b64)
            put("response_format", "b64_json")
        }.toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val resultB64 = when {
                json.has("image_base64") -> json.getString("image_base64")
                json.has("data") -> json.getJSONArray("data").getJSONObject(0).optString("b64_json")
                else -> ""
            }
            if (resultB64.isBlank()) return null
            val bytes = Base64.decode(resultB64, Base64.DEFAULT)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } finally {
            conn.disconnect()
        }
    }
}
