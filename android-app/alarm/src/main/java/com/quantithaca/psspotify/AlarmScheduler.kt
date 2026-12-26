package com.quantithaca.psspotify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.ZonedDateTime

object AlarmScheduler {
    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun scheduleAll(context: Context) {
        if (!allowed(context)) return
        val manager = context.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val now = ZonedDateTime.now()
        for (alarm in AlarmStore.all(context)) {
            val next = alarm.nextRing(now)
            if (next == null) {
                cancel(context, alarm.id)
            } else {
                val info = AlarmManager.AlarmClockInfo(next.toInstant().toEpochMilli(), show)
                manager.setAlarmClock(info, ringIntent(context, alarm.id))
            }
        }
    }

    fun cancel(context: Context, id: Int) =
        context.getSystemService(AlarmManager::class.java).cancel(ringIntent(context, id))

    private fun ringIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, AlarmReceiver::class.java).putExtra(AlarmReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** An alarm is due. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarm = AlarmStore.find(context, intent.getIntExtra(EXTRA_ID, -1)) ?: return
        RingService.ring(context, alarm)
        AlarmStore.put(context, alarm.rang())
    }

    companion object {
        const val EXTRA_ID = "id"
    }
}

/** Android forgets alarms on a restart, and they are set as fixed instants, so clock changes matter too. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AlarmScheduler.scheduleAll(context)
}
