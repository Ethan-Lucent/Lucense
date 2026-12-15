package com.exo.musicplayer.data

import com.exo.musicplayer.data.weather.WeatherCondition
import com.exo.musicplayer.data.weather.WeatherSnapshot
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeGreetingsTest {

    @Test
    fun christmasSeasonCoversDecemberThroughJan5() {
        assertFalse(HomeGreetings.isChristmasSeason(LocalDate.of(2026, 11, 30)))
        assertTrue(HomeGreetings.isChristmasSeason(LocalDate.of(2026, 12, 1)))
        assertTrue(HomeGreetings.isChristmasSeason(LocalDate.of(2026, 12, 25)))
        assertTrue(HomeGreetings.isChristmasSeason(LocalDate.of(2027, 1, 5)))
        assertFalse(HomeGreetings.isChristmasSeason(LocalDate.of(2027, 1, 6)))
    }

    @Test
    fun timeOfDayGreetingFormatsNameCleanly() {
        assertEquals("Up late", HomeGreetings.timeOfDayGreeting(1, ""))
        assertEquals("Good morning, Ethan", HomeGreetings.timeOfDayGreeting(9, " Ethan "))
        assertEquals("Good afternoon, Ada", HomeGreetings.timeOfDayGreeting(14, "Ada"))
        assertEquals("Good evening", HomeGreetings.timeOfDayGreeting(21, "   "))
    }

    @Test
    fun septemberIncludesFestiveJokeAndSept21EasterEgg() {
        val sept10 = HomeGreetings.homeSubtitleLine(LocalDateTime.of(2026, 9, 10, 14, 0), null)
        assertTrue(sept10.startsWith("Merry Christmas!"))
        assertTrue(sept10.contains("September"))

        val sept21 = HomeGreetings.homeSubtitleLine(LocalDateTime.of(2026, 9, 21, 21, 0), null)
        assertTrue(sept21.startsWith("Merry Christmas!"))
        assertTrue(sept21.contains("21st night of September"))
    }

    @Test
    fun decemberCombinesHolidayWithWeather() {
        val snow = WeatherSnapshot(WeatherCondition.SNOW, wmoCode = 71, temperatureC = -2.4, isDay = false, observedAt = 0L)
        val line = HomeGreetings.homeSubtitleLine(LocalDateTime.of(2026, 12, 24, 19, 15), snow)
        assertTrue(line.startsWith("Merry Christmas!"))
        assertTrue(line.contains("Snow outside"))
    }

    @Test
    fun regularDaysIncludeWeatherAndSecretHours() {
        val rain = WeatherSnapshot(WeatherCondition.RAIN, wmoCode = 61, temperatureC = 12.6, isDay = true, observedAt = 0L)
        val leet = HomeGreetings.homeSubtitleLine(LocalDateTime.of(2026, 5, 10, 13, 37), rain)
        assertTrue(leet.contains("13:37"))
        assertTrue(leet.contains("13°C"))

        val regular = HomeGreetings.homeSubtitleLine(LocalDateTime.of(2026, 5, 11, 15, 10), rain)
        assertTrue(regular.isNotBlank())
    }
}
