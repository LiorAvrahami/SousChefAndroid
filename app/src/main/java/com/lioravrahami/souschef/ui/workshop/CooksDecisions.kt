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
    val old = knob(knobId)?.takeIf { SameOven.places(this, knobId).any { place -> knob(place)?.tuning != on } } ?: return this
    return withKnob(old, old.byCook().copy(tuning = on), "$name: ${if (on) "may change again" else "stays as it is"}.", now)
}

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
    val old = knob(knobId)?.takeIf { it.decidedBy == DecidedBy.COOK } ?: return this
    return withKnob(old, old.copy(decidedBy = DecidedBy.APP), "$name: Sous Chef may decide.", now)
}

private fun Knob.byCook() = copy(decidedBy = DecidedBy.COOK, reason = "")

/** An oven that stands in two places of the text is one oven, so a decision counts for both. */
private fun RecipeDetails.withKnob(old: Knob, new: Knob, text: String, now: Long) = copy(
    recipe = recipe.copy(brain = brain.copy(knobs = SameOven.decided(brain.knobs, new, SameOven.places(this, old.id)))),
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
