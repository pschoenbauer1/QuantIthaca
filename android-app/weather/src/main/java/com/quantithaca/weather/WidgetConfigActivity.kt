package com.quantithaca.weather

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text

/** Asks which city a widget should show, when it is added or reconfigured. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(Activity.RESULT_CANCELED, result) // backing out does not add the widget
        if (id !in WeatherWidget.ids(this)) {
            finish()
            return
        }
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            WeatherPage {
                Text("Choose a city for the widget")
                CityRow(
                    CityStore.load(this@WidgetConfigActivity),
                    selected = WeatherWidget.cityOf(this@WidgetConfigActivity, id),
                    onSelect = { city ->
                        WeatherWidget.setCity(this@WidgetConfigActivity, id, city)
                        WeatherWidget.render(this@WidgetConfigActivity, id)
                        WidgetUpdateJob.schedule(this@WidgetConfigActivity)
                        setResult(Activity.RESULT_OK, result)
                        finish()
                    },
                )
            }
        }
    }
}
