package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry

/**
 * How much things weigh, estimated by Sous Chef. An estimate counts for all recipes and goes before the built-in table, so one odd number
 * could spoil the whole cookbook. That is why only what [details] lacks is learned, and why every weight leaves a note with a way back.
 */
internal class WeightEstimates(private val details: RecipeDetails, private val formatter: AmountFormatter) {
    private val amounts = RecipeText.amounts(details.current?.steps.orEmpty())

    /** Whether the weight of [amount] is unknown and an estimate would help. It does not with "3 shakes". */
    fun isWanted(amount: Amount): Boolean = isUnknown(amount) && helps(IngredientFact(amount.name, gramsPerMl = 1.0, gramsPerPiece = 1.0), amount)

    /** The useful ones among [estimates], under the names the recipe uses. */
    fun useful(estimates: List<WeightEstimate>): List<WeightEstimate> = estimates.mapNotNull(::usefulPart).distinctBy { it.ingredient }

    private fun usefulPart(estimate: WeightEstimate): WeightEstimate? {
        val amount = amounts.firstOrNull { it.name.equals(estimate.ingredient.trim(), ignoreCase = true) && isUnknown(it) } ?: return null
        val name = amount.name.trim().lowercase()
        if (details.labNotes.any { it.undone && it.change == LabChange.WeightLearned(name) }) return null
        val known = formatter.pantry.find(amount.name)
        return listOfNotNull(
            estimate.gramsPerCup?.takeIf { known?.gramsPerMl == null }?.let { WeightEstimate(name, gramsPerCup = it) },
            estimate.gramsPerPiece?.takeIf { known?.gramsPerPiece == null }?.let { WeightEstimate(name, gramsPerPiece = it) },
        ).firstOrNull { helps(IngredientFact(name, it.gramsPerCup, it.gramsPerPiece), amount) }
    }

    private fun isUnknown(amount: Amount) =
        amount.kind == AmountKind.INGREDIENT && amount.name.isNotBlank() && formatter.view(amount.value, amount.unit, amount.name).grams == null

    private fun helps(fact: IngredientFact, amount: Amount) =
        AmountFormatter(Pantry(listOf(fact))).view(amount.value, amount.unit, amount.name).grams != null

    companion object {
        /** The recipe with a note for every one of the [weights] that were learned. */
        fun RecipeDetails.withWeights(weights: List<WeightEstimate>, trialId: String?, now: Long): RecipeDetails = copy(
            labNotes = labNotes + weights.mapIndexed { i, weight ->
                val grams = AmountFormatter.grams(weight.gramsPerCup ?: weight.gramsPerPiece ?: 0.0)
                val much = if (weight.gramsPerCup != null) "a cup of ${weight.ingredient}" else "one ${weight.ingredient}"
                LabNote(
                    recipeId = recipe.id, trialId = trialId, createdAt = now + i, by = DecidedBy.CHEF,
                    text = "I count $much as $grams.", change = LabChange.WeightLearned(weight.ingredient),
                )
            },
        )
    }
}
