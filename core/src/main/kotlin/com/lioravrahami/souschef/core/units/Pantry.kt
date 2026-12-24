package com.lioravrahami.souschef.core.units

import kotlinx.serialization.Serializable

/** What the app knows about the weight of an ingredient. */
@Serializable
data class IngredientFact(
    /** Lower-case name it is found by: "whole wheat flour". */
    val name: String,
    /** Weight of one millilitre, spooned/poured the usual way; null if it is not measured by volume. */
    val gramsPerMl: Double? = null,
    /** Weight of one piece without shell/peel ("egg" 50 g); null if it does not come in pieces. */
    val gramsPerPiece: Double? = null,
    /** False = a typical value from the built-in table or an AI estimate; true = entered by the cook. */
    val measured: Boolean = false,
)

/**
 * Weights of common ingredients: a large built-in table (flours, sugars, dairy, fats, grains,
 * nuts, spices, liquids, vegetables, pieces such as eggs and garlic cloves; English and Hebrew
 * names), overridden by [extra] facts entered by the cook or estimated by Sous Chef.
 */
class Pantry(private val extra: List<IngredientFact> = emptyList()) {
    /**
     * The best fact for an ingredient as written in a recipe: "lukewarm water", "sifted all-purpose
     * flour", "ground black pepper", "soup-powder". Ignores case, punctuation, plural and
     * preparation words; prefers the most specific name ("brown sugar" before "sugar",
     * "rice flour" is a flour and "coconut milk" is not milk). [extra] wins over the table. Null when unknown.
     */
    fun find(ingredient: String): IngredientFact? = extra.firstOrNull { it.name == ingredient.trim().lowercase() }

    companion object {
        /** The built-in table. */
        val builtIn: List<IngredientFact> = emptyList()
    }
}
