package com.lioravrahami.souschef.ui.workshop

import androidx.compose.ui.geometry.Offset
import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DefaultAxes
import com.lioravrahami.souschef.core.model.Estimate
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Amount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the charts show and the sentences next to them. */
class WorkshopWordsTest {
    private fun run(id: Int, score: Double, ignored: Boolean = false) = ScoredRun("r$id", id.toLong(), score, isExperiment = id % 2 == 0, ignored)

    // ---------------------------------------------------------------- the score chart

    @Test
    fun theBestSoFarOnlyRisesAndSkipsRunsThatDoNotCount() {
        val runs = listOf(run(0, 9.5, ignored = true), run(1, 6.0), run(2, 5.0), run(3, 8.0), run(4, 10.0, ignored = true), run(5, 7.5))
        assertEquals(listOf(null, 6.0, 6.0, 8.0, 8.0, 8.0), bestSoFar(runs))
        assertEquals(emptyList<Double?>(), bestSoFar(emptyList()))
    }

    @Test
    fun theAxisGoesDownOnlyAsFarAsNeeded() {
        fun ticks(vararg scores: Double) = ChartFrame(scores.mapIndexed { i, s -> run(i, s) }, 300f, 0f, 100f).ticks
        assertEquals(listOf(4, 6, 8, 10), ticks(6.0, 8.5))
        assertEquals(listOf(2, 4, 6, 8, 10), ticks(3.5, 8.5))
        assertEquals(listOf(0, 2, 4, 6, 8, 10), ticks(0.0, 10.0))
    }

    @Test
    fun aFingerFindsTheNearestRun() {
        val runs = listOf(run(0, 6.0), run(1, 9.0), run(2, 7.0))
        val frame = ChartFrame(runs, 300f, top = 0f, bottom = 120f)
        assertEquals(50f, frame.x(0), 0f)
        assertEquals(20f, frame.y(9.0), 1e-3f)
        assertEquals("r1", frame.runAt(Offset(150f, 20f)).trialId)
        assertEquals("the right column is enough", "r1", frame.runAt(Offset(140f, 119f)).trialId)
        assertEquals("between two columns the height decides", "r2", frame.runAt(Offset(200f, 60f)).trialId)
        assertEquals("r0", frame.runAt(Offset(-5f, 500f)).trialId)
    }

    // ---------------------------------------------------------------- one sentence per curve

    private val water = Amount(0, 0, 0, "water", 400.0, "g", "water", AmountKind.INGREDIENT, null)

    /** A hill with its top at [best]. */
    private fun hill(best: Double, height: Double, doubt: Double, sweet: Double): KnobInsight {
        val x = List(25) { 200.0 + it * 400 / 24 }
        val mean = x.map { 8.0 - height * ((it - best) / 400).let { d -> d * d } * 4 }
        return KnobInsight("water", 1.0, x, mean, mean.map { it - doubt }, mean.map { it + doubt }, best - sweet, best + sweet)
    }

    @Test
    fun aCurveIsPutIntoOneSentence() {
        assertEquals(Verdict.MORE, hill(500.0, 3.0, 0.5, 150.0).verdict(400.0))
        assertEquals(Verdict.LESS, hill(300.0, 3.0, 0.5, 40.0).verdict(400.0))
        assertEquals(Verdict.RIGHT, hill(410.0, 3.0, 0.5, 90.0).verdict(400.0))
        assertEquals("the best could be anywhere", Verdict.UNKNOWN, hill(410.0, 2.0, 1.5, 160.0).verdict(400.0))
        assertEquals("flat, and I am sure of it", Verdict.HARDLY_MATTERS, hill(400.0, 0.5, 0.4, 150.0).verdict(400.0))
        assertEquals("flat because nothing is known", Verdict.UNKNOWN, hill(400.0, 0.5, 1.8, 150.0).verdict(400.0))
        assertEquals(500.0, hill(500.0, 3.0, 0.5, 40.0).peak, 9.0)
    }

