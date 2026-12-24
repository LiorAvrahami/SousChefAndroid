package com.lioravrahami.souschef.core.optimizer

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * Keeps a few hundred stories ([StoryModel]) that together say what is known: the more plausible an explanation is in the
 * light of all runs, the more stories tell it.
 *
 * New runs first decide which stories survive, and then the survivors spread out again over everything that is still
 * possible (sequential Monte Carlo with Hamiltonian moves). Runs that surprise are let in little by little, or only a
 * handful of stories would be left.
 */
internal class StorySampler private constructor(private val model: StoryModel, private var dice: Dice, from: State?) {
    /** Everything that is needed to go on later. Never changed once it is made. */
    class State(val stories: Array<DoubleArray>, val offsets: DoubleArray, val evidence: Double, val stride: Double)

    /** Before the first run. */
    constructor(model: StoryModel, dice: Dice) : this(model, dice, null)

    /** Goes on where another sampler stopped. */
    constructor(model: StoryModel, from: State) : this(model, Dice(0), from)

    private val count = STORIES

    /** Whether the recipe is nearly right already ([NEAR]) or not ([FAR]), by story: how far off its tastes may be. */
    private var offsets = from?.offsets?.copyOf() ?: DoubleArray(count) { if (dice.uniform() < CHANCE_OF_NEAR) NEAR else FAR }

    private var stories: Array<DoubleArray> = from?.stories?.map { it.copyOf() }?.toTypedArray() ?: Array(count) { model.draw(dice, offsets[it]) }

    /** ln of how well the stories foretold the scores of all runs so far, once the answers on the scales were known. */
    private var evidence = from?.evidence ?: 0.0

    private var stride = from?.stride ?: 0.25

    fun state() = State(stories.map { it.copyOf() }.toTypedArray(), offsets.copyOf(), evidence, stride)

    private val slopes = Array(count) { DoubleArray(model.size) }
    private val pulls = Array(count) { DoubleArray(model.size) }
    private val logs = DoubleArray(count)

    /** Takes in the runs [runs], each with the trust in it. All runs before them must be known already. */
    fun learn(runs: IntRange, trust: DoubleArray, dice: Dice) {
        this.dice = dice
        for (r in 0 until runs.first) model.shares[r] = trust[r]
        var fit = DoubleArray(count)
        for (r in runs) {
            val withAnswers = DoubleArray(count) { fit[it] + model.answersOf(r, stories[it], trust[r]) }
            val withScore = DoubleArray(count) { withAnswers[it] + model.scoreOf(r, stories[it], trust[r]) }
            evidence += Algebra.logMean(withScore) - Algebra.logMean(withAnswers)
            fit = withScore
        }
        var share = 0.0
        while (share < 1) {
            val step = largestStep(fit, 1 - share)
            survive(Algebra.shares(DoubleArray(count) { step * fit[it] }))
            share = if (share + step > 1 - 1e-9) 1.0 else share + step
            for (r in runs) model.shares[r] = share * trust[r]
            spreadOut(if (share < 1) 1 else LAST_PATHS)
            if (share < 1) {
                fit = DoubleArray(count) { m -> runs.sumOf { model.answersOf(it, stories[m], trust[it]) + model.scoreOf(it, stories[m], trust[it]) } }
            }
        }
    }

    /** How much of the new runs can be let in at once so that at least half of the stories still count. */
    private fun largestStep(fit: DoubleArray, most: Double): Double {
        fun enoughLeft(step: Double): Boolean {
            val shares = Algebra.shares(DoubleArray(count) { step * fit[it] })
            return 1 / shares.sumOf { it * it } >= 0.5 * count
        }
        if (enoughLeft(most)) return most
        var low = 0.0
        var high = most
        repeat(20) {
            val middle = (low + high) / 2
            if (enoughLeft(middle)) low = middle else high = middle
        }
        return min(maxOf(low, 0.02), most)
    }

    private fun survive(shares: DoubleArray) {
        val chosen = pick(shares, count, dice)
        stories = Array(count) { stories[chosen[it]].copyOf() }
        offsets = DoubleArray(count) { offsets[chosen[it]] }
    }

    // ---------------------------------------------------------------- moving

    private fun spreadOut(paths: Int) {
        faceTheSameWay()
        val shape = Shape()
        for (m in 0 until count) look(m, shape)
        val at = DoubleArray(model.size)
        val slope = DoubleArray(model.size)
        val pull = DoubleArray(model.size)
        val step = DoubleArray(model.size)
        val push = DoubleArray(model.size)
        repeat(paths) {
            var accepted = 0.0
            for (m in 0 until count) {
                val length = stride * (0.7 + 0.6 * dice.uniform())
                var energy = 0.0
                stories[m].copyInto(at)
                for (i in push.indices) {
                    val start = dice.normal()
                    energy += 0.5 * start * start
                    push[i] = start + 0.5 * length * pulls[m][i]
                }
                var log = 0.0
                for (l in 1..STEPS) {
                    shape.stretch(push, step)
                    for (i in at.indices) at[i] = (at[i] + length * step[i]).coerceIn(-30.0, 30.0)
                    log = model.density(at, offsets[m], slope)
                    shape.squeeze(slope, pull)
                    val part = if (l < STEPS) length else 0.5 * length
                    for (i in push.indices) push[i] += part * pull[i]
                }
                for (p in push) energy -= 0.5 * p * p
                val gain = log - logs[m] + energy
                if (gain.isNaN()) continue
                accepted += exp(min(gain, 0.0))
                if (ln(dice.uniform()) < gain) {
                    at.copyInto(stories[m])
                    pull.copyInto(pulls[m])
                    logs[m] = log
                }
                reconsiderOffset(m, shape)
            }
            stride = (stride * exp(0.4 * (accepted / count - GOOD_ACCEPTANCE))).coerceIn(0.03, 0.7)
        }
    }

