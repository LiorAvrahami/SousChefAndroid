package com.lioravrahami.souschef.ui.workshop

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.cook.GetReadyState
import com.lioravrahami.souschef.ui.cook.GetReadyViewModel
import com.lioravrahami.souschef.ui.editor.Draft
import com.lioravrahami.souschef.ui.editor.RecipeEdit
import com.lioravrahami.souschef.ui.editor.Way
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Two ways to cook the same rice, both cooked before, in the real app. */
private class TwoRices(private val app: AppContainer) {
    val id: String = runBlocking {
        app.repository.create("Rice", listOf(Step.Text("Put 200[g] rice into a bowl"), Step.Text("Add 400[g] water and 1[tsp] salt"), Step.Wait("Microwave", 900))).id
    }
    val original: RecipeVersion = stored().current!!
    val withoutSalt: RecipeVersion

    init {
        cooked(original, daysAgo = 9, score = 7.0)
        cooked(original, daysAgo = 8, score = 7.5)
        write(Way.KEEP_BOTH) { d -> d.change(2) { it.copy(text = "Add 400 g water") } }
        withoutSalt = stored().versions.last()
        cooked(withoutSalt, daysAgo = 7, score = 6.0)
    }

    fun stored(): RecipeDetails = runBlocking { app.repository.details(id)!! }

    fun change(block: (RecipeDetails) -> RecipeDetails) = runBlocking { app.repository.update(id, block) }

    fun write(way: Way, work: (Draft) -> Draft) =
        change { d -> RecipeEdit(work(Draft.of(d.recipe, d.current)), AmountFormatter(), System.currentTimeMillis()).applyTo(d, way) }

    fun cooked(version: RecipeVersion, daysAgo: Int, score: Double, change: (MutableList<Double>) -> Unit = {}) = runBlocking {
        val at = System.currentTimeMillis() - daysAgo * 24L * 3600 * 1000
        app.repository.saveTrial(
            Trial("$id $daysAgo", id, version.id, RecipeText.values(version.steps).toMutableList().also(change), TrialStatus.DONE, TrialMode.BEST, at, at, score),
        )
    }

    /** “Use this” on the other version, “Put away” on the old one, and then “Undo”. */
    fun useTheOtherAndTakeItBack() {
        change { it.useVersion(withoutSalt.id, System.currentTimeMillis()) }
        change { it.putAway(original.id, away = true) }
        val note = stored().labNotes.last { it.change is LabChange.RecipeImproved }
        runBlocking { app.laboratory.undo(id, note.id) }
        assertTrue(stored().labNotes.single { it.id == note.id }.undone)
    }
}

