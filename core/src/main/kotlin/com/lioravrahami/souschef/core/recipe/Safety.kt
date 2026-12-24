package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.RecipeVersion

/**
 * Hard limits an experiment may never cross, no matter what the optimizer or the AI thinks:
 * cooking times and temperatures of steps where undercooking is dangerous (poultry, meat, fish, eggs, kidney beans ...)
 * are not reduced below what the cook originally wrote.
 */
object Safety {
    /** Lowest allowed value per amount index of [version] (unit as written), only for the amounts that have a limit. */
    fun floors(version: RecipeVersion): Map<Int, Double> = TODO()

    /** Why there is a floor, for the cook: "Chicken has to be cooked through". Null when there is none. */
    fun reason(version: RecipeVersion, amountIndex: Int): String? = TODO()
}
