package com.lioravrahami.souschef.core.recipe

import org.junit.Assert.assertEquals
import org.junit.Test

/** Everything people type when they do not think about brackets. */
class BracketTest {
    private fun check(vararg cases: Pair<String, String>) = cases.forEach { (typed, bracketed) ->
        assertEquals(bracketed, RecipeText.bracket(typed))
        assertEquals("must be idempotent", bracketed, RecipeText.bracket(bracketed))
    }

    private fun checkUntouched(vararg texts: String) = check(*texts.map { it to it }.toTypedArray())

    @Test
    fun numbersInEverySpelling() = check(
        "Add 1½ cups milk and ⅓ cup sugar" to "Add 1 1/2[cups] milk and 1/3[cup] sugar",
        "1\u20442 cup oil" to "1/2[cup] oil",
        "½cup oil" to "1/2[cup] oil",
        "Add .5 cup milk" to "Add 0.5[cup] milk",
        "1,5 dl cream" to "1,5[dl] cream",
        "1,000 g potatoes" to "1,000[g] potatoes",
        "Add 1-1/2 cups flour" to "Add 1 1/2[cups] flour",
        "Add 1 and 1/2 cups flour" to "Add 1 1/2[cups] flour",
        "2\u00A0cups flour" to "2[cups] flour",
    )

    @Test
    fun numbersInWords() = check(
        "half a cup of milk" to "0.5[cup] of milk",
        "A cup of milk" to "1[cup] of milk",
        "Add two cups of flour and an egg" to "Add 2[cups] of flour and 1[] egg",
        "one and a half cups sugar" to "1.5[cups] sugar",
        "a cup and a half of sugar" to "1.5[cup] of sugar",
        "three quarters of a cup of oil" to "0.75[cup] of oil",
        "Juice of half a lemon" to "Juice of 0.5[] lemon",
        "Bake for half an hour" to "Bake for 0.5[hour]",
        "a dozen eggs" to "12[] eggs",
    )

    @Test
    fun rangesBecomeTheirMiddle() = check(
        "Bake 20–25 minutes" to "Bake 22.5[minutes]",
        "1 1/2 to 2 cups water" to "1.75[cups] water",
        "2 or 3 cloves garlic" to "2.5[] cloves garlic",
        "Rest between 20 and 30 minutes" to "Rest 25[minutes]",
        "Rest 30 minutes to 1 hour" to "Rest 45[minutes]",
        "Bake 100g-150g cheese" to "Bake 125[g] cheese",
        "Bake at 180°C-200°C" to "Bake at 190[°C]",
        // downwards is no range
        "Reduce from 200 to 180 °C" to "Reduce from 200 to 180[°C]",
        "Reduce from 2 cups to 1 cup" to "Reduce from 2[cups] to 1[cup]",
    )

    @Test
    fun twoPartsAreOneAmount() = check(
        "Bake for 1 hour 30 minutes" to "Bake for 90[min]",
        "Bake for 1 hr and 30 min" to "Bake for 90[min]",
        "Bake 1h30 at 180C" to "Bake 90[min] at 180[°C]",
        "1 lb 8 oz beef" to "1.5[lb] beef",
        "1 cup plus 2 tbsp flour" to "1.125[cup] flour",
    )

    /** Both would become knobs, and then "200 g (7 oz)" would turn into "210 g (7 oz)". */
    @Test
    fun theSameAmountTwiceIsKeptOnce() = check(
        "1 cup (240 ml) milk" to "1[cup] milk",
        "1 cup (about 120 g) flour, sifted" to "120[g] flour, sifted",
        "1 cup flour (120 g)" to "120[g] flour",
        "200 g / 7 oz butter" to "200[g] butter",
        "Preheat to 350°F (180°C)" to "Preheat to 350[°F]",
        "Heat oven to 180C/160C fan/gas 4" to "Heat oven to 180[°C]/160C fan/gas 4",
        "1 can (400 g) tomatoes" to "1 can (400[g]) tomatoes",
        "2 cans (400 g) tomatoes" to "2[] cans (400 g) tomatoes",
    )

