package com.islam9lam.namazwidget

import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.HighLatitudeRule
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import org.junit.Assert.*
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class CoordinatePrayerCalculatorTest {
    @Test
    fun localDateMatchesAcrossInternationalDateLine() {
        val city = City("Kiritimati", "Kiribati", 1.8721, -157.4278, "Pacific/Kiritimati")
        val days = CoordinatePrayerCalculator.calculate(city, YearMonth.of(2027, 3))
        val zone = ZoneId.of(city.timeZone)
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val parameters = CalculationMethod.MUSLIM_WORLD_LEAGUE.parameters.apply {
            madhab = Madhab.SHAFI
            highLatitudeRule = HighLatitudeRule.TWILIGHT_ANGLE
        }

        // March 1 also exercises the correction across a month boundary.
        for (day in listOf(1, 14)) {
            val requested = LocalDate.of(2027, 3, day)
            val previous = requested.minusDays(1)
            val expected = PrayerTimes(Coordinates(city.lat, city.lon),
                DateComponents(previous.year, previous.monthValue, previous.dayOfMonth), parameters)
            assertEquals(requested, expected.dhuhr.toInstant().atZone(zone).toLocalDate())
            val expectedTimes = listOf(expected.fajr, expected.sunrise, expected.dhuhr,
                expected.asr, expected.maghrib, expected.isha).map { it.toInstant().atZone(zone).format(formatter) }
            val actual = days[day - 1]
            assertEquals(expectedTimes, listOf(actual.fajr, actual.sunrise, actual.dhuhr,
                actual.asr, actual.maghrib, actual.isha))
        }
    }

    @Test
    fun lasVegasUsesLocalDaylightSavingTimeAndBothAsrMethods() {
        val city = City("Las Vegas", "United States", 36.1699, -115.1398, "America/Los_Angeles")
        val days = CoordinatePrayerCalculator.calculate(city, YearMonth.of(2027, 3))
        assertEquals((1..31).toList(), days.map { it.day })

        val before = LocalTime.parse(days[12].fajr)
        val after = LocalTime.parse(days[13].fajr)
        assertTrue(Duration.between(before, after).toMinutes() in 45L..75L)
        days.forEach { day ->
            val hanafi = LocalTime.parse(requireNotNull(day.asrHanafi))
            assertTrue(LocalTime.parse(day.fajr) < LocalTime.parse(day.sunrise))
            assertTrue(LocalTime.parse(day.asr) < hanafi)
            assertTrue(hanafi < LocalTime.parse(day.maghrib))
        }
    }

    @Test
    fun summerIshaAtHighLatitudeMayStartAfterMidnight() {
        val city = City("Oslo", "Norway", 59.9139, 10.7522, "Europe/Oslo")
        val days = CoordinatePrayerCalculator.calculate(city, YearMonth.of(2027, 6))
        assertEquals(30, days.size)
        val day = days[20]
        assertEquals("00:12", day.isha)
        assertTrue(LocalTime.parse(day.isha) < LocalTime.parse(day.maghrib))
    }

    @Test
    fun polarDayWithoutSolarEventsHasClearError() {
        val city = City("Tromso", "Norway", 69.6492, 18.9553, "Europe/Oslo")
        val error = assertThrows(IllegalStateException::class.java) {
            CoordinatePrayerCalculator.calculate(city, YearMonth.of(2027, 6))
        }
        assertTrue(error.message.orEmpty().contains("полярный день или ночь"))
        assertTrue(error.message.orEmpty().contains(city.name))
    }
}
