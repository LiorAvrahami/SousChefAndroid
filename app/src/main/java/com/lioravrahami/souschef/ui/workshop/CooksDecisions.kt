package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.SameOven

/*
 * What the cook decides in the workshop. A decision of the cook stands: neither Sous Chef nor the app changes it again. Every one gets a
 * line in the notebook, from where it can be taken back. All functions return the same object when there is nothing to change.
 */

/** Experiments may ([on]) or may not change an amount; [name] is how the cook knows it. */
internal fun RecipeDetails.allowTweaks(knobId: String, on: Boolean, name: String, now: Long): RecipeDetails {
    val all = sameOven(knobId)
    if (all.isEmpty() || all.all { it.tuning } == on) return this
    val changed = withKnob(all[0], all[0].byCook().copy(tuning = on), "$name: ${if (on) "may change again" else "stays as it is"}.", now)
    // One place that is fixed holds the whole oven, so this matters only when it is set free.
    return if (on) changed.with(all.drop(1).filter { !it.tuning }.map { it.byCook().copy(tuning = true) }) else changed
}

/** The knob, and with an oven those of all the places in the text where it stands. */
private fun RecipeDetails.sameOven(knobId: String): List<Knob> {
    val amounts = RecipeText.amounts(current?.steps.orEmpty())
    val leaders = SameOven.leaders(amounts)
    val leader = amounts.firstOrNull { it.knobId == knobId }?.let { leaders[it.index] }
    return (listOf(knobId) + amounts.filter { leaders[it.index] == leader }.map { it.knobId }).distinct().mapNotNull(::knob)
}

private fun RecipeDetails.with(new: List<Knob>) =
    copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { old -> new.firstOrNull { it.id == old.id } ?: old })))

/**
 * Sets how far experiments may go with an amount; two nulls mean "as far as usual". [unit] is the one the cook has seen next to the
 * numbers, which is that of today's recipe unless it has changed in this very moment.
 */
internal fun RecipeDetails.limitTweaks(
    knobId: String,
    low: Double?,
    high: Double?,
    inWords: String,
    now: Long,
    unit: String? = unitToday(knobId),
): RecipeDetails {
    val old = knob(knobId) ?: return this
    val new = old.byCook().copy(unit = unit ?: old.unit, min = low, max = high)
    return if (new.unit == old.unit && low == old.min && high == old.max) this else withKnob(old, new, inWords, now)
}

private fun RecipeDetails.unitToday(knobId: String): String? =
    RecipeText.amounts(current?.steps.orEmpty()).firstOrNull { it.knobId == knobId }?.unit

/** The cook no longer minds: from now on Sous Chef may decide about this amount again. */
internal fun RecipeDetails.leaveToChef(knobId: String, name: String, now: Long): RecipeDetails {
    val mine = sameOven(knobId).filter { it.decidedBy == DecidedBy.COOK }.ifEmpty { return this }
    return withKnob(mine[0], mine[0].copy(decidedBy = DecidedBy.APP), "$name: Sous Chef may decide.", now)
        .with(mine.drop(1).map { it.copy(decidedBy = DecidedBy.APP) })
}

private fun Knob.byCook() = copy(decidedBy = DecidedBy.COOK, reason = "")

private fun RecipeDetails.withKnob(old: Knob, new: Knob, text: String, now: Long) = copy(
    recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { if (it.id == old.id) new else it })),
    labNotes = labNotes + LabNote(recipeId = recipe.id, createdAt = now, by = DecidedBy.COOK, text = text, change = LabChange.KnobChanged(old, new)),
)

/** Makes another version today's recipe. */
internal fun RecipeDetails.useVersion(versionId: String, now: Long): RecipeDetails {
    val version = version(versionId)?.takeIf { it.id != current?.id } ?: return this
    val numbers = RecipeText.values(version.steps)
    return copy(
        recipe = recipe.copy(currentVersionId = version.id),
        versions = versions.map { if (it.id == version.id) it.copy(archived = false) else it },
        labNotes = labNotes + LabNote(
            recipeId = recipe.id,
            createdAt = now,
            by = DecidedBy.COOK,
            text = "“${version.name}” is now your recipe.",
            change = LabChange.RecipeImproved(version.id, numbers, numbers, previousVersionId = current?.id, wasPutAway = version.archived),
        ),
    )
}

/** A version that is put [away] is kept, but never cooked as an experiment. Today's recipe cannot be put away. */
internal fun RecipeDetails.putAway(versionId: String, away: Boolean): RecipeDetails {
    val version = version(versionId)?.takeIf { it.archived != away && it.id != current?.id } ?: return this
    return copy(versions = versions.map { if (it.id == version.id) it.copy(archived = away) else it })
}

/** From now on the cook is also asked, after every meal, whether there was too little ([low]) or too much ([high]) of something. */
internal fun RecipeDetails.askAbout(low: String, high: String, now: Long): RecipeDetails {
    val (less, more) = listOf(low, high).map { it.trim().replaceFirstChar(Char::uppercase) }
    if (less.isEmpty() || more.isEmpty() || axes.any { it.lowLabel.equals(less, ignoreCase = true) && it.highLabel.equals(more, ignoreCase = true) }) return this
    val name = more.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), "_").trim('_').ifEmpty { "taste" }
    val id = (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "${name}_$it" }).first { id -> axes.none { it.id == id } }
    val axis = RatingAxis(id, less, more)
    return copy(
        recipe = recipe.copy(customAxes = recipe.customAxes + axis),
        labNotes = labNotes + LabNote(
            recipeId = recipe.id, createdAt = now, by = DecidedBy.COOK,
            text = "After a meal I also ask: “$less” or “$more”?", change = LabChange.AxisAdded(axis),
        ),
    )
}

/** Answers given so far stay with their runs. The question counts as taken back, so Sous Chef does not bring it up again. */
internal fun RecipeDetails.stopAskingAbout(axisId: String, now: Long): RecipeDetails {
    val axis = recipe.customAxes.firstOrNull { it.id == axisId } ?: return this
    return copy(
        recipe = recipe.copy(customAxes = recipe.customAxes - axis),
        labNotes = labNotes.map { if ((it.change as? LabChange.AxisAdded)?.axis?.id == axisId) it.copy(undone = true) else it } +
            LabNote(recipeId = recipe.id, createdAt = now, by = DecidedBy.COOK, text = "I no longer ask: “${axis.lowLabel}” or “${axis.highLabel}”?"),
    )
}
