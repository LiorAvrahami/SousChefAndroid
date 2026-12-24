package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.RecipeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Nobody has to see a bracket, and nobody loses an amount because of that. */
class PlainTextTest {
    /** What is stored, and what the cook sees of it. */
    private val sentences = mapOf(
        "Add 2[cups] flour" to "Add 2 cups flour",
        "Add 1 1/2[cups] milk and ½[tsp] vanilla" to "Add 1 1/2 cups milk and ½ tsp vanilla",
        "Beat 3[] eggs" to "Beat 3 eggs",
        "Mix 500[g] flour, 350[g] water and 10[g] salt" to "Mix 500 g flour, 350 g water and 10 g salt",
        "Bake for 20[minutes] at 180[°C]" to "Bake for 20 minutes at 180 °C",
        "Simmer for 30[min], stirring every 5[min]" to "Simmer for 30 min, stirring every 5 min",
        "Put 1.75[cups] of water into a 2 l pot" to "Put 1.75 cups of water into a 2 l pot",
        "3[shakes] of salt" to "3 shakes of salt",
        "1[spoon] of soup-powder" to "1 spoon of soup-powder",
        "15[minuets] in the microwave" to "15 minuets in the microwave",
        "Pour in 8[fl oz] milk" to "Pour in 8 fl oz milk",
        "Add the flour (300[g]) and salt (2[tsp])" to "Add the flour (300 g) and salt (2 tsp)",
        "2[כוסות] קמח" to "2 כוסות קמח",
        "מוסיפים 250[מ\"ל] חלב ו-3[] ביצים" to "מוסיפים 250 מ\"ל חלב ו-3 ביצים",
        "אופים 40[דקות] ב-180[°C]" to "אופים 40 דקות ב-180 °C",
        "some olive oil" to "some olive oil",
        "[optional] Garnish with parsley" to "[optional] Garnish with parsley",
        // Only the cook who put these brackets knows that they are amounts.
        "Add 3[zorks] of salt" to "Add 3 zorks of salt",
        "Divide the dough into 4[] balls" to "Divide the dough into 4 balls",
        "Cut 300[g] of chicken into 2[cm] cubes" to "Cut 300 g of chicken into 2 cm cubes",
        "Fold it 3[times]" to "Fold it 3 times",
        "Add 3[eggs] and mix" to "Add 3 eggs and mix",
        "Add 1 1/2[zorks] of salt and 2[zorks] of pepper" to "Add 1 1/2 zorks of salt and 2 zorks of pepper",
        "3[נגיעות] של מלח" to "3 נגיעות של מלח",
    )

    private fun amounts(text: String) = RecipeText.amounts(listOf(Step.Text(text))).map { it.value to it.unit }

    @Test
    fun theCookSeesNoBrackets() = sentences.forEach { (stored, shown) -> assertEquals(shown, PlainText.of(stored)) }

    @Test
    fun anUntouchedSentenceComesBackExactly() = sentences.forEach { (stored, shown) -> assertEquals(stored, PlainText.toStored(shown, stored)) }

    @Test
    fun anEditElsewhereInTheSentenceLosesNoAmount() = sentences.forEach { (stored, shown) ->
        listOf("$shown, slowly", "($shown)", "$shown.").forEach { edited ->
            assertEquals(edited, amounts(stored), amounts(PlainText.toStored(edited, stored)))
        }
    }

    @Test
    fun numbersCanBeChanged() {
        assertEquals("Add 4[zorks] of salt", PlainText.toStored("Add 4 zorks of salt", "Add 3[zorks] of salt"))
        assertEquals("Add ½[zorks] of salt", PlainText.toStored("Add ½ zorks of salt", "Add 3[zorks] of salt"))
        assertEquals("Divide the dough into 6[] balls", PlainText.toStored("Divide the dough into 6 balls", "Divide the dough into 4[] balls"))
        assertEquals("5[נגיעות] של מלח", PlainText.toStored("5 נגיעות של מלח", "3[נגיעות] של מלח"))
        assertEquals("Add 3[cups] flour", PlainText.toStored("Add 3 cups flour", "Add 2[cups] flour"))
    }

