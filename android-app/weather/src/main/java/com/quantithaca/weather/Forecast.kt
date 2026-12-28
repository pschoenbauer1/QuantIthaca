package com.quantithaca.weather

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

// Kotlin port of weather/forecast.py: Open-Meteo, free, no API key.
private const val FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
private const val TIMEOUT_MS = 10_000

/** Hourly lists hold 24 local-time values per entry in [days]; missing values are NaN. */
data class Forecast(
    val zone: ZoneId,
    val temperature: List<Double>,
    /** Rain including showers, in mm. */
    val rain: List<Double>,
    val snowfall: List<Double>,
    val codes: List<Int>,
    val days: List<Day>,
) {
    /** Index into the hourly lists for the given moment; may lie outside them if the forecast is old. */
    fun hourIndex(now: Instant): Int {
        val local = now.atZone(zone)
        return ChronoUnit.DAYS.between(days.first().date, local.toLocalDate()).toInt() * 24 + local.hour
    }

    fun daysFrom(now: Instant): List<Day> = days.filter { it.date >= now.atZone(zone).toLocalDate() }
}

data class Day(
    val date: LocalDate,
    val low: Double,
    val high: Double,
    val code: Int,
    /** Rain and melted snow in mm; NaN if missing. */
    val precipitation: Double,
    /** Hours of sunshine; NaN if missing. */
    val sunHours: Double,
) {
    val summary: String
        get() = String.format(Locale.ROOT, "%.0f-%.0f°C %s", low, high, describe(code))
}

/**
 * Returns Open-Meteo's reply, for [parseForecast]: yesterday, then [totalDays] from today on.
 * Blocking network call: run it off the main thread.
 */
fun fetchForecast(city: City, totalDays: Int = 7): String = httpGet(
    "$FORECAST_URL?latitude=${city.latitude}&longitude=${city.longitude}" +
        "&hourly=temperature_2m,weathercode,rain,showers,snowfall,precipitation" +
        "&daily=temperature_2m_max,temperature_2m_min,weathercode,precipitation_sum,sunshine_duration" +
        "&past_days=1&forecast_days=$totalDays&timezone=auto",
)

fun parseForecast(json: String): Forecast {
    val root = JSONObject(json)
    val hourly = root.getJSONObject("hourly")
    val daily = root.getJSONObject("daily")
    val dates = daily.getJSONArray("time")
    val lows = daily.getJSONArray("temperature_2m_min").doubles()
    val highs = daily.getJSONArray("temperature_2m_max").doubles()
    val codes = daily.getJSONArray("weathercode")
    // Forecasts stored by earlier versions of the app lack these four
    val showers = hourly.optJSONArray("showers") ?: JSONArray()
    val total = hourly.optJSONArray("precipitation") ?: JSONArray()
    val precipitation = daily.optJSONArray("precipitation_sum") ?: JSONArray()
    val sunSeconds = daily.optJSONArray("sunshine_duration") ?: JSONArray()
    return Forecast(
        zone = ZoneId.of(root.getString("timezone")),
        temperature = hourly.getJSONArray("temperature_2m").doubles(),
        // Some weather models count showers as rain too; the total keeps those from being counted twice
        rain = hourly.getJSONArray("rain").doubles().mapIndexed { i, rain ->
            (rain + showers.optDouble(i, 0.0)).coerceAtMost(total.optDouble(i, Double.MAX_VALUE).coerceAtLeast(rain))
        },
        snowfall = hourly.getJSONArray("snowfall").doubles(),
        codes = hourly.getJSONArray("weathercode").let { codes -> List(codes.length()) { codes.optInt(it, -1) } },
        days = List(dates.length()) {
            Day(
                LocalDate.parse(dates.getString(it)),
                lows[it],
                highs[it],
                codes.optInt(it, -1),
                precipitation.optDouble(it),
                sunSeconds.optDouble(it) / 3600,
            )
        },
    )
}

private fun JSONArray.doubles(): List<Double> = List(length()) { optDouble(it) }

internal fun httpGet(url: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = TIMEOUT_MS
    connection.readTimeout = TIMEOUT_MS
    try {
        if (connection.responseCode != 200) {
            throw IOException("Weather service returned HTTP ${connection.responseCode}")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

// WMO weather interpretation codes: https://open-meteo.com/en/docs
fun describe(code: Int): String = when (code) {
    0 -> "Clear sky"
    1 -> "Mainly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45 -> "Fog"
    48 -> "Depositing rime fog"
    51 -> "Light drizzle"
    53 -> "Moderate drizzle"
    55 -> "Dense drizzle"
    56 -> "Light freezing drizzle"
    57 -> "Dense freezing drizzle"
    61 -> "Slight rain"
    63 -> "Moderate rain"
    65 -> "Heavy rain"
    66 -> "Light freezing rain"
    67 -> "Heavy freezing rain"
    71 -> "Slight snow"
    73 -> "Moderate snow"
    75 -> "Heavy snow"
    77 -> "Snow grains"
    80 -> "Slight rain showers"
    81 -> "Moderate rain showers"
    82 -> "Violent rain showers"
    85 -> "Slight snow showers"
    86 -> "Heavy snow showers"
    95 -> "Thunderstorm"
    96 -> "Thunderstorm with slight hail"
    99 -> "Thunderstorm with heavy hail"
    else -> "Unknown"
}

fun symbol(code: Int): String = when (code) {
    0 -> "☀️"
    1 -> "🌤️"
    2 -> "⛅"
    3 -> "☁️"
    45, 48 -> "🌫️"
    51, 53, 55, 56, 57, 80 -> "🌦️"
    61, 63, 65, 66, 67, 81 -> "🌧️"
    71, 73, 75, 77, 85, 86 -> "🌨️"
    82, 95, 96, 99 -> "⛈️"
    else -> "❓"
}
