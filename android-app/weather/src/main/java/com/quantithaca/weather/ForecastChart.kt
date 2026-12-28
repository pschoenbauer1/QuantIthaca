package com.quantithaca.weather

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

val RainColor = Color(0xFF4FC3F7)
val SnowColor = Color(0xFFECEFF1)
val HourlyColor = Color.Red
val DailyColor = Color(0xFFFFCA28)
private val NowColor = Color(0xFF69F0AE)

private val DayFormat = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)

private class Marker(val hour: Int, val temperature: Double, val code: Int)

private class HourLabel(val hour: Int, val text: String)

/** The forecast from today on, with one marker per day at the middle of its temperature range. */
@Composable
fun WeekChart(forecast: Forecast, modifier: Modifier = Modifier, now: Instant = Instant.now()) {
    val days = forecast.daysFrom(now)
    val start = (forecast.days.size - days.size) * 24
    WeatherChart(
        hours = days.size * 24,
        temperature = forecast.temperature.drop(start),
        rain = forecast.rain.drop(start),
        snowfall = forecast.snowfall.drop(start),
        markers = days.mapIndexed { i, day -> Marker(i * 24 + 12, (day.low + day.high) / 2, day.code) },
        labels = days.mapIndexed { i, day -> HourLabel(i * 24 + 12, day.date.format(DayFormat)) },
        dividers = (1 until days.size).map { it * 24 },
        description = days.joinToString { "${it.date.format(DayFormat)}: ${it.summary}" },
        now = hoursSinceStart(forecast, now) - start,
        modifier = modifier,
    )
}

private const val HOURS_BEFORE = 6
private const val HOURS_AFTER = 24

/** The last 6 and the next 24 hours, with a weather symbol every three hours and a line at midnight. */
@Composable
fun DayChart(forecast: Forecast, modifier: Modifier = Modifier, now: Instant = Instant.now()) {
    val start = forecast.hourIndex(now) - HOURS_BEFORE
    val hours = HOURS_BEFORE + HOURS_AFTER + 1 // the current hour has partly passed, so one more to show 24 full ones
    // Hours outside the forecast, if it is old, stay empty
    fun window(values: List<Double>, count: Int) = List(count) { values.getOrElse(start + it) { Double.NaN } }
    fun clock(hour: Int) = (start + hour).mod(24)

    val temperature = window(forecast.temperature, hours + 1) // up to the end of the last hour
    val ticks = (0..hours).filter { clock(it) % 3 == 0 }
    val markers = ticks.filter { it < hours && start + it in forecast.codes.indices }
        .map { Marker(it, temperature[it], forecast.codes[start + it]) }
    WeatherChart(
        hours = hours,
        temperature = temperature,
        rain = window(forecast.rain, hours),
        snowfall = window(forecast.snowfall, hours),
        markers = markers,
        labels = ticks.map { HourLabel(it, String.format(Locale.ROOT, "%02d", clock(it))) },
        dividers = ticks.filter { clock(it) == 0 && it in 1 until hours },
        description = markers.joinToString { "${clock(it.hour)}:00: ${tickLabel(it.temperature)}°C ${describe(it.code)}" },
        now = hoursSinceStart(forecast, now) - start,
        modifier = modifier,
    )
}

private fun hoursSinceStart(forecast: Forecast, now: Instant): Float =
    forecast.hourIndex(now) + now.atZone(forecast.zone).minute / 60f

