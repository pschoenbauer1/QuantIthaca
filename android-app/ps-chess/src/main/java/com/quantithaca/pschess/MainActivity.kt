package com.quantithaca.pschess

import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab as TabButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    val model: Model by viewModels()
    lateinit var sounds: Sounds
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        sounds = Sounds(this)
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContent {
            CompositionLocalProvider(LocalMoveSound provides { captures -> if (model.soundOn) sounds.play(captures) }) {
                ChessApp(model)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        sounds.pool.release()
    }

    override fun onStart() {
        super.onStart()
        model.visible(true)
    }

    override fun onStop() {
        super.onStop()
        model.visible(false)
    }
}

@Composable
fun ChessApp(model: Model) {
    val colors = darkColorScheme(
        primary = Color(0xFFFFCA28),
        onPrimary = Color.Black,
        secondaryContainer = Color(0xFF5C4A12),
        onSecondaryContainer = Color.White,
    )
    MaterialTheme(colorScheme = colors) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    model.endgames.leave?.takeIf { model.area == Area.ENDGAMES }?.let {
                        IconAction(R.drawable.ic_leave, "Leave this page", onClick = it)
                    }
                    for (area in Area.entries) {
                        Text(
                            area.label,
                            Modifier.selectable(model.area == area, role = Role.Tab) { model.area = area }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            color = if (model.area == area) Color.White else Color.Gray,
                            fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (model.soundOn) IconAction(R.drawable.ic_sound_on, "Turn sound off", onClick = model::switchSound)
                    else IconAction(R.drawable.ic_sound_off, "Turn sound on", onClick = model::switchSound)
                }
                val openings = model.area == Area.OPENINGS
                val shown = if (openings) model.tab else model.endgames.tab
                PrimaryTabRow(shown.ordinal, containerColor = Color.Black) {
                    for (tab in Tab.entries) {
                        TabButton(
                            shown == tab, { if (openings) model.tab = tab else model.endgames.tab = tab },
                            Modifier.height(40.dp), text = { Text(tab.label) },
                        )
                    }
                }
                val book = model.book
                when {
                    book == null -> Detail("Loading openings…", Modifier.padding(16.dp))
                    openings -> if (shown == Tab.EXPLORE) ExplorePage(model, book) else TrainPage(model, book)
                    else -> if (shown == Tab.EXPLORE) EndgameLessons(model.endgames) else EndgameTraining(model.endgames)
                }
            }
        }
    }
}

/** The board above the rest, or beside it when the screen is wide. Only [panel] scrolls. */
@Composable
fun BoardAndPanel(
    board: @Composable (Modifier) -> Unit,
    fixed: @Composable () -> Unit,
    panel: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val boardLimit = maxHeight * 0.65f
        if (maxWidth > maxHeight) {
            Row {
                board(Modifier.fillMaxHeight())
                Column {
                    fixed()
                    Column(Modifier.verticalScroll(rememberScrollState()), content = panel)
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // On a nearly square screen, leave room for the panel
                board(Modifier.widthIn(max = boardLimit).fillMaxWidth())
                fixed()
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = panel)
            }
        }
    }
}
