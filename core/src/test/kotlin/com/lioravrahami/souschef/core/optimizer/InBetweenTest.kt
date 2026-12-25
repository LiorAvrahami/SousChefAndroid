package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.chef.Kitchen
import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.chef.MapStore
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Too dry with 350 g of water, too wet with 420 g: the next try lies in between. But only if two dinners really say so, and only for as long. */
class InBetweenTest {
    private val bread = MainIngredient.hold(Kitchen.bread(), Pantry())

    private fun RecipeDetails.rated(moisture: Double?, salt: Double?, vararg changes: Pair<String, Double>): RecipeDetails {
        val answers = mapOf("moisture" to moisture, "salt" to salt).mapNotNull { (scale, answer) -> answer?.let { scale to it } }.toMap()
        return cooked("run${trials.size}", 6.0, "", answers, TrialMode.EXPLORE, *changes)
    }

    private fun RecipeDetails.lastCounts(trust: Double) =
        copy(trials = trials.dropLast(1) + trials.last().let { it.copy(extra = it.extra.copy(trust = trust)) })

    /** The least and the most water the next experiment may take, in grams; null when nothing speaks against any amount. */
    private fun RecipeDetails.water(versionId: String = "original"): Pair<Int, Int>? {
        val sheet = Notebook(this, Pantry()).sheets.first { it.version.id == versionId }
        val range = sheet.between[sheet.columnOf(sheet.amounts.first { it.knobId == "water" })] ?: return null
        fun grams(notches: Double) = (350 * 1.25.pow(notches)).roundToInt()
        return grams(range.start) to grams(range.endInclusive)
    }

    @Test
    fun tooLittleAndTooMuch() {
        assertEquals(350 to 420, bread.rated(-2.0, 0.0).rated(2.0, 0.0, "water" to 420.0).water())
        assertEquals(350 to 420, bread.rated(-1.0, null).rated(1.0, null, "water" to 420.0).water())
        assertEquals("closer and closer", 380 to 420, bread.rated(-2.0, 0.0).rated(2.0, 0.0, "water" to 420.0).rated(-1.0, 0.0, "water" to 380.0).water())
        assertNull("just right", bread.rated(-2.0, 0.0).rated(0.0, 0.0, "water" to 420.0).water())
        assertNull("the salt was another one", bread.rated(-2.0, 0.0).rated(2.0, 0.0, "water" to 420.0, "salt" to 13.0).water())
    }

    /** More water thins the salt as well: too salty before, bland now. That says nothing about the bread, which is still too dry. */
    @Test
    fun stillTooDryIsNotTooWet() {
        assertNull(bread.rated(-2.0, 1.0).rated(-1.0, -1.0, "water" to 390.0).water())
        assertNull("nor is still too wet", bread.rated(1.0, 1.0).rated(2.0, -1.0, "water" to 390.0).water())
        assertNull("bland both times", bread.rated(-2.0, -1.0).rated(2.0, -1.0, "water" to 420.0).water())
    }

    @Test
    fun aDinnerThatHardlyCountsProvesNothing() {
        assertNull(bread.rated(-2.0, 0.0).lastCounts(0.1).rated(2.0, 0.0, "water" to 420.0).water())
        assertNull(bread.rated(-2.0, 0.0).rated(2.0, 0.0, "water" to 420.0).lastCounts(0.4).water())
        assertEquals("with small doubts", 350 to 420, bread.rated(-2.0, 0.0).rated(2.0, 0.0, "water" to 420.0).lastCounts(0.8).water())
    }

