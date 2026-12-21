package com.islam9lam.namazwidget

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class UmmaScheduleTest {
    private val city = Cities.find("Москва")
    private val december = YearMonth.of(2026, 12)

    private fun page(heading: String, lastDay: Int = 31) = Jsoup.parse(
        """
        <h1>$heading</h1>
        <table>
          <tr><th>Число</th><th>Фаджр</th><th>Шурук</th><th>Зухр</th>
              <th>Аср</th><th>Магриб</th><th>Иша</th><th>Хиджра</th></tr>
          ${(1..lastDay).joinToString("") { day ->
              "<tr><td>$day Пн</td><td>6:36</td><td>8:53</td><td>12:33</td>" +
                  "<td>13:45</td><td>16:03</td><td>17:57</td><td>12</td></tr>"
          }}
        </table>
        """.trimIndent()
    )

    @Test
    fun acceptsInflectedCityAndCompleteDecember() {
        val days = Sources.parseUmma(page("Время намаза в Москве на декабрь 2026"), city, december)
        assertEquals(31, days.size)
        assertEquals(PrayerDay(21, "06:36", "08:53", "12:33", "13:45", "16:03", "17:57"), days[20])
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsAnotherCity() {
        Sources.parseUmma(page("Время намаза в Казани на декабрь 2026"), city, december)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsSameLengthButWrongMonth() {
        Sources.parseUmma(page("Время намаза в Москве на январь 2027"), city, december)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsIncompleteMonth() {
        Sources.parseUmma(page("Время намаза в Москве на декабрь 2026", 30), city, december)
    }
}
