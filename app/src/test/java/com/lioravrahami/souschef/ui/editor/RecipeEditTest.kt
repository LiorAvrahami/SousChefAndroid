package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What saving does to a recipe that has been cooked before. */
class RecipeEditTest {
    private val rice = recipe(
        Step.Text("Put 200[g] rice into a bowl"),
        Step.Text("Add 400[g] water and 3[shakes] of salt"),
        Step.Wait("Microwave", 900),
        Step.Text("Fluff it with a fork"),
    )

    private fun recipe(vararg steps: Step): RecipeDetails {
        val version = RecipeVersion(id = "original", recipeId = "rice", name = "Original", steps = steps.toList(), createdAt = 1)
        val (recipe, versions) = Knobs.sync(Recipe(id = "rice", name = "Rice", createdAt = 1), listOf(version))
        return RecipeDetails(recipe, versions, trials = emptyList())
    }

    private fun RecipeDetails.cooked(vararg scores: Double) = copy(
        trials = scores.mapIndexed { i, score ->
            Trial(
                id = "run$i", recipeId = recipe.id, versionId = current!!.id, values = RecipeText.values(current!!.steps), status = TrialStatus.DONE,
                mode = TrialMode.BEST, createdAt = i + 2L, finishedAt = i + 2L, overallScore = score,
            )
        },
    )

    /** The recipe after the cook has worked on its cards; they are numbered from 1. */
    private fun RecipeDetails.edit(versionId: String = current!!.id, work: Draft.() -> Draft) =
        RecipeEdit(Draft.of(recipe, version(versionId)).work(), AmountFormatter(), now = 100)

    private fun Draft.write(card: Int, text: String) = change(card) { it.copy(text = text) }

    private fun RecipeDetails.knobs(version: RecipeVersion = current!!) = RecipeText.amounts(version.steps).map { it.knobId }

    // ---------------------------------------------------------------- the same dish

    @Test
    fun betterWordsChangeTheVersionItself() {
        val edit = rice.cooked(7.0).edit { write(2, "Pour in 400 g water and 3 shakes of salt") }
        assertNull(edit.difference(rice))
        val saved = edit.applyTo(rice, Way.IN_PLACE)
        val version = saved.versions.single()
        assertEquals("Pour in 400[g] water and 3[shakes] of salt", (version.steps[1] as Step.Text).text)
        assertEquals("original", version.id)
        assertNull("the numbers are the first ones still", version.original)
        assertTrue(saved.labNotes.isEmpty())
        assertEquals(rice.knobs(), saved.knobs())
        assertEquals("rice", saved.recipe.id)
    }

    @Test
    fun betterNumbersCanBeTakenBack() {
        val edit = rice.edit { write(2, "Add 440 g water and 3 shakes of salt").change(3) { it.copy(seconds = 1020) } }
        assertNull(edit.difference(rice))
        val saved = edit.applyTo(rice, Way.IN_PLACE)
        val version = saved.versions.single()
        assertEquals(listOf(200.0, 440.0, 3.0, 1020.0), RecipeText.values(version.steps))
        assertEquals("the recipe as it was first written is kept", rice.current!!.steps, version.original)
        val note = saved.labNotes.single()
        assertEquals(DecidedBy.COOK, note.by)
        assertEquals("You changed water: 400 g → 440 g, microwave time: 15 min → 17 min.", note.text)
        assertEquals(LabChange.RecipeImproved("original", listOf(200.0, 400.0, 3.0, 900.0), listOf(200.0, 440.0, 3.0, 1020.0)), note.change)

        val again = saved.edit { write(1, "Put 210 g rice into a bowl") }.applyTo(saved, Way.IN_PLACE)
        assertEquals("the first original wins", rice.current!!.steps, again.versions.single().original)
        assertEquals(2, again.labNotes.size)
    }

    @Test
    fun movingAStepWithoutAmountsIsNoOtherDish() {
        val cake = recipe(Step.Text("Mix 200[g] flour with 3[] eggs"), Step.Text("Sing a song"), Step.Text("Bake 30[min] at 180[°C]"))
        assertNull(cake.edit { move(2, -1) }.difference(cake))
        assertNotNull("but another order of amounts is", cake.edit { move(1, 2) }.difference(cake))
    }

