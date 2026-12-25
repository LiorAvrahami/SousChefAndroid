package com.lioravrahami.souschef.ui.rate

import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.session.measuredValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small decisions behind the rating form. */
class RunDraftTest {
    // ---------------------------------------------------------------- taste

    @Test
    fun tappingASideGoesFromABitToALotToNoAnswer() {
        val once = RunDraft().tasted("salt", 1)
        assertEquals(mapOf("salt" to 1.0), once.axes)
        val twice = once.tasted("salt", 1)
        assertEquals(mapOf("salt" to 2.0), twice.axes)
        assertEquals("no answer is not the same as just right", emptyMap<String, Double>(), twice.tasted("salt", 1).axes)
    }

    @Test
    fun theOtherSideAndTheMiddleReplaceTheAnswer() {
        val salty = RunDraft(axes = mapOf("salt" to 2.0, "moisture" to -1.0))
        assertEquals(mapOf("salt" to -1.0, "moisture" to -1.0), salty.tasted("salt", -1).axes)
        val right = salty.tasted("salt", 0)
        assertEquals(mapOf("salt" to 0.0, "moisture" to -1.0), right.axes)
        assertEquals(mapOf("moisture" to -1.0), right.tasted("salt", 0).axes)
    }

    @Test
    fun answersInWords() {
        assertEquals("Too dry", tasteWords("Too dry", 0))
        assertEquals("A bit too dry", tasteWords("Too dry", 1))
        assertEquals("Way too dry", tasteWords("Too dry", 2))
        assertEquals("A bit undercooked", tasteWords("Undercooked", 1))
        assertEquals("Very bland", tasteWords("Bland", 2))
        assertEquals("Very MSG-heavy", tasteWords("MSG-heavy", 2))
        assertEquals("ממש יבש", tasteWords("יבש", 2))
    }

    // ---------------------------------------------------------------- score

    @Test
    fun everyHalfPointCanBeHitOnTheScale() {
        val ruler = Ruler(width = 640f, height = 128f)
        (0..20).map { it / 2.0 }.forEach { score -> assertEquals(score, ruler.score(ruler.x(score.toFloat()) + 5f), 0.0) }
        assertEquals("beyond the ends", listOf(0.0, 10.0), listOf(ruler.score(-50f), ruler.score(900f)))
    }

    @Test
    fun theSameScoreAlwaysHasTheSameWord() {
        assertEquals(
            listOf("Inedible", "Not good", "So-so", "Okay", "Good", "Very good", "Excellent", "Perfect!"),
            (0..20).map { scoreWord(it / 2.0) }.distinct(),
        )
    }

    private fun run(id: String, at: Long, score: Double?, trust: Double = 1.0, status: TrialStatus = TrialStatus.DONE) = Trial(
        id = id, recipeId = "rice", versionId = "v", values = emptyList(), status = status, mode = TrialMode.BEST,
        createdAt = at, finishedAt = at, overallScore = score, extra = TrialExtra(trust = trust),
    )

    private fun marks(trialId: String?, at: Long, vararg runs: Trial) =
        RecipeDetails(Recipe(id = "rice", name = "Rice"), emptyList(), runs.toList()).scoreMarks(trialId, at).let { it.best?.score to it.last?.score }

    @Test
    fun otherRunsStandOnTheScale() {
        val now = run("now", 100, null, status = TrialStatus.IN_PROGRESS)
        assertEquals("the first rating has nothing to compare with", null to null, marks("now", 100, now))
        assertEquals("one other run is enough of a mark", null to 7.0, marks("now", 100, run("a", 1, 7.0), now))
        assertEquals(8.5 to 7.0, marks("now", 100, run("a", 1, 8.5), run("b", 2, 7.0), now))
        assertEquals("ignored runs are no measure", null to 7.0, marks("now", 100, run("a", 1, 7.0), run("burnt", 2, 1.0, trust = 0.0), now))
        val three = arrayOf(run("a", 1, 6.0), run("b", 2, 7.0), run("c", 3, 9.0))
        assertEquals("an old run is compared with the one before it, and with the best of all", 9.0 to 6.0, marks("b", 2, *three))
        assertEquals("the oldest one with the best", 9.0 to null, marks("a", 1, run("a", 1, 6.0), run("c", 3, 9.0)))
    }

    // ---------------------------------------------------------------- amounts

    private val steps = listOf(Step.Text("Add 414[g] water, 100[g] rice and 1[tsp] salt"), Step.Wait("Microwave", 900), Step.Text("Bake at 180[°C]"))
    private val planned = listOf(414.0, 100.0, 1.0, 900.0, 180.0)

