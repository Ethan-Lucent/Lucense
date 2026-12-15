package com.exo.musicplayer.data.recognition

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

class ShazamClientTest {

    private fun testSamples(): FloatArray = FloatArray(16_000 * 3) { i ->
        val t = i / 16_000.0
        (0.5 * sin(2.0 * PI * (440.0 + (i / 48000.0) * 660.0) * t) +
            0.3 * sin(2.0 * PI * 1320.0 * t)).toFloat()
    }

    @Test
    fun `posts 64-bit millisecond timestamps instead of truncated 32-bit ints`() = runBlocking {
        var capturedBody: String? = null
        var now = 1_797_312_981_744L
        val client = ShazamClient(
            transport = { _, body, _, _ ->
                capturedBody = body
                ShazamClient.RawResponse(
                    code = 200,
                    body = """{"track":{"title":"Clock Test","subtitle":"Test Artist"}}"""
                )
            },
            clock = { now },
            sleeper = { now += it },
            jitter = { 0L }
        )

        val result = client.recognize(testSamples())
        assertTrue(result is RecognitionResult.Found)
        val root = JSONObject(requireNotNull(capturedBody))
        assertEquals(now, root.getLong("timestamp"))
        assertTrue(root.getLong("timestamp") > Int.MAX_VALUE)
        val sig = root.getJSONObject("signature")
        assertEquals(now, sig.getLong("timestamp"))
    }

    @Test
    fun `429 Retry-After triggers wait notice, retries, and succeeds`() = runBlocking {
        var now = 1_797_312_000_000L
        val waits = mutableListOf<Long>()
        val agents = mutableListOf<String>()
        var call = 0
        val client = ShazamClient(
            transport = { _, _, ua, _ ->
                call++
                agents += ua
                if (call == 1) {
                    ShazamClient.RawResponse(code = 429, body = """{"error":"rate limit"}""", retryAfterHeader = "7")
                } else {
                    ShazamClient.RawResponse(code = 200, body = """{"track":{"title":"Found Track","subtitle":"Artist"}}""")
                }
            },
            clock = { now },
            sleeper = { ms -> now += ms },
            jitter = { 0L }
        )

        val result = client.recognize(testSamples(), bulk = true) { waits += it }
        assertTrue(result is RecognitionResult.Found, "got $result")
        assertEquals("Found Track", result.matches.single().title)
        assertEquals(listOf(7_000L), waits)
        assertEquals(2, call)
        assertTrue(agents[0] != agents[1], "Expected rotated User-Agent on retry")
    }

    @Test
    fun `repeated 429 returns rateLimited Error rather than NoMatch`() = runBlocking {
        var now = 1_797_312_000_000L
        val sleeps = mutableListOf<Long>()
        val client = ShazamClient(
            transport = { _, _, _, _ ->
                ShazamClient.RawResponse(code = 429, body = """{}""")
            },
            clock = { now },
            sleeper = { ms ->
                sleeps += ms
                now += ms
            },
            jitter = { 0L }
        )

        val result = client.recognize(testSamples(), bulk = true)
        assertTrue(result is RecognitionResult.Error, "got $result")
        assertTrue(result.rateLimited)
        assertEquals(listOf(15_000L, 30_000L), sleeps)
    }

    @Test
    fun `non-2xx HTML or JSON error returns Error instead of NoMatch`() = runBlocking {
        var now = 1_797_312_000_000L
        val client404 = ShazamClient(
            transport = { _, _, _, _ ->
                ShazamClient.RawResponse(code = 404, body = "<html>Not Found</html>")
            },
            clock = { now },
            sleeper = { now += it },
            jitter = { 0L }
        )
        val res404 = client404.recognize(testSamples())
        assertTrue(res404 is RecognitionResult.Error, "got $res404")
        assertFalse(res404.rateLimited)

        val client502 = ShazamClient(
            transport = { _, _, _, _ ->
                ShazamClient.RawResponse(code = 502, body = "<html>Bad Gateway</html>")
            },
            clock = { now },
            sleeper = { now += it },
            jitter = { 0L }
        )
        val res502 = client502.recognize(testSamples())
        assertTrue(res502 is RecognitionResult.Error, "got $res502")
    }

    @Test
    fun `bulk mode enforces at least 3200ms spacing between consecutive calls`() = runBlocking {
        var now = 1_797_312_000_000L
        val requestTimes = mutableListOf<Long>()
        val client = ShazamClient(
            transport = { _, _, _, _ ->
                requestTimes += now
                ShazamClient.RawResponse(code = 200, body = "{}")
            },
            clock = { now },
            sleeper = { ms -> now += ms },
            jitter = { 0L }
        )

        val s = testSamples()
        val first = client.recognize(s, bulk = true)
        val second = client.recognize(s, bulk = true)
        assertTrue(first is RecognitionResult.NoMatch)
        assertTrue(second is RecognitionResult.NoMatch)
        assertEquals(2, requestTimes.size)
        assertTrue(requestTimes[1] - requestTimes[0] >= 3_200L)
    }
}
