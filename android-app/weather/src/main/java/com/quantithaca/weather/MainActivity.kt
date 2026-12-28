package com.quantithaca.weather

import android.graphics.Color as AndroidColor
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

class MainActivity : ComponentActivity() {
    private var resumes by mutableIntStateOf(0)
    private var widgetTaps by mutableIntStateOf(0)
    private var cities by mutableStateOf(City.DEFAULTS)
    private var city by mutableStateOf(City.DEFAULTS.first())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cities = CityStore.load(this)
        widgetTaps = savedInstanceState?.getInt("widgetTaps") ?: 0
        city = find(savedInstanceState?.getString(EXTRA_CITY)) ?: find(intent.getStringExtra(EXTRA_CITY)) ?: cities.first()
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            WeatherApp(cities, city, { city = it }, ::add, ::remove, refreshKey = resumes, widgetTaps = widgetTaps)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        find(intent.getStringExtra(EXTRA_CITY))?.let {
            city = it
            widgetTaps++
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_CITY, city.id)
        outState.putInt("widgetTaps", widgetTaps)
    }

    override fun onResume() {
        super.onResume()
        resumes++ // refetch whenever the app comes back to the foreground
        WidgetUpdateJob.schedule(this)
    }

    private fun find(id: String?): City? = cities.find { it.id == id }

    /** Adds and selects a city, or just selects it if it is already there. */
    private fun add(new: City) {
        val existing = cities.find { it.isSamePlace(new) }
        if (existing == null) {
            cities = cities + new
            CityStore.save(this, cities)
            WidgetUpdateJob.schedule(this)
        }
        city = existing ?: new
    }

    private fun remove(old: City) {
        if (cities.size == 1) return
        cities = cities - old
        CityStore.save(this, cities)
        ForecastStore.remove(this, old)
        if (city == old) city = cities.first()
        WeatherWidget.ids(this).forEach { WeatherWidget.render(this, it) }
    }

    companion object {
        /** Id of the [City] to open; set when a widget is tapped. */
        const val EXTRA_CITY = "city"
    }
}

@Composable
fun WeatherApp(
    cities: List<City>,
    city: City,
    onSelect: (City) -> Unit,
    onAdd: (City) -> Unit,
    onRemove: (City) -> Unit,
    refreshKey: Int,
    widgetTaps: Int,
) {
    var retries by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val forecasts = remember { mutableStateMapOf<City, Forecast>() }

    var tab by rememberSaveable { mutableStateOf(Tab.City) }
    var editing by rememberSaveable { mutableStateOf(false) }
    // A tapped widget opens its city's forecast, whatever was showing before
    var handledTaps by rememberSaveable { mutableIntStateOf(widgetTaps) }
    if (handledTaps != widgetTaps) {
        handledTaps = widgetTaps
        tab = Tab.City
        editing = false
    }

    val wanted = if (tab == Tab.Overview) cities else listOf(city)
    LaunchedEffect(wanted, refreshKey, retries) {
        error = null
        try {
            coroutineScope {
                for (each in wanted) {
                    launch { forecasts[each] = withContext(Dispatchers.IO) { parseForecast(fetchForecast(each)) } }
                }
            }
        } catch (e: IOException) {
            error = "Couldn't update the forecast. Check your connection.\n${e.message.orEmpty()}"
        } catch (e: JSONException) {
            error = "The weather service sent an unexpected reply.\n${e.message.orEmpty()}"
        }
    }

    if (editing) {
        val add = { new: City ->
            onAdd(new)
            editing = false
        }
        CitiesPage(cities, add, onRemove, onClose = { editing = false })
    } else if (tab == Tab.Overview) {
        val open = { selected: City ->
            onSelect(selected)
            tab = Tab.City
        }
        OverviewPage(cities, forecasts, error, open, onRetry = { retries++ }, onTab = { tab = it })
    } else if (tab == Tab.Map) {
        WeatherPage(scrollable = false) {
            Header(Tab.Map, onTab = { tab = it })
            CityRow(cities, city, onSelect, onEdit = { editing = true })
            WeatherMap(city, Modifier.fillMaxWidth().weight(1f))
        }
    } else {
        WeatherScreen(
            cities,
            city,
            forecasts[city],
            error,
            onSelect,
            onEdit = { editing = true },
            onRetry = { retries++ },
            onTab = { tab = it },
        )
    }
}

