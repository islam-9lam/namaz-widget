package com.islam9lam.namazwidget

import org.jsoup.nodes.Document
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

object Sources {

    data class FetchResult(
        val days: List<PrayerDay>,
        val source: String
    )

    /*
     * Только подтверждённые прямые страницы ЦДУМ.
     * Никакого автоматического угадывания URL.
     */
    private val cdumUrls = mapOf(
        "Санкт-Петербург" to
            "https://cdum.ru/time-namaz/Spb.php",

        "Астрахань" to
            "https://cdum.ru/time-namaz/astrakhan/Astrakhan.php",

        "Киров" to
            "https://cdum.ru/time-namaz/%D0%9A%D0%B8%D1%80%D0%BE%D0%B2/Kirov.php",

        "Екатеринбург" to
            "https://cdum.ru/time-namaz/ekb/Ekb2015.php",

        "Ижевск" to
            "https://cdum.ru/time-namaz/izhevsk/Izhevsk2015.php",

        "Йошкар-Ола" to
            "https://cdum.ru/time-namaz/yoshkar-ola/Yoshkar-Ola2015.php",

        "Волгоград" to
            "https://cdum.ru/time-namaz/%D0%92%D0%BE%D0%BB%D0%B3%D0%BE%D0%B3%D1%80%D0%B0%D0%B4/Volgograd.php",

        "Курган" to
            "https://cdum.ru/time-namaz/Kurgan/Kurgan.php",

        "Оренбург" to
            "https://cdum.ru/time-namaz/orenburg/Orenburg2015.php",

        "Пенза" to
            "https://cdum.ru/time-namaz/%D0%9F%D0%B5%D0%BD%D0%B7%D0%B0/Penza2015.php",

        "Пермь" to
            "https://cdum.ru/time-namaz/%D0%9F%D0%B5%D1%80%D0%BC%D1%8C/Perm.php",

        "Ростов-на-Дону" to
            "https://cdum.ru/time-namaz/Rostov-na-Dony/Rostov.php",

        "Самара" to
            "https://cdum.ru/time-namaz/samara/Samara2015.php",

        "Ульяновск" to
            "https://cdum.ru/time-namaz/Ulyanovsk/Ulyanovsk2015.php",

        "Хабаровск" to
            "https://cdum.ru/time-namaz/khabarovsk/Habarovsk2015.php",

        "Чебоксары" to
            "https://cdum.ru/time-namaz/cheboksary/Cheboksary.php",

        "Челябинск" to
            "https://cdum.ru/time-namaz/Chelyabinsk/Chelyabinsk2015.php"
    )

    /*
     * Возвращает источник, который должен использоваться
     * для конкретного города.
     *
     * Важно: это та же логика приоритетов,
     * что используется в fetch().
     */
    fun sourceName(
        cityName: String
    ): String =
        sourceName(
            Cities.find(cityName)
        )

    fun sourceName(
        city: City
    ): String {

        return when {

            city.name == "Грозный" ->
                "Govzalla"

            city.ummaSlug != null ->
                "Umma.ru"

            cdumUrls.containsKey(city.name) ->
                "ЦДУМ России"

            city.name == "Уфа" ->
                "ДУМ Республики Башкортостан"

            else -> ScheduleRules.CALCULATED
        }
    }

    fun fetch(cityName: String, ym: YearMonth): FetchResult =
        fetch(Cities.find(cityName), ym)

    fun fetch(
        city: City,
        ym: YearMonth,
        http: ScheduleHttp = ScheduleHttp(null)
    ): FetchResult {
        val source = sourceName(city)
        val days = when (source) {
            "Govzalla" -> fetchGovzalla(city, ym, http)
            "Umma.ru" -> fetchUmma(city, requireNotNull(city.ummaSlug), ym, http)
            "ЦДУМ России" -> fetchCdum(city, cdumUrls.getValue(city.name), ym, http)
            "ДУМ Республики Башкортостан" -> fetchDumRb(city, ym, http)
            else -> CoordinatePrayerCalculator.calculate(city, ym)
        }
        check(ScheduleRules.complete(days, ym)) {
            "$source: неполное или неверное расписание на $ym"
        }
        return FetchResult(days, source)
    }

    /*
     * UMMA
     */
    private class ScheduleNotPublished : IllegalStateException("Umma.ru ещё не опубликовал полный месяц")

    private data class UmmaCity(val id: Int, val nameInHeading: String)

    private val ummaCities = mapOf(
        "moscow" to UmmaCity(1, "Москве"),
        "kazan" to UmmaCity(2, "Казани"),
        "astana" to UmmaCity(7, "Астане"),
        "almaty" to UmmaCity(8, "Алматы"),
        "aktau" to UmmaCity(9, "Актау"),
        "atyrau" to UmmaCity(10, "Атырау"),
        "karaganda" to UmmaCity(11, "Караганде"),
        "shymkent" to UmmaCity(12, "Шымкенте"),
        "kostanay" to UmmaCity(13, "Костанае"),
        "uralsk" to UmmaCity(14, "Уральске")
    )

