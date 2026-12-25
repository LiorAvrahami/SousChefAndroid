package com.lioravrahami.souschef.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lioravrahami.souschef.core.chef.LabStore
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.data.db.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** An update must never cost the cook a recipe. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java)

    @Test
    fun recipesOfTheFirstAppSurvive() {
        helper.createDatabase(OLD, 1).apply {
            execSQL("INSERT INTO recipes (id, name, createdAt, updatedAt, deletedAt, customAxes, notes) VALUES ('r', 'Rice', 1, 2, NULL, '[]', 'family classic')")
            execSQL(
                "INSERT INTO versions (id, recipeId, name, steps, parentVersionId, createdAt, archived, origin, note) VALUES ('v', 'r', 'v1', ?, NULL, 1, 0, 'MANUAL', '')",
                arrayOf("""[{"type":"text","text":"Add 1.75[cups] water and 3[shakes] of salt","locked":[1]},{"type":"wait","label":"Microwave","seconds":900,"locked":false}]"""),
            )
            execSQL(
                "INSERT INTO trials (id, recipeId, versionId, `values`, status, mode, createdAt, finishedAt, overallScore, axes, notes, rationale, currentStep, timerStepIndex, timerEndAt, timerStartedAt) " +
                    "VALUES ('t', 'r', 'v', '[2.0,3.0,840.0]', 'DONE', 'EXPLORE', 3, 4, 8.5, '{\"moisture\":1.0}', 'a bit wet', 'why', 0, 1, 99, 98)",
            )
            close()
        }
        helper.runMigrationsAndValidate(OLD, 2, true).close()

        val db = AppDatabase.build(instrumentation.targetContext, OLD)
        val repository = RecipeRepository(db)
        runBlocking {
            assertEquals(listOf("r"), repository.tidyUp())
            assertTrue("only once", repository.tidyUp().isEmpty())
            val d = repository.details("r")!!
            assertEquals("family classic", d.recipe.notes)
            assertEquals("v", d.recipe.currentVersionId)
            assertEquals(3, d.brain.knobs.size)
            assertFalse("the lock on the salt is kept", d.knob("salt")!!.tuning)
            assertEquals("Add 1.75[cups] water and 3[shakes] of salt", (d.versions.single().steps[0] as Step.Text).text)
            assertNull(d.versions.single().original)
            val run = d.trials.single()
            assertEquals(listOf(2.0, 3.0, 840.0), run.values)
            assertEquals(TrialMode.EXPLORE, run.mode)
            assertEquals(8.5, run.overallScore!!, 0.0)
            assertEquals(1.0, run.axis("moisture")!!, 0.0)
            assertEquals(1.0, run.scale, 0.0)
            assertEquals(1.0, run.extra.trust, 0.0)
        }
        db.close()
    }

    // ---------------------------------------------------------------- the first start after the update

    private val steps = """[{"type":"text","text":"Put 200[g] rice into a bowl","locked":[]},{"type":"text","text":"Add 400[g] water and 3[shakes] of salt","locked":[1]},{"type":"wait","label":"Microwave","seconds":900,"locked":false}]"""

    /** The one with 440 g was the best, and the first app cooked it whenever the cook wanted the best. */
    private val runs = listOf("[200.0,400.0,3.0,900.0]" to 6.0, "[200.0,420.0,3.0,900.0]" to 7.5, "[200.0,440.0,3.0,960.0]" to 9.0)

    /** The database of the first app after the update, with these recipes; the numbers say when they were used last. */
    private fun updated(vararg recipes: Pair<String, Long>, test: suspend (RecipeRepository) -> Unit) {
        helper.createDatabase(FULL, 1).apply {
            for ((recipe, used) in recipes) {
                execSQL("INSERT INTO recipes (id, name, createdAt, updatedAt, deletedAt, customAxes, notes) VALUES (?, ?, 1, ?, NULL, '[]', '')", arrayOf<Any?>(recipe, recipe, used))
                execSQL(
                    "INSERT INTO versions (id, recipeId, name, steps, parentVersionId, createdAt, archived, origin, note) VALUES (?, ?, 'v1', ?, NULL, 1, 0, 'MANUAL', '')",
                    arrayOf<Any?>("$recipe-v", recipe, steps),
                )
                runs.forEachIndexed { n, (values, score) ->
                    execSQL(
                        "INSERT INTO trials (id, recipeId, versionId, `values`, status, mode, createdAt, finishedAt, overallScore, axes, notes, rationale, currentStep, timerStepIndex, timerEndAt, timerStartedAt) " +
                            "VALUES (?, ?, ?, ?, 'DONE', 'EXPLORE', ?, ?, ?, '{}', '', '', 0, NULL, NULL, NULL)",
                        arrayOf<Any?>("$recipe-$n", recipe, "$recipe-v", values, DAY * (n + 1), DAY * (n + 1), score),
                    )
                }
            }
            close()
        }
        helper.runMigrationsAndValidate(FULL, 2, true).close()
        val db = AppDatabase.build(instrumentation.targetContext, FULL)
        try {
            runBlocking { test(RecipeRepository(db)) }
        } finally {
            db.close()
        }
    }

    /** What the app does whenever it is started, without an AI. */
    private suspend fun start(repository: RecipeRepository, store: LabStore = repository) {
        repository.tidyUp()
        Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }).catchUp()
    }

    private suspend fun water(repository: RecipeRepository, id: String) = RecipeText.values(repository.details(id)!!.current!!.steps)[1]

    /** Android may end the app at any time, the first time even right after the update, when nobody has opened it yet. */
    @Test
    fun aFirstStartThatIsInterruptedIsMadeUpForByTheNext() = updated("Soup" to 9000L, "Bread" to 5000L, "Rice" to 8000L) { repository ->
        start(repository, object : LabStore by repository {
            override suspend fun recipes() = repository.recipes().take(1)
        })
        assertEquals("the one that was used last comes first", listOf(440.0, 400.0, 400.0), listOf("Soup", "Rice", "Bread").map { water(repository, it) })
        start(repository)
        assertEquals("the best amounts, as in the first app", listOf(440.0, 440.0, 440.0), listOf("Soup", "Rice", "Bread").map { water(repository, it) })
    }

    @Test
    fun theUpdateLeavesTheListInItsOrder() = updated("Soup" to 9000L, "Bread" to 5000L, "Rice" to 8000L) { repository ->
        start(repository)
        assertEquals(listOf("Soup", "Rice", "Bread"), repository.summaries.first().map { it.recipe.name })
        assertEquals(listOf(9000L, 8000L, 5000L), repository.summaries.first().map { it.recipe.updatedAt })
    }

    /** The cook may be faster than the app, and change a recipe that still has the form of the first one. */
    @Test
    fun aRecipeThatIsChangedBeforeItsTurnIsBroughtIntoShapeAsWell() = updated("Rice" to 8000L) { repository ->
        val changed = repository.update("Rice") { it.copy(recipe = it.recipe.copy(notes = "for two")) }!!
        assertEquals(listOf("rice", "water", "salt", "microwave_time"), RecipeText.amounts(changed.current!!.steps).map { it.knobId })
        assertFalse(changed.knob("salt")!!.tuning)
        assertEquals("for two", repository.details("Rice")!!.recipe.notes)
        assertTrue(repository.tidyUp().isEmpty())
    }

    @Test
    fun aDamagedRecipeDoesNotKeepTheOthersFromTheirBestAmounts() = updated("Broken" to 9000L, "Rice" to 8000L) { repository ->
        val broken = object : LabStore by repository {
            override suspend fun details(recipeId: String) = if (recipeId == "Broken") error("unreadable") else repository.details(recipeId)
        }
        start(repository, broken)
        assertEquals(440.0, water(repository, "Rice"), 0.0)
    }

    private companion object {
        const val FULL = "full-first-app.db"
        const val DAY = 24L * 3600 * 1000

        /** Not the file of the app itself, which opens its own when the test starts. */
        const val OLD = "first-app.db"
    }
}
