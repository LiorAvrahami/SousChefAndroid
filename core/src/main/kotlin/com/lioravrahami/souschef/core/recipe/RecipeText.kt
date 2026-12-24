package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step

/**
 * Everything that knows how numbers live inside recipe text: `Add 1.75[cups] of water`.
 *
 * Accepted numbers: `1.75`, `1,5` (decimal comma), `1,000`, `1/2`, `1 1/2`, `½`, `1½`, `1 ½`.
 */
object RecipeText {
    /** All amounts of [steps] in order. The one place that defines the order of `Trial.values`. */
    fun amounts(steps: List<Step>): List<Amount> = TODO()

    /** The numbers written in the steps. */
    fun values(steps: List<Step>): List<Double> = amounts(steps).map { it.value }

    /** The steps with [values] written into them (unit text and everything else untouched). Requires matching sizes. */
    fun withValues(steps: List<Step>, values: List<Double>): List<Step> = TODO()

    /**
     * Puts brackets around the units of amounts typed the normal way, so nobody has to know the
     * bracket syntax: "Add 2 cups flour, ½ tsp salt and bake 20 minutes at 180C" becomes
     * "Add 2[cups] flour, 1/2[tsp] salt and bake 20[minutes] at 180[°C]".
     *
     * Existing brackets stay as they are (idempotent). Counts of things that come in pieces get
     * empty brackets ("3 eggs" -> "3[] eggs"). A range becomes its middle ("2-3 cups" -> "2.5[cups]").
     * Numbers that are no amounts stay alone: "step 2", "24 cm pan", "500 W", "1st", "2%".
     */
    fun bracket(text: String): String = TODO()

    /** One step as plain readable text with [values] (null = as written): "Add 1¾ cups of water". */
    fun plain(step: Step, stepIndex: Int, amounts: List<Amount>, values: List<Double>? = null): String = TODO()

    /** Parses any accepted number spelling, null for anything else. */
    fun parseNumber(text: String): Double? = TODO()

    /** The number as it is written into a step's text: "1.75", "440", "0.33" (at most 3 significant decimals). */
    fun writeNumber(value: Double): String = TODO()

    /**
     * Turns a recipe pasted from anywhere (web page, chat, notes) into steps, without AI:
     * one step per line or per list item, bullets and numbering removed, units bracketed, a long
     * paragraph split into sentences, "Let it rest for 30 minutes" recognised as a wait. A first line
     * that looks like a title becomes the name; an "Ingredients" list becomes one "Get ready" step per
     * line only when the method does not mention amounts itself.
     */
    fun parsePasted(text: String): PastedRecipe = TODO()
}

/** Result of reading a pasted recipe. */
data class PastedRecipe(val name: String?, val steps: List<Step>, val notes: String = "")
