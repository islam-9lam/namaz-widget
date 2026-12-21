package com.islam9lam.namazwidget

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.YearMonth

class CdumParserTest {

    private val city = Cities.find("Санкт-Петербург")
    private val january = YearMonth.of(2026, 1)
    private val december = YearMonth.of(2026, 12)
    private val weekdays = listOf("Пн.", "Вт.", "Ср.", "Чт.", "Пт.", "Сб.", "Вс.")

    private fun monthTable(ym: YearMonth, name: String, fajr: String): String {
        val rows = (1..ym.lengthOfMonth()).joinToString("") { day ->
            val weekday = weekdays[ym.atDay(day).dayOfWeek.value - 1]
            "<tr><td>$day $weekday</td><td>$fajr</td><td>9:58</td>" +
                "<td>12:59</td><td>14:09</td><td>15:56</td><td>18:33</td></tr>"
        }
        return """
            <p><b>$name</b></p><p>&nbsp;</p>
            <table><tr><td>Дата</td><td>Фаджр</td><td>Восход</td><td>Зухр</td>
            <td>Аср</td><td>Магриб</td><td>Иша</td></tr>$rows</table>
        """.trimIndent()
    }

    private fun page(content: String, year: Int = 2026) = Jsoup.parse(
        """
        <table><tr><td><a href="Spb.php">Санкт-Петербург $year</a></td>
        <td><h1>Санкт-Петербург</h1>$content</td></tr></table>
        """.trimIndent()
    )

    @Test
    fun decemberDoesNotReadJanuaryFromLayoutTable() {
        val doc = page(
            monthTable(january, "Январь", "7:01") +
                monthTable(december, "Декабрь", "7:12")
        )
        val days = Sources.parseCdum(doc, city, december)
        assertEquals(31, days.size)
        assertEquals("07:12", days[20].fajr)
    }

    @Test
    fun yearAndWeekdaysMustMatchPublication() {
        val doc = page(monthTable(january, "Январь", "7:01"))
        val nextJanuary = YearMonth.of(2027, 1)
        assertThrows(IllegalArgumentException::class.java) {
            Sources.parseCdum(doc, city, nextJanuary)
        }
        val staleRows = page(monthTable(january, "Январь", "7:01"), year = 2027)
        assertThrows(IllegalStateException::class.java) {
            Sources.parseCdum(staleRows, city, nextJanuary)
        }
    }

    @Test
    fun identicalRepeatedTablesAreAllowedButConflictingTablesAreRejected() {
        val same = monthTable(december, "Декабрь", "7:12")
        assertEquals(31, Sources.parseCdum(page(same + same), city, december).size)
        val different = monthTable(december, "Декабрь", "7:13")
        assertThrows(IllegalStateException::class.java) {
            Sources.parseCdum(page(same + different), city, december)
        }
    }
}
