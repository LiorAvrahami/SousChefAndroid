package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Estimate
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.capitalized
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The experiment planner: global optimization where every evaluation is a real meal, treated as infinitely expensive, while
 * computation is cheap. It translates a recipe and its runs into numbers ([Notebook]), works out everything they could
 * mean ([Worlds]), looks for the most valuable experiment ([Planner]), and puts the result into words and measurable amounts.
 *
 * Pure and deterministic: the same details and boldness always give the same answer. The first call for a new state of a recipe
 * may take a few seconds, so run it on a background dispatcher; after that the hard part is remembered.
 */
class Lab(private val pantry: Pantry = Pantry(), val formatter: AmountFormatter = AmountFormatter(pantry)) {

    /**
     * The next experiment. BASELINE (the recipe as it is) while the current version has no rated run; a version nobody has
     * cooked yet comes first, as it was written; NOTHING_TO_TRY when every knob is fixed; else the cooking that promises the
     * most improvement of the recipe in the long run while still being good to eat. Respects fixed knobs, ranges, archived
     * versions and food safety (`Safety`). `why` is filled with a plain sentence; `basis` with [basis].
     */
    fun plan(details: RecipeDetails, boldness: Boldness = Boldness.BALANCED): ExperimentPlan {
        val current = checkNotNull(details.current) { "a recipe without steps cannot be cooked" }
        val basis = basis(details, boldness)
        fun asWritten(version: RecipeVersion, kind: PlanKind, why: String) =
            ExperimentPlan(version.id, RecipeText.values(version.steps), why, kind, basis = basis)

        val batches = Batches(details)
        // A dinner that was forgotten in the oven is nothing to compare with.
        fun isTried(version: RecipeVersion) = details.doneTrials.any { it.versionId == version.id && it.extra.trust > 0 && batches.isUsual(it) }
        if (!isTried(current)) {
            val why = if (details.doneTrials.none { it.extra.trust > 0 }) "First cook it as it is, so that there is something to compare with."
            else "The steps have changed, so cook it once as it is. Then there is something to compare with."
            return asWritten(current, PlanKind.BASELINE, why)
        }
        details.activeVersions.firstOrNull { it.steps.isNotEmpty() && !isTried(it) }?.let { new ->
            return asWritten(new, PlanKind.EXPERIMENT, "“${new.name}” has not been cooked yet. Try it as it is, and see how it compares.")
        }

        val known = knowledge(details)
        val planner = Planner(known.notebook, known.worlds, Dice(basis.hashCode().toLong()), Planner.Manners.of(boldness))
        val next = planner.next() ?: return asWritten(current, PlanKind.NOTHING_TO_TRY, "Every amount of this recipe is fixed.")
        return ExperimentPlan(
            versionId = next.idea.sheet.version.id,
            values = next.idea.values,
            why = reason(known, next.idea),
            expected = next.expected,
            spread = next.spread,
            basis = basis,
        )
    }

