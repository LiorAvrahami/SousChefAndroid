package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeSummary
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.TextPiece
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.ui.rate.NextExperiment
import java.util.Random

/** Recipes with a past, as a cook would have them after some months. */
internal object WorkshopSamples {
    private const val DAY = 24L * 3600 * 1000
    private val now = System.currentTimeMillis()

    fun daysAgo(days: Int): Long = now - days * DAY

    // ---------------------------------------------------------------- the list

    private fun summary(name: String, experiments: Int, lastDaysAgo: Int, vararg scores: Double) = RecipeSummary(
        Recipe(id = name, name = name), scores.size, experiments, scores.maxOrNull(), if (scores.isEmpty()) null else daysAgo(lastDaysAgo), scores.toList(),
    )

    val recipes = listOf(
        summary("Microwaved Rice", 7, 1, 6.0, 5.5, 7.0, 6.5, 7.5, 7.0, 4.5, 8.0, 7.5, 8.5, 7.5, 8.0),
        summary("No-knead bread with whole wheat and walnuts", 3, 9, 7.0, 6.0, 7.5, 7.0, 8.0),
        summary("חלה לשבת", 1, 13, 7.5, 8.0),
        summary("Shakshuka", 0, 30, 7.0),
        summary("Nerve-calming jasmine tea", 0, 0),
    )

    // ---------------------------------------------------------------- amounts

    private fun amount(index: Int, id: String, value: Double, unit: String, name: String, kind: AmountKind = AmountKind.INGREDIENT) =
        Amount(index, index, 0, id, value, unit, name, kind, null)

    val rice = amount(0, "rice", 1.0, "cups", "rice")
    val water = amount(1, "water", 440.0, "g", "water")
    val salt = amount(2, "salt", 3.0, "shakes", "salt")
    val soup = amount(3, "soup_powder", 1.0, "tbsp", "soup powder")
    val microwave = amount(4, "microwave_time", 17.0, "min", "microwave", AmountKind.TIME)

    private val riceView = AmountView("1 cup", "185 g", "1 cup", gramsEstimated = true)
    private val waterView = AmountView("440 g", "440 g", "1¾ cups + 1 tbsp", cupsEstimated = true)
    private val saltView = AmountView("3 shakes", counted = true)
    private val soupView = AmountView("1 tbsp", "9 g", "1 tbsp", gramsEstimated = true)

    private fun change(amount: Amount, today: String, then: String, relative: Double, name: String = amount.name) =
        Changes.Change(amount, amount.value, amount.value * (1 + relative), name, today, then, relative)

    // ---------------------------------------------------------------- experiments

    val runs = listOf(6.0, 5.5, 7.0, 6.5, 7.5, 7.0, 4.5, 8.0, 7.5, 8.5, 7.5, 8.0).mapIndexed { i, score ->
        ScoredRun("run${i + 1}", daysAgo(1 + (11 - i) * 5), score, isExperiment = i in setOf(1, 3, 4, 6, 7, 9, 10), ignored = i == 6)
    }

    /** A year of weekend experiments: a bumpy way up. */
    fun manyRuns(count: Int): List<ScoredRun> {
        val dice = Random(11)
        return List(count) { i ->
            val score = (5.5 + 3.2 * i / count + dice.nextGaussian() * 0.8).coerceIn(2.0, 9.5)
            ScoredRun("run${i + 1}", daysAgo((count - i) * 6), Math.round(score * 2) / 2.0, isExperiment = dice.nextInt(3) > 0, ignored = dice.nextInt(15) == 0)
        }
    }

    val next = NextExperiment(
        ExperimentPlan(
            "v", emptyList(), "Against “too dry”: more water. Also a shorter microwave time, just to see what that does.",
            expected = 8.34, spread = 0.7,
        ),
        listOf(
            change(water, "440 g", "470 g", 0.07),
            change(microwave, "17 min", "15 min 30 s", -0.09, "microwave time"),
        ),
        otherVersion = null,
    )

    val baseline = NextExperiment(
        ExperimentPlan("v", emptyList(), "First cook it as it is, so that there is something to compare with.", PlanKind.BASELINE), emptyList(), null,
    )
    val nothingToTry = NextExperiment(ExperimentPlan("v", emptyList(), "Every amount of this recipe is fixed.", PlanKind.NOTHING_TO_TRY), emptyList(), null)

