package com.quantithaca.weather

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.core.content.edit
import java.net.URLEncoder
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

data class City(
    val id: String,
    val name: String,
    /** Region and country, e.g. "Styria, Austria"; may be empty. */
    val area: String,
    val latitude: Double,
    val longitude: Double,
    val zone: String,
) {
    /** Hand-drawn icon of the four original cities; others get their initial in a circle. */
    @get:DrawableRes
    val icon: Int?
        get() = when (id) {
            "London" -> R.drawable.ic_london
            "Vienna" -> R.drawable.ic_vienna
            "Raabs" -> R.drawable.ic_raabs
            "Schruns" -> R.drawable.ic_schruns
            else -> null
        }

    fun isSamePlace(other: City) =
        abs(latitude - other.latitude) < 0.01 && abs(longitude - other.longitude) < 0.01

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("area", area)
        .put("latitude", latitude).put("longitude", longitude).put("zone", zone)

    companion object {
        val DEFAULTS = listOf(
            City("London", "London", "United Kingdom", 51.50853, -0.12574, "Europe/London"),
            City("Vienna", "Vienna", "Austria", 48.20849, 16.37208, "Europe/Vienna"),
            City("Raabs", "Raabs", "Austria", 48.85, 15.5, "Europe/Vienna"),
            City("Schruns", "Schruns", "Austria", 47.08028, 9.91917, "Europe/Vienna"),
        )

        fun fromJson(json: JSONObject) = City(
            json.getString("id"),
            json.getString("name"),
            json.getString("area"),
            json.getDouble("latitude"),
            json.getDouble("longitude"),
            json.getString("zone"),
        )
    }
}

/** The user's list of cities, shared by the app and its widgets. Never empty. */
object CityStore {
    private fun prefs(context: Context) = context.getSharedPreferences("cities", Context.MODE_PRIVATE)

    fun load(context: Context): List<City> {
        val stored = prefs(context).getString("list", null) ?: return City.DEFAULTS
        val array = JSONArray(stored)
        return List(array.length()) { City.fromJson(array.getJSONObject(it)) }
    }

    fun save(context: Context, cities: List<City>) {
        require(cities.isNotEmpty())
        prefs(context).edit { putString("list", JSONArray(cities.map { it.toJson() }).toString()) }
    }
}

/** Looks places up by name. Blocking network call: run it off the main thread. */
fun searchCities(query: String): List<City> =
    parseCities(httpGet("$GEOCODING_URL?name=${URLEncoder.encode(query, "UTF-8")}&count=10&language=en"))

fun parseCities(json: String): List<City> {
    val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
    return List(results.length()) { results.getJSONObject(it) }.map { place ->
        City(
            id = place.getLong("id").toString(),
            name = place.getString("name"),
            area = listOf(place.optString("admin1"), place.optString("country"))
                .filter { it.isNotEmpty() }.distinct().joinToString(", "),
            latitude = place.getDouble("latitude"),
            longitude = place.getDouble("longitude"),
            zone = place.optString("timezone").ifEmpty { "UTC" },
        )
    }
}

private const val GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"
