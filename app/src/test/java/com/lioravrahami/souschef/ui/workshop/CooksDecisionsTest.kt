package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.chef.AxisDecision
import com.lioravrahami.souschef.core.chef.DecisionRules
import com.lioravrahami.souschef.core.chef.Decisions
import com.lioravrahami.souschef.core.chef.KnobDecision
import com.lioravrahami.souschef.core.chef.VersionIdea
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.editor.Draft
import com.lioravrahami.souschef.ui.editor.RecipeEdit
import com.lioravrahami.souschef.ui.editor.Way
import com.lioravrahami.souschef.ui.rate.withRecipeFrom
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the cook decides in the workshop, how it reads afterwards, and what can be taken back. */
class CooksDecisionsTest {
    private val day = 24L * 3600 * 1000
    private val noon = 1_790_000_000_000

    private fun bread(): RecipeDetails {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "bread", name = "Bread", createdAt = noon),
            listOf(
                RecipeVersion(
                    id = "v1", recipeId = "bread", name = "Original", createdAt = noon,
                    steps = listOf(Step.Text("Mix 500[g] flour, 350[g] water and 10[g] salt"), Step.Wait("Let the dough rise", 3600), Step.Text("Bake at 230[°C] for 40[min]")),
                ),
                RecipeVersion(
                    id = "v2", recipeId = "bread", name = "Overnight", createdAt = noon + 1, parentVersionId = "v1",
                    steps = listOf(Step.Text("Mix 500[g] flour, 380[g] water and 10[g] salt"), Step.Text("Bake at 230[°C] for 40[min]")),
                ),
            ),
        )
        return RecipeDetails(recipe.copy(currentVersionId = "v1"), versions, emptyList())
    }

    private fun RecipeDetails.cooked(id: String, score: Double, daysLater: Int, version: String = "v1", trust: Double = 1.0, vararg changes: Pair<String, Double>): RecipeDetails {
        val values = RecipeText.amounts(version(version)!!.steps).map { a -> changes.toMap()[a.knobId] ?: a.value }
        val at = noon + daysLater * day
        return copy(
            trials = trials + Trial(id, "bread", version, values, TrialStatus.DONE, TrialMode.EXPLORE, at, at, score, extra = TrialExtra(trust = trust)),
        )
    }

    private fun describe(d: RecipeDetails) = RecipeDescriber(d, AmountFormatter())

    private fun notes(d: RecipeDetails) = describe(d).notebook().filterIsInstance<NotebookEntry.Note>()

    /** "Preheat to 180 °C ... bake at 180 °C" */
    private fun cake(): RecipeDetails {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "bread", name = "Cake", createdAt = noon),
            listOf(
                RecipeVersion(
                    id = "v1", recipeId = "bread", name = "Original", createdAt = noon,
                    steps = listOf(
                        Step.Text("Preheat the oven to 180[°C]"), Step.Text("Mix 250[g] flour with 2[g] salt and 3[] eggs"), Step.Text("Bake at 180[°C] for 40[min]"),
                        Step.Text("Sprinkle it with 1[g] salt"),
                    ),
                ),
            ),
        )
        return RecipeDetails(recipe, versions, emptyList())
    }

    @Test
    fun oneOvenHasOneSwitch() {
        fun oven(d: RecipeDetails) = describe(d).tweaks(null, thinking = false).single { "oven" in it.name.lowercase() }
        val ids = RecipeText.amounts(cake().current!!.steps).filter { it.unit == "°C" }.map { it.knobId }
        assertEquals(2, ids.size)
        assertTrue(oven(cake()).tuning)

        val fixed = cake().allowTweaks(oven(cake()).amount.knobId, on = false, "Oven temperature", noon)
        assertFalse(oven(fixed).tuning)
        assertEquals(DecidedBy.COOK, oven(fixed).decidedBy)
        assertEquals("the word counts for both places", listOf(DecidedBy.COOK to false, DecidedBy.COOK to false), ids.map { fixed.knob(it)!!.decidedBy to fixed.knob(it)!!.tuning })
        val free = fixed.allowTweaks(oven(fixed).amount.knobId, on = true, "Oven temperature", noon + 1)
        assertTrue(oven(free).tuning)

        // Sous Chef or an old lock may have fixed only the second place.
        val second = cake().let { d -> d.copy(recipe = d.recipe.copy(brain = d.brain.copy(knobs = d.brain.knobs.map { if (it.id == ids[1]) it.copy(tuning = false, reason = "Fine as it is") else it }))) }
        assertFalse("then the oven is fixed", oven(second).tuning)
        assertEquals("Fine as it is", oven(second).reason)
        assertTrue("and one tap sets it free", oven(second.allowTweaks(ids[0], on = true, "Oven temperature", noon)).tuning)
    }

    /** Sous Chef may have set the limits where the cake is baked, and the page shows the oven where it is preheated. */
    @Test
    fun oneOvenHasOneRange() {
        val bake = RecipeText.amounts(cake().current!!.steps).last { it.unit == "°C" }.knobId
        val limited = cake().let { d ->
            d.copy(recipe = d.recipe.copy(brain = d.brain.copy(knobs = d.brain.knobs.map { if (it.id == bake) it.copy(min = 170.0, max = 230.0, decidedBy = DecidedBy.CHEF, reason = "It was pale") else it })))
        }
        val oven = describe(limited).tweaks(null, thinking = false).single { "oven" in it.name.lowercase() }
        assertEquals(170.0 to 230.0, oven.range.low to oven.range.high)
        assertEquals("It was pale", oven.reason)
    }

    @Test
    fun namesakesSayWhereTheyAre() {
        val salts = describe(cake()).tweaks(null, thinking = false).filter { "salt" in it.name.lowercase() }
        assertEquals(listOf("Salt (step 2)" to "Mix flour with salt and eggs", "Salt (step 4)" to "Sprinkle it with salt"), salts.map { it.name to it.where })
        assertNull(describe(cake()).tweaks(null, thinking = false).single { it.name == "Flour" }.where)
    }

    @Test
    fun aDinnerForManySaysThatItDoesNotCount() {
        val d = bread().cooked("one", 7.0, 1).cooked("two", 7.0, 2).cooked("guests", 4.0, 3).let { d -> d.copy(trials = d.trials.dropLast(1) + d.trials.last().copy(scale = 3.0)) }
        val runs = describe(d).notebook().filterIsInstance<NotebookEntry.Run>().associate { it.trialId to it.doubt }
        assertEquals(mapOf("guests" to "Doesn't count: 3× batch", "two" to null, "one" to null), runs)
    }

    @Test
    fun theCookMayAskTheirOwnQuestions() {
        val asked = bread().askAbout("not sour enough ", " too sour", noon)
        val axis = asked.recipe.customAxes.single()
        assertEquals(RatingAxis("too_sour", "Not sour enough", "Too sour"), axis)
        assertEquals("After a meal I also ask: “Not sour enough” or “Too sour”?", notes(asked).single().text)
        assertSame("already asked", asked, asked.askAbout("Not sour enough", "too sour", noon))
        assertSame("one end is no scale", asked, asked.askAbout("Pale", " ", noon))
        assertEquals("too_sour_2", asked.askAbout("Too bitter", "Too sour", noon).recipe.customAxes.last().id)

        val stopped = asked.stopAskingAbout("too_sour", noon + 1)
        assertTrue(stopped.recipe.customAxes.isEmpty())
        val suggestion = Decisions(newAxes = listOf(AxisDecision("too_sour", "Not sour enough", "Too sour", "You wrote about it")))
        assertTrue("Sous Chef does not bring it up again", DecisionRules.apply(stopped, suggestion, emptySet(), noon + 2).details.recipe.customAxes.isEmpty())
        assertSame("the app's own questions stay", stopped, stopped.stopAskingAbout("moisture", noon))
    }

    @Test
    fun aSwitchedOffAmountIsTheCooksDecisionAndCanBeTakenBack() {
        val before = bread()
        val fixed = before.allowTweaks("salt", on = false, "Salt", noon + day)
        val knob = fixed.knob("salt")!!
        assertFalse(knob.tuning)
        assertEquals(DecidedBy.COOK, knob.decidedBy)
        val note = fixed.labNotes.single()
        assertEquals("Salt: stays as it is.", note.text)
        assertEquals(DecidedBy.COOK, note.by)
        assertEquals(LabChange.KnobChanged(before.knob("salt")!!, knob), note.change)
        assertSame("a second tap changes nothing", fixed, fixed.allowTweaks("salt", on = false, "Salt", noon + 2 * day))
        assertSame(before, before.allowTweaks("no such thing", on = false, "", noon))

        assertTrue(notes(fixed).single().canUndo)
        val undone = DecisionRules.undo(fixed, note.id)
        assertTrue(undone.knob("salt")!!.tuning)
        assertFalse("only once", notes(undone).single().canUndo)
        assertTrue(notes(undone).single().undone)
    }

    @Test
    fun sousChefAndTheTweaksCallAnAmountTheSame() {
        val decision = Decisions(knobs = listOf(KnobDecision("bake_time", tuning = false, why = "You like the crust.")))
        val fixed = DecisionRules.apply(bread(), decision, emptySet(), noon + day).details
        assertEquals("No more changes to: bake time. You like the crust.", notes(fixed).single().text)
        val tweak = describe(fixed).tweaks(insight = null, thinking = false).last()
        assertEquals("Bake time", tweak.name)
        assertEquals("You like the crust.", tweak.reason)
        assertEquals(DecidedBy.CHEF, tweak.decidedBy)
    }

    @Test
    fun limitsAreSetAndGivenUpAgain() {
        val limited = bread().limitTweaks("water", 300.0, 400.0, "Water: between 300 g and 400 g.", noon + day)
        val tweak = describe(limited).tweaks(insight = null, thinking = false).first { it.amount.knobId == "water" }
        assertEquals(300.0 to 400.0, tweak.range.low to tweak.range.high)
        assertEquals("300 g" to "400 g", tweak.range.lowText to tweak.range.highText)
        assertTrue(tweak.range.chosen)
        val usual = limited.limitTweaks("water", null, null, "Water: back to the usual range.", noon + 2 * day)
        assertNull(usual.knob("water")!!.min)
        assertEquals("only the last decision can be taken back", listOf(true, false), notes(usual).map { it.canUndo })

        val left = usual.leaveToChef("water", "Water", noon + 3 * day)
        assertEquals(DecidedBy.APP, left.knob("water")!!.decidedBy)
        assertSame(left, left.leaveToChef("water", "Water", noon + 4 * day))
    }

    /** Another version may measure the same thing in cups, and the knob may still remember that. */
    @Test
    fun limitsAreKeptInTheUnitTheCookHasSeen() {
        val inCups = bread().let { d ->
            d.copy(recipe = d.recipe.copy(brain = d.brain.copy(knobs = d.brain.knobs.map { if (it.id == "water") it.copy(unit = "cups", min = 1.0, max = 2.0) else it })))
        }
        fun range(d: RecipeDetails) = describe(d).tweaks(insight = null, thinking = false).first { it.amount.knobId == "water" }.range
        assertEquals("one to two cups", "240 g" to "480 g", range(inCups).run { lowText to highText })
        val limited = inCups.limitTweaks("water", 300.0, 400.0, "Water: between 300 g and 400 g.", noon + day)
        assertEquals("g", limited.knob("water")!!.unit)
        assertEquals("300 g" to "400 g", range(limited).run { lowText to highText })
        val undone = DecisionRules.undo(limited, limited.labNotes.single().id)
        assertEquals("taken back with its unit", "240 g" to "480 g", range(undone).run { lowText to highText })
    }

    @Test
    fun anotherVersionBecomesTheRecipeAndBack() {
        val before = bread().putAway("v2", away = true)
        assertTrue(before.version("v2")!!.archived)
        assertSame("today's recipe stays where it is", before, before.putAway("v1", away = true))
        val after = before.useVersion("v2", noon + day)
        assertEquals("v2", after.current!!.id)
        assertFalse(after.version("v2")!!.archived)
        assertSame(after, after.useVersion("v2", noon + day))
        val note = notes(after).single()
        assertEquals("“Overnight” is now your recipe.", note.text)
        assertTrue(note.canUndo)
        assertEquals("v1", DecisionRules.undo(after, note.noteId).current!!.id)
    }

    /** The first number is the one the cook has seen: cups stay cups, whatever another version of the recipe is measured in. */
    @Test
    fun limitsMeanWhatTheCookHasSeen() {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "bread", name = "Rice", createdAt = noon),
            listOf(
                RecipeVersion("v1", "bread", "In cups", listOf(Step.Text("Add 1.75[cups] water to 1[cups] rice")), createdAt = noon),
                RecipeVersion("v2", "bread", "In grams", listOf(Step.Text("Add 420[g] water to 1[cups] quinoa")), createdAt = noon + 1, parentVersionId = "v1"),
            ),
        )
        val rice = RecipeDetails(recipe, versions, emptyList()).useVersion("v1", noon).let { Knobs.settle(it) }
        fun water(d: RecipeDetails) = describe(d).tweaks(insight = null, thinking = false).first { it.amount.knobId == "water" }.range.run { low to high }
        val limited = rice.limitTweaks("water", 1.5, 2.0, "Water: between 1½ cups and 2 cups.", noon)
        assertEquals(1.5 to 2.0, water(limited))
        assertEquals("cups", limited.knob("water")!!.unit)
        val grams = Knobs.settle(limited.useVersion("v2", noon))
        assertEquals(360.0 to 480.0, water(grams))
        assertEquals(listOf("Water", "Quinoa"), describe(grams).tweaks(insight = null, thinking = false).map { it.name })
        assertEquals("there and back", 1.5 to 2.0, water(Knobs.settle(grams.useVersion("v1", noon))))
        // The sheet was open when another version became the recipe, and still showed cups.
        val late = Knobs.settle(Knobs.settle(rice.useVersion("v2", noon)).limitTweaks("water", 1.5, 2.0, "Water: between 1½ cups and 2 cups.", noon, unit = "cups"))
        assertEquals(360.0 to 480.0, water(late))
        assertSame("nothing new", limited, limited.limitTweaks("water", 1.5, 2.0, "Water: between 1½ cups and 2 cups.", noon))
    }

    /**
     * The cook uses, puts away, takes back and rewrites versions as they like, in any order. Whatever comes of it: today's recipe can be cooked
     * and experimented with, its knobs speak its language, and “Taken back” is never a lie.
     */
    @Test
    fun whateverTheCookDoesThereIsARecipe() = repeat(40) { seed ->
        val random = Random(seed)
        var now = noon + 10 * day
        var d = bread().cooked("a", 6.0, 1).cooked("b", 8.0, 2, changes = arrayOf("water" to 385.0)).cooked("c", 7.0, 3, version = "v2")
        val story = mutableListOf<String>()
        repeat(12) {
            now += day
            val version = d.versions[random.nextInt(d.versions.size)]
            val undoable = notes(d).filter { it.canUndo }
            val before = d
            d = when (random.nextInt(7)) {
                0 -> d.useVersion(version.id, now).also { story += "use ${version.name}" }
                1 -> d.putAway(version.id, away = random.nextBoolean()).also { story += "put away ${version.name}" }
                2 -> d.rewrite(version, now, if (random.nextBoolean()) Way.REPLACE else Way.KEEP_BOTH).also { story += "rewrite ${version.name}" }
                3 -> d.newIdea(version, now).also { story += "idea" }
                4 -> d.withRecipeFrom(d.trials[random.nextInt(d.trials.size)].id, now, AmountFormatter()).also { story += "choose a run" }
                else -> undoable.randomOrNull(random)?.let { note -> DecisionRules.undo(d, note.noteId, now).also { story += "undo “${note.text}”" } } ?: d
            }.let { Knobs.settle(it) }

            val current = d.current!!
            val told = "$seed: $story"
            assertFalse(told, current.archived)
            RecipeText.amounts(current.steps).forEach { amount -> assertEquals(told, amount.unit, d.knob(amount.knobId)!!.unit) }
            notes(d).filter { note -> note.undone && notes(before).none { it.noteId == note.noteId && it.undone } }.forEach { note ->
                assertEquals("$told is no change", false, before.current == current && before.recipe.brain.knobs == d.recipe.brain.knobs && before.versions == d.versions)
                val change = d.labNotes.first { it.id == note.noteId }.change
                if (change is LabChange.RecipeImproved && change.previousVersionId != null) assertTrue("$told: ${current.name}", current.id != change.versionId)
            }
        }
        if (seed % 10 == 0) assertTrue("$story", Lab().plan(d).let { plan -> d.version(plan.versionId)!!.let { !it.archived } })
    }

    private var ideas = 0

    /** Sous Chef has another way to do it. */
    private fun RecipeDetails.newIdea(base: RecipeVersion, now: Long): RecipeDetails {
        val steps = listOf(Step.Text("Fold it ${++ideas} times")) + base.steps
        return DecisionRules.apply(this, Decisions(newVersion = listOf(VersionIdea(base.id, "Idea $ideas", steps, "Try it"))), emptySet(), now).details
    }

    private fun RecipeDetails.rewrite(version: RecipeVersion, now: Long, way: Way): RecipeDetails {
        val draft = Draft.of(recipe, version).append(listOf(Step.Text("Sprinkle ${1 + versions.size}[g] seeds on top")))
        return RecipeEdit(draft, AmountFormatter(), now).applyTo(this, way)
    }

    @Test
    fun runsAreComparedWithTodaysRecipe() {
        val d = bread()
            .cooked("a", 7.0, 1)
            .cooked("b", 8.0, 2, changes = arrayOf("water" to 385.0, "salt" to 12.0))
            .cooked("c", 6.0, 3, version = "v2")
            .cooked("d", 2.0, 4, trust = 0.0)
        val runs = describe(d).notebook().filterIsInstance<NotebookEntry.Run>().associateBy { it.trialId }
        assertEquals("newest first", listOf("d", "c", "b", "a"), describe(d).notebook().map { it.key })
        assertEquals(emptyList<Any>(), runs.getValue("a").differences)
        assertNull(runs.getValue("a").version)
        assertEquals("the biggest change first", listOf("10 g" to "12 g", "350 g" to "385 g"), runs.getValue("b").differences!!.map { it.fromText to it.toText })
        assertEquals("Overnight", runs.getValue("c").version)
        assertEquals("across versions", listOf("350 g" to "380 g"), runs.getValue("c").differences!!.map { it.fromText to it.toText })
        assertEquals("Doesn't count", runs.getValue("d").doubt)
        assertEquals(listOf(false, false, false, true), describe(d).runs().map { it.ignored })
    }

    @Test
    fun improvementsAreTakenBackInReverseOrder() {
        fun RecipeDetails.improve(index: Int, value: Double, at: Long): RecipeDetails {
            val version = current!!
            val before = RecipeText.values(version.steps)
            val after = before.toMutableList().also { it[index] = value }
            val note = LabNote(
                recipeId = "bread", createdAt = at, by = DecidedBy.APP, text = "New best.", change = LabChange.RecipeImproved(version.id, before, after),
            )
            return copy(
                versions = versions.map { if (it.id == version.id) it.copy(steps = RecipeText.withValues(it.steps, after), original = it.original ?: it.steps) else it },
                labNotes = labNotes + note,
            )
        }
        val water = 1
        val salt = 2
        val better = bread().improve(water, 370.0, noon + day).improve(water, 390.0, noon + 2 * day).improve(salt, 11.0, noon + 3 * day)
        assertEquals("water was changed twice, so the last time comes first", listOf(true, true, false), notes(better).map { it.canUndo })
        val back = DecisionRules.undo(better, notes(better)[1].noteId)
        assertEquals("now the one before can be taken back", listOf(true, false, true), notes(back).map { it.canUndo })
        val written = describe(better).written()
        assertEquals("350 g", written.original!![0].amounts[1].view.primary)
        assertEquals("390 g", written.steps[0].amounts[1].view.primary)
        val first = notes(back).filter { it.canUndo }.fold(back) { d, note -> DecisionRules.undo(d, note.noteId) }
        assertNull("nothing to compare when all is as it was", describe(first).written().original)
    }

    /** The app also says why something Sous Chef had in mind was not possible. */
    @Test
    fun onlyABetterRecipeGetsATrophy() {
        val values = RecipeText.values(bread().current!!.steps)
        val best = LabNote(recipeId = "bread", createdAt = noon, by = DecidedBy.APP, text = "New best.", change = LabChange.RecipeImproved("v1", values, values))
        val refusal = LabNote(recipeId = "bread", createdAt = noon + 1, by = DecidedBy.APP, text = "Sous Chef had an idea, but it changes the salt.")
        val shown = notes(bread().copy(labNotes = listOf(best, refusal)))
        assertEquals(listOf(false, true), shown.map { it.isNewBest })
        assertEquals("so they do not share a sign", listOf(true, true), shown.map { it.introduced })
    }

    @Test
    fun theRecipeIsReadStepByStep() {
        val written = describe(bread().cooked("a", 7.0, 1).cooked("b", 9.0, 2, trust = 0.0)).written()
        assertEquals(listOf(false, true, false), written.steps.map { it.isWait })
        assertEquals("Let the dough rise, 1 h", written.steps[1].text.joinToString("") { it.text })
        assertEquals("the timer of a sentence is no step of its own", 3, written.steps.size)
        assertEquals(listOf("v1", "v2"), written.versions.map { it.id })
        assertEquals(2 to 7.0, written.versions[0].runs to written.versions[0].best)
        assertEquals("a single version needs no list", emptyList<Any>(), describe(bread().let { it.copy(versions = it.versions.take(1)) }).written().versions)
    }

    @Test
    fun yearsOfCookingAreAllThere() {
        val long = (1..200).fold(bread()) { d, i -> d.cooked("r$i", 5.0 + i % 9 / 2.0, i, changes = arrayOf("water" to 300.0 + i)) }
        val describer = describe(long)
        assertEquals("r200", describer.runs().last().trialId)
        assertEquals((200 downTo 1).map { "r$it" }, describer.notebook().map { it.key })
        assertEquals("only one of them used the amounts of today", 1, describer.notebook().count { (it as NotebookEntry.Run).differences!!.isEmpty() })
    }

    @Test
    fun theEndsOfARangeMoveInMeasurableSteps() {
        val (flour, water, salt) = RecipeText.amounts(bread().current!!.steps)
        val steps = RangeSteps(water)
        assertEquals("a twentieth of 350 g, rounded", 285.0, steps.low(300.0, up = false), 0.0)
        assertEquals(320.0, steps.low(300.0, up = true), 0.0)
        assertEquals("today's amount stays inside", 350.0, steps.low(345.0, up = true), 0.0)
        assertEquals(350.0, steps.high(355.0, up = false), 0.0)
        assertEquals("not further than a fifth ...", 70.0, generateSequence(300.0) { steps.low(it, up = false) }.take(50).last(), 0.0)
        assertEquals("... or five times", 1750.0, generateSequence(400.0) { steps.high(it, up = true) }.take(200).last(), 0.0)
        assertEquals("small amounts get small steps", 9.0, RangeSteps(salt).low(10.0, up = false), 0.0)
        assertEquals("never below what is safe", 400.0, RangeSteps(flour, floor = 400.0).low(405.0, up = false), 0.0)
    }

    @Test
    fun whatIsCookedForSafetyIsNotCookedShorter() {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "chicken", name = "Chicken", createdAt = noon),
            listOf(RecipeVersion(id = "v", recipeId = "chicken", name = "Original", steps = listOf(Step.Text("Roast the chicken at 200[°C] for 40[min]")))),
        )
        val time = describe(RecipeDetails(recipe, versions, emptyList())).tweaks(insight = null, thinking = false).first { it.amount.unit == "min" }
        assertEquals("the usual range would begin at 24 min", "40 min", time.range.lowText)
        assertTrue(time.range.floorReason!!.isNotBlank())
    }

    @Test
    fun aCurveIsShownAsSoonAsThereIsOne() {
        val d = bread().cooked("a", 7.0, 1).allowTweaks("flour", on = false, "Flour", noon)
        fun insight(vararg water: Double) = Insight(1, null, null, listOf(KnobInsight("water", 1.0, water.toList(), water.map { 7.0 }, water.map { 6.0 }, water.map { 8.0 }, 300.0, 400.0)))
        fun tweak(id: String, insight: Insight?, thinking: Boolean) = describe(d).tweaks(insight, thinking).first { it.amount.knobId == id }
        val old = insight(300.0, 350.0, 400.0)
        assertEquals("an old one is better than none", 350.0, (tweak("water", old, thinking = true).picture as Picture.Curve).today, 0.0)
        assertEquals("just switched on", Picture.Pending to "Let me think …", tweak("salt", old, thinking = true).let { it.picture to it.story })
        assertEquals("nothing came of it", Picture.None to "No idea yet.", tweak("salt", old, thinking = false).let { it.picture to it.story })
        assertEquals("never a curve for what stays the same", Picture.None, tweak("flour", old, thinking = true).picture)
        assertTrue("today's amount is the end of it, but for a rounding error", tweak("water", insight(300.0, 349.9999999), thinking = false).picture is Picture.Curve)
        assertEquals("it was in cups before", Picture.Pending, tweak("water", insight(1.0, 1.5), thinking = true).picture)
    }

    @Test
    fun whatMayBeTweakedComesFirst() {
        val d = bread().allowTweaks("flour", on = false, "Flour", noon).allowTweaks("salt", on = false, "Salt", noon)
        val tweaks = describe(d).tweaks(insight = null, thinking = false)
        assertEquals(listOf("Water", "Rise time", "Oven temperature", "Bake time", "Flour", "Salt"), tweaks.map { it.name })
        assertTrue(tweaks.all { it.picture == Picture.None })
        assertEquals("No idea yet.", tweaks[0].story)
        assertEquals("Experiments never change it.", tweaks[4].story)
    }
}
