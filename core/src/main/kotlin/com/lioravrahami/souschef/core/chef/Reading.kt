package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.Matter
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.RecipeText

/** Rated runs whose comment Sous Chef has not read yet. */
val RecipeDetails.unreadTrials: List<Trial> get() = doneTrials.filter { it.extra.readAt == null }

/** Identifies the wording of the current steps, whatever the numbers in them. */
fun RecipeDetails.stepsFingerprint(): String = current?.steps.orEmpty().fingerprint()

internal fun List<Step>.fingerprint(): String {
    val words = joinToString("\n") { step ->
        when (step) {
            is Step.Text -> step.text.replace(NUMBER, "#")
            is Step.Wait -> "wait " + step.label
        }
    }
    return Integer.toHexString(words.hashCode()) + "-" + RecipeText.amounts(this).size
}

private val NUMBER = Regex("""[\d.,/½¼¾⅓⅔⅛\s]+(?=\[)""")

/** Whether Sous Chef should be asked, because there is something it has not seen: a new or reworded recipe, or unread runs. */
val RecipeDetails.needsReading: Boolean get() = hasNews && brain.setAside?.covers(matter()) != true

/** The same, whether or not the app has given up asking about it. */
internal val RecipeDetails.hasNews: Boolean get() = isInUse && (unreadTrials.isNotEmpty() || !brain.hasSeen(stepsFingerprint()))

/** Nobody asks about something in the trash, or about a recipe without steps. */
internal val RecipeDetails.isInUse: Boolean get() = recipe.deletedAt == null && current?.steps?.isNotEmpty() == true

/** What a question that is asked right now would be about. */
fun RecipeDetails.matter() = Matter(stepsFingerprint(), unreadTrials.associate { it.id to it.mark })

/** Whether this question is about everything there is to ask about [recipe] right now. */
fun Errand.isAbout(recipe: RecipeDetails): Boolean = recipeId == recipe.recipe.id && matter?.covers(recipe.matter()) == true

/** Changes with the words of the comment. */
private val Trial.mark: Int get() = notes.trim().hashCode()

/** The runs of [matter] that still say what they said then. */
internal fun RecipeDetails.unchangedSince(matter: Matter): Set<String> =
    trials.filter { matter.comments[it.id] == it.mark }.mapTo(HashSet()) { it.id }

private fun Brain.hasSeen(steps: String): Boolean = steps == studied || steps in known

/** Sous Chef has answered a question about steps with the fingerprint [steps]; on the way it has seen the [others]. */
internal fun Brain.withStudied(steps: String, others: List<String>) = copy(
    studied = steps,
    known = (others + listOfNotNull(studied) + known).distinct().filter { it != steps }.take(MOST_KNOWN),
    setAside = null,
)

/** More wordings than anybody goes back to. */
private const val MOST_KNOWN = 20
