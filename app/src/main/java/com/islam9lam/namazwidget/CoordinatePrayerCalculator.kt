package com.islam9lam.namazwidget

import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.HighLatitudeRule
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date

object CoordinatePrayerCalculator {

    private val timeFormatter =
        DateTimeFormatter.ofPattern("HH:mm")

    fun calculate(
        city: City,
        ym: YearMonth
    ): List<PrayerDay> {

        val coordinates =
            Coordinates(
                city.lat,
                city.lon
            )

        val zone =
            ZoneId.of(city.timeZone)

        return (1..ym.lengthOfMonth()).map { day ->

            val requestedDate = ym.atDay(day)

            fun localTime(value: Date?) = Instant.ofEpochMilli(checkNotNull(value) {
                "Метод MWL не может определить время в ${city.name} на $requestedDate (полярный день или ночь)"
            }.time).atZone(zone)

            // Общий расчёт + Аср по Шафи'и.
            val shafiParameters =
                CalculationMethod
                    .MUSLIM_WORLD_LEAGUE
                    .parameters

            shafiParameters.madhab =
                Madhab.SHAFI

            shafiParameters.highLatitudeRule =
                HighLatitudeRule.TWILIGHT_ANGLE

            val initialShafi =
                PrayerTimes(
                    coordinates,
                    dateComponents(requestedDate),
                    shafiParameters
                )

            // У линии перемены дат гражданский день может отличаться от
            // дня, используемого библиотекой для вычисления положения солнца.
            // Сопоставляем их по местной дате Зухра, поскольку Иша
            // может начинаться уже после полуночи.
            val initialLocalDate = localTime(initialShafi.dhuhr).toLocalDate()
            val dateShift = ChronoUnit.DAYS.between(requestedDate, initialLocalDate)
            val calculationDate = requestedDate.minusDays(dateShift)
            val shafi = if (dateShift == 0L) initialShafi else PrayerTimes(
                coordinates,
                dateComponents(calculationDate),
                shafiParameters
            )
            check(localTime(shafi.dhuhr).toLocalDate() == requestedDate) {
                "Не удалось согласовать расчёт с местной датой $requestedDate в ${city.name}"
            }

            // Второй расчёт нужен только для времени Асра
            // по ханафитскому мазхабу.
            val hanafiParameters =
                CalculationMethod
                    .MUSLIM_WORLD_LEAGUE
                    .parameters

            hanafiParameters.madhab =
                Madhab.HANAFI

            hanafiParameters.highLatitudeRule =
                HighLatitudeRule.TWILIGHT_ANGLE

            val hanafi =
                PrayerTimes(
                    coordinates,
                    dateComponents(calculationDate),
                    hanafiParameters
                )

            fun format(value: Date?): String = localTime(value).format(timeFormatter)

            PrayerDay(
                day = day,
                fajr = format(shafi.fajr),
                sunrise = format(shafi.sunrise),
                dhuhr = format(shafi.dhuhr),

                // В координатном режиме:
                // asr = Шафи'и
                // asrHanafi = Ханафи
                asr = format(shafi.asr),

                maghrib = format(shafi.maghrib),
                isha = format(shafi.isha),

                asrHanafi = format(hanafi.asr)
            )
        }
    }

    private fun dateComponents(date: LocalDate) =
        DateComponents(date.year, date.monthValue, date.dayOfMonth)
}
