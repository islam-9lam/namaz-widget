package com.islam9lam.namazwidget

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.ZoneId

class SyncWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val context = applicationContext
        val city = CityClock.city(context)
        val now = ZonedDateTime.now(ZoneId.of(city.timeZone))
        val month = YearMonth.from(now)
        val nextMonth = month.plusMonths(1)
        val expectedSource = Sources.sourceName(city)
        val http = ScheduleHttp(context)
        var officialError: Exception? = null

        fun fetchAndSave(period: YearMonth) {
            val result = Sources.fetch(city, period, http)
            Store.saveSchedule(context, city, period, result.days, result.source)
        }

        fun cacheCalculated(period: YearMonth) {
            if (Store.loadSchedule(context, city, period).isNotEmpty()) return
            val days = CoordinatePrayerCalculator.calculate(city, period)
            Store.saveSchedule(context, city, period, days, ScheduleRules.FALLBACK)
        }

        try {
            fetchAndSave(month)
        } catch (e: Exception) {
            officialError = e
            // Сохраняем проверенный кэш. Временный расчёт используем только
            // при его отсутствии и только для координат выбранного города.
            if (expectedSource != ScheduleRules.CALCULATED) {
                runCatching { cacheCalculated(month) }
            }
        }

        // Получаем предстоящий месяц, как только источник его публикует.
        // Для вычисляемых городов оба месяца доступны без Интернета.
        val nextAlreadyOfficial = Store.loadSchedule(context, city, nextMonth).isNotEmpty() &&
            Store.scheduleSource(context, city, nextMonth) != ScheduleRules.FALLBACK
        if (!nextAlreadyOfficial) {
            if (officialError == null) {
                runCatching { fetchAndSave(nextMonth) }
            }
            if (expectedSource != ScheduleRules.CALCULATED) {
                runCatching { cacheCalculated(nextMonth) }
            }
        }

        // Во время загрузки пользователь мог выбрать другой город.
        if (CityClock.city(context) != city) return Result.success()

        val days = Store.loadSchedule(context, city, month)
        val source = Store.scheduleSource(context, city, month)
        if (days.isEmpty()) {
            Store.setSyncStatus(context, "Не удалось обновить: " +
                (officialError?.message ?: "Расписание недоступно"))
            return if (inputData.getBoolean("periodic", false)) Result.retry() else Result.failure()
        }

        val cachedUntil = if (Store.loadSchedule(context, city, nextMonth).isNotEmpty()) {
            nextMonth.atEndOfMonth()
        } else {
            month.atEndOfMonth()
        }

        val prefs = context.getSharedPreferences("namaz", 0).edit()
            .putString("source", source)
            .putString("cached_until", cachedUntil.toString())
        if (officialError == null) {
            prefs.putString("last_successful_update", now.toString())
        }
        prefs.apply()
        Store.setSyncStatus(context, if (officialError == null) {
            "Готово: ${city.name}. ${days.size} дней. Источник: $source. Офлайн до $cachedUntil"
        } else {
            "Источник временно недоступен. ${city.name}: $source. Офлайн до $cachedUntil"
        })
        Store.markSourcesRestored(context)
        PrayerWidget.refreshAll(context)
        if (Store.isAodEnabled(context)) PrayerAod.refresh(context)

        return if (officialError != null && inputData.getBoolean("periodic", false)) {
            Result.retry()
        } else Result.success()
    }
}
