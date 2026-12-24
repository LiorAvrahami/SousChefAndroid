package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.RatingAxis
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What a *story* is: one complete explanation of a dish. It says for every taste (the scales the cook answers, and one more that
 * nobody asks about) how far it is off and what moves it, and what every fault costs:
 *
 *     taste_k(u) = a_k + Σ_j (w_kj · u_j + b_kj · u_j²)           0 = just right
 *     score(u)   = top − Σ_k cost_k(side) · loss(taste_k(u))      loss: quadratic near 0, linear far out
 *
 * This class knows how plausible a story is, before the first run ([draw], [KitchenSense]) and in the light of the runs
 * ([density]). A story itself is just its numbers in one array: a, w and b of every taste, then ln cost and side of every
 * taste, then top.
 */
internal class StoryModel(private val columns: List<Notebook.Column>, scales: List<RatingAxis>, runs: List<Notebook.Run>) {
    /** The scales, and the hidden taste as the last one. */
    val tastes = scales.size + 1
    val hidden = tastes - 1
    private val width = columns.size

    /** Numbers per taste. */
    val block = 1 + 2 * width
    private val costs = tastes * block
    private val sides = costs + tastes
    private val top = sides + tastes
    val size = top + 1

    /**
     * What a notch may do to a taste: with a chance of [up] or [down] it moves it by about [size], otherwise by practically nothing.
     * Some movers are much stronger than one would think: water in a dough, or the last minutes in the oven.
     */
    private class Effect(up: Double, down: Double, size: Double, spread: Double) {
        val chances = doubleArrayOf(up * (1 - STRONG), up * STRONG, down * (1 - STRONG), down * STRONG, 1 - up - down)
        val sizes = doubleArrayOf(size, STRONG_SIZE, -size, -STRONG_SIZE, 0.0)
        val spreads = doubleArrayOf(spread, STRONG_SPREAD, spread, STRONG_SPREAD, NO_EFFECT)
        val logs = DoubleArray(WAYS) { ln(maxOf(chances[it], NEVER)) - ln(spreads[it]) }

        fun draw(dice: Dice): Double {
            var chance = dice.uniform()
            val z = dice.normal()
            val way = chances.indices.firstOrNull { chance -= chances[it]; chance < 0 } ?: chances.lastIndex
            return sizes[way] + spreads[way] * z
        }
    }

    private val effects: List<List<Effect>> = List(tastes) { k -> if (k == hidden) hiddenEffects() else effectsOn(scales[k].id, k) }
    private val doneness = scales.indexOfFirst { it.id == "doneness" }

    private val rows = runs.map(Notebook.Run::at).map(::row)
    private val scores = runs.map { it.score }.toDoubleArray()
    private val said = runs.map { it.said }

    /** How much every run counts at the moment. The sampler lets new runs in gradually. */
    val shares = DoubleArray(runs.size)

    // Scratch space; a model belongs to one thread.
    private val taste = DoubleArray(tastes)
    private val loss = DoubleArray(tastes)
    private val root = DoubleArray(tastes)
    private val costHigh = DoubleArray(tastes)
    private val costLow = DoubleArray(tastes)
    private val far = DoubleArray(WAYS)
    private val logs = DoubleArray(WAYS)

    // ---------------------------------------------------------------- before the first run

    /**
     * An amount either drives a taste, one notch by a bit less than one step of the scale, or it practically does not. Only a few
     * amounts drive a taste. Heat cooks and may dry; otherwise names and Sous Chef have to tell ([Notebook.Column.effects]).
     */
    private fun effectsOn(scale: String, k: Int): List<Effect> {
        val somethingIsKnown = columns.any { c -> c.effects.any { it != 0.0 } }
        val ingredients = maxOf(1, columns.count { it.knobId != null && !it.isHeat })
        val named = columns.any { !it.isHeat && it.effects[k] != 0.0 }
        val any = min(0.5, (if (named) 0.5 else 1.3) / ingredients)
        return columns.map { column ->
            var up = any / 2
            var down = any / 2
            var size = DRIVER
            var spread = DRIVER_SPREAD
            when {
                column.knobId == null -> { up = OTHER_STEPS; down = OTHER_STEPS }
                scale == "doneness" -> if (column.isHeat) { up = 0.95; down = 0.01 } else { up = 0.015; down = 0.015 }
                scale == "moisture" && column.isHeat -> { up = 0.02; down = if (somethingIsKnown) 0.3 else 0.5; size = 0.45; spread = 0.25 }
                column.isHeat -> { up = 0.015; down = 0.015 }
            }
            val hint = column.effects[k]
            if (hint != 0.0) {
                // A hint names a real driver most of the time and seldom invents one.
                val before = if (column.isHeat) doubleArrayOf(down, 1 - up - down, up) else doubleArrayOf(0.2, 0.6, 0.2)
                val likely = if (hint < 0) doubleArrayOf(0.7, 0.035, 0.03) else doubleArrayOf(0.03, 0.035, 0.7)
                val total = before.indices.sumOf { before[it] * likely[it] }
                down = before[0] * likely[0] / total
                up = before[2] * likely[2] / total
                // "Strongly" (2) moves twice as far as "clearly" (1).
                if (size == DRIVER) size = (DRIVER * abs(hint)).coerceIn(0.4, 1.6)
            }
            Effect(up, down, size, spread)
        }
    }

