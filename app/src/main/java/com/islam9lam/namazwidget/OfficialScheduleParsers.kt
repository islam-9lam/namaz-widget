package com.islam9lam.namazwidget

import org.json.JSONObject
import org.jsoup.nodes.Document
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

internal fun parseGovzalla(doc: Document, city: City, ym: YearMonth): List<PrayerDay> {
    val month = ym.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale("ru"))
    val period = "$month ${ym.year}"
    val matchesPeriod = doc.select(".page-hero__sub").any { heading ->
        val parts = heading.text().split("·", limit = 2)
        parts.size == 2 &&
            parts[0].substringBefore(',').trim().equals(city.name, ignoreCase = true) &&
            parts[1].trim().equals(period, ignoreCase = true)
    }
    check(matchesPeriod) { "Govzalla не подтвердил город ${city.name} и месяц $period" }

    val table = checkNotNull(doc.selectFirst("table.ptime-table")) {
        "Govzalla не вернул таблицу намазов"
    }
    val days = table.select("tr").mapNotNull { row ->
        val cells = row.select("td").map { it.text().trim() }
        if (cells.isEmpty()) return@mapNotNull null

        val day = cells.first().toIntOrNull()
        check(day != null && day in 1..ym.lengthOfMonth() && cells.size == 7) {
            "Govzalla вернул некорректную строку расписания"
        }
        val times = cells.drop(1).map { value ->
            checkNotNull(normalizePrayerTime(value)) { "Govzalla вернул неверное время, день $day" }
        }
        PrayerDay(day, times[0], times[1], times[2], times[3], times[4], times[5])
    }.sortedBy { it.day }

    check(days.map { it.day } == (1..ym.lengthOfMonth()).toList()) {
        "Govzalla вернул неполное расписание на $period"
    }
    return days
}

internal fun parseDumRb(json: JSONObject, city: City, ym: YearMonth): List<PrayerDay> {
    check(
        json.optString("cityName").trim().equals(city.name, ignoreCase = true) &&
            json.optInt("year") == ym.year &&
            json.optInt("month") == ym.monthValue &&
            json.optInt("cityId") == 1
    ) {
        "ДУМ РБ не подтвердил город ${city.name} и месяц $ym"
    }
    val rows = checkNotNull(json.optJSONArray("prayerTimes")) {
        "ДУМ РБ не вернул расписание"
    }
    check(rows.length() == ym.lengthOfMonth()) {
        "ДУМ РБ вернул неполное расписание на $ym"
    }

    val days = (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        // API обычно возвращает дни по порядку, без поля даты.
        // Если оно появилось, проверяем его, а не угадываем дату по порядку.
        val declaredDays = mutableListOf<Int>()
        for (key in listOf("day", "dayOfMonth")) {
            if (row.has(key) && !row.isNull(key)) {
                declaredDays += row.optInt(key, -1)
            }
        }
        for (key in listOf("date", "prayerDate", "dayDate")) {
            if (row.has(key) && !row.isNull(key)) {
                val date = LocalDate.parse(row.getString(key).take(10))
                check(YearMonth.from(date) == ym) { "ДУМ РБ вернул неверную дату: $date" }
                declaredDays += date.dayOfMonth
            }
        }
        val day = declaredDays.firstOrNull() ?: index + 1
        check(day in 1..ym.lengthOfMonth() && declaredDays.all { it == day }) {
            "ДУМ РБ вернул некорректный день месяца"
        }

        fun time(vararg fields: String): String =
            checkNotNull(fields.firstNotNullOfOrNull { field ->
                if (row.isNull(field)) null else normalizePrayerTime(row.optString(field))
            }) {
                "ДУМ РБ вернул неверное время ${fields.first()}, день $day"
            }

        PrayerDay(
            day,
            time("fajr", "fadjr", "fajer"),
            time("sunrise", "shuruq", "shuruk", "sunRise"),
            time("dhuhr", "duhr", "zuhr", "zuhur", "zuhra"),
            time("asr"),
            time("maghrib", "magrib", "magreb", "magribTime"),
            time("isha", "ishaA")
        )
    }.sortedBy { it.day }

    check(days.map { it.day } == (1..ym.lengthOfMonth()).toList()) {
        "ДУМ РБ вернул повторяющиеся или отсутствующие дни на $ym"
    }
    return days
}

private fun normalizePrayerTime(value: String): String? {
    val match = Regex("""(\d{1,2})[:.](\d{2})(?::(\d{2}))?""").matchEntire(value.trim())
        ?: return null
    val hour = match.groupValues[1].toInt()
    val minute = match.groupValues[2].toInt()
    val second = match.groupValues[3].toIntOrNull() ?: 0
    if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
    return hour.toString().padStart(2, '0') + ":" + minute.toString().padStart(2, '0')
}
