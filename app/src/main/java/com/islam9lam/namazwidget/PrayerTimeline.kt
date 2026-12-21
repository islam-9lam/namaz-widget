package com.islam9lam.namazwidget

import android.content.Context
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

data class PrayerMoment(val name: String, val time: LocalDateTime, val scheduleDate: LocalDate = time.toLocalDate())
data class PrayerState(val current: PrayerMoment?, val next: PrayerMoment, val progress: Int)
data class WidgetPrayerState(val next: PrayerMoment, val current: PrayerMoment?, val label: String, val hint: String)

object PrayerTimeline {
    private val names = listOf("Фаджр", "Зухр", "Аср", "Магриб", "Иша")

    fun now(context: Context, at: LocalDateTime = cityNow(context)): PrayerState? {
        val city = Store.selectedCity(context)
        fun stored(date: LocalDate) =
            Store.loadSchedule(context, city, YearMonth.from(date)).find { it.day == date.dayOfMonth }
        val date = at.toLocalDate()
        return calculate(
            at,
            stored(date.minusDays(1)),
            stored(date),
            stored(date.plusDays(1)),
            Store.asrMethod(context) == "hanafi"
        )
    }

    fun cityNow(context: Context) =
        LocalDateTime.now(ZoneId.of(Store.selectedCity(context).timeZone))

    fun widgetState(context: Context, at: LocalDateTime = cityNow(context)): WidgetPrayerState? {
        val timeline = now(context, at) ?: return null
        val city = Store.selectedCity(context)
        val date = at.toLocalDate()
        val today = Store.loadSchedule(context, city, YearMonth.from(date)).find { it.day == date.dayOfMonth }
            ?: return null
        val moments = moments(date, today, Store.asrMethod(context) == "hanafi")
        val (fajr, dhuhr, asr, maghrib, isha) = moments.map { it.time }
        val sunrise = LocalDateTime.of(date, LocalTime.parse(today.sunrise))
        val night = overnightCurrent(at, fajr, timeline)

        val current = when {
            night != null -> night
            at >= isha -> moments[4]
            at >= maghrib -> moments[3]
            at >= asr -> moments[2]
            at >= dhuhr -> moments[1]
            at >= fajr && at < sunrise -> moments[0]
            else -> null
        }
        val label: String
        val hint: String
        when {
            night?.name == "Магриб" -> {
                label = "Время Магриба"
                hint = "Следующий обязательный намаз — Иша · ${timeline.next.time.toLocalTime()}"
            }
            night?.name == "Иша" -> {
                label = "Время Иша"
                hint = "Следующий обязательный намаз — Фаджр"
            }
            at >= fajr && at < sunrise -> {
                label = "Время Фаджра"
                hint = "Фаджр можно совершить до восхода · ${today.sunrise}"
            }
            at >= sunrise && at < sunrise.plusMinutes(20) -> {
                label = "После восхода"
                hint = "Расчётный период после восхода · до ${sunrise.plusMinutes(20).toLocalTime()}"
            }
            at >= sunrise.plusMinutes(20) && at < dhuhr.minusMinutes(10) -> {
                label = "До Зухра"
                hint = "Следующий обязательный намаз — Зухр"
            }
            at >= dhuhr.minusMinutes(10) && at < dhuhr -> {
                label = "Перед Зухром"
                hint = "Зухр начнётся в ${today.dhuhr}"
            }
            at >= dhuhr && at < asr -> {
                label = "Время Зухра"
                hint = "Следующий обязательный намаз — Аср · ${asr.toLocalTime()}"
            }
            at >= asr && at < maghrib.minusMinutes(20) -> {
                label = "Время Асра"
                hint = "Аср продолжается до захода солнца"
            }
            at >= maghrib.minusMinutes(20) && at < maghrib -> {
                label = "Поздний Аср"
                hint = "Если Аср ещё не совершён · Магриб ${today.maghrib}"
            }
            at >= maghrib && at < isha -> {
                label = "Время Магриба"
                hint = "Следующий обязательный намаз — Иша · ${today.isha}"
            }
            at >= isha -> {
                label = "Время Иша"
                hint = "Следующий обязательный намаз — Фаджр"
            }
            else -> {
                label = "До Фаджра"
                hint = "Фаджр начнётся в ${today.fajr}"
            }
        }
        return WidgetPrayerState(timeline.next, current, label, hint)
    }

    fun calculate(
        at: LocalDateTime,
        yesterday: PrayerDay?,
        today: PrayerDay?,
        tomorrow: PrayerDay?,
        hanafi: Boolean = false
    ): PrayerState? {
        today ?: return null
        val date = at.toLocalDate()
        val events = buildList {
            yesterday?.let { addAll(moments(date.minusDays(1), it, hanafi)) }
            addAll(moments(date, today, hanafi))
            tomorrow?.let { addAll(moments(date.plusDays(1), it, hanafi)) }
        }.sortedBy { it.time }
        val current = events.lastOrNull { it.time <= at }
        val next = events.firstOrNull { it.time > at } ?: return null
        val progress = if (current != null) {
            val total = Duration.between(current.time, next.time).toMinutes().coerceAtLeast(1)
            val elapsed = Duration.between(current.time, at).toMinutes().coerceIn(0, total)
            ((elapsed * 100) / total).toInt().coerceIn(0, 100)
        } else 0
        return PrayerState(current, next, progress)
    }

    // Иша из расписания дня может начаться после полуночи следующей даты.
    internal fun moments(date: LocalDate, day: PrayerDay, hanafi: Boolean): List<PrayerMoment> {
        val times = listOf(day.fajr, day.dhuhr, if (hanafi) day.asrHanafi ?: day.asr else day.asr, day.maghrib, day.isha)
            .map(LocalTime::parse)
        var prayerDate = date
        return times.mapIndexed { index, value ->
            if (index > 0 && value.isBefore(times[index - 1])) {
                prayerDate = prayerDate.plusDays(1)
            }
            PrayerMoment(names[index], LocalDateTime.of(prayerDate, value), date)
        }
    }

    internal fun overnightCurrent(
        at: LocalDateTime,
        fajr: LocalDateTime,
        timeline: PrayerState?
    ): PrayerMoment? {
        if (at >= fajr) return null
        val current = timeline?.current ?: return null
        return current.takeIf {
            (it.name == "Магриб" && timeline.next.name == "Иша") ||
                (it.name == "Иша" && it.time.toLocalDate() == at.toLocalDate())
        }
    }
}
