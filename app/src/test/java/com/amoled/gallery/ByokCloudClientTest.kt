package com.amoled.gallery

import com.amoled.gallery.phase2.ByokCloudClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ByokCloudClientTest {

    @Test
    fun isGeminiEndpoint_detectsGoogleAiStudioUrls() {
        assertTrue(ByokCloudClient.isGeminiEndpoint("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"))
        assertTrue(ByokCloudClient.isGeminiEndpoint("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash"))
        assertFalse(ByokCloudClient.isGeminiEndpoint("https://api.openai.com/v1/chat/completions"))
    }

    @Test
    fun normalizeGeminiUrl_appendsGenerateContentSafely() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            ByokCloudClient.normalizeGeminiUrl("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash"),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=abc",
            ByokCloudClient.normalizeGeminiUrl("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash?key=abc"),
        )
    }

    @Test
    fun parseGeminiText_andStructuredPrompts_workWithMarkdownFences() {
        val raw = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    { "text": "thought text", "thought": true },
                    { "text": "```json\n{\"short\":\"Warm portrait\",\"detailed\":\"A warm cinematic portrait.\",\"stylized\":\"portrait, warm light --ar 4:5\"}\n```" }
                  ]
                }
              }]
            }
        """.trimIndent()
        val text = ByokCloudClient.parseGeminiText(raw)
        assertNotNull(text)
        val parsed = ByokCloudClient.parseStructuredPrompts(text!!)
        assertNotNull(parsed)
        assertEquals("Warm portrait", parsed!!.first)
        assertEquals("A warm cinematic portrait.", parsed.second)
        assertEquals("portrait, warm light --ar 4:5", parsed.third)
    }

    @Test
    fun parseGeminiImageBase64_supportsCamelAndSnakeCase() {
        val camel = """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"AAAABBBB"}}]}}]}"""
        val snake = """{"candidates":[{"content":{"parts":[{"inline_data":{"mime_type":"image/png","data":"CCCCDDDD"}}]}}]}"""
        assertEquals("AAAABBBB", ByokCloudClient.parseGeminiImageBase64(camel))
        assertEquals("CCCCDDDD", ByokCloudClient.parseGeminiImageBase64(snake))
    }

    @Test
    fun parseErrorSummary_extractsGeminiJsonErrorMessage() {
        val errJson = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""
        val summary = ByokCloudClient.parseErrorSummary(400, errJson)
        assertTrue(summary.startsWith("HTTP 400:"))
        assertTrue(summary.contains("API key not valid"))
    }

    @Test
    fun sanitizeAndConfigured_handleWhitespaceNewlinesQuotesAndSchemeCase() {
        val dirtyUrl = "  \"Https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent\n\"  "
        val dirtyKey = "  \nAIzaSyTestKey123\r\n  "
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            ByokCloudClient.sanitizeEndpoint(dirtyUrl),
        )
        assertEquals("AIzaSyTestKey123", ByokCloudClient.sanitizeApiKey(dirtyKey))
        assertTrue(ByokCloudClient.isConfigured(dirtyUrl, dirtyKey))
        assertTrue(
            ByokCloudClient.isConfigured(
                "generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash",
                dirtyKey,
            )
        )
        assertFalse(ByokCloudClient.isConfigured("https://example.com", "  \n "))
    }

    @Test
    fun formatExceptionDiagnostic_reportsDnsSslAndTimeoutDuration() {
        val dns = ByokCloudClient.formatExceptionDiagnostic(
            java.net.UnknownHostException("generativelanguage.googleapis.com"),
            elapsedMs = 1_400L,
            connectTimeoutMs = 30_000,
            readTimeoutMs = 30_000,
        )
        assertTrue(dns.contains("DNS") && dns.contains("1.4s"))

        val ssl = ByokCloudClient.formatExceptionDiagnostic(
            javax.net.ssl.SSLHandshakeException("Handshake failed"),
            elapsedMs = 800L,
            connectTimeoutMs = 30_000,
            readTimeoutMs = 30_000,
        )
        assertTrue(ssl.contains("SSL/TLS") && ssl.contains("0.8s"))

        val timeout = ByokCloudClient.formatExceptionDiagnostic(
            java.net.SocketTimeoutException("timeout"),
            elapsedMs = 30_100L,
            connectTimeoutMs = 30_000,
            readTimeoutMs = 30_000,
        )
        assertTrue(timeout.contains("30.1s") && timeout.contains("connect 30s") && timeout.contains("read 30s"))
    }

    @Test
    fun executeWith503Retry_retriesOnceAfter2SecondsOn503Only() {
        var calls = 0
        val sleeps = mutableListOf<Long>()
        val recovered = ByokCloudClient.executeWith503Retry(
            retryDelayMs = 2_000L,
            sleepFn = { sleeps.add(it) },
        ) {
            calls++
            if (calls == 1) 503 to "Service Unavailable" else 200 to "OK"
        }
        assertEquals(200, recovered.first)
        assertEquals(2, calls)
        assertEquals(listOf(2_000L), sleeps)

        var errCalls = 0
        val errSleeps = mutableListOf<Long>()
        val badKey = ByokCloudClient.executeWith503Retry(
            retryDelayMs = 2_000L,
            sleepFn = { errSleeps.add(it) },
        ) {
            errCalls++
            400 to "Bad Request"
        }
        assertEquals(400, badKey.first)
        assertEquals(1, errCalls)
        assertTrue(errSleeps.isEmpty())
    }
}