/** Temperature on the left axis; rain (mm) and snowfall (cm) bars on the right axis. */
@Composable
private fun WeatherChart(
    hours: Int,
    temperature: List<Double>,
    rain: List<Double>,
    snowfall: List<Double>,
    markers: List<Marker>,
    labels: List<HourLabel>,
    dividers: List<Int>,
    description: String,
    now: Float,
    modifier: Modifier,
) {
    val measurer = rememberTextMeasurer()
    val label = TextStyle(color = Color.White, fontSize = 11.sp)
    val emoji = TextStyle(fontSize = 20.sp)

    Canvas(modifier.semantics { contentDescription = description }) {
        val temperatures = (temperature + markers.map { it.temperature }).filter { it.isFinite() }
        if (hours == 0 || temperatures.isEmpty()) return@Canvas

        val low = temperatures.min()
        val high = temperatures.max()
        val span = (high - low).coerceAtLeast(4.0)
        val tempMin = low - span * 0.08
        val tempMax = high + span * 0.08
        val wettest = (rain + snowfall).filter { it.isFinite() }.maxOrNull() ?: 0.0
        val precipMax = (wettest * 1.05).coerceAtLeast(1.0)

        val left = 34.dp.toPx()
        val right = size.width - 34.dp.toPx()
        // Above the plot: a row for the axis titles and "Now", then a row of weather symbols
        val symbolTop = 16.dp.toPx()
        val top = symbolTop + measurer.measure(symbol(0), emoji).size.height + 2.dp.toPx()
        val bottom = size.height - 20.dp.toPx()
        val hourWidth = (right - left) / hours
        val gap = 4.dp.toPx()
        fun x(hour: Float) = left + hour * hourWidth
        fun tempY(value: Double) = bottom - ((value - tempMin) / (tempMax - tempMin)).toFloat() * (bottom - top)
        fun precipY(value: Double) = bottom - (value / precipMax).toFloat() * (bottom - top)

        // Axes
        drawText(measurer.measure("°C", label), topLeft = Offset(0f, 0f))
        val precipTitle = measurer.measure("mm / cm", label)
        drawText(precipTitle, topLeft = Offset(size.width - precipTitle.size.width, 0f))
        for (tick in ticks(tempMin, tempMax)) {
            val y = tempY(tick)
            drawLine(Color.White.copy(alpha = 0.15f), Offset(left, y), Offset(right, y))
            val text = measurer.measure(tickLabel(tick), label)
            drawText(text, topLeft = Offset(left - gap - text.size.width, y - text.size.height / 2))
        }
        for (tick in ticks(0.0, precipMax)) {
            val text = measurer.measure(tickLabel(tick), label)
            drawText(text, topLeft = Offset(right + gap, precipY(tick) - text.size.height / 2))
        }
        for (hour in dividers) {
            val start = x(hour.toFloat())
            drawLine(Color.White.copy(alpha = 0.3f), Offset(start, top), Offset(start, bottom))
        }
        for (item in labels) {
            val text = measurer.measure(item.text, label)
            drawText(text, topLeft = Offset(x(item.hour.toFloat()) - text.size.width / 2, bottom + gap))
        }

        // Rain and snowfall side by side within each hour
        fun bars(values: List<Double>, color: Color, offset: Float) {
            values.forEachIndexed { hour, value ->
                if (value > 0) {
                    val y = precipY(value)
                    drawRect(color, Offset(x(hour + offset), y), Size(hourWidth * 0.4f, bottom - y))
                }
            }
        }
        bars(rain, RainColor, -0.4f)
        bars(snowfall, SnowColor, 0f)

        // Hourly temperature, broken where values are missing
        val line = Path()
        var drawing = false
        temperature.forEachIndexed { hour, value ->
            if (value.isFinite()) {
                if (drawing) line.lineTo(x(hour.toFloat()), tempY(value)) else line.moveTo(x(hour.toFloat()), tempY(value))
            }
            drawing = value.isFinite()
        }
        drawPath(line, HourlyColor, style = Stroke(width = 2.dp.toPx()))

        // Markers, with their weather symbols in the row above the plot
        for (marker in markers) {
            if (marker.temperature.isFinite()) {
                val center = Offset(x(marker.hour.toFloat()), tempY(marker.temperature))
                drawCircle(DailyColor, radius = 4.dp.toPx(), center = center)
            }
            val text = measurer.measure(symbol(marker.code), emoji)
            drawText(text, topLeft = Offset(x(marker.hour.toFloat()) - text.size.width / 2, symbolTop))
        }

        // Current time: a labelled dashed line, with a ring on the temperature curve
        if (now >= 0 && now < hours) {
            val nowX = x(now)
            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
            drawLine(NowColor, Offset(nowX, top), Offset(nowX, bottom), strokeWidth = 2.dp.toPx(), pathEffect = dash)
            val text = measurer.measure("Now", label.copy(color = NowColor, fontWeight = FontWeight.Bold))
            val maxX = size.width - precipTitle.size.width - gap - text.size.width
            drawText(text, topLeft = Offset((nowX - text.size.width / 2).coerceAtMost(maxX), 0f))

            val hour = now.toInt()
            val before = temperature.getOrElse(hour) { Double.NaN }
            val after = temperature.getOrElse(hour + 1) { before }
            val current = before + (after - before) * (now - hour)
            if (current.isFinite()) {
                val center = Offset(nowX, tempY(current))
                drawCircle(Color.Black, radius = 5.dp.toPx(), center = center)
                drawCircle(NowColor, radius = 5.dp.toPx(), center = center, style = Stroke(width = 2.dp.toPx()))
            }
        }
    }
}

/** Round-numbered axis ticks (steps of 1, 2 or 5 times a power of ten) within the range. */
fun ticks(min: Double, max: Double, target: Int = 6): List<Double> {
    val raw = (max - min) / target
    val magnitude = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 5.0, 10.0).first { it * magnitude >= raw * 0.999 } * magnitude
    return (ceil(min / step).toInt()..floor(max / step).toInt()).map { it * step }
}

fun tickLabel(value: Double): String =
    String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
