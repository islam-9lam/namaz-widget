package com.islam9lam.namazwidget

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class OfficialScheduleParsersTest {
    private val city = Cities.find("Грозный")
    private val december = YearMonth.of(2026, 12)

    private fun page(
        heading: String = "Грозный, Чеченская Республика · Декабрь 2026",
        days: List<Int> = (1..31).toList(),
        fajr: String = "6:05"
    ) = Jsoup.parse(
        """
        <div class="page-hero__sub">$heading</div>
        <table class="ptime-table">
            <thead>
                <tr><th>День</th><th>Фаджр</th><th>Рассвет</th><th>Зухр</th>
                    <th>Аср</th><th>Магриб</th><th>Иша</th></tr>
            </thead>
            <tbody>
                ${days.joinToString("") { day ->
                    "<tr><td>$day</td><td>$fajr</td><td>7:24</td><td>12:30</td>" +
                        "<td>14:23</td><td>16:27</td><td>17:56</td></tr>"
                }}
            </tbody>
        </table>
        """.trimIndent()
    )

    @Test
    fun acceptsFullScheduleForRequestedMonth() {
        val days = parseGovzalla(page(), city, december)
        assertEquals(31, days.size)
        assertEquals(PrayerDay(21, "06:05", "07:24", "12:30", "14:23", "16:27", "17:56"), days[20])
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsScheduleFromPreviousYear() {
        val january2026 = page("Грозный, Чеченская Республика · Январь 2026")
        parseGovzalla(january2026, city, YearMonth.of(2027, 1))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsOtherCityWithSameMonth() {
        parseGovzalla(page("Москва, Россия · Декабрь 2026"), city, december)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsDuplicateDayEvenWithFullRowCount() {
        parseGovzalla(page(days = (1..30).toList() + 30), city, december)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsInvalidTime() {
        parseGovzalla(page(fajr = "29:05"), city, december)
    }
}