    /** The taste nobody asks about is mostly an ingredient. */
    private fun hiddenEffects(): List<Effect> {
        val ingredients = maxOf(1, columns.count { it.knobId != null && !it.isHeat })
        return columns.map { column ->
            val chance = when {
                column.knobId == null -> OTHER_STEPS
                column.isHeat -> 0.025
                else -> min(0.5, 1.5 / ingredients) / 2
            }
            Effect(chance, chance, DRIVER, DRIVER_SPREAD)
        }
    }

    private fun sideSpread(k: Int) = if (k == doneness) 0.5 else 0.3

    /** A random story from before the first run. [offset]: how far off a recipe typically is, see [StorySampler]. */
    fun draw(dice: Dice, offset: Double): DoubleArray {
        val story = DoubleArray(size)
        for (k in 0 until tastes) {
            val at = k * block
            story[at] = offset * dice.normal()
            for (j in 0 until width) {
                story[at + 1 + j] = effects[k][j].draw(dice)
                story[at + 1 + width + j] = BEND * dice.normal()
            }
            story[costs + k] = LOG_COST + LOG_COST_SPREAD * dice.normal()
            story[sides + k] = sideSpread(k) * dice.normal()
        }
        story[top] = TOP + TOP_SPREAD * dice.normal()
        return story
    }

    // ---------------------------------------------------------------- in the light of the runs

    /** ln of how plausible [story] is (up to a constant), and in [slopes] how that changes with each of its numbers. */
    fun density(story: DoubleArray, offset: Double, slopes: DoubleArray): Double {
        slopes.fill(0.0)
        for (k in 0 until tastes) {
            costHigh[k] = exp(min(story[costs + k] + story[sides + k], MOST_COST))
            costLow[k] = exp(min(story[costs + k] - story[sides + k], MOST_COST))
        }
        var log = 0.0
        for (r in rows.indices) if (shares[r] > 0) log += ofRun(r, story, slopes)
        return log + beforehand(story, offset, slopes)
    }

    private fun ofRun(r: Int, story: DoubleArray, slopes: DoubleArray): Double {
        val row = rows[r]
        val share = shares[r]
        var score = story[top]
        for (k in 0 until tastes) {
            val t = tasteOf(story, k, row)
            taste[k] = t
            root[k] = sqrt(1 + t * t * PER_BEND)
            loss[k] = (root[k] - 1) * TWICE_BEND
            score -= (if (t >= 0) costHigh[k] else costLow[k]) * loss[k]
        }
        val miss = scores[r] - score
        var log = -0.5 * share * miss * miss / (NOISE * NOISE)
        val pull = share * miss / (NOISE * NOISE)
        slopes[top] += pull
        for (k in 0 until tastes) {
            val t = taste[k]
            val cost = if (t >= 0) costHigh[k] else costLow[k]
            var slope = -pull * cost * 2 * t / root[k]
            val answer = if (k == hidden) Double.NaN else said[r][k]
            if (!answer.isNaN()) {
                log += share * Answers.log(answer, t)
                slope += share * Answers.slope(answer, t)
            }
            slopes[costs + k] -= pull * cost * loss[k]
            slopes[sides + k] -= if (t >= 0) pull * cost * loss[k] else -pull * cost * loss[k]
            val at = k * block
            for (j in 0 until block) slopes[at + j] += slope * row[j]
        }
        return log
    }

    private fun beforehand(story: DoubleArray, offset: Double, slopes: DoubleArray): Double {
        var log = -tastes * ln(offset)
        fun normal(i: Int, mean: Double, spread: Double) {
            val z = (story[i] - mean) / spread
            log -= 0.5 * z * z
            slopes[i] -= z / spread
        }
        for (k in 0 until tastes) {
            val at = k * block
            normal(at, 0.0, offset)
            for (j in 0 until width) {
                val i = at + 1 + j
                val effect = effects[k][j]
                var most = Double.NEGATIVE_INFINITY
                for (way in 0 until WAYS) {
                    val z = (story[i] - effect.sizes[way]) / effect.spreads[way]
                    far[way] = z
                    logs[way] = effect.logs[way] - 0.5 * z * z
                    if (logs[way] > most) most = logs[way]
                }
                var total = 0.0
                var slope = 0.0
                for (way in 0 until WAYS) {
                    val share = exp(logs[way] - most)
                    total += share
                    slope += share * far[way] / effect.spreads[way]
                }
                log += most + ln(total)
                slopes[i] -= slope / total
                normal(i + width, 0.0, BEND)
            }
            normal(costs + k, LOG_COST, LOG_COST_SPREAD)
            normal(sides + k, 0.0, sideSpread(k))
        }
        normal(top, TOP, TOP_SPREAD)
        return log
    }

