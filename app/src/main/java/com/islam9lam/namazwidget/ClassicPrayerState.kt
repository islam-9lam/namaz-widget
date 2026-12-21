package com.islam9lam.namazwidget

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

data class ClassicPrayerMoment(
    val name: String,
    val time: String,
    val scheduleDate: LocalDate
)

data class ClassicPrayerState(
    val city: String,
    val nextPrayer: ClassicPrayerMoment?,
    val nextDateTime: LocalDateTime?,
    val currentPrayer: ClassicPrayerMoment?,
    val currentLabel: String,
    val hint: String
)

object PrayerStateCalculator {

    fun calculate(
        context: Context,
        now: LocalDateTime = CityClock.localDateTime(context)
    ): ClassicPrayerState? {
        val city = CityClock.city(context)
        val date = now.toLocalDate()
        fun stored(day: LocalDate) = Store.loadSchedule(
            context, city, YearMonth.from(day)
        ).firstOrNull { it.day == day.dayOfMonth }

        val today = stored(date) ?: return null
        val hanafi = Store.asrMethod(context) == "hanafi"
        val timeline = PrayerTimeline.calculate(now, stored(date.minusDays(1)), today, stored(date.plusDays(1)), hanafi)
        val moments = PrayerTimeline.moments(date, today, hanafi)
        val (fajr, dhuhr, asr, maghrib, isha) = moments.map { it.time }
        val sunrise = LocalDateTime.of(date, LocalTime.parse(today.sunrise))
        val night = PrayerTimeline.overnightCurrent(now, fajr, timeline)

        fun classic(moment: PrayerMoment) =
            ClassicPrayerMoment(moment.name, moment.time.toLocalTime().toString(), moment.scheduleDate)

        val currentPrayer = when {
            night != null -> classic(night)
            now >= isha -> classic(moments[4])
            now >= maghrib -> classic(moments[3])
            now >= asr -> classic(moments[2])
            now >= dhuhr -> classic(moments[1])
            now >= fajr && now < sunrise -> classic(moments[0])
            else -> null
        }

        val label: String
        val hint: String
        when {
            night?.name == "Магриб" -> {
                label = "Время Магриба"
                hint = "Следующий обязательный намаз — Иша · ${timeline?.next?.time?.toLocalTime()}"
            }
            night?.name == "Иша" -> {
                label = "Время Иша"
                hint = "Следующий обязательный намаз — Фаджр"
            }
            now >= fajr && now < sunrise -> {
                label = "Время Фаджра"
                hint = "Фаджр можно совершить до восхода · ${today.sunrise}"
            }
            now >= sunrise && now < sunrise.plusMinutes(20) -> {
                label = "Период после восхода"
                hint = "Расчётный период после восхода · до ${sunrise.plusMinutes(20).toLocalTime()}"
            }
            now >= sunrise.plusMinutes(20) && now < dhuhr.minusMinutes(10) -> {
                label = "До Зухра"
                hint = "Следующий обязательный намаз — Зухр"
            }
            now >= dhuhr.minusMinutes(10) && now < dhuhr && date.dayOfWeek != DayOfWeek.FRIDAY -> {
                label = "Период перед Зухром"
                hint = "Зухр начнётся в ${today.dhuhr}"
            }
            now >= dhuhr && now < asr -> {
                label = "Время Зухра"
                hint = "Следующий обязательный намаз — Аср · ${asr.toLocalTime()}"
            }
            now >= asr && now < maghrib.minusMinutes(20) -> {
                label = "Время Асра"
                hint = "Аср продолжается до захода солнца"
            }
            now >= maghrib.minusMinutes(20) && now < maghrib -> {
                label = "Позднее время Асра"
                hint = "Если Аср ещё не совершён, его можно совершить сейчас · Магриб ${today.maghrib}"
            }
            now >= maghrib && now < isha -> {
                label = "Время Магриба"
                hint = "Следующий обязательный намаз — Иша · ${today.isha}"
            }
            now >= isha -> {
                label = "Время Иша"
                hint = if (timeline == null) "Расписание на завтра пока недоступно"
                       else "Следующий обязательный намаз — Фаджр"
            }
            else -> {
                label = "До Фаджра"
                hint = "Фаджр начнётся в ${today.fajr}"
            }
        }

        return ClassicPrayerState(
            city.name,
            timeline?.next?.let(::classic),
            timeline?.next?.time,
            currentPrayer,
            label,
            hint
        )
    }
}
