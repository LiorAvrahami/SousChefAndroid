package com.lioravrahami.souschef.ui.rate

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.session.plannedValues
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * How the cook's answers become part of the notebook. Everything here is a pure function on what is stored right now, so it can
 * run inside of a database transaction.
 */

// ---------------------------------------------------------------- a run that waits for its rating

/**
 * What was really used. Times measured by a timer are rounded to what one would write into a recipe (17 min, not 17 min 8 s),
 * because they become the recipe if this turns out to be the best run.
 */
internal fun Trial.measuredValues(steps: List<Step>): List<Double> {
    val written = RecipeText.amounts(steps)
    if (written.size != values.size) return values
    val planned = plannedValues
    return written.map { a -> values[a.index].let { if (RunAmounts.same(it, planned[a.index])) it else Knobs.snap(it, a.unit, a.kind) } }
}

/** Keeps answers with an open run without rating it. A run that is over is left as it is. */
internal fun Trial.withHalfFinished(draft: RunDraft): Trial {
    if (status != TrialStatus.IN_PROGRESS) return this
    val used = draft.values.takeIf { it.size == values.size } ?: values
    return copy(
        overallScore = draft.score,
        axes = draft.axes,
        notes = draft.comment,
        values = used,
        extra = extra.copy(planned = extra.planned ?: values.takeIf { it != used }),
    )
}

// ---------------------------------------------------------------- a run that is over

/** The recipe with a cooking from memory. */
internal fun RecipeDetails.withRemembered(draft: RunDraft): RecipeDetails {
    val version = version(draft.versionId) ?: current ?: return this
    val usual = RecipeText.values(version.steps)
    return copy(
        trials = trials + Trial(
            recipeId = recipe.id,
            versionId = version.id,
            values = draft.values.takeIf { it.size == usual.size } ?: usual,
            status = TrialStatus.DONE,
            mode = TrialMode.MEMORY,
            createdAt = draft.cookedAt,
            finishedAt = draft.cookedAt,
            overallScore = draft.score,
            axes = draft.axes,
            notes = draft.comment.trim(),
        ),
    )
}

internal fun RecipeDetails.withEdited(trialId: String, before: RunDraft, draft: RunDraft): RecipeDetails =
    copy(trials = trials.map { if (it.id == trialId) it.edited(before, draft) else it })

/**
 * The run with the cook's corrections. [before] is how the page has shown it: if Sous Chef has decided in the meantime that the
 * run does not count, that stays, unless the cook has touched that switch.
 */
internal fun Trial.edited(before: RunDraft, draft: RunDraft): Trial {
    val used = draft.values.takeIf { it.size == values.size } ?: values
    val comment = draft.comment.trim()
    val newWords = comment != notes.trim()
    val newTrust = draft.counts != before.counts
    return copy(
        status = if (draft.score != null) TrialStatus.DONE else status,
        createdAt = minOf(createdAt, draft.cookedAt),
        finishedAt = if (draft.cookedAt == cookedAt) finishedAt else draft.cookedAt,
        overallScore = draft.score,
        axes = draft.axes,
        notes = comment,
        values = used,
        extra = extra.copy(
            planned = extra.planned ?: values.takeIf { it != used },
            // Another comment has to be read again.
            readAt = extra.readAt.takeIf { !newWords },
            readAxes = if (newWords) emptyMap() else extra.readAxes,
            trust = if (newTrust) (if (draft.counts) 1.0 else 0.0) else extra.trust,
            trustBy = if (newTrust) DecidedBy.COOK else extra.trustBy,
            trustReason = if (newTrust) "" else extra.trustReason,
        ),
    )
}

/** The amounts of a run become the recipe, because the cook wants it so. Nothing changes when they no longer fit. */
internal fun RecipeDetails.withRecipeFrom(trialId: String, now: Long, formatter: AmountFormatter): RecipeDetails {
    val trial = trial(trialId) ?: return this
    val version = version(trial.versionId) ?: return this
    val before = RecipeText.values(version.steps)
    val sameNumbers = RunAmounts.same(before, trial.values)
    val otherVersion = version.id != current?.id
    if (before.size != trial.values.size || sameNumbers && !otherVersion) return this

    val chosen = version.copy(
        steps = if (sameNumbers) version.steps else RecipeText.withValues(version.steps, trial.values),
        original = version.original ?: version.steps.takeIf { !sameNumbers },
        archived = false,
    )
    val changes = Changes(formatter).between(version.steps, null, trial.values).joinToString(", ") { it.text }
    val what = if (otherVersion) "“${version.name}” is now the recipe" else "New amounts for the recipe"
    return copy(
        recipe = recipe.copy(currentVersionId = version.id),
        versions = versions.map { if (it.id == version.id) chosen else it },
        labNotes = labNotes + LabNote(
            recipeId = recipe.id,
            trialId = trialId,
            createdAt = now,
            by = DecidedBy.COOK,
            text = "You chose the run of ${trial.cookedAt.shortDay()}. $what" + (if (changes.isEmpty()) "." else ": $changes."),
            change = LabChange.RecipeImproved(version.id, before, trial.values, current?.id?.takeIf { otherVersion }, wasPutAway = version.archived),
        ),
    )
}

// ---------------------------------------------------------------- days

/** The same time of the day on another [day] (midnight UTC, the way date pickers count), but never in the future. */
internal fun Long.movedToDay(day: Long, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): Long {
    val date = Instant.ofEpochMilli(day).atZone(ZoneOffset.UTC).toLocalDate()
    val time = Instant.ofEpochMilli(this).atZone(zone).toLocalTime()
    return minOf(date.atTime(time).atZone(zone).toInstant().toEpochMilli(), now)
}

/** The day of a moment as midnight UTC, the way date pickers count. */
internal fun Long.pickerDay(zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** "12 Nov" */
internal fun Long.shortDay(): String = inWords("d MMM")

/** "Thu, 12 Nov 2026" */
internal fun Long.dayInFull(): String = inWords("EEE, d MMM yyyy")

private fun Long.inWords(pattern: String) =
    Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
