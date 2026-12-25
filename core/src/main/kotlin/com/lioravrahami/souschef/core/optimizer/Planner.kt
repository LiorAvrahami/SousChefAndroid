package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.Boldness
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Decides what to cook next. Every idea is cooked in thought, in all [Worlds]: which rating would come back, what would be
 * known afterwards, and how much better would the best recipe be then? The idea that teaches the most about a better
 * recipe wins, as long as the meal itself will probably be good.
 */
internal class Planner(private val notebook: Notebook, private val worlds: Worlds, private val dice: Dice, private val manners: Manners) {
    /** How much is asked of the people at the table. */
    data class Manners(
        /** A meal two points worse than usual may happen this often. */
        val riskAllowed: Double,
        val riskPrice: Double,
        /** What a point more for this very meal is worth, compared with a point more for all future ones. */
        val appetite: Double,
        /** An experiment differs from the recipe in at most this many amounts ... */
        val mostChanges: Int,
        /** ... and each of them by at most this many notches. */
        val reach: Double,
        /** What it is worth to end an argument between the worlds, compared with an expected improvement of the recipe. */
        val curiosity: Double,
        /** A change that nobody can taste is a wasted dinner: the least distance from the recipe, in notches ... */
        val noticeable: Double = 0.5,
        /** ... and the least change of a single amount. "Rise for 59 minutes instead of an hour" is only one more thing to watch. */
        val leastChange: Double = 0.25,
    ) {
        companion object {
            fun of(boldness: Boldness) = when (boldness) {
                Boldness.CAREFUL -> Manners(riskAllowed = 0.02, riskPrice = 1.0, appetite = 1.0, mostChanges = 3, reach = 0.8, curiosity = 0.3)
                Boldness.BALANCED -> Manners(riskAllowed = 0.05, riskPrice = 0.3, appetite = 0.5, mostChanges = 4, reach = 1.5, curiosity = 0.5)
                // Even bigger steps teach less: most of them end in a dinner that only says "too far".
                Boldness.BOLD -> Manners(riskAllowed = 0.1, riskPrice = 0.3, appetite = 0.3, mostChanges = 5, reach = 2.2, curiosity = 0.7)
            }
        }
    }

    /** One way to cook a version: for every amount, which of its measurable values. */
    class Idea(val sheet: Notebook.Sheet, private val choice: IntArray, val at: DoubleArray) {
        val values: List<Double>
            get() = choice.indices.map { i ->
                val leader = sheet.leader[i]
                val now = sheet.now[i]
                if (!sheet.free[leader]) now else sheet.dials[leader].values[choice[leader]].let { if (abs(it - now) < 1e-9) now else it }
            }

        fun with(amount: Int, value: Int, board: Board): Idea = board.idea(choice.copyOf().also { it[amount] = value })
        fun choiceOf(amount: Int): Int = choice[amount]
        override fun equals(other: Any?) = other is Idea && other.sheet === sheet && other.choice.contentEquals(choice)
        override fun hashCode() = choice.contentHashCode()
    }

