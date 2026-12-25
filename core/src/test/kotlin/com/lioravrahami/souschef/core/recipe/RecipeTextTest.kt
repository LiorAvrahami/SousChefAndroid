package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RecipeTextTest {
    private fun amounts(text: String) = RecipeText.amounts(listOf(Step.Text(text)))

    // ---------------------------------------------------------------- numbers

    @Test
    fun oddNumbersDoNotBreakAnything() {
        assertEquals("a typo, not infinity", 1.0, RecipeText.parseNumber("1/0")!!, 1e-9)
        assertEquals(0.5, RecipeText.parseNumber(".5")!!, 1e-9)
        assertEquals("fraction slash of web pages", 0.5, RecipeText.parseNumber("1\u20442")!!, 1e-9)
        assertEquals("non-breaking space", 1.5, RecipeText.parseNumber("1\u00A01/2")!!, 1e-9)
        listOf("", " ", "NaN", "1e5", "1d", "-3", "1.2.3", "½½", "9".repeat(400)).forEach { assertNull(it, RecipeText.parseNumber(it)) }
        assertEquals("a number nobody can measure is no amount", emptyList<Amount>(), amounts("9".repeat(400) + "[g] flour"))
    }

    @Test
    fun numbersAreWrittenShortAndPlain() {
        val expected = mapOf(
            1.75 to "1.75", 440.0 to "440", 0.33 to "0.33", 1 / 3.0 to "0.333", 1.8125 to "1.813", 1 / 48.0 to "0.0208",
            2.0 to "2", 0.0 to "0", 1e12 to "1000000000000", 1000.0 to "1000", Double.NaN to "0",
        )
        expected.forEach { (value, text) -> assertEquals(text, RecipeText.writeNumber(value)) }
    }

    // ---------------------------------------------------------------- amounts

    /** Values of old runs are stored by position, so the count and order of amounts must never change. */
    @Test
    fun recipesOfTheOldAppReadTheSame() {
        val expected = mapOf(
            "Add 1.75[cups] water and 3 [shakes] of salt" to listOf(1.75, 3.0),
            "Stir in 1,5[spoons] of soup powder" to listOf(1.5),
            "2 1/4[tsp] yeast, then 3[eggs]" to listOf(2.25, 3.0),
            "1,000[g] potatoes" to listOf(1000.0),
            "12,500.5[g] of something huge" to listOf(12500.5),
            "step 3: add 1/2[cup]" to listOf(0.5),
            "1/0[cup]" to listOf(1.0),
            "2-3[cups] water" to listOf(3.0),
            "Add 2[cups].3[] eggs" to listOf(2.0, 3.0),
            "Bake at 180 degrees for 20 minutes" to emptyList(),
        )
        expected.forEach { (text, values) -> assertEquals(text, values, amounts(text).map { it.value }) }
    }

    @Test
    fun spansPointAtNumberAndUnit() {
        val text = "Add 1 ½ [cups] milk and 2[] eggs"
        assertEquals(listOf("1 ½ [cups]", "2[]"), amounts(text).map { text.substring(it.span!!) })
    }

    /** After an edit that left the ids behind, no amount may carry the id of another one. */
    @Test
    fun idsThatDoNotAddUpAreIgnored() {
        val ids = RecipeText.amounts(listOf(Step.Text("Add 1[tsp] salt and 2[cups] water", knobs = listOf("water")))).map { it.knobId }
        assertEquals(listOf("", ""), ids)
    }

    @Test
    fun ingredientNames() {
        val expected = mapOf(
            "Add 2[tbsp] olive oil to the pan" to "olive oil",
            "1 1/2[cups] all-purpose flour, sifted" to "all-purpose flour",
            "3[cups] all purpose flour" to "all purpose flour",
            "2[tbsp] extra virgin olive oil" to "extra virgin olive oil",
            "100[g] cold unsalted butter cut into cubes" to "cold unsalted butter",
            "2[tsp] finely grated lemon zest" to "lemon zest",
            "1[cup] packed brown sugar" to "brown sugar",
            "200[ml] 3.5% milk" to "milk",
            "1[cup] milk (warm)" to "milk",
            "1[tsp] cream of tartar" to "cream of tartar",
            "1[cup] whipping cream" to "whipping cream",
            "500[g] beef mince and an onion" to "beef mince",
            "Add 2[cups] water stirring constantly" to "water",
            "1[cup] confectioners' sugar" to "confectioners sugar",
            "Add 400[g] can of tomatoes" to "tomatoes",
            "2[] cans of chopped tomatoes" to "cans of chopped tomatoes",
            "Add 100[g] of the flour" to "flour",
            "Mix 1[cup] each of flour and sugar" to "flour",
            "500[g] spaghetti according to the package" to "spaghetti",
            "800[g] canned crushed tomatoes" to "canned crushed tomatoes",
            "1[] large chopped onion" to "large chopped onion",
            "3[] stiffly beaten egg whites" to "egg whites",
            "1.5[lb] boneless, skinless chicken breasts" to "boneless skinless chicken breasts",
            "2[cups] flour, sifted" to "flour",
            "200[ml] 3.5 per cent milk" to "milk",
            "500[g] 5% fat minced beef" to "minced beef",
            "Divide into 4 balls of 210[g] each, let rest" to "",
            // named before the amount
            "Water 1.75[cups]" to "water",
            "Brown sugar 100[g]" to "brown sugar",
            "Cream 200[ml]" to "cream",
            "Flour - 300[g]" to "flour",
            "Add the flour (300[g]), then stir" to "flour",
            "1 can (400[g]) tomatoes" to "tomatoes",
            // the unit is the ingredient
            "Add 3[eggs] and mix" to "eggs",
            // nobody knows
            "Add another 2[tbsp]" to "",
            "Take 2[] of them" to "",
            "Reduce to 200[ml]" to "",
            // Hebrew: "and" and "of" are different, the noun comes first
            "2[כוסות] קמח ו-1[כפית] מלח" to "קמח",
            "2[כוסות] מים וכפית מלח" to "מים",
            "3[כפות] של שמן זית" to "שמן זית",
            // baking powder is no baking, and rising flour is flour
            "1[כפית] אבקת אפייה" to "אבקת אפייה",
            "2[כוסות] קמח תופח עם מלח" to "קמח תופח",
            "2[כוסות] מים מביאים לרתיחה" to "מים",
            "1[כוס] אחת סוכר" to "סוכר",
            "0.25[כוס] בלילה לכל פנקייק" to "בלילה",
            "2[כוסות] שעועית במים קרים" to "שעועית",
            "4[] חזות עוף מהמקרר" to "חזות עוף",
            // "of the" is glued to its noun
            "1[כף] מהשמן" to "שמן",
            "0.5[כוס] ממי הבישול" to "מי הבישול",
        )
        expected.forEach { (text, name) -> assertEquals(text, name, amounts(text).first().name) }
    }

    @Test
    fun namesOfTimesAndTemperatures() {
        val expected = mapOf(
            "Let the dough rise in a warm place for 1[hour]" to "rise",
            "Add the onions and fry for 5[min]" to "fry",
            "Cook the onions over medium heat for 5[min]" to "cook",
            "Mix salt and brown sugar for 2[min]" to "mix",
            "Put it in the oven for 20[min]" to "oven",
            "Let stand 10[min]" to "rest",
            "For 10[min], stir" to "stir",
            "Heat the milk to 40[°C]" to "milk",
            "Preheat the oven to 200[°C]" to "oven",
            "Preheat the oven with a stone inside to 230[°C]" to "oven",
            "Preheat the oven with the pot in it to 240[°C]" to "oven",
            "Preheat the oven to 100[°C] and heat the oil in a pot to 180[°C]" to "pot",
            "Bake on the lower rack, reduce to 180[°C]" to "oven",
            "Roast until the inside reaches 74[°C]" to "core",
            "Fry at 170[°C]" to "fry",
            "Dissolve the yeast in water at 40[°C]" to "water",
            // the app talks about "fry time" and "oven temperature" in any recipe
            "מחממים שמן ומטגנים את הבצל 10[דקות]" to "fry",
            "לאפות ב-180[מעלות]" to "oven",
            "במיקרוגל 3[דקות]" to "microwave",
            "מערבבים קמח עם אבקת אפייה 2[דקות]" to "mix",
            "זמן אפייה 20[דקות]" to "bake",
        )
        expected.forEach { (text, name) -> assertEquals(text, name, amounts(text).last().name) }
        assertEquals(listOf("simmer", "stir"), amounts("Simmer for 30[min], stirring every 5[min]").map { it.name })
    }

    @Test
    fun waitsAreAmountsToo() {
        val wait = RecipeText.amounts(listOf(Step.Text("Mix"), Step.Wait(" Let it rest ", 600, knob = "rest_time"))).single()
        assertEquals(Amount(0, 1, 0, "rest_time", 600.0, "s", "Let it rest", AmountKind.TIME, span = null), wait)
    }

    // ---------------------------------------------------------------- writing

    @Test
    fun valuesNobodyCanCookLeaveTheTextAlone() {
        val steps = listOf(Step.Text("Add 1/3[cup] oil and 2[] eggs"), Step.Wait("Rest", 60))
        assertEquals(steps, RecipeText.withValues(steps, listOf(Double.NaN, -1.0, Double.POSITIVE_INFINITY)))
        assertEquals("0.333 is what 1/3 is written as", steps, RecipeText.withValues(steps, listOf(0.333, 2.0, 60.2)))
        assertThrows(IllegalArgumentException::class.java) { RecipeText.withValues(steps, listOf(1.0)) }
    }

    @Test
    fun plainText() {
        val steps = listOf(Step.Text("Add 1.75[cups] of water and 2[] eggs, bake at 180[°C]"), Step.Wait("Bake", 900), Step.Wait(seconds = 30))
        val amounts = RecipeText.amounts(steps)
        val thisTime = listOf(2.0, 3.0, 170.0, 600.0, 30.0)
        assertEquals("Add 1¾ cups of water and 2 eggs, bake at 180 °C", RecipeText.plain(steps[0], 0, amounts))
        assertEquals("Add 2 cups of water and 3 eggs, bake at 170 °C", RecipeText.plain(steps[0], 0, amounts, thisTime))
        assertEquals("Bake — 15 min", RecipeText.plain(steps[1], 1, amounts))
        assertEquals("Bake — 10 min", RecipeText.plain(steps[1], 1, amounts, thisTime))
        assertEquals("Wait — 30 s", RecipeText.plain(steps[2], 2, amounts))
    }
}
