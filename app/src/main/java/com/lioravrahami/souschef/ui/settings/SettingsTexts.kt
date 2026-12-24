package com.lioravrahami.souschef.ui.settings

import com.lioravrahami.souschef.core.timer.RingRecord
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.data.backup.Added
import com.lioravrahami.souschef.data.backup.BackupState
import com.lioravrahami.souschef.data.backup.BackupTask
import com.lioravrahami.souschef.timer.TimerRisk
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** "1 recipe", "3 recipes" */
internal fun counted(count: Int, one: String): String = "$count $one" + if (count == 1) "" else "s"

/** "a", "a and b", "a, b and c" */
internal fun List<String>.inARow(): String =
    if (size < 2) firstOrNull().orEmpty() else dropLast(1).joinToString(", ") + " and " + last()

/** A recipe's name inside a sentence. Some are whole sentences themselves. */
internal fun inQuotes(name: String): String = "“${if (name.length > 48) name.take(47).substringBeforeLast(' ') + "…" else name}”"

/** Keeps a number and its unit on one line. */
internal fun String.withUnitsAttached(): String = replace(Regex("""(\d) (?=(?:s|min|h)\b)"""), "$1\u00A0")

/** "today", "yesterday", "3 days ago", "on 12 March", "on 12 March 2025". Always English, like the sentences around it. */
internal fun dayInWords(time: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = day(time, zone)
    val today = day(now, zone)
    val ago = ChronoUnit.DAYS.between(day, today)
    return when {
        ago <= 0 -> "today"
        ago == 1L -> "yesterday"
        ago < 7 -> "$ago days ago"
        else -> "on " + day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH))
    }
}

private fun day(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

// ---------------------------------------------------------------- backup

/** Title and text of what there is to say after a backup task; null when there is nothing. */
internal val BackupState.message: Pair<String, String>?
    get() = when (this) {
        BackupState.Idle, is BackupState.Busy -> null
        is BackupState.Saved -> "Saved" to "${counted(recipes, "recipe")} and ${counted(runs, "run")} are in the file. Keep it somewhere safe."
        is BackupState.Restored -> (if (added.isNothing) "Nothing new" else "Restored") to added.inWords()
        is BackupState.Failed -> when (task) {
            BackupTask.SAVE -> "Not saved"
            BackupTask.SHARE -> "Not shared"
            BackupTask.RESTORE -> "That didn't work"
        } to reason
    }

private val Added.isNothing: Boolean get() = recipes + runs + notes + versions + toTrash == 0

internal fun Added.inWords(): String {
    val new = listOf(recipes to "recipe", versions to "version", runs to "run", notes to "note")
        .filter { (count, _) -> count > 0 }
        .map { (count, name) -> counted(count, name) }
    return listOfNotNull(
        "Added ${new.inARow()}.".takeIf { new.isNotEmpty() },
        "${counted(toTrash, "recipe")} went to the trash, as before.".takeIf { toTrash > 0 },
        when {
            known > 0 && isNothing -> "Everything in this file was here already."
            known > 0 -> "${counted(known, "recipe")} of the file ${if (known == 1) "was here already and stayed as it is" else "were here already and stayed as they are"}."
            isNothing -> "There are no recipes in this file."
            else -> null
        },
        "Is one missing? Look in the trash.".takeIf { known > 0 && trashInUse },
    ).joinToString("\n\n")
}

// ---------------------------------------------------------------- timers

internal val TimerRisk.title: String
    get() = when (this) {
        TimerRisk.NOTIFICATIONS -> "Notifications"
        TimerRisk.EXACT_ALARMS -> "Exact alarms"
        TimerRisk.FULL_SCREEN -> "Locked phone"
        TimerRisk.BATTERY -> "Battery saving"
        TimerRisk.VOLUME -> "Alarm volume"
        TimerRisk.DO_NOT_DISTURB -> "Do not disturb"
    }

/** What it means that this is fine. */
internal val TimerRisk.whenFine: String
    get() = when (this) {
        TimerRisk.NOTIFICATIONS -> "The alarm can be shown."
        TimerRisk.EXACT_ALARMS -> "Timers may ring to the second."
        TimerRisk.FULL_SCREEN -> "The alarm lights up the screen."
        TimerRisk.BATTERY -> "The phone lets me stay awake."
        TimerRisk.VOLUME -> "Loud enough to be heard."
        TimerRisk.DO_NOT_DISTURB -> "Alarms get through."
    }

/** How to put it right without a button. */
internal val TimerRisk.byHand: String
    get() = when (this) {
        TimerRisk.NOTIFICATIONS -> "In the phone's settings: Apps, Sous Chef, Notifications. Switch them on."
        TimerRisk.EXACT_ALARMS -> "In the phone's settings: Apps, Sous Chef, Alarms & reminders. Switch it on."
        TimerRisk.FULL_SCREEN -> "In the phone's settings: Apps, Special access, Full screen notifications. Allow Sous Chef."
        TimerRisk.BATTERY -> "In the phone's settings: Apps, Sous Chef, Battery. Choose “Unrestricted”."
        TimerRisk.VOLUME -> "Turn it up with the volume keys, right now."
        TimerRisk.DO_NOT_DISTURB -> "In the phone's settings: Sound, Do not disturb. Let alarms through."
    }

/** "on time", "3.4 s late", "2 min late" */
internal val RingRecord.punctuality: String
    get() = when {
        lateMs <= TimerLogic.ON_TIME_MS -> "on time"
        lateMs < 10_000 -> String.format(Locale.US, "%.1f s late", lateMs / 1000.0)
        lateMs < 120_000 -> "${lateMs / 1000} s late"
        else -> "${AmountFormatter.duration((lateMs / 60_000 * 60).toInt())} late"
    }

internal val RingRecord.wasOnTime: Boolean get() = lateMs <= TimerLogic.ON_TIME_MS

/** What made it harder; null when nothing did. */
internal val RingRecord.circumstances: String?
    get() = when {
        dozing && batterySaver -> "while the phone slept, saving battery"
        dozing -> "while the phone slept"
        batterySaver -> "while saving battery"
        else -> null
    }

// ---------------------------------------------------------------- the test call

/** What Claude may be up to. Nobody can see it from here, but a line that changes shows that nothing is stuck. */
internal fun waitingWords(seconds: Int): String = when {
    seconds < 15 -> "Claude is putting on an apron …"
    seconds < 35 -> "Washing hands …"
    seconds < 65 -> "Reading your message …"
    seconds < 100 -> "Writing an answer …"
    seconds < 150 -> "Sealing the envelope …"
    else -> "This takes longer than usual. That's all right, I keep waiting."
}
