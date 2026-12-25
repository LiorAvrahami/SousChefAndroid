package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.chef.Kitchen
import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.withKnob
import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.AxisLink
import com.lioravrahami.souschef.core.model.Belief
import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Preheat the oven to 180 °C ... bake at 180 °C": in however many places the text names it, for the experiments it is one oven. */
class OneOvenTest {
    private val fine = mapOf("moisture" to 0.0, "doneness" to 0.0, "salt" to 0.0)
    private val namedOnce = cake("Preheat the oven to 180[°C]", "Mix 250[g] flour, 150[g] sugar and 100[ml] oil", "Bake for 50[min]")
    private val namedTwice = cake("Preheat the oven to 180[°C]", "Mix 250[g] flour, 150[g] sugar and 100[ml] oil", "Bake at 180[°C] for 50[min]")

    private fun cake(vararg steps: String) = MainIngredient.hold(Kitchen.recipe("cake", *steps.map { Step.Text(it) }.toTypedArray()), Pantry())

    private fun RecipeDetails.ovens() = RecipeText.amounts(current!!.steps).filter { it.kind == AmountKind.TEMPERATURE }.map { it.knobId }

    private fun RecipeDetails.baked(id: String, degrees: Double, score: Double, doneness: Double) =
        cooked(id, score, "", fine + ("doneness" to doneness), TrialMode.EXPLORE, *ovens().map { it to degrees }.toTypedArray())

    private fun RecipeDetails.brainy(change: (Brain) -> Brain) = copy(recipe = recipe.copy(brain = change(brain)))

    private fun RecipeDetails.curve() = Lab().insight(this).knobs.first { it.knobId == ovens()[0] }

    @Test
    fun itTeachesTheSameHoweverOftenItIsNamed() {
        fun learned(cake: RecipeDetails) = Lab().insight(cake.baked("a", 180.0, 6.0, -1.0).baked("b", 200.0, 9.0, 0.0).baked("c", 220.0, 5.0, 2.0))
        assertEquals(learned(namedOnce), learned(namedTwice))
    }

    /** Sous Chef reads "a bit pale" and thinks of the step where the cake is baked. */
    @Test
    fun aHunchCountsWhereverItPointsTo() {
        val pale = namedTwice.cooked("a", 5.0, "a bit pale", fine, TrialMode.BEST)
        fun curve(knob: String, direction: Double) = pale.brainy { it.copy(beliefs = listOf(Belief(knob, direction, 1.0, trialId = "a"))) }.curve()
        val (preheat, bake) = pale.ovens()
        assertEquals(curve(preheat, 1.0), curve(bake, 1.0))
        val (hotter, cooler) = listOf(1.0, -1.0).map { curve(bake, it).mean }
        assertTrue("$hotter, $cooler", hotter.last() - hotter.first() > cooler.last() - cooler.first() + 1)
    }

    @Test
    fun aLinkCountsWhereverItPointsTo() {
        val pale = namedTwice.baked("a", 180.0, 6.0, -1.0)
        fun curve(vararg knobs: String) = pale.brainy { b -> b.copy(links = knobs.map { AxisLink("doneness", it, 2.0, DecidedBy.CHEF) }) }.curve()
        val (preheat, bake) = pale.ovens()
        assertEquals(curve(preheat), curve(bake))
        assertNotEquals(curve(), curve(bake))
    }

    @Test
    fun aRangeCountsWhereverItIsSet() {
        val dough = "Mix 500[g] flour, 325[g] water and 10[g] salt"
        val pizza = cake("Preheat the oven to 230[°C]", dough, "Bake at 230[°C] for 12[min]").baked("a", 230.0, 5.0, -2.0)
        val (preheat, bake) = pizza.ovens()
        fun RecipeDetails.limited(knob: String, low: Double, high: Double) = withKnob(knob) { it.copy(min = low, max = high, decidedBy = DecidedBy.CHEF) }
        fun RecipeDetails.range() = curve().x.let { it.first()..it.last() }
        assertEquals("as far as usual", 200.0..260.0, pizza.range())
        assertEquals(220.0..290.0, pizza.limited(preheat, 220.0, 290.0).range())
        assertEquals(220.0..290.0, pizza.limited(bake, 220.0, 290.0).range())
        assertEquals("both hold", 220.0..250.0, pizza.limited(preheat, 220.0, 290.0).limited(bake, 210.0, 250.0).range())
    }

    // ---------------------------------------------------------------- two temperatures

    /** The cake, and another way to bake it that starts hot. */
    private fun withHotStart(): RecipeDetails {
        val hot = listOf("Preheat the oven to 250[°C]", "Mix 250[g] flour, 150[g] sugar and 100[ml] oil", "Bake at 200[°C] for 40[min]").map { Step.Text(it) }
        val (recipe, versions) = Knobs.sync(
            namedTwice.recipe,
            namedTwice.versions + RecipeVersion(id = "hot", recipeId = "cake", name = "Hot start", steps = hot, createdAt = Kitchen.START + 1),
        )
        return RecipeDetails(recipe, versions, emptyList())
    }

    private fun Notebook.ovensOf(versionId: String): List<Int?> = sheets.first { it.version.id == versionId }.let { sheet ->
        sheet.amounts.filter { it.kind == AmountKind.TEMPERATURE }.map(sheet::columnOf)
    }

    /** What was learned about the oven of the one is about the heat the cake gets, not about preheating. */
    @Test
    fun whereItHasTwoTheLastOneIsTheOvenOfTheOtherVersion() {
        val notebook = Notebook(withHotStart(), Pantry())
        val (preheat, bake) = notebook.ovensOf("original")
        val (preheatHot, bakeHot) = notebook.ovensOf("hot")
        assertEquals("one oven", preheat, bake)
        assertEquals("the same heat", bake, bakeHot)
        assertNotEquals("another matter", bakeHot, preheatHot)
        val hot = notebook.sheets.first { it.version.id == "hot" }
        assertEquals("20 degrees more than the other one", 2.0, hot.position(hot.now)[bakeHot!!], 1e-9)
    }

    /** When rating, the cook has only corrected the line of the baking. */
    @Test
    fun aRunWithTwoTemperaturesCountsAsWhatItWasBakedAt() {
        val (_, bake) = namedTwice.ovens()
        val run = Notebook(namedTwice.cooked("a", 9.0, "", fine, TrialMode.BEST, bake to 200.0), Pantry()).run { runs.single().at[ovensOf("original")[0]!!] }
        assertEquals(2.0, run, 1e-9)
    }
}