    val notebook = listOf(
        NotebookEntry.Note(
            "n5", daysAgo(1), DecidedBy.CHEF, "You said twice that the salt is perfect, so I keep it. The water still looks promising.",
            undone = false, canUndo = false,
        ),
        NotebookEntry.Note("n4", daysAgo(1), DecidedBy.CHEF, "No more changes to: salt.", undone = false, canUndo = true, introduced = false),
        NotebookEntry.Note(
            "n6", daysAgo(1), DecidedBy.APP, "Sous Chef had an idea for another way to cook this, but it changes the rice, and you want that to stay as it is.",
            undone = false, canUndo = false,
        ),
        NotebookEntry.Run(
            "run12", daysAgo(1), 8.0, isExperiment = false, version = null, differences = emptyList(),
            comment = "Good as always, maybe a bit dry at the edges. Salt is perfect.", tastes = listOf(Taste("A bit too dry"), Taste("Just right: salt", readByChef = true)), doubt = null,
        ),
        NotebookEntry.Run(
            "run11", daysAgo(6), 7.5, isExperiment = true, version = null,
            differences = listOf(change(water, "440 g", "480 g", 0.09), change(microwave, "17 min", "18 min 30 s", 0.09, "microwave time")),
            comment = "", tastes = listOf(Taste("A bit too wet"), Taste("Just right: doneness, salt")), doubt = null,
        ),
        NotebookEntry.Note(
            "n3", daysAgo(11), DecidedBy.APP, "New best: the run of 13 Dec. Your recipe now has water: 414 g → 440 g, microwave time: 15 min → 17 min.",
            undone = false, canUndo = true, isNewBest = true,
        ),
        NotebookEntry.Run(
            "run10", daysAgo(11), 8.5, isExperiment = true, version = null, differences = emptyList(),
            comment = "Wow! Fluffy, every grain on its own. The kids asked for more, and so did I. Next time I want to try it with a bay leaf in the water, " +
                "and maybe toast the rice first the way my grandmother used to do it, in a dry pan until it smells of nuts.",
            tastes = listOf(Taste("Just right: moisture, doneness, salt")), doubt = null,
        ),
        NotebookEntry.Note("n2", daysAgo(20), DecidedBy.COOK, "Rice: stays as it is.", undone = false, canUndo = true),
        NotebookEntry.Run(
            "run7", daysAgo(26), 4.5, isExperiment = true, version = null,
            differences = listOf(
                change(microwave, "17 min", "25 min", 0.47, "microwave time"), change(water, "440 g", "360 g", -0.18),
                change(soup, "9 g", "7.5 g", -0.17), change(salt, "3 shakes", "2½ shakes", -0.16),
            ),
            comment = "Forgot it in the microwave while I was on the phone.", tastes = listOf(Taste("Way too dry"), Taste("Very burnt")),
            doubt = "Doesn't count: you forgot it in the microwave",
        ),
        NotebookEntry.Note(
            "n1", daysAgo(40), DecidedBy.CHEF, "A new way to try: “Soaked first”. Soaking could help against the hard grains you mentioned.",
            undone = true, canUndo = false,
        ),
        NotebookEntry.Run(
            "run2", daysAgo(51), 5.5, isExperiment = true, version = "Soaked first", differences = listOf(change(water, "440 g", "390 g", -0.11)),
            comment = "יצא יבש מדי, צריך יותר מים. 7 דקות נוספות לא היו עוזרות.", tastes = listOf(Taste("Way too dry"), Taste("A bit bland")), doubt = null,
        ),
    )

    val experiments = ExperimentsState(runs, next, ChefState(connected = true), notebook)

    // ---------------------------------------------------------------- tweaks

    /** A curve with its top at [best], [height] points above its lowest end, and a band of ± [doubt]. */
    private fun curve(id: String, low: Double, high: Double, best: Double, top: Double, height: Double, doubt: Double, sweet: Double): KnobInsight {
        val x = List(25) { low + (high - low) * it / 24 }
        val reach = maxOf(best - low, high - best)
        val mean = x.map { top - height * ((it - best) / reach).let { d -> d * d } }
        return KnobInsight(id, 1.0, x, mean, mean.map { it - doubt }, mean.map { it + doubt }, best - sweet, best + sweet)
    }

    private val waterDots = listOf(414.0 to 6.0, 390.0 to 5.5, 414.0 to 7.0, 430.0 to 7.5, 400.0 to 6.5, 440.0 to 8.5, 480.0 to 7.5, 440.0 to 8.0)