    private fun amounts(scale: Double = 1.0, opened: List<Double> = planned, overrun: Map<Int, Int> = emptyMap(), timed: Set<Int> = emptySet()) =
        RunAmounts(steps, planned, opened, scale, AmountFormatter(), overrun, timed)

    @Test
    fun stepsAreMeasurableAndPassTheAmountOfThePlan() {
        val all = amounts()
        assertEquals("up to the next round number", 415.0, all.step(0, 414.0, up = true)!!, 1e-9)
        assertEquals("414 lies between 415 and 410 and is not jumped over", 414.0, all.step(0, 415.0, up = false)!!, 1e-9)
        assertEquals(410.0, all.step(0, 414.0, up = false)!!, 1e-9)
        assertEquals("finer below 100 g", 99.0, all.step(1, 100.0, up = false)!!, 1e-9)
        assertEquals(105.0, all.step(1, 100.0, up = true)!!, 1e-9)
        assertEquals("times", listOf(960.0, 870.0), listOf(all.step(3, 900.0, up = true)!!, all.step(3, 900.0, up = false)!!))
        assertEquals("temperatures", listOf(185.0, 175.0), listOf(all.step(4, 180.0, up = true)!!, all.step(4, 180.0, up = false)!!))
    }

    private val moonDust = listOf(Step.Text("Add 3[cups] of moon dust"))

    @Test
    fun everyTapShowsSomethingNew() {
        // Without a known weight only cups are shown, and those are rounded to what fits together from a few of them.
        val all = RunAmounts(moonDust, listOf(3.0), listOf(3.0), 1.0, AmountFormatter())
        fun text(value: Double) = all.rows(listOf(value)).single().text
        var amount = 3.0
        val seen = mutableListOf(text(amount))
        repeat(6) {
            amount = all.step(0, amount, up = true)!!
            seen += text(amount)
        }
        assertTrue("$seen", seen.all { "cup" in it })
        assertEquals("no tap without a visible change: $seen", seen.size, seen.toSet().size)
        repeat(12) { amount = all.step(0, amount, up = false)!! }
        assertTrue(amount < 3)
        repeat(20) { if (amount < 3) amount = all.step(0, amount, up = true)!! }
        assertEquals("the way back leads through the amount of the recipe", 3.0, amount, 0.0)
        assertNull(all.rows(listOf(amount)).single().remark)
    }

    @Test
    fun amountsThatLookAlikeAreToldApartByNumbers() {
        val row = RunAmounts.differences(moonDust, listOf(3.0625), 1.0, AmountFormatter()).single()
        assertEquals("Moon dust: 3.06 cups instead of 3 cups", row.summary)
    }

    @Test
    fun anAmountNeverBecomesNothing() {
        val all = amounts()
        var salt = 1.0
        repeat(20) { salt = all.step(2, salt, up = false) ?: salt }
        assertTrue(salt > 0)
        assertNull(all.step(2, salt, up = false))
        assertFalse(all.rows(listOf(414.0, 100.0, salt, 900.0, 180.0))[2].canBeLess)
        assertNotEquals(null, all.step(2, salt, up = true))
    }

    @Test
    fun aDoubleBatchIsShownAndCorrectedAsTheCookMeasuredIt() {
        val double = amounts(scale = 2.0)
        val rows = double.rows(planned)
        assertEquals(listOf("828 g", "200 g"), rows.take(2).map { it.text })
        assertEquals("times do not double", "15 min", rows[3].text)
        val more = double.step(1, 100.0, up = true)!!
        assertEquals("205 g of a double batch", 102.5, more, 1e-9)
        assertEquals("instead of 200 g", double.rows(planned.toMutableList().also { it[1] = more })[1].remark)
    }

    @Test
    fun differencesFromTheRecipe() {
        val values = listOf(440.0, 100.0, 1.0, 1020.0, 180.0)
        val double = RunAmounts.differences(steps, values, 2.0, AmountFormatter())
        assertEquals(listOf("Water: 880 g instead of 828 g", "Microwave: 17 min instead of 15 min"), double.map { it.summary })
        assertTrue("nothing to compare", RunAmounts.differences(steps, values.drop(1), 1.0, AmountFormatter()).isEmpty())
    }

