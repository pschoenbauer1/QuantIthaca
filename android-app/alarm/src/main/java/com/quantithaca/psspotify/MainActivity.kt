package com.quantithaca.psspotify

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import java.io.IOException
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

val DarkBars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)

class MainActivity : ComponentActivity() {
    private var problems by mutableStateOf<List<Problem>>(emptyList())
    private var spotifyError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(DarkBars, DarkBars)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        // There is nothing here for password managers to fill in
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        handleSignIn(intent)
        setContent { AlarmApp(problems, spotifyError, ::connectSpotify, ::tryAlarm, ::save) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSignIn(intent)
    }

    override fun onResume() {
        super.onResume()
        problems = findProblems(this)
        AlarmScheduler.scheduleAll(this)
        // Without notification permission, this is the only way to stop a ringing alarm
        if (RingService.ringing != null) startActivity(Intent(this, RingActivity::class.java))
    }

    private fun connectSpotify() {
        spotifyError = null
        if (SpotifyApi.signedIn(this)) allowPlayback() else SpotifyApi.signIn(this)
    }

    private fun handleSignIn(intent: Intent) {
        val uri = intent.data ?: return
        lifecycleScope.launch {
            spotifyError = try {
                if (withContext(Dispatchers.IO) { SpotifyApi.finishSignIn(applicationContext, uri) }) allowPlayback()
                null
            } catch (e: IOException) {
                e.message
            } catch (_: JSONException) {
                "Spotify sent an unexpected reply."
            }
        }
    }

    /** Makes sure Spotify lets this app play, which can show Spotify's permission page, and then calls [onAllowed]. */
    private fun allowPlayback(onAllowed: () -> Unit = {}) {
        lifecycleScope.launch {
            // Neither Spotify's page nor the ringing service can be started from the background
            lifecycle.withResumed {
                SpotifyPlayer.authorize(this@MainActivity) { error ->
                    spotifyError = error
                    if (error == null) lifecycleScope.launch { lifecycle.withResumed(onAllowed) }
                }
            }
        }
    }

    private fun needsSpotify(alarm: Alarm) = alarm.music.isNotEmpty() && SpotifyApi.configured

    private fun tryAlarm(alarm: Alarm) {
        spotifyError = null
        if (needsSpotify(alarm)) allowPlayback { RingService.ring(this, alarm) } else RingService.ring(this, alarm)
    }

    private fun save(alarm: Alarm) {
        AlarmStore.put(this, alarm)
        spotifyError = null
        if (needsSpotify(alarm)) allowPlayback() // better to ask now than to find out when it rings
    }
}

/** Something that keeps alarms from working properly, and the settings page to fix it. */
class Problem(val text: String, val settings: Intent)

private fun findProblems(context: Context): List<Problem> = buildList {
    val app = Uri.fromParts("package", context.packageName, null)
    val manager = context.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 31 && !AlarmScheduler.allowed(context)) {
        add(Problem("Alarms can't ring: allow setting alarms.", Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)))
    }
    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        add(Problem("Allow notifications, or a ringing alarm can only be stopped by opening this app.", settings))
    }
    if (Build.VERSION.SDK_INT >= 34 && !manager.canUseFullScreenIntent()) {
        val settings = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)
        add(Problem("Allow full-screen notifications to see alarms on the lock screen.", settings))
    }
}

@Composable
fun AlarmTheme(content: @Composable () -> Unit) {
    val amber = Color(0xFFFFB74D)
    val brown = Color(0xFF5D4014)
    val colors = darkColorScheme(
        primary = amber,
        onPrimary = Color.Black,
        primaryContainer = brown,
        onPrimaryContainer = Color.White,
        secondaryContainer = brown,
        onSecondaryContainer = Color.White,
        tertiaryContainer = brown,
        onTertiaryContainer = Color.White,
    )
    MaterialTheme(colorScheme = colors) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding()) { content() }
        }
    }
}

val AlarmSaver = Saver<Alarm?, String>(
    save = { it?.toJson()?.toString() },
    restore = { Alarm.fromJson(JSONObject(it)) },
)

@Composable
fun AlarmApp(
    problems: List<Problem>,
    spotifyError: String?,
    onConnect: () -> Unit,
    onTry: (Alarm) -> Unit,
    onSave: (Alarm) -> Unit,
) {
    val context = LocalContext.current
    var editing by rememberSaveable(stateSaver = AlarmSaver) { mutableStateOf(null) }
    AlarmTheme {
        val alarm = editing
        if (alarm != null) {
            EditPage(
                alarm,
                isNew = AlarmStore.find(context, alarm.id) == null,
                spotifyError,
                onConnect,
                onTry,
                onSave = {
                    onSave(it)
                    editing = null
                },
                onDelete = {
                    AlarmStore.remove(context, alarm.id)
                    editing = null
                },
                onClose = { editing = null },
            )
        } else {
            ListPage(problems, spotifyError, onEdit = { editing = it })
        }
    }
}

@Composable
private fun ListPage(problems: List<Problem>, spotifyError: String?, onEdit: (Alarm) -> Unit) {
    val context = LocalContext.current
    val alarms = AlarmStore.all(context)
    var ticks by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            ticks++
        }
    }
    val now = remember(ticks, alarms) { ZonedDateTime.now() }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CurrentTime()
        HorizontalDivider()
        Text("Stopwatch", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        StopwatchRow()
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Alarms", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                val next = alarms.mapNotNull { it.nextRing(now) }.minOrNull()
                Text(if (next == null) "None is on" else "Next in ${untilText(now, next)}", fontSize = 14.sp)
            }
            Button(onClick = { onEdit(Alarm(AlarmStore.newId(context), 7, 0)) }) { Text("Add alarm") }
        }
        if (spotifyError != null) Text(spotifyError, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        for (problem in problems) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problem.text, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                TextButton(onClick = { context.startActivity(problem.settings) }) { Text("Settings") }
            }
        }
        for (alarm in alarms) AlarmCard(alarm, now, onEdit)
    }
}

@Composable
private fun AlarmCard(alarm: Alarm, now: ZonedDateTime, onEdit: (Alarm) -> Unit) {
    val context = LocalContext.current
    val snoozed = alarm.isSnoozed(now.toInstant())
    val on = alarm.enabled || snoozed
    Card(Modifier.fillMaxWidth().clickable { onEdit(alarm) }) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    timeText(context, alarm.hour, alarm.minute),
                    fontSize = 40.sp,
                    color = if (on) Color.White else Color.Gray,
                )
                if (snoozed) Text("Snoozed", fontSize = 14.sp)
                Text(
                    if (alarm.music.isEmpty()) "Alarm tone" else alarm.music.joinToString(", ") { it.name },
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(on, onCheckedChange = { AlarmStore.put(context, alarm.copy(enabled = it, snoozedUntil = 0)) })
        }
    }
}

fun timeText(context: Context, hour: Int, minute: Int): String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

/** For example "7 h 5 min", rounded up to the minute. */
fun untilText(now: ZonedDateTime, next: ZonedDateTime): String {
    val minutes = (Duration.between(now, next).seconds + 59) / 60
    val parts = listOf(minutes / 1440 to "d", minutes / 60 % 24 to "h", minutes % 60 to "min")
    return parts.filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }
}