    val waterTweak = Tweak(
        water, "Water", waterView, tuning = true, TweakRange(300.0, 620.0, "300 g", "620 g", chosen = true), DecidedBy.CHEF,
        reason = "You often write that it came out dry.", story = "More water would probably be better: about 470 g.",
        Picture.Curve(curve("water", 300.0, 620.0, 470.0, 8.3, 3.1, 0.7, 22.0), 440.0, waterDots.map { (x, y) -> Dot(x, y) }),
    )
    val timeTweak = Tweak(
        microwave, "Microwave time", AmountView("17 min"), tuning = true, TweakRange(10.0, 28.0, "10 min", "28 min"), DecidedBy.APP, reason = "",
        story = "Seems right as it is.",
        Picture.Curve(curve("microwave_time", 10.0, 28.0, 17.4, 8.1, 2.4, 0.8, 1.6), 17.0, listOf(15.0 to 6.0, 15.0 to 7.0, 16.0 to 7.5, 17.0 to 8.5, 18.5 to 7.5, 17.0 to 8.0).map { (x, y) -> Dot(x, y) }),
    )
    val soupTweak = Tweak(
        soup, "Soup powder", soupView, tuning = true, TweakRange(0.5, 2.0, "4.5 g", "18 g"), DecidedBy.COOK, reason = "", story = "Hardly matters.",
        Picture.Curve(curve("soup_powder", 0.5, 2.0, 1.2, 7.9, 0.3, 0.6, 0.6), 1.0, listOf(Dot(1.0, 6.0), Dot(1.0, 8.5), Dot(1.25, 7.5))),
    )
    val saltTweak = Tweak(
        salt, "Salt", saltView, tuning = false, TweakRange(1.5, 6.0, "1½ shakes", "6 shakes"), DecidedBy.CHEF, reason = "You said twice that the salt is perfect.",
        story = "Experiments never change it.", Picture.None,
    )
    val riceTweak = Tweak(
        rice, "Rice", riceView, tuning = false, TweakRange(0.5, 2.0, "93 g", "370 g"), DecidedBy.COOK, reason = "",
        story = "Experiments never change it.", Picture.None,
    )
    val oliveOil = Tweak(
        amount(5, "olive_oil", 1.0, "tbsp", "olive oil"), "Olive oil", AmountView("1 tbsp", "14 g", "1 tbsp"), tuning = true,
        TweakRange(0.5, 2.0, "7 g", "28 g"), DecidedBy.APP, reason = "", story = "No idea yet.", Picture.Pending,
    )

    val tweaks = TweaksState(
        wishes = "Less salty if possible. Never change the amount of rice.", chefConnected = true, chefThinking = false,
        outlook = "I expect your recipe to score about 7.9 as it is, and about 8.4 with better amounts.",
        tweaks = listOf(waterTweak, timeTweak, soupTweak, riceTweak, saltTweak),
        questions = listOf(
            TasteQuestion("moisture", "Too dry", "Too wet", isOwn = false),
            TasteQuestion("doneness", "Undercooked", "Burnt", isOwn = false),
            TasteQuestion("salt", "Bland", "Too salty", isOwn = false),
            TasteQuestion("too_sticky", "Grains too loose", "Too sticky", isOwn = true),
        ),
    )

    // ---------------------------------------------------------------- the recipe

    private fun step(text: String, vararg amounts: AmountCard) = WrittenStep(listOf(TextPiece(text)), amounts.toList())

    val steps = listOf(
        step("Put the rice into a microwave-safe bowl", AmountCard(0, "rice", riceView)),
        step("Add the water", AmountCard(1, "water", waterView)),
        step("Add salt and soup powder", AmountCard(2, "salt", saltView), AmountCard(3, "soup powder", soupView)),
        WrittenStep(listOf(TextPiece("Microwave at "), TextPiece("800 W", strong = true), TextPiece(" for "), TextPiece("17 min", strong = true))),
        WrittenStep(listOf(TextPiece("Let it rest, "), TextPiece("5 min", strong = true)), isWait = true),
        step("Fluff it with a fork"),
    )

    private val firstSteps = steps.toMutableList().also {
        it[1] = step("Add the water", AmountCard(1, "water", AmountView("1¾ cups", "414 g", "1¾ cups")))
        it[3] = WrittenStep(listOf(TextPiece("Microwave at "), TextPiece("800 W", strong = true), TextPiece(" for "), TextPiece("15 min", strong = true)))
    }

    val written = WrittenState(
        versionId = "v", steps = steps, original = firstSteps,
        versions = listOf(
            VersionLine("v", "Original", "", 9, 8.5, isCurrent = true, archived = false, steps),
            VersionLine("v2", "Soaked first", "Soaking could help against the hard grains you mentioned.", 3, 7.5, isCurrent = false, archived = false, steps),
            VersionLine("v3", "With coconut milk", "", 0, null, isCurrent = false, archived = true, steps),
        ),
        notes = "Enough for two hungry people.",
    )

    val riceRecipe = RecipeState.Ready("Microwaved Rice", experiments, tweaks, written)

    val challah = RecipeState.Ready(
        "חלה לשבת",
        ExperimentsState(emptyList(), baseline, ChefState(offerClaude = true), emptyList()),
        TweaksState("", chefConnected = false, chefThinking = false, "After the first run you will see here what every amount does to the score.", emptyList()),
        WrittenState(
            "v",
            listOf(
                WrittenStep(
                    listOf(TextPiece("מערבבים את הקמח, השמרים והסוכר בקערה גדולה")),
                    listOf(
                        AmountCard(0, "קמח", AmountView("500 g", "500 g", "4 cups", cupsEstimated = true)),
                        AmountCard(1, "שמרים", AmountView("7 g", "7 g", "2¼ tsp", cupsEstimated = true)),
                    ),
                ),
                WrittenStep(listOf(TextPiece("אופים ב-"), TextPiece("180 °C", strong = true), TextPiece(" במשך "), TextPiece("30 min", strong = true), TextPiece(" עד שהחלה זהובה"))),
            ),
            original = null, versions = emptyList(), notes = "",
        ),
    )
}