    private fun fetchUmma(
        city: City,
        slug: String,
        ym: YearMonth,
        http: ScheduleHttp
    ): List<PrayerDay> {
        val cityId = ummaCities.getValue(slug).id

        // Umma использует эти три адреса для одного и того же JSON.
        // Если API недоступно, читаем опубликованную таблицу на основном сайте.
        val hosts = listOf("umma.ru", "moscow.umma.ru", "relay.umma.ru")
        for (host in hosts) {
            try {
                return fetchUmmaApi(host, cityId, ym, http)
            } catch (e: Exception) {
                if (e is ScheduleNotPublished && ym > YearMonth.now(ZoneId.of(city.timeZone))) throw e
                // На следующем зеркале проверяем город и даты заново.
            }
        }

        val url = "https://umma.ru/raspisanie-namaza/$slug"
        val doc = http.getDocument(url, 15000)
        return parseUmma(doc, city, ym)
    }

    private fun fetchUmmaApi(host: String, cityId: Int, ym: YearMonth, http: ScheduleHttp): List<PrayerDay> {
        val body = http.get("https://$host/api/v2/content/time-schedule?id=$cityId", 10000)
        val json = JSONObject(body)
        check(json.getBoolean("success")) { "Umma.ru не вернул расписание" }
        val schedule = json.getJSONObject("data")

        return (1..ym.lengthOfMonth()).map { day ->
            val date = ym.atDay(day).toString()
            val entry = schedule.optJSONObject(date) ?: throw ScheduleNotPublished()
            check(entry.getInt("city_id") == cityId && entry.getString("date_format") == date) {
                "Umma.ru вернул неверный город или дату"
            }

            fun time(key: String): String =
                LocalTime.parse(entry.getString(key).padStart(5, '0')).toString()

            PrayerDay(
                day,
                time("fajr_at_time"),
                time("shuruck_at_time"),
                time("zuhr_at_time"),
                time("asr_at_time"),
                time("maghreb_at_time"),
                time("isha_at_time")
            )
        }
    }

    internal fun parseUmma(
        doc: Document,
        city: City,
        ym: YearMonth
    ): List<PrayerDay> {
        val cityForm = ummaCities[city.ummaSlug]?.nameInHeading ?: city.name
        val month = ym.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale("ru"))
        val period = "$month ${ym.year}"
        val headings = doc.select("h1").map { it.text().trim() }

        // Umma использует склонённое название города в заголовке
        // и публикует расписание только на текущий месяц.
        val expected = listOf(
            "Время намаза в $cityForm на $period",
            "Время намаза в ${city.name} на $period",
            "Время намаза на $period для ${city.name}"
        )
        if (headings.none { heading -> expected.any { it.equals(heading, ignoreCase = true) } }) {
            throw IllegalStateException(
                "Umma.ru не подтвердил город ${city.name} и месяц $period"
            )
        }

        val table = doc.select("table").firstOrNull {
            val header = it.select("tr").firstOrNull()?.text().orEmpty()
            listOf("Фаджр", "Зухр", "Аср", "Магриб", "Иша").all { name ->
                header.contains(name, ignoreCase = true)
            }
        } ?: throw IllegalStateException("Umma.ru не вернул таблицу намазов")

        val days = table.select("tr").mapNotNull { tr ->
            val cells = tr.select("td").map { it.text().trim() }
            val day = cells.firstOrNull()?.let {
                Regex("""^\d{1,2}\b""").find(it)?.value?.toIntOrNull()
            } ?: return@mapNotNull null
            if (day !in 1..ym.lengthOfMonth() || cells.size < 7) return@mapNotNull null

            val ts = cells.subList(1, 7).map { it.padStart(5, '0') }
            if (ts.any { runCatching { LocalTime.parse(it) }.isFailure }) {
                return@mapNotNull null
            }
            PrayerDay(day, ts[0], ts[1], ts[2], ts[3], ts[4], ts[5])
        }.sortedBy { it.day }

