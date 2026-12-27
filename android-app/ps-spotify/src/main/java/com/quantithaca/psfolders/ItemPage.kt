package com.quantithaca.psfolders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** An album or playlist with its songs. */
@Composable
fun ItemPage(model: Model, item: Item) {
    BackHandler(onBack = model::close)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    TextButton(onClick = model::close) { Text("‹ Back") }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { model.moving = Selection(uris = setOf(item.uri)) }) { Text("Move") }
                        TextButton(onClick = { model.openInSpotify(item) }) { Text("Open in Spotify") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(item, 112.dp)
                    Column {
                        Text(item.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Detail(item.by)
                        if (item.songs > 0) Detail("${item.songs} songs")
                        Detail("In ${model.folders.pathText(model.folders.folderOf(item.uri))}", lines = 2)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { model.play(item) }) { Text("Play") }
                    OutlinedButton(onClick = { model.play(item, shuffle = true) }) { Text("Shuffle") }
                }
                if (model.tracksNote.isNotEmpty()) Text(model.tracksNote, fontSize = 14.sp)
            }
        }
        items(model.tracks.orEmpty(), key = { it.position }) { track ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable { model.play(item, position = track.position) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${track.position + 1}", Modifier.width(40.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column {
                    Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Detail(track.by)
                }
            }
        }
    }
}
