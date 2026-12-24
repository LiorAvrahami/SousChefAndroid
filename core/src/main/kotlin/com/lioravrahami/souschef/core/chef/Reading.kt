package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.RecipeText

/** Rated runs whose comment Sous Chef has not read yet. */
val RecipeDetails.unreadTrials: List<Trial> get() = doneTrials.filter { it.extra.readAt == null }

/** Identifies the wording of the current steps, whatever the numbers in them. */
fun RecipeDetails.stepsFingerprint(): String {
    val steps = current?.steps.orEmpty()
    val words = steps.joinToString("\n") { step ->
        when (step) {
            is Step.Text -> step.text.replace(NUMBER, "#")
            is Step.Wait -> "wait " + step.label
        }
    }
    return Integer.toHexString(words.hashCode()) + "-" + RecipeText.amounts(steps).size
}

private val NUMBER = Regex("""[\d.,/½¼¾⅓⅔⅛\s]+(?=\[)""")

/** Whether there is anything to ask Sous Chef about: a new or reworded recipe, or unread runs. */
val RecipeDetails.needsReading: Boolean
    get() = recipe.deletedAt == null && current?.steps?.isNotEmpty() == true &&
        (unreadTrials.isNotEmpty() || brain.studied != stepsFingerprint())
