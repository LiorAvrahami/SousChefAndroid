package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PastedTextTest {
    private fun steps(text: String) = RecipeText.parsePasted(text.trimIndent()).steps.map { step ->
        when (step) {
            is Step.Text -> step.text
            is Step.Wait -> "${step.label}: ${step.seconds} s"
        }
    }

    @Test
    fun aWholeWebPage() {
        val page = """
            # Best Banana Bread
            Prep time: 10 min
            Serves 8

            A lovely story about my grandmother.

            ## Ingredients
            - 3 ripe bananas
            - Pinch of salt
            * 1 1/2 cups all-purpose flour

            ## Instructions
            1. Preheat the oven to 350°F (175°C), and butter a pan.
            2. Mash the bananas with a fork until they are smooth. Stir in the salt and mix in the flour, gently.
            Step 3: Bake for 55 to 65 minutes.

            Tip: use very ripe bananas.

            ## Nutrition
            Fat: 10 g

            ## Notes
            - Freezes well.
        """
        assertEquals("Best Banana Bread", RecipeText.parsePasted(page.trimIndent()).name)
        assertEquals("use very ripe bananas.\nFreezes well.", RecipeText.parsePasted(page.trimIndent()).notes)
        assertEquals(
            listOf(
                "Get ready: 3[] ripe bananas", "Get ready: Pinch of salt", "Get ready: 1 1/2[cups] all-purpose flour",
                "Preheat the oven to 350[°F], and butter a pan.",
                "Mash the bananas with a fork until they are smooth.", "Stir in the salt and mix in the flour, gently.",
                "Bake for 60[minutes].",
            ),
            steps(page),
        )
    }

    /** Dropping a list the method does not fully repeat would lose amounts for good. */
    @Test
    fun onlyIngredientsTheMethodMeasuresAreLeftOut() {
        val recipe = """
            Pasta
            Ingredients:
            200 g pasta
            100 g butter
            50 g parmesan
            Method:
            Boil 200 g pasta.
            Add 1 cup of the pasta water and 50 g of the butter.
            Add the remaining 50 g butter and the parmesan.
        """
        assertEquals("Get ready: 50[g] parmesan", steps(recipe).first())
        assertEquals(4, steps(recipe).size)
    }

    @Test
    fun aParagraphBecomesOneStepPerSentence() = assertEquals(
        listOf("Mix 2[cups] flour with 2[tbsp] sugar.", "Knead for approx. 10[min].", "Let rest: 3600 s", "Bake at 200[°C] for 40[minutes]."),
        steps("Mix 2 cups flour with 2 tbsp. sugar. Knead for approx. 10 min. Let rest for 1 hour. Bake at 200C for 40 minutes."),
    )

    @Test
    fun numberingAndBulletsAreNoAmounts() = assertEquals(
        listOf("Boil 1.75[cups] water", "Stir", "Eat", "2[cups] flour", "1.5[cups] flour", "2.5[cups] milk", "Mix the rest."),
        steps(
            """
            - Boil 1.75[cups] water
            1. Stir
            (3) Eat
            - [ ] 2 cups flour
            1.5 cups flour
            2 - 3 cups milk
            Step 4
            Mix the rest.
            """,
        ),
    )

    @Test
    fun pureWaitsAreWaitsAndWorkIsNot() = assertEquals(
        listOf(
            "Refrigerate: 7200 s", "Leave the dough to rise: 5400 s", "Cover and let rest 1[hour]", "Let rise for 1[hour] or until doubled",
            "Put in the fridge for 1[hour]", "Bake for 20[minutes]",
        ),
        steps(
            """
            Refrigerate for 2 hours
            Leave the dough to rise for about 1 1/2 hours.
            Cover and let rest 1 hour
            Let rise for 1 hour or until doubled
            Put in the fridge for 1 hour
            Bake for 20 minutes
            """,
        ),
    )

    @Test
    fun titles() {
        fun name(vararg lines: String) = RecipeText.parsePasted(lines.joinToString("\n")).name
        assertEquals("Microwaved rice", name("Microwaved rice", "1 cup rice", "1.75 cups water"))
        assertEquals("Roast chicken", name("Roast chicken", "", "1 chicken", "2 tbsp oil"))
        assertEquals("grandma's soup", name("grandma's soup", "", "1. Boil water"))
        assertEquals("Pancakes", name("**Pancakes:**", "Mix", "Fry"))
        assertEquals("עוגה", name("עוגה", "מצרכים:", "2 כוסות קמח"))
        assertNull("the first step", name("Mix flour and water", "Bake"))
        assertNull("an ingredient", name("some olive oil", "1 cup rice"))
        assertNull(name("just one line"))
    }

    @Test
    fun subheadingsIntroduceTheNextStep() =
        assertEquals(listOf("Boil the pasta", "For the sauce: Melt 50[g] butter"), steps("Boil the pasta\nFor the sauce\nMelt 50 g butter"))

    /** Without a "Method" heading the first instruction tells where the ingredients end. */
    @Test
    fun ingredientsEndWhereTheWorkBegins() = assertEquals(
        listOf("Get ready: Dry yeast 7[g]", "Get ready: Brown sugar 20[g]", "Mix everything.", "Knead."),
        steps("Dough\nIngredients\nDry yeast 7 g\nBrown sugar 20 g\nMix everything.\nKnead."),
    )

    @Test
    fun listsInOneLine() = assertEquals(
        listOf("Get ready: 2[] eggs", "Get ready: 100[g] sugar", "Beat them.", "Bake 20[min]."),
        steps("Cake\nIngredients: 2 eggs, 100 g sugar\nMethod: Beat them. Bake 20 min."),
    )

    @Test
    fun nothingComesFromNothing() {
        listOf("", "  \n \n", "- \n1.\n").forEach { assertEquals(PastedRecipe(null, emptyList()), RecipeText.parsePasted(it)) }
    }
}