    /** What has been learned so far, for display. Works with zero runs (then only the priors speak). */
    fun insight(details: RecipeDetails): Insight {
        val known = knowledge(details)
        val sheet = known.notebook.current?.takeIf { it.amounts.isNotEmpty() } ?: return Insight(known.notebook.runs.size, null, null)
        val worlds = known.worlds
        val planner = Planner(known.notebook, worlds, Dice(SEED), Planner.Manners.of(Boldness.BALANCED))
        val board = planner.boards.first { it.sheet === sheet }
        val (now, possible) = worlds.scores(listOf(board.usual.at, planner.best.at)).let { scores -> List(2) { i -> estimate(worlds, scores, i) } }

        val curves = board.turnable.map { amount ->
            val dial = sheet.dials[amount]
            val shown = List(minOf(CURVE_POINTS, dial.values.size)) { it * dial.values.lastIndex / maxOf(1, minOf(CURVE_POINTS, dial.values.size) - 1) }.distinct()
            val scores = worlds.scores(shown.map { board.usual.with(amount, it, board).at })
            val x = shown.map { dial.values[it] }
            fun share(position: Int, part: Double) = quantile(worlds.chances, DoubleArray(worlds.size) { scores[it][position] }, part)
            val favourite = DoubleArray(worlds.size) { w -> x[scores[w].indices.maxBy { scores[w][it] }] }
            // How much the score depends on this amount, on average over all worlds.
            val swing = scores.indices.sumOf { w -> worlds.chances[w] * deviation(scores[w]) }
            swing to KnobInsight(
                knobId = dial.knobId, importance = 0.0, x = x,
                mean = shown.indices.map { i -> scores.indices.sumOf { worlds.chances[it] * scores[it][i] } },
                low = shown.indices.map { share(it, 0.1) }, high = shown.indices.map { share(it, 0.9) },
                sweetFrom = quantile(worlds.chances, favourite, 0.1), sweetTo = quantile(worlds.chances, favourite, 0.9),
            )
        }
        val most = maxOf(curves.maxOfOrNull { it.first } ?: 0.0, LITTLE_SWING)
        return Insight(known.notebook.runs.size, now, possible, curves.map { (swing, curve) -> curve.copy(importance = swing / most) })
    }

    /** A run that should become the recipe, and the amounts the recipe gets from it. They are not always all of its own, see [CarryOver]. */
    class Winner(val run: Trial, val values: List<Double>) {
        val id: String get() = run.id
    }

    /**
     * The run that should become the recipe. It is carried over amount by amount, because what was decided about an amount and what is
     * safe to eat stand against every rating; and what is left of it has to be believed better than today's recipe, with the
     * noise of ratings taken into account. Never a run that was known already when the cook had the last word, and never what the cook
     * has taken back: that only returns by hand. Null = keep the recipe.
     */
    fun winner(details: RecipeDetails): Winner? {
        val current = details.current ?: return null
        val now = RecipeText.values(current.steps)
        val decidedAt = lastWordOfTheCook(details)
        val takenBack = details.labNotes.filter { it.undone }.mapNotNull { it.change as? LabChange.RecipeImproved }
        // Numbers in a text are rounded a little.
        fun same(a: List<Double>, b: List<Double>) = a.size == b.size && a.indices.all { abs(a[it] - b[it]) <= 1e-3 * maxOf(1.0, abs(b[it])) }

        val carryOver = CarryOver(details, pantry)
        val candidates = details.doneTrials
            .filter { it.extra.trust >= 0.5 && (it.finishedAt ?: it.createdAt) > decidedAt }
            .mapNotNull { run -> carryOver.from(run)?.let { Winner(run, it) } }
            .filterNot { it.run.versionId == current.id && same(it.values, now) }
            .filter { new ->
                takenBack.filter { it.versionId == new.run.versionId }.none {
                    // Unless the cook has thought better of it: then today's recipe has it already.
                    if (it.versionId == current.id) it.isIn(new.values) && !it.isIn(now) else it.previousVersionId != null || it.isIn(new.values)
                }
            }
        if (candidates.isEmpty()) return null
        val known = knowledge(details)
        // A run that teaches nothing about the recipe cannot improve it either.
        val eligible = candidates.filter { new -> known.notebook.runs.any { it.trial.id == new.id } }
        val sheets = known.notebook.sheets.associateBy { it.version.id }
        fun position(versionId: String, values: List<Double>) = sheets.getValue(versionId).position(values)
        val scores = known.worlds.scores(listOf(position(current.id, now)) + eligible.map { position(it.run.versionId, it.values) })
        val chances = known.worlds.chances
        fun gain(i: Int) = scores.indices.sumOf { chances[it] * (scores[it][i + 1] - scores[it][0]) }
        fun surely(i: Int) = scores.indices.sumOf { if (scores[it][i + 1] > scores[it][0]) chances[it] else 0.0 }
        return eligible.indices.filter { gain(it) >= WORTH_CHANGING && surely(it) >= SURE_ENOUGH }.maxByOrNull(::gain)?.let { eligible[it] }
    }

