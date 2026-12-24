package com.lioravrahami.souschef.ui.settings

import com.lioravrahami.souschef.core.timer.RingRecord
import com.lioravrahami.souschef.data.backup.Added
import com.lioravrahami.souschef.data.backup.BackupState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SettingsTextsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun daysAreCountedByTheCalendar() {
        val now = at(2026, 12, 24, 0, 10)
        assertEquals("today", dayInWords(at(2026, 12, 24, 0, 5), now, zone))
        assertEquals("ten minutes ago, but yesterday", "yesterday", dayInWords(at(2026, 12, 23, 23, 59), now, zone))
        assertEquals("6 days ago", dayInWords(at(2026, 12, 18, 12), now, zone))
        assertEquals("on 17 December", dayInWords(at(2026, 12, 17, 12), now, zone))
        assertEquals("on 3 May 2025", dayInWords(at(2025, 5, 3, 12), now, zone))
        assertEquals("a clock that was wrong", "today", dayInWords(at(2027, 1, 1, 0), now, zone))
    }

    @Test
    fun aRestoreIsToldInNumbers() {
        assertEquals("Added 3 recipes, 12 runs and 5 notes.", Added(recipes = 3, runs = 12, notes = 5).inWords())
        assertEquals("Added 1 recipe.", Added(recipes = 1).inWords())
        assertEquals("Everything in this file was here already.", Added(known = 4).inWords())
        assertEquals("Everything in this file was here already.\n\nIs one missing? Look in the trash.", Added(known = 4, trashInUse = true).inWords())
        assertEquals(
            "Added 1 recipe and 2 runs.\n\n3 recipes of the file were here already and stayed as they are.",
            Added(recipes = 1, runs = 2, known = 3).inWords(),
        )
        assertEquals("Added 2 recipes.\n\n1 recipe went to the trash, as before.", Added(recipes = 2, toTrash = 1).inWords())
        assertEquals("There are no recipes in this file.", Added().inWords())
        assertEquals(
            "Added 1 version and 1 run.\n\n1 recipe of the file was here already and stayed as it is.",
            Added(versions = 1, runs = 1, known = 1).inWords(),
        )
    }

    @Test
    fun onlyResultsAreWorthAWord() {
        assertNull(BackupState.Idle.message)
        assertEquals("Nothing new", BackupState.Restored(Added(known = 1)).message!!.first)
        assertEquals("Saved" to "1 recipe and 0 runs are in the file. Keep it somewhere safe.", BackupState.Saved(1, 0).message)
    }

    @Test
    fun alarmsAreJudgedKindlyButHonestly() {
        fun late(ms: Long) = RingRecord("Microwave", 0, ms, "alarm").punctuality
        assertEquals("on time", late(400))
        assertEquals("on time", late(-200))
        assertEquals("3.4 s late", late(3_400))
        assertEquals("45 s late", late(45_900))
        assertEquals("12 min late", late(12 * 60_000 + 20_000))
        assertEquals("1 h 5 min late", late(65 * 60_000))
    }

    @Test
    fun numbersKeepTheirUnits() {
        assertEquals("Last 5 timers: 1 late, by up to 3.4\u00A0s", "Last 5 timers: 1 late, by up to 3.4 s".withUnitsAttached())
        assertEquals("1\u00A0h 5\u00A0min late", "1 h 5 min late".withUnitsAttached())
        assertEquals("12 slices", "12 slices".withUnitsAttached())
    }

    @Test
    fun longNamesDoNotFillTheScreen() {
        assertEquals("“Challah”", inQuotes("Challah"))
        assertEquals("“My grandmother's famous Friday night chicken…”", inQuotes("My grandmother's famous Friday night chicken soup with far too many noodles"))
    }
}