    @Test
    fun theSentencesFitWhatIsMeasured() {
        fun words(verdict: Verdict, amount: Amount, peak: String) = verdict.inWords(amount, peak).replace('\u00A0', ' ')
        assertEquals("More water would probably be better: about 440 g.", words(Verdict.MORE, water, "440 g"))
        assertEquals("Less water would probably be better: about 350 g.", words(Verdict.LESS, water, "350 g"))
        val eggs = water.copy(name = "eggs", unit = "")
        assertEquals("Fewer eggs would probably be better: about 2.", words(Verdict.LESS, eggs, "2"))
        val bake = water.copy(name = "bake", unit = "min", kind = AmountKind.TIME)
        assertEquals("Longer would probably be better: about 25 min.", words(Verdict.MORE, bake, "25 min"))
        val oven = water.copy(name = "oven", unit = "°C", kind = AmountKind.TEMPERATURE)
        assertEquals("Cooler would probably be better: about 180 °C.", words(Verdict.LESS, oven, "180 °C"))
        assertEquals("Seems right as it is.", words(Verdict.RIGHT, water, ""))
        assertTrue("a Hebrew name keeps to itself", "\u2068מים\u2069" in words(Verdict.MORE, water.copy(name = "מים"), "440 g"))
    }

    @Test
    fun theOutlookSaysWhereTheRecipeStands() {
        fun insight(now: Double, possible: Double) = Insight(9, Estimate(now, 0.5), Estimate(possible, 0.5))
        assertTrue(outlook(null, runs = 0).startsWith("After the first run"))
        assertTrue(outlook(null, runs = 9).startsWith("I'm working out"))
        assertEquals("I expect your recipe to score about 7.9 as it is, and about 8.6 with better amounts.", outlook(insight(7.9, 8.64), runs = 9))
        assertEquals("I expect your recipe to score about 8.5 as it is.", outlook(insight(8.5, 8.6), runs = 9))
    }

    // ---------------------------------------------------------------- what the cook said

    private fun trial(axes: Map<String, Double> = emptyMap(), extra: TrialExtra = TrialExtra()) = Trial(
        "t", "r", "v", listOf(1.0), TrialStatus.DONE, TrialMode.BEST, createdAt = 1, overallScore = 7.0, axes = axes, extra = extra,
    )

    @Test
    fun answersBecomeWords() {
        val said = tastes(
            trial(mapOf("moisture" to -2.0, "doneness" to 0.0), TrialExtra(readAxes = mapOf("salt" to -1.0, "moisture" to 2.0))),
            DefaultAxes.all,
        )
        assertEquals(listOf(Taste("Way too dry"), Taste("A bit bland", readByChef = true), Taste("Just right: doneness")), said)
        assertEquals("Very burnt", DefaultAxes.all[1].inWords(2.0))
        assertEquals(emptyList<Taste>(), tastes(trial(), DefaultAxes.all))
    }

    /** "Just right: too sweet" would say the opposite of what was answered. */
    @Test
    fun theCooksOwnQuestionsAreNamedByWhatTheyAreAbout() {
        fun justRight(low: String, high: String) =
            tastes(trial(mapOf("q" to 0.0, "salt" to 0.0)), DefaultAxes.all + RatingAxis("q", low, high)).single().text
        assertEquals("Just right: salt, sweet", justRight("Not sweet enough", "Too sweet"))
        assertEquals("Just right: salt, garlic", justRight("Too little garlic", "Too much garlic"))
        assertEquals("Just right: salt, spicy", justRight("Boring", "Way too spicy"))
        assertEquals("Just right: salt, rubbery", justRight("Falls apart", "Rubbery"))
        assertEquals("Just right: salt, מתוק", justRight("לא מתוק", "מתוק מדי"))
    }

    @Test
    fun doubtfulRunsSayWhy() {
        assertNull(doubt(trial()))
        assertEquals("Doesn't count: forgot it", doubt(trial(extra = TrialExtra(trust = 0.0, trustReason = "forgot it"))))
        assertEquals("Counts less", doubt(trial(extra = TrialExtra(trust = 0.5))))
    }

    @Test
    fun historiesAreCounted() {
        assertEquals("never cooked", history(0, 0))
        assertEquals("1 run", history(1, 0))
        assertEquals("12 runs, 1 experiment", history(12, 1))
        assertEquals("12 runs, 7 experiments", history(12, 7))
    }
}
