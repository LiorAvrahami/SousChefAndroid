package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.ui.components.scoreText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/*
 * What the workshop says, in plain English. Names may be in any language: in the middle of a sentence they are isolated, or a
 * Hebrew name would pull the numbers around it to its other side.
 */

internal fun isolated(name: String): String = if (name.any { it in RIGHT_TO_LEFT }) "\u2068$name\u2069" else name

private val RIGHT_TO_LEFT = '\u0590'..'\u08FF'

/** An amount that is not torn apart at the end of a line; only "1¾ cups + 1 tbsp" may break, before the plus. */
internal fun glued(amount: String): String = amount.replace(' ', '\u00A0').replace("\u00A0+", " +")

internal val Trial.cookedAt: Long get() = finishedAt ?: createdAt

/** Whether the cook or Sous Chef has said that this run does not count at all. */
internal val Trial.isIgnored: Boolean get() = extra.trust <= 0.05

/** "12 Oct", or "12 Oct 2025" when that was in another year. */
internal fun day(millis: Long, today: LocalDate = LocalDate.now()): String =
    dayAndMonth(millis) + millis.toLocalDate().let { if (it.year == today.year) "" else " ${it.year}" }

/** "12 Oct" */
internal fun dayAndMonth(millis: Long): String = millis.toLocalDate().format(DAY)

internal fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "12 runs, 7 experiments" */
internal fun history(runs: Int, experiments: Int): String {
    if (runs == 0) return "never cooked"
    val tried = when (experiments) {
        0 -> ""
        1 -> ", 1 experiment"
        else -> ", $experiments experiments"
    }
    return (if (runs == 1) "1 run" else "$runs runs") + tried
}

// -------------------------------------------------------------------- tastes

/** "A bit too dry", "Way too dry", "Very burnt"; null when it was just right. */
internal fun RatingAxis.inWords(value: Double): String? {
    if (abs(value) < 0.5) return null
    val label = (if (value < 0) lowLabel else highLabel).replaceFirstChar { it.lowercase() }
    return when {
        abs(value) < 1.5 -> "A bit $label"
        label.startsWith("too ") -> "Way $label"
        else -> "Very $label"
    }
}

/** The answers about a run: what was off, one by one, then everything that was right in one go. */
internal fun tastes(trial: Trial, axes: List<RatingAxis>): List<Taste> {
    val answers = axes.mapNotNull { axis -> trial.axis(axis.id)?.let { Triple(axis, it.let(axis::inWords), axis.id !in trial.axes) } }
    val right = answers.filter { (_, words, _) -> words == null }
    return answers.mapNotNull { (_, words, read) -> words?.let { Taste(it, read) } } +
        listOfNotNull(
            right.takeIf { it.isNotEmpty() }?.let { all ->
                Taste("Just right: " + all.joinToString(", ") { it.first.id.replace('_', ' ') }, readByChef = all.all { it.third })
            },
        )
}

/** Why a run does not fully count, null when it does. */
internal fun doubt(trial: Trial): String? {
    val verdict = when {
        trial.isIgnored -> "Doesn't count"
        trial.extra.trust < 1 -> "Counts less"
        else -> return null
    }
    val reason = trial.extra.trustReason.trim()
    return if (reason.isEmpty()) verdict else "$verdict: $reason"
}

// -------------------------------------------------------------------- what the runs have taught

/** What a curve says about an amount. */
internal enum class Verdict { UNKNOWN, HARDLY_MATTERS, RIGHT, MORE, LESS }

/**
 * Reads a curve. The limits were measured on hundreds of curves from simulated kitchens, where the truth is known: with them, "more",
 * "less" and "right as it is" are true about four times out of five.
 */
internal fun KnobInsight.verdict(today: Double): Verdict {
    val promised = mean.max() - scoreAt(today)
    val doubt = high.zip(low) { h, l -> h - l }.average() / 2
    return when {
        promised >= 0.2 -> if (peak > today) Verdict.MORE else Verdict.LESS
        mean.max() - mean.min() < 0.8 && doubt < 1 -> Verdict.HARDLY_MATTERS
        sweetTo - sweetFrom <= (x.last() - x.first()) / 2 -> Verdict.RIGHT
        else -> Verdict.UNKNOWN
    }
}

/** The amount with the highest predicted score. */
internal val KnobInsight.peak: Double get() = x[mean.indices.maxBy { mean[it] }]

/** The predicted score at [amount], read off the curve. */
internal fun KnobInsight.scoreAt(amount: Double): Double {
    val right = x.indexOfFirst { it >= amount }
    if (right <= 0) return if (right == 0) mean.first() else mean.last()
    val part = (amount - x[right - 1]) / (x[right] - x[right - 1])
    return mean[right - 1] + part * (mean[right] - mean[right - 1])
}

/** "More water would probably be better: about 470 g." [peak] is the amount to aim for. */
internal fun Verdict.inWords(amount: Amount, peak: String): String = when (this) {
    Verdict.UNKNOWN -> "No idea yet."
    Verdict.HARDLY_MATTERS -> "Hardly matters."
    Verdict.RIGHT -> "Seems right as it is."
    Verdict.MORE -> "${amount.more()} would probably be better: about ${glued(peak)}."
    Verdict.LESS -> "${amount.less()} would probably be better: about ${glued(peak)}."
}

private fun Amount.more(): String = when (kind) {
    AmountKind.INGREDIENT -> "More ${isolated(name)}".trim()
    AmountKind.TIME -> "Longer"
    AmountKind.TEMPERATURE -> "Hotter"
}

private fun Amount.less(): String = when (kind) {
    // Fewer eggs, but less salt.
    AmountKind.INGREDIENT -> ((if (unit.isBlank() && name.endsWith('s')) "Fewer " else "Less ") + isolated(name)).trim()
    AmountKind.TIME -> "Shorter"
    AmountKind.TEMPERATURE -> "Cooler"
}

/** Where the recipe stands, all runs taken together. [insight] is null while it is being worked out. */
internal fun outlook(insight: Insight?, runs: Int): String {
    if (runs == 0) return "After the first run you will see here what every amount does to the score."
    val now = insight?.now?.mean ?: return "I'm working out what your runs have taught me …"
    val better = insight.possible?.mean?.takeIf { it - now >= 0.3 }
    return "I expect your recipe to score about ${scoreText(now)} as it is" +
        (better?.let { ", and about ${scoreText(it)} with better amounts." } ?: ".")
}
