package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.Belief
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Everything that is known about a dish, as a few hundred complete guesses of how it works ("worlds"), each with its
 * probability. Whatever the lab wants to know, it asks all of them: how good would this be, what would the cook say, which
 * amount is the best. Where the worlds agree, something is known; where they disagree, there is something to learn.
 *
 * Most worlds are stories ([StoryModel]), some are landscapes ([Terrain]); the runs decide how much each kind counts.
 */
internal class Worlds(notebook: Notebook, beliefs: List<Belief>) {
    private val runs = notebook.runs
    private val model = StoryModel(notebook.columns, notebook.scales, runs)
    private val stories: Array<DoubleArray>
    private val terrain = Terrain(runs, notebook.columns)
    private val landscapes: List<Terrain.Landscape>

    /** Landscapes say nothing about tastes; each one borrows a story for that. */
    private val lent: IntArray

    /** Probability of every world; they add up to 1. */
    val chances: DoubleArray

    /** How much the landscapes count, all together. */
    val chanceOfTerrain: Double

    val size: Int get() = chances.size

    /** Number of scales the cook can answer on. */
    val scales: Int get() = model.hidden

    init {
        val known = everythingTaughtBy(notebook)
        stories = known.stories
        val dice = Dice(notebook.fingerprint(runs.size))

        val forStories = ln(1 - TERRAIN_BEFOREHAND) + known.evidence
        val forTerrain = ln(TERRAIN_BEFOREHAND) + terrain.evidence
        chanceOfTerrain = 1 / (1 + exp((forStories - forTerrain).coerceIn(-50.0, 50.0)))
        landscapes = if (chanceOfTerrain > 0.01) terrain.landscapes(LANDSCAPES, dice) else emptyList()
        lent = IntArray(landscapes.size) { dice.below(stories.size) }

        val ofLandscapes = if (landscapes.isEmpty()) 0.0 else chanceOfTerrain
        val before = DoubleArray(stories.size + landscapes.size) {
            if (it < stories.size) (1 - ofLandscapes) / stories.size else ofLandscapes / landscapes.size
        }
        chances = believing(notebook, beliefs, before)
    }

    /**
     * The stories that are left after all runs. The first runs teach the most and are taken in one by one; after that,
     * bigger and bigger spoonfuls will do. What was worked out for the runs before the last ones is remembered, so a new run
     * only costs its own share. (Remembering never changes a result: every spoonful has its own dice.)
     */
    private fun everythingTaughtBy(notebook: Notebook): StorySampler.State {
        val marks = generateSequence(0) { it + 1 + it / 6 }.takeWhile { it < runs.size }.toList() + runs.size
        val prints = marks.map(notebook::fingerprint)
        val last = marks.indices.lastOrNull { remembered(prints[it]) != null }
        var state = last?.let { remembered(prints[it]) } ?: StorySampler(model, Dice(prints[0])).state().also { remember(prints[0], it) }
        val trust = DoubleArray(runs.size) { runs[it].weight }
        for (i in (last ?: 0) until marks.lastIndex) {
            state = StorySampler(model, state).apply { learn(marks[i] until marks[i + 1], trust, Dice(prints[i + 1])) }.state()
            remember(prints[i + 1], state)
        }
        return state
    }

    // ---------------------------------------------------------------- asking

    /** The score of every position in every world: `[world][position]`. */
    fun scores(positions: List<DoubleArray>): Array<DoubleArray> {
        val rows = positions.map(model::row)
        val prepared = landscapes.map { it.family }.distinct().associateWith { family ->
            val any = landscapes.first { it.family === family }
            positions.map(any.prepare)
        }
        return Array(stories.size + landscapes.size) { world ->
            val out = DoubleArray(positions.size)
            if (world < stories.size) {
                model.scoresAt(stories[world], rows, out)
            } else {
                val land = landscapes[world - stories.size]
                val ready = prepared.getValue(land.family)
                for (i in out.indices) out[i] = land.score(positions[i], ready[i])
            }
            out
        }
    }

    /** How the cook would find every position on scale [k], in every world: `[world][position]`. */
    fun tastes(k: Int, positions: List<DoubleArray>): Array<DoubleArray> {
        val rows = positions.map(model::row)
        return Array(size) { world ->
            val story = stories[if (world < stories.size) world else lent[world - stories.size]]
            DoubleArray(rows.size) { model.tasteOf(story, k, rows[it]) }
        }
    }

