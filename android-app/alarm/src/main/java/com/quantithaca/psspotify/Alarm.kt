package com.quantithaca.psspotify

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

/** A Spotify song or playlist. [count] is a playlist's number of songs, 0 if unknown. */
data class Music(val uri: String, val name: String, val detail: String, val count: Int = 0) {
    val isPlaylist get() = uri.startsWith("spotify:playlist:")

    fun toJson(): JSONObject =
        JSONObject().put("uri", uri).put("name", name).put("detail", detail).put("count", count)

    companion object {
        fun fromJson(json: JSONObject) =
            Music(json.getString("uri"), json.getString("name"), json.optString("detail"), json.optInt("count"))
    }
}

/** A random entry, but not the [last] one again if there is a choice. */
fun List<Music>.pick(last: Music?, random: Random = Random): Music? =
    (filter { it.uri != last?.uri }.ifEmpty { this }).randomOrNull(random)

/** Rings once, the next time it is [hour]:[minute], and is then off until it is switched on again. */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val music: List<Music> = emptyList(),
    val enabled: Boolean = true,
    /** Epoch milliseconds, 0 if not snoozed. */
    val snoozedUntil: Long = 0,
) {
    fun isSnoozed(now: Instant) = snoozedUntil > now.toEpochMilli()

    /** When the alarm rings next after [now], in the zone of [now]; null if it is off. */
    fun nextRing(now: ZonedDateTime): ZonedDateTime? {
        val snooze = if (isSnoozed(now.toInstant())) Instant.ofEpochMilli(snoozedUntil).atZone(now.zone) else null
        val regular = if (!enabled) null else {
            (0L..1L).asSequence()
                .map { now.toLocalDate().plusDays(it) }
                .map { it.atTime(LocalTime.of(hour, minute)).atZone(now.zone) }
                .firstOrNull { it > now }
        }
        return listOfNotNull(snooze, regular).minOrNull()
    }

    /** The alarm after it started ringing. */
    fun rang() = copy(enabled = false, snoozedUntil = 0)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("hour", hour).put("minute", minute)
        .put("music", JSONArray(music.map { it.toJson() }))
        .put("enabled", enabled).put("snoozedUntil", snoozedUntil)

    companion object {
        fun fromJson(json: JSONObject): Alarm {
            val music = json.getJSONArray("music")
            return Alarm(
                id = json.getInt("id"),
                hour = json.getInt("hour"),
                minute = json.getInt("minute"),
                music = (0 until music.length()).map { Music.fromJson(music.getJSONObject(it)) },
                enabled = json.getBoolean("enabled"),
                snoozedUntil = json.optLong("snoozedUntil"),
            )
        }
    }
}

/** The saved alarms. Use on the main thread. Every change also updates what is scheduled. */
object AlarmStore {
    private var loaded by mutableStateOf<List<Alarm>?>(null)

    // Readable before the first unlock after a restart, unlike normal app storage
    private fun prefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext().getSharedPreferences("alarms", Context.MODE_PRIVATE)

    fun all(context: Context): List<Alarm> = loaded ?: run {
        val json = JSONArray(prefs(context).getString("alarms", "[]"))
        (0 until json.length()).map { Alarm.fromJson(json.getJSONObject(it)) }.also { loaded = it }
    }

    fun find(context: Context, id: Int): Alarm? = all(context).find { it.id == id }

    fun newId(context: Context): Int = (all(context).maxOfOrNull { it.id } ?: 0) + 1

    /** Adds the alarm, or replaces the one with the same id. */
    fun put(context: Context, alarm: Alarm) = save(context, all(context).filter { it.id != alarm.id } + alarm)

    fun remove(context: Context, id: Int) {
        AlarmScheduler.cancel(context, id)
        save(context, all(context).filter { it.id != id })
    }

    private fun save(context: Context, alarms: List<Alarm>) {
        val sorted = alarms.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
        loaded = sorted
        prefs(context).edit().putString("alarms", JSONArray(sorted.map { it.toJson() }).toString()).commit()
        AlarmScheduler.scheduleAll(context)
    }
}
