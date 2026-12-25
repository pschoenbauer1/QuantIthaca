package com.quantithaca.weather

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException

/** Search for a city to add; while the search box is empty, the current cities with a way to remove them. */
@Composable
fun CitiesPage(cities: List<City>, onAdd: (City) -> Unit, onRemove: (City) -> Unit, onClose: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<City>>(emptyList()) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(query) {
        val name = query.trim()
        results = emptyList()
        status = ""
        if (name.length < 2) return@LaunchedEffect
        status = "Searching…"
        delay(350) // wait for a pause in typing
        status = try {
            results = withContext(Dispatchers.IO) { searchCities(name) }
            if (results.isEmpty()) "No city found" else ""
        } catch (_: IOException) {
            "Couldn't search. Check your connection."
        } catch (_: JSONException) {
            "The search service sent an unexpected reply."
        }
    }
    BackHandler(onBack = onClose)

    WeatherPage {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Cities", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onClose) { Text("Done") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Add a city") },
            singleLine = true,
        )
        if (query.isBlank()) {
            for (city in cities) {
                CityLine(city) {
                    // The last city has to stay: there would be nothing to show
                    if (cities.size > 1) TextButton(onClick = { onRemove(city) }) { Text("Remove") }
                }
            }
        } else {
            if (status.isNotEmpty()) Text(status, fontSize = 14.sp)
            for (city in results) CityLine(city, Modifier.clickable { onAdd(city) })
        }
    }
}

@Composable
private fun CityLine(city: City, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CityIcon(city, Modifier.size(36.dp))
        Column(Modifier.weight(1f)) {
            Text(city.name)
            Text(city.area, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }
}
