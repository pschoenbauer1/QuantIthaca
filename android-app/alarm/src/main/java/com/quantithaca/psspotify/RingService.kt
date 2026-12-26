package com.quantithaca.psspotify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.UserManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import org.json.JSONObject

/** Decides what to do when music should be playing but it is silent. */
class SilenceWatch(private val patience: Int = 4) {
    enum class Action { None, NextSong, Tone }

    private var silent = 0
    private var heard = false

    /** Call every few seconds. */
    fun check(playing: Boolean): Action {
        if (playing) {
            heard = true
            silent = 0
            return Action.None
        }
        if (++silent < patience) return Action.None
        silent = 0
        // Music that played before gets one more try
        return if (heard) Action.NextSong.also { heard = false } else Action.Tone
    }
}

/** Runs while an alarm rings: plays Spotify, or the phone's alarm tone if that doesn't work. */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finish() }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var alarm: Alarm? = null
    private var spotify: SpotifyPlayer? = null
    private var tone: MediaPlayer? = null
    private var oldVolume: Int? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RING -> start(Alarm.fromJson(JSONObject(intent.getStringExtra(EXTRA_ALARM)!!)))
            ACTION_SNOOZE -> snooze()
            else -> finish()
        }
        return START_REDELIVER_INTENT
    }

    private fun start(alarm: Alarm) {
        startForeground(1, notification(alarm), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        silence() // another alarm may still be ringing
        this.alarm = alarm
        ringing = alarm
        handler.postDelayed(timeout, TIMEOUT_MS)

        // Before the first unlock after a restart, other apps such as Spotify can't run
        val unlocked = getSystemService(UserManager::class.java).isUserUnlocked
        if (alarm.music.isEmpty()) return playTone("No music chosen for this alarm.")
        if (!SpotifyApi.configured) return playTone("This build has no Spotify client ID.")
        if (!unlocked) return playTone("Spotify can't play until the phone is unlocked after a restart.")
        matchVolume()
        val watch = SilenceWatch()
        handler.postDelayed(
            object : Runnable {
                override fun run() {
                    when (watch.check(audio.isMusicActive)) {
                        SilenceWatch.Action.None -> {}
                        SilenceWatch.Action.NextSong -> spotify?.next(restart = true)
                        SilenceWatch.Action.Tone -> {
                            return playTone("Spotify accepted the request but played nothing.")
                        }
                    }
                    handler.postDelayed(this, CHECK_MS)
                }
            },
            CHECK_MS,
        )
        val player = SpotifyPlayer(this, alarm.music, onSong = { song = it }, onFailed = ::playTone)
        spotify = player // before start, which can fail at once
        player.start()
    }

    /** Spotify plays at media volume, which is often off at night: use the alarm volume's level for it. */
    private fun matchVolume() {
        val level = audio.getStreamVolume(AudioManager.STREAM_ALARM).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val volume = (level * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt().coerceAtLeast(1)
        if (oldVolume == null) oldVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        setMusicVolume(volume)
    }

    private fun setMusicVolume(volume: Int) {
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
        } catch (e: SecurityException) { // possible in some Do Not Disturb modes
            Log.w(TAG, "Couldn't change the media volume", e)
        }
    }

    private fun playTone(reason: String) {
        if (tone != null) return
        Log.w(TAG, "Using the alarm tone: $reason")
        silence()
        song = reason
        handler.postDelayed(timeout, TIMEOUT_MS)
        val beep = Uri.parse("android.resource://$packageName/${R.raw.beep}")
        val phoneTone = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
        tone = listOfNotNull(phoneTone, beep).firstNotNullOfOrNull(::loop)
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 600, 600), 0)
        val alarmUsage = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION") // the replacement needs Android 13
        getSystemService(Vibrator::class.java).vibrate(pattern, alarmUsage)
    }

    private fun loop(uri: Uri): MediaPlayer? {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            player.setDataSource(this, uri)
            player.isLooping = true
            player.prepare()
            player.start()
            return player
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't play $uri", e)
        } catch (e: RuntimeException) { // no access, or an unusable file
            Log.w(TAG, "Couldn't play $uri", e)
        }
        player.release()
        return null
    }

    private fun silence() {
        handler.removeCallbacksAndMessages(null)
        spotify?.stop()
        spotify = null
        song = null
        tone?.release()
        tone = null
        getSystemService(Vibrator::class.java).cancel()
    }

    private fun snooze() {
        // Not there if it was deleted, or was only being tried out
        alarm?.let { AlarmStore.find(this, it.id) }?.let {
            AlarmStore.put(this, it.copy(snoozedUntil = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L))
        }
        finish()
    }

    private fun finish() {
        ringing = null
        stopSelf()
    }

    override fun onDestroy() {
        silence()
        oldVolume?.let(::setMusicVolume)
        ringing = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun notification(alarm: Alarm): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun action(label: String, action: String) = Notification.Action.Builder(
            null, label, PendingIntent.getService(this, 0, intent(this, action), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Alarm")
            .setContentText(timeText(this, alarm.hour, alarm.minute))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(action("Snooze", ACTION_SNOOZE))
            .addAction(action("Stop", ACTION_STOP))
            .build()
    }

    companion object {
        const val SNOOZE_MINUTES = 10
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_STOP = "stop"
        private const val ACTION_RING = "ring"
        private const val EXTRA_ALARM = "alarm"
        private const val CHANNEL = "ringing"
        private const val TAG = "RingService"
        private const val CHECK_MS = 5_000L
        private const val TIMEOUT_MS = 60 * 60_000L

        /** The alarm that is ringing now. */
        var ringing by mutableStateOf<Alarm?>(null)
            private set

        /** Title and artist once Spotify plays, or why the alarm tone rings instead. */
        var song by mutableStateOf<String?>(null)
            private set

        private var wakeLock: PowerManager.WakeLock? = null

        fun intent(context: Context, action: String): Intent = Intent(context, RingService::class.java).setAction(action)

        fun ring(context: Context, alarm: Alarm) {
            // Taken here because the phone could fall asleep again before the service has started
            if (wakeLock == null) {
                wakeLock = context.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarm:ring")
                    .apply { setReferenceCounted(false) }
            }
            wakeLock?.acquire(TIMEOUT_MS + 60_000)
            context.startForegroundService(intent(context, ACTION_RING).putExtra(EXTRA_ALARM, alarm.toJson().toString()))
        }
    }
}
