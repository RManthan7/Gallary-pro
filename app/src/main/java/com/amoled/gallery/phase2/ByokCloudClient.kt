package com.amoled.gallery.phase2

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed class CloudTextResult {
    data class Success(val text: String, val engineLabel: String) : CloudTextResult()
    data class Failure(val reason: String) : CloudTextResult()
}

sealed class CloudImageResult {
    data class Success(val bitmap: Bitmap, val engineLabel: String) : CloudImageResult()
    data class Failure(val reason: String) : CloudImageResult()
}

/**
 * Unified BYOK Cloud AI client supporting:
 * 1. Google AI Studio / Gemini (`generativelanguage.googleapis.com` `:generateContent`)
 *    using `x-goog-api-key` header and base64 JPEG `inline_data` payloads.
 * 2. OpenAI-compatible Vision Chat Completions (`chat/completions`) and image endpoints.
 *
 * Pure parsing helpers are exposed `internal` for JVM unit testing.
 */
object ByokCloudClient {

    fun isGeminiEndpoint(endpoint: String): Boolean {
        val ep = endpoint.trim().lowercase()
        return ep.contains("generativelanguage.googleapis.com") || ep.contains(":generatecontent")
    }

    fun isConfigured(endpoint: String, apiKey: String): Boolean {
        val ep = endpoint.trim()
        if (ep.isBlank() || !ep.startsWith("https://")) return false
        return apiKey.isNotBlank() || ep.contains("key=", ignoreCase = true)
    }

    /**
     * Normalizes Google AI Studio URLs so bare model URLs like
     * `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash`
     * automatically get `:generateContent` appended.
     */
    internal fun normalizeGeminiUrl(endpoint: String): String {
        val trimmed = endpoint.trim()
        if (trimmed.contains(":generateContent", ignoreCase = true)) return trimmed
        val qIdx = trimmed.indexOf('?')
        val base = (if (qIdx >= 0) trimmed.substring(0, qIdx) else trimmed).trimEnd('/')
        val query = if (qIdx >= 0) trimmed.substring(qIdx) else ""
        return "$base:generateContent$query"
    }

    internal fun parseErrorSummary(statusCode: Int, errorBody: String): String {
        val cleanBody = errorBody.trim()
        val parsedMsg = runCatching {
            val json = JSONObject(cleanBody)
            when {
                json.has("error") -> {
                    val err = json.opt("error")
                    if (err is JSONObject) err.optString("message").ifBlank { err.optString("status") }
                    else err?.toString().orEmpty()
                }
                json.has("message") -> json.optString("message")
                else -> ""
            }
        }.getOrDefault("")
        val detail = parsedMsg.ifBlank { cleanBody.replace(Regex("\\s+"), " ").take(140) }
        return if (detail.isNotBlank()) "HTTP $statusCode: ${detail.take(160)}" else "HTTP $statusCode error"
    }

