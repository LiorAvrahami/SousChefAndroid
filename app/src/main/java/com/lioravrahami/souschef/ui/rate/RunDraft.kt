package com.lioravrahami.souschef.ui.rate

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.AmountNames
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.SameOven
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.AmountView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/** What the cook says about one run: everything that can be changed on the form. */
@Serializable
data class RunDraft(
    /** 0..10 in halves; null until the cook has decided. */
    val score: Double? = null,
    /** Taste scale id -> -2..2, only the answered ones: no answer is something else than "just right". */
    val axes: Map<String, Double> = emptyMap(),
    val comment: String = "",
    /** What was really used, for a single batch like [Trial.values] ... */
    val values: List<Double> = emptyList(),
    /** ... of this version of the recipe. */
    val versionId: String = "",
    val cookedAt: Long = 0,
    /** Whether experiments may learn from the run. */
    val counts: Boolean = true,
) {
    /** A tap on the low (-1) or high (1) side of a taste scale: a bit, a lot, no answer. In the middle (0): just right, no answer. */
    fun tasted(axisId: String, side: Int): RunDraft {
        val now = axes[axisId]?.roundToInt()
        val next = when {
            side != 0 && now == side -> 2 * side
            now == 2 * side -> null
            else -> side
        }
        return copy(axes = if (next == null) axes - axisId else axes + (axisId to next.toDouble()))
    }

    companion object {
        fun of(trial: Trial) =
            RunDraft(trial.overallScore, trial.axes, trial.notes, trial.values, trial.versionId, trial.cookedAt, counts = trial.extra.trust > 0)
    }
}

internal val Trial.cookedAt: Long get() = finishedAt ?: createdAt

/** The scores of other runs that stand right on the scale, so that an 8 means the same next month. */
data class ScoreMarks(val best: ScoreMark? = null, val last: ScoreMark? = null)

data class ScoreMark(val label: String, val score: Double)

/** The marks for rating the run [trialId], cooked at [cookedAt]. Runs that do not count are no measure either. */
internal fun RecipeDetails.scoreMarks(trialId: String?, cookedAt: Long, lastLabel: String = "last time"): ScoreMarks {
    val others = doneTrials.filter { it.id != trialId && it.extra.trust > 0 }
    val last = others.lastOrNull { it.cookedAt <= cookedAt }?.overallScore
    val best = others.mapNotNull { it.overallScore }.maxOrNull()?.takeIf { others.size > 1 || last == null }
    return ScoreMarks(best?.let { ScoreMark("best so far", it) }, last?.let { ScoreMark(lastLabel, it) })
}

/** What a score means, always in the same words. */
internal fun scoreWord(score: Double): String = when {
    score >= 10 -> "Perfect!"
    score >= 9 -> "Excellent"
    score >= 8 -> "Very good"
    score >= 7 -> "Good"
    score >= 5.5 -> "Okay"
    score >= 4 -> "So-so"
    score >= 2 -> "Not good"
    else -> "Inedible"
}

/** "Too dry" with a [strength] of 1 or 2: "A bit too dry", "Way too dry". Sous Chef writes new scales in the cook's language. */
internal fun tasteWords(label: String, strength: Int): String {
    if (strength == 0) return label
    if (label.any { it in '\u0590'..'\u05FF' }) return (if (strength == 1) "קצת " else "ממש ") + label
    val word = if (strength == 1) "A bit" else if (label.startsWith("too ", ignoreCase = true)) "Way" else "Very"
    val isAcronym = label.length > 1 && label[1].isUpperCase()
    return word + " " + if (isAcronym) label else label.replaceFirstChar { it.lowercase() }
}

/** One amount of a run, ready to be shown and corrected. */
data class AmountRow(
    val index: Int,
    val name: String,
    /** "440 g" */
    val text: String,
    /** "1¾ cups + 1 tbsp" */
    val detail: String? = null,
    /** "414 g" when that is what it was meant to be, else null. */
    val insteadOf: String? = null,
    /** "4 min" when a wait was stopped that long after its alarm, else null. */
    val stoppedLate: String? = null,
    /** The kitchen timer has noticed the difference. */
    val timed: Boolean = false,
    val canBeLess: Boolean = true,
) {
    /** What is special about the amount, right below it. */
    val remark: String? get() = insteadOf?.let { "instead of $it" } ?: stoppedLate?.let { "stopped $it after the alarm" }

    /** The same in one line: "Microwave: 17 min instead of 15 min". */
    val summary: String get() = "${name.isolated()}: " + listOfNotNull(text.takeIf { stoppedLate == null }, remark).joinToString(" ")
}

/** A name inside of a sentence. Without the invisible marks a number after a Hebrew name would jump to its other side. */
internal fun String.isolated() = if (any { it in '\u0590'..'\u08FF' }) "\u2068$this\u2069" else this

/** The same for all Hebrew names in an English sentence that is written already: "You changed קמח: 500 g → 520 g". */
internal fun String.withNamesIsolated(): String {
    val first = firstOrNull(Char::isLetter)
    return if (first == null || first in '\u0590'..'\u08FF') this else replace(HEBREW_NAME) { it.value.isolated() }
}

private val HEBREW_NAME = Regex("""[\u0590-\u08FF](?:[\u0590-\u08FF'"״׳\- ]*[\u0590-\u08FF])?""")