    /** What can be turned in a version. */
    inner class Board(val sheet: Notebook.Sheet) {
        private val here = sheet.position(sheet.now)
        val turnable: IntArray = sheet.amounts.filter { sheet.free[it.index] && sheet.dials[it.index].values.size > 1 }.map { it.index }.toIntArray()
        val columns: IntArray = turnable.map { checkNotNull(sheet.columnOf(sheet.amounts[it])) }.toIntArray()
        private val start = IntArray(sheet.amounts.size) { sheet.dials[it].closest(sheet.notches(sheet.amounts[it], sheet.now[it])) }

        /** The version as it is. */
        val usual: Idea = Idea(sheet, start, here)

        fun idea(choice: IntArray): Idea {
            val at = here.copyOf()
            turnable.forEachIndexed { i, amount -> at[columns[i]] = sheet.dials[amount].notches[choice[amount]] }
            return Idea(sheet, choice, at)
        }

        /** The measurable idea closest to [notches], one per turnable amount. */
        fun closest(notches: DoubleArray): Idea = idea(start.copyOf().also { choice ->
            turnable.forEachIndexed { i, amount -> if (abs(notches[i] - usual.at[columns[i]]) > 1e-9) choice[amount] = sheet.dials[amount].closest(notches[i]) }
        })

        /** The values that are not too far from the usual one, by amount; the next one up and down always counts as near. */
        private val near: Map<Int, IntRange> = turnable.associateWith { amount ->
            val notches = sheet.dials[amount].notches
            val inReach = notches.indices.filter { abs(notches[it] - notches[start[amount]]) <= manners.reach + 1e-9 }
            minOf(inReach.first(), maxOf(start[amount] - 1, 0))..maxOf(inReach.last(), minOf(start[amount] + 1, notches.lastIndex))
        }

        /** [idea], but no amount further from the usual one than good manners allow, and none changed so little that nobody tastes it. */
        fun tame(idea: Idea): Idea = idea(IntArray(start.size) { amount ->
            val choice = near[amount]?.let { range -> idea.choiceOf(amount).coerceIn(range) } ?: start[amount]
            if (isTooSmall(amount, choice)) start[amount] else choice
        })

        /** A narrow range may not allow for more; then even a small change is one. */
        private fun isTooSmall(amount: Int, choice: Int): Boolean {
            val notches = sheet.dials[amount].notches
            fun change(to: Int) = abs(notches[to] - notches[start[amount]])
            return change(choice) < manners.leastChange && maxOf(change(0), change(notches.lastIndex)) >= manners.leastChange
        }

        /** Every value of an amount, thinned out to steps that make a difference. */
        fun steps(amount: Int, apart: Double): List<Int> {
            val notches = sheet.dials[amount].notches
            val chosen = mutableListOf(0)
            for (i in notches.indices) if (notches[i] - notches[chosen.last()] >= apart || i == notches.lastIndex && i != chosen.last()) chosen += i
            return chosen
        }

        fun changes(idea: Idea): Int = turnable.count { idea.choiceOf(it) != start[it] }

        fun isNoticeable(idea: Idea): Boolean = sqrt(columns.sumOf { (idea.at[it] - usual.at[it]) * (idea.at[it] - usual.at[it]) }) >= manners.noticeable
    }

    val boards: List<Board> = notebook.sheets.filter { notebook.isInUse(it) }.map(::Board)

    /** The best recipe imaginable within the ranges, whatever it takes to get there. */
    val best: Idea by lazy {
        val starts = boards.flatMap { board ->
            val remedies = worlds.remedies(board.usual.at, board.columns, board.columns.size, REMEDIES, dice)
            val average = DoubleArray(board.columns.size) { i -> remedies.sumOf { it[i] } / REMEDIES }
            (remedies + average).map { board.closest(moved(board, it)) } + board.usual
        }.distinct()
        val expected = worlds.expected(starts.map { it.at })
        starts.indices.sortedByDescending { expected[it] }.take(2)
            .map { climb(starts[it], expected[it]) }.maxBy { it.second }.first
    }

    private fun moved(board: Board, by: DoubleArray) = DoubleArray(by.size) { board.usual.at[board.columns[it]] + by[it] }

    /** Turns one amount after the other to its best value until nothing helps any more. */
    private fun climb(from: Idea, expectedThere: Double): Pair<Idea, Double> {
        val board = boards.first { it.sheet === from.sheet }
        var idea = from
        var score = expectedThere
        repeat(CLIMBS) {
            val turns = board.turnable.flatMap { amount ->
                val near = listOf(idea.choiceOf(amount) - 1, idea.choiceOf(amount) + 1).filter { it in board.sheet.dials[amount].values.indices }
                (board.steps(amount, 0.28) + near).distinct().filter { it != idea.choiceOf(amount) }.map { amount to it }
            }
            if (turns.isEmpty()) return idea to score
            val ideas = turns.map { (amount, value) -> idea.with(amount, value, board) }
            val expected = worlds.expected(ideas.map { it.at })
            // The best turn of every amount, alone and all together.
            val helpful = turns.indices.groupBy { turns[it].first }.values.map { same -> same.maxBy { expected[it] } }.filter { expected[it] > score + ENOUGH }
            if (helpful.isEmpty()) return idea to score
            val alone = helpful.maxBy { expected[it] }
            var next = ideas[alone] to expected[alone]
            if (helpful.size > 1) {
                val together = helpful.fold(idea) { all, i -> all.with(turns[i].first, turns[i].second, board) }
                val expectedTogether = worlds.expected(listOf(together.at))[0]
                if (expectedTogether > next.second) next = together to expectedTogether
            }
            idea = next.first
            score = next.second
        }
        return idea to score
    }

