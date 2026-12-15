package com.exo.musicplayer.data

import com.exo.musicplayer.data.weather.WeatherCondition
import com.exo.musicplayer.data.weather.WeatherSnapshot
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import kotlin.math.roundToInt

/**
 * Shared greeting, seasonal calendar, and contextual weather/time commentary used on Home
 * across both desktop and Android.
 */
object HomeGreetings {

    private val SECRET_FUN_LINES = listOf(
        "Remember: 320 kbps is a habit, FLAC is a lifestyle.",
        "It's dangerous to go alone — take a good queue.",
        "No skips allowed on a certified comfort track.",
        "Press F to pay respects to your sleep schedule.",
        "Somewhere a vinyl record is spinning at 33\u2153 RPM.",
        "Stay hydrated — even audiophiles need water.",
        "One more song before bed (we both know that's a lie)."
    )

    /** True from December 1 through January 5, when the optional seasonal Christmas theme activates. */
    fun isChristmasSeason(date: LocalDate = LocalDate.now()): Boolean =
        date.month == Month.DECEMBER || (date.month == Month.JANUARY && date.dayOfMonth <= 5)

    /** Time-of-day personalised greeting shown on the Home header and Settings profile preview. */
    fun timeOfDayGreeting(hour: Int, name: String): String {
        val base = when (hour) {
            in 0..4 -> "Up late"
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
        val clean = name.trim()
        return if (clean.isEmpty()) base else "$base, $clean"
    }

    /**
     * Generates a contextual Home subtitle combining weather + time of day,
     * playful Easter eggs, a September "Merry Christmas!" joke, and December holiday lines.
     */
    fun homeSubtitleLine(now: LocalDateTime = LocalDateTime.now(), weather: WeatherSnapshot? = null): String {
        val tempSuffix = weather?.takeUnless { it.temperatureC.isNaN() }
            ?.let { " \u00B7 ${it.temperatureC.roundToInt()}\u00B0C ${it.condition.label.lowercase()}" }
            .orEmpty()

        if (now.month == Month.SEPTEMBER) {
            return if (now.dayOfMonth == 21) {
                "Merry Christmas! (Also: do you remember the 21st night of September?)$tempSuffix"
            } else {
                "Merry Christmas! (Yes, it's September — never too early for festive queues.)$tempSuffix"
            }
        }

        if (isChristmasSeason(now.toLocalDate())) {
            val weatherTag = when (weather?.condition) {
                WeatherCondition.SNOW -> "Snow outside, warm mix inside."
                WeatherCondition.RAIN -> "Rain on the glass, holiday warmth inside."
                WeatherCondition.THUNDERSTORM -> "Storm outside, cozy speakers inside."
                WeatherCondition.FOG -> "Frosty mist out there — keep the queue golden."
                WeatherCondition.CLEAR -> "Crisp winter skies$tempSuffix."
                WeatherCondition.CLOUDY, null -> "Cozy season is officially on$tempSuffix."
            }
            return "Merry Christmas! $weatherTag"
        }

        val hour = now.hour
        val minute = now.minute
        when {
            hour == 13 && minute == 37 -> return "13:37 — peak audio engineering hour$tempSuffix."
            hour == 3 -> return "3 AM club — the queue knows no bedtime$tempSuffix."
            hour == 4 && minute == 20 -> return "4:20 — low-pass filters and high-shelf vibes$tempSuffix."
            hour == 0 && minute == 0 -> return "Midnight reset — fresh queue energy$tempSuffix."
            (now.dayOfYear + hour) % 5 == 0 -> {
                val pick = SECRET_FUN_LINES[(now.dayOfYear * 7 + hour) % SECRET_FUN_LINES.size]
                return "$pick$tempSuffix"
            }
        }

        val partOfDay = when (hour) {
            in 0..4 -> "late night"
            in 5..11 -> "morning"
            in 12..17 -> "afternoon"
            else -> "evening"
        }

        if (weather == null) {
            return when (hour) {
                in 0..4 -> "Quiet hours — queue up something easy."
                in 5..11 -> "Fresh $partOfDay — press play to warm up the room."
                in 12..17 -> "Midday momentum — keep the rhythm moving."
                else -> "Winding down the evening with your own soundtrack."
            }
        }

        val temp = if (weather.temperatureC.isNaN()) "" else " \u00B7 ${weather.temperatureC.roundToInt()}\u00B0C"
        return when (weather.condition) {
            WeatherCondition.CLEAR -> when (hour) {
                in 0..4 -> "Clear late night$temp — stargazing frequencies."
                in 5..11 -> "Bright clear $partOfDay$temp — clean air for loud tracks."
                in 12..17 -> "Sunny $partOfDay$temp — windows-down energy."
                else -> "Clear $partOfDay$temp — crisp skies, smooth playback."
            }
            WeatherCondition.CLOUDY -> when (hour) {
                in 0..4 -> "Overcast midnight$temp — soft edges and deep bass."
                in 5..11 -> "Cloudy $partOfDay$temp — coffee and a steady beat."
                in 12..17 -> "Overcast $partOfDay$temp — mellow skies for a focus session."
                else -> "Cloudy $partOfDay$temp — unhurried listening."
            }
            WeatherCondition.RAIN -> when (hour) {
                in 0..4 -> "Late-night rain$temp — unbeatable headphones weather."
                in 5..11 -> "Rainy $partOfDay$temp — stay dry, keep the volume warm."
                in 12..17 -> "Rainy $partOfDay$temp — built-in ambience."
                else -> "Rainy $partOfDay$temp — rain outside, lossless warmth inside."
            }
            WeatherCondition.THUNDERSTORM -> "Stormy $partOfDay$temp — thunder outside, heavier drums inside."
            WeatherCondition.SNOW -> "Snowy $partOfDay$temp — cold air, warm acoustic glow."
            WeatherCondition.FOG -> "Misty $partOfDay$temp — hazy atmosphere suits an atmospheric queue."
        }
    }
}
