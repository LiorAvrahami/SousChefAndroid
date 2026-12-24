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

/** "Water", "Bake time", "Oven temperature"; a wait keeps its own words: "Let the dough rise". */
internal fun Amount.title(): String {
    val own = name.trim()
    val title = when {
        own.isEmpty() -> when (kind) {
            AmountKind.INGREDIENT -> "Amount in step ${stepIndex + 1}"
            AmountKind.TIME -> "Time in step ${stepIndex + 1}"
            AmountKind.TEMPERATURE -> "Temperature in step ${stepIndex + 1}"
        }
        ' ' in own || kind == AmountKind.INGREDIENT -> own
        kind == AmountKind.TIME -> "$own time"
        else -> "$own temperature"
    }
    return title.replaceFirstChar { it.uppercase() }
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

/** With fewer runs a curve only shows what I believed before. */
internal const val ENOUGH_RUNS = 2

/** Less than this between the worst and the best amount is no more than the mood of the day. */
private const val NOTICEABLE = 0.4

internal fun KnobInsight.verdict(today: Double, runs: Int): Verdict {
    if (runs < ENOUGH_RUNS || x.size < 2) return Verdict.UNKNOWN
    val doubt = high.zip(low) { h, l -> (h - l) / 2 }.average()
    val gain = mean.max() - scoreAt(today)
    return when {
        mean.max() - mean.min() < NOTICEABLE -> if (doubt < 1) Verdict.HARDLY_MATTERS else Verdict.UNKNOWN
        today < sweetFrom && gain > 0.1 -> Verdict.MORE
        today > sweetTo && gain > 0.1 -> Verdict.LESS
        sweetTo - sweetFrom > 0.6 * (x.last() - x.first()) -> Verdict.UNKNOWN
        else -> Verdict.RIGHT
    }
}

/** The predicted score at [amount], read off the curve. */
internal fun KnobInsight.scoreAt(amount: Double): Double {
    val right = x.indexOfFirst { it >= amount }
    if (right <= 0) return if (right == 0) mean.first() else mean.last()
    val part = (amount - x[right - 1]) / (x[right] - x[right - 1])
    return mean[right - 1] + part * (mean[right] - mean[right - 1])
}

/** "More water would probably be better: about 440 g to 480 g." */
internal fun Verdict.inWords(amount: Amount, sweetSpot: String): String = when (this) {
    Verdict.UNKNOWN -> "No idea yet."
    Verdict.HARDLY_MATTERS -> "Hardly matters."
    Verdict.RIGHT -> "Seems right as it is."
    Verdict.MORE -> "${amount.more()} would probably be better: $sweetSpot."
    Verdict.LESS -> "${amount.less()} would probably be better: $sweetSpot."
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

/** Is it worth going on? */
internal fun outlook(insight: Insight?, runs: Int): String {
    val now = insight?.now?.mean
    val possible = insight?.possible?.mean
    return when {
        runs < ENOUGH_RUNS -> "After a few runs you will see here what every amount does to the score."
        now == null || possible == null -> "I'm working out what your runs have taught me …"
        possible - now < 0.3 -> "I expect about ${scoreText(now)} now. These amounts have little more to give."
        else -> "I expect about ${scoreText(now)} now, and ${scoreText(possible)} once every amount is right."
    }
}