/** The page of a recipe that has been through a lot. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class VersionsFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = AppContainer.from(rule.activity)

    private fun open(id: String, tweaks: Boolean = false) = rule.show {
        RecipeScreen(app, id, onBack = {}, onEdit = {}, onCook = {}, onOpenRun = {}, onAddRun = {}, onConnectClaude = {}, startWithTweaks = tweaks)
    }

    private fun isThere(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** It once worked out the same experiment for ever, because the version it was for had been put away. */
    @Test
    fun thePageComesToRestAfterAnUndo() {
        val rice = TwoRices(app)
        rice.useTheOtherAndTakeItBack()
        assertEquals(rice.original.id, rice.stored().current!!.id)
        assertFalse(rice.stored().current!!.archived)
        open(rice.id)
        rule.patientlyWaitUntil { app.laboratory.prepared(rice.stored()) != null && !isThere("Thinking about the next experiment …") }
        val plan = rice.stored().brain.next
        val end = System.nanoTime() + 2_000_000_000
        while (System.nanoTime() < end) {
            rule.waitForIdle()
            Thread.sleep(50)
        }
        assertEquals(plan, rice.stored().brain.next)
        assertFalse(isThere("Thinking about the next experiment …"))
    }

    /** Limits are set in cups, then the cook tries it in grams. The page is about today's recipe. */
    @Test
    fun limitsAndNamesAreThoseOfTodaysRecipe() {
        val id = runBlocking {
            app.repository.create("Rice", listOf(Step.Text("Put 1[cups] rice into a bowl"), Step.Text("Add 1.75[cups] water"), Step.Text("Add 0.5[tsp] salt"), Step.Wait("Microwave", 900))).id
        }
        fun change(block: (RecipeDetails) -> RecipeDetails) = runBlocking { app.repository.update(id, block)!! }
        change { it.limitTweaks("water", 1.5, 2.0, "Water: between 1½ cups and 2 cups.", System.currentTimeMillis()) }
        val both = change { d ->
            val draft = Draft.of(d.recipe, d.current).change(1) { it.copy(text = "Put 1 cups quinoa into a bowl") }.change(2) { it.copy(text = "Add 420 g water and 1 tsp oil") }
            RecipeEdit(draft, AmountFormatter(), System.currentTimeMillis()).applyTo(d, Way.KEEP_BOTH)
        }
        open(id, tweaks = true)
        rule.patientlyWaitUntil { isThere("What experiments may change") }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Water"))
        Shots.save(rule, "versions-flow-limits")
        fun tweaks(d: RecipeDetails) = RecipeDescriber(d, AmountFormatter()).tweaks(null, false)
        assertEquals(listOf("Rice", "Water", "Salt", "Microwave time"), tweaks(both).map { it.name }.sortedBy { listOf("Rice", "Water", "Salt", "Microwave time").indexOf(it) })
        assertEquals(1.5 to 2.0, tweaks(both).single { it.name == "Water" }.range.run { low to high })
        val grams = change { it.useVersion(it.versions.last().id, System.currentTimeMillis()) }
        assertEquals("the same limits", 360.0 to 480.0, tweaks(grams).single { it.name == "Water" }.range.run { low to high })
    }

    /** “Taken back” must not be a lie: the cook believes it. */
    @Test
    fun anImprovementIsOnlyOfferedToBeTakenBackWhileItIsInTheRecipe() {
        val rice = TwoRices(app)
        rice.cooked(rice.original, daysAgo = 3, score = 9.5) { it[1] = 440.0 }
        rice.cooked(rice.original, daysAgo = 2, score = 9.5) { it[1] = 440.0 }
        runBlocking { app.laboratory.afterRun(rice.id) }
        fun note() = RecipeDescriber(rice.stored(), AmountFormatter()).notebook().filterIsInstance<NotebookEntry.Note>().single()
        assertTrue(note().text, "440 g" in note().text)
        assertTrue(note().canUndo)
        rice.write(Way.REPLACE) { d -> d.change(1) { it.copy(text = "Put 200 g rice and 1 tsp cumin into a bowl") } }
        assertFalse("the note is about the recipe before", note().canUndo)
        runBlocking { app.laboratory.undo(rice.id, note().noteId) }
        assertFalse(note().undone)
        assertEquals(440.0, RecipeText.amounts(rice.stored().current!!.steps).first { it.knobId == "water" }.value, 0.0)
    }
}

/** Without the test rule for Compose, which would swallow a crash before the test can see it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CookingAfterAnUndoTest {
    private val app = AppContainer.from(ApplicationProvider.getApplicationContext<Application>())
    private var crash: Throwable? = null

    /** What happens when the recipe is tapped in the Cook tab. */
    private fun tap(id: String): GetReadyState.Ready {
        val page = GetReadyViewModel(app, id, experiment = false)
        val watching = CoroutineScope(Dispatchers.Default).launch { page.state.collect {} }
        val end = System.nanoTime() + 60_000_000_000
        fun ready() = page.state.value as? GetReadyState.Ready
        while (System.nanoTime() < end && crash == null && ready()?.plan == null) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        watching.cancel()
        assertNull("tapping the recipe ends the app", crash)
        return ready()!!
    }

    /** The old version is today's recipe again, although it had been put away. Its salt was once unknown to the optimizer, which ended the app. */
    @Test
    fun aRecipeCanStillBeCooked() {
        Thread.currentThread().setUncaughtExceptionHandler { _, e -> crash = e }
        val rice = TwoRices(app)
        assertTrue(tap(rice.id).canStart)
        rice.useTheOtherAndTakeItBack()
        val page = tap(rice.id)
        assertTrue("today's recipe", page.canStart && page.otherVersion == null)
        assertTrue("with its salt: ${page.gather.map { it.name }}", page.gather.any { "salt" in it.name })
        assertTrue("and there is an experiment", page.plan != null)
    }
}
