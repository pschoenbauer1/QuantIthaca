package com.quantithaca.weather

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DAYS = 7
private val CityWidth = 58.dp
private val HighColor = Color(0xFFFF8A65)
private val LowColor = Color(0xFF90CAF9)
private val WeekDay = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val DayHeading = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)

/** The week in all cities at a glance: one block per city, one column per day. */
@Composable
fun OverviewPage(
    cities: List<City>,
    forecasts: Map<City, Forecast>,
    error: String?,
    onOpen: (City) -> Unit,
    onRetry: () -> Unit,
    onTab: (Tab) -> Unit,
) {
    val today = LocalDate.now()
    val dates = List(DAYS) { today.plusDays(it.toLong()) }
    WeatherPage {
        Header(Tab.Overview, onTab)
        if (error != null) ErrorMessage(error, onRetry)
        Row {
            Spacer(Modifier.width(CityWidth))
            for (date in dates) Cell(date.format(WeekDay), Color.White, Modifier.weight(1f), FontWeight.Bold)
        }
        for (city in cities) {
            HorizontalDivider(color = Color.DarkGray)
            // Cities in other time zones may be a day ahead or behind, so match days by date
            val days = forecasts[city]?.days?.associateBy { it.date }
            CityWeek(city, dates.map { days?.get(it) }, loading = days == null && error == null, Modifier.clickable { onOpen(city) })
        }
        HorizontalDivider(color = Color.DarkGray)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
            Cell("Max °C", HighColor)
            Cell("Min °C", LowColor)
            Cell("Rain/snow mm", RainColor)
            Cell("Sun hours", DailyColor)
        }
    }
}

@Composable
private fun CityWeek(city: City, days: List<Day?>, loading: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(CityWidth), horizontalAlignment = Alignment.CenterHorizontally) {
            CityIcon(city, Modifier.size(32.dp))
            Text(city.name, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        if (loading) {
            Text("Loading…", Modifier.padding(start = 12.dp), fontSize = 13.sp)
            return@Row
        }
        for (day in days) {
            val description = day?.let {
                "${it.date.format(DayHeading)}: ${it.summary}, ${number(it.precipitation, 1)} mm, ${number(it.sunHours, 0)} hours of sun"
            }.orEmpty()
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (day == null) {
                    Cell("–", Color.Gray)
                } else {
                    Text(symbol(day.code), fontSize = 16.sp, lineHeight = 20.sp)
                    Cell("${number(day.high, 0)}°", HighColor, weight = FontWeight.Bold)
                    Cell("${number(day.low, 0)}°", LowColor)
                    Cell(number(day.precipitation, 1), if (day.precipitation >= 0.05) RainColor else Color.Gray)
                    Cell("${number(day.sunHours, 0)}h", if (day.sunHours >= 0.5) DailyColor else Color.Gray)
                }
            }
        }
    }
}

@Composable
private fun Cell(text: String, color: Color, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Normal) {
    Text(text, modifier, color, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = weight, textAlign = TextAlign.Center, maxLines = 1)
}

/** Rounded without a "-0"; a dash if missing. */
private fun number(value: Double, decimals: Int): String {
    if (!value.isFinite()) return "–"
    val text = String.format(Locale.ROOT, "%.${decimals}f", value)
    return if (text.toDouble() == 0.0) "0" else text
}