        if (days.map { it.day } != (1..ym.lengthOfMonth()).toList()) {
            throw IllegalStateException("Umma.ru вернул неполное расписание на $period")
        }
        return days
    }

    /* ЦДУМ публикует отдельную таблицу на каждый месяц года. */
    private fun fetchCdum(city: City, url: String, ym: YearMonth, http: ScheduleHttp): List<PrayerDay> =
        parseCdum(http.getDocument(url, 20000), city, ym)

    internal fun parseCdum(
        doc: Document,
        city: City,
        ym: YearMonth
    ): List<PrayerDay> {
        val title = doc.selectFirst("h1")?.text().orEmpty()
        require(title.equals(city.name, ignoreCase = true)) {
            "ЦДУМ вернул страницу '$title' вместо '${city.name}'"
        }

        // В меню рядом с названием города указан год опубликованного расписания.
        val yearLabel = Regex(
            """^${Regex.escape(city.name)}\s*[-–—]?\s*(\d{4})$""",
            RegexOption.IGNORE_CASE
        )
        val publishedYears = doc.select("a[href]").mapNotNull { link ->
            yearLabel.matchEntire(link.text().trim())?.groupValues?.get(1)?.toIntOrNull()
        }.toSet()
        require(publishedYears == setOf(ym.year)) {
            "ЦДУМ: расписание для ${city.name} на ${ym.year} год ещё не опубликовано"
        }

        val wantedMonth = ym.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale("ru"))
        val monthHeadings = setOf(wantedMonth, "$wantedMonth ${ym.year}")
        val schedules = doc.select("table")
            .filter { table ->
                // Внешняя таблица вёрстки содержит все 12 месяцев и не является расписанием.
                table.getElementsByTag("table").none { it !== table }
            }
            .filter { table ->
                val heading = generateSequence(table.previousElementSibling()) {
                    it.previousElementSibling()
                }.take(4).map { it.text().trim() }.firstOrNull { it.isNotEmpty() }
                heading != null && monthHeadings.any { it.equals(heading, ignoreCase = true) }
            }
            .mapNotNull { table -> parseCdumRows(table, ym) }
            .distinct()

        // На некоторых страницах один и тот же год повторяется дважды (например, Оренбург).
        // Совпадающие копии допустимы, противоречащие друг другу расписания — нет.
        return schedules.singleOrNull() ?: throw IllegalStateException(
            "ЦДУМ: не удалось подтвердить расписание ${city.name} на $wantedMonth ${ym.year}"
        )
    }

    private fun parseCdumRows(
        table: org.jsoup.nodes.Element,
        ym: YearMonth
    ): List<PrayerDay>? {
        val rows = table.select("tr")
        val header = rows.firstOrNull()?.text().orEmpty()
        val columns = listOf("Фаджр", "Восход", "Зухр", "Аср", "Магриб", "Иша")
        if (!columns.all { header.contains(it, ignoreCase = true) }) return null

        val weekdays = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
        val dayPattern = Regex("""^(\d{1,2})\s+([А-Яа-яЁё]+)\.?$""")
        val out = mutableListOf<PrayerDay>()
        for (row in rows.drop(1)) {
            val cells = row.select("td").map { it.text().trim() }
            val date = cells.firstOrNull()?.let(dayPattern::matchEntire) ?: continue
            val day = date.groupValues[1].toInt()
            if (day !in 1..ym.lengthOfMonth()) return null
            val expectedWeekday = weekdays[ym.atDay(day).dayOfWeek.value - 1]
            if (!date.groupValues[2].equals(expectedWeekday, ignoreCase = true)) return null

            val ts = Regex("""\b([0-2]?\d:[0-5]\d)\b""")
                .findAll(cells.drop(1).joinToString(" ")).map { it.value.padStart(5, '0') }.toList()
            if (ts.size != 6 || ts.any { runCatching { LocalTime.parse(it) }.isFailure }) return null
            out += PrayerDay(day, ts[0], ts[1], ts[2], ts[3], ts[4], ts[5])
        }
        val sorted = out.sortedBy { it.day }
        return sorted.takeIf { it.map { day -> day.day } == (1..ym.lengthOfMonth()).toList() }
    }

    /*
     * ДУМ Республики Башкортостан.
     *
     * Официальный API сайта dumrb.com:
     *
     * /Prayer/GetByCity
     * cityName
     * year
     * month
     *
     * Сейчас используем только для Уфы.
     */
    private fun fetchDumRb(city: City, ym: YearMonth, http: ScheduleHttp): List<PrayerDay> {
        val url = "https://api.dumrb.com/Prayer/GetByCity" +
            "?cityName=" + URLEncoder.encode(city.name, "UTF-8") +
            "&year=" + ym.year + "&month=" + ym.monthValue
        return parseDumRb(JSONObject(http.get(url, 20000)), city, ym)
    }

    private fun fetchGovzalla(city: City, ym: YearMonth, http: ScheduleHttp): List<PrayerDay> {
        val url = "https://govzalla.com/ламазан-хенаш-время-молитв?city=" +
            URLEncoder.encode(city.name, "UTF-8") + "&month=" + ym.monthValue
        return parseGovzalla(http.getDocument(url, 15000), city, ym)
    }
}
