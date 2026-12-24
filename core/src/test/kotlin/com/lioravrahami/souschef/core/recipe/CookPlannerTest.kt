package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CookPlannerTest {
    /** Weights are tested elsewhere; these two win over whatever the built-in table says. */
    private val formatter =
        AmountFormatter(Pantry(listOf(IngredientFact("water", gramsPerMl = 1.0), IngredientFact("sugar", gramsPerMl = 0.8))))

    private fun plan(vararg steps: Step, values: List<Double>? = null, scale: Double = 1.0) =
        CookPlanner.plan(steps.toList(), values, scale, formatter)

    private fun page(text: String, values: List<Double>? = null, scale: Double = 1.0) =
        plan(Step.Text(text), values = values, scale = scale).pages.first() as CookPage.Do

    private fun waits(vararg steps: Step) = plan(*steps).pages.filterIsInstance<CookPage.Wait>().map { it.label to it.seconds }

    // ---------------------------------------------------------------- sentences

    /** What remains of a sentence and what is on the cards: name and amount as written. */
    private fun checkSentences(vararg cases: Triple<String, String, List<String>>) = cases.forEach { (text, sentence, cards) ->
        val page = page(text)
        assertEquals(text, sentence, page.plainText)
        assertEquals(text, cards, page.cards.map { "${it.name} ${it.view.written}" })
    }

    @Test
    fun sentencesReadNaturallyWithoutTheirAmounts() = checkSentences(
        Triple("Whisk 2[] eggs with 100[ml] milk and a pinch of salt", "Whisk eggs with milk and a pinch of salt", listOf("eggs 2", "milk 100 ml")),
        Triple("1[cups] rice", "Rice", listOf("rice 1 cup")),
        Triple("Fold in the remaining 50[g] sugar", "Fold in the remaining sugar", listOf("sugar 50 g")),
        Triple(
            "Add 200[g] flour, 100[g] sugar and 5[g] baking powder, then mix", "Add flour, sugar and baking powder, then mix",
            listOf("flour 200 g", "sugar 100 g", "baking powder 5 g"),
        ),
        Triple("Pour 2[tbsp] oil into a hot pan", "Pour oil into a hot pan", listOf("oil 2 tbsp")),
        Triple("Dissolve 10[g] of yeast in 100[ml] of warm water", "Dissolve yeast in warm water", listOf("yeast 10 g", "warm water 100 ml")),
        Triple("3[eggs], beaten", "Eggs, beaten", listOf("eggs 3")),
        Triple("Boil water. 200[g] pasta, then salt.", "Boil water. Pasta, then salt.", listOf("pasta 200 g")),
        Triple("Add a 250[g] aubergine", "Add an aubergine", listOf("aubergine 250 g")),
        Triple("Add an 8[oz] steak", "Add a steak", listOf("steak 8 oz")),
        Triple("להוסיף 2[כוסות] קמח ו-3[כפות] סוכר", "להוסיף קמח וסוכר", listOf("קמח 2 cups", "סוכר 3 tbsp")),
    )

    @Test
    fun amountsBehindTheirNameLeaveNoHoles() = checkSentences(
        Triple("Water: 1.75[cups]", "Water", listOf("water 1¾ cups")),
        Triple("Flour - 300[g], sifted", "Flour, sifted", listOf("flour 300 g")),
        Triple("Add the flour (300[g]) and salt (about 2[tsp])", "Add the flour and salt", listOf("flour 300 g", "salt 2 tsp")),
        Triple("Add the butter (100[g], softened)", "Add the butter (softened)", listOf("butter 100 g")),
        Triple("1 can (400[g]) tomatoes", "1 can tomatoes", listOf("tomatoes 400 g")),
    )

    /** Without the number these would sound odd or say something else. */
    @Test
    fun aSentenceKeepsTheNumbersItNeeds() = checkSentences(
        Triple("Add another 100[g] flour", "Add another 100 g flour", listOf("flour 100 g")),
        Triple("Add about 2[tbsp] oil", "Add about 2 tbsp oil", listOf("oil 2 tbsp")),
        Triple("Add 2[tbsp] of the sugar", "Add 2 tbsp of the sugar", listOf("sugar 2 tbsp")),
        Triple("Add 1[tsp] each of salt and pepper", "Add 1 tsp each of salt and pepper", listOf("salt 1 tsp")),
        Triple("Peel 1[] onion", "Peel 1 onion", listOf("onion 1")),
        Triple("Chop 0.5[] onion", "Chop ½ onion", listOf("onion ½")),
        Triple("Add 2[] cloves garlic", "Add 2 cloves garlic", listOf("cloves garlic 2")),
        Triple("Add 1[cup] and 2[tbsp] of milk", "Add 1 cup and 2 tbsp of milk", listOf("milk 2 tbsp")),
        Triple("2-3[cups] flour", "2-3 cups flour", listOf("flour 3 cups")),
    )

    @Test
    fun numbersThatAreNoIngredientsStayWithoutACard() = checkSentences(
        Triple("Cut 300[g] of chicken into 2[cm] cubes", "Cut chicken into 2 cm cubes", listOf("chicken 300 g")),
        Triple("Divide the dough into 4[] balls", "Divide the dough into 4 balls", emptyList()),
        Triple("Microwave at 500[W] for 3[min]", "Microwave at 500 W for 3 min", emptyList()),
        Triple("Reduce the sauce to 200[ml]", "Reduce the sauce to 200 ml", emptyList()),
        Triple("Shape into balls (about 85[g] each)", "Shape into balls (about 85 g each)", emptyList()),
    )

    @Test
    fun strayMarksInCopiedTextDoNoHarm() {
        assertEquals("Add rice and bake 5 min", page("Add 1[cup] rice \uFFFC and bake 5[min]").plainText)
    }

    // ---------------------------------------------------------------- this run, this batch

    @Test
    fun changedNumbersInTheSentenceAreMarked() {
        val pieces = page("Bake at 180[°C] for 20[min]", values = listOf(180.0, 18.0)).text.filter { it.strong }
        assertEquals(listOf(TextPiece("180 °C", strong = true), TextPiece("18 min", strong = true, changed = true)), pieces)
    }

    @Test
    fun aBatchGrowsIngredientsOnly() {
        val page = page("Cut 300[g] chicken into 2[cm] cubes, add 1[] egg and fry 5[min]", scale = 2.0)
        assertEquals("Cut chicken into 2 cm cubes, add egg and fry 5 min", page.plainText)
        assertEquals(listOf("600 g", "2"), page.cards.map { it.view.written })
        assertEquals("Make 8 balls of 85 g each", page("Make 4[] balls of 85[g] each", scale = 2.0).plainText)
    }

    @Test
    fun aDifferenceNobodyCanSeeIsNoDifference() {
        assertNull("1.8125 cups are written as 1.813", page("1.813[cups] flour", values = listOf(1.8125)).cards.single().usual)
        assertNull("both are 5 cups", page("5[cups] grandma's mix", values = listOf(5.0625)).cards.single().usual)
    }

    @Test
    fun valuesOfAnotherVersionAreNotCooked() {
        assertEquals("100 g", page("100[g] flour", values = listOf(500.0, 3.0)).cards.single().view.primary)
        assertEquals("100 g", page("100[g] flour", values = listOf(Double.NaN)).cards.single().view.primary)
        assertEquals("100 g", page("100[g] flour", scale = Double.NaN).cards.single().view.primary)
    }

    // ---------------------------------------------------------------- waits

    @Test
    fun labelsSayWhatIsGoingOn() {
        val expected = mapOf(
            "Bake the cake at 180[°C] for 40[min]" to "Bake the cake",
            "Rest the dough for 30[min]" to "Rest the dough",
            "Cover and let the dough rise in a warm place for 1[hour]" to "Let the dough rise",
            "Add the onions and fry for 5[min]" to "Fry",
            "Boil 6[] eggs for 7[min]" to "Boil eggs",
            "Cook, stirring, for 5[min]" to "Cook",
            "Bring to a boil and simmer 10[min]" to "Simmer",
            "Set aside for 10[min]" to "Set aside",
            "15[minuets] in the microwave" to "Microwave",
            "Put it in the fridge for 1[hour]" to "Fridge",
            "Leave the pan on the heat for 5[min]" to "Leave the pan",
            "Put the bread in the oven. 40[min]." to "Oven",
            "20[min] at 180[°C]" to "Bake",
            "Pasta 10[min], drain" to "Pasta",
            "Move to a rack to cool for at least 10[min]" to "Cool",
            "Roast the marinated boneless chicken thighs for 1[hour]" to "Roast",
            "להתפיח את הבצק במשך 1[שעה]" to "להתפיח את הבצק",
            "מחממים שמן במחבת ומטגנים את הבצל 10[דקות]" to "מטגנים את הבצל",
            "10[min]" to "Wait",
        )
        expected.forEach { (text, label) -> assertEquals(text, label, waits(Step.Text(text)).single().first) }
    }

    @Test
    fun timesThatSayWhenStartNoTimer() = listOf(
        "Stir every 5[min]", "After 5[min] add the garlic", "After about 5[min], stir", "In the last 5[min] add the cheese",
        "Add the herbs 5[min] before the end", "Serve within 5[min]", "לערבב כל 5[דקות]", "Bake for 0[min]",
    ).forEach { assertEquals(it, emptyList<Any>(), waits(Step.Text(it))) }

    @Test
    fun everyDurationGetsItsTimer() = assertEquals(
        listOf("Whisk" to 120, "Rest" to 600, "Bake" to 5400),
        waits(Step.Text("Whisk for 2[min], then rest for 10[min] and bake for 1.5[hours]")),
    )

    @Test
    fun aWaitStepBehindTheSameTimeIsTheTimer() {
        assertEquals(listOf("In the oven" to 1200), waits(Step.Text("Bake for 20[min]"), Step.Wait("in the oven", 1200)))
        assertEquals(listOf("Bake" to 1200, "Cool" to 600), waits(Step.Text("Bake for 20[min]"), Step.Wait("Cool", 600)))
        assertEquals(
            "only the last one is meant", listOf("Bake" to 600, "Oven off" to 600),
            waits(Step.Text("Bake 10[min], turn, bake 10[min]"), Step.Wait("Oven off", 600)),
        )
    }

    @Test
    fun aWaitWithoutALabelIsAboutTheStepBefore() {
        assertEquals(listOf("Let it rise" to 3600), waits(Step.Text("Cover the dough and let it rise"), Step.Wait(seconds = 3600)))
        assertEquals(listOf("Wait" to 60), waits(Step.Wait(seconds = 60)))
    }

    @Test
    fun keysAreStableAndEmptyStepsAreSkipped() {
        val plan = plan(Step.Text("Fry 5[min], then bake 10[min]"), Step.Text("  "), Step.Wait("Rest", 60), Step.Text("Eat"))
        assertEquals(listOf("do-0", "wait-0-0", "wait-0-1", "wait-2-0", "do-3"), plan.pages.map { it.key })
        assertTrue(CookPlanner.plan(emptyList()).pages.isEmpty())
    }

    // ---------------------------------------------------------------- gather

    private fun gathered(vararg texts: String) = plan(*texts.map { Step.Text(it) }.toTypedArray()).gather.map { "${it.name} ${it.view.written}" }

    @Test
    fun equalIngredientsAreAddedUp() {
        assertEquals(listOf("water 2 cups"), gathered("Add 1[cup] lukewarm water", "Add 240[g] water"))
        assertEquals("needs the weight of a spoonful", listOf("sugar 112 g"), gathered("Add 100[g] sugar", "Add 1[tbsp] sugar"))
        assertEquals(listOf("eggs 3"), gathered("Beat 1[] egg", "Add 2[] eggs"))
        assertEquals("nobody knows how much a shake is", listOf("salt 3 shakes", "salt 1 tsp"), gathered("3[shakes] of salt", "1[tsp] salt"))
        assertEquals("not the same thing", listOf("rice 1 cup", "rice vinegar 1 tbsp"), gathered("1[cup] rice", "1[tbsp] rice vinegar"))
    }

    @Test
    fun whatIsTakenFromSomethingIsNotCountedTwice() =
        assertEquals(listOf("flour 500 g"), gathered("Weigh 500[g] flour", "Add 100[g] of the flour", "Put 2[tbsp] of the mixture on a plate"))

    @Test
    fun sumsKnowWhatIsUsual() {
        val steps = arrayOf(Step.Text("100[g] sugar"), Step.Text("50[g] sugar"))
        val sum = plan(*steps, values = listOf(100.0, 60.0), scale = 2.0).gather.single()
        assertNull(sum.amountIndex)
        assertEquals("320 g", sum.view.primary)
        assertEquals("300 g", sum.usual!!.primary)
        assertNull(plan(*steps, scale = 2.0).gather.single().usual)
    }
}
