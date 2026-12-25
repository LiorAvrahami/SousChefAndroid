package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.RecipeText

/**
 * Which runs say something about the recipe as it is usually cooked. Rice for three needs more time than rice for one, although
 * every amount was right. So as soon as a recipe has a time or a temperature, a run with a much bigger or smaller batch than
 * usual teaches nothing about it. A salad dressing does not care.
 */
class Batches(details: RecipeDetails) {
    private val rated = details.doneTrials.filter { it.extra.trust > 0 }
    private val caring = details.versions
        .filter { v -> RecipeText.amounts(v.steps).any { it.kind != AmountKind.INGREDIENT } }.map { it.id }.toSet()

    /** One batch, as the recipe is written, unless the cook practically always makes another one. */
    private val usual: Double = rated.groupingBy { it.scale }.eachCount().maxByOrNull { it.value }
        ?.takeIf { (_, times) -> times >= 3 * rated.count { it.scale in ALIKE } }?.key ?: 1.0

    fun isUsual(run: Trial): Boolean = isUsual(run.versionId, run.scale)

    fun isUsual(versionId: String, scale: Double): Boolean = versionId !in caring || scale / usual in ALIKE

    private companion object {
        val ALIKE = 0.74..1.35
    }
}
