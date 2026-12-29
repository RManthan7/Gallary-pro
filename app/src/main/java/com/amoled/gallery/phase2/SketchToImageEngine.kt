package com.amoled.gallery.phase2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
)

/**
 * Samsung Galaxy AI style Sketch-to-Image engine:
 * 1. When the user configures optional BYOK endpoint + API key in Settings, sends the
 *    composite sketch + style + prompt over HTTPS (zero secrets required for CI builds!).
 * 2. Otherwise runs a fast, offline, multi-pass procedural stylizer directly on-device
 *    with 6 distinct styles (Photorealistic, Anime/Comic, Watercolor, Neon AMOLED, 3D, Cyberpunk).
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
    ): SketchRenderResult = withContext(Dispatchers.IO) {
        val raw = baseOverride?.copy(Bitmap.Config.ARGB_8888, true)
            ?: HeifConverter.decodeBitmap(context, baseUri)
            ?: throw IllegalStateException("Could not decode base image")
        val working = OnDeviceSegmenter.downscaleIfNeeded(raw, maxSide = 960)
        if (working !== raw) raw.recycle()

        val composited = working.copy(Bitmap.Config.ARGB_8888, true)
        drawSketchOntoBitmap(composited, sketchStrokes)
        if (working !== composited) working.recycle()

        // Optional BYOK cloud fallback (cleanly skipped when unconfigured)
        val attemptedCloud = cloudEndpoint.isNotBlank() && cloudApiKey.isNotBlank()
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
                return@withContext SketchRenderResult(cloudBitmap, "Cloud BYOK · ${style.label}", usedCloud = true)
            }
        }

        // Offline procedural on-device stylization
        val stylized = stylizeOnDevice(composited, style)
        composited.recycle()
        val label = if (attemptedCloud) {
            "On-Device fallback · ${style.label} (Cloud unavailable)"
        } else {
            "On-Device · ${style.label}"
        }
        SketchRenderResult(stylized, label, usedCloud = false)
    }

    private fun drawSketchOntoBitmap(target: Bitmap, strokes: List<EditorStroke>) {
        if (strokes.isEmpty()) return
        val canvas = Canvas(target)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        for (stroke in strokes) {
            if (stroke.points.size < 2) continue
            val path = Path().apply {
                val p0 = stroke.points.first()
                moveTo(p0.x * w, p0.y * h)
                for (i in 1 until stroke.points.size - 1) {
                    val cur = stroke.points[i]
                    val nxt = stroke.points[i + 1]
                    quadTo(cur.x * w, cur.y * h, (cur.x + nxt.x) * 0.5f * w, (cur.y + nxt.y) * 0.5f * h)
                }
                val last = stroke.points.last()
                lineTo(last.x * w, last.y * h)
            }
            paint.color = android.graphics.Color.argb(
                (stroke.alpha * 255).toInt().coerceIn(20, 255),
                (stroke.color.red * 255).toInt().coerceIn(0, 255),
                (stroke.color.green * 255).toInt().coerceIn(0, 255),
                (stroke.color.blue * 255).toInt().coerceIn(0, 255),
            )
            paint.strokeWidth = (stroke.strokeWidthFraction * w).coerceAtLeast(3f)
            canvas.drawPath(path, paint)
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
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = src[i]
                        // Rich local micro-contrast + subtle warm highlight lift
                        val edgeBoost = (sobel(x, y) / 255f).coerceIn(0f, 0.35f) * 18f
                        val l = luma[i] / 255f
                        val lift = 1.0f + (0.5f - abs(l - 0.5f)) * 0.16f
                        val r = ((Color.red(c) * lift * 1.03f) + edgeBoost).toInt().coerceIn(0, 255)
                        val g = ((Color.green(c) * lift * 1.01f) + edgeBoost * 0.8f).toInt().coerceIn(0, 255)
                        val b = ((Color.blue(c) * lift * 0.98f) + edgeBoost * 0.6f).toInt().coerceIn(0, 255)
                        out[i] = Color.argb(255, r, g, b)
                    }
                }
            }

            SketchStyle.ANIME_COMIC -> {
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val edge = sobel(x, y)
                        if (edge > 92f) {
                            out[i] = Color.rgb(16, 14, 24) // Crisp comic ink
                        } else {
                            val c = src[i]
                            val r = quantize(Color.red(c), 52)
                            val g = quantize(Color.green(c), 52)
                            val b = quantize(Color.blue(c), 52)
                            val boost = 1.15f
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
                val blur = boxBlur3x3(src, w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = blur[i]
                        val wetEdge = (sobel(x, y) / 260f).coerceIn(0f, 0.28f)
                        val paper = 1f - wetEdge
                        val r = ((Color.red(c) * 1.04f + 12f) * paper).toInt().coerceIn(0, 255)
                        val g = ((Color.green(c) * 1.01f + 9f) * paper).toInt().coerceIn(0, 255)
                        val b = ((Color.blue(c) * 0.96f + 6f) * paper).toInt().coerceIn(0, 255)
                        out[i] = Color.rgb(r, g, b)
                    }
                }
            }

            SketchStyle.NEON_AMOLED -> {
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val edge = (sobel(x, y) / 140f).coerceIn(0f, 1.4f)
                        val c = src[i]
                        val t = (x.toFloat() / max(1, w))
                        // Pure black base with glowing electric cyan -> magenta neon contours
                        val neonR = (Color.red(c) * 0.14f + edge * (40f + t * 215f)).toInt().coerceIn(0, 255)
                        val neonG = (Color.green(c) * 0.14f + edge * (240f - t * 140f)).toInt().coerceIn(0, 255)
                        val neonB = (Color.blue(c) * 0.18f + edge * 255f).toInt().coerceIn(0, 255)
                        out[i] = Color.rgb(neonR, neonG, neonB)
                    }
                }
            }

            SketchStyle.RENDER_3D -> {
                val smooth = boxBlur3x3(src, w, h)
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = smooth[i]
                        val dx = if (x in 1 until w - 1) (luma[i + 1] - luma[i - 1]) else 0f
                        val dy = if (y in 1 until h - 1) (luma[i + w] - luma[i - w]) else 0f
                        val bevel = ((dx * -0.45f + dy * -0.45f) * 0.8f).coerceIn(-36f, 44f)
                        val spec = if (bevel > 22f) (bevel - 22f) * 1.4f else 0f
                        out[i] = Color.rgb(
                            (Color.red(c) + bevel + spec).toInt().coerceIn(0, 255),
                            (Color.green(c) + bevel + spec).toInt().coerceIn(0, 255),
                            (Color.blue(c) + bevel + spec * 1.15f).toInt().coerceIn(0, 255),
                        )
                    }
                }
            }

            SketchStyle.CYBERPUNK -> {
                for (y in 0 until h) {
                    val scan = if (y % 4 == 0) 0.90f else 1.0f
                    for (x in 0 until w) {
                        val i = y * w + x
                        val c = src[i]
                        val edge = (sobel(x, y) / 180f).coerceIn(0f, 1f)
                        val lum = luma[i] / 255f
                        val r = ((Color.red(c) * 0.75f + lum * 135f + edge * 210f) * scan).toInt().coerceIn(0, 255)
                        val g = ((Color.green(c) * 0.65f + (1f - lum) * 70f + edge * 240f) * scan).toInt().coerceIn(0, 255)
                        val b = ((Color.blue(c) * 0.85f + 65f + edge * 255f) * scan).toInt().coerceIn(0, 255)
                        out[i] = Color.rgb(r, g, b)
                    }
                }
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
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