    @Test
    fun units() = check(
        "2 tbsp. sugar and 1 tsp. salt." to "2[tbsp] sugar and 1[tsp] salt.",
        "Add 2 tbsp. Stir well." to "Add 2[tbsp]. Stir well.",
        "Add 2 cups.3 eggs" to "Add 2[cups].3[] eggs",
        "8 fl. oz. milk" to "8[fl oz] milk",
        "2 C flour" to "2[cups] flour",
        "2 T sugar, 1 t salt" to "2[T] sugar, 1[t] salt",
        "2 heaped tablespoons sugar" to "2[tablespoons] heaped sugar",
        "Cook 5 more minutes" to "Cook 5[minutes] more",
        "3 shakes of salt" to "3[shakes] of salt",
        "2 parts water" to "2[parts] water",
    )

    @Test
    fun temperatures() = check(
        "Bake at 180° for 20 min" to "Bake at 180[°C] for 20[min]",
        "Fry at 170º C" to "Fry at 170[°C]",
        "Bake at 180 degrees" to "Bake at 180[°C]",
        "Bake at 350 degrees" to "Bake at 350[°F]",
        "Bake at 350 degrees Fahrenheit" to "Bake at 350[°F]",
        "Bake at 180 for 20 minutes" to "Bake at 180[°C] for 20[minutes]",
        "Chill to 4 C" to "Chill to 4[°C]",
    )

    @Test
    fun hebrew() = check(
        "2 כוסות קמח, כפית מלח וחצי כוס סוכר" to "2[כוסות] קמח, 1[כפית] מלח ו-0.5[כוס] סוכר",
        "כוס וחצי מים" to "1.5[כוס] מים",
        "שתי כוסות קמח ושלוש ביצים" to "2[כוסות] קמח ו-3[] ביצים",
        "לאפות כ-40 דקות ב-180 מעלות" to "לאפות כ-40[דקות] ב-180[°C]",
        "לבשל שעה ו-20 דקות" to "לבשל 80[דקות]",
        "למקרר לשעה" to "למקרר ל-1[שעה]",
        "למקרר לשעה וחצי" to "למקרר ל-1.5[שעה]",
        "למקרר לשעה ו-20 דקות" to "למקרר ל-80[דקות]",
        "לבשל שעתיים" to "לבשל 2[שעות]",
        "לבשל כשעתיים וחצי" to "לבשל כ-2.5[שעות]",
        "לאפות כחצי שעה" to "לאפות כ-0.5[שעה]",
        "2 כוסות מים וכפית מלח" to "2[כוסות] מים ו-1[כפית] מלח",
        "250 מ\"ל חלב" to "250[מ\"ל] חלב",
    )

    /** Android's regex engine must never be started inside an emoji, see `Bracketing`. */
    @Test
    fun emojis() = check(
        "1 cup🥛milk" to "1[cup]🥛milk",
        "🥚2 eggs🥚🧂1 tsp salt" to "🥚2[] eggs🥚🧂1[tsp] salt",
    )

    @Test
    fun numbersThatAreNoAmounts() = checkUntouched(
        "Repeat steps 2 and 3", "Serves 4-6 people", "Makes about 2 cups", "Mix on speed 2", "Gas mark 4",
        "Use a 2 l pot", "Grease a 900g loaf tin", "Use a 9x13 inch pan", "2 x 400 g cans", "Roll out to 5 mm", "1/2-inch dice",
        "Cut into 4 pieces", "Divide the dough into 12 balls", "Line 2 baking sheets", "Stir 3 times", "a 10-minute rest",
        "12/24/2023", "at 12:30", "\$5 cups", "Freeze at -18°C",
        "Add a pinch of salt", "Stir with a spoon", "Pour into a cup", "Brush with an egg wash", "Use a potato masher", "Add a second cup",
        "a few eggs", "Add half of the butter", "Cut in half", "Wait a second",
        "לערבב עם כף עץ", "בגודל כף יד", "לשפוך לכוס", "לערבב כל שעה", "   ", "[]", "3[about 2 cups]",
    )
}