    /** When the cook last decided by hand what the recipe is: wrote it anew, wrote or chose its amounts, or took an improvement back. */
    private fun lastWordOfTheCook(details: RecipeDetails): Long {
        val rewritten = details.current?.takeIf { it.id in details.brain.rewritten.values }?.createdAt
        val decided = details.labNotes.mapNotNull { note ->
            val change = note.change as? LabChange.RecipeImproved
            when {
                change == null -> null
                note.undone -> maxOf(note.createdAt, change.takenBackAt ?: note.createdAt)
                else -> note.createdAt.takeIf { note.by == DecidedBy.COOK }
            }
        }
        return (decided + listOfNotNull(rewritten)).maxOrNull() ?: Long.MIN_VALUE
    }

    /**
     * Fingerprint of everything a plan depends on: steps, numbers, knobs, links, beliefs, axes, rated runs
     * and [boldness]. Two states with the same basis get the same plan.
     */
    fun basis(details: RecipeDetails, boldness: Boldness): String = fingerprint(state(details) + boldness)

    // ---------------------------------------------------------------- knowledge

    private class Knowledge(val notebook: Notebook, val worlds: Worlds)

    /** Working out what the runs mean is the slow part, and several questions about the same state come in a row. */
    private fun knowledge(details: RecipeDetails): Knowledge {
        val state = state(details)
        synchronized(recent) {
            return recent.getOrPut(state) {
                val notebook = Notebook(details, pantry)
                Knowledge(notebook, Worlds(notebook, details.brain.beliefs))
            }
        }
    }

    private fun state(details: RecipeDetails): String = listOf(
        LAB_VERSION, details.recipe.id, details.recipe.currentVersionId, details.recipe.customAxes,
        details.versions.map { listOf(it.id, it.steps, it.original, it.archived) },
        details.brain.knobs.map { listOf(it.id, it.unit, it.tuning, it.min, it.max, it.decidedBy) }, details.brain.links, details.brain.beliefs,
        details.doneTrials.map { listOf(it.id, it.versionId, it.values, it.scale, it.overallScore, it.axes, it.extra.readAxes, it.extra.trust) },
    ).toString()

    /** Two independent 32-bit hashes; `String.hashCode` is the same on every device. */
    private fun fingerprint(text: String): String = Integer.toHexString(text.hashCode()) + Integer.toHexString(text.reversed().hashCode())

    // ---------------------------------------------------------------- words

    /** A taste that is off, and the [remedies] among the changes: those that would help even alone. */
    private class Complaint(val label: String, val size: Double, val better: Double, val remedies: List<Changes.Change>)

