package com.exo.musicplayer.data.download

import com.exo.musicplayer.data.youtube.PipedYouTubeBackend
import com.exo.musicplayer.data.youtube.PreviewLabel
import com.exo.musicplayer.data.youtube.PreviewState
import com.exo.musicplayer.data.youtube.YouTubeInnertube
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DownloadAndPreviewTimerTest {

    @Test
    fun formatEtaProducesHumanReadableLabels() {
        assertEquals("", DownloadEtaTracker.formatEta(0))
        assertEquals("", DownloadEtaTracker.formatEta(-5))
        assertEquals("< 5s left", DownloadEtaTracker.formatEta(1))
        assertEquals("< 5s left", DownloadEtaTracker.formatEta(4))
        assertEquals("5s left", DownloadEtaTracker.formatEta(5))
        assertEquals("42s left", DownloadEtaTracker.formatEta(42))
        assertEquals("1m left", DownloadEtaTracker.formatEta(60))
        assertEquals("3m 5s left", DownloadEtaTracker.formatEta(185))
        assertEquals("1h left", DownloadEtaTracker.formatEta(3600))
        assertEquals("1h 02m left", DownloadEtaTracker.formatEta(3720))
    }

    @Test
    fun etaTrackerSmoothsSpikesEnforcesMonotonicPercentAndHidesEtaDuringPostProcessing() {
        var nowMs = 0L
        val tracker = DownloadEtaTracker(clockMs = { nowMs }, minEmitIntervalMs = 100L)

        // Initial progress at 2s elapsed, 20% done, reported ETA 8s
        nowMs = 2_000L
        val s1 = tracker.onProgress(20f, 8L, "[download] 20.0% of 4.00MiB")
        assertNotNull(s1)
        assertEquals(DownloadEtaTracker.STAGE_DOWNLOADING, s1!!.stage)
        assertEquals(20f, s1.percent)
        assertEquals("8s left", s1.etaLabel)

        // Rapid update 30 ms later is throttled
        nowMs = 2_030L
        assertNull(tracker.onProgress(22f, 30L, "[download] 22.0%"))

        // Fragment ETA spike to 40s should be damped smoothly (not jump straight to 40s)
        nowMs = 2_500L
        val s2 = tracker.onProgress(30f, 40L, "[download] 30.0%")
        assertNotNull(s2)
        assertTrue(s2!!.etaSeconds in 8L..20L, "Smoothed ETA should damp wild spikes (got ${s2.etaSeconds}s)")

        // Missing raw ETA (-1) falls back cleanly to elapsed-rate estimate
        nowMs = 5_000L
        val s3 = tracker.onProgress(50f, -1L, "[download] 50.0%")
        assertNotNull(s3)
        assertTrue(s3!!.etaSeconds > 0L, "Elapsed fallback should keep positive ETA (got ${s3.etaSeconds}s)")

        // Near completion + secondary thumbnail download resetting to 5% must NOT drop bar back to 5%
        nowMs = 8_000L
        val s4 = tracker.onProgress(95f, 1L, "[download] 95.0%")
        assertNotNull(s4)
        assertEquals(95f, s4!!.percent)

        nowMs = 8_200L
        val thumbReset = tracker.onProgress(5f, 2L, "[download] 5.0% of 40KiB")
        assertNotNull(thumbReset)
        assertEquals(95f, thumbReset!!.percent, "Secondary thumbnail must not reset audio download progress")

        // Entering ffmpeg conversion hides ETA and never bounces back to Downloading
        nowMs = 8_250L
        val converting = tracker.onProgress(100f, 12L, "[ExtractAudio] Destination: track.mp3")
        assertNotNull(converting)
        assertEquals(DownloadEtaTracker.STAGE_CONVERTING, converting!!.stage)
        assertEquals(100f, converting.percent)
        assertNull(converting.etaLabel)

        nowMs = 8_400L
        assertNull(tracker.onProgress(10f, 5L, "[download] 10%"), "Stray download line during post-processing must be ignored")

        // Tagging stage transitions immediately
        nowMs = 8_450L
        val tagging = tracker.onProgress(100f, 0L, "[EmbedThumbnail] ffmpeg: Adding thumbnail")
        assertNotNull(tagging)
        // Line mentions both EmbedThumbnail and ffmpeg; ExtractAudio/ffmpeg classifies as Converting
        assertTrue(tagging!!.stage == DownloadEtaTracker.STAGE_CONVERTING || tagging.stage == DownloadEtaTracker.STAGE_TAGGING)
        assertNull(tagging.etaLabel)
    }

    @Test
    fun innertubePrefersDirectOpusAudioAndSkipsCipherOnlyFormats() = runBlocking {
        val json = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  { "mimeType": "video/mp4; codecs=\"avc1\"", "bitrate": 1200000, "url": "https://cdn.example/video.mp4" },
                  { "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 160000, "signatureCipher": "s=abc" },
                  { "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000, "url": "https://cdn.example/audio.m4a" },
                  { "mimeType": "audio/webm; codecs=\"opus\"", "averageBitrate": 135000, "url": "https://cdn.example/audio.webm" }
                ]
              }
            }
        """.trimIndent()
        val client = YouTubeInnertube(
            post = { _, _, _, _ -> json },
            probe = { _, _ -> true }
        )
        assertEquals("https://cdn.example/audio.webm", client.audioStreamUrl("dQw4w9WgXcQ"))
    }

    @Test
    fun innertubeRejectsUnplayableStreamWhenProbeFails() = runBlocking {
        val requestedProfiles = mutableListOf<String>()
        val json = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  { "mimeType": "audio/webm; codecs=\"opus\"", "averageBitrate": 135000, "url": "https://cdn.example/forbidden.webm" }
                ]
              }
            }
        """.trimIndent()
        val client = YouTubeInnertube(
            post = { _, body, _, _ ->
                requestedProfiles += body
                json
            },
            probe = { _, _ -> false }
        )
        assertEquals(null, client.audioStreamUrl("9i1DzYrWEwU"))
        assertEquals(1, requestedProfiles.size)
        assertTrue(requestedProfiles.single().contains("ANDROID_VR"))
    }

    @Test
    fun iosPreviewStreamSelectsMp4aAndAppendsPlayableCapFragment() = runBlocking {
        val json = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  { "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 135000, "contentLength": "1379677", "url": "https://cdn.example/opus.webm" },
                  { "mimeType": "audio/mp4; codecs=\"mp4a.40.5\"", "bitrate": 48000, "contentLength": "1081121", "url": "https://cdn.example/he-aac.m4a" },
                  { "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000, "contentLength": "2866552", "url": "https://cdn.example/aac.m4a" }
                ]
              }
            }
        """.trimIndent()
        val probedRanges = mutableListOf<Long>()
        val client = YouTubeInnertube(
            post = { _, _, _, _ -> json },
            probe = { _, _ -> false },
            probeRange = { url, endInclusive, _ ->
                probedRanges += endInclusive
                url == "https://cdn.example/aac.m4a" && endInclusive <= 524_287L
            }
        )
        assertEquals(
            "https://cdn.example/aac.m4a#lucense_cap=524288",
            client.iosPreviewStreamUrl("9i1DzYrWEwU")
        )
        assertEquals(listOf(1_048_575L, 524_287L), probedRanges)
    }

    @Test
    fun pipedSearchRacesHealthyInstancesInParallel() = runBlocking {
        val slowGate = CountDownLatch(1)
        val backend = PipedYouTubeBackend(
            instances = listOf("https://slow.invalid", "https://fast.valid"),
            fetch = { url ->
                if (url.startsWith("https://slow.invalid")) {
                    slowGate.await(1_500, TimeUnit.MILLISECONDS)
                    null
                } else {
                    """{"items":[{"type":"stream","title":"Fast Hit","url":"/watch?v=abc12345678","uploaderName":"Artist","duration":180}]}"""
                }
            }
        )
        val start = System.nanoTime()
        val hits = backend.search("test query", limit = 5)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L
        slowGate.countDown()

        assertEquals(1, hits.size)
        assertEquals("Fast Hit", hits.first().title)
        assertTrue(elapsedMs < 900L, "Parallel Piped search should not wait for slow instance (took ${elapsedMs}ms)")
    }

    @Test
    fun previewStateFormatsDurationProgressAndLoadingStatusCleanly() {
        val loading = PreviewState(
            videoId = "id1",
            loading = true,
            label = PreviewLabel("Song", "Artist")
        )
        assertEquals("Artist · loading…", loading.status)
        assertEquals(0f, loading.progress)

        val playing = PreviewState(
            videoId = "id1",
            loading = false,
            playing = true,
            secondsPlayed = 15,
            durationSeconds = 30,
            label = PreviewLabel("Song", "Artist")
        )
        assertEquals("0:15 / 0:30", playing.timeLabel)
        assertEquals("Artist · 0:15 / 0:30", playing.status)
        assertEquals(0.5f, playing.progress)
    }
}
