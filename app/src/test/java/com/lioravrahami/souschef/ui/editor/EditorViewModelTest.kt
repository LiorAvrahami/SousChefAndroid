package com.lioravrahami.souschef.ui.editor

import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.PastedRecipe
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Writing, leaving by accident, saving: with the real database and real files. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class EditorViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = AppContainer.from(ApplicationProvider.getApplicationContext())
    private val open = mutableListOf<EditorViewModel>()

    /** What Sous Chef answers when he is asked to read something. */
    private var sousChef = CompletableDeferred<PastedRecipe>()

    @After
    fun tearDown() {
        sousChef.cancel()
        open.forEach { it.viewModelScope.cancel() }
    }

    private fun editor(recipeId: String? = null, versionId: String? = null, sousChefReads: suspend (String) -> PastedRecipe = { sousChef.await() }) =
        EditorViewModel(app, recipeId, versionId, DraftStore(folder.root), sousChefReads).also { vm ->
            open += vm
            vm.viewModelScope.launch { vm.state.collect {} }
        }

    private fun <T : Any> eventually(what: String, get: () -> T?): T {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            get()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("still waiting for: $what")
    }

    private fun EditorViewModel.waitFor(what: String, condition: (EditorState.Ready) -> Boolean): EditorState.Ready =
        eventually(what) { (state.value as? EditorState.Ready)?.takeIf(condition) }

    private fun EditorViewModel.ready() = waitFor("the editor") { true }

    private fun EditorViewModel.savedId(): String = (waitFor("the end") { it.outcome != null }.outcome as Outcome.Saved).recipeId

    private fun EditorViewModel.writeStep(text: String) {
        addStep()
        write(waitFor("a new card") { it.openCard != null && it.cards.last().draft.text.isEmpty() }.openCard!!, text)
    }

    private fun details(id: String): RecipeDetails = runBlocking { app.repository.details(id)!! }

    private fun RecipeDetails.texts() = current!!.steps.map { if (it is Step.Text) it.text else (it as Step.Wait).run { "$label $seconds" } }

    private fun createRice() = runBlocking {
        app.repository.create("Rice", listOf(Step.Text("Add 200[g] rice"), Step.Text("Add 400[g] water"), Step.Wait("Microwave", 900)))
    }

    /** A file that is still being written is no draft yet. */
    private fun draftIsKept() = folder.root.listFiles().orEmpty().any { !it.name.endsWith(".new") }

    // ---------------------------------------------------------------- writing

    @Test
    fun aNewRecipeFromTheFirstWordToTheDatabase() {
        val vm = editor()
        assertTrue(vm.ready().isNew)
        vm.rename("Shakshuka")
        vm.writeStep("Fry 1 onion in 3 tbsp olive oil for 5 min")
        val card = vm.waitFor("the chips") { it.cards.single().chips.isNotEmpty() }.cards.single()
        assertEquals(listOf("onion", "olive oil", "timer"), card.chips.map { it.name })
        assertEquals("5 min", card.chips.last().value)

        vm.finish(card.draft.id)
        assertEquals("Enter opens the next card", 2, vm.waitFor("two cards") { it.cards.size == 2 }.openCard)
        vm.addWait(after = 2)
        assertEquals(Page.Dial(300), vm.waitFor("the dial") { it.page is Page.Dial }.page)
        vm.setTime(720)
        val wait = vm.waitFor("the waiting card") { it.page == Page.Writing }
        assertEquals("the waiting time takes the place of the empty card", listOf(false, true), wait.cards.map { it.draft.isWait })
        vm.write(wait.openCard!!, "Let the sauce thicken")
        vm.note("With fresh bread")
        vm.save()

        val saved = details(vm.savedId())
        assertEquals("Shakshuka", saved.recipe.name)
        assertEquals("With fresh bread", saved.recipe.notes)
        assertEquals(listOf("Fry 1[] onion in 3[tbsp] olive oil for 5[min]", "Let the sauce thicken 720"), saved.texts())
        assertTrue(RecipeText.amounts(saved.current!!.steps).all { it.knobId.isNotEmpty() })
        eventually("the next experiment") { details(saved.recipe.id).brain.next }
        eventually("the draft to be gone") { true.takeIf { !draftIsKept() } }
    }

    @Test
    fun emptyCardsVanishByThemselves() {
        val vm = editor()
        vm.ready()
        vm.addStep()
        val first = vm.waitFor("a card") { it.openCard != null }.openCard!!
        vm.finish(first)
        assertTrue("Enter on an empty card ends the list", vm.waitFor("no card") { it.openCard == null }.cards.isEmpty())
        vm.addStep()
        vm.close(vm.waitFor("a card") { it.openCard != null }.openCard!!)
        vm.waitFor("no card") { it.cards.isEmpty() }
    }

    @Test
    fun savingNeedsANameAndAStep() {
        val vm = editor()
        vm.ready()
        vm.save()
        assertEquals(Missing(Missing.Part.NAME, 1), vm.waitFor("a hint") { it.missing != null }.missing)
        vm.save()
        vm.waitFor("another hint") { it.missing?.tries == 2 }
        vm.rename("Rice")
        vm.waitFor("no hint") { it.missing == null }
        vm.save()
        assertEquals(Missing.Part.STEPS, vm.waitFor("a hint") { it.missing != null }.missing!!.part)
    }

    // ---------------------------------------------------------------- leaving

    @Test
    fun leavingByAccidentLosesNothing() {
        val vm = editor()
        vm.ready()
        vm.rename("Rice")
        vm.writeStep("Boil water")
        vm.leave()
        assertEquals(Farewell.LEAVE, vm.waitFor("the question") { it.farewell != null }.farewell)
        vm.keepWriting()
        assertNull(vm.waitFor("the cards") { it.farewell == null }.outcome)
        eventually("the draft") { true.takeIf { draftIsKept() } }
        vm.viewModelScope.cancel()

        val later = editor()
        val state = later.ready()
        assertTrue(state.isResumed)
        assertEquals("Rice" to "Boil water", state.name to state.cards.single().draft.text)
        later.leave()
        later.waitFor("the question") { it.farewell != null }
        later.throwAway()
        assertEquals(Outcome.Left, later.waitFor("the end") { it.outcome != null }.outcome)
        eventually("the draft to be gone") { true.takeIf { !draftIsKept() } }
        assertFalse(editor().ready().isResumed)
    }

    @Test
    fun startingFreshForgetsTheDraft() {
        val earlier = editor()
        earlier.ready()
        earlier.rename("Rice")
        eventually("the draft") { true.takeIf { draftIsKept() } }
        earlier.viewModelScope.cancel()
        val vm = editor()
        assertTrue(vm.ready().isResumed)
        vm.startFresh()
        vm.waitFor("the question") { it.farewell == Farewell.START_FRESH }
        vm.throwAway()
        val state = vm.waitFor("an empty page") { !it.isResumed }
        assertEquals("", state.name)
        assertEquals("the fields must forget it, too", 1, state.round)
    }

    @Test
    fun nothingChangedNothingAsked() {
        val rice = createRice()
        val vm = editor(rice.id)
        vm.ready()
        vm.save()
        assertEquals(Outcome.Left, vm.waitFor("the end") { it.outcome != null }.outcome)
        assertEquals(rice, details(rice.id).recipe.copy(brain = rice.brain))
    }

    // ---------------------------------------------------------------- editing

    @Test
    fun betterNumbersAreSavedAtOnce() {
        val rice = createRice()
        val vm = editor(rice.id)
        vm.write(vm.ready().cards[1].draft.id, "Add 440 g water")
        vm.save()
        assertEquals(rice.id, vm.savedId())
        val saved = details(rice.id)
        assertEquals("Add 440[g] water", saved.texts()[1])
        assertEquals("Add 400[g] water", (saved.versions.single().original!![1] as Step.Text).text)
        assertTrue(saved.labNotes.single().change is LabChange.RecipeImproved)
    }

    /** "And 3" is a single word in Hebrew. */
    @Test
    fun aHebrewStepCanBeCorrectedAndSaved() {
        val id = runBlocking { app.repository.create("עוגה", listOf(Step.Text("מערבבים 500[גרם] קמח ו3[] ביצים"))).id }
        val vm = editor(id)
        val card = vm.ready().cards.single().draft
        vm.write(card.id, card.text.replace("מערבבים", "מערבבים היטב"))
        vm.save()
        assertEquals(listOf("מערבבים היטב 500[גרם] קמח ו3[] ביצים"), details(vm.savedId()).texts())
    }

    @Test
    fun aNewIngredientIsAskedAbout() {
        val rice = createRice()
        val vm = editor(rice.id)
        vm.ready()
        vm.writeStep("Add 1 tsp cumin")
        vm.save()
        val question = vm.waitFor("the question") { it.page is Page.Question }.page as Page.Question
        assertEquals(listOf("cumin"), question.difference.added)
        vm.closePage()
        assertEquals("nothing is saved before the answer", 1, details(rice.id).versions.size)
        vm.waitFor("the cards") { it.page == Page.Writing }
        vm.save()
        vm.waitFor("the question") { it.page is Page.Question }
        vm.saveAs(Way.KEEP_BOTH)
        vm.savedId()
        assertEquals(listOf(false, false), details(rice.id).versions.map { it.archived })
        assertEquals("the recipe stays as it is", 3, details(rice.id).current!!.steps.size)
    }

    @Test
    fun sousChefWorksOnTheSameRecipe() {
        val rice = createRice()
        val vm = editor(rice.id)
        vm.write(vm.ready().cards[0].draft.id, "Add 200 g basmati rice")
        runBlocking {
            app.repository.update(rice.id) { d -> d.copy(versions = d.versions.map { it.copy(steps = RecipeText.withValues(it.steps, listOf(200.0, 440.0, 900.0))) }) }
        }
        vm.waitFor("the new number on its card") { it.cards[1].draft.text == "Add 440 g water" }
        vm.save()
        vm.savedId()
        assertEquals(listOf("Add 200[g] basmati rice", "Add 440[g] water", "Microwave 900"), details(rice.id).texts())
    }

    @Test
    fun aDeletedRecipe() {
        val rice = createRice()
        runBlocking { app.repository.moveToTrash(rice.id) }
        val gone = editor(rice.id)
        eventually("the message") { true.takeIf { gone.state.value == EditorState.Gone } }

        runBlocking { app.repository.restore(rice.id) }
        val vm = editor(rice.id)
        vm.write(vm.ready().cards[1].draft.id, "Add 440 g water")
        runBlocking { app.repository.deleteForever(rice.id) }
        vm.save()
        val id = vm.savedId()
        assertNotEquals("what the cook wrote is saved as a new recipe", rice.id, id)
        assertEquals("Add 440[g] water", details(id).texts()[1])
    }

    // ---------------------------------------------------------------- pasting

    @Test
    fun aPastedRecipeIsReadyAtOnce() {
        val vm = editor()
        vm.ready()
        vm.openPaste()
        vm.paste("Pancakes\n\n1. Mix 2 cups flour with 1 tbsp sugar\n2. Let it rest for 30 minutes")
        val recipe = (vm.waitFor("what was understood") { (it.page as? Page.Paste)?.recipe != null }.page as Page.Paste).recipe!!
        assertEquals("Pancakes", recipe.name)
        assertEquals(listOf("Mix 2 cups flour with 1 tbsp sugar", "Let it rest"), recipe.steps.map { it.text })
        vm.usePasted()
        val state = vm.waitFor("the cards") { it.page == Page.Writing && it.cards.size == 2 }
        assertEquals("Pancakes", state.name)
        assertEquals(1800, state.cards[1].draft.seconds)
        vm.save()
        assertEquals("Mix 2[cups] flour with 1[tbsp] sugar", details(vm.savedId()).texts()[0])
    }

    @Test
    fun sousChefReadsAsWell() {
        val vm = editor()
        vm.ready()
        vm.openPaste("two cups of flour, then bake it")
        vm.waitFor("my own reading") { (it.page as? Page.Paste)?.recipe != null }
        vm.askSousChef()
        sousChef.complete(PastedRecipe("Bread", listOf(Step.Text("Mix 2[cups] flour"), Step.Text("Bake")), notes = "Serve warm"))
        eventually("his reading") { vm.pasted?.takeIf { it.name == "Bread" } }
        vm.usePasted()
        val state = vm.waitFor("the cards") { it.cards.size == 2 }
        assertEquals("Bread" to "Serve warm", state.name to state.notes)
    }

    @Test
    fun whenSousChefFailsMyOwnReadingStays() {
        val vm = editor()
        vm.ready()
        vm.openPaste("Boil 2 eggs\nPeel them")
        vm.waitFor("my own reading") { (it.page as? Page.Paste)?.recipe != null }
        vm.askSousChef()
        sousChef.completeExceptionally(LlmException("There is no internet connection.", LlmException.Kind.OFFLINE))
        eventually("the explanation") { vm.help as? Help.Failed }
        assertEquals(2, vm.pasted!!.steps.size)
        vm.closePage()
        vm.waitFor("the cards") { it.page == Page.Writing }
        vm.openPaste()
        assertEquals("the text is still there", "Boil 2 eggs\nPeel them", (vm.waitFor("the page") { it.page is Page.Paste }.page as Page.Paste).text)
        vm.paste("Serve them")
        vm.waitFor("both texts") { (it.page as? Page.Paste)?.text == "Boil 2 eggs\nPeel them\n\nServe them" }
        vm.clearPasted()
        vm.waitFor("an empty page") { (it.page as? Page.Paste)?.let { page -> page.text.isEmpty() && page.recipe == null } == true }
    }

    @Test
    fun theLastWordsCountEvenInAHurry() {
        val vm = editor()
        vm.ready()
        vm.openPaste("1. Boil 2 eggs")
        eventually("my own reading") { vm.pasted }
        vm.paste("2. Peel them")
        vm.usePasted()
        vm.usePasted()
        val cards = vm.waitFor("the cards") { it.page == Page.Writing && it.cards.isNotEmpty() }.cards
        assertEquals(listOf("Boil 2 eggs", "Peel them"), cards.map { it.draft.text })
    }

    /** The recipe has a name already, so what looked like a title may be its first step. */
    @Test
    fun aGuessedTitleIsNotLost() {
        val vm = editor()
        vm.ready()
        vm.rename("Pancakes")
        vm.openPaste("Dry things together\nAdd 2 eggs and 1 cup milk\nFry in butter")
        eventually("the reading") { vm.pasted?.takeIf { it.steps.isNotEmpty() } }
        vm.usePasted()
        val state = vm.waitFor("the cards") { it.page == Page.Writing && it.cards.isNotEmpty() }
        assertEquals("Pancakes", state.name)
        assertEquals(listOf("Dry things together", "Add 2 eggs and 1 cup milk", "Fry in butter"), state.cards.map { it.draft.text })
    }

    @Test
    fun anAnswerThatComesTooLateChangesNothing() {
        val isLate = CompletableDeferred<Unit>()
        // Blocks its thread, so it cannot be stopped any more.
        val vm = editor(sousChefReads = { runBlocking { sousChef.await() }.also { isLate.complete(Unit) } })
        vm.ready()
        vm.openPaste("two cups of flour, then bake it")
        vm.askSousChef()
        eventually("him to read") { vm.help as? Help.Reading }
        vm.rewritePasted("Boil 2 eggs")
        sousChef.complete(PastedRecipe("Bread", listOf(Step.Text("Mix 2[cups] flour"))))
        // On a very busy machine he is stopped before he has begun, and then there is no answer that could come too late.
        runBlocking { withTimeoutOrNull(10_000) { isLate.await() } }
        eventually("my own reading of the new text") { vm.pasted?.takeIf { recipe -> recipe.steps.map { it.text } == listOf("Boil 2 eggs") } }
        Thread.sleep(200)
        eventually("still the new text") { vm.pasted?.takeIf { it.name == null } }
        assertNotEquals(Help.Done, vm.help)
    }

    private val EditorViewModel.page: Page? get() = (state.value as? EditorState.Ready)?.page
    private val EditorViewModel.pasted: ReadRecipe? get() = (page as? Page.Paste)?.recipe
    private val EditorViewModel.help: Help? get() = (page as? Page.Paste)?.help
}
