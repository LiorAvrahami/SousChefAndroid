package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.RecipeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.random.Random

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

    // ---------------------------------------------------------------- numbers that never had brackets

    /** The first app left the brackets to the cook, so its recipes have numbers without them. */
    private val fromTheFirstApp = listOf(
        "Beat 2 eggs with 200[g] flour in a bolw",
        "Beat two eggs with 200[g] flour in a bolw",
        "Add 2 cups of milk and 5[g] salt to the bolw",
        "Add a cup of milk to the bolw",
        "Bake 20 minutes at 180[°C] in the bolw.",
        "Let 1[kg] of dough rest in the bolw for an hour and a half",
        "Cook 200[g] rice in the bolw for 10-12 min",
        "Stir 3[times], then add 2 eggs and 2 tomatoes to the bolw",
        "מערבבים 2 ביצים עם 200[g] קמח, bolw",
        "לאפות שעה ב-180[°C] bolw",
        "2 bolws, 1/2 tsp salt; 5 more minutes",
    )

    @Test
    fun aCorrectedLetterMakesNoNewAmount() = fromTheFirstApp.forEach { stored ->
        assertEquals("only the typo is gone", stored.replace("bolw", "bowl"), PlainText.toStored(PlainText.of(stored).replace("bolw", "bowl"), stored))
        assertEquals("untouched", stored, PlainText.toStored(PlainText.of(stored), stored))
        assertEquals(amounts(stored), amounts(PlainText.toStored("Then " + PlainText.of(stored).replace("bolw", "bowl, slowly"), stored)))
    }

    @Test
    fun aNumberTheCookChangesBecomesAnAmount() {
        val eggs = "Beat 2 eggs with 200[g] flour"
        assertEquals("Beat 3[] eggs with 200[g] flour", PlainText.toStored("Beat 3 eggs with 200 g flour", eggs))
        assertEquals("whoever wants brackets writes them", "Beat 2[] eggs with 200[g] flour", PlainText.toStored("Beat 2[] eggs with 200 g flour", eggs))
        assertEquals("another unit", "Add 2[tbsp] milk", PlainText.toStored("Add 2 tbsp milk", "Add 2 cups milk"))
        assertEquals("a part of it", "Bake for 1 1/2[hours]", PlainText.toStored("Bake for 1 1/2 hours", "Bake for 1 hours"))
        assertEquals("another thing", "Use 2[] eggs", PlainText.toStored("Use 2 eggs", "Use 2 pans"))
        assertEquals("a thing after all", "Put 3[] eggs into the bowl", PlainText.toStored("Put 3 eggs into the bowl", "Put 3 into the bowl"))
    }

    /** Only now the app can read it. That does not make it new. */
    @Test
    fun theTypoMayBeInTheWordNextToTheNumber() {
        assertEquals("Beat 2 eggs with 200[g] flour", PlainText.toStored("Beat 2 eggs with 200 g flour", "Beat 2 egss with 200[g] flour"))
        assertEquals("Bake 20 minutes at 180[°C]", PlainText.toStored("Bake 20 minutes at 180 °C", "Bake 20 mintes at 180[°C]"))
        assertEquals("Add 2 tbsp oil", PlainText.toStored("Add 2 tbsp oil", "Add 2 tbps oil"))
        assertEquals("which the app understands with the typo, too", "Bake 20 minutes", PlainText.toStored("Bake 20 minutes", "Bake 20 minuets"))
        assertEquals("Beat two eggs", PlainText.toStored("Beat two eggs", "Beat two egss"))
    }

    /** The brackets of an amount are not the cook's business. They stay, whatever is written next to them. */
    @Test
    fun aCorrectedLetterCostsNoAmount() {
        assertEquals("Divide the dough into 4[] balls", PlainText.toStored("Divide the dough into 4 balls", "Divide the dough into 4[] bals"))
        assertEquals("Add 3[zorks] of salt", PlainText.toStored("Add 3 zorks of salt", "Add 3[zrks] of salt"))
        assertEquals("what looks like the size of a bowl", "Mix 200[g] rice flour bowl by bowl", PlainText.toStored("Mix 200 g rice flour bowl by bowl", "Mix 200[g] rice flour bolw by bolw"))
        assertEquals("Add 3[cups] milk", PlainText.toStored("Add 3 cups milk", "Add 3[] eggs"))
        assertEquals("add 200[g] flour", PlainText.toStored("add 200 g flour", "Take the 200 ml pot, add 200[g] flour"))
        assertEquals("Beat 2[] egg yolks", PlainText.toStored("Beat 2 egg yolks", "Beat 2 eggs, add 2[] egg yolks"))
        assertEquals("אופים שעה ב-180[°C]", PlainText.toStored("אופים שעה ב-180 °C", "אופים שעה ב-180[°C] ו"))
        assertEquals("Beat 2 eggs, add 2[] egg yolks!", PlainText.toStored("Beat 2 eggs, add 2 egg yolks!", "Beat 2 eggs, add 2[] egg yolks"))
    }

    /** The hour was there before, but now it is an hour and a half. */
    @Test
    fun aNumberGrowsWithTheWordsAroundIt() {
        assertEquals("Bake for 1.5[hour] at 180[°C]", PlainText.toStored("Bake for 1 hour and a half at 180 °C", "Bake for 1[hour] at 180[°C]"))
        assertEquals("the unit stays, the runs so far are in hours", "Bake for 1.5[hour] at 180[°C]", PlainText.toStored("Bake for 1 hour 30 minutes at 180 °C", "Bake for 1[hour] at 180[°C]"))
        assertEquals("a third of an hour would have to be rounded", "Bake for 80[min]", PlainText.toStored("Bake for 1 hour 20 minutes", "Bake for 1[hour]"))
        assertEquals("the cook's own words", "Bake for 90[minutes]", PlainText.toStored("Bake for 90 minutes", "Bake for 1[hour]"))
        assertEquals("Bake at 175[°C]", PlainText.toStored("Bake at 170-180 °C", "Bake at 350[°F]"))
        assertEquals("Bake 1[hour], rest 15[minutes]", PlainText.toStored("Bake 1 hour, rest 10-20 minutes", "Bake 1[hour], rest 1[hour]"))
        assertEquals("Add 1500[g] flour", PlainText.toStored("Add 1 kg 500 g flour", "Add 500[g] flour"))
        assertEquals("in front of it", "Bake for 100[min]", PlainText.toStored("Bake for 1 h 40 min", "Bake for 40[min]"))
        assertEquals("Bake for 12.5[minutes]", PlainText.toStored("Bake for 10 to 15 minutes", "Bake for 15[minutes]"))
        assertEquals("Add 1.125[cup] flour", PlainText.toStored("Add 1 cup plus 2 tbsp flour", "Add 1[cup] flour"))
        assertEquals("מוסיפים 1.5[כוס] סוכר", PlainText.toStored("מוסיפים 1 כוס וחצי סוכר", "מוסיפים 1[כוס] סוכר"))
        assertEquals("לאפות 80[דקות]", PlainText.toStored("לאפות שעה ו-20 דקות", "לאפות 20[דקות]"))
    }

    /** Two brackets by hand are two numbers, as long as nobody touches them. */
    @Test
    fun aCorrectedLetterJoinsNoAmounts() {
        assertEquals("Bake for 1[hour] 30[minutes] in the bowl", PlainText.toStored("Bake for 1 hour 30 minutes in the bowl", "Bake for 1[hour] 30[minutes] in the bolw"))
        assertEquals("Bake for 1[hour] and a half in the bowl", PlainText.toStored("Bake for 1 hour and a half in the bowl", "Bake for 1[hour] and a half in the bolw"))
    }

    /** "And 3" is a single word in Hebrew. */
    @Test
    fun aNumberMayBeGluedToAWord() {
        val eggs = "מערבבים 500[גרם] קמח ו3[] ביצים"
        assertEquals("מערבבים היטב 500[גרם] קמח ו3[] ביצים", PlainText.toStored("מערבבים היטב 500 גרם קמח ו3 ביצים", eggs))
        assertEquals("מערבבים 500[גרם] קמח ו4[] ביצים", PlainText.toStored("מערבבים 500 גרם קמח ו4 ביצים", eggs))
        assertEquals("a typo in the thing", "מערבבים 500[גרם] קמח ו3[] ביצם", PlainText.toStored("מערבבים 500 גרם קמח ו3 ביצם", eggs))
        val plain = "מערבבים 500[גרם] קמח ו3 ביצים, bolw"
        assertEquals("no new amount", "מערבבים 500[גרם] קמח ו3 ביצים, bowl", PlainText.toStored("מערבבים 500 גרם קמח ו3 ביצים, bowl", plain))
        assertEquals("Mix the flour w/3[] eggs", PlainText.toStored("Mix the flour w/3 eggs", "Mix flour w/3[] eggs"))
    }

    /** A text that cannot be stored would be a recipe that can never be saved again. */
    @Test
    fun whateverIsTypedCanBeStored() {
        val random = Random(1)
        val stored = sentences.keys + fromTheFirstApp + listOf("מערבבים 500[גרם] קמח ו3[] ביצים", "Mix flour/3[] eggs", "Bake for 1[hour] 30[minutes]", "3[]")
        val pieces = listOf(
            "and a half", "30 minutes", "1 h", "to 2 hours", "וחצי", "ו3", "ו-2", "כוס", "w/3", "/", "(", ")", "[", "]", "[]", "[g]", "2[cups]", "½", "1/2", "3-4",
            "1,5", "0", "99999999999", "eggs", "-", ",", ".", "\n", "\uE000", "\uFFFC", "🥚", "\"", "°", " ",
        )
        repeat(2_000) {
            val source = stored.random(random)
            val typed = generateSequence(PlainText.of(source)) { text ->
                val at = random.nextInt(text.length + 1)
                val gap = if (random.nextBoolean()) " " else ""
                if (random.nextInt(3) == 0) text.removeRange(at, minOf(text.length, at + random.nextInt(9)))
                else text.substring(0, at) + gap + pieces.random(random) + gap + text.substring(at)
            }.elementAt(random.nextInt(1, 4))
            val now = PlainText.toStored(typed, source)
            assertEquals("<$source> became <$typed>", now, PlainText.toStored(PlainText.of(now), now))
        }
    }

    @Test
    fun aNewAmountNextToAnOldNumberIsFound() {
        val eggs = "Beat 2 eggs with 200[g] flour"
        assertEquals("Beat 2 eggs with 200[g] flour and 1[tsp] salt", PlainText.toStored("Beat 2 eggs with 200 g flour and 1 tsp salt", eggs))
        assertEquals("of two equal numbers the right one", "Add 2[cups] milk, beat 2 eggs with 200[g] flour", PlainText.toStored("Add 2 cups milk, beat 2 eggs with 200 g flour", eggs))
        assertEquals("the eggs are gone, this is something else", "Add 2[cups] milk to 200[g] flour", PlainText.toStored("Add 2 cups milk to 200 g flour", eggs))
        assertEquals("large ones", "Beat 2 large eggs with 200[g] flour", PlainText.toStored("Beat 2 large eggs with 200 g flour", eggs))
    }

    @Test
    fun wordsAreFoundAgain() {
        fun places(old: String, new: String) = Sentence(old).placesIn(Sentence(new)).toList()
        assertEquals(listOf(0, 1, 2), places("beat 2 eggs", "beat 2 eggs"))
        assertEquals(listOf(-1, 0, 1), places("beat 2 eggs", "2 eggs"))
        assertEquals("the one with the same neighbours", listOf(3, 4), places("2 eggs", "2 cups milk 2 eggs"))
        assertEquals(listOf(-1, -1), places("2 eggs", "salt"))
        assertEquals(listOf(0, 1, 2), places("20 minutes.", "20 minutes. Or so"))
        assertEquals("nobody corrects a letter in a book", listOf(-1), places("a", "a ".repeat(300_000)))
    }

    @Test
    fun wordsNeverMeltTogether() = assertFalse("3eggs" in PlainText.of("Beat 3[]eggs"))
}
