package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.VersionOrigin
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo means: today's recipe no longer has it, and it can still be cooked. Where that cannot be kept, no undo is offered. */
class UndoTest {
    private var time = Kitchen.START + 50 * Kitchen.DAY

    /** The bread, today's recipe, and other versions of it; those with a small letter are ideas of Sous Chef. */
    private fun breads(vararg others: String): RecipeDetails {
        val bread = Kitchen.bread().cooked("a", 6.0, mode = TrialMode.BEST)
        val more = others.mapIndexed { i, id ->
            val steps = bread.current!!.steps.dropLast(1) + Step.Text("Bake at 230[°C] for ${41 + i}[min], as $id says")
            RecipeVersion(id, "bread", id, steps, parentVersionId = "original", createdAt = time + i, origin = if (id[0].isLowerCase()) VersionOrigin.AI else VersionOrigin.MANUAL)
        }
        val (recipe, versions) = Knobs.sync(bread.recipe, bread.versions + more)
        val ideas = more.filter { it.origin == VersionOrigin.AI }.map { LabNote("idea ${it.id}", "bread", createdAt = time, by = DecidedBy.CHEF, text = "A new way", change = LabChange.VersionAdded(it.id)) }
        return bread.copy(recipe = recipe, versions = versions, labNotes = ideas)
    }

    /** What the workshop does when the cook taps “Use this”. */
    private fun RecipeDetails.use(id: String): RecipeDetails {
        val numbers = RecipeText.values(version(id)!!.steps)
        val change = LabChange.RecipeImproved(id, numbers, numbers, previousVersionId = current!!.id, wasPutAway = version(id)!!.archived)
        val note = LabNote("to $id, ${labNotes.size}", "bread", createdAt = ++time, by = DecidedBy.COOK, text = "“$id” is now your recipe.", change = change)
        return copy(recipe = recipe.copy(currentVersionId = id), labNotes = labNotes + note).putAway(id, false)
    }

    private fun RecipeDetails.putAway(id: String, away: Boolean = true) = copy(versions = versions.map { if (it.id == id) it.copy(archived = away) else it })

    /** What the editor does with “Replace my recipe”. */
    private fun RecipeDetails.rewrite(old: String, new: String): RecipeDetails {
        val version = version(old)!!.copy(id = new, name = new, parentVersionId = old, createdAt = ++time, origin = VersionOrigin.MANUAL)
        val brain = brain.copy(rewritten = brain.rewritten + (old to new))
        return putAway(old).copy(
            recipe = recipe.copy(currentVersionId = if (current!!.id == old) new else current!!.id, brain = brain),
            versions = versions.map { if (it.id == old) it.copy(archived = true) else it } + version,
        )
    }

    private fun RecipeDetails.undoable() = DecisionRules.undoable(this)

    private fun RecipeDetails.undoLast(): RecipeDetails {
        val note = labNotes.last { !it.undone }.id
        assertTrue("$note is offered", note in undoable())
        return DecisionRules.undo(this, note).also { after ->
            assertTrue(after.labNotes.single { it.id == note }.undone)
            assertFalse("today's recipe is in use", after.current!!.archived)
            // Nothing of this may fail, whatever the recipe has been through.
            Lab().plan(after, Boldness.BALANCED)
        }
    }

    // ---------------------------------------------------------------- versions

    @Test
    fun todaysRecipeIsNeverOneThatWasPutAway() {
        val after = breads("Cold").use("Cold").putAway("original").undoLast()
        assertEquals("original", after.current!!.id)
        assertFalse("the other one is still there for experiments", after.version("Cold")!!.archived)
        assertEquals("a version that was put away before is put away again", true, breads("Cold").putAway("Cold").use("Cold").undoLast().version("Cold")!!.archived)
    }

    @Test
    fun severalChangesOfTheVersionAreTakenBackOneAfterTheOther() {
        val there = breads("Cold", "Warm").use("Cold").use("Warm").use("Cold")
        assertEquals("only the last one", setOf(there.labNotes.last().id), there.undoable())
        val steps = generateSequence(there) { d -> if (d.undoable().isEmpty()) null else d.undoLast() }.map { it.current!!.id }.toList()
        assertEquals(listOf("Cold", "Warm", "Cold", "original"), steps)
    }

