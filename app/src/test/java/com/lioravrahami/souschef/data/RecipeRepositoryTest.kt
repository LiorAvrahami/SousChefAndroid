package com.lioravrahami.souschef.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.backup.BackupCodec
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandPurpose
import com.lioravrahami.souschef.core.chef.ErrandState
import com.lioravrahami.souschef.core.chef.WeightEstimate
import com.lioravrahami.souschef.core.chef.matter
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.IngredientFact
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
