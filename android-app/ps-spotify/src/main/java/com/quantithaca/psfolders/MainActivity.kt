package com.quantithaca.psfolders

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    val model: Model by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { FoldersApp(model) }
        if (savedInstanceState == null) handleSignIn(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSignIn(intent)
    }

    override fun onStart() {
        super.onStart()
        if (Library.client.signedIn(this)) model.player.connectQuietly()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.player.disconnect()
    }

    private fun handleSignIn(intent: Intent) {
        intent.data?.let(model::finishSignIn)
    }
}

@Composable
fun FoldersApp(model: Model) {
    val colors = darkColorScheme(
        primary = Color(0xFF81C784),
        onPrimary = Color.Black,
        secondaryContainer = Color(0xFF2E5A31),
        onSecondaryContainer = Color.White,
    )
    MaterialTheme(colorScheme = colors) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val moving = model.moving
                    val open = model.open
                    when {
                        moving != null -> MovePage(model, moving)
                        open != null -> ItemPage(model, open)
                        else -> FolderPage(model)
                    }
                }
                Notices(model)
                MiniPlayer(model)
            }
        }
    }
}

@Composable
private fun Notices(model: Model) {
    if (model.message.isNotEmpty()) {
        Notice(model.message, "OK") { model.message = "" }
    }
    val undo = model.undo ?: return
    LaunchedEffect(undo) {
        delay(10_000)
        model.undo = null
    }
    Notice(undo.text, "Undo", model::undo)
}

@Composable
private fun Notice(text: String, action: String, onAction: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) { // error messages can hold something to copy
                Text(text, Modifier.padding(vertical = 8.dp), fontSize = 14.sp)
            }
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun MiniPlayer(model: Model) {
    val state = model.player.state ?: return
    val song = state.track ?: return
    val context = LocalContext.current
    MiniPlayerBar(
        song.name.orEmpty(), song.artist?.name.orEmpty(),
        paused = state.isPaused,
        shuffling = state.playbackOptions?.isShuffling == true,
        onOpen = {
            val spotify = context.packageManager.getLaunchIntentForPackage("com.spotify.music")
            if (spotify != null) context.startActivity(spotify) else model.message = "The Spotify app is not installed."
        },
    ) { action -> model.attempt { model.player.control(action) } }
}

@Composable
fun MiniPlayerBar(
    song: String,
    artist: String,
    paused: Boolean,
    shuffling: Boolean,
    onOpen: () -> Unit,
    onAction: (Control) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable(onClickLabel = "Open Spotify", onClick = onOpen)
                    .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
            ) {
                Text(song, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                Detail(artist)
            }
            val shuffleColor = if (shuffling) MaterialTheme.colorScheme.primary else Color.Gray
            ControlButton(R.drawable.ic_shuffle, if (shuffling) "Turn shuffle off" else "Turn shuffle on", shuffleColor) {
                onAction(Control.SHUFFLE)
            }
            ControlButton(R.drawable.ic_previous, "Previous") { onAction(Control.PREVIOUS) }
            if (paused) {
                ControlButton(R.drawable.ic_play, "Resume") { onAction(Control.RESUME) }
            } else {
                ControlButton(R.drawable.ic_pause, "Pause") { onAction(Control.PAUSE) }
            }
            ControlButton(R.drawable.ic_next, "Next") { onAction(Control.NEXT) }
        }
    }
}

@Composable
private fun ControlButton(icon: Int, label: String, tint: Color = LocalContentColor.current, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(painterResource(icon), label, tint = tint) }
}