    @Test
    fun aUnitOfTheCooksOwnIsUnderstoodInTheWholeSentence() =
        assertEquals("Add 3[zorks] of salt and 2[zorks] of pepper", PlainText.toStored("Add 3 zorks of salt and 2 zorks of pepper", "Add 3[zorks] of salt"))

    @Test
    fun whatTheCookTookOutIsGone() {
        assertEquals("Add some salt", PlainText.toStored("Add some salt", "Add 3[zorks] of salt"))
        assertEquals("Add 2-3 zorks of salt", PlainText.toStored("Add 2-3 zorks of salt", "Add 3[zorks] of salt"))
    }

    @Test
    fun bracketsThatCouldNotBeFoundAgainStayVisible() {
        val stored = "Cut it into 2[cm] cubes and put them into a 24 cm pan"
        assertEquals(stored, PlainText.of(stored))
        assertEquals("Cut it into 3[cm] cubes and put them into a 24 cm pan", PlainText.toStored("Cut it into 3[cm] cubes and put them into a 24 cm pan", stored))
    }

    @Test
    fun newSentences() {
        assertEquals("Add 2[cups] flour, 1/2[tsp] salt and bake 20[minutes] at 180[°C]", PlainText.toStored(" Add 2 cups flour, ½ tsp salt and bake 20 minutes at 180C "))
        assertEquals("whoever likes brackets may write them", "Add 3[zorks] of salt", PlainText.toStored("Add 3[zorks] of salt"))
        assertEquals("", PlainText.toStored("  "))
    }

    @Test
    fun whateverTheCookTypesStaysWhatItIs() = """
        Whisk 2 eggs with 100ml milk and a pinch of salt
        Add half a cup of milk
        Bake for an hour and a half
        Add 1½ cups milk and ⅓ cup sugar
        Add 2-3 cups water
        2 tbsp. sugar and 1 tsp. salt.
        Preheat oven to 350°F (180°C)
        Heat oven to 180C (160C fan) and grease a 24cm tin
        Bake at 180 for 20 minutes
        Bake for 1h30m at 180C
        Bake 15 min at 220 then 20 min at 180
        Cook for 2 min 30 sec
        1 lb 8 oz beef
        1 cup plus 2 tbsp flour
        1 cup (240 ml) milk
        1 can (400 g) tomatoes
        2 cans (400 g each) chopped tomatoes
        1 onion (150 g), chopped
        flour 300g, sugar 100g, 2 eggs
        Juice of half a lemon
        2 to 3 cloves garlic, crushed
        200 ml 3.5% milk
        Boil 2 eggs (7 min)
        Fry 3 min on each side
        Add 2 250 g packs of noodles
        Use a 9x13 inch pan
        Makes 12 cookies
        2 כוסות קמח, כפית מלח וחצי כוס סוכר
        להוסיף 2 כוסות וחצי מים
        לאפות 40 דקות ב-180 מעלות
        לבשל שעה ו-20 דקות
        2 שיני שום כתושות ו-250 מ״ל חלב
        500 גר' קמח
    """.trimIndent().lines().forEach { typed ->
        val stored = PlainText.toStored(typed)
        val shown = PlainText.of(stored)
        assertFalse(shown, '[' in shown)
        assertEquals("opened and saved again", stored, PlainText.toStored(shown, stored))
        listOf("$shown and enjoy", "Then $shown").forEach { edited ->
            assertEquals(edited, amounts(stored), amounts(PlainText.toStored(edited, stored)))
        }
    }

    @Test
    fun wordsNeverMeltTogether() = assertFalse("3eggs" in PlainText.of("Beat 3[]eggs"))
}
