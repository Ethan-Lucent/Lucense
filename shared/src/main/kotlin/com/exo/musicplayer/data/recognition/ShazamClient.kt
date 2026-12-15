package com.exo.musicplayer.data.recognition

import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.net.Log
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Sends a [ShazamSignature] to Shazam's recognition endpoint.
 *
 * No API key and no account: the request carries only the fingerprint. This is
 * the same approach the open-source SongRec client uses, and it is worth being
 * clear that the endpoint is undocumented and unofficial — it can change or
 * start refusing requests at any time, which the UI surfaces rather than hides.
 *
 * Only frequency peaks leave the machine. The audio never does.
 */
@OptIn(ExperimentalEncodingApi::class)
class ShazamClient internal constructor(
    private val transport: ((url: String, body: String, userAgent: String, acceptLanguage: String) -> RawResponse)? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val jitter: () -> Long = { Random.nextLong(0L, 450L) }
) {
    constructor() : this(
        transport = null,
        clock = System::currentTimeMillis,
        sleeper = { delay(it) },
        jitter = { Random.nextLong(0L, 450L) }
    )

    internal data class RawResponse(
        val code: Int,
        val body: String,
        val retryAfterHeader: String? = null
    )

    private data class DeviceProfile(
        val userAgent: String,
        val lang: String,
        val region: String,
        val timezone: String,
        val lat: Int,
        val lon: Int,
        val acceptLanguage: String,
        val contentLanguage: String
    )

    private val gate = Mutex()
    private val profileIndex = AtomicInteger(0)

    private var lastAttemptAtMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var currentBulkGapMs: Long = BASE_BULK_GAP_MS
    private var consecutiveRateLimits: Int = 0
    private var consecutiveSuccesses: Int = 0

    suspend fun recognize(
        samples16k: FloatArray,
        bulk: Boolean = false,
        onWait: ((waitMs: Long) -> Unit)? = null
    ): RecognitionResult = withContext(Dispatchers.IO) {
        if (samples16k.isEmpty()) {
            return@withContext RecognitionResult.Error("No audio to identify.")
        }

        val signature = runCatching { ShazamSignature.generate(samples16k) }
            .getOrElse {
                Log.warn(TAG, "Fingerprinting failed", it)
                return@withContext RecognitionResult.Error("Could not fingerprint the audio.")
            }

        val uri = DATA_URI_PREFIX + Base64.Default.encode(signature)
        val sampleMs = (samples16k.size.toFloat() / ShazamSignature.SAMPLE_RATE * 1000).toInt()
        val maxRetries = if (bulk) BULK_MAX_RETRIES else INTERACTIVE_MAX_RETRIES

        gate.withLock {
            for (attempt in 0..maxRetries) {
                val now = clock()
                val minGapMs = if (bulk) currentBulkGapMs else INTERACTIVE_MIN_GAP_MS
                val gapReadyAt = if (lastAttemptAtMs > 0L) lastAttemptAtMs + minGapMs + jitter() else 0L
                val readyAt = maxOf(cooldownUntilMs, gapReadyAt)
                val waitMs = (readyAt - now).coerceAtLeast(0L)
                if (waitMs > 0L) {
                    if (!bulk && waitMs > MAX_INTERACTIVE_WAIT_MS) {
                        return@withContext RecognitionResult.Error(
                            RATE_LIMIT_MESSAGE,
                            rateLimited = true,
                            retryAfterMs = waitMs
                        )
                    }
                    if (waitMs > WAIT_NOTICE_THRESHOLD_MS) {
                        onWait?.invoke(waitMs)
                    }
                    sleeper(waitMs)
                }

                val profile = PROFILES[profileIndex.getAndIncrement().mod(PROFILES.size)]
                val timestamp = clock()
                val body = JSONObject().apply {
                    put("geolocation", JSONObject().apply {
                        put("altitude", 300)
                        put("latitude", profile.lat)
                        put("longitude", profile.lon)
                    })
                    put("signature", JSONObject().apply {
                        put("samplems", sampleMs)
                        put("timestamp", timestamp)
                        put("uri", uri)
                    })
                    put("timestamp", timestamp)
                    put("timezone", profile.timezone)
                }.toString()

                val url =
                    "https://amp.shazam.com/discovery/v5/${profile.lang}/${profile.region}/android/-/tag/" +
                        "${UUID.randomUUID().toString().uppercase()}/${UUID.randomUUID()}" +
                        "?sync=true&webv3=true&sampling=true&connected=" +
                        "&shazamapiversion=v3&sharehub=true&video=v3"

                val response = try {
                    post(url, body, profile)
                } catch (t: Throwable) {
                    lastAttemptAtMs = clock()
                    Log.warn(TAG, "recognize failed", t)
                    if (attempt < maxRetries) {
                        val backoff = TRANSIENT_RETRY_MS
                        if (backoff > WAIT_NOTICE_THRESHOLD_MS) onWait?.invoke(backoff)
                        sleeper(backoff)
                        continue
                    }
                    return@withContext RecognitionResult.Error(t.message ?: "Identification failed.")
                }

                lastAttemptAtMs = clock()
                val code = response.code

                when {
                    code in 200..299 -> {
                        consecutiveRateLimits = 0
                        consecutiveSuccesses++
                        if (consecutiveSuccesses >= EASE_AFTER_SUCCESSES) {
                            consecutiveSuccesses = 0
                            currentBulkGapMs = (currentBulkGapMs - EASE_STEP_MS).coerceAtLeast(BASE_BULK_GAP_MS)
                        }
                        if (response.body.isBlank()) {
                            return@withContext RecognitionResult.Error("Empty response (HTTP $code).")
                        }
                        return@withContext parse(response.body)
                    }

                    code == 429 || code == 503 || code == 403 -> {
                        consecutiveSuccesses = 0
                        consecutiveRateLimits++
                        val attemptClock = clock()
                        val computedWaitMs = if (!response.retryAfterHeader.isNullOrBlank()) {
                            Http.retryAfterMs(response.retryAfterHeader, attemptClock)
                                .coerceIn(MIN_RETRY_AFTER_MS, MAX_BACKOFF_MS)
                        } else {
                            (BASE_BACKOFF_MS * (1L shl (consecutiveRateLimits - 1).coerceAtMost(2)))
                                .coerceAtMost(MAX_BACKOFF_MS)
                        }
                        currentBulkGapMs = (currentBulkGapMs + WIDEN_STEP_MS).coerceAtMost(MAX_BULK_GAP_MS)
                        cooldownUntilMs = attemptClock + computedWaitMs

                        if (attempt < maxRetries && (bulk || computedWaitMs <= MAX_INTERACTIVE_WAIT_MS)) {
                            onWait?.invoke(computedWaitMs)
                            sleeper(computedWaitMs)
                            continue
                        }
                        return@withContext RecognitionResult.Error(
                            RATE_LIMIT_MESSAGE,
                            rateLimited = true,
                            retryAfterMs = computedWaitMs
                        )
                    }

                    code in 500..599 -> {
                        if (attempt < 1) {
                            onWait?.invoke(TRANSIENT_RETRY_MS)
                            sleeper(TRANSIENT_RETRY_MS)
                            continue
                        }
                        return@withContext RecognitionResult.Error(
                            "Shazam is temporarily unavailable (HTTP $code)."
                        )
                    }

                    else -> {
                        return@withContext RecognitionResult.Error("Shazam returned HTTP $code.")
                    }
                }
            }

            RecognitionResult.Error(RATE_LIMIT_MESSAGE, rateLimited = true)
        }
    }

    private fun post(urlString: String, body: String, profile: DeviceProfile): RawResponse {
        transport?.let { return it(urlString, body, profile.userAgent, profile.acceptLanguage) }
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Accept-Language", profile.acceptLanguage)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Content-Language", profile.contentLanguage)
            setRequestProperty("User-Agent", profile.userAgent)
            setRequestProperty("X-Shazam-Platform", "ANDROID")
            setRequestProperty("X-Shazam-AppVersion", "14.1.0")
        }
        return try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val retryAfter = connection.getHeaderField("Retry-After")
            val text = if (code in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            RawResponse(code = code, body = text, retryAfterHeader = retryAfter)
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(body: String): RecognitionResult = try {
        val root = JSONObject(body)
        val track = root.optJSONObject("track")
        if (track == null) {
            RecognitionResult.NoMatch
        } else {
            val title = track.optString("title").takeIf { it.isNotBlank() }
            if (title == null) {
                RecognitionResult.NoMatch
            } else {
                RecognitionResult.Found(listOf(track.toMatch(title)))
            }
        }
    } catch (t: Throwable) {
        RecognitionResult.Error("Could not read Shazam's response.")
    }

    private fun JSONObject.toMatch(title: String): MusicMatch {
        val artist = optString("subtitle").takeIf { it.isNotBlank() }
        val artwork = optJSONObject("images")?.let { images ->
            images.optString("coverarthq").takeIf { it.isNotBlank() }
                ?: images.optString("coverart").takeIf { it.isNotBlank() }
        }

        // Album and year live in a free-form "metadata" list inside sections.
        var album: String? = null
        var year: Int? = null
        optJSONArray("sections")?.let { sections ->
            for (i in 0 until sections.length()) {
                val metadata = sections.optJSONObject(i)?.optJSONArray("metadata") ?: continue
                for (j in 0 until metadata.length()) {
                    val entry = metadata.optJSONObject(j) ?: continue
                    when (entry.optString("title")) {
                        "Album" -> album = entry.optString("text").takeIf { it.isNotBlank() }
                        "Released" -> year = entry.optString("text").takeIf { it.isNotBlank() }
                            ?.takeLast(4)?.toIntOrNull()
                    }
                }
            }
        }

        return MusicMatch(
            title = title,
            artist = artist,
            album = album,
            artworkUrl = artwork,
            releaseYear = year,
            source = MusicMatch.Source.FINGERPRINT
        )
    }

    private companion object {
        const val TAG = "ShazamClient"
        const val DATA_URI_PREFIX = "data:audio/vnd.shazam.sig;base64,"
        const val RATE_LIMIT_MESSAGE =
            "Shazam is rate-limiting this network. Try again in a few minutes."

        const val INTERACTIVE_MIN_GAP_MS = 900L
        const val BASE_BULK_GAP_MS = 3_200L
        const val MAX_BULK_GAP_MS = 10_000L
        const val WIDEN_STEP_MS = 1_500L
        const val EASE_STEP_MS = 500L
        const val EASE_AFTER_SUCCESSES = 8

        const val BULK_MAX_RETRIES = 2
        const val INTERACTIVE_MAX_RETRIES = 1
        const val WAIT_NOTICE_THRESHOLD_MS = 2_000L
        const val MAX_INTERACTIVE_WAIT_MS = 20_000L

        const val MIN_RETRY_AFTER_MS = 5_000L
        const val BASE_BACKOFF_MS = 15_000L
        const val MAX_BACKOFF_MS = 90_000L
        const val TRANSIENT_RETRY_MS = 3_000L

        val PROFILES = listOf(
            DeviceProfile(
                userAgent = "Dalvik/2.1.0 (Linux; U; Android 13; Pixel 7 Build/TQ2A.230505.002)",
                lang = "en",
                region = "US",
                timezone = "America/New_York",
                lat = 40,
                lon = -74,
                acceptLanguage = "en-US,en;q=0.9",
                contentLanguage = "en_US"
            ),
            DeviceProfile(
                userAgent = "Dalvik/2.1.0 (Linux; U; Android 14; SM-S918B Build/UP1A.231005.007)",
                lang = "en",
                region = "GB",
                timezone = "Europe/London",
                lat = 51,
                lon = 0,
                acceptLanguage = "en-GB,en;q=0.9",
                contentLanguage = "en_GB"
            ),
            DeviceProfile(
                userAgent = "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Pro Build/AP2A.240805.005)",
                lang = "en",
                region = "US",
                timezone = "Europe/Paris",
                lat = 48,
                lon = 2,
                acceptLanguage = "en-US,en;q=0.8",
                contentLanguage = "en_US"
            ),
            DeviceProfile(
                userAgent = "Dalvik/2.1.0 (Linux; U; Android 13; OnePlus CPH2449 Build/TP1A.220905.001)",
                lang = "en",
                region = "CA",
                timezone = "America/Toronto",
                lat = 43,
                lon = -79,
                acceptLanguage = "en-CA,en;q=0.9",
                contentLanguage = "en_CA"
            ),
            DeviceProfile(
                userAgent = "Dalvik/2.1.0 (Linux; U; Android 14; SM-A546E Build/UP1A.231005.007)",
                lang = "en",
                region = "DE",
                timezone = "Europe/Berlin",
                lat = 52,
                lon = 13,
                acceptLanguage = "en-US,en;q=0.9,de;q=0.7",
                contentLanguage = "en_US"
            ),
            DeviceProfile(
                userAgent = "Dalvik/2.1.0 (Linux; U; Android 12; moto g(60) Build/S2RIS32.32-20-9-11)",
                lang = "en",
                region = "AU",
                timezone = "Australia/Sydney",
                lat = -33,
                lon = 151,
                acceptLanguage = "en-AU,en;q=0.9",
                contentLanguage = "en_AU"
            )
        )
    }
}
