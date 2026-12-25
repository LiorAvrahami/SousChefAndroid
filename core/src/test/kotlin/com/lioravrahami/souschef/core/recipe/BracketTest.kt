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
        "Bake for twenty-five minutes" to "Bake for 25[minutes]",
        "1 and three quarters cups flour" to "1.75[cups] flour",
        "Fry for another minute" to "Fry for another 1[minute]",
        "Add 8 c. chicken broth" to "Add 8[c] chicken broth",
        "Add 2 large, ripe tomatoes, chopped" to "Add 2[] large, ripe tomatoes, chopped",
        "Shape, 2 fresh ones, then an egg" to "Shape, 2 fresh ones, then 1[] egg",
    )

    /** "a" belongs to the part: half a cup is no whole one. */
    @Test
    fun partsOfOne() = check(
        "Add 1/2 a cup of sugar" to "Add 1/2[cup] of sugar",
        "Add ½ a teaspoon salt" to "Add 1/2[teaspoon] salt",
        "Use 1/4 of a cup of oil" to "Use 1/4[cup] of oil",
        "Rest for 3/4 of an hour" to "Rest for 3/4[hour]",
        "Add 1/2 an onion, chopped" to "Add 1/2[] onion, chopped",
        "Add 1/2 of an onion" to "Add 1/2[] onion",
        "Add 1/2 a can of beans" to "Add 1/2[] can of beans",
        "Add 2 thirds of a cup oil" to "Add 0.667[cup] oil",
        "Add 1/2 a dozen eggs" to "Add 6[] eggs",
        "Add 2 dozen eggs" to "Add 24[] eggs",
        "Add 1/2 the butter" to "Add 1/2 the butter",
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
        // of two scales the one an oven in this kitchen shows
        "Preheat to 350°F (180°C)" to "Preheat to 180[°C]",
        "Preheat to 180°C (350°F)" to "Preheat to 180[°C]",
        "Bake at 350°F/180°C for 30 mins" to "Bake at 180[°C] for 30[mins]",
        "Bake at 350 degrees F (175 degrees C)" to "Bake at 175[°C]",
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
        // parts of one, however they are written
        "1 ו-1/2 כוסות סוכר" to "1 1/2[כוסות] סוכר",
        "2 ו 1/4 כפיות מלח" to "2 1/4[כפיות] מלח",
        "3 רבעי כוס סוכר" to "0.75[כוס] סוכר",
        "שלושת רבעי כוס סוכר" to "0.75[כוס] סוכר",
        "2 שליש כוס סוכר" to "0.667[כוס] סוכר",
        "כוס ושלושת רבעי סוכר" to "1.75[כוס] סוכר",
        "לבשל בין 20 ל-30 דקות" to "לבשל 25[דקות]",
        "לבשל עשרים דקות" to "לבשל 20[דקות]",
        // "one" stands behind its noun
        "כוס אחת סוכר" to "1[כוס] סוכר",
        "כוס אחת וחצי חלב" to "1.5[כוס] חלב",
        "חצי בצל סגול, קצוץ" to "0.5[] בצל סגול, קצוץ",
        "להוסיף ביצה אחת ובצל גדול אחד" to "להוסיף 1[] ביצה ו-1[] בצל גדול",
        "מיץ מלימון אחד" to "מיץ מ-1[] לימון",
        "לצלות 1 עוף שלם ו-4 חזות עוף" to "לצלות 1[] עוף שלם ו-4[] חזות עוף",
        "ליטר חלב וקילו קמח" to "1[ליטר] חלב ו-1[קילו] קמח",
        "קילו וחצי עגבניות" to "1.5[קילו] עגבניות",
        // with sugar, but with a spoon
        "לטרוף 2 ביצים עם כף סוכר" to "לטרוף 2[] ביצים עם 1[כף] סוכר",
    )

    /** What is counted behind "in" and "into" may go in or come out. */
    @Test
    fun eggsGoInAndPiecesComeOut() {
        check(
            "Beat in 2 eggs" to "Beat in 2[] eggs",
            "Whisk in 1 egg" to "Whisk in 1[] egg",
            "Beat in an egg" to "Beat in 1[] egg",
            "Fold in 3 egg whites" to "Fold in 3[] egg whites",
            "Fold in 3 stiffly beaten egg whites" to "Fold in 3[] stiffly beaten egg whites",
            "Stir in 1 can of chickpeas" to "Stir in 1[] can of chickpeas",
            "Throw in 2 bay leaves" to "Throw in 2[] bay leaves",
            "Stir in 2 handfuls of spinach" to "Stir in 2[handfuls] of spinach",
            "Whisk the sugar into 3 eggs" to "Whisk the sugar into 3[] eggs",
            "Cut the onions and stir in 2 eggs" to "Cut the onions and stir in 2[] eggs",
            "טובלים ב-2 ביצים" to "טובלים ב-2[] ביצים",
        )
        checkUntouched(
            "Cut in 4 pieces", "Cut the chicken in 8 pieces", "Bake in 2 batches", "Bake in 3 small tins", "Serve in 4 glasses",
            "Divide in 6 buns", "Cut into 12 cookies", "Roll into 12 balls", "Fold in the flour in 3 parts",
            "מחלקים את הבצק ל-4 חלקים ומשטחים", "לחלק לשלושה חלקים שווים", "חותכים ל-8 פרוסות", "פורסים ל-10 פרוסות", "מחלקים ל-6 פיתות",
        )
    }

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
        "לערבב עם כף ולהוסיף מלח", "בסיר של ליטר מים", "על כל ליטר מים", "להוסיף את הסוכר כף אחר כף",
        "לערבב עם כף עץ", "בגודל כף יד", "לשפוך לכוס", "לערבב כל שעה", "   ", "[]", "3[about 2 cups]",
    )
}
