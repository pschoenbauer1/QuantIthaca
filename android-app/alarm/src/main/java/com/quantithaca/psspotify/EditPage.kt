package com.quantithaca.psspotify

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
fun EditPage(
    alarm: Alarm,
    isNew: Boolean,
    spotifyError: String?,
    onConnect: () -> Unit,
    onTry: (Alarm) -> Unit,
    onSave: (Alarm) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var hour by rememberSaveable { mutableIntStateOf(alarm.hour) }
    var minute by rememberSaveable { mutableIntStateOf(alarm.minute) }
    var draft by rememberSaveable(stateSaver = AlarmSaver) { mutableStateOf(alarm) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val edited = (draft ?: alarm).copy(hour = hour, minute = minute, enabled = true, snoozedUntil = 0)
    val toggle = { music: Music ->
        val others = edited.music.filter { it.uri != music.uri }
        draft = edited.copy(music = if (others.size < edited.music.size) others else others + music)
    }

    if (choosing) {
        MusicPage(edited.music, spotifyError, onConnect, toggle, onClose = { choosing = false })
        return
    }
    val changed = isNew || edited.copy(enabled = alarm.enabled, snoozedUntil = alarm.snoozedUntil) != alarm
    var asking by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (changed) asking = true else onClose() }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false }, // back to editing
            title = { Text("Save this alarm?") },
            text = { Text(timeText(context, hour, minute)) },
            confirmButton = { Button(onClick = { onSave(edited) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = onClose) { Text("Don't save") } },
        )
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Cancel") }
            Box(Modifier.weight(1f))
            if (!isNew) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            Button(onClick = { onSave(edited) }) { Text("Save") }
        }
        TimeEntry(hour, minute, DateFormat.is24HourFormat(context)) { newHour, newMinute ->
            hour = newHour
            minute = newMinute
        }
        Text("Music", Modifier.fillMaxWidth(), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { choosing = true }, Modifier.weight(1f)) { Text("Add from Spotify", maxLines = 1) }
            OutlinedButton(onClick = { onTry(edited) }, Modifier.weight(1f)) { Text("Try alarm", maxLines = 1) }
        }
        if (spotifyError != null) Text(spotifyError, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        if (edited.music.isEmpty()) {
            Text("Nothing chosen: the phone's alarm tone will ring.", Modifier.fillMaxWidth(), fontSize = 14.sp)
        }
        for (music in edited.music) {
            MusicLine(music) { TextButton(onClick = { toggle(music) }) { Text("Remove") } }
        }
    }
}

/** What the music page shows. */
data class MusicFilter(val text: String = "", val playlists: Boolean = true, val byName: Boolean = false)

private val FilterSaver = listSaver<MusicFilter, Any>(
    save = { listOf(it.text, it.playlists, it.byName) },
    restore = { MusicFilter(it[0] as String, it[1] as Boolean, it[2] as Boolean) },
)

/** Search Spotify; while the search box is empty, the user's own playlists or recently played songs. */
@Composable
private fun MusicPage(
    chosen: List<Music>,
    spotifyError: String?,
    onConnect: () -> Unit,
    onToggle: (Music) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val signedIn = SpotifyApi.signedIn(context)
    var filter by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(MusicFilter()) }
    var recent by remember { mutableStateOf<Recent?>(null) }
    var results by remember { mutableStateOf<List<Music>>(emptyList()) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(filter.text, filter.playlists, signedIn) {
        results = emptyList()
        status = ""
        if (!signedIn) return@LaunchedEffect
        val text = filter.text.trim()
        val playlists = filter.playlists
        status = "Loading…"
        if (text.isNotEmpty()) delay(400) // wait for a pause in typing
        status = try {
            withContext(Dispatchers.IO) {
                val played = recent ?: SpotifyApi.recentlyPlayed(context)
                val found = when {
                    text.isNotEmpty() -> SpotifyApi.search(context, text, playlists)
                    playlists -> SpotifyApi.myPlaylists(context)
                    else -> played.songs
                }
                played to found
            }.let { (played, found) ->
                recent = played
                results = found
            }
            if (results.isEmpty()) "Nothing found" else ""
        } catch (e: IOException) {
            "Couldn't load from Spotify. ${e.message.orEmpty()}"
        } catch (_: JSONException) {
            "Spotify sent an unexpected reply."
        }
    }
    BackHandler(onBack = onClose)

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Spotify", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Button(onClick = onClose) { Text("Done") }
        }
        if (spotifyError != null) {
            Text(spotifyError, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            if (signedIn) Button(onClick = onConnect) { Text("Try again") }
        }
        if (!SpotifyApi.configured) {
            Text("This build has no Spotify client ID. Set spotifyClientId in gradle.properties and build again.")
        } else if (!signedIn) {
            Text("Sign in to search Spotify and see your playlists. Playing music needs Spotify Premium.")
            Button(onClick = onConnect) { Text("Connect Spotify") }
        } else {
            val sorted = remember(results, recent, filter.byName) {
                if (filter.byName) sortByName(results) else (recent ?: Recent()).sort(results)
            }
            MusicList(filter, { filter = it }, sorted, status, chosen, onToggle)
            TextButton(onClick = { SpotifyApi.signOut(context) }) { Text("Disconnect Spotify") }
        }
    }
}

@Composable
fun MusicList(
    filter: MusicFilter,
    onFilter: (MusicFilter) -> Unit,
    results: List<Music>,
    status: String,
    chosen: List<Music>,
    onToggle: (Music) -> Unit,
) {
    OutlinedTextField(
        value = filter.text,
        onValueChange = { onFilter(filter.copy(text = it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(if (filter.playlists) "Search playlists" else "Search songs") },
        singleLine = true,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("Songs" to false, "Playlists" to true).forEachIndexed { index, (label, playlists) ->
            SegmentedButton(
                selected = filter.playlists == playlists,
                onClick = { onFilter(filter.copy(playlists = playlists)) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
            ) { Text(label) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sort", fontSize = 14.sp)
        FilterChip(!filter.byName, onClick = { onFilter(filter.copy(byName = false)) }, label = { Text("Last used") })
        FilterChip(filter.byName, onClick = { onFilter(filter.copy(byName = true)) }, label = { Text("A–Z") })
    }
    if (filter.text.isBlank()) {
        Text(if (filter.playlists) "Your playlists" else "Recently played", fontWeight = FontWeight.SemiBold)
    }
    if (status.isNotEmpty()) Text(status, fontSize = 14.sp)
    for (music in results) {
        val selected = chosen.any { it.uri == music.uri }
        MusicLine(music, Modifier.toggleable(selected, role = Role.Checkbox) { onToggle(music) }) {
            Checkbox(selected, onCheckedChange = null)
        }
    }
}

@Composable
private fun MusicLine(music: Music, modifier: Modifier = Modifier, action: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(music.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                music.detail + if (music.count > 0) " · ${music.count} songs" else "",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        action()
    }
}