    /** Why this experiment: what is done against which complaint, and what is only tried out. */
    private fun reason(known: Knowledge, idea: Planner.Idea): String {
        val sheet = idea.sheet
        val worlds = known.worlds
        val changes = Changes(formatter).between(sheet.version.steps, null, idea.values)
        if (changes.isEmpty()) return "“${sheet.version.name}” as it is, to see how it compares."
        val before = known.notebook.current?.let { it.position(it.now) } ?: sheet.position(sheet.now)
        val usual = sheet.position(sheet.now)
        val alone = changes.map { change -> usual.copyOf().also { at -> sheet.columnOf(change.amount)?.let { at[it] = idea.at[it] } } }

        val complaints = known.notebook.scales.indices.map { k ->
            val tastes = worlds.tastes(k, listOf(before, idea.at, usual) + alone)
            val average = tastes[0].indices.map { i -> tastes.indices.sumOf { worlds.chances[it] * tastes[it][i] } }
            val scale = known.notebook.scales[k]
            Complaint(
                label = (if (average[0] < 0) scale.lowLabel else scale.highLabel).lowercase(),
                // Without an answer on that side it is only a suspicion, and the cook would wonder who said so.
                size = if (known.notebook.runs.any { it.said[k] * average[0] > 0 }) abs(average[0]) else 0.0,
                better = abs(average[0]) - abs(average[1]),
                remedies = changes.filterIndexed { i, _ -> abs(average[2]) - abs(average[3 + i]) >= 0.1 },
            )
        }.filter { it.size >= 0.45 && it.better >= 0.2 }.sortedByDescending { it.better }

        val others = changes.toMutableList()
        val sentences = complaints.mapNotNull { complaint ->
            val remedies = complaint.remedies.filter { it in others }.ifEmpty { return@mapNotNull null }
            others -= remedies.toSet()
            "Against “${complaint.label}”: ${inWords(remedies)}."
        }
        val scores = worlds.expected(listOf(before, idea.at))
        known.notebook.runsLike(idea.at).lastOrNull()?.let { last ->
            return "Once more ${inWords(changes)}. That got ${AmountFormatter.number(last.score)} points, and one good dinner can be luck."
        }
        return when {
            sentences.isEmpty() && scores[1] - scores[0] >= 0.3 -> "${inWords(changes).capitalized()}: that could make it better."
            sentences.isEmpty() -> "To find out what happens with ${inWords(changes)}."
            others.isEmpty() -> sentences.joinToString(" ")
            else -> sentences.joinToString(" ") + " Also ${inWords(others)}, just to see what ${if (others.size == 1) "that does" else "they do"}."
        }
    }

    private fun inWords(changes: List<Changes.Change>): String {
        val phrases = changes.sortedByDescending { abs(it.relative) }.take(MOST_NAMED).map { change ->
            val more = change.to > change.from
            when (change.amount.kind) {
                AmountKind.INGREDIENT -> (if (more) "more " else "less ") + change.name
                AmountKind.TIME -> (if (more) "a longer " else "a shorter ") + change.name
                AmountKind.TEMPERATURE -> (if (more) "a higher " else "a lower ") + change.name
            }
        }
        val rest = changes.size - phrases.size
        return when {
            rest > 0 -> phrases.joinToString(", ") + if (rest == 1) " and one more change" else " and $rest more changes"
            phrases.size > 1 -> phrases.dropLast(1).joinToString(", ") + " and " + phrases.last()
            else -> phrases.joinToString()
        }
    }

    // ---------------------------------------------------------------- numbers

    private fun estimate(worlds: Worlds, scores: Array<DoubleArray>, position: Int): Estimate {
        val mean = scores.indices.sumOf { worlds.chances[it] * scores[it][position] }
        val square = scores.indices.sumOf { worlds.chances[it] * (scores[it][position] - mean).let { d -> d * d } }
        return Estimate(mean, sqrt(square))
    }

    private fun deviation(x: DoubleArray): Double {
        val mean = x.average()
        return sqrt(x.sumOf { (it - mean) * (it - mean) } / x.size)
    }

    /** The value below which [part] of the probability lies. */
    private fun quantile(chances: DoubleArray, x: DoubleArray, part: Double): Double {
        val order = x.indices.sortedBy { x[it] }
        var sum = 0.0
        for (i in order) {
            sum += chances[i]
            if (sum >= part) return x[i]
        }
        return x[order.last()]
    }

    private companion object {
        /** Goes up when the planner changes, so that prepared plans are made again. */
        const val LAB_VERSION = 4
        const val SEED = 20261224L
        const val CURVE_POINTS = 25

        /** A swing smaller than this (in points) means that an amount hardly matters, even if no other matters more. */
        const val LITTLE_SWING = 0.3
        const val MOST_NAMED = 3

        /** By how many points a run has to be better, and how sure that has to be, before it becomes the recipe. */
        const val WORTH_CHANGING = 0.15
        const val SURE_ENOUGH = 0.65

        private const val REMEMBERED = 3
        private val recent = object : LinkedHashMap<String, Knowledge>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Knowledge>?) = size > REMEMBERED
        }
    }
}