    /** The idea was born from a recipe that the cook has rewritten since. What counts is what was cooked before the idea, not where it came from. */
    @Test
    fun withoutAnIdeaTheRecipeIsWhatItWasBefore() {
        val after = breads("soak").rewrite("original", "With rye").use("soak").let { DecisionRules.undo(it, "idea soak") }
        assertEquals("With rye", after.current!!.id)
        assertTrue(after.version("original")!!.archived && after.version("soak")!!.archived)
        assertTrue("it can be cooked", Lab().plan(after).values.isNotEmpty())
    }

    @Test
    fun aVersionThatWasRewrittenMeanwhileComesBackInItsNewForm() =
        assertEquals("With rye", breads("Cold").use("Cold").rewrite("original", "With rye").undoLast().current!!.id)

    @Test
    fun anIdeaThatWasTakenBackDoesNotComeBack() {
        val two = breads("soak", "steam").use("soak").use("steam")
        val without = DecisionRules.undo(two, "idea soak")
        assertEquals("steam", without.current!!.id)
        assertEquals("not to the idea, but to the recipe before it", "original", without.undoLast().current!!.id)
        assertEquals("original", DecisionRules.undo(without, "idea steam").current!!.id)

        val back = breads("soak").use("soak").use("original").let { DecisionRules.undo(it, "idea soak") }
        assertTrue("there is nothing left to go back to: ${back.undoable()}", back.undoable().isEmpty())
        assertEquals("so nothing happens", back, DecisionRules.undo(back, back.labNotes.last().id))
    }

    // ---------------------------------------------------------------- numbers

    private fun RecipeDetails.improve(id: String, water: Double, by: DecidedBy = DecidedBy.APP): RecipeDetails {
        val before = RecipeText.values(current!!.steps)
        val after = before.toMutableList().also { it[1] = water }
        return copy(
            versions = versions.map { if (it.id == current!!.id) it.copy(steps = RecipeText.withValues(it.steps, after), original = it.original ?: it.steps) else it },
            labNotes = labNotes + LabNote(id, "bread", "a", ++time, by, "Your recipe now has water: $water g", LabChange.RecipeImproved(current!!.id, before, after)),
        )
    }

    /** “Taken back” must not be a lie: today's recipe would still have the water. */
    @Test
    fun anImprovementOfAVersionThatIsNoLongerTheRecipeCannotBeTakenBack() {
        val better = breads("Cold").improve("more water", 390.0)
        assertEquals(setOf("more water"), better.undoable())
        for (later in listOf(better.rewrite("original", "With rye"), better.use("Cold"))) {
            assertFalse("more water" in later.undoable())
            assertEquals(later, DecisionRules.undo(later, "more water"))
        }
        assertTrue("and when it is the recipe again, it can", "more water" in better.use("Cold").use("original").undoable())
    }

    @Test
    fun aNumberThatWasChangedAgainIsTakenBackInOrder() {
        val twice = breads().improve("first", 370.0).improve("second", 390.0)
        assertEquals(setOf("second"), twice.undoable())
        assertEquals(370.0, twice.undoLast().now("water"), 0.0)
        assertEquals(350.0, twice.undoLast().undoLast().now("water"), 0.0)
    }

    /** What was known on that day must not bring it back by itself, so the day is kept with the note. */
    @Test
    fun theDayOfTheUndoIsRemembered() {
        val undone = DecisionRules.undo(breads().improve("more water", 390.0), "more water", now = time + 7)
        assertEquals(time + 7, (undone.labNotes.last().change as LabChange.RecipeImproved).takenBackAt)
    }

    // ---------------------------------------------------------------- limits

    @Test
    fun aDecisionAboutAnAmountIsStillTheSameInAnotherUnit() {
        val fixed = DecisionRules.apply(breads(), Decisions(knobs = listOf(KnobDecision("water", tuning = false, why = "It is right."))), emptySet(), time).details
        val cups = fixed.copy(versions = fixed.versions.map { it.copy(steps = listOf(Step.Text("Mix 500[g] flour, 1.5[cups] water and 10[g] salt", knobs = listOf("flour", "water", "salt")))) })
        val settled = Knobs.settle(cups)
        assertEquals("cups", settled.knob("water")!!.unit)
        val undone = DecisionRules.undo(settled, settled.labNotes.single().id)
        assertTrue(undone.knob("water")!!.tuning)
        assertNull(undone.knob("water")!!.min)
    }
}
