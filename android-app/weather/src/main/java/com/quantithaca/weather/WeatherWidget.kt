package com.quantithaca.weather

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import org.json.JSONException

/**
 * Home screen widget showing one city's weather. Its layout depends on its size, from 1x1 cells
 * up; tapping the city name moves on to the next city, tapping elsewhere opens the app.
 */
open class WeatherWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_NEXT_CITY) return
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val city = cityOf(context, id) ?: return
        val cities = CityStore.load(context)
        val next = cities[(cities.indexOf(city) + 1) % cities.size]
        setCity(context, id, next)
        render(context, id)
        if (ForecastStore.load(context, next) == null) WidgetUpdateJob.schedule(context)
    }

    // Called about hourly (see weather_widget_info.xml), after a reboot and after an app update.
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { render(context, it) }
        WidgetUpdateJob.schedule(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        render(context, id)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        prefs(context).edit { ids.forEach { remove(it.toString()) } }
    }

    companion object {
        private const val ACTION_NEXT_CITY = "com.quantithaca.weather.NEXT_CITY"
        private val DayName = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

        private fun prefs(context: Context) = context.getSharedPreferences("widget_cities", Context.MODE_PRIVATE)

        /** The widget's city; null while it is still being configured, the first one if its city was removed. */
        fun cityOf(context: Context, id: Int): City? {
            val cityId = prefs(context).getString(id.toString(), null) ?: return null
            val cities = CityStore.load(context)
            return cities.find { it.id == cityId } ?: cities.first()
        }

        fun setCity(context: Context, id: Int, city: City) = prefs(context).edit { putString(id.toString(), city.id) }

        /** Ids of all widgets on the home screen, whichever size they were added as. */
        fun ids(context: Context): List<Int> {
            val manager = AppWidgetManager.getInstance(context)
            return PROVIDERS.flatMap { manager.getAppWidgetIds(ComponentName(context, it)).toList() }
        }

        /** Redraws a widget from the stored forecast, at its current size. */
        fun render(context: Context, id: Int) {
            val city = cityOf(context, id) ?: return // still being configured
            val manager = AppWidgetManager.getInstance(context)
            val options = manager.getAppWidgetOptions(id)
            // In portrait a widget is MIN_WIDTH wide and MAX_HEIGHT high; 0 means not known yet
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 250
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 110
            manager.updateAppWidget(id, views(context, id, city, ForecastStore.load(context, city), width, height))
        }

        /** Builds the content for a size in dp; without a forecast it shows a loading message. */
        fun views(
            context: Context,
            id: Int,
            city: City,
            stored: StoredForecast?,
            width: Int,
            height: Int,
            now: Instant = Instant.now(),
        ): RemoteViews {
            val narrow = width < 110
            val low = height < 105
            val layout = when {
                narrow -> R.layout.widget_small
                low -> R.layout.widget_row
                else -> R.layout.widget
            }
            // Not every layout has every view; RemoteViews ignores the missing ones
            val views = RemoteViews(context.packageName, layout)
            views.setOnClickPendingIntent(android.R.id.background, openApp(context, id, city))
            views.setOnClickPendingIntent(R.id.widget_city, nextCity(context, id))
            views.setTextViewText(R.id.widget_city, "${city.name} ›")
            views.setContentDescription(R.id.widget_city, context.getString(R.string.widget_switch_city, city.name))
            if (layout == R.layout.widget) {
                // Leave room for the temperature and, if shown, the update time beside a long name
                val small = width < 230
                val room = width - 24 - 36 - if (small) 0 else 100
                views.setTextViewTextSize(R.id.widget_city, TypedValue.COMPLEX_UNIT_SP, if (small) 15f else 17f)
                views.setInt(R.id.widget_city, "setMaxWidth", (room * context.resources.displayMetrics.density).toInt())
            }
            views.removeAllViews(R.id.widget_days)
            if (stored == null) {
                views.setTextViewText(R.id.widget_temperature, "…")
                views.setTextViewText(R.id.widget_status, context.getString(R.string.widget_loading))
                return views
            }

            val forecast = stored.forecast
            val hour = forecast.hourIndex(now)
            val code = forecast.codes.getOrElse(hour) { -1 }
            val days = forecast.daysFrom(now)
            views.setTextViewText(R.id.widget_temperature, degrees(forecast.temperature.getOrElse(hour) { Double.NaN }))
            views.setTextViewText(R.id.widget_symbol, symbol(code))
            views.setContentDescription(R.id.widget_symbol, describe(code))
            val time = DateFormat.getTimeFormat(context).format(Date(stored.fetchedAt))
            views.setTextViewText(R.id.widget_status, context.getString(R.string.widget_updated, time))
            views.setViewVisibility(R.id.widget_status, if (width < 230) View.GONE else View.VISIBLE)
            days.firstOrNull()?.let {
                views.setTextViewText(R.id.widget_range, "${degrees(it.low)} / ${degrees(it.high)}")
                views.setViewVisibility(R.id.widget_range, if (low) View.GONE else View.VISIBLE)
            }

            if (narrow) return views
            val room = if (low) width - 80 else width - 24 // minus padding and, in a row, the city
            for (day in days.take((room / 32).coerceAtLeast(1))) {
                val column = RemoteViews(context.packageName, R.layout.widget_day)
                column.setTextViewText(R.id.day_name, day.date.format(DayName))
                column.setTextViewText(R.id.day_symbol, symbol(day.code))
                column.setContentDescription(R.id.day_symbol, describe(day.code))
                column.setTextViewText(R.id.day_high, degrees(day.high))
                column.setTextViewText(R.id.day_low, degrees(day.low))
                if (low) {
                    column.setTextViewTextSize(R.id.day_symbol, TypedValue.COMPLEX_UNIT_SP, 15f)
                    column.setViewVisibility(R.id.day_low, View.GONE)
                }
                views.addView(R.id.widget_days, column)
            }
            return views
        }

        private fun openApp(context: Context, id: Int, city: City): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_CITY, city.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(context, id, intent, PENDING_FLAGS)
        }

        private fun nextCity(context: Context, id: Int): PendingIntent {
            val intent = Intent(context, WeatherWidget::class.java)
                .setAction(ACTION_NEXT_CITY)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            return PendingIntent.getBroadcast(context, id, intent, PENDING_FLAGS)
        }

        private const val PENDING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private fun degrees(value: Double) = if (value.isFinite()) "${Math.round(value)}°" else "–"
    }
}

