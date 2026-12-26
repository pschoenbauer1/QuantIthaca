package com.quantithaca.psspotify

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/** Digits of equal width, so that the text doesn't shake while it counts. */
private val Digits = TextStyle(fontFeatureSettings = "tnum")

/** The time of day with seconds. */
@Composable
fun CurrentTime() {
    var time by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L - System.currentTimeMillis() % 1000)
            withFrameMillis {} // waits here while the app is not visible
            time = LocalTime.now()
        }
    }
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm:ss" else "h:mm:ss a"
    Text(
        time.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())),
        Modifier.fillMaxWidth(),
        fontSize = 52.sp,
        textAlign = TextAlign.Center,
        style = Digits,
    )
}

/** Keeps running while the app is closed. Main thread only. */
class Stopwatch(context: Context) {
    private val prefs = context.getSharedPreferences("stopwatch", Context.MODE_PRIVATE)
    // The clock it uses starts again at 0 when the phone restarts
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Milliseconds from before the last start. */
    private var before by mutableLongStateOf(prefs.getLong("before", 0))
    private var startedAt by mutableStateOf(
        prefs.getLong("startedAt", -1).takeIf { it >= 0 && prefs.getInt("boot", 0) == boot },
    )

    val running get() = startedAt != null

    fun elapsed(): Long = before + (startedAt?.let { SystemClock.elapsedRealtime() - it } ?: 0)

    fun start() = set(before, SystemClock.elapsedRealtime())

    fun stop() = set(elapsed(), null)

    fun reset() = set(0, null)

    private fun set(before: Long, startedAt: Long?) {
        this.before = before
        this.startedAt = startedAt
        prefs.edit().putLong("before", before).putLong("startedAt", startedAt ?: -1).putInt("boot", boot).apply()
    }
}

@Composable
fun StopwatchRow() {
    val context = LocalContext.current
    val stopwatch = remember { Stopwatch(context) }
    var elapsed by remember { mutableLongStateOf(stopwatch.elapsed()) }
    LaunchedEffect(stopwatch.running) {
        while (stopwatch.running) {
            withFrameMillis {}
            elapsed = stopwatch.elapsed()
            delay(50)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stopwatchText(elapsed), Modifier.weight(1f), fontSize = 32.sp, maxLines = 1, style = Digits)
        Button(
            onClick = {
                if (stopwatch.running) stopwatch.stop() else stopwatch.start()
                elapsed = stopwatch.elapsed()
            },
        ) { Text(if (stopwatch.running) "Stop" else "Start") }
        OutlinedButton(
            onClick = {
                stopwatch.reset()
                elapsed = 0
            },
            enabled = stopwatch.running || elapsed > 0,
        ) { Text("Reset") }
    }
}

/** For example "04:07.3", or "1:04:07.3" from an hour on. */
fun stopwatchText(millis: Long): String {
    val seconds = millis / 1000
    val hours = if (seconds >= 3600) "${seconds / 3600}:" else ""
    return hours + "%02d:%02d.%d".format(Locale.ROOT, seconds / 60 % 60, seconds % 60, millis / 100 % 10)
}