    @Test
    fun aRecipeWithoutStepsNeedsNoQuestion() {
        val empty = recipe()
        val edit = empty.edit { append(listOf(Step.Text("Boil 300[ml] water"))) }
        assertNull(edit.difference(empty))
        val saved = edit.applyTo(empty, Way.IN_PLACE)
        assertEquals("Boil 300[ml] water", (saved.versions.single().steps.single() as Step.Text).text)
        assertTrue(saved.labNotes.isEmpty())
    }

    // ---------------------------------------------------------------- another dish

    @Test
    fun aNewIngredientReplacesTheRecipe() {
        val before = rice.cooked(7.0, 8.0)
        val edit = before.edit { write(1, "Put 200 g rice and 1 tsp cumin into a bowl") }
        assertEquals(Difference(added = listOf("cumin"), removed = emptyList(), runs = 2, otherVersion = null), edit.difference(before))

        val saved = edit.applyTo(before, Way.REPLACE)
        val (old, new) = saved.versions
        assertEquals(new.id, saved.recipe.currentVersionId)
        assertEquals("With cumin", new.name)
        assertEquals("original", new.parentVersionId)
        assertTrue(old.archived && !new.archived)
        assertEquals("the old steps are untouched", before.versions.single().steps, old.steps)
        assertEquals("the runs stay with the steps they were cooked by", listOf("original", "original"), saved.trials.map { it.versionId })
        assertEquals("what was learned about the water still counts", listOf("rice", "cumin", "water", "salt", "microwave_time"), saved.knobs())
        assertEquals(5, saved.brain.knobs.size)
    }

    @Test
    fun orItIsTriedAsAnotherVersion() {
        val edit = rice.edit { write(2, "Add 400 g water") }
        assertEquals(listOf("salt"), edit.difference(rice)!!.removed)
        val saved = edit.applyTo(rice, Way.KEEP_BOTH)
        assertEquals("original", saved.recipe.currentVersionId)
        assertEquals(listOf("Original", "Without salt"), saved.activeVersions.map { it.name })
    }

    @Test
    fun runsRememberBareNumbersSoAnotherUnitIsAnotherVersion() {
        val difference = rice.edit { write(2, "Add 1¾ cups water and 3 shakes of salt") }.difference(rice)
        assertEquals(Difference(emptyList(), emptyList(), 0, null), difference)
        assertNull("one shake, two shakes", rice.edit { write(2, "Add 400 grams water and 1 shake of salt") }.difference(rice))
        assertEquals("Version 2", rice.edit { write(2, "Add 1¾ cups water and 3 shakes of salt") }.applyTo(rice, Way.REPLACE).current!!.name)
    }

    @Test
    fun editingAnotherVersionLeavesTheRecipeAlone() {
        val two = rice.edit { write(2, "Add 400 g water") }.applyTo(rice, Way.KEEP_BOTH)
        val other = two.versions.last()
        val edit = two.edit(other.id) { write(1, "Put 200 g rice and 1 tsp turmeric into a bowl") }
        assertEquals("Without salt", edit.difference(two)!!.otherVersion)
        val saved = edit.applyTo(two, Way.REPLACE)
        assertEquals("original", saved.recipe.currentVersionId)
        assertEquals(listOf("Original", "With turmeric"), saved.activeVersions.map { it.name })
    }

    // ---------------------------------------------------------------- meanwhile

    @Test
    fun whatSousChefImprovedMeanwhileIsKept() {
        val edit = rice.edit { write(4, "Fluff it with two forks").copy(name = "Rice for two") }
        val improved = rice.copy(
            recipe = rice.recipe.copy(notes = "Works with brown rice, too"),
            versions = rice.versions.map { it.copy(steps = RecipeText.withValues(it.steps, listOf(200.0, 440.0, 3.0, 960.0)), original = it.steps) },
        )
        val saved = edit.applyTo(improved, Way.IN_PLACE)
        assertEquals(listOf(200.0, 440.0, 3.0, 960.0), RecipeText.values(saved.current!!.steps))
        assertEquals("Fluff it with two forks", (saved.current!!.steps[3] as Step.Text).text)
        assertEquals("Rice for two", saved.recipe.name)
        assertEquals("Works with brown rice, too", saved.recipe.notes)
        assertTrue("nothing the cook has to be told about", saved.labNotes.isEmpty())
    }

    @Test
    fun savingTakesARecipeOutOfTheTrash() {
        val deleted = rice.copy(recipe = rice.recipe.copy(deletedAt = 50))
        assertNull(rice.edit { copy(notes = "Good with fish") }.applyTo(deleted, Way.IN_PLACE).recipe.deletedAt)
    }
}