    internal fun parseGeminiText(responseBody: String): String? = runCatching {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates") ?: return@runCatching null
        if (candidates.length() == 0) return@runCatching null
        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return@runCatching null
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val t = part.optString("text")
            if (t.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(t.trim())
            }
        }
        sb.toString().trim().takeIf { it.isNotBlank() }
    }.getOrNull()

    internal fun parseGeminiImageBase64(responseBody: String): String? = runCatching {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates") ?: return@runCatching null
        if (candidates.length() == 0) return@runCatching null
        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return@runCatching null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val inlineCamel = part.optJSONObject("inlineData")
            val inlineSnake = part.optJSONObject("inline_data")
            val data = inlineCamel?.optString("data")?.takeIf { it.isNotBlank() }
                ?: inlineSnake?.optString("data")?.takeIf { it.isNotBlank() }
            if (!data.isNullOrBlank()) return@runCatching data
        }
        null
    }.getOrNull()

    internal fun parseStructuredPrompts(rawText: String): Triple<String, String, String>? = runCatching {
        val trimmed = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return@runCatching null
        val obj = JSONObject(trimmed.substring(start, end + 1))
        val s = obj.optString("short").trim()
        val d = obj.optString("detailed").trim()
        val st = obj.optString("stylized").trim()
        if (d.isBlank() && s.isBlank()) return@runCatching null
        Triple(
            s.ifBlank { d.take(180) },
            d.ifBlank { s },
            st.ifBlank { d },
        )
    }.getOrNull()

    internal fun buildGeminiVisionPayload(
        promptText: String,
        imageBase64Jpeg: String,
        requestImageOutput: Boolean = false,
    ): String {
        val parts = JSONArray()
            .put(JSONObject().put("text", promptText))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", imageBase64Jpeg)
                )
            )
        val genConfig = JSONObject().apply {
            if (requestImageOutput) {
                put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            } else {
                put("temperature", 0.5)
                put("maxOutputTokens", 480)
            }
        }
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", genConfig)
            .toString()
    }

    fun requestVisionPrompt(
        bitmap: Bitmap,
        endpoint: String,
        apiKey: String,
        customInstruction: String,
        labels: List<Pair<String, Float>>,
        ocrText: String,
        variationSeed: Int,
    ): CloudTextResult {
        if (!isConfigured(endpoint, apiKey)) {
            return CloudTextResult.Failure("Cloud endpoint/API key not configured")
        }
        val b64 = encodeJpegBase64(bitmap, maxSide = 768, quality = 80)
        val hints = buildString {
            if (labels.isNotEmpty()) append("Detected hints: ${labels.take(6).joinToString { it.first }}. ")
            if (ocrText.isNotBlank()) append("Visible text in photo: \"${ocrText.take(140)}\". ")
        }
        val customBlock = if (customInstruction.isNotBlank()) {
            "\nUser custom instruction (MUST follow closely): ${customInstruction.trim()}\n"
        } else ""
        val variationNote = if (variationSeed > 0) "Write a fresh phrasing variation (#$variationSeed)." else ""
        val systemPrompt = buildString {
            append("Analyze this actual photo and return ONLY valid JSON with three string keys: ")
            append("\"short\" (1 concise sentence, under 28 words), ")
            append("\"detailed\" (2-4 natural sentences describing real subject, pose/action, outfit/objects, setting, lighting, mood, and colors), ")
            append("\"stylized\" (rich comma-separated image-generation prompt ready for Midjourney/Flux/Imagen). ")
            append("Do NOT include technical math stats like contrast sigma or edge density. ")
            append(hints)
            append(customBlock)
            append(variationNote)
        }

        return try {
            if (isGeminiEndpoint(endpoint)) {
                val url = normalizeGeminiUrl(endpoint)
                val payload = buildGeminiVisionPayload(systemPrompt, b64, requestImageOutput = false)
                val (code, body) = executePost(
                    url = url,
                    jsonPayload = payload,
                    headers = buildMap {
                        put("Content-Type", "application/json")
                        if (apiKey.isNotBlank() && !url.contains("key=", ignoreCase = true)) {
                            put("x-goog-api-key", apiKey.trim())
                        }
                    },
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 25_000,
                )
                if (code !in 200..299) {
                    return CloudTextResult.Failure(parseErrorSummary(code, body))
                }
                val text = parseGeminiText(body)
                    ?: return CloudTextResult.Failure("Gemini returned empty response")
                CloudTextResult.Success(text, "Gemini Vision BYOK")
            } else {
                val payload = JSONObject().apply {
                    put("model", "gpt-4o-mini")
                    put("max_tokens", 360)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put(
                                    "content",
                                    JSONArray()
                                        .put(JSONObject().put("type", "text").put("text", systemPrompt))
                                        .put(
                                            JSONObject().put("type", "image_url")
                                                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                                        )
                                )
                            }
                        )
                    )
                }.toString()
                val (code, body) = executePost(
                    url = endpoint.trim(),
                    jsonPayload = payload,
                    headers = mapOf(
                        "Content-Type" to "application/json",
                        "Authorization" to "Bearer ${apiKey.trim()}",
                    ),
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 25_000,
                )
                if (code !in 200..299) {
                    return CloudTextResult.Failure(parseErrorSummary(code, body))
                }
                val text = JSONObject(body)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: return CloudTextResult.Failure("Cloud Vision returned empty response")
                CloudTextResult.Success(text, "Cloud Vision BYOK")
            }
        } catch (e: Exception) {
            CloudTextResult.Failure(e.message?.take(140) ?: e::class.java.simpleName)
        }
    }

    fun requestImageGeneration(
        composited: Bitmap,
        endpoint: String,
        apiKey: String,
        prompt: String,
    ): CloudImageResult {
        if (!isConfigured(endpoint, apiKey)) {
            return CloudImageResult.Failure("Cloud endpoint/API key not configured")
        }
        val b64 = encodeJpegBase64(composited, maxSide = 960, quality = 84)
        return try {
            if (isGeminiEndpoint(endpoint)) {
                val url = normalizeGeminiUrl(endpoint)
                val editPrompt = "Transform this image following the sketch lines and style instructions. Return the rendered image. Style: $prompt"
                val payload = buildGeminiVisionPayload(editPrompt, b64, requestImageOutput = true)
                val (code, body) = executePost(
                    url = url,
                    jsonPayload = payload,
                    headers = buildMap {
                        put("Content-Type", "application/json")
                        if (apiKey.isNotBlank() && !url.contains("key=", ignoreCase = true)) {
                            put("x-goog-api-key", apiKey.trim())
                        }
                    },
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 55_000,
                )
                if (code !in 200..299) {
                    return CloudImageResult.Failure(parseErrorSummary(code, body))
                }
                val imgB64 = parseGeminiImageBase64(body)
                if (imgB64.isNullOrBlank()) {
                    val textHint = parseGeminiText(body)?.take(90)
                    val msg = if (!textHint.isNullOrBlank()) {
                        "No image returned (model replied with text) — use an image-output Gemini model"
                    } else {
                        "Model returned HTTP 200 with no image data"
                    }
                    return CloudImageResult.Failure(msg)
                }
                val bytes = Base64.decode(imgB64, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return CloudImageResult.Failure("Failed to decode returned image bytes")
                CloudImageResult.Success(bmp, "Gemini Image BYOK")
            } else {
                val payload = JSONObject().apply {
                    put("prompt", prompt)
                    put("image_base64", b64)
                    put("response_format", "b64_json")
                }.toString()
                val (code, body) = executePost(
                    url = endpoint.trim(),
                    jsonPayload = payload,
                    headers = mapOf(
                        "Content-Type" to "application/json",
                        "Authorization" to "Bearer ${apiKey.trim()}",
                    ),
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 55_000,
                )
                if (code !in 200..299) {
                    return CloudImageResult.Failure(parseErrorSummary(code, body))
                }
                val json = JSONObject(body)
                val resultB64 = when {
                    json.has("image_base64") -> json.optString("image_base64")
                    json.has("image") -> json.optString("image")
                    json.has("data") -> json.optJSONArray("data")?.optJSONObject(0)?.optString("b64_json").orEmpty()
                    else -> ""
                }
                if (resultB64.isBlank()) {
                    return CloudImageResult.Failure("Endpoint returned HTTP 200 with no base64 image field")
                }
                val cleanB64 = resultB64.substringAfter("base64,", resultB64)
                val bytes = Base64.decode(cleanB64, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return CloudImageResult.Failure("Failed to decode returned base64 image")
                CloudImageResult.Success(bmp, "Cloud BYOK")
            }
        } catch (e: Exception) {
            CloudImageResult.Failure(e.message?.take(140) ?: e::class.java.simpleName)
        }
    }

    private fun encodeJpegBase64(bitmap: Bitmap, maxSide: Int, quality: Int): String {
        val scaled = OnDeviceSegmenter.downscaleIfNeeded(bitmap, maxSide = maxSide)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun executePost(
        url: String,
        jsonPayload: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(jsonPayload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }
}
