package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.RecipeText

/*
 * What the cook decides in the workshop. A decision of the cook stands: neither Sous Chef nor the app changes it again. Every one gets a
 * line in the notebook, from where it can be taken back. All functions return the same object when there is nothing to change.
 */

/** Experiments may ([on]) or may not change an amount; [name] is how the cook knows it. */
internal fun RecipeDetails.allowTweaks(knobId: String, on: Boolean, name: String, now: Long): RecipeDetails {
    val old = knob(knobId)?.takeIf { it.tuning != on } ?: return this
    return withKnob(old, old.byCook().copy(tuning = on), "$name: ${if (on) "may change again" else "stays as it is"}.", now)
}

/** Sets how far experiments may go with an amount, in its own unit; two nulls mean "as far as usual". */
internal fun RecipeDetails.limitTweaks(knobId: String, low: Double?, high: Double?, inWords: String, now: Long): RecipeDetails {
    val old = knob(knobId)?.takeIf { it.min != low || it.max != high } ?: return this
    return withKnob(old, old.byCook().copy(min = low, max = high), inWords, now)
}

/** The cook no longer minds: from now on Sous Chef may decide about this amount again. */
internal fun RecipeDetails.leaveToChef(knobId: String, name: String, now: Long): RecipeDetails {
    val old = knob(knobId)?.takeIf { it.decidedBy == DecidedBy.COOK } ?: return this
    return withKnob(old, old.copy(decidedBy = DecidedBy.APP), "$name: Sous Chef may decide.", now)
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
            change = LabChange.RecipeImproved(version.id, numbers, numbers, previousVersionId = current?.id),
        ),
    )
}

/** A version that is put [away] is kept, but never cooked as an experiment. Today's recipe cannot be put away. */
internal fun RecipeDetails.putAway(versionId: String, away: Boolean): RecipeDetails {
    val version = version(versionId)?.takeIf { it.archived != away && it.id != current?.id } ?: return this
    return copy(versions = versions.map { if (it.id == version.id) it.copy(archived = away) else it })
}
