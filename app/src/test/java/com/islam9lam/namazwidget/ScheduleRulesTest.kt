package com.islam9lam.namazwidget

import org.junit.Assert.*
import org.junit.Test
import java.time.YearMonth

class ScheduleRulesTest {
    @Test
    fun sameNamedCityDoesNotUseOfficialScheduleFromAnotherCountry() {
        val russian = Cities.find("Москва")
        val american = City("Москва", "США", 46.73, -117.00, "America/Los_Angeles")
        val month = YearMonth.of(2027, 1)
        assertEquals("Umma.ru", Sources.sourceName(russian))
        assertEquals(ScheduleRules.CALCULATED, Sources.sourceName(american))
        assertNotEquals(ScheduleRules.key(russian, month), ScheduleRules.key(american, month))
        assertEquals("Москва-2027-01", ScheduleRules.key(russian, month))
    }

    @Test
    fun lasVegasCalculatesWholeNextMonthOffline() {
        val city = City("Лас-Вегас", "США", 36.17, -115.14, "America/Los_Angeles")
        val month = YearMonth.of(2027, 1)
        val days = CoordinatePrayerCalculator.calculate(city, month)
        assertTrue(ScheduleRules.complete(days, month))
        assertEquals(31, days.size)
        assertNotNull(days.first().asrHanafi)
        assertFalse(ScheduleRules.complete(days.dropLast(1), month))
    }
}
