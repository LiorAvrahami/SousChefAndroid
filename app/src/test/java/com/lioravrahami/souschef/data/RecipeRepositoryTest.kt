package com.lioravrahami.souschef.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.backup.BackupCodec
import com.lioravrahami.souschef.core.backup.ImportPlan
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandPurpose
import com.lioravrahami.souschef.core.chef.ErrandState
import com.lioravrahami.souschef.core.chef.WeightEstimate
import com.lioravrahami.souschef.core.chef.matter
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.KitchenUnits
import com.lioravrahami.souschef.data.db.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RecipeRepositoryTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    private val repository = RecipeRepository(db)
    private val steps = listOf(Step.Text("Add 420[g] water and 6[g] salt"), Step.Wait("Microwave", 900))

    @After
    fun tearDown() = db.close()

    private fun run(recipeId: String, versionId: String, score: Double, at: Long, mode: TrialMode = TrialMode.EXPLORE) = Trial(
        recipeId = recipeId, versionId = versionId, values = listOf(440.0, 6.0, 900.0), status = TrialStatus.DONE, mode = mode,
        createdAt = at, finishedAt = at, overallScore = score,
    )

    @Test
    fun aRecipeWithItsRunsGoesInAndOut() = runBlocking {
        val recipe = repository.create(" Rice ", steps, wishes = "fluffy")
        val created = repository.details(recipe.id)!!
        assertEquals("Rice", created.recipe.name)
        assertEquals(listOf("water", "salt", "microwave_time"), RecipeText.amounts(created.current!!.steps).map { it.knobId })
        val version = created.versions.single()
        repository.saveTrial(run(recipe.id, version.id, 7.0, 10, TrialMode.BEST))
        repository.saveTrial(run(recipe.id, version.id, 8.5, 20))
        val summary = repository.summaries.first().single()
        assertEquals(2, summary.runCount)
        assertEquals(1, summary.experimentCount)
        assertEquals(8.5, summary.bestScore!!, 0.0)
        assertEquals(listOf(7.0, 8.5), summary.scores)
        assertEquals(20L, summary.lastCookedAt)
        repository.saveTrial(run(recipe.id, version.id, 10.0, 15).copy(extra = TrialExtra(trust = 0.0)))
        val withMishap = repository.summaries.first().single()
        assertEquals("an ignored run was cooked, but its score counts nowhere", 3, withMishap.runCount)
        assertEquals(8.5, withMishap.bestScore!!, 0.0)
        assertEquals(listOf(7.0, 8.5), withMishap.scores)
        assertEquals(repository.details(recipe.id), repository.observe(recipe.id).first())
    }

    @Test
    fun updatesAreAllOrNothingAndNeverDelete() = runBlocking {
        val recipe = repository.create("Rice", steps)
        val note = LabNote(recipeId = recipe.id, by = DecidedBy.CHEF, text = "Hello")
        repository.update(recipe.id) { it.copy(labNotes = it.labNotes + note, recipe = it.recipe.copy(wishes = "crispy")) }
        assertEquals("crispy", repository.details(recipe.id)!!.recipe.wishes)
        assertEquals(note, repository.details(recipe.id)!!.labNotes.single())
        repository.update(recipe.id) { it.copy(labNotes = emptyList(), versions = emptyList()) }
        assertEquals("leaving something out does not delete it", 1, repository.details(recipe.id)!!.versions.size)
        assertEquals(1, repository.details(recipe.id)!!.labNotes.size)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.update(recipe.id) { error("stop") } }
        }
        assertNull(repository.update("nobody") { it })
    }

    @Test
    fun unreadableDataIsNeverOverwritten() = runBlocking {
        val recipe = repository.create("Rice", steps)
        db.openHelper.writableDatabase.execSQL("UPDATE versions SET steps = 'damaged'")
        assertThrows(Exception::class.java) { runBlocking { repository.update(recipe.id) { it.copy(recipe = it.recipe.copy(name = "x")) } } }
        val stored = db.openHelper.readableDatabase.query("SELECT steps FROM versions").use { it.moveToFirst(); it.getString(0) }
        assertEquals("damaged", stored)
    }

    @Test
    fun trashAndForever() = runBlocking {
        val recipe = repository.create("Rice", steps)
        repository.moveToTrash(recipe.id)
        assertTrue(repository.summaries.first().isEmpty())
        assertEquals("Rice", repository.trash.first().single().name)
        assertTrue("nothing in the trash is thought about", repository.unread().isEmpty())
        repository.restore(recipe.id)
        assertEquals(1, repository.summaries.first().size)
        repository.deleteForever(recipe.id)
        assertNull(repository.details(recipe.id))
        assertTrue(repository.export().versions.isEmpty())
    }

    /** Three recipes, the one that was used last first. */
    private suspend fun aList() {
        val recipes = listOf("Soup" to 3000L, "Rice" to 2000L, "Bread" to 1000L)
            .map { (name, used) -> Recipe(id = name, name = name, createdAt = 1, updatedAt = used) }
        val versions = recipes.map { RecipeVersion(id = "${it.id}-1", recipeId = it.id, name = "Original", steps = steps, createdAt = 1) }
        repository.add(ImportPlan(recipes, versions, emptyList()))
    }

    private suspend fun order() = repository.summaries.first().map { it.recipe.id }

    /** The list is ordered by when something was used last. If the app's own work counted, it would be shuffled after every start. */
    @Test
    fun onlyWhatTheCookDoesMovesARecipeToTheTop() = runBlocking {
        aList()
        assertEquals(listOf("Soup", "Rice", "Bread"), order())
        repository.update("Bread") { d -> d.copy(recipe = d.recipe.copy(brain = d.brain.copy(studied = "yes", knobs = d.brain.knobs.map { it.copy(tuning = false) }))) }
        repository.update("Bread") { d -> d.copy(recipe = d.recipe.copy(customAxes = listOf(RatingAxis("crust", "Too pale", "Too dark"))), labNotes = d.labNotes + LabNote(recipeId = "Bread", by = DecidedBy.CHEF, text = "Hello")) }
        repository.update("Bread") { d -> d.copy(versions = d.versions + d.versions[0].copy(id = "Bread-2", createdAt = 2), recipe = d.recipe.copy(currentVersionId = "Bread-2")) }
        repository.tidyUp()
        assertEquals("what the app and Sous Chef work out", listOf("Soup", "Rice", "Bread"), order())

        repository.update("Rice") { it.copy(recipe = it.recipe.copy(notes = "Goes with everything")) }
        assertEquals("written", "Rice", order().first())
        val cooking = run("Bread", "Bread-2", 7.0, 10).copy(status = TrialStatus.IN_PROGRESS, overallScore = null, finishedAt = null)
        Thread.sleep(2)
        repository.saveTrial(cooking)
        assertEquals("cooked", "Bread", order().first())
        repository.saveTrial(run("Soup", "Soup-1", 7.0, 10).copy(status = TrialStatus.ABORTED))
        assertEquals("given up", "Bread", order().first())
        Thread.sleep(2)
        repository.update("Soup") { it.copy(trials = it.trials + run("Soup", "Soup-1", 7.0, 10)) }
        assertEquals("remembered", "Soup", order().first())
        Thread.sleep(2)
        repository.updateTrial(cooking.id) { it.copy(status = TrialStatus.DONE, overallScore = 8.0) }
        assertEquals("rated", "Bread", order().first())
        assertEquals("the laboratory begins with it, too", order(), repository.recipes())
        repository.moveToTrash("Bread")
        assertEquals(listOf("Soup", "Rice"), repository.recipes())
    }

    @Test
    fun whatLiesInTheTrashIsNotBeingCooked() = runBlocking {
        aList()
        val soup = run("Soup", "Soup-1", 7.0, 10).copy(status = TrialStatus.IN_PROGRESS, overallScore = null, finishedAt = null)
        val rice = run("Rice", "Rice-1", 7.0, 11).copy(status = TrialStatus.IN_PROGRESS, overallScore = null, finishedAt = null)
        repository.saveTrial(soup)
        repository.saveTrial(rice)
        repository.moveToTrash("Soup")
        assertEquals(listOf(rice), repository.openTrials.first())
        repository.restore("Soup")
        assertEquals("it goes on when the cook changes their mind", listOf(rice, soup), repository.openTrials.first())
    }

    /** The page shows the limits next to the amounts of today's recipe, so they have to come along when that is measured in another way. */
    @Test
    fun limitsAndNamesFollowTodaysRecipe() = runBlocking {
        val kitchen = RecipeRepository(db, kitchen = { KitchenUnits(cupMl = 250.0) })
        val id = kitchen.create("Rice", listOf(Step.Text("Put 1[cups] rice into a bowl"), Step.Text("Add 1.75[cups] water"))).id
        kitchen.update(id) { d ->
            d.copy(
                recipe = d.recipe.copy(brain = d.brain.copy(knobs = d.brain.knobs.map { if (it.id == "water") it.copy(min = 1.5, max = 2.0, decidedBy = DecidedBy.COOK) else it })),
                versions = d.versions + RecipeVersion("grams", id, "In grams", listOf(Step.Text("Put 1[cups] quinoa into a bowl", knobs = listOf("rice")), Step.Text("Add 420[g] water", knobs = listOf("water"))), createdAt = d.versions[0].createdAt + 1),
            )
        }
        suspend fun knob(name: String) = kitchen.details(id)!!.knob(name)!!
        assertEquals(listOf("cups", 1.5, 2.0), knob("water").run { listOf(unit, min, max) })
        kitchen.update(id) { it.copy(recipe = it.recipe.copy(currentVersionId = "grams")) }
        assertEquals("the cook's cup holds 250 ml", listOf("g", 375.0, 500.0), knob("water").run { listOf(unit, min, max) })
        assertEquals("quinoa", knob("rice").name)
    }

    @Test
    fun todaysRecipeCannotBePutAway() = runBlocking {
        val id = repository.create("Rice", steps).id
        repository.update(id) { d -> d.copy(versions = d.versions.map { it.copy(archived = true) }) }
        assertEquals(false, repository.details(id)!!.current!!.archived)
    }

    @Test
    fun ownWeightsBeatEstimates() = runBlocking {
        repository.saveIngredient(IngredientFact("Soup Powder", gramsPerMl = 0.9, measured = true))
        repository.remember(listOf(WeightEstimate("soup powder", 100.0), WeightEstimate("Za'atar", 236.6)))
        assertEquals(0.9, repository.pantry().find("soup powder")!!.gramsPerMl!!, 1e-9)
        assertEquals(1.0, repository.pantry().find("za'atar")!!.gramsPerMl!!, 1e-9)
    }

    @Test
    fun questionsToClaudeSurviveARestart() = runBlocking {
        val errand = Errand.create(ErrandPurpose.ORGANIZE, 1_790_000_000_000, "r", null, listOf("t"))
        repository.saveErrand(errand)
        assertEquals(errand, repository.errands().single())
        assertEquals("with its secret", errand.secret, repository.errands().single().secret)
        repository.removeErrand(errand.id)
        assertTrue(repository.openErrands.first().isEmpty())
    }

    @Test
    fun lostQuestionsAreRememberedButNotCalledOpen() = runBlocking {
        val recipe = repository.create("Rice", steps)
        val matter = repository.details(recipe.id)!!.matter()
        val errand = Errand.create(ErrandPurpose.ORGANIZE, 1_790_000_000_000, recipe.id, null, listOf("t")).copy(matter = matter, tries = 3)
        repository.saveErrand(errand)
        assertEquals(1, repository.openErrands.first().size)
        repository.saveErrand(errand.copy(state = ErrandState.OVERDUE))
        assertTrue("nobody is thinking any more", repository.openErrands.first().isEmpty())
        assertEquals(errand.copy(state = ErrandState.OVERDUE), repository.allErrands.first().single())
        repository.deleteForever(recipe.id)
        assertTrue("a question without a recipe is nothing to look after", repository.errands().isEmpty())
    }

    @Test
    fun anAnswerIsAppliedAndItsQuestionClosedInOneGo() = runBlocking {
        val recipe = repository.create("Rice", steps)
        val errand = Errand.create(ErrandPurpose.ORGANIZE, 1_790_000_000_000, recipe.id)
        repository.saveErrand(errand)
        assertThrows(IllegalStateException::class.java) { runBlocking { repository.settle(errand.id, recipe.id) { error("the phone is full") } } }
        assertEquals("the answer can be fetched once more", 1, repository.errands().size)
        repository.settle(errand.id, recipe.id) { it.copy(recipe = it.recipe.copy(wishes = "fluffy")) }
        assertEquals("fluffy", repository.details(recipe.id)!!.recipe.wishes)
        assertTrue(repository.errands().isEmpty())
    }

    @Test
    fun onlyEstimatesAreForgotten() = runBlocking {
        repository.saveIngredient(IngredientFact("sumac", gramsPerMl = 0.5, measured = true))
        repository.remember(listOf(WeightEstimate("dukkah", 90.0)))
        assertNotNull(repository.pantry().find("dukkah"))
        listOf("dukkah", "sumac", "nothing").forEach { repository.forget(it) }
        assertNull(repository.pantry().find("dukkah"))
        assertEquals("what the cook has weighed stays", 0.5, repository.pantry().find("sumac")!!.gramsPerMl!!, 1e-9)
        repository.remember(listOf(WeightEstimate("dukkah", 90.0)))
        assertNull("another recipe may ask, the answer is still not wanted", repository.pantry().find("dukkah"))
        assertTrue(repository.pantry().isLeftOpen("Dukkah"))
    }

    /** One recipe counts them, another one measures them in cups. */
    @Test
    fun aCupAndAPieceOfTheSameThing() = runBlocking {
        repository.remember(listOf(WeightEstimate("kumquats", gramsPerPiece = 19.0)))
        repository.remember(listOf(WeightEstimate("kumquats", gramsPerCup = 236.6)))
        val known = repository.pantry().find("kumquats")!!
        assertEquals(19.0, known.gramsPerPiece!!, 1e-9)
        assertEquals(1.0, known.gramsPerMl!!, 1e-9)
    }

    @Test
    fun aBackupBringsEverythingToAnotherPhone() = runBlocking {
        val recipe = repository.create("Rice", steps)
        val version = repository.details(recipe.id)!!.versions.single()
        repository.saveTrial(run(recipe.id, version.id, 8.0, 5))
        val text = BackupCodec.encode(repository.export())
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        val target = RecipeRepository(other)
        target.add(BackupCodec.planImport(text, target.existing()))
        assertEquals(repository.details(recipe.id), target.details(recipe.id))
        val again = BackupCodec.planImport(text, target.existing())
        assertTrue(again.recipes.isEmpty() && again.trials.isEmpty())
        assertNotNull(target.trial(repository.details(recipe.id)!!.trials.single().id))
        other.close()
    }
}