    // ---------------------------------------------------------------- the next experiment

    class Choice(val idea: Idea, val expected: Double, val spread: Double)

    /** The most valuable thing to cook next; null when nothing can be turned. */
    fun next(): Choice? = ranking().firstOrNull()?.run { Choice(idea, expected, spread) }

    private fun ranking(): List<Verdict> {
        val all = boards.flatMap(::ideas).distinct()
        val ideas = all.filter(::isWorthADinner).ifEmpty { all }
        if (ideas.isEmpty()) return emptyList()
        // A closer look around the most promising ones, and whether they get by with fewer changes.
        val finalists = judge(ideas, OUTCOMES).take(FINALISTS).map { it.idea }
        return judge((finalists + finalists.flatMap(::variations).filter(::isWorthADinner)).distinct(), OUTCOMES_FOR_FINALISTS)
    }

    /**
     * A second time can confirm a surprise, a third time tells nothing. Nor does "even less water" where less was too dry already. But what
     * the recipe has now is never out of bounds: the cook may have written it, or fixed it.
     */
    private fun isWorthADinner(idea: Idea): Boolean {
        val usual = boards.first { it.sheet === idea.sheet }.usual
        return notebook.runsLike(idea.at).size < 2 && idea.sheet.between.all { (column, range) ->
            idea.at[column] in range.start - ROUNDING..range.endInclusive + ROUNDING || abs(idea.at[column] - usual.at[column]) < ROUNDING
        }
    }

    private fun ideas(board: Board): List<Idea> {
        val free = board.turnable.size
        if (free == 0) return emptyList()
        val most = minOf(manners.mostChanges, free)
        val remedies = worlds.remedies(board.usual.at, board.columns, most, REMEDIES, dice).map { board.closest(moved(board, it)) }
        val random = List(RANDOM_IDEAS) {
            val size = STEP_SIZES[dice.below(STEP_SIZES.size)]
            // One number for each, drawn before sorting: a number that changes from look to look cannot be sorted by.
            val lot = DoubleArray(free) { dice.uniform() }
            val changing = lot.indices.sortedBy { lot[it] }.take(1 + dice.below(most)).toSet()
            board.closest(DoubleArray(free) { i -> board.usual.at[board.columns[i]] + if (i in changing) size * dice.normal() else 0.0 })
        }
        val single = board.turnable.flatMap { amount -> board.steps(amount, 0.85).map { board.usual.with(amount, it, board) } }
        // Something that went well may deserve a second try before it becomes the recipe.
        val again = notebook.runs.filter { it.trial.versionId == board.sheet.version.id }.mapNotNull { run ->
            board.closest(DoubleArray(free) { run.at[board.columns[it]] }).takeIf { run in notebook.runsLike(it.at) }
        }
        val all = ((remedies + random + single).map(board::tame) + again).filter { board.changes(it) in 1..most }
        // Narrow ranges may not allow for more than a small change.
        return all.filter(board::isNoticeable).ifEmpty { all }
    }

    private fun variations(idea: Idea): List<Idea> {
        val board = boards.first { it.sheet === idea.sheet }
        val changed = board.turnable.filter { idea.choiceOf(it) != board.usual.choiceOf(it) }
        val simpler = if (changed.size > 1) changed.map { idea.with(it, board.usual.choiceOf(it), board) } else emptyList()
        val nudged = List(VARIATIONS) {
            changed.fold(idea) { now, amount ->
                val dial = board.sheet.dials[amount]
                now.with(amount, dial.closest(dial.notches[idea.choiceOf(amount)] + 0.35 * dice.normal()), board)
            }
        }
        return (simpler + nudged.map(board::tame)).filter { board.changes(it) >= 1 && (board.isNoticeable(it) || !board.isNoticeable(idea)) }
    }