    @Test
    fun aLaterDinnerMayShowOtherwise() {
        val slip = bread.rated(-1.0, 0.0).rated(1.0, 0.0, "water" to 390.0)
        assertEquals(350 to 390, slip.water())
        fun then(moisture: Double?, salt: Double?) = slip.rated(moisture, salt, "water" to 390.0, "salt" to 12.0)
        assertNull("too dry after all", then(-1.0, 0.0).water())
        assertNull("too salty, and not a word about water", then(null, 1.0).water())
        assertEquals("too wet again", 350 to 390, then(1.0, 1.0).water())
        assertEquals("no word at all", 350 to 390, then(null, null).water())
        assertEquals("it hardly counts", 350 to 390, then(-1.0, 0.0).lastCounts(0.1).water())
        assertNull("nor was so little water too dry", slip.rated(0.0, 1.0, "salt" to 12.0).water())
        assertEquals("what was believed before", 350 to 390, bread.rated(-1.0, 0.0, "water" to 390.0, "salt" to 12.0).rated(-1.0, 0.0).rated(1.0, 0.0, "water" to 390.0).water())
    }

    @Test
    fun anotherVersionIsAnotherDough() {
        val overnight = bread.current!!.steps.toMutableList().also {
            it[0] = Step.Text("Mix 500[g] flour, 440[g] water and 10[g] salt")
            it[1] = Step.Wait("Leave it in the fridge", 36_000)
        }
        val (recipe, versions) = Knobs.sync(
            bread.recipe, bread.versions + RecipeVersion(id = "cold", recipeId = "bread", name = "Overnight", steps = overnight, createdAt = Kitchen.START + 1),
        )
        val tried = RecipeDetails(recipe.copy(currentVersionId = "original"), versions, emptyList()).rated(-2.0, 0.0).rated(2.0, 0.0, "water" to 420.0)
        assertEquals("nobody knows better yet", 350 to 420, tried.water("cold"))
        val cold = Trial(
            "cold", "bread", "cold", RecipeText.values(versions.first { it.id == "cold" }.steps), TrialStatus.DONE, TrialMode.EXPLORE,
            Kitchen.START + 9 * Kitchen.DAY, Kitchen.START + 9 * Kitchen.DAY, overallScore = 7.0, axes = mapOf("moisture" to -1.0),
        )
        val both = tried.copy(trials = tried.trials + cold)
        assertNull("440 g is too dry for the cold one", both.water("cold"))
        assertEquals("which says nothing about the warm one", 350 to 420, both.water("original"))
    }

    /** Right are 440 g. The first bread was too dry, the second with 390 g as well, but the cook has tapped the wrong side. */
    @Test
    fun oneSlipDoesNotKeepTheBreadDryForGood() = runBlocking {
        val amounts = RecipeText.amounts(bread.current!!.steps).associate { it.knobId to it.index }
        val store = MapStore(bread)
        var clock = Kitchen.START
        val laboratory = Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { clock })
        val used = (0..9).map { n ->
            clock = Kitchen.START + (n + 1) * Kitchen.DAY
            val planned = laboratory.nextExperiment("bread")!!.values
            val values = if (n == 1) RecipeText.values(bread.current!!.steps).toMutableList().also { it[amounts.getValue("water")] = 390.0 } else planned
            fun off(knob: String, right: Double, steps: Double) = (steps * ln(values[amounts.getValue(knob)] / right) / ln(1.25)).coerceIn(-2.0, 2.0)
            val faults = mapOf("moisture" to off("water", 440.0, 2.2), "salt" to off("salt", 10.0, 1.0), "doneness" to off("bake_time", 40.0, 1.0))
            val answers = faults.mapValues { it.value.roundToInt().toDouble() } + if (n == 1) mapOf("moisture" to 1.0) else emptyMap()
            val score = ((9.5 - faults.values.sumOf { it * it }).coerceAtLeast(0.0) * 2).roundToInt() / 2.0
            store.update("bread") { it.copy(trials = it.trials + Trial("t$n", "bread", "original", values, TrialStatus.DONE, TrialMode.EXPLORE, clock, clock, score, answers)) }
            laboratory.afterRun("bread")
            values[amounts.getValue("water")]
        }
        assertTrue("never more than 390 g: $used", used.any { it > 400 })
        assertTrue("$used, and the recipe has ${store.all.getValue("bread").now("water")}", store.all.getValue("bread").now("water") in 410.0..470.0)
    }
}