    /** "Preheat the oven to 180 °C ... bake at 180 °C" are two places in the text and one oven. Two salts are two salts. */
    @Test
    fun everyThingHasOneLine() {
        val cake = listOf(
            Step.Text("Preheat the oven to 180[°C]"), Step.Text("Mix 200[g] flour with 2[g] salt"), Step.Text("Bake at 180[°C] for 40[min]"),
            Step.Text("Sprinkle it with 1[g] salt"),
        )
        val usual = RecipeText.values(cake)
        val all = RunAmounts(cake, usual, usual, 1.0, AmountFormatter())
        assertEquals(listOf("Oven", "Flour", "Salt (step 2)", "Bake", "Salt (step 4)"), all.rows(usual).map { it.name })
        val answers = RunAnswers({ all }).also { it.open(RunDraft(values = usual)) }
        answers.amount(0, up = true)
        assertEquals("one tap for both places", listOf(185.0, 185.0), listOf(answers.draft!!.values[0], answers.draft!!.values[3]))
        assertEquals(mapOf(0 to 185.0, 3 to 185.0), answers.corrected)
        val two = usual.toMutableList().also { it[3] = 200.0 }
        assertEquals("a run with two temperatures", listOf("180 °C", "200 °C"), all.rows(two).filter { it.name == "Oven" }.map { it.text })
    }

    @Test
    fun whatTheTimerNoticedIsMarkedUntilTheCookKnowsBetter() {
        val opened = planned.toMutableList().also { it[3] = 1020.0 }
        val all = amounts(opened = opened, timed = setOf(3))
        val row = all.rows(opened)[3]
        assertTrue(row.timed)
        assertEquals("Microwave: 17 min instead of 15 min", row.summary)
        assertEquals(1, all.rows(opened).count { it.remark != null })
        val corrected = all.rows(opened.toMutableList().also { it[3] = 960.0 })[3]
        assertFalse(corrected.timed)
        assertEquals("instead of 15 min", corrected.remark)
    }

    @Test
    fun comingLateAfterAnAlarmIsMentioned() {
        val row = amounts(overrun = mapOf(3 to 290)).rows(planned)[3]
        assertEquals("Microwave: stopped 4 min after the alarm", row.summary)
        assertTrue(row.timed)
    }

    @Test
    fun measuredTimesAreRoundedToWhatOneWouldWriteDown() {
        val trial = Trial(
            recipeId = "rice", versionId = "v", values = listOf(414.0, 100.0, 1.0, 1028.0, 180.0), status = TrialStatus.IN_PROGRESS,
            mode = TrialMode.BEST, extra = TrialExtra(planned = planned),
        )
        assertEquals("the odd amount of water was planned that way", listOf(414.0, 100.0, 1.0, 1020.0, 180.0), trial.measuredValues(steps))
        assertEquals("a recipe that was rewritten", trial.values, trial.measuredValues(steps.take(1)))
    }

    // ---------------------------------------------------------------- half-finished answers

    @Test
    fun halfFinishedAnswersStayWithTheOpenRun() {
        val open = Trial(id = "t", recipeId = "rice", versionId = "v", values = listOf(414.0, 900.0), status = TrialStatus.IN_PROGRESS, mode = TrialMode.BEST)
        val draft = RunDraft(score = 7.5, axes = mapOf("salt" to 1.0), comment = "Nice, but ", values = listOf(420.0, 900.0))
        val kept = open.withHalfFinished(draft, corrected = mapOf(0 to 420.0))
        assertEquals(TrialStatus.IN_PROGRESS, kept.status)
        assertEquals("the plan is not forgotten", listOf(414.0, 900.0), kept.extra.planned)
        assertEquals(draft.copy(versionId = "v", cookedAt = open.createdAt), RunDraft.of(kept))
        assertEquals("the plan stays the plan", listOf(414.0, 900.0), kept.withHalfFinished(draft, mapOf(0 to 430.0)).extra.planned)
        val measured = open.copy(values = listOf(414.0, 1080.0), extra = TrialExtra(planned = open.values))
        assertEquals("a time measured after the page was opened", listOf(420.0, 1080.0), measured.withHalfFinished(draft, mapOf(0 to 420.0)).values)
        val rated = open.copy(status = TrialStatus.DONE, overallScore = 8.0)
        assertEquals("a rating is never overwritten by an earlier draft", rated, rated.withHalfFinished(draft, mapOf(0 to 420.0)))
    }

    @Test
    fun hebrewNamesDoNotTearASentenceApart() {
        assertEquals("Water", "Water".isolated())
        assertEquals("You changed ⁨קמח⁩: 500 g → 520 g, ⁨שמן זית⁩: 2 tbsp → 3 tbsp.", "You changed קמח: 500 g → 520 g, שמן זית: 2 tbsp → 3 tbsp.".withNamesIsolated())
        assertEquals("a Hebrew sentence reads from the right anyway", "יותר מים: 520 g", "יותר מים: 520 g".withNamesIsolated())
        assertEquals("\u2068קמח\u2069: 500 g instead of 480 g", AmountRow(0, "קמח", "500 g", insteadOf = "480 g").summary)
    }
}