    /** The expected score of every position. */
    fun expected(positions: List<DoubleArray>): DoubleArray {
        val rows = positions.map(model::row)
        val sum = DoubleArray(positions.size)
        val out = DoubleArray(positions.size)
        var told = 0.0
        for (s in stories.indices) {
            val chance = chances[s]
            if (chance <= 0) continue
            told += chance
            model.scoresAt(stories[s], rows, out)
            for (i in sum.indices) sum[i] += chance * out[i]
        }
        if (told < 1 - 1e-9) for (i in sum.indices) sum[i] += (1 - told) * terrain.expected(positions[i])
        return sum
    }

    /**
     * What some randomly chosen stories would change about the recipe at [from], turning only the columns [free], to get every
     * taste right: `[story][index in free]`, in notches. At most [most] changes per story. Being off a little costs less than
     * turning everything, so small faults are left alone.
     */
    fun remedies(from: DoubleArray, free: IntArray, most: Int, count: Int, dice: Dice): List<DoubleArray> {
        if (free.isEmpty()) return emptyList()
        val row = model.row(from)
        return List(count) {
            val story = stories[dice.below(stories.size)]
            val weights = DoubleArray(model.tastes) { k -> model.weightOf(story, k) }
            val tastes = DoubleArray(model.tastes) { k -> model.tasteOf(story, k, row) }
            val slopes = Array(model.tastes) { k -> DoubleArray(free.size) { model.slopeOf(story, k, free[it], from) } }
            fun repair(columns: List<Int>): DoubleArray {
                val matrix = Array(columns.size) { i ->
                    DoubleArray(columns.size) { j ->
                        weights.indices.sumOf { weights[it] * slopes[it][columns[i]] * slopes[it][columns[j]] } + if (i == j) EFFORT else 0.0
                    }
                }
                val wish = DoubleArray(columns.size) { i -> -weights.indices.sumOf { weights[it] * slopes[it][columns[i]] * tastes[it] } }
                return Algebra.solve(Algebra.cholesky(matrix), wish)
            }
            val all = repair(free.indices.toList())
            if (free.size <= most) return@List all
            val best = all.indices.sortedByDescending { abs(all[it]) }.take(most)
            val few = repair(best)
            DoubleArray(free.size).also { out -> best.forEachIndexed { i, column -> out[column] = few[i] } }
        }
    }

    // ---------------------------------------------------------------- hunches

    /**
     * Hunches ("could use more lemon") make the worlds more likely in which they are true. They never rule anything out: even
     * a very sure cook can be wrong.
     */
    private fun believing(notebook: Notebook, beliefs: List<Belief>, before: DoubleArray): DoubleArray {
        val logs = DoubleArray(before.size)
        for (belief in beliefs) {
            val run = notebook.runs.firstOrNull { it.trial.id == belief.trialId }
            val sheet = run?.sheet ?: notebook.current ?: continue
            val column = notebook.columnOf(belief.knobId, sheet) ?: continue
            val at = run?.at ?: sheet.position(sheet.now)
            fun turned(notches: Double) = at.copyOf().also { it[column] += notches }
            val scores = scores(listOf(at, turned(1.0), turned(-1.0)))
            val right = 0.5 + 0.45 * belief.strength.coerceIn(0.0, 1.0)
            for (world in logs.indices) {
                val (here, more, less) = scores[world]
                fun better(a: Double, b: Double) = 1 / (1 + exp(-(a - b) / CLEARLY))
                val holds = when {
                    belief.direction > 0 -> better(more, here)
                    belief.direction < 0 -> better(less, here)
                    else -> better(here, more) * better(here, less) * 2
                }.coerceIn(0.0, 1.0)
                logs[world] += ln(right * holds + (1 - right) * (1 - holds))
            }
        }
        var force = 1.0
        while (true) {
            val after = Algebra.shares(DoubleArray(before.size) { ln(before[it] + 1e-300) + force * logs[it] })
            // Too few worlds would be left to tell anything.
            if (force < 0.05 || 1 / after.sumOf { it * it } >= 0.15 * before.size) return after
            force *= 0.7
        }
    }

    private companion object {
        const val TERRAIN_BEFOREHAND = 0.25
        const val LANDSCAPES = 128
        const val EFFORT = 0.15
        const val CLEARLY = 0.25

        /** About one megabyte each at most. */
        const val REMEMBERED = 12
        private val memory = object : LinkedHashMap<Long, StorySampler.State>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, StorySampler.State>?) = size > REMEMBERED
        }

        fun remembered(print: Long): StorySampler.State? = synchronized(memory) { memory[print] }
        fun remember(print: Long, state: StorySampler.State) = synchronized(memory) { memory[print] = state }
    }
}
