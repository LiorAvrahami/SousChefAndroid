package com.lioravrahami.souschef.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.editor.Chip
import com.lioravrahami.souschef.ui.editor.Difference
import com.lioravrahami.souschef.ui.editor.EditorActions
import com.lioravrahami.souschef.ui.editor.EditorPages
import com.lioravrahami.souschef.ui.editor.EditorState
import com.lioravrahami.souschef.ui.editor.Farewell
import com.lioravrahami.souschef.ui.editor.Help
import com.lioravrahami.souschef.ui.editor.Missing
import com.lioravrahami.souschef.ui.editor.Page
import com.lioravrahami.souschef.ui.editor.ReadRecipe
import com.lioravrahami.souschef.ui.editor.StepCard
import com.lioravrahami.souschef.ui.editor.StepDraft
import com.lioravrahami.souschef.ui.editor.Way
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages of the editor, looked at and pressed on phones of different size, by day and by night. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class EditorShotsTest(private val phone: String, private val qualifiers: String) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val done = mutableListOf<String>()
    private val actions = object : EditorActions {
        override fun rename(name: String) { done += "name $name" }
        override fun note(notes: String) { done += "note $notes" }
        override fun write(card: Int, text: String) { done += "write $card $text" }
        override fun open(card: Int) { done += "open $card" }
        override fun close(card: Int) { done += "close $card" }
        override fun finish(card: Int) { done += "finish $card" }
        override fun addStep() { done += "step" }
        override fun addWait(after: Int?) { done += "wait after $after" }
        override fun changeTime(card: Int) { done += "time of $card" }
        override fun setTime(seconds: Int) { done += "set $seconds" }
        override fun move(card: Int, by: Int) { done += "move $card $by" }
        override fun delete(card: Int) { done += "delete $card" }
        override fun bringBack(card: Int) { done += "bring back $card" }
        override fun openPaste(text: String) { done += "open paste [$text]" }
        override fun paste(text: String) { done += "paste $text" }
        override fun rewritePasted(text: String) { done += "rewrite $text" }
        override fun clearPasted() { done += "clear" }
        override fun askSousChef() { done += "ask" }
        override fun stopSousChef() { done += "stop" }
        override fun usePasted() { done += "use" }
        override fun closePage() { done += "close page" }
        override fun save() { done += "save" }
        override fun saveAs(way: Way) { done += "save $way" }
        override fun forgetFailure() { done += "forget failure" }
        override fun leave() { done += "leave" }
        override fun startFresh() { done += "fresh" }
        override fun throwAway() { done += "throw away" }
        override fun keepWriting() { done += "keep" }
    }

    // ---------------------------------------------------------------- recipes

    private fun card(id: Int, text: String, vararg chips: Chip, seconds: Int? = null, isDeleted: Boolean = false) =
        StepCard(StepDraft(id, text, seconds, isDeleted = isDeleted), if (isDeleted) 0 else id, chips.toList())

    private val challah = listOf(
        card(1, "Mix 1 kg flour with 2 tbsp dry yeast", Chip("flour", "1000 g · 8 cups"), Chip("dry yeast", "18 g · 2 tbsp")),
        card(2, "Add 2 cups lukewarm water, 3 eggs and ½ cup oil", Chip("lukewarm water", "480 g · 2 cups"), Chip("eggs", "3 · 150 g"), Chip("oil", "109 g · ½ cup")),
        card(3, "Knead for 10 minutes, then add 1 tbsp salt", Chip("timer", "10 min", isTimer = true), Chip("salt", "18 g · 1 tbsp")),
        card(4, "Let the dough rise under a towel", seconds = 4500),
        card(5, "Divide into 6 strands and braid them"),
        card(6, "Second rise", seconds = 2700),
        card(7, "Bake at 180 °C for 35 minutes", Chip("oven", "180 °C"), Chip("timer", "35 min", isTimer = true)),
    )

    private val hebrew = listOf(
        card(1, "מערבבים 500 גרם קמח עם 2 כפיות שמרים יבשים", Chip("קמח", "500 g · 4 cups"), Chip("שמרים יבשים", "6 g · 2 tsp")),
        card(2, "מוסיפים 1 1/2 כוסות מים ו-3 כפות שמן זית", Chip("מים", "360 g · 1½ cups"), Chip("שמן זית", "41 g · 3 tbsp")),
        card(3, "נותנים לבצק לנוח", seconds = 3600),
        card(4, "אופים 40 דקות ב-220 °C", Chip("timer", "40 min", isTimer = true), Chip("oven", "220 °C")),
    )

    private val fresh = EditorState.Ready(
        isNew = true, name = "", notes = "", cards = emptyList(), openCard = null, page = Page.Writing, isResumed = false,
        missing = null, farewell = null, isSaving = false, hasFailed = false, outcome = null, round = 0,
    )
    private val bread = fresh.copy(isNew = false, name = "Grandma's challah", notes = "For Friday evening. Freezes well, sliced.", cards = challah)

    private val pancakes = """
        Grandma's Pancakes

        1. Mix 2 cups flour with 1 tbsp sugar
        2. Whisk in 1 ½ cups milk and 2 eggs
        3. Let the batter rest for 30 minutes
        4. Fry in butter, 2 minutes on each side
    """.trimIndent()
    private val read = ReadRecipe(
        "Grandma's Pancakes",
        listOf(
            StepDraft(0, "Mix 2 cups flour with 1 tbsp sugar"),
            StepDraft(1, "Whisk in 1 1/2 cups milk and 2 eggs"),
            StepDraft(2, "Let the batter rest", seconds = 1800),
            StepDraft(3, "Fry in butter, 2 minutes on each side"),
        ),
    )

    private fun shoot(name: String, state: EditorState.Ready) {
        show { EditorPages(state, actions) }
        Shots.save(rule, "editor-$name-$phone")
    }

    private fun scrollTo(text: String) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun show(content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        rule.activityRule.scenario.recreate()
        rule.show(content)
        rule.waitForIdle()
    }

    // ---------------------------------------------------------------- writing

    @Test
    fun aNewRecipe() {
        shoot("1-new", fresh)
        rule.onNodeWithTag(TestTags.EDITOR_NAME).assertIsFocused().performTextInput("Shakshuka")
        rule.onNodeWithTag(TestTags.EDITOR_NAME).performImeAction()
        assertEquals("Enter behind the name begins the first step", listOf("name Shakshuka", "step"), done)
        done.clear()
        rule.onNodeWithText("First step").performClick()
        rule.onNodeWithText("Waiting time").performClick()
        rule.onNodeWithText("Paste a recipe").performClick()
        rule.onNodeWithText("Save").performClick()
        assertEquals(listOf("step", "wait after null", "open paste []", "save"), done)
    }

    @Test
    fun writingAStep() {
        val shakshuka = listOf(
            card(1, "Heat 3 tbsp olive oil in a pan", Chip("olive oil", "41 g · 3 tbsp")),
            card(2, "Fry 1 onion and 4 cloves garlic for 5 min", Chip("onion", "1 · 150 g"), Chip("cloves garlic", "4 · 12 g"), Chip("timer", "5 min", isTimer = true)),
        )
        shoot("2-open-card", fresh.copy(name = "Shakshuka", cards = shakshuka, openCard = 2))
        val field = rule.onNode(hasSetTextAction() and hasText("Fry 1 onion", substring = true))
        field.assertIsFocused().performTextInput("!")
        field.performImeAction()
        assertEquals(listOf("open 2", "write 2 Fry 1 onion and 4 cloves garlic for 5 min!", "finish 2"), done)
        done.clear()
        rule.onNodeWithContentDescription("Move step 2 up").performClick()
        rule.onNodeWithContentDescription("Move step 2 down").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Add a waiting time after step 2").performClick()
        rule.onNodeWithContentDescription("Delete step 2").performClick()
        assertEquals(listOf("move 2 -1", "wait after 2", "delete 2"), done)
    }

    @Test
    fun enterAndSeveralLines() {
        show { EditorPages(fresh.copy(name = "Rice", cards = listOf(card(1, "Boil")), openCard = 1), actions) }
        val field = rule.onNodeWithTag(TestTags.EDITOR_STEP)
        // Keyboards may send the Enter key as text, alone or together with a word.
        field.performTextInput(" water\n")
        field.performTextInput("\n")
        assertEquals(listOf("open 1", "write 1 Boil water", "finish 1", "finish 1"), done)
        done.clear()
        field.performTextInput("Mix\nBake 20 min\n")
        assertEquals("several lines are a recipe, not a step", listOf("open paste [Mix\nBake 20 min]"), done)
        field.assert(hasText("Boil water"))
    }

    @Test
    fun anExistingRecipe() {
        shoot("3-challah", bread)
        scrollTo("Bake at 180 °C for 35 minutes")
        Shots.save(rule, "editor-4-challah-end-$phone")
        rule.onNodeWithText("45 min").performClick()
        assertEquals(listOf("time of 6"), done)
        scrollTo("Freezes well")
        Shots.save(rule, "editor-5-notes-$phone")
    }

    @Test
    fun aWaitingCard() {
        shoot("6-open-wait", bread.copy(openCard = 4))
        rule.onNodeWithText("1 h 15 min").assertIsDisplayed()
        rule.onNodeWithContentDescription("Delete step 4").assertIsDisplayed()
    }

    @Test
    fun hebrewRecipe() = shoot("7-hebrew", bread.copy(name = "לחם של סבתא", notes = "", cards = hebrew, openCard = 2))

    @Test
    fun undoAndWhatIsMissing() {
        val cards = listOf(card(1, "Boil 300 ml water", Chip("water", "300 g · 1¼ cups")), card(2, "Add 1 tsp jasmine leaves", isDeleted = true))
        shoot("8-undo-no-name", fresh.copy(cards = cards, missing = Missing(Missing.Part.NAME, 1)))
        rule.onNodeWithTag(TestTags.EDITOR_NAME).assertIsFocused()
        scrollTo("Undo")
        rule.onNodeWithText("Undo").performClick()
        assertEquals("bring back 2", done.last())
    }

    @Test
    fun noStepsAndWelcomeBack() {
        shoot("9-resumed-no-steps", fresh.copy(name = "Jasmine tea", isResumed = true, missing = Missing(Missing.Part.STEPS, 1)))
        scrollTo("Welcome back")
        rule.onNodeWithText("Throw it away").performClick()
        assertEquals("fresh", done.last())
    }

    @Test
    fun longTextsAndLargeLetters() {
        val long = card(
            1, "Put the rice, the water, the salt and the soup powder into a microwave-safe bowl that is at least twice as large as what is in it, because it foams a lot",
            Chip("boneless skinless chicken thighs", "1000 g · 4 cups + 2 tbsp"),
        )
        show {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
                EditorPages(bread.copy(name = "The very best microwaved rice with everything", cards = listOf(long) + challah.drop(1), openCard = 1), actions)
            }
        }
        Shots.save(rule, "editor-10-large-letters-$phone")
    }

    @Test
    fun manyStepsScrollToTheOpenOne() {
        val many = (1..25).map { card(it, "Add $it g of spice number $it", Chip("spice number $it", "$it g")) }
        var state by mutableStateOf(bread.copy(cards = many))
        show { EditorPages(state, actions) }
        state = state.copy(openCard = 20)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Delete step 20").assertIsDisplayed()
        rule.onNode(hasSetTextAction() and hasText("Add 20 g of spice number 20")).assertIsFocused()
    }

    // ---------------------------------------------------------------- the egg timer

    private val dial get() = rule.onNodeWithTag(TestTags.DIAL)

    /** The time on the dial, as a screen reader tells it. */
    private fun assertDial(time: String) = dial.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, time))

    @Test
    fun theDial() {
        shoot("11-dial", fresh.copy(page = Page.Dial(300)))
        dial.performTouchInput { click(Offset(width * 0.93f, height * 0.5f)) }
        assertDial("15 min")
        rule.onNodeWithText("+15 s").performClick()
        rule.onNodeWithText("+15 s").performClick()
        rule.onNodeWithText("Done").performClick()
        assertEquals(listOf("set 930"), done)

        // Dragged on from there to half an hour, and later against the end at the top.
        dial.performTouchInput {
            down(Offset(width * 0.93f, height * 0.5f))
            moveTo(Offset(width * 0.85f, height * 0.75f))
            moveTo(Offset(width * 0.5f, height * 0.93f))
            up()
        }
        assertDial("30 min")
        Shots.save(rule, "editor-12-dial-half-$phone")
        dial.performTouchInput {
            down(Offset(width * 0.5f, height * 0.93f))
            moveTo(Offset(width * 0.07f, height * 0.5f))
            moveTo(Offset(width * 0.45f, height * 0.07f))
            moveTo(Offset(width * 0.7f, height * 0.12f))
            up()
        }
        assertDial("1 h")
    }

    @Test
    fun theLongestTimeFits() = shoot("26-dial-longest", fresh.copy(page = Page.Dial(39 * 3600 + 55 * 60)))

    @Test
    fun theDialBeyondAnHour() {
        shoot("13-dial-long", fresh.copy(page = Page.Dial(4620)))
        assertDial("1 h 17 min")
        rule.onNodeWithText("−1 min").performClick()
        assertDial("1 h 16 min")
        rule.onNodeWithText("5 min").performClick()
        assertDial("5 min")
        rule.onNodeWithText("+5 s").performClick()
        assertDial("5 min 5 s")
        // More than fits on this dial: the next longer one has taken over.
        rule.onNodeWithText("+15 s").assertIsDisplayed()
    }

    @Test
    fun theDialWithAScreenReader() {
        show { EditorPages(fresh.copy(page = Page.Dial(600)), actions) }
        dial.performSemanticsAction(SemanticsActions.SetProgress) { it(660f) }
        assertDial("11 min")
    }

    // ---------------------------------------------------------------- pasting

    @Test
    fun pasting() {
        val clipboard = object : ClipboardManager {
            var text: String? = null
            override fun setText(annotatedString: AnnotatedString) = Unit
            override fun getText() = text?.let { AnnotatedString(it) }
        }
        show { CompositionLocalProvider(LocalClipboardManager provides clipboard) { EditorPages(fresh.copy(page = Page.Paste("", null, Help.Offered)), actions) } }
        Shots.save(rule, "editor-14-paste-empty-$phone")
        rule.onNodeWithText("Paste").performClick()
        rule.onNodeWithText("There is no text to paste yet. Copy the recipe first.").assertIsDisplayed()
        clipboard.text = pancakes
        rule.onNodeWithText("Paste").performClick()
        assertEquals(listOf("paste $pancakes"), done)
    }

    @Test
    fun pastedRecipes() {
        shoot("15-pasted", fresh.copy(page = Page.Paste(pancakes, read, Help.Offered)))
        rule.onNodeWithText("Let Sous Chef read it").performClick()
        rule.onNodeWithText("Use these 4 steps").performClick()
        rule.onNodeWithContentDescription("Throw this text away").performClick()
        assertEquals(listOf("ask", "use", "clear"), done)
        scrollTo("Fry in butter")
        Shots.save(rule, "editor-23-pasted-end-$phone")
    }

    @Test
    fun sousChefIsReading() {
        // The spinner never stands still, so the clock has to.
        rule.mainClock.autoAdvance = false
        RuntimeEnvironment.setQualifiers(qualifiers)
        rule.activityRule.scenario.recreate()
        rule.show { EditorPages(fresh.copy(page = Page.Paste(pancakes, read, Help.Reading)), actions) }
        rule.mainClock.advanceTimeBy(1_000)
        Shots.save(rule, "editor-16-reading-$phone")
        rule.onNodeWithText("Stop").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("stop"), done)
    }

    @Test
    fun sousChefHasRead() {
        shoot("17-read", bread.copy(page = Page.Paste(pancakes, read, Help.Done, isAddition = true)))
        rule.onNodeWithText("Add these 4 steps").assertIsDisplayed()
    }

    @Test
    fun sousChefCouldNotRead() {
        shoot("18-not-read", fresh.copy(page = Page.Paste(pancakes, read, Help.Failed("There is no internet connection."))))
        scrollTo("Try again")
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("ask"), done)
    }

    @Test
    fun onlyALink() {
        shoot("19-link", fresh.copy(page = Page.Paste("https://www.example.com/pancakes", ReadRecipe(null, emptyList()), Help.None)))
        rule.onNodeWithText("This is only a link. Open it, copy the recipe itself and paste that.").assertIsDisplayed()
    }

    // ---------------------------------------------------------------- the phone on its side

    @Test
    fun landscape() {
        if (phone != "phone") return
        RuntimeEnvironment.setQualifiers("w914dp-h411dp-land-xhdpi")
        rule.activityRule.scenario.recreate()
        var state by mutableStateOf(fresh.copy(page = Page.Dial(2700)))
        rule.show { EditorPages(state, actions) }
        Shots.save(rule, "editor-24-dial-landscape")
        rule.onNodeWithText("Done").assertIsDisplayed()
        state = bread.copy(openCard = 2)
        Shots.save(rule, "editor-25-writing-landscape")
    }

    // ---------------------------------------------------------------- questions

    @Test
    fun oneRecipeOrTwo() {
        shoot("20-question", bread.copy(page = Page.Question(Difference(added = listOf("honey"), removed = listOf("sugar"), runs = 12, otherVersion = null))))
        rule.onNodeWithText("Replace my recipe").performClick()
        rule.onNodeWithText("Keep both, try it as another version").performClick()
        assertEquals(listOf("save REPLACE", "save KEEP_BOTH"), done)
    }

    @Test
    fun beforeSomethingIsLost() {
        shoot("21-leave", bread.copy(farewell = Farewell.LEAVE))
        rule.onNodeWithText("Keep writing").performClick()
        rule.onNodeWithText("Throw away").performClick()
        assertEquals(listOf("keep", "throw away"), done)
    }

    @Test
    fun savingFailed() {
        shoot("22-failed", bread.copy(hasFailed = true))
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("forget failure", "save"), done)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf("phone", Shots.PHONE),
            arrayOf("small", Shots.SMALL_PHONE),
            arrayOf("dark", Shots.PHONE_DARK),
        )
    }
}