@Composable
fun WeatherScreen(
    cities: List<City>,
    city: City,
    forecast: Forecast?,
    error: String?,
    onSelect: (City) -> Unit,
    onEdit: () -> Unit,
    onRetry: () -> Unit,
    onTab: (Tab) -> Unit,
) {
    WeatherPage {
        Header(Tab.City, onTab)
        CityRow(cities, city, onSelect, onEdit)
        if (error != null) ErrorMessage(error, onRetry)
        if (forecast != null) {
            // Sized so that both charts fit on a phone screen without scrolling
            val chart = Modifier.fillMaxWidth().height(215.dp)
            Text(
                "Next 24 hours in ${city.name}" + if (city.area.isEmpty()) "" else ", ${city.area}",
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DayChart(forecast, chart)
            Text("Next ${forecast.daysFrom(Instant.now()).size} days", fontSize = 17.sp)
            WeekChart(forecast, chart)
            Legend()
        } else if (error == null) {
            Box(Modifier.fillMaxWidth().padding(top = 120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
fun ErrorMessage(error: String, onRetry: () -> Unit) {
    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
    Button(onClick = onRetry) { Text("Try again") }
}

enum class Tab(val label: String) { Overview("Overview"), City("Forecast"), Map("Map") }

@Composable
fun Header(selectedTab: Tab, onTab: (Tab) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Weather", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        for (tab in Tab.entries) {
            val selected = tab == selectedTab
            Text(
                tab.label,
                Modifier
                    .clip(CircleShape)
                    .selectable(selected, role = Role.Tab) { onTab(tab) }
                    .background(if (selected) DailyColor else Color.Transparent)
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                color = if (selected) Color.Black else Color.White,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
fun WeatherPage(scrollable: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = DailyColor)) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding()
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

/** City buttons, scrolling sideways if there are many. With [onEdit], ends in a button to add or remove cities. */
@Composable
fun CityRow(cities: List<City>, selected: City?, onSelect: (City) -> Unit, onEdit: (() -> Unit)? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = cities.size + if (onEdit != null) 1 else 0
        // When not all fit, show a part of the next one as a hint that the row scrolls
        val width = maxWidth / if (count <= 5) count.toFloat() else 4.6f
        val scroll = rememberScrollState()
        val widthPx = with(LocalDensity.current) { width.toPx() }
        LaunchedEffect(selected, cities) {
            val index = cities.indexOf(selected)
            if (index >= 0) scroll.animateScrollTo(((index - 1.5f) * widthPx).toInt().coerceAtLeast(0))
        }
        Row(Modifier.horizontalScroll(scroll)) {
            for (city in cities) {
                CityButton(city, selected = city == selected, onClick = { onSelect(city) }, Modifier.width(width))
            }
            if (onEdit != null) EditButton(onEdit, Modifier.width(width))
        }
    }
}

@Composable
private fun CityButton(city: City, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconColumn(city.name, modifier.selectable(selected, role = Role.Tab, onClick = onClick)) {
        CityIcon(
            city,
            Modifier.size(48.dp).drawBehind {
                if (selected) {
                    val radius = size.width * 0.68f
                    drawCircle(Brush.radialGradient(0.65f to DailyColor, 1f to Color.Transparent, radius = radius), radius)
                }
            },
        )
    }
}

@Composable
private fun EditButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconColumn("Cities", modifier.clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.size(48.dp).border(2.dp, Color.Gray, CircleShape), contentAlignment = Alignment.Center) {
            Text("+", fontSize = 26.sp)
        }
    }
}

@Composable
private fun IconColumn(label: String, modifier: Modifier, icon: @Composable () -> Unit) {
    Column(
        modifier.padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon()
        Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val InitialColors = listOf(0xFFC62828, 0xFF00695C, 0xFF4527A0, 0xFFAD1457, 0xFF37474F, 0xFF6D4C41).map(::Color)

@Composable
fun CityIcon(city: City, modifier: Modifier = Modifier) {
    val icon = city.icon
    if (icon != null) {
        Image(painterResource(icon), contentDescription = null, modifier)
    } else {
        val color = InitialColors[city.id.hashCode().mod(InitialColors.size)]
        Box(modifier.background(color, CircleShape), contentAlignment = Alignment.Center) {
            Text(city.name.take(1).uppercase(), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Legend() {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
        listOf(
            "Rain (mm)" to RainColor,
            "Snowfall (cm)" to SnowColor,
            "Hourly °C" to HourlyColor,
            "Outlook" to DailyColor,
        ).forEach { (name, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(9.dp).background(color, CircleShape))
                Text(name, fontSize = 11.sp)
            }
        }
    }
}
