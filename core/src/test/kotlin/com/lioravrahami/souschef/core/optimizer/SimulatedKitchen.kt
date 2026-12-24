package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AxisLink
import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * A kitchen with a hidden perfect recipe, and a cook whose ratings are as noisy and as coarse as real ones: the way to find
 * out how good the optimizer is without eating several hundred dinners.
 *
 * The optimizer only sees what [cook] returns. How a dish really works differs from family to family, on purpose: an
 * optimizer that is only good at one kind of truth would disappoint in a real kitchen.
 */
internal class SimulatedKitchen(private val family: Family, seed: Int, withLinks: Boolean = true) {
    enum class Family {
        /** Too wet, undercooked, bland: every fault costs points. */
        FAULTS,

        /** The same, but undercooked is far worse than overcooked. */
        CLIFF,

        /** Only the ratio of two ingredients matters. */
        RATIO,

        /** No simple story at all. */
        WILD,

        /** There is little to gain and much to spoil. */
        ALREADY_GOOD,
    }

    private class Dial(val unit: String, val written: Double) {
        val isHeat = unit == "s" || unit == "°C"

        /** In steps a cook clearly notices: a quarter more, or ten degrees. */
        fun notches(value: Double) = if (unit == "°C") (value - written) / 10 else ln(value / written) / ln(1.25)
        fun value(notches: Double) = if (unit == "°C") written + 10 * notches else written * exp(notches * ln(1.25))
        val range: ClosedFloatingPointRange<Double>
            get() = when (unit) {
                "°C" -> -3.0..3.0
                "s" -> notches(written * 0.6)..notches(written * 1.7)
                else -> notches(written * 0.5)..notches(written * 2)
            }
    }

    private lateinit var dials: List<Dial>
    private lateinit var offsets: DoubleArray
    private lateinit var weights: Array<DoubleArray>
    private lateinit var bends: Array<DoubleArray>
    private lateinit var costs: DoubleArray
    private var top = 0.0
    private var wild: ((DoubleArray) -> Double)? = null
    private val noise = Random(seed * 1_000_003L + family.ordinal)

    /** True score of the recipe as written, and of the best one there is. */
    val written: Double
    val best: Double

    init {
        var attempt = 0
        while (true) {
            val random = Random(seed * 7_919L + family.ordinal * 104_729L + attempt++ * 1_299_709L)
            invent(random)
            val now = truth(DoubleArray(dials.size))
            val possible = searchBest(random)
            val gain = possible - now
            if (if (family == Family.ALREADY_GOOD) gain <= 0.5 && now >= 7.5 else now in 3.5..8.5 && gain >= 1) {
                written = now
                best = possible
                break
            }
        }
    }