    /** ln P(answers of run [r] | story) and ln P(its score | story), each counted with the trust in the run. */
    fun answersOf(r: Int, story: DoubleArray, trust: Double): Double {
        var log = 0.0
        for (k in 0 until hidden) if (!said[r][k].isNaN()) log += trust * Answers.log(said[r][k], tasteOf(story, k, rows[r]))
        return log
    }

    fun scoreOf(r: Int, story: DoubleArray, trust: Double): Double {
        val miss = (scores[r] - scoreAt(story, rows[r])) / NOISE
        return trust * (-0.5 * miss * miss - LOG_NOISE)
    }

    // ---------------------------------------------------------------- asking a story

    /** The form in which a position goes into [tasteOf] and [scoreAt]: 1, u, u². */
    fun row(at: DoubleArray): DoubleArray = DoubleArray(block) { if (it == 0) 1.0 else if (it <= width) at[it - 1] else at[it - 1 - width] * at[it - 1 - width] }

    fun tasteOf(story: DoubleArray, k: Int, row: DoubleArray): Double {
        val at = k * block
        var sum = 0.0
        for (j in 0 until block) sum += story[at + j] * row[j]
        return sum
    }

    fun scoreAt(story: DoubleArray, row: DoubleArray): Double = DoubleArray(1).also { scoresAt(story, listOf(row), it) }[0]

    /** The score of [story] at every one of [rows]. */
    fun scoresAt(story: DoubleArray, rows: List<DoubleArray>, out: DoubleArray) {
        val high = DoubleArray(tastes) { exp(min(story[costs + it] + story[sides + it], MOST_COST)) }
        val low = DoubleArray(tastes) { exp(min(story[costs + it] - story[sides + it], MOST_COST)) }
        for (i in rows.indices) {
            var score = story[top]
            for (k in 0 until tastes) {
                val t = tasteOf(story, k, rows[i])
                score -= (if (t >= 0) high[k] else low[k]) * (sqrt(1 + t * t * PER_BEND) - 1) * TWICE_BEND
            }
            out[i] = score.coerceIn(0.0, 10.0)
        }
    }

    fun weightOf(story: DoubleArray, k: Int): Double = exp(story[costs + k])

    /** How taste [k] changes with column [j] around [at]. */
    fun slopeOf(story: DoubleArray, k: Int, j: Int, at: DoubleArray): Double =
        story[k * block + 1 + j] + 2 * story[k * block + 1 + width + j] * at[j]

    /** Nobody asks about the hidden taste, so it has no natural direction. Turns it around in [story], which says the same afterwards. */
    fun mirrorHidden(story: DoubleArray) {
        for (j in 0 until block) story[hidden * block + j] = -story[hidden * block + j]
        story[sides + hidden] = -story[sides + hidden]
    }

    companion object {
        /** Ratings of the same dish differ by about this much. */
        const val NOISE = 0.65
        private val LOG_NOISE = ln(NOISE) + 0.5 * ln(2 * Math.PI)

        private const val DRIVER = 0.8
        private const val DRIVER_SPREAD = 0.35
        private const val NO_EFFECT = 0.1

        /** Up, strongly up, down, strongly down, or nothing. */
        private const val WAYS = 5

        /** The part of the movers that are strong, and what they do. */
        private const val STRONG = 0.12
        private const val STRONG_SIZE = 2.2
        private const val STRONG_SPREAD = 0.9
        private const val BEND = 0.07

        /** Chance that other steps move a taste up (and down). */
        private const val OTHER_STEPS = 0.15
        private const val NEVER = 1e-4

        private val LOG_COST = ln(0.8)
        private const val LOG_COST_SPREAD = 0.4
        private const val MOST_COST = 4.0
        private const val TOP = 9.3
        private const val TOP_SPREAD = 0.5

        /** From here on a fault costs in proportion rather than squared. */
        private const val LOSS_BENDS_AT = 1.8
        private const val PER_BEND = 1 / (LOSS_BENDS_AT * LOSS_BENDS_AT)
        private const val TWICE_BEND = 2 * LOSS_BENDS_AT * LOSS_BENDS_AT
    }
}
