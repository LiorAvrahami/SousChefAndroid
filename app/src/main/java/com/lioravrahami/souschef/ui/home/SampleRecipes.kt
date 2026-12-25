package com.lioravrahami.souschef.ui.home

import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.data.RecipeRepository

/** The two recipes that came with the very first SousChef, to try the app with. */
object SampleRecipes {
    /** Returns the new recipes. */
    suspend fun add(repository: RecipeRepository): List<Recipe> = listOf(
        repository.create(
            "Nerve-calming jasmine tea",
            listOf(
                Step.Text("Boil 300[ml] water"),
                Step.Text("Add 1[tsp] jasmine leaves"),
                Step.Wait("Let it steep", 240),
                Step.Text("Now you have some hot leaf juice"),
            ),
        ),
        repository.create(
            "Microwaved Rice",
            listOf(
                Step.Text("Put 1[cups] rice into a bowl"),
                Step.Text("Add 1.75[cups] water"),
                Step.Text("Add 3[shakes] of salt and 1[spoon] of soup-powder"),
                Step.Text("Add some olive oil"),
                Step.Text("Put it in the microwave for 15[min]"),
                Step.Text("Fluff it with a fork"),
            ),
        ),
    )
}