    /** The recipe before the first cooking, in the app's own form. */
    val recipe: RecipeDetails = run {
        val steps = dials.mapIndexed { i, dial ->
            when (dial.unit) {
                "s" -> Step.Wait("Bake part $i", dial.written.toInt())
                "°C" -> Step.Text("Bake part $i at ${RecipeText.writeNumber(dial.written)}[°C]")
                else -> Step.Text("Add ${RecipeText.writeNumber(dial.written)}[${dial.unit}] stuff $i")
            }
        }
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "simulated", name = "Simulated", createdAt = 0),
            listOf(RecipeVersion(id = "v", recipeId = "simulated", name = "Original", steps = steps, createdAt = 0)),
        )
        val knobs = RecipeText.amounts(versions[0].steps).map { it.knobId }
        val hints = if (withLinks) hints(knobs, Random(seed.toLong())) else emptyList()
        RecipeDetails(recipe.copy(brain = Brain(knobs = recipe.brain.knobs, links = hints)), versions, emptyList())
    }

    // ---------------------------------------------------------------- how the dish works

    private fun invent(random: Random) {
        fun between(from: Double, to: Double) = from + (to - from) * random.nextDouble()
        fun <T> pick(vararg from: T) = from[random.nextInt(from.size)]

        val count = 3 + random.nextInt(6)
        val units = mutableListOf("s")
        if (random.nextDouble() < 0.45) units += "°C"
        while (units.size < count) units += pick("g", "g", "cups", "tsp")
        units.shuffle(random)
        dials = units.map { unit ->
            Dial(
                unit,
                when (unit) {
                    "s" -> pick(180.0, 300.0, 480.0, 600.0, 900.0, 1200.0, 1800.0, 2700.0, 3600.0)
                    "°C" -> pick(160.0, 180.0, 200.0, 220.0)
                    "g" -> pick(20.0, 40.0, 60.0, 100.0, 150.0, 200.0, 250.0, 300.0, 400.0, 500.0)
                    "cups" -> pick(0.5, 0.75, 1.0, 1.5, 1.75, 2.0, 3.0)
                    else -> pick(0.5, 1.0, 1.5, 2.0, 3.0)
                },
            )
        }
        val amounts = dials.indices.filter { !dials[it].isHeat }.shuffled(random)
        weights = Array(QUALITIES) { DoubleArray(count) }
        amounts.getOrNull(0)?.let { weights[0][it] = between(0.5, 1.3) }
        amounts.getOrNull(1)?.let { if (random.nextDouble() < 0.6) weights[0][it] = -between(0.4, 1.1) }
        amounts.shuffled(random).firstOrNull()?.let { weights[2][it] = between(0.4, 1.1) }
        amounts.shuffled(random).take(1 + random.nextInt(2)).forEach { weights[3][it] = pick(-1, 1) * between(0.4, 1.1) }
        for (i in dials.indices.filter { dials[it].isHeat }) {
            weights[1][i] = between(0.5, 1.3)
            if (random.nextDouble() < 0.5) weights[0][i] -= between(0.2, 0.7)
        }
        if (family == Family.RATIO && amounts.size >= 2) {
            weights[0].fill(0.0)
            val slope = between(1.2, 1.8)
            weights[0][amounts[0]] = slope
            weights[0][amounts[1]] = -slope
        }
        offsets = DoubleArray(QUALITIES) { random.nextGaussian() * if (family == Family.ALREADY_GOOD) 0.24 else 0.95 }
        bends = Array(QUALITIES) { DoubleArray(count) { random.nextGaussian() * 0.06 } }
        costs = DoubleArray(QUALITIES) { between(0.5, 1.2) }
        top = between(8.8, 10.0)
        wild = if (family == Family.WILD) wilderness(random) else null
    }

    private fun wilderness(random: Random): (DoubleArray) -> Double {
        val waves = 160
        val lengths = DoubleArray(dials.size) { 2 + 2.5 * random.nextDouble() }
        val directions = Array(waves) { DoubleArray(dials.size) { random.nextGaussian() / lengths[it] } }
        val phases = DoubleArray(waves) { random.nextDouble() * 2 * PI }
        val size = 0.9 + 0.7 * random.nextDouble()
        val heights = DoubleArray(waves) { random.nextGaussian() * sqrt(2.0 / waves) * size }
        val center = DoubleArray(dials.size) { random.nextGaussian() * 1.3 }
        val bowl = DoubleArray(dials.size) { if (random.nextDouble() < 0.7) 0.05 + 0.3 * random.nextDouble() else 0.0 }
        return { u ->
            var score = top - 0.8
            for (i in u.indices) score -= bowl[i] * (u[i] - center[i]) * (u[i] - center[i])
            for (w in 0 until waves) score += heights[w] * cos(phases[w] + u.indices.sumOf { directions[w][it] * u[it] })
            score
        }
    }

    private fun qualities(u: DoubleArray) = DoubleArray(QUALITIES) { q ->
        offsets[q] + u.indices.sumOf { weights[q][it] * u[it] + bends[q][it] * u[it] * u[it] }
    }

    private fun truth(u: DoubleArray): Double {
        wild?.let { return it(u).coerceIn(0.0, 10.0) }
        val faults = qualities(u)
        val cost = faults.indices.sumOf { q ->
            val size = abs(faults[q])
            val loss = if (size <= 1.8) size * size else 3.6 * size - 3.24
            costs[q] * loss * if (family == Family.CLIFF && q == 1 && faults[q] < 0) 3 else 1
        }
        return (top - cost).coerceIn(0.0, 10.0)
    }

    private fun searchBest(random: Random): Double {
        fun clip(u: DoubleArray) = DoubleArray(u.size) { u[it].coerceIn(dials[it].range) }
        var at = DoubleArray(dials.size)
        var score = truth(at)
        fun offer(u: DoubleArray): Boolean = truth(u).let { if (it > score) { score = it; at = u; true } else false }
        repeat(400) { offer(DoubleArray(dials.size) { i -> dials[i].range.run { start + (endInclusive - start) * random.nextDouble() } }) }
        var step = 1.0
        repeat(600) {
            if (!offer(clip(DoubleArray(dials.size) { i -> at[i] + if (random.nextBoolean()) step * random.nextGaussian() else 0.0 }))) {
                step = maxOf(0.05, step * 0.995)
            }
        }
        return score
    }

    /** What the names of the ingredients (or Sous Chef) would suggest: incomplete and sometimes wrong. */
    private fun hints(knobs: List<String>, random: Random): List<AxisLink> = SCALES.flatMapIndexed { q, scale ->
        knobs.mapIndexedNotNull { i, knob ->
            val effect = when {
                abs(weights[q][i]) > 0.3 -> if (random.nextDouble() < 0.7) sign(weights[q][i]) else 0.0
                random.nextDouble() < 0.05 -> if (random.nextBoolean()) 1.0 else -1.0
                else -> 0.0
            }
            if (effect == 0.0) null else AxisLink(scale, knob, effect, DecidedBy.CHEF)
        }
    }

    // ---------------------------------------------------------------- what everybody can see

    fun trueScore(values: List<Double>): Double = truth(DoubleArray(dials.size) { dials[it].notches(values[it]) })

    /** Cooks [values], eats and rates. */
    fun cook(details: RecipeDetails, values: List<Double>, mode: TrialMode = TrialMode.EXPLORE): Trial {
        val score = trueScore(values)
        val faults = qualities(DoubleArray(dials.size) { dials[it].notches(values[it]) })
        val answers = SCALES.mapIndexed { q, scale ->
            val said = (faults[q] + 0.35 * noise.nextGaussian()).roundToInt().coerceIn(-2, 2)
            // Small faults are often simply not mentioned.
            scale to if (abs(faults[q]) < 1.2 && noise.nextDouble() < 0.25) 0.0 else said.toDouble()
        }
        val at = (details.trials.size + 1) * 86_400_000L
        return Trial(
            id = "run${details.trials.size}", recipeId = "simulated", versionId = "v", values = values, status = TrialStatus.DONE, mode = mode,
            createdAt = at, finishedAt = at, overallScore = ((score + 0.6 * noise.nextGaussian()) * 2).roundToInt().coerceIn(0, 20) / 2.0, axes = answers.toMap(),
        )
    }

    private companion object {
        /** The three things the app asks about, and one nobody thinks of asking. */
        const val QUALITIES = 4
        val SCALES = listOf("moisture", "doneness", "salt")
    }
}
