package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Text comes from people and web pages: whatever it is, nothing may crash and the basic promises must hold. */
class OddInputTest {
    private val pieces = listOf(
        "Add", "bake", "Let the dough rise", "chop", "of", "the", "and", "or", "to", "for", "at", "in", "into", "about",
        "another", "every", "half", "a", "an", "one",
        "2", "1/2", "1 ½", "¾", "0", "1/0", "1,000", "3,5", ".5", "2-3", "-18", "99999999999999999999", "7.", "12:30",
        "cups", "cup", "g", "tbsp.", "min", "hour", "°C", "C", "degrees", "cm", "W", "%", "x", "ml", "h",
        "flour", "eggs", "egg", "salt", "chicken", "cloves", "garlic", "oven", "water",
        "[cups]", "[]", "[g]", "[°C]", "[min]", "[", "]", "2[cups]", "3[]", "20[min]", "180[°C]", "1[egg]", "5[xyz]", "2[cm]",
        "(", ")", ",", ".", ":", ";", "-", "–", "/", "&", "+", "\n", "\t", "\u00A0", "\u200F", "\uFFFC", "\uE000", "🥚", "\"", "'",
        "כוס", "כפית", "קמח", "וחצי", "ו-", "ב-", "דקות", "לאפות", "חצי", "עוף", "ביצים", "3[כוסות]",
    )

    /** [mayGlue]: sometimes without any blanks between the pieces. */
    private fun texts(seed: Int, count: Int, mayGlue: Boolean = true) = Random(seed).let { random ->
        List(count) { List(random.nextInt(0, 14)) { pieces.random(random) }.joinToString(if (mayGlue && random.nextInt(4) == 0) "" else " ") }
    }

    @Test
    fun bracketingIsIdempotentAndHarmless() = texts(seed = 1, count = 4000).forEach { text ->
        val once = RecipeText.bracket(text)
        assertEquals("typed: <$text>", once, RecipeText.bracket(once))
        val fixed = StepText(text).amounts.map { text.substring(it.span) }
        assertTrue("existing amounts survive in <$text>", StepText(once).amounts.map { once.substring(it.span) }.containsAll(fixed))
    }

    @Test
    fun valuesSurviveWritingAndReading() = texts(seed = 2, count = 2000, mayGlue = false).forEach { text ->
        // nobody can tell where one number ends here
        if ("1/2 1/0" in text || "1/0 1/" in text) return@forEach
        val steps = listOf(Step.Text(text), Step.Wait(text.take(9), 60))
        val values = RecipeText.values(steps)
        assertEquals(steps, RecipeText.withValues(steps, values))
        val doubled = values.map { it * 2 + 1 }
        val back = RecipeText.values(RecipeText.withValues(steps, doubled))
        assertTrue("<$text> $doubled $back", back.size == doubled.size && back.zip(doubled).all { (a, b) -> Numbers.same(a, b) })
    }

    @Test
    fun plansAndKnobsHoldTheirPromises() {
        texts(seed = 3, count = 3000).chunked(5).forEachIndexed { i, chunk ->
            val steps = chunk.map { Step.Text(RecipeText.bracket(it)) } + Step.Wait(chunk[0].take(12), i)
            val (assigned, knobs) = Knobs.assign(steps, emptyList())
            val ids = RecipeText.amounts(assigned).map { it.knobId }
            assertEquals("no knob twice in $chunk", ids.size, ids.toSet().size)
            assertTrue("every amount has a known knob in $chunk", ids.all { id -> knobs.any { it.id == id } })
            assertEquals("idempotent for $chunk", Knobs.Assigned(assigned, knobs), Knobs.assign(assigned, knobs, assigned))

            val values = RecipeText.values(steps).map { it * 1.1 }
            val plan = CookPlanner.plan(assigned, values, scale = 2.0)
            assertEquals("unique keys in $chunk", plan.pages.size, plan.pages.map { it.key }.toSet().size)
            assertTrue(plan.pages.filterIsInstance<CookPage.Wait>().all { it.label.isNotBlank() })
            Changes().between(assigned, null, values)
            Safety.floors(RecipeVersion(recipeId = "r", name = "v", steps = assigned))
        }
    }

    /** The lines of a pasted list are read once more to find out where their ingredients are used. */
    @Test
    fun listsOfAnythingHoldTheirPromises() = texts(seed = 6, count = 3000).chunked(6).forEach { chunk ->
        val list = chunk.take(3).map { GetReady.PREFIX + ListedItem.bracket(it) }
        val steps = (list + chunk.drop(3).map(RecipeText::bracket)).map { Step.Text(it) } + Step.Wait(chunk[4].take(20), 60)
        val plan = CookPlanner.plan(steps, scale = 2.0)
        assertEquals("unique keys in $chunk", plan.pages.size, plan.pages.map { it.key }.toSet().size)
        assertTrue("labels in $chunk", plan.pages.filterIsInstance<CookPage.Wait>().all { it.label.isNotBlank() })
        val cards = plan.pages.filterIsInstance<CookPage.Do>().flatMap { it.cards }
        assertTrue("names in $chunk", (cards + plan.gather).all { it.name.isNotBlank() && it.view.written.isNotBlank() })
        val shown = cards.mapNotNull { it.amountIndex }
        assertEquals("no amount twice in $chunk", shown.toSet().size, shown.size)
    }

    @Test
    fun editedRecipesStayConsistent() {
        val recipes = texts(seed = 4, count = 1500).chunked(5).map { chunk -> chunk.map { Step.Text(RecipeText.bracket(it)) } }
        recipes.chunked(3).forEachIndexed { i, chunk ->
            val versions = chunk.mapIndexed { v, steps -> RecipeVersion("v$i-$v", "r", "v$v", steps, createdAt = v.toLong()) }
            val synced = Knobs.sync(Recipe("r", "x"), versions)
            assertEquals(synced, Knobs.sync(synced.first, synced.second))
        }
    }

    @Test
    fun pastingAnythingGivesSomeSteps() = texts(seed = 5, count = 1500).chunked(3).forEach { chunk ->
        val pasted = RecipeText.parsePasted(chunk.joinToString("\n"))
        assertTrue(pasted.steps.none { it is Step.Text && it.text.isBlank() })
    }
}