/**
 * The amounts of a run the way the cook met them: for the whole batch, in steps that can be measured. Values going in and out
 * are for a single batch, like [Trial.values].
 */
data class RunAmounts(
    private val steps: List<Step>,
    /** What the run is compared with: its plan, or the recipe as it is today. */
    private val reference: List<Double>,
    /** The amounts before the cook touched them. */
    private val opened: List<Double>,
    private val scale: Double,
    private val formatter: AmountFormatter,
    /** Seconds the cook came after an alarm, by amount index. */
    private val overrun: Map<Int, Int> = emptyMap(),
    /** Amounts that a kitchen timer has measured. */
    private val timed: Set<Int> = emptySet(),
) {
    private val amounts = RecipeText.amounts(steps)
    private val leaders = SameOven.leaders(amounts)
    private val names = AmountNames(steps, amounts)

    /** An oven that stands in two places of the text has one line, unless this run had two temperatures. */
    fun rows(values: List<Double>): List<AmountRow> = amounts.filter { places(it.index, values).first() == it.index }.map { amount ->
        val i = amount.index
        val value = values[i]
        val view = view(amount, value)
        val differs = !same(value, reference[i])
        val late = overrun[i]?.takeIf { !differs }
        val estimated = if (view.counted) view.gramsEstimated else view.cupsEstimated
        // Two amounts can be too close for measuring cups. Then the plain numbers have to tell the difference.
        val tooClose = differs && view.primary == view(amount, reference[i]).primary
        fun text(value: Double) = if (tooClose) AmountFormatter.valueText(value * factor(amount), amount.unit) else view(amount, value).primary
        AmountRow(
            index = i,
            name = amount.name.ifBlank { amount.kind.nameless }.replaceFirstChar { it.uppercase() } + names.step(amount),
            text = text(value),
            detail = view.secondary?.let { if (estimated) "≈ $it" else it },
            insteadOf = if (differs) text(reference[i]) else null,
            stoppedLate = late?.let { AmountFormatter.duration(it / 60 * 60) },
            timed = late != null || differs && i in timed && same(value, opened[i]),
            canBeLess = measurable(amount, value, up = false) != null,
        )
    }

    /** The amounts that are one with that at [index] in a run with these [values], first of all where the recipe names them first. */
    fun places(index: Int, values: List<Double>): List<Int> =
        amounts.indices.filter { leaders[it] == leaders[index] && same(values[it], values[index]) }

    /**
     * The next amount above or below [value], one that a cook can measure and that looks different from this one. The amounts
     * that were there before may lie between two steps and are never jumped over. Null when it cannot get any less.
     */
    fun step(index: Int, value: Double, up: Boolean): Double? {
        val amount = amounts.getOrNull(index) ?: return null
        fun text(value: Double) = view(amount, value).primary
        val landmarks = listOf(reference[index], opened[index]).filter { !same(it, value) && it > value == up }.sortedBy { abs(it - value) }
        return generateSequence(measurable(amount, value, up)) { measurable(amount, it, up) }
            .take(LOOKALIKES)
            .map { next -> landmarks.firstOrNull { next > it == up || text(it) == text(next) } ?: next }
            .firstOrNull { text(it) != text(value) }
    }

    /** The next round amount for the whole batch, as the value of a single one. */
    private fun measurable(amount: Amount, value: Double, up: Boolean): Double? {
        val factor = factor(amount)
        val now = value * factor
        // Right below a round amount (100 g, half a cup) the steps are finer than right above it.
        val size = Knobs.resolution(if (up) now else now * 0.999, amount.unit, amount.kind)
        val target = if (up) now + size * MORE_THAN_HALF else now - size * MORE_THAN_HALF
        if (target <= 0 && amount.kind != AmountKind.TEMPERATURE) return null
        return (Knobs.snap(target, amount.unit, amount.kind) / factor).takeIf { it != value && it > value == up }
    }

    private fun view(amount: Amount, value: Double): AmountView = formatter.view(value * factor(amount), amount.unit, amount.name)

    /** Times and temperatures are the same for any batch. */
    private fun factor(amount: Amount) = if (amount.kind == AmountKind.INGREDIENT) scale else 1.0

    private val AmountKind.nameless: String
        get() = when (this) {
            AmountKind.INGREDIENT -> "Amount"
            AmountKind.TIME -> "Time"
            AmountKind.TEMPERATURE -> "Temperature"
        }

    companion object {
        /** Added to an amount and rounded, this leads to the next step, whether or not the amount was a round one. */
        private const val MORE_THAN_HALF = 0.51

        /** So many steps may look the same at most, because cups and spoons only come close to an amount. */
        private const val LOOKALIKES = 8

        /** Whether two values are the same amount. Numbers written into a recipe are rounded to three decimals. */
        fun same(a: Double, b: Double): Boolean = abs(a - b) <= 1e-3 * max(1.0, abs(a))

        fun same(a: List<Double>, b: List<Double>): Boolean = a.size == b.size && a.indices.all { same(a[it], b[it]) }

        /** The amounts of a run that are not the ones written in the [steps]; empty when they do not belong together any more. */
        fun differences(steps: List<Step>, values: List<Double>, scale: Double, formatter: AmountFormatter): List<AmountRow> {
            val usual = RecipeText.values(steps)
            if (usual.size != values.size) return emptyList()
            return RunAmounts(steps, reference = usual, opened = usual, scale, formatter).rows(values).filter { it.insteadOf != null }
        }
    }
}
