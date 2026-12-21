package com.islam9lam.namazwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ScheduleHttpTest {
    @Test
    fun allCurrentProvidersAllowed() {
        listOf(
            "https://umma.ru/api/v2/content/time-schedule?id=1",
            "https://moscow.umma.ru/api/v2/content/time-schedule?id=1",
            "https://relay.umma.ru/api/v2/content/time-schedule?id=1",
            "https://umma.ru/raspisanie-namaza/moscow",
            "https://cdum.ru/time-namaz/%D0%9A%D0%B8%D1%80%D0%BE%D0%B2/Kirov.php",
            "https://govzalla.com/ламазан-хенаш-время-молитв?city=Грозный",
            "https://api.dumrb.com/Prayer/GetByCity?cityName=Уфа"
        ).forEach { url ->
            assertEquals(url, ScheduleHttp.validateScheduleUrl(url).toString())
        }
    }

    @Test
    fun directTransportCannotBeUsedForOtherRequests() {
        listOf(
            "https://geocoding-api.open-meteo.com/v1/search?name=Moscow",
            "https://umma.ru/profile",
            "https://umma.ru.evil.example/api/v2/content/time-schedule?id=1",
            "https://evil.example@umma.ru/api/v2/content/time-schedule?id=1",
            "https://umma.ru:80/api/v2/content/time-schedule?id=1",
            "http://umma.ru/api/v2/content/time-schedule?id=1",
            "https://cdum.ru/time-namaz/%2e%2e/profile"
        ).forEach { url ->
            assertThrows(IOException::class.java) { ScheduleHttp.validateScheduleUrl(url) }
        }
    }

    @Test
    fun onlyOfficialSameProviderRedirectsAllowed() {
        val original = ScheduleHttp.validateScheduleUrl("https://umma.ru/raspisanie-namaza/moscow")
        assertEquals("moscow.umma.ru", ScheduleHttp.validateScheduleUrl(
            "https://moscow.umma.ru/api/v2/content/time-schedule?id=1", original
        ).host)
        assertEquals("/raspisanie-namaza/astana", ScheduleHttp.validateScheduleUrl(
            "/raspisanie-namaza/astana", original
        ).path)
        listOf(
            "https://cdum.ru/time-namaz/Spb.php",
            "https://unrelated.example/raspisanie-namaza/moscow",
            "https://umma.ru/profile",
            "http://umma.ru/raspisanie-namaza/moscow"
        ).forEach { redirect ->
            assertThrows(IOException::class.java) { ScheduleHttp.validateScheduleUrl(redirect, original) }
        }
    }
}
