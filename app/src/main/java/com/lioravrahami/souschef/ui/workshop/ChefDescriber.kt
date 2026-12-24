package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandState
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.isAbout
import com.lioravrahami.souschef.core.chef.willBeRepeated
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import com.lioravrahami.souschef.ui.rate.outcome

/**
 * What the page of a [recipe] says about Sous Chef. [errand] is the last question about it that was not (usefully) answered, [problem] why Sous
 * Chef could not be asked the last time, whatever it was about. [isAsking]: "think again" was pressed, but the question is not on its way yet.
 */
internal fun describeChef(
    recipe: RecipeDetails?,
    errand: Errand?,
    choices: Choices,
    problem: LlmException?,
    isAsking: Boolean = false,
    isOfferHidden: Boolean = false,
): ChefState = when {
    // Nobody is thinking then, whatever was asked before.
    !choices.brainConnected -> ChefState(offerClaude = choices.brain != BrainKind.OFF && !isOfferHidden)
    errand?.isOpen == true -> ChefState(connected = true, thinking = Thinking(errand.inWords(recipe), errand.watchUrl))
    isAsking -> ChefState(connected = true, thinking = Thinking("Asking Sous Chef …", watchUrl = null))
    // When something new has happened since, the old question does not matter any more.
    errand != null && recipe != null && errand.isAbout(recipe) -> errand.inTrouble()
    else -> ChefState(connected = true, problem = problem?.message, needsSettings = problem?.retryLater == false)
}

private fun Errand.inWords(recipe: RecipeDetails?): String {
    val comments = trialIds.count { recipe?.trial(it)?.notes?.isNotBlank() == true }
    return when {
        comments == 1 -> "Sous Chef is reading your comment …"
        comments > 1 -> "Sous Chef is reading your comments …"
        trialIds.isNotEmpty() -> "Sous Chef is looking at your last run …"
        else -> "Sous Chef is thinking about this recipe …"
    }
}

private fun Errand.inTrouble(): ChefState {
    // When nothing comes back at all, something may be wrong with the task.
    val isSilent = state == ErrandState.OVERDUE && tries > 0
    val wayOut = when {
        willBeRepeated -> ""
        isSilent -> " Ask again with the button above, or look into the settings."
        else -> " Ask again with the button above."
    }
    return ChefState(connected = true, problem = outcome() + wayOut, watchUrl = watchUrl, needsSettings = isSilent)
}