    private class Verdict(val idea: Idea, val expected: Double, val spread: Double, val worth: Double)

    /** Cooks all [ideas] in all worlds, [outcomes] times each. The best one comes first. */
    private fun judge(ideas: List<Idea>, outcomes: Int): List<Verdict> {
        // What could become the recipe one day: the ideas themselves, everything cooked so far, and what single worlds dream of.
        val dreams = boards.flatMap { board -> worlds.remedies(board.usual.at, board.columns, board.columns.size, REMEDIES, dice).map { board.closest(moved(board, it)) } }
        val usual = boards.firstOrNull { it.sheet === notebook.current } ?: boards.first()
        val positions = ideas.map { it.at } + usual.usual.at + best.at + dreams.distinct().map { it.at } + notebook.runs.map { it.at }
        val scores = worlds.scores(positions)
        val chances = worlds.chances
        val expected = DoubleArray(positions.size)
        val square = DoubleArray(positions.size)
        val risk = DoubleArray(ideas.size)
        for (w in scores.indices) {
            val chance = chances[w]
            val row = scores[w]
            val bad = row[ideas.size] - BAD
            for (i in row.indices) {
                expected[i] += chance * row[i]
                square[i] += chance * row[i] * row[i]
            }
            for (i in ideas.indices) if (row[i] < bad) risk[i] += chance
        }
        val spread = DoubleArray(positions.size) { sqrt(maxOf(0.0, square[it] - expected[it] * expected[it])) }
        val hopeful = ideas.indices.sortedByDescending { expected[it] + spread[it] - 2 * maxOf(0.0, risk[it] - 0.1) }.take(MOST_IDEAS)
        val goals = positions.indices.sortedByDescending { expected[it] + 0.5 * spread[it] }.take(MOST_GOALS)
        val lesson = lessons(scores, hopeful, goals, ideas, outcomes)
        val now = expected[ideas.size]
        return hopeful.mapIndexed { n, i ->
            val changes = boards.first { it.sheet === ideas[i].sheet }.changes(ideas[i])
            val worth = lesson[n] + manners.appetite * (expected[i] - now) - manners.riskPrice * maxOf(0.0, risk[i] - manners.riskAllowed) - PER_CHANGE * changes
            Verdict(ideas[i], expected[i], spread[i], worth)
        }.sortedByDescending { it.worth }
    }

