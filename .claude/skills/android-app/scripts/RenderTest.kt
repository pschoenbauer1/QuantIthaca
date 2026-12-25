package com.quantithaca.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.makeMeasureSpec
import android.widget.FrameLayout
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Copied into a throwaway project by render.sh. Uses live forecasts, on a small phone screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class RenderTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun save(name: String, width: Int, height: Int, draw: (Canvas) -> Unit) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        File(System.getProperty("out"), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            save(name, view.width, view.height, view::draw)
        }
    }

    @Test
    fun screens() {
        rule.waitUntilAtLeastOneExists(hasText("Next 7 days"), 20_000)
        screenshot("forecast")
        rule.onNodeWithText("Cities").performScrollTo().performClick()
        screenshot("cities")
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithText("Overview").performClick()
        rule.waitUntilDoesNotExist(hasText("Loading…"), 20_000)
        screenshot("overview")
    }

    /** All widget sizes on a phone with a tight grid: a cell is 62x72 dp, two rows are 150 dp high. */
    @Test
    fun widgets() {
        val context = RuntimeEnvironment.getApplication()
        val city = City.DEFAULTS.last()
        ForecastStore.save(context, city, fetchForecast(city))
        val stored = ForecastStore.load(context, city)
        save("widgets", 1460, 500) { canvas ->
            canvas.drawColor(0xFF557799.toInt())
            var y = 10
            for (height in listOf(72, 150)) {
                var x = 10
                for (width in listOf(62, 134, 206, 278)) {
                    val view: View = WeatherWidget.views(context, 1, city, stored, width, height)
                        .apply(context, FrameLayout(context))
                    view.measure(makeMeasureSpec(width * 2, EXACTLY), makeMeasureSpec(height * 2, EXACTLY))
                    view.layout(0, 0, width * 2, height * 2)
                    canvas.save()
                    canvas.translate(x.toFloat(), y.toFloat())
                    view.draw(canvas)
                    canvas.restore()
                    x += width * 2 + 20
                }
                y += height * 2 + 20
            }
        }
    }
}
