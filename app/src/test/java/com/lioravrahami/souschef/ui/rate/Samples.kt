package com.lioravrahami.souschef.ui.rate

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.DefaultAxes
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Changes

/** What the rating pages show in pictures: believable dishes and comments. */
internal object Samples {
    private fun amount(name: String, kind: AmountKind = AmountKind.INGREDIENT) = Amount(0, 0, 0, name, 1.0, "", name, kind, null)

    fun change(name: String, from: String, to: String, kind: AmountKind = AmountKind.INGREDIENT) =
        Changes.Change(amount(name, kind), 1.0, 1.1, name, from, to, 0.1)

    val water = change("water", "414 g", "440 g")
    val microwave = change("microwave time", "15 min", "17 min", AmountKind.TIME)

    val riceRows = listOf(
        AmountRow(0, "Rice", "185 g", "≈ 1 cup"),
        AmountRow(1, "Water", "440 g", "≈ 1¾ cups + 1 tbsp"),
        AmountRow(2, "Salt", "3 shakes"),
        AmountRow(3, "Soup powder", "9 g", "≈ 1 tbsp"),
        AmountRow(4, "Microwave", "19 min", insteadOf = "17 min", timed = true),
    )

    val rice = RunForm(
        recipeName = "Microwaved Rice",
        isExperiment = true,
        changes = listOf(AmountRow(1, "Water", "440 g", insteadOf = "414 g"), AmountRow(4, "Microwave", "17 min", insteadOf = "15 min")),
        marks = ScoreMarks(ScoreMark("best so far", 8.5), ScoreMark("last time", 6.5)),
        axes = DefaultAxes.all,
        amounts = riceRows,
    )

    /** A plain cooking of a recipe with a scale of its own, all in Hebrew. */
    val challah = RunForm(
        recipeName = "חלה של סבתא",
        isExperiment = true,
        changes = listOf(AmountRow(0, "קמח", "520 g", insteadOf = "500 g"), AmountRow(1, "שמרים", "6 g", insteadOf = "7 g")),
        marks = ScoreMarks(last = ScoreMark("last time", 7.0)),
        axes = DefaultAxes.all + RatingAxis("sweetness", "לא מתוק", "מתוק מדי"),
        amounts = listOf(
            AmountRow(0, "קמח", "530 g", "≈ 4¼ cups", insteadOf = "520 g"),
            AmountRow(1, "שמרים", "6 g", "≈ 2 tsp"),
            AmountRow(2, "אפייה", "25 min"),
        ),
    )

    val plan = ExperimentPlan("v", emptyList(), "You found it a bit dry, so let's see what a little more water does while the time stays the same.")
    val next = NextExperiment(plan, listOf(change("water", "440 g", "465 g")), otherVersion = null)
    val nothingToTry = NextExperiment(plan.copy(why = "Every amount of this recipe is fixed.", kind = PlanKind.NOTHING_TO_TRY), emptyList(), null)
    val improvement = Improvement("note", earlierRun = null, otherVersion = null, changes = listOf(water, microwave), undone = false)

    private fun chef(id: String, text: String, change: LabChange? = null) = LabNote(id, "rice", "t", 1, DecidedBy.CHEF, text, change)

    val answered = ChefNews.Answered(
        listOf(
            chef("m", "You called it “perfectly fluffy, only the top a bit dry”. The time seems right now, so I look at the water next."),
            chef("k", "No more changes to: salt. You said it is just right.", LabChange.TrustChanged("t", 1.0, 0.0)),
        ),
    )

    private val reading = ChefNews.Reading(hasComment = true, watchUrl = "https://claude.ai/code/session_1")
    val saved = RateResult("rice", "Microwaved Rice", 8.5, isExperiment = true, improvement, next, reading)
}
