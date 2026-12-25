package com.lioravrahami.souschef.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.components.plain
import com.lioravrahami.souschef.ui.cook.CookingActions
import com.lioravrahami.souschef.ui.cook.CookingSession
import com.lioravrahami.souschef.ui.cook.CookingState
import com.lioravrahami.souschef.ui.cook.inFewWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pages of real recipes on the phones people have (without the room for the bars of the system). An ingredient the cook does not see is
 * an ingredient that is missing in the cake.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RealRecipesShotsTest(private val phone: String, private val qualifiers: String, private val fontScale: Float) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val clock = object : TimerClock {
        val now = 1_765_000_000_000L
        override fun wall() = now
        override fun elapsed() = now - 1_764_000_000_000L
        override fun bootCount() = 1
    }

    private val actions = object : CookingActions {
        override fun turnedTo(page: Int) = Unit
        override fun startWait(page: CookPage.Wait, next: String, more: Int?) = Unit
        override fun endWait(page: CookPage.Wait) = Unit
        override fun extend(timer: KitchenTimer, seconds: Int) = Unit
        override fun stop(timer: KitchenTimer) = Unit
        override fun open(timer: KitchenTimer) = Unit
        override fun toggleReadAloud() = Unit
        override fun rateNow() = Unit
        override fun rateLater() = Unit
        override fun leave() = Unit
        override fun throwAway() = Unit
    }

    private var shown by mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)

    private fun plan(vararg typed: String, values: List<Double>? = null, scale: Double = 1.0) =
        CookPlanner.plan(typed.map { Step.Text(RecipeText.bracket(it)) }, values, scale).pages

    private fun timer(pages: List<CookPage>, index: Int, secondsLeft: Int): KitchenTimer {
        val page = pages[index] as CookPage.Wait
        return TimerLogic.start("t${page.key}", "t", page.key, "Bread", page.label, pages.inFewWords(index + 1), page.seconds, clock).let {
            it.copy(
                endWall = clock.now + secondsLeft * 1000L,
                endElapsed = clock.elapsed() + secondsLeft * 1000L,
                state = if (secondsLeft <= 0) TimerState.RINGING else TimerState.RUNNING,
            )
        }
    }

    private fun shoot(name: String, pages: List<CookPage>, at: Int, timers: List<KitchenTimer> = emptyList(), experiment: Boolean = false) {
        shown = name to {
            CookingSession(
                CookingState.Ready("Grandma's bread", experiment, pages, waited = emptySet(), timed = emptyMap(), currentPage = at),
                "t", timers, clock, readAloud = false, keepScreenOn = true, actions = actions,
            )
        }
        Shots.save(rule, "real-$name-$phone")
        val page = pages.getOrNull(at)
        if (page is CookPage.Do) {
            val hidden = page.cards.map { it.view.primary }.filter { places(it).none(::isInSight) }
            val isAnnounced = rule.onAllNodesWithText("↓ more").fetchSemanticsNodes().isNotEmpty()
            assertTrue("$phone $name hides $hidden", hidden.isEmpty() || isAnnounced)
            val sentence = places(page.text.plain()).single()
            val firstCard = page.cards.flatMap { places(it.view.primary) }.minOfOrNull { it.boundsInRoot.top } ?: Float.MAX_VALUE
            assertTrue("$phone $name hides the instruction", isInSight(sentence) && sentence.boundsInRoot.bottom <= firstCard || isAnnounced)
        }
        if (page is CookPage.Wait && timers.any { it.state == TimerState.RUNNING }) {
            val countdown = rule.onNodeWithTag(TestTags.COUNTDOWN).fetchSemanticsNode()
            assertTrue("$phone $name: the app is the timer, so the time is always there", countdown.size.height > 0 && isInSight(countdown))
        }
        startLines()?.let { assertEquals("$phone $name: the start button is broken into $it", 2, it.size) }
    }

    /** Where the page shows [text]. It also measures texts that it does not show. */
    private fun places(text: String) =
        rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().filter { it.layoutInfo.isPlaced }

    private fun isInSight(node: SemanticsNode) = node.boundsInRoot.height >= node.size.height

    /** The text of the start button, line by line. */
    private fun startLines(): List<String>? {
        val nodes = rule.onAllNodes(hasText("Start\n", substring = true), useUnmergedTree = true)
        if (nodes.fetchSemanticsNodes().isEmpty()) return null
        val results = mutableListOf<TextLayoutResult>()
        nodes.onFirst().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        return (0 until layout.lineCount).map { layout.layoutInput.text.text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() }
    }

    private fun turnOn() {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        rule.activityRule.scenario.recreate()
        rule.show { shown?.let { (name, content) -> key(name) { content() } } }
    }

    /** The page with the most cards of a recipe the way it stands on the web, where every ingredient is half a sentence. */
    private fun shootPasted(name: String, text: String) {
        val pages = CookPlanner.plan(RecipeText.parsePasted(text.trimIndent()).steps).pages
        shoot(name, pages, pages.indices.maxBy { (pages[it] as? CookPage.Do)?.cards.orEmpty().size })
    }

    @Test
    fun pastedRecipes() {
        turnOn()
        shootPasted("20-chicken", """
            Greek chicken
            Ingredients
            1 kg boneless, skinless chicken thighs, cut into bite-size pieces
            4 tablespoons extra-virgin olive oil, plus more for drizzling at the end
            4 garlic cloves, finely chopped or grated on a microplane
            2 teaspoons dried oregano, crushed between your fingers
            Method
            In a large bowl, toss the chicken with the olive oil, garlic and oregano until it is coated on all sides.
            Fry for 8 minutes.
        """)
        shootPasted("21-banana-bread", """
            Banana bread
            Ingredients
            3 very ripe bananas, mashed
            1/2 cup unsalted butter, melted and slightly cooled
            2 large eggs, at room temperature, lightly beaten
            Method
            In a large bowl, whisk the bananas, butter and eggs together until combined.
            Bake for 50 minutes.
        """)
        shootPasted("22-salmon", """
            Salmon
            Ingredients
            4 skin-on salmon fillets, patted dry with paper towels
            2 tablespoons extra-virgin olive oil, plus more for drizzling
            Method
            Rub the salmon all over with the olive oil and season it generously with salt and freshly ground pepper.
            Bake for 12 minutes.
        """)
        shootPasted("23-pullet", """
            עוף בתנור
            מצרכים
            1 ק"ג פרגיות נקיות, חתוכות לרצועות בעובי של שני סנטימטרים
            4 כפות שמן זית כתית מעולה, ועוד קצת לסיום
            4 שיני שום, קצוצות דק מאוד
            2 כפיות פפריקה מעושנת מתוקה
            אופן ההכנה
            בקערה גדולה מערבבים היטב את הפרגיות עם שמן הזית, השום והפפריקה עד שהכול מצופה מכל הצדדים.
            אופים 40 דקות.
        """)
        shoot("24-long-sentence", plan("Boil a pot of water", LONG_STEP), 1)
    }

    @Test
    fun realRecipes() {
        turnOn()
        val rise = plan("Mix 500 g flour with 350 ml water", "Cover and let rise for 1 hour", "Bake for 40 min")
        shoot("01-start-1h", rise, 1)
        val night = plan("Mix 500 g flour with 350 ml water", "Cover and let rise for 1 hour 15 min", "Bake for 40 min")
        shoot("02-start-75-min", night, 1)

        val dry = plan("Preheat the oven to 180 C", "Mix 250 g flour, 200 g sugar, 50 g cocoa, 2 tsp baking powder, 1 tsp baking soda and 1 tsp salt in a big bowl")
        shoot("03-six-cards", dry, 1)
        val wet = plan("Preheat the oven to 180 C", "Whisk 300 ml milk, 200 ml cream, 100 ml water and 50 ml oil in a pot over low heat")
        shoot("04-ml-cards", wet, 1)
        val challah = plan("Turn on the mixer", "Knead 500 g flour, 80 g sugar, 7 g dry yeast, 2 eggs, 200 ml water, 60 ml oil and 10 g salt until smooth")
        shoot("05-challah", challah, 1)
        val changed = plan(
            "Preheat the oven to 180 C", "Mix 250 g flour, 200 g sugar, 50 g cocoa and 300 ml milk",
            values = listOf(180.0, 250.0, 170.0, 60.0, 350.0),
        )
        shoot("06-experiment", changed, 1, experiment = true)

        val two = plan("Shape the dough", "Bake at 250 C for 15 min with the lid on, then lower to 200 C, take the lid off and bake for another 30 min", "Let it cool")
        shoot("07-two-waits", two, 1)
        shoot("08-first-is-done", two, 2, listOf(timer(two, 2, -4)))
        shoot("09-second-wait", two, 3)
        val eggs = plan("Boil a pot of water", "Boil 6 eggs for 7 minutes and put them in cold water for 5 minutes", "Peel them")
        shoot("10-eggs-done", eggs, 2, listOf(timer(eggs, 2, -4)))
        shoot("11-eggs-second", eggs, 3, listOf(timer(eggs, 3, 200)))

        val steak = plan("Fry the steak 3 minutes per side", "Let the steak rest for 10 minutes before slicing", "Slice it")
        shoot("12-rest-before-slicing", steak, 2)
        val half = plan("Beat 100 g butter", "Add 1/2 a cup of sugar and 1/2 a lemon")
        shoot("13-half-a-cup", half, 1)
        val hebrew = plan("מחממים תנור ל-180 מעלות", "מחלקים את הבצק ל-4 חלקים ומשטחים")
        shoot("14-hebrew-parts", hebrew, 1)
    }

    companion object {
        private const val LONG_STEP = "Meanwhile, peel the potatoes, cut them into pieces that are all of about the same size, rinse them under cold water " +
            "until it runs clear, and dry them well with a clean towel, because wet potatoes never get crisp in the oven, however long they stay there"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf<Any>("s23", "w360dp-h732dp-xhdpi", 1f),
            arrayOf<Any>("pixel", "w411dp-h860dp-xhdpi", 1f),
            arrayOf<Any>("small", "w360dp-h592dp-xhdpi", 1f),
            arrayOf<Any>("s23large", "w360dp-h732dp-xhdpi", 1.3f),
            arrayOf<Any>("pixelhuge", "w411dp-h860dp-xhdpi", 2f),
            arrayOf<Any>("smallhuge", "w360dp-h592dp-xhdpi", 2f),
            arrayOf<Any>("lying", "w732dp-h336dp-land-xhdpi", 1f),
            arrayOf<Any>("lyinglarge", "w732dp-h336dp-land-xhdpi", 1.3f),
        )
    }
}