// One provider per size, so that each has its own entry in the phone's widget list. They differ only
// in their starting size (res/xml/weather_widget_info*.xml); WeatherWidget itself is the 4x2 one.
class WeatherWidget1x1 : WeatherWidget()
class WeatherWidget2x1 : WeatherWidget()
class WeatherWidget3x1 : WeatherWidget()
class WeatherWidget4x1 : WeatherWidget()
class WeatherWidget1x2 : WeatherWidget()
class WeatherWidget2x2 : WeatherWidget()
class WeatherWidget3x2 : WeatherWidget()

private val PROVIDERS = listOf(
    WeatherWidget::class.java,
    WeatherWidget1x1::class.java,
    WeatherWidget2x1::class.java,
    WeatherWidget3x1::class.java,
    WeatherWidget4x1::class.java,
    WeatherWidget1x2::class.java,
    WeatherWidget2x2::class.java,
    WeatherWidget3x2::class.java,
)

class StoredForecast(val forecast: Forecast, val fetchedAt: Long)

/** Keeps the latest forecast per city, so widgets can resize and switch city without the network. */
object ForecastStore {
    private fun prefs(context: Context) = context.getSharedPreferences("forecasts", Context.MODE_PRIVATE)

    fun save(context: Context, city: City, json: String) {
        parseForecast(json) // never store a reply we can't read
        prefs(context).edit {
            putString("${city.id}.json", json)
            putLong("${city.id}.time", System.currentTimeMillis())
        }
    }

    fun load(context: Context, city: City): StoredForecast? {
        val prefs = prefs(context)
        val json = prefs.getString("${city.id}.json", null) ?: return null
        return StoredForecast(parseForecast(json), prefs.getLong("${city.id}.time", 0))
    }

    fun remove(context: Context, city: City) = prefs(context).edit {
        remove("${city.id}.json")
        remove("${city.id}.time")
    }
}

/** Fetches all cities' forecasts once there is a network, retrying later if that fails. */
class WidgetUpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            var retry = false
            for (city in CityStore.load(this)) {
                try {
                    ForecastStore.save(this, city, fetchForecast(city))
                } catch (e: IOException) {
                    Log.w("WeatherWidget", "Update failed for $city", e)
                    retry = true
                } catch (e: JSONException) {
                    Log.w("WeatherWidget", "Unexpected reply for $city", e)
                }
            }
            WeatherWidget.ids(this).forEach { WeatherWidget.render(this, it) }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 1

        fun schedule(context: Context) {
            if (WeatherWidget.ids(context).isEmpty()) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, WidgetUpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}