    private fun look(m: Int, shape: Shape) {
        logs[m] = model.density(stories[m], offsets[m], slopes[m])
        shape.squeeze(slopes[m], pulls[m])
    }

    /** Is the recipe of this story nearly right already? */
    private fun reconsiderOffset(m: Int, shape: Shape) {
        val square = (0 until model.tastes).sumOf { k -> stories[m][k * model.block].let { it * it } }
        fun log(offset: Double, chance: Double) = ln(chance) - model.tastes * ln(offset) - 0.5 * square / (offset * offset)
        val near = 1 / (1 + exp(log(FAR, 1 - CHANCE_OF_NEAR) - log(NEAR, CHANCE_OF_NEAR)))
        val offset = if (dice.uniform() < near) NEAR else FAR
        if (offset == offsets[m]) return
        offsets[m] = offset
        look(m, shape)
    }

    /** Turns the hidden taste of all stories the same way, so that their spread can be measured. */
    private fun faceTheSameWay() {
        val from = model.hidden * model.block
        val range = from until from + model.block
        fun size(story: DoubleArray) = range.sumOf { story[it] * story[it] }
        val way = stories.maxBy(::size).copyOfRange(range.first, range.last + 1)
        repeat(4) {
            val mean = DoubleArray(model.block)
            for (story in stories) {
                if (range.sumOf { story[it] * way[it - from] } < 0) model.mirrorHidden(story)
                for (i in range) mean[i - from] += story[i] / count
            }
            mean.copyInto(way)
        }
    }

    /**
     * How the stories are spread at the moment: which numbers vary much, and which vary together. Moving along this shape makes
     * every step equally bold in all directions. One block per taste, one for the costs.
     */
    private inner class Shape {
        private val starts = List(model.tastes + 1) { it * model.block }
        private val lowers = starts.mapIndexed { i, start -> lower(start, starts.getOrElse(i + 1) { model.size }) }

        private fun lower(from: Int, to: Int): Array<DoubleArray> {
            val n = to - from
            val mean = DoubleArray(n) { i -> stories.sumOf { it[from + i] } / count }
            val spread = Array(n) { DoubleArray(n) }
            for (story in stories) for (i in 0 until n) {
                val a = story[from + i] - mean[i]
                for (j in 0..i) spread[i][j] += a * (story[from + j] - mean[j])
            }
            // With so few stories, what seems to vary together does so partly by accident.
            for (i in 0 until n) for (j in 0..i) spread[i][j] = spread[i][j] / (count - 1) * (if (i == j) 1.0 else 0.8) + if (i == j) 1e-6 else 0.0
            return Algebra.cholesky(spread)
        }

        /** [out] = L·[x] */
        fun stretch(x: DoubleArray, out: DoubleArray) = lowers.forEachIndexed { b, l ->
            val from = starts[b]
            for (i in l.indices) {
                var sum = 0.0
                val row = l[i]
                for (j in 0..i) sum += row[j] * x[from + j]
                out[from + i] = sum
            }
        }

        /** [out] = Lᵀ·[x], within limits: a path that runs wild is refused at its end anyway. */
        fun squeeze(x: DoubleArray, out: DoubleArray) = lowers.forEachIndexed { b, l ->
            val from = starts[b]
            for (i in l.indices) out[from + i] = 0.0
            for (i in l.indices) {
                val row = l[i]
                val v = x[from + i]
                for (j in 0..i) out[from + j] += row[j] * v
            }
            for (i in l.indices) out[from + i] = out[from + i].coerceIn(-1e4, 1e4)
        }
    }

    companion object {
        const val STORIES = 256
        private const val NEAR = 0.3
        private const val FAR = 1.0
        private const val CHANCE_OF_NEAR = 0.25
        private const val STEPS = 8
        private const val LAST_PATHS = 4
        private const val GOOD_ACCEPTANCE = 0.75

        /** [n] indices, each as often as its share says, as evenly as possible. */
        fun pick(shares: DoubleArray, n: Int, dice: Dice): IntArray {
            val start = dice.uniform()
            var i = 0
            var sum = shares[0]
            return IntArray(n) {
                val mark = (it + start) / n
                while (sum < mark && i < shares.lastIndex) sum += shares[++i]
                i
            }
        }
    }
}
