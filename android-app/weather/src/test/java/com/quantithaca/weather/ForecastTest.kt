package com.quantithaca.weather

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastTest {
    @Test
    fun parsesCitySearch() {
        val json = """{"results":[{"id":2778067,"name":"Graz","latitude":47.07,"longitude":15.45,
            "admin1":"Styria","country":"Austria","timezone":"Europe/Vienna"}]}"""
        val graz = City("2778067", "Graz", "Styria, Austria", 47.07, 15.45, "Europe/Vienna")
        assertEquals(listOf(graz), parseCities(json))
        assertEquals(graz, City.fromJson(graz.toJson()))
        assertEquals(emptyList<City>(), parseCities("""{"generationtime_ms":0.1}"""))
    }

    @Test
    fun parsesForecastWithMissingValue() {
        val forecast = parseForecast(
            """{"timezone":"Europe/Vienna","hourly":{"temperature_2m":[1.5,null],"rain":[0.0,0.4,2.0],"showers":[1.5,null,2.0],"precipitation":[1.5,0.4,2.0],"snowfall":[0.1,0.0],"weathercode":[3,null]},
                "daily":{"time":["2026-12-24"],"temperature_2m_max":[8.6],"temperature_2m_min":[-2.4],"weathercode":[80],"sunshine_duration":[5400]}}""",
        )
        // 23:30 UTC on the 23rd is already 00:30 on the 24th in Vienna
        assertEquals(0, forecast.hourIndex(Instant.parse("2026-12-23T23:30:00Z")))
        assertEquals(1, forecast.daysFrom(Instant.parse("2026-12-24T22:59:00Z")).size)
        assertEquals(0, forecast.daysFrom(Instant.parse("2026-12-24T23:00:00Z")).size)
        assertEquals(24, forecast.hourIndex(Instant.parse("2026-12-24T23:00:00Z")))
        assertEquals(1.5, forecast.temperature[0], 0.0)
        assertTrue(forecast.temperature[1].isNaN())
        assertEquals(listOf(1.5, 0.4, 2.0), forecast.rain)
        assertEquals(listOf(3, -1), forecast.codes)
        assertEquals(LocalDate.of(2026, 12, 24), forecast.days.single().date)
        assertEquals(1.5, forecast.days.single().sunHours, 0.0)
        assertTrue(forecast.days.single().precipitation.isNaN())
        assertEquals("-2-9°C Slight rain showers", forecast.days.single().summary)
    }

    @Test
    fun ticksAreRoundNumbersInRange() {
        assertEquals(listOf("-2", "0", "2", "4", "6", "8"), ticks(-3.0, 8.5).map(::tickLabel))
        assertEquals(listOf("0", "0.2", "0.4", "0.6", "0.8", "1"), ticks(0.0, 1.0).map(::tickLabel))
    }
}
