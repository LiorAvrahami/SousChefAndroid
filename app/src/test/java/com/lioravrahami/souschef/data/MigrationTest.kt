package com.lioravrahami.souschef.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.data.db.AppDatabase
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

    private companion object {
        /** Not the file of the app itself, which opens its own when the test starts. */
        const val OLD = "first-app.db"
    }
}
