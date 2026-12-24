package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DraftTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val steps = listOf(
        Step.Text("Add 1[tsp] salt to 2[cups] water", knobs = listOf("salt", "water")),
        Step.Wait("Microwave", 900, knob = "microwave_time"),
        Step.Text("Fluff it with a fork"),
    )
    private val rice = Draft.of(Recipe(id = "r", name = "Rice"), RecipeVersion(id = "v", recipeId = "r", name = "Original", steps = steps))

    private fun Draft.texts() = cards.map { (if (it.isDeleted) "-" else "") + it.text }

    @Test
    fun anUntouchedRecipeIsTheSameRecipe() {
        assertEquals(listOf("Add 1 tsp salt to 2 cups water", "Microwave", "Fluff it with a fork"), rice.texts())
        assertEquals(steps, rice.steps())
        assertTrue(rice.saysTheSameAs(rice.insert(1).copy(name = "Rice ")))
    }

    @Test
    fun whatWasLearnedAboutAnAmountStaysWithIt() {
        fun knobs(text: String) = (rice.change(1) { it.copy(text = text) }.steps().first() as Step.Text).knobs
        assertEquals("another number", listOf("salt", "water"), knobs("Add 2 tsp salt to 2 cups water"))
        assertEquals("another order", listOf("water", "salt"), knobs("Boil 2 cups water with 1 tsp salt"))
        assertEquals("another unit", listOf("salt", "water"), knobs("Add 1 tsp salt to 480 g water"))
        assertEquals("a new amount has to find its own", listOf("", "salt", "water"), knobs("Add 100 g rice and 1 tsp salt to 2 cups water"))
        assertEquals("which of the two waters is it?", listOf("salt", "", ""), knobs("Add 1 tsp salt to 1 cup water and 1 cup water"))

        val moved = rice.move(2, -1).change(2) { it.copy(seconds = 600) }.steps()
        assertEquals(Step.Wait("Microwave", 600, knob = "microwave_time"), moved[0])
        assertEquals("a moved step is still the same", steps[0], moved[1])
    }

    @Test
    fun cardsComeAndGo() {
        val more = rice.insert(rice.placeBehind(1))
        assertEquals(4, more.lastId)
        assertEquals(listOf("Add 1 tsp salt to 2 cups water", "", "Microwave", "Fluff it with a fork"), more.texts())
        assertEquals("nothing is stored for an empty card", steps, more.steps())
        assertEquals("a new card takes the place of an empty one", 1, more.placeBehind(4))
        assertEquals(4, more.placeBehind(null))
        assertEquals(rice.cards, more.withoutBlankCards().cards)
        assertEquals(more.cards, more.withoutBlankCards(except = 4).cards)
        assertFalse("a waiting time without words is not empty", StepDraft(9, seconds = 60).isBlank)
    }

    @Test
    fun movingStopsAtTheEnds() {
        assertEquals(listOf("Microwave", "Add 1 tsp salt to 2 cups water", "Fluff it with a fork"), rice.move(1, 1).texts())
        assertEquals(rice, rice.move(1, -1))
        assertEquals(rice, rice.move(3, 1))
        assertEquals(rice, rice.move(99, 1))
        val gap = rice.delete(2)
        assertEquals("a deleted card is not in the way", listOf("-Microwave", "Fluff it with a fork", "Add 1 tsp salt to 2 cups water"), gap.move(1, 1).texts())
    }

    @Test
    fun aDeletedStepCanBeBroughtBack() {
        val without = rice.delete(2)
        assertEquals(listOf(steps[0], steps[2]), without.steps())
        assertFalse(rice.saysTheSameAs(without))
        assertEquals(steps, without.change(2) { it.copy(isDeleted = false) }.steps())
        assertEquals("only the last one", listOf("Add 1 tsp salt to 2 cups water", "-Fluff it with a fork"), without.delete(3).texts())
        assertEquals("an empty card is just gone", rice.cards, rice.insert(3).delete(4).cards)
    }

    @Test
    fun sousChefImprovesNumbersWhileTheCookIsWriting() {
        val now = listOf(steps[0].let { it as Step.Text }.copy(text = "Add 1[tsp] salt to 2.25[cups] water"), Step.Wait("Microwave", 960, knob = "microwave_time"), steps[2])
        val written = rice.change(3) { it.copy(text = "Fluff it") }
        assertEquals(listOf(now[0], now[1], Step.Text("Fluff it")), written.follow(now).steps())
        val touched = rice.change(1) { it.copy(text = "Boil 2 cups water with 1 tsp salt") }.delete(2).follow(now)
        assertEquals("what the cook wrote is never replaced", "Boil 2 cups water with 1 tsp salt", touched.cards[0].text)
        assertEquals("deleted stays deleted", listOf("Microwave", 960, true), touched.cards[1].run { listOf(text, seconds, isDeleted) })
        assertEquals("other steps cannot be compared", written, written.follow(now + steps))
    }

    @Test
    fun whereNothingCanBeWrittenTheCookGoesOn() {
        val store = DraftStore(folder.newFile("not a folder").resolve("drafts"))
        store.write("new", rice)
        assertNull(store.read("new"))
        store.delete("new")
    }

    @Test
    fun aDraftSurvivesEverything() {
        val store = DraftStore(folder.root.resolve("drafts"))
        assertNull(store.read("new"))
        val draft = rice.insert(1, seconds = 60).change(4) { it.copy(text = "לחכות") }.delete(1).copy(pasted = "Pancakes\n2 eggs", isPasting = true, notes = "yum")
        store.write("new", draft)
        assertEquals(draft, DraftStore(folder.root.resolve("drafts")).read("new"))
        assertNull(store.read("some-other/../recipe"))
        folder.root.resolve("drafts/new.json").writeText("{ half a fi")
        assertNull("unreadable is as good as nothing", store.read("new"))
        store.delete("new")
        assertFalse(folder.root.resolve("drafts/new.json").exists())
    }
}
