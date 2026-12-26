package com.quantithaca.psspotify

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shown over the lock screen while an alarm rings. */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(DarkBars, DarkBars)
        setContent {
            val alarm = RingService.ringing
            LaunchedEffect(alarm) { if (alarm == null) finish() }
            if (alarm != null) {
                RingScreen(alarm, RingService.song) { startService(RingService.intent(this, it)) }
            }
        }
    }
}

@Composable
fun RingScreen(alarm: Alarm, song: String?, onAction: (String) -> Unit) {
    AlarmTheme {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        ) {
            Text(timeText(LocalContext.current, alarm.hour, alarm.minute), fontSize = 72.sp)
            Text(song.orEmpty(), Modifier.heightIn(min = 80.dp), fontSize = 18.sp, textAlign = TextAlign.Center)
            Button(onClick = { onAction(RingService.ACTION_STOP) }, Modifier.fillMaxWidth().height(88.dp)) {
                Text("Stop", fontSize = 26.sp)
            }
            OutlinedButton(onClick = { onAction(RingService.ACTION_SNOOZE) }, Modifier.fillMaxWidth().height(72.dp)) {
                Text("Snooze ${RingService.SNOOZE_MINUTES} minutes", fontSize = 18.sp)
            }
        }
    }
}
