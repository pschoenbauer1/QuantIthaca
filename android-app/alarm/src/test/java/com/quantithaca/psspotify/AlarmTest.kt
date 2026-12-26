package com.quantithaca.psspotify

import java.time.ZonedDateTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmTest {
    private fun at(text: String) = ZonedDateTime.parse("$text[Europe/Vienna]")
    private val song = Music("spotify:track:1", "Song", "Artist")
    private val playlist = Music("spotify:playlist:2", "Mix", "Playlist", 40)

    @Test
    fun findsNextRing() {
        val friday = at("2026-12-25T07:00:00+01:00")
        val once = Alarm(1, 7, 0)
        assertEquals(at("2026-12-26T07:00:00+01:00"), once.nextRing(friday)) // not the present moment again
        assertEquals(friday, once.nextRing(friday.minusSeconds(1)))
        assertNull(once.copy(enabled = false).nextRing(friday))
    }

    @Test
    fun keepsLocalTimeWhenClocksChange() {
        val alarm = Alarm(1, 7, 0)
        assertEquals(at("2027-03-28T07:00:00+02:00"), alarm.nextRing(at("2027-03-27T22:00:00+01:00")))
        // 02:30 doesn't exist that night
        val skipped = Alarm(1, 2, 30).nextRing(at("2027-03-27T22:00:00+01:00"))
        assertEquals(at("2027-03-28T03:30:00+02:00"), skipped)
    }

    @Test
    fun snoozesAlarmThatIsOff() {
        val now = at("2026-12-25T07:01:00+01:00")
        val rang = Alarm(1, 7, 0).rang()
        assertNull(rang.nextRing(now))
        val until = now.plusMinutes(10)
        assertEquals(until, rang.copy(snoozedUntil = until.toInstant().toEpochMilli()).nextRing(now))
    }

    @Test
    fun survivesStorage() {
        val alarm = Alarm(3, 6, 45, listOf(song, playlist), false, 123)
        assertEquals(alarm, Alarm.fromJson(JSONObject(alarm.toJson().toString())))
    }

    @Test
    fun picksRandomlyWithoutImmediateRepeat() {
        val list = listOf(song, playlist, song.copy(uri = "spotify:track:3"))
        assertEquals(list.toSet(), (1..200).map { list.pick(null) }.toSet())
        assertTrue((1..200).none { list.pick(song) == song })
        assertEquals(song, listOf(song).pick(song))
        assertNull(emptyList<Music>().pick(null))
    }

    @Test
    fun parsesSearchWithMissingItems() {
        val json = """{"tracks":{"items":[{"uri":"spotify:track:1","name":"Song","artists":[{"name":"A"},{"name":"B"}]}]},
            "playlists":{"items":[null,{"uri":"spotify:playlist:2","name":"Mix","owner":{"display_name":"Me"},"items":{"total":40}},
            {"uri":"spotify:playlist:3","name":"Old","owner":{"display_name":null},"tracks":{"total":5}}]}}"""
        val expected = listOf(
            Music("spotify:track:1", "Song", "A, B"),
            Music("spotify:playlist:2", "Mix", "Playlist · Me", 40),
            Music("spotify:playlist:3", "Old", "Playlist", 5),
        )
        assertEquals(expected, parseSearch(JSONObject(json)))
    }

    @Test
    fun ringsToneWhenMusicStaysSilent() {
        val never = SilenceWatch(patience = 2)
        assertEquals(SilenceWatch.Action.None, never.check(false))
        assertEquals(SilenceWatch.Action.Tone, never.check(false))

        val stopped = SilenceWatch(patience = 2)
        stopped.check(true)
        stopped.check(false)
        assertEquals(SilenceWatch.Action.NextSong, stopped.check(false))
        stopped.check(false)
        assertEquals(SilenceWatch.Action.Tone, stopped.check(false))
    }

    @Test
    fun describesTimeLeft() {
        val now = at("2026-12-25T07:00:30+01:00")
        assertEquals("1 min", untilText(now, now.plusSeconds(20)))
        assertEquals("1 d 2 h 5 min", untilText(now, now.plusDays(1).plusHours(2).plusMinutes(5)))
    }

    @Test
    fun typesDigits() {
        assertEquals(listOf("1", "10", "2", "23", "4"), "10234".runningFold("") { shown, digit -> typeDigit(shown, digit, 23) }.drop(1))
        assertEquals("5", typeDigit("2", '5', 23)) // there is no hour 25
        assertEquals("07", typeDigit("0", '7', 59))
    }

    @Test
    fun showsStopwatchTime() {
        assertEquals("00:00.0", stopwatchText(0))
        assertEquals("04:07.3", stopwatchText(247_399))
        assertEquals("1:04:07.3", stopwatchText(3_847_399))
    }

    @Test
    fun sortsMusic() {
        fun item(track: String, context: String) =
            """{"track":{"uri":"spotify:track:$track","name":"$track","artists":[{"name":"A"}]},"context":$context}"""
        val mix = """{"type":"playlist","uri":"spotify:playlist:2"}"""
        val album = """{"type":"album","uri":"spotify:album:9"}"""
        val items = listOf(item("x", album), item("y", mix), item("x", "null"), item("z", mix))
        val recent = parseRecent(JSONObject("""{"items":$items}"""))
        assertEquals(listOf("x", "y", "z"), recent.songs.map { it.name })
        assertEquals(listOf("spotify:playlist:2"), recent.playlistUris)

        val other = Music("spotify:playlist:5", "Übung", "Playlist")
        val last = Music("spotify:playlist:6", "zebra", "Playlist")
        assertEquals(listOf(playlist, last, other), recent.sort(listOf(last, other, playlist)))
        assertEquals(listOf(playlist, other, last), sortByName(listOf(last, other, playlist)))
    }
}
