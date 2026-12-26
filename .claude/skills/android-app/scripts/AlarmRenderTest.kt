package com.quantithaca.psspotify

import android.app.AlarmManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager

/** Copied into a throwaway project by render.sh. Spotify itself is not there, so alarms fall back to the tone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class AlarmRenderTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val music = listOf(
        Music("spotify:track:1", "Here Comes the Sun", "The Beatles"),
        Music("spotify:playlist:2", "Slow mornings", "Playlist · Me", 64),
    )

    private fun screenshot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(System.getProperty("out"), "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test
    fun screens() {
        rule.runOnUiThread {
            AlarmStore.put(rule.activity, Alarm(1, 6, 45, music))
            AlarmStore.put(rule.activity, Alarm(2, 9, 30, enabled = false))
        }
        screenshot("alarm-list")
        rule.onNodeWithText("Here Comes the Sun, Slow mornings").performClick()
        val hour = rule.onNodeWithContentDescription("Hour")
        hour.performClick()
        for ((digit, shown) in listOf("1" to "1", "0" to "10", "2" to "2")) {
            hour.performTextInput(digit)
            hour.assertTextEquals(shown)
        }
        rule.onNodeWithContentDescription("Minute").performClick()
        hour.assertTextEquals("02")
        screenshot("alarm-edit")
        rule.onNodeWithText("Try alarm").performClick()
        rule.onNodeWithText("The Spotify app is not installed.").assertExists() // true for Robolectric
        rule.onNodeWithText("Add from Spotify").performScrollTo().performClick()
        screenshot("alarm-music")
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.runOnUiThread {
            val alarm = AlarmStore.find(rule.activity, 1)!!
            rule.activity.replaceContent { RingScreen(alarm, "Here Comes the Sun\nThe Beatles") {} }
        }
        screenshot("alarm-ring")
        rule.runOnUiThread {
            rule.activity.replaceContent {
                AlarmTheme { Column(Modifier.padding(12.dp)) { MusicList(MusicFilter(), {}, music, "", music.take(1)) {} } }
            }
        }
        screenshot("alarm-music-list")
    }

    private fun MainActivity.replaceContent(content: @Composable () -> Unit) =
        (findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ComposeView).setContent(content)

    @Test
    fun asksToSaveOnBack() {
        fun back() {
            rule.waitForIdle() // the page to go back from has to be there
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
        rule.onNodeWithText("Add alarm").performClick()
        back()
        rule.onNodeWithText("Don't save").performClick()
        rule.runOnIdle { assertEquals(0, AlarmStore.all(rule.activity).size) }

        rule.onNodeWithText("Add alarm").performClick()
        back()
        rule.onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()
        rule.runOnIdle { assertEquals(1, AlarmStore.all(rule.activity).size) }

        rule.onNodeWithText("7:00 AM").performClick()
        back() // nothing was changed, so no question
        rule.onNodeWithText("Add alarm").assertExists()
        rule.runOnUiThread { AlarmStore.remove(rule.activity, 1) }
    }

    @Test
    fun stopwatchCounts() {
        rule.onNodeWithText("00:00.0").assertExists()
        rule.onNodeWithText("Start").performClick()
        SystemClock.sleep(2_300)
        rule.onNodeWithText("Stop").performClick()
        rule.onNodeWithText("00:02.", substring = true).assertExists()
        assertTrue(Stopwatch(rule.activity).elapsed() in 2_300..2_999) // also after reopening the app
        rule.onNodeWithText("Reset").performClick()
        rule.onNodeWithText("00:00.0").assertExists()
    }

    @Test
    fun ringsSnoozesAndStops() = rule.runOnUiThread {
        val app = RuntimeEnvironment.getApplication()
        val manager = shadowOf(app.getSystemService(AlarmManager::class.java))
        ShadowAlarmManager.setCanScheduleExactAlarms(true) // Android grants it at install
        AlarmStore.put(app, Alarm(1, 7, 0, music = music))
        assertEquals(1, manager.scheduledAlarms.size)
        while (shadowOf(app).nextStartedService != null) Unit

        AlarmReceiver().onReceive(app, Intent().putExtra(AlarmReceiver.EXTRA_ID, 1))
        assertFalse(AlarmStore.find(app, 1)!!.enabled)
        assertEquals(0, manager.scheduledAlarms.size)
        val service = Robolectric.buildService(RingService::class.java, shadowOf(app).nextStartedService).create()
        service.startCommand(0, 1)
        assertNotNull(RingService.ringing)
        val notification = shadowOf(service.get()).lastForegroundNotification
        assertNotNull(notification.fullScreenIntent)
        assertEquals(listOf("Snooze", "Stop"), notification.actions.map { it.title.toString() })

        service.get().onStartCommand(RingService.intent(app, RingService.ACTION_SNOOZE), 0, 2)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
        assertNull(RingService.ringing)
        assertEquals(1, manager.scheduledAlarms.size) // the snooze
        AlarmStore.remove(app, 1)
        assertEquals(0, manager.scheduledAlarms.size)
    }
}
