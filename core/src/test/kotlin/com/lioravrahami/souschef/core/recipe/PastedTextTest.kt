package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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
                "Preheat the oven to 175[°C], and butter a pan.",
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

    /** The lines of the [list] that stay in front of the [method]. */
    private fun kept(list: String, method: String): List<String> =
        steps("Dish\nIngredients\n$list\nMethod\n$method").filter { it.startsWith(GetReady.PREFIX) }
            .map { it.removePrefix(GetReady.PREFIX).replace(Regex("""\[([^\]]*)]""")) { unit -> " ${unit.groupValues[1]}".trimEnd() } }

    /** What the method measures is one ingredient of the list, the one that is called like that, not everything with that word in it. */
    @Test
    fun aMeasuredAmountCountsForOneIngredientOnly() = listOf(
        Triple("1 tbsp sesame oil\n3 tbsp oil", "Fry it in 3 tbsp oil.", "1 tbsp sesame oil"),
        Triple("1 litre chicken stock\n200 g chicken", "Fry 200 g chicken.", "1 litre chicken stock"),
        Triple("2 tbsp rice vinegar\n300 g rice", "Boil 300 g rice.", "2 tbsp rice vinegar"),
        Triple("1 tbsp vanilla sugar\n100 g sugar", "Beat in 100 g sugar.", "1 tbsp vanilla sugar"),
        Triple("400 ml coconut milk\n100 ml milk", "Pour in 100 ml milk.", "400 ml coconut milk"),
        Triple("2 tbsp peanut butter\n50 g butter", "Melt 50 g butter.", "2 tbsp peanut butter"),
        Triple("2 red onions\n1 onion", "Fry 1 onion.", "2 red onions"),
        Triple("100 g tomatoes", "Stir in 100 g tomato paste.", "100 g tomatoes"),
        Triple("100 g all-purpose flour", "Fold in 100 g almond flour.", "100 g all-purpose flour"),
        // the whole name, wherever it stands
        Triple("3 tbsp oil\n1 tbsp sesame oil", "Drizzle with 1 tbsp sesame oil.", "3 tbsp oil"),
        Triple("כף שמן שומשום\n3 כפות שמן", "מטגנים ב-3 כפות שמן.", "1 כף שמן שומשום"),
        Triple("ליטר ציר עוף\n500 גרם עוף", "מטגנים 500 גרם עוף.", "1 ליטר ציר עוף"),
        Triple("2 כפות חומץ אורז\n2 כוסות אורז", "מבשלים 2 כוסות אורז.", "2 כפות חומץ אורז"),
        Triple("כפית סוכר וניל\nכוס סוכר", "מוסיפים כוס סוכר.", "1 כפית סוכר וניל"),
        Triple("חבילה אבקת סוכר\n100 גרם סוכר", "מוסיפים 100 גרם סוכר.", "1 חבילה אבקת סוכר"),
    ).forEach { (list, method, kept) -> assertEquals("$list | $method", listOf(kept), kept(list, method)) }

    /** Reading an amount twice is a nuisance, losing one ruins the dinner. */
    @Test
    fun inDoubtTheIngredientStays() {
        // less than the list has
        assertEquals(listOf("200 g sugar"), kept("200 g sugar", "Beat in 150 g sugar."))
        assertEquals(listOf("6 tbsp oil"), kept("6 tbsp oil", "Fry it in 2 tbsp of the oil. Later add more oil."))
        // nobody can tell how much that is
        assertEquals(listOf("2 onions"), kept("2 onions", "Fry 200 g onion rings."))
        assertEquals(listOf("1 bunch parsley"), kept("1 bunch parsley", "Stir in 2 tbsp parsley."))
        // which butter?
        assertEquals(listOf("100 g butter", "50 g butter"), kept("100 g butter\n50 g butter", "Melt 100 g butter. Add the butter."))
        // half of the line
        assertEquals(listOf("100 g sugar and 1 egg"), kept("100 g sugar and 1 egg", "Beat in 100 g sugar."))
    }

    @Test
    fun whatTheMethodMeasuresCompletelyIsNotRepeated() {
        assertEquals(emptyList<String>(), kept("200 g sugar", "Beat in 150 g sugar. Sprinkle with the remaining 50 g sugar."))
        assertEquals("in other units", emptyList<String>(), kept("0.5 kg flour\n240 ml water", "Knead 500 g flour with 1 cup water."))
        assertEquals("with less detail", emptyList<String>(), kept("3 ripe bananas, mashed\nSalt", "Stir 3 bananas and salt."))
        assertEquals(emptyList<String>(), kept("200 g plain flour\n1 tsp vanilla extract", "Mix 200 g flour with 1 tsp vanilla."))
        assertEquals(emptyList<String>(), kept("חצי קילו קמח\n3 ביצים גדולות", "לשים 500 גרם קמח עם 3 ביצים."))
        assertEquals("no amounts in the method", listOf("200 g sugar", "Salt"), kept("200 g sugar\nSalt", "Mix sugar and salt."))
    }

    /** "Can of beans" is an amount on a list, although nobody wrote a number. */
    @Test
    fun aPackageOnTheListIsOne() = mapOf(
        "Can of beans, drained" to "1[] can of beans, drained", "Small tin of tomato paste" to "1[] small tin of tomato paste",
        "Thumb-sized piece of ginger" to "1[] thumb-sized piece of ginger", "Cup of flour" to "1[cup] of flour",
        "A bunch of parsley" to "1[] bunch of parsley", "Can of beans (400 g)" to "Can of beans (400[g])",
        "Pinch of salt" to "Pinch of salt", "Cream of tartar" to "Cream of tartar", "Bay leaves" to "Bay leaves",
        "שקית אבקת אפייה" to "1[] שקית אבקת אפייה", "חבילת חמאה" to "1[] חבילת חמאה", "ליטר חלב" to "1[ליטר] חלב",
        "קילו וחצי קמח" to "1.5[קילו] קמח", "עלי דפנה" to "עלי דפנה", "קמצוץ מלח" to "קמצוץ מלח",
    ).forEach { (line, step) -> assertEquals(GetReady.PREFIX + step, steps("Dish\nIngredients\n$line\nMethod\nMix.").first()) }

    /** American pages say it in °C once, but the oven is mentioned twice. */
    @Test
    fun theOvenIsInCelsiusEverywhereIfThePageKnowsHowMuchThatIs() {
        assertEquals(
            listOf("Heat the oven to 175[°C].", "Mix.", "Bake at 175[°C] for 20[min]."),
            steps("Heat the oven to 350°F (175°C).\nMix.\nBake at 350°F for 20 min."),
        )
        assertEquals("nobody said it", listOf("Heat the oven to 350[°F].", "Mix."), steps("Heat the oven to 350°F.\nMix."))
    }

    /** People who send a recipe do not write "Ingredients" above the list. */
    @Test
    fun aListNeedsNoHeading() {
        assertEquals(
            listOf("Get ready: 2[cups] rice", "Get ready: 3[cups] water", "Get ready: 1[tsp] salt", "Boil the water, add the rice."),
            steps("Rice\n\n2 cups rice\n3 cups water\n1 tsp salt\n\nBoil the water, add the rice."),
        )
        assertEquals(
            listOf("Get ready: 2[כוסות] קמח", "Get ready: 1[כוס] מים", "Get ready: 1[כפית] מלח", "לשים את הקמח עם המים והמלח."),
            steps("פיתות\n2 כוסות קמח\nכוס מים\nכפית מלח\nלשים את הקמח עם המים והמלח."),
        )
        // not every method begins with an order
        assertEquals(
            listOf("Get ready: 2[cups] flour", "Get ready: 3[] bananas", "Get ready: Butter, cut into cubes", "In a bowl, mix them all."),
            steps("Muffins\n2 cups flour\n3 bananas\nButter, cut into cubes\nIn a bowl, mix them all."),
        )
        // steps with amounts are no list
        assertEquals(listOf("2[cups] water, boil", "1[cup] rice in, 20[min]"), steps("2 cups water, boil\n1 cup rice in, 20 min"))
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

    /** Notes and chats have no title. Losing their first step without a word would be worse than no name. */
    @Test
    fun aFirstStepIsNoTitle() {
        for (first in listOf(
            "In a large bowl mix the dry things", "First, boil the water", "For the dough, mix flour and water", "Butter the tin", "Oil the pan",
            "With a mixer, beat butter and sugar", "Gently fold in the egg whites", "בקערה גדולה מערבבים קמח ומים",
        )) {
            val recipe = RecipeText.parsePasted("$first\nAdd 2 eggs and 1 cup milk\nFry in butter")
            assertNull(first, recipe.name)
            assertEquals(first, 3, recipe.steps.size)
        }
        for (title in listOf("Mom's chicken soup", "Butter chicken", "Rice in the microwave", "עוגת שוקולד")) {
            val recipe = RecipeText.parsePasted("$title\nMix 200 g flour with 2 eggs\nBake for 20 min")
            assertEquals(title, recipe.name)
            assertTrue("nothing but its place says so", recipe.nameIsGuess)
        }
        assertFalse(RecipeText.parsePasted("Butter chicken\nIngredients\n1 chicken\nMethod\nFry it").nameIsGuess)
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
    fun headingsInHebrew() = listOf(
        "מצרכים" to "אופן ההכנה", "המצרכים:" to "הכנה:", "החומרים (ל-4 מנות):" to "ההכנה", "מה צריך?" to "מה עושים?",
        "מרכיבים" to "איך מכינים?",
    ).forEach { (ingredients, method) ->
        val recipe = "חביתה\n$ingredients\n(מספיק ל-2)\n2 ביצים\n$method\nטורפים."
        assertEquals(ingredients, listOf("Get ready: 2[] ביצים", "טורפים."), steps(recipe))
    }

    /** The name of a part is no ingredient, with or without a colon. */
    @Test
    fun partsOfTheList() {
        val steps = listOf("Get ready: 2[cups] flour", "Get ready: 1[cup] jam", "Mix.")
        assertEquals(steps, steps("Cake\nIngredients\nDough\n2 cups flour\nFilling:\n1 cup jam\nMethod\nMix."))
        assertEquals(steps, steps("Cake\nIngredients\nFor the dough\n2 cups flour\nלמילוי\n1 cup jam\nMethod\nMix."))
    }

    @Test
    fun tables() = assertEquals(
        listOf("Get ready: 2[cups] flour", "Get ready: Milk 1[cup]", "Mix."),
        steps("Dough\nIngredients\n|---|---|\n| 2 cups | flour |\n| Milk | 1 cup |\nMethod\nMix."),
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
