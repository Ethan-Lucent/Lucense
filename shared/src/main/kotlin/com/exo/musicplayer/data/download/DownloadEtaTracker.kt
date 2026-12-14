package com.exo.musicplayer.data.download

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Smooths noisy yt-dlp / multi-fragment download progress and formats ETAs cleanly.
 *
 * Raw yt-dlp callbacks with `-N 4` jump wildly between fragment estimates, emit `-1`
 * during transitions, and reset from 100% back to 0% when downloading thumbnails or
 * entering ffmpeg post-processing. This tracker:
 *  - classifies post-processing stages cleanly (and never bounces back to "Downloading…"),
 *  - keeps download percentage monotonic within a track,
 *  - blends reported ETA with an elapsed-rate estimate via EWMA smoothing,
 *  - throttles rapid UI updates to avoid recomposition storms while always emitting
 *    stage changes and completion immediately.
 */
class DownloadEtaTracker(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val minEmitIntervalMs: Long = 120L
) {
    data class Snapshot(
        val stage: String,
        val percent: Float,
        val etaSeconds: Long,
        val etaLabel: String?
    )

    private var startedAtMs: Long = clockMs()
    private var maxDownloadPercent: Float = 0f
    private var inPostProcess: Boolean = false
    private var lastStage: String = STAGE_DOWNLOADING
    private var smoothedEta: Double? = null
    private var hasEmitted: Boolean = false
    private var lastEmitAtMs: Long = 0L

    fun reset() {
        startedAtMs = clockMs()
        maxDownloadPercent = 0f
        inPostProcess = false
        lastStage = STAGE_DOWNLOADING
        smoothedEta = null
        hasEmitted = false
        lastEmitAtMs = 0L
    }

    /**
     * Processes one raw callback from the downloader and returns a new [Snapshot]
     * when the UI should update, or `null` when throttled.
     */
    fun onProgress(rawPercent: Float, rawEtaSeconds: Long, line: String): Snapshot? {
        val now = clockMs()
        val detectedPostStage = postProcessStage(line)
        if (detectedPostStage != null) {
            inPostProcess = true
            smoothedEta = null
            val changed = detectedPostStage != lastStage
            lastStage = detectedPostStage
            if (!changed && hasEmitted && now - lastEmitAtMs < minEmitIntervalMs) return null
            hasEmitted = true
            lastEmitAtMs = now
            return Snapshot(
                stage = detectedPostStage,
                percent = 100f,
                etaSeconds = 0L,
                etaLabel = null
            )
        }

        if (inPostProcess) {
            // Ignore late/stray download lines (e.g. thumbnail fetch) once post-processing started.
            return null
        }

        val clamped = rawPercent.takeIf { it.isFinite() }?.coerceIn(0f, 100f) ?: 0f
        // Once audio download approaches completion, ignore a secondary file (thumbnail) resetting to 0%.
        val pct = if (maxDownloadPercent >= 90f && clamped < 25f) {
            maxDownloadPercent
        } else {
            maxOf(maxDownloadPercent, clamped)
        }
        maxDownloadPercent = pct

        val etaSec = updateSmoothedEta(now, pct, rawEtaSeconds)
        val stageChanged = lastStage != STAGE_DOWNLOADING
        lastStage = STAGE_DOWNLOADING

        val nearDone = pct >= 99.5f
        if (!stageChanged && !nearDone && hasEmitted && now - lastEmitAtMs < minEmitIntervalMs) {
            return null
        }
        hasEmitted = true
        lastEmitAtMs = now

        val label = if (nearDone) null else formatEta(etaSec).takeIf { it.isNotEmpty() }
        return Snapshot(
            stage = STAGE_DOWNLOADING,
            percent = pct,
            etaSeconds = if (nearDone) 0L else etaSec,
            etaLabel = label
        )
    }

    private fun updateSmoothedEta(nowMs: Long, percent: Float, rawEtaSeconds: Long): Long {
        if (percent >= 99.5f) {
            smoothedEta = 0.0
            return 0L
        }
        val elapsedSec = ((nowMs - startedAtMs).coerceAtLeast(0L)) / 1000.0
        val elapsedEstimate = if (percent >= 2f && elapsedSec >= 0.8) {
            (elapsedSec * (100.0 - percent) / percent).coerceIn(0.0, MAX_ETA_SECONDS.toDouble())
        } else {
            null
        }
        val reported = rawEtaSeconds.takeIf { it in 1L..MAX_ETA_SECONDS }?.toDouble()

        val sample: Double = when {
            reported != null && elapsedEstimate != null -> reported * 0.65 + elapsedEstimate * 0.35
            reported != null -> reported
            elapsedEstimate != null -> elapsedEstimate
            else -> return smoothedEta?.roundToLong()?.coerceAtLeast(0L) ?: 0L
        }

        val prev = smoothedEta
        val next = if (prev == null || abs(sample - prev) > prev * 2.5 + 30.0) {
            sample
        } else {
            prev * (1.0 - EWMA_ALPHA) + sample * EWMA_ALPHA
        }
        smoothedEta = next
        return next.roundToLong().coerceIn(0L, MAX_ETA_SECONDS)
    }

    companion object {
        const val STAGE_DOWNLOADING = "Downloading…"
        const val STAGE_CONVERTING = "Converting…"
        const val STAGE_TAGGING = "Tagging & cover…"
        const val STAGE_TRIMMING = "Trimming non-music…"

        private const val EWMA_ALPHA = 0.28
        private const val MAX_ETA_SECONDS = 36_000L

        internal fun postProcessStage(line: String): String? = when {
            line.contains("SponsorBlock", ignoreCase = true) ||
                line.contains("ModifyChapters", ignoreCase = true) -> STAGE_TRIMMING
            line.contains("ExtractAudio", ignoreCase = true) ||
                line.contains("ffmpeg", ignoreCase = true) ||
                line.contains("Fixup", ignoreCase = true) -> STAGE_CONVERTING
            line.contains("EmbedThumbnail", ignoreCase = true) ||
                line.contains("ThumbnailsConvertor", ignoreCase = true) ||
                line.contains("Metadata", ignoreCase = true) -> STAGE_TAGGING
            else -> null
        }

        /** Human-readable remaining time ("< 5s left", "18s left", "1m 14s left", "1h 02m left"). */
        fun formatEta(seconds: Long): String {
            if (seconds <= 0L) return ""
            if (seconds < 5L) return "< 5s left"
            if (seconds < 60L) return "${seconds}s left"
            val totalMinutes = seconds / 60L
            val remSeconds = seconds % 60L
            if (totalMinutes < 60L) {
                return if (remSeconds == 0L) "${totalMinutes}m left" else "${totalMinutes}m ${remSeconds}s left"
            }
            val hours = totalMinutes / 60L
            val remMinutes = totalMinutes % 60L
            return if (remMinutes == 0L) {
                "${hours}h left"
            } else {
                "${hours}h %02dm left".format(remMinutes)
            }
        }
    }
}
