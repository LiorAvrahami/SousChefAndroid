package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SafetyTest {
    private fun version(vararg steps: Step, original: List<Step>? = null) =
        RecipeVersion(recipeId = "r", name = "v", steps = steps.toList(), original = original)

    private fun version(vararg texts: String) = version(*texts.map { Step.Text(it) }.toTypedArray())

    private fun reason(text: String): String? =
        version(text).let { v -> Safety.floors(v).keys.firstOrNull()?.let { Safety.reason(v, it) } }

    @Test
    fun dangerousFoodHasToBeCookedThrough() {
        val expected = mapOf(
            "Fry the chicken for 10[min]" to "Chicken has to be cooked through",
            "Roast the turkey for 3[hours]" to "Turkey has to be cooked through",
            "Fry 500[g] ground beef for 8[min]" to "Ground meat has to be cooked through",
            "Brown the mince for 8[min]" to "Ground meat has to be cooked through",
            "Grill the burgers for 5[min]" to "Ground meat has to be cooked through",
            "Bake the salmon for 15[min]" to "Fish has to be cooked through",
            "Toss the shrimps in the pan for 3[min]" to "Seafood has to be cooked through",
            "Boil the kidney beans for 40[min]" to "Kidney beans are poisonous until they have boiled long enough",
            "Cook the custard for 5[min]" to "Egg custard has to get hot enough to be safe",
            "Boil 4[] eggs for 7[min]" to "Eggs have to be cooked through",
            "Chicken: 40[min]" to "Chicken has to be cooked through",
            "לצלות את העוף 40[דקות]" to "Chicken has to be cooked through",
            "לטגן את הקציצות 10[דקות]" to "Ground meat has to be cooked through",
        )
        expected.forEach { (text, why) -> assertEquals(text, why, reason(text)) }
    }

    /** What comes after the chicken does not make it safe any sooner. */
    @Test
    fun beforeTheNextJobItIsCookedThroughAsWell() = listOf(
        "Roast the chicken for 40[min] before adding the potatoes", "Simmer the chicken 45[min] before adding the noodles",
        "Fry the burgers 5[min] on each side before adding the cheese", "מבשלים את העוף 45[דקות] לפני שמוסיפים את האורז",
        "Heat the chicken to 74[°C] before serving",
    ).forEach { assertEquals(it, 1, Safety.floors(version(it)).size) }

    @Test
    fun everythingElseMayBeTuned() = listOf(
        "Bake the bread for 40[min]", "Roast the eggplant for 30[min]", "Mix flour and 2[] eggs and bake for 30[min]",
        // only sounds dangerous
        "Add chicken stock and simmer for 20[min]", "Add fish sauce and boil 5[min]", "Fry the vegan sausages for 5[min]",
        "Mince the garlic and fry for 2[min]", "Toast the burger buns for 1[min]",
        // nothing is cooked
        "Marinate the chicken for 30[min]", "Rest the chicken for 10[min]", "Freeze the fish for 1[hour]",
        "Soak the kidney beans for 8[hours]", "Season the chicken with 1[tsp] salt", "להשרות את העוף 30[דקות]",
        "Baste the chicken every 10[min]", "Take the chicken out of the fridge 1[hour] before roasting",
    ).forEach { assertNull(it, reason(it)) }

    @Test
    fun whatIsInThePotStaysInThePot() {
        val steps = version(
            "Preheat the oven to 200[°C]", "Boil the pasta for 9[min]", "Season the chicken",
            "Fry for 5[min]", "Another 10[min]", "Rest 5[min]",
        )
        assertEquals("the oven is for the chicken, the pasta came before it", setOf(0, 2, 3), Safety.floors(steps).keys)
    }

    @Test
    fun waitsAreCookedToo() {
        val steps = version(
            Step.Text("Put the chicken in the oven"), Step.Wait("", 2400), Step.Wait("Let it rest", 600), Step.Wait("Roast again", 300),
        )
        assertEquals(mapOf(0 to 2400.0, 2 to 300.0), Safety.floors(steps))
    }

    @Test
    fun theLimitIsWhatTheCookWroteFirst() {
        fun roast(minutes: Int) = Step.Text("Roast the chicken for $minutes[min]")
        fun floor(now: Step, vararg original: Step) = Safety.floors(version(now, original = original.toList())).getValue(0)
        assertEquals("experiments made it longer", 40.0, floor(roast(50), roast(40)), 1e-9)
        assertEquals("the cook made it shorter", 35.0, floor(roast(35), roast(40)), 1e-9)
        assertEquals("other steps by now", 35.0, floor(roast(35), roast(40), roast(40)), 1e-9)
    }

    @Test
    fun noReasonWithoutALimit() {
        assertNull(Safety.reason(version("Bake 5[min]"), 0))
        assertNull(Safety.reason(version("Bake 5[min]"), 7))
        assertEquals(emptyMap<Int, Double>(), Safety.floors(version("")))
    }
}
