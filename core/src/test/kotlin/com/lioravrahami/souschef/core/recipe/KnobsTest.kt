package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.KitchenUnits
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnobsTest {
    private val pantry = Pantry(listOf(IngredientFact("water", gramsPerMl = 1.0)))

    private fun steps(vararg text: String) = text.map { Step.Text(it) }

    private fun ids(steps: List<Step>) = RecipeText.amounts(steps).map { it.knobId }

    /** Ids after the recipe [before] was edited into [after]. */
    private fun edited(before: List<Step>, after: List<Step>): List<String> {
        val (old, known) = Knobs.assign(before, emptyList(), pantry = pantry)
        return ids(Knobs.assign(after, known, old, pantry).steps)
    }

    // ---------------------------------------------------------------- new knobs

    @Test
    fun readableIdsAndNames() {
        val text = "Bake 2[cups] self-raising flour at 180[°C] for 20[min], 3[shakes], 2[tbsp]"
        val knobs = Knobs.assign(steps(text) + Step.Wait("Let the dough rise", 60) + Step.Wait("First rise", 60) + Step.Wait("", 60), emptyList()).knobs
        assertEquals(
            listOf("self_raising_flour", "oven_temperature", "bake_time", "shakes", "amount", "rise_time", "first_rise_time", "wait_time"),
            knobs.map { it.id },
        )
        assertEquals(
            listOf("self-raising flour", "oven temperature", "bake time", "shakes", "amount", "rise time", "first rise time", "wait time"),
            knobs.map { it.name },
        )
        assertEquals("s", knobs.last().unit)
    }

    /** "To find out what happens with less amount" would cost a dinner, and the dough would be the same. */
    @Test
    fun whatOnlySaysHowIsNoExperiment() {
        fun mayChange(typed: String) = Knobs.assign(steps(RecipeText.bracket(typed)), emptyList()).knobs.filter { it.tuning }.map { it.name }
        for (how in listOf(
            "Divide into 4 balls of 250 g each", "Shape into 40 g balls", "Form 4 patties of 150 g", "Use a 1/4 cup measure to scoop the batter",
            "Pour 2 tbsp of the mixture into the pan", "Cut into 2 cm cubes", "Stir every 5 min", "מחלקים ל-8 כדורים של 85 גרם",
        )) assertEquals(how, emptyList<String>(), mayChange(how))
        assertEquals("the cheese matters", listOf("cheese"), mayChange("Put 30 g cheese on each pizza"))
        assertEquals("bought, not made", listOf("filo dough"), mayChange("Unfold 250 g filo dough"))
        assertEquals("a choice of times", listOf("chill time"), mayChange("Chill for 1 hour or up to 4 hours"))
    }

    // ---------------------------------------------------------------- recognising amounts

    @Test
    fun ofTwoSaltsTheRightOneStays() {
        val before = steps("Add 1[tsp] salt to 2[cups] water", "Boil 5[min]", "Sprinkle 0.5[tsp] salt on top")
        assertEquals(listOf("salt", "water", "boil_time", "salt_2"), ids(Knobs.assign(before, emptyList()).steps))
        assertEquals(
            "moved sentence", listOf("salt_2", "salt", "water"),
            edited(before, steps("Sprinkle 0.5[tsp] salt on top", "Add 1[tsp] salt to 2[cups] water")),
        )
        assertEquals("reworded, same number", listOf("salt_2"), edited(before, steps("Finish with 0.5[tsp] of salt")))
    }

    @Test
    fun namesMayBecomeMoreOrLessPrecise() {
        assertEquals(listOf("water", "flour"), edited(steps("2[cups] flour", "1[cup] water"), steps("300[ml] lukewarm water", "250[g] bread flour")))
        assertEquals("only looks alike", listOf("rice_vinegar"), edited(steps("1[cup] rice", "Boil"), steps("Boil", "1[tbsp] rice vinegar")))
    }

    @Test
    fun aNewIngredientInTheOldRoleTakesOver() {
        assertEquals(listOf("butter", "sugar"), edited(steps("Mix 200[g] butter with 100[g] sugar"), steps("Mix 200[g] margarine with 80[g] sugar")))
        assertEquals("another step, another amount", listOf("honey"), edited(steps("Add 100[g] sugar"), steps("Stir in 2[tbsp] honey")))
        assertEquals("a word for the same time", listOf("bake_time"), edited(steps("Bake for 30[min]"), steps("Roast for 30[min]")))
    }

    @Test
    fun aTimeMayMoveIntoAWaitStep() {
        assertEquals(listOf("rise_time"), edited(steps("Let the dough rise for 60[min]"), listOf(Step.Wait("Let the dough rise", 3600))))
        assertEquals(
            "the number tells which of two", listOf("bake_time_2"),
            edited(listOf(Step.Wait("Bake", 600), Step.Text("Turn"), Step.Wait("Bake", 1800)), listOf(Step.Wait("Bake", 1800))),
        )
    }

    @Test
    fun whatWasAwayComesBackAsItself() {
        val (first, known) = Knobs.assign(steps("200[g] butter", "1[tsp] salt"), emptyList())
        val (second, more) = Knobs.assign(steps("200[g] margarine"), known, first)
        assertEquals(listOf("butter"), ids(second))
        assertEquals("margarine", more.first { it.id == "butter" }.name)
        assertEquals(listOf("salt", "butter"), ids(Knobs.assign(steps("2[tsp] salt", "Spread 50[g] butter on bread"), more, second).steps))
    }

    @Test
    fun presentIdsWinAndNoneIsUsedTwice() {
        val known = listOf(Knob("a", "salt", AmountKind.INGREDIENT, "tsp"), Knob("t", "bake time", AmountKind.TIME, "min"))
        val steps = listOf(
            Step.Text("1[tsp] pepper", knobs = listOf("a")),
            Step.Text("2[tsp] sugar", knobs = listOf("a")),
            Step.Text("3[tsp] oil", knobs = listOf("t")),
            Step.Text("4[tsp] rum", knobs = listOf("gone")),
        )
        assertEquals("the first keeps it; a time is no spoon of oil", listOf("a", "sugar", "oil", "rum"), ids(Knobs.assign(steps, known).steps))
    }

    /** An editor may change the text of a step and leave the ids as they were. */
    @Test
    fun idsLeftOverFromAnEditFollowTheirIngredient() {
        val (before, known) = Knobs.assign(steps("Add 1[cup] rice and 2[cups] water"), emptyList())
        fun after(vararg steps: Step.Text) = ids(Knobs.assign(steps.toList(), known, before).steps)
        assertEquals(listOf("water", "rice"), after(Step.Text("Add 2[cups] water and 1[cup] rice", knobs = listOf("rice", "water"))))
        assertEquals(
            listOf("cumin", "rice", "water"),
            after(Step.Text("Add 1[tsp] cumin", knobs = listOf("rice")), Step.Text("Add 1[cup] rice and 2[cups] water")),
        )
        assertEquals(
            "a new word for it", listOf("rice", "water"),
            after(Step.Text("Add 1[cup] grains and 2[cups] liquid", knobs = listOf("rice", "water"))),
        )
    }

    // ---------------------------------------------------------------- units and locks

    private fun ranged(unit: String, min: Double?, max: Double?) = listOf(Knob("water", "water", AmountKind.INGREDIENT, unit, min = min, max = max))

    @Test
    fun rangesFollowTheUnit() {
        val grams = Knobs.assign(steps("400[g] water"), ranged("cups", 1.0, 2.0), pantry = pantry).knobs.single()
        assertEquals("g", grams.unit)
        assertEquals(240.0, grams.min!!, 1e-9)
        assertEquals(480.0, grams.max!!, 1e-9)
        val open = Knobs.assign(steps("400[g] water"), ranged("cups", null, 2.0), pantry = pantry).knobs.single()
        assertNull(open.min)
        assertEquals(480.0, open.max!!, 1e-9)
        val spelling = Knobs.assign(steps("1[cup] water"), ranged("cups", 1.0, 2.0)).knobs.single()
        assertEquals("cup" to 2.0, spelling.unit to spelling.max)
        val lost = Knobs.assign(steps("4[handfuls] of water"), ranged("cups", 1.0, 2.0), pantry = pantry).knobs.single()
        assertEquals(listOf(null, null), listOf(lost.min, lost.max))
    }

    @Test
    fun aLockInAnyOldVersionCounts() {
        val versions = listOf(
            RecipeVersion("v2", "r", "v2", steps("Add 2[cups] water and 3[shakes] of salt"), createdAt = 2),
            RecipeVersion("v1", "r", "v1", listOf(Step.Text("Add 1.75[cups] water and 3[shakes] of salt", locked = listOf(1, 7))), createdAt = 1),
        )
        val (recipe, synced) = Knobs.sync(Recipe("r", "Rice"), versions)
        assertEquals("order is kept", listOf("v2", "v1"), synced.map { it.id })
        assertEquals("v2", recipe.currentVersionId)
        val salt = recipe.brain.knobs.first { it.id == "salt" }
        assertEquals(Triple(false, DecidedBy.COOK, true), Triple(salt.tuning, salt.decidedBy, salt.reason.isNotBlank()))
    }

    // ---------------------------------------------------------------- whole recipes

    @Test
    fun versionsShareTheirKnobsAndTheCurrentOneDecidesTheUnit() {
        val versions = listOf(
            RecipeVersion("a", "r", "v1", steps("1.75[cups] water", "Bake 20[min]"), createdAt = 1),
            RecipeVersion("b", "r", "v2", steps("420[g] water", "Bake 20[min]", "1[tsp] cumin"), createdAt = 2, parentVersionId = "a"),
            RecipeVersion("c", "r", "v3", steps("1.9[cups] of water", "Bake for 25[min]"), createdAt = 3, parentVersionId = "a"),
        )
        val known = Knob("water", "water", AmountKind.INGREDIENT, "cups", min = 1.5, max = 2.0, decidedBy = DecidedBy.CHEF)
        val (recipe, synced) = Knobs.sync(Recipe("r", "Rice", currentVersionId = "b", brain = Brain(listOf(known))), versions, pantry)
        assertEquals(
            listOf(listOf("water", "bake_time"), listOf("water", "bake_time", "cumin"), listOf("water", "bake_time")),
            synced.map { ids(it.steps) },
        )
        val water = recipe.brain.knobs.first { it.id == "water" }
        assertEquals("g", water.unit)
        assertEquals(360.0, water.min!!, 1e-9)
        assertEquals("nothing changes the second time", recipe to synced, Knobs.sync(recipe, synced, pantry))
    }

    /** The page of a recipe shows a knob next to the amount of today's recipe. So its limits have to mean what they meant when they were set. */
    @Test
    fun knobsSpeakTheLanguageOfTodaysRecipe() {
        fun rice(current: String, water: Knob = Knob("water", "water", AmountKind.INGREDIENT, "cups", min = 1.5, max = 2.0, decidedBy = DecidedBy.COOK)): RecipeDetails {
            val versions = listOf(
                RecipeVersion("cups", "r", "v1", steps("Put 1[cups] rice into a bowl", "Add 1.75[cups] water", "Add 3[shakes] of salt"), createdAt = 1),
                RecipeVersion("grams", "r", "v2", steps("Put 1[cups] quinoa into a bowl", "Add 420[g] water", "Add 1[tsp] salt", "Add 1[tsp] oil"), createdAt = 2, parentVersionId = "cups"),
            )
            val salt = Knob("salt", "salt", AmountKind.INGREDIENT, "shakes", min = 2.0, max = 4.0, decidedBy = DecidedBy.COOK)
            val (recipe, synced) = Knobs.sync(Recipe("r", "Rice", createdAt = 1, currentVersionId = "cups", brain = Brain(listOf(water, salt))), versions, pantry)
            return Knobs.settle(RecipeDetails(recipe.copy(currentVersionId = current), synced, emptyList()), AmountFormatter(pantry))
        }
        fun RecipeDetails.limits(id: String) = knob(id)!!.let { Triple(it.unit, it.min, it.max) }
        val cups = rice("cups")
        assertEquals("rice", cups.knob("rice")!!.name)
        assertEquals(Triple("cups", 1.5, 2.0), cups.limits("water"))
        val grams = rice("grams")
        assertEquals("quinoa", grams.knob("rice")!!.name)
        assertEquals(Triple("g", 360.0, 480.0), grams.limits("water"))
        assertEquals("a cup may be bigger", 375.0, Knobs.settle(cups.copy(recipe = cups.recipe.copy(currentVersionId = "grams")), AmountFormatter(pantry, KitchenUnits(250.0))).knob("water")!!.min!!, 1e-9)

        assertEquals("nobody knows how much a shake is, but the cook may go back to shakes", Triple("shakes", 2.0, 4.0), grams.limits("salt"))
        val teaspoon = RecipeText.amounts(grams.current!!.steps).first { it.knobId == "salt" }
        assertEquals(listOf("tsp", null, null), Knobs.inUnitOf(teaspoon, grams.knob("salt")!!).run { listOf(unit, min, max) })
        assertEquals("once is enough", grams, Knobs.settle(grams, AmountFormatter(pantry)))
        assertEquals("there and back", cups, Knobs.settle(grams.copy(recipe = grams.recipe.copy(currentVersionId = "cups")), AmountFormatter(pantry)).let { it.copy(versions = cups.versions) })
    }

    @Test
    fun aVersionThatIsOnlyTriedChangesNoKnob() {
        val water = Knob("water", "water", AmountKind.INGREDIENT, "cups", min = 1.5, max = 2.0)
        val before = listOf(Step.Text("Add 1.75[cups] water", knobs = listOf("water")))
        val (after, knobs) = Knobs.recognise(steps("Add 420[g] of warm water and 1[tsp] oil"), listOf(water), before, pantry)
        assertEquals(listOf("water", "oil"), ids(after))
        assertEquals(water, knobs[0])
        assertEquals("tsp", knobs[1].unit)
    }

    @Test
    fun oneShakeTwoShakes() {
        val limited = listOf(Knob("salt", "salt", AmountKind.INGREDIENT, "shakes", min = 1.0, max = 4.0))
        val salt = Knobs.assign(steps("Add 1[shake] of salt"), limited).knobs.single()
        assertEquals(Triple("shake", 1.0, 4.0), Triple(salt.unit, salt.min, salt.max))
        assertTrue(Knobs.isSameUnit("cup", "Cups") && Knobs.isSameUnit("min", "minutes") && Knobs.isSameUnit("", ""))
        assertTrue("a typo", Knobs.isSameUnit("shaks", "shakes") && Knobs.isSameUnit("cloves", "gloves"))
        listOf("" to "s", "g" to "kg", "shakes" to "", "min" to "s", "tsp" to "tbsp", "cans" to "cups", "balls" to "bowls", "bag" to "bar").forEach { (a, b) -> assertTrue("$a $b", !Knobs.isSameUnit(a, b)) }
    }

    @Test
    fun todaysRecipeIsInUse() {
        val versions = listOf(RecipeVersion("a", "r", "v1", steps("Eat"), createdAt = 1, archived = true), RecipeVersion("b", "r", "v2", steps("Eat"), createdAt = 2, archived = true))
        fun inUse(chosen: String?) = Knobs.sync(Recipe("r", "x", currentVersionId = chosen), versions).second.filter { !it.archived }.map { it.id }
        assertEquals("the cook's choice", listOf("a"), inUse("a"))
        assertEquals("in the first app one could put all of them away", listOf("b"), inUse(null))
        val settled = Knobs.settle(RecipeDetails(Recipe("r", "x", currentVersionId = "a"), versions, emptyList()))
        assertEquals(listOf(false, true), settled.versions.map { it.archived })
    }

    @Test
    fun theCurrentVersionIsAlwaysOneThatExists() {
        val versions = listOf(
            RecipeVersion("a", "r", "v1", steps("Eat"), createdAt = 1),
            RecipeVersion("b", "r", "v2", steps("Eat"), createdAt = 2, archived = true),
        )
        assertEquals("the newest that is not archived", "a", Knobs.sync(Recipe("r", "x"), versions).first.currentVersionId)
        assertEquals("the cook's choice", "b", Knobs.sync(Recipe("r", "x", currentVersionId = "b"), versions).first.currentVersionId)
        assertEquals("deleted", "a", Knobs.sync(Recipe("r", "x", currentVersionId = "gone"), versions).first.currentVersionId)
        assertNull(Knobs.sync(Recipe("r", "x"), emptyList()).first.currentVersionId)
    }

    // ---------------------------------------------------------------- turning

    private fun knob(unit: String, kind: AmountKind, min: Double? = null, max: Double? = null) = Knob("k", "k", kind, unit, min = min, max = max)

    @Test
    fun ranges() {
        fun check(from: Double, to: Double, knob: Knob, current: Double) {
            val range = Knobs.range(knob, current)
            assertEquals("$knob $current", from, range.start, 1e-9)
            assertEquals("$knob $current", to, range.endInclusive, 1e-9)
        }
        check(12.0, 34.0, knob("min", AmountKind.TIME), 20.0)
        check(150.0, 210.0, knob("°C", AmountKind.TEMPERATURE), 180.0)
        check(295.0, 405.0, knob("°F", AmountKind.TEMPERATURE), 350.0)
        check(0.25, 1.0, knob("g", AmountKind.INGREDIENT), 0.5)
        check(300.0, 800.0, knob("g", AmountKind.INGREDIENT, min = 300.0), 400.0)
        check(0.5, 500.0, knob("g", AmountKind.INGREDIENT, min = 0.0, max = 500.0), 400.0)
        check(5.0, 50.0, knob("°C", AmountKind.TEMPERATURE), 20.0)
        check(400.0, 400.0, knob("g", AmountKind.INGREDIENT, min = 500.0, max = 300.0), 400.0)
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach {
            assertTrue("$it", Knobs.range(knob("g", AmountKind.INGREDIENT, min = Double.NaN), it).start > 0)
        }
    }

    @Test
    fun snapping() {
        fun check(expected: Double, value: Double, unit: String, kind: AmountKind = AmountKind.INGREDIENT) {
            val snapped = Knobs.snap(value, unit, kind)
            assertEquals("$value $unit", expected, snapped, 1e-9)
            assertEquals("twice is once: $value $unit", snapped, Knobs.snap(snapped, unit, kind), 0.0)
        }
        check(57.0, 57.4, "g")
        check(6.5, 6.4, "g")
        check(1.235, 1.2341, "kg")
        check(12 / 48.0, 0.255, "cups")
        check(0.625, 0.63, "tsp")
        check(2.5, 2.4, "tbsp")
        check(3.0, 3.2, "shakes")
        check(12.0, 12.4, "")
        check(105.0, 100.0, "s", AmountKind.TIME)
        check(7.5, 7.6, "min", AmountKind.TIME)
        check(1 + 5 / 60.0, 1.1, "h", AmountKind.TIME)
        check(100.0, 99.8, "g")
        check(0.5, 0.0001, "g")
        check(0.0, 0.0, "g")
        assertTrue(Knobs.snap(Double.NaN, "g", AmountKind.INGREDIENT).isNaN())
        assertEquals(1e300, Knobs.snap(1e300, "g", AmountKind.INGREDIENT), 1e290)
    }

    @Test
    fun noDinnerIsSpentOnSizesAndRhythms() {
        val steps = listOf(
            Step.Text("Cut 300[g] potatoes into 2[cm] cubes"),
            Step.Text("Simmer for 30[min], stirring every 5[min]"),
        )
        val assigned = Knobs.assign(steps, emptyList())
        val fixed = assigned.knobs.filter { !it.tuning }
        assertEquals(listOf("cm", "min"), fixed.map { it.unit })
        assertEquals(2, assigned.knobs.count { it.tuning })
        assertTrue(fixed.all { it.reason.isNotBlank() })
    }
}
