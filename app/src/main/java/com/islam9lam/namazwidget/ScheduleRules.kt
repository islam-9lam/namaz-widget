package com.islam9lam.namazwidget

import java.time.LocalTime
import java.time.YearMonth

object ScheduleRules {
    const val CALCULATED = "Расчёт по координатам · MWL"
    const val FALLBACK = "Временно расчёт по координатам · MWL"

    fun key(city: City, month: YearMonth): String =
        if (city in Cities.list) "${city.name}-$month"
        else "custom|${city.country}|${city.name}|${city.lat}|${city.lon}|${city.timeZone}|$month"

    fun complete(days: List<PrayerDay>, month: YearMonth): Boolean =
        days.map { it.day } == (1..month.lengthOfMonth()).toList() &&
            days.all { day ->
                listOfNotNull(day.fajr, day.sunrise, day.dhuhr, day.asr,
                    day.maghrib, day.isha, day.asrHanafi).all {
                    runCatching { LocalTime.parse(it) }.isSuccess
                }
            }
}