    /**
     * What each of the [hopeful] ideas would teach, in points: by how much the best recipe is expected to get better through
     * knowing the rating (the knowledge gradient), and by how much the worlds would argue less about which recipe is the best.
     */
    private fun lessons(scores: Array<DoubleArray>, hopeful: List<Int>, goals: List<Int>, ideas: List<Idea>, outcomes: Int): DoubleArray {
        val chances = worlds.chances
        val size = chances.size
        val logChances = DoubleArray(size) { ln(chances[it] + 1e-300) }
        // The favourite of every world, among everything on the table.
        val favourite = IntArray(size) { w -> scores[w].indices.maxBy { scores[w][it] } }
        val favourites = favourite.distinct()
        val asked = (goals + favourites).distinct()
        val placeOf = asked.withIndex().associate { (place, position) -> position to place }
        val goalPlaces = IntArray(goals.size) { placeOf.getValue(goals[it]) }
        val favouritePlace = IntArray(size) { placeOf.getValue(favourite[it]) }
        val table = Array(size) { w -> DoubleArray(asked.size) { scores[w][asked[it]] } }

        /** Expected score of everything asked, and how much is lost by not knowing which world is true. */
        fun outlook(shares: DoubleArray, means: DoubleArray, mass: DoubleArray): Pair<Double, Double> {
            means.fill(0.0)
            mass.fill(0.0)
            var dream = 0.0
            for (w in 0 until size) {
                val share = shares[w]
                if (share < 1e-7) continue
                val row = table[w]
                for (i in means.indices) means[i] += share * row[i]
                mass[favouritePlace[w]] += share
                dream += share * row[favouritePlace[w]]
            }
            var top = 0.0
            for (place in goalPlaces) if (means[place] > top) top = means[place]
            var argued = dream
            for (i in mass.indices) if (mass[i] > 0) argued -= mass[i] * means[i]
            return top to argued
        }

        val means = DoubleArray(asked.size)
        val mass = DoubleArray(asked.size)
        val (topNow, arguedNow) = outlook(chances, means, mass)

        val truths = StorySampler.pick(chances, outcomes, dice)
        val luck = DoubleArray(outcomes) { normalQuantile((it + 0.5) / outcomes) }.also(::shuffle)
        val moods = Array(worlds.scales) { DoubleArray(outcomes) { (it + 0.5) / outcomes }.also(::shuffle) }
        val places = Array(worlds.scales) { k ->
            val tastes = worlds.tastes(k, hopeful.map { ideas[it].at })
            Array(size) { w -> IntArray(hopeful.size) { Answers.placeOf(tastes[w][it]) } }
        }
        val answers = Array(worlds.scales) { k ->
            val tastes = worlds.tastes(k, hopeful.map { ideas[it].at })
            Array(outcomes) { o -> IntArray(hopeful.size) { Answers.simulate(tastes[truths[o]][it], moods[k][o]) } }
        }
        val logs = DoubleArray(size)
        return DoubleArray(hopeful.size) { h ->
            val idea = hopeful[h]
            var gained = 0.0
            var settled = 0.0
            for (o in 0 until outcomes) {
                val rating = scores[truths[o]][idea] + StoryModel.NOISE * luck[o]
                for (w in 0 until size) {
                    val miss = (rating - scores[w][idea]) / StoryModel.NOISE
                    var log = logChances[w] - 0.5 * miss * miss
                    for (k in answers.indices) log += Answers.logOf(answers[k][o][h], places[k][w][h])
                    logs[w] = log
                }
                val (top, argued) = outlook(Algebra.shares(logs), means, mass)
                gained += top - topNow
                settled += arguedNow - argued
            }
            (gained + manners.curiosity * settled) / outcomes
        }
    }

    private fun shuffle(x: DoubleArray) {
        for (i in x.lastIndex downTo 1) {
            val j = dice.below(i + 1)
            val keep = x[i]
            x[i] = x[j]
            x[j] = keep
        }
    }

    companion object {
        /** Points worse than usual that make a meal a bad one. */
        private const val BAD = 2.0

        /** Fewer changes are easier to cook and to understand. */
        private const val PER_CHANGE = 0.01

        private const val REMEDIES = 64
        private const val RANDOM_IDEAS = 140
        private val STEP_SIZES = doubleArrayOf(0.4, 0.8, 1.4)
        private const val FINALISTS = 4
        private const val VARIATIONS = 12
        private const val MOST_IDEAS = 120
        private const val MOST_GOALS = 160
        private const val OUTCOMES = 12
        private const val OUTCOMES_FOR_FINALISTS = 40
        private const val CLIMBS = 12
        private const val ENOUGH = 1e-3
        private const val ROUNDING = 1e-6

        /** The value a standard normal variable stays below with probability [p]. By bisection; asked for a dozen times. */
        internal fun normalQuantile(p: Double): Double {
            var low = -8.0
            var high = 8.0
            repeat(60) {
                val middle = (low + high) / 2
                if (normalShare(middle) < p) low = middle else high = middle
            }
            return (low + high) / 2
        }

        /** Abramowitz and Stegun 26.2.17. */
        private fun normalShare(z: Double): Double {
            val t = 1 / (1 + 0.2316419 * abs(z))
            val tail = exp(-0.5 * z * z) * 0.3989422804 * t *
                (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
            return if (z < 0) tail else 1 - tail
        }
    }
}
