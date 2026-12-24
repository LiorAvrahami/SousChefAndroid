package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.Units

/** Finds out what the numbers of a recipe measure. */
internal object Naming {
    private const val LONGEST_NAME = 5

    /** Numbers with these units describe a size, a power or a repetition: never an ingredient, never doubled. */
    private val SIZES = Regex(
        """(?i)cm|mm|m|inch(?:es)?|in|w|watts?|kw|%|percent|x|times?|rpm|bar|k?cal|ס"?מ|מ"?מ|ואט|אחוז(?:ים)?|פעמים""",
    )

    private val PERCENTAGE = Regex("""[0-9][0-9.,]*$GAP?%""")
    private val NOTE = Regex("""\([^()]*\)""")
    private val INSIDE = Regex("""(?i)(?<!\p{L})(?:core|internal|thermometer|probe|(?:the|its)$GAP+inside)(?!\p{L})""")
    private val CHANGES_TEMPERATURE = setOf("heat", "preheat", "reheat", "warm", "cool", "chill", "melt")
    private val OVEN_WORK = setOf("bake", "roast", "broil", "preheat")
    private val NOT_A_THING =
        Words.NOT_IN_NAMES + Words.OF + Words.ACTIONS + Words.LEADS + setOf("step", "heat", "time", "temperature", "total")

    fun kind(unit: String): AmountKind = when (Units.parse(unit)?.dimension) {
        Dimension.TIME -> AmountKind.TIME
        Dimension.TEMPERATURE -> AmountKind.TEMPERATURE
        else -> AmountKind.INGREDIENT
    }

    fun isSize(unit: String): Boolean = SIZES.matches(unit.trim().replace('״', '"'))

    private val EACH = Regex("""(?i)^$GAP*(?:each|apiece)$GAP*(?:$|[,.;:)])""")

    /** "Shape into balls (85[g] each)": how big one is, not how much there is. */
    fun isPerPiece(around: Surroundings): Boolean = EACH.containsMatchIn(around.after)

    /** See [Amount.name]. */
    fun name(text: StepText, amount: WrittenAmount): String = when (kind(amount.unit)) {
        AmountKind.INGREDIENT -> ingredient(text.around(amount.span), amount.unit)
        AmountKind.TIME -> Activities.at(text, amount.span).name
        AmountKind.TEMPERATURE -> temperature(text, amount.span)
    }

    /** What the cook calls the number: "water", "bake time", "oven temperature". Never blank. */
    fun label(amount: Amount): String = when (amount.kind) {
        AmountKind.INGREDIENT -> amount.name.ifBlank { if (Units.parse(amount.unit) == null) amount.unit else "" }.ifBlank { "amount" }
        AmountKind.TIME -> withSuffix(if (amount.span == null) ofWait(amount.name).ifBlank { "wait" } else amount.name, "time")
        AmountKind.TEMPERATURE -> withSuffix(amount.name, "temperature")
    }

    private fun withSuffix(name: String, suffix: String) = when {
        name.isBlank() -> suffix
        name.endsWith(suffix) -> name
        else -> "$name $suffix"
    }

    /** "Let the dough rise" -> "rise", "First rise" -> "first rise", "In the oven" -> "oven". */
    private fun ofWait(label: String): String {
        val words = Words.split(label).dropWhile { it.key in Words.PREPOSITIONS || it.key in Words.DETERMINERS }
        val short = words.take(LONGEST_NAME).joinToString(" ") { it.text }.uncapitalized()
        val isShort = words.size in 2..3 && !Activities.isOrder(words, 0)
        return if (isShort) short else Activities.of(label).name.ifBlank { short }
    }

    // ------------------------------------------------------------ ingredients

    private fun ingredient(around: Surroundings, unit: String): String =
        nameAfter(around.after, unit)
            .ifBlank { if (isThing(unit)) unit.trim() else "" }
            .ifBlank { nounBefore(Words.split(around.before)) }
            // "1 can (400 g) tomatoes"
            .ifBlank { if (around.after.trimStart().startsWith(")")) nameAfter(around.after.substringAfter(')'), unit) else "" }

    /** "3[eggs]": what stands between the brackets is the ingredient itself. */
    fun isThing(unit: String): Boolean {
        val word = Words.singular(unit.trim().lowercase())
        val isMeasure = Units.parse(unit) != null || isSize(unit) || word in Words.PORTIONS || word in Words.MEASURES
        return word.any { it.isLetter() } && !isMeasure
    }

    /** "water" in " of water and", "olive oil" in " olive oil to the pan", "" in " in the microwave". */
    private fun nameAfter(text: String, unit: String): String {
        val words = Words.split(text.replace(NOTE, " ").replace(PERCENTAGE, " "))
        if (words.isEmpty() || words[0].detached) return ""
        var start = words.indexOfFirst { !isSkipped(it) }
        if (start < 0) return ""
        // "very finely chopped onion": the preparation is no part of the name when it is described that closely.
        if (start > 0 && words[start - 1].key in Words.ADVERBS && words[start].key in Words.PREPARATION) start++
        // "400[g] can of tomatoes" is an amount of tomatoes, "2[] cans of tomatoes" one of cans.
        if (Units.parse(unit) != null && nameEnd(words, start) > start + 1 && isPortion(words[start])) {
            start += if (words[start + 1].key in Words.OF) 2 else 1
        }
        val name = words.subList(start, nameEnd(words, start))
        return if (name.all { it.key in Words.PREPARATION }) "" else name.joinToString(" ") { it.text }
    }

    private val SKIPPED = Words.OF + Words.DETERMINERS + Words.ADVERBS + Words.FILLINGS + setOf("more", "additional")

    private fun isSkipped(word: Word) = word.isNumber || word.key in SKIPPED

    fun isPortion(word: Word): Boolean = Words.singular(word.key) in Words.PORTIONS

    fun isFood(word: Word): Boolean = Words.singular(word.key) in Words.FOODS || word.key.endsWith("berries")

    private fun nameEnd(words: List<Word>, start: Int): Int {
        var end = start
        while (end < words.size && end - start < LONGEST_NAME && continuesName(words, start, end)) end++
        return if (end > start && words[end - 1].key in Words.OF) end - 1 else end
    }

    private fun continuesName(words: List<Word>, start: Int, i: Int): Boolean {
        val word = words[i]
        if (i == start) return word.key !in Words.PREPOSITIONS && word.key !in Words.PRONOUNS
        if (word.detached || word.isNumber || word.key in Words.NOT_IN_NAMES) return false
        // "cans of chopped tomatoes", "cloves crushed garlic"
        val isContent = words[i - 1].key in Words.OF || i == start + 1 && isPortion(words[start])
        return isContent || word.key !in Words.PREPARATION && !startsNextJob(words, i) && !isHebrewAnd(word)
    }

    /** "water stirring constantly", "water stir well"; but not "whipping cream" or "cake mix". */
    private fun startsNextJob(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        val verb = Words.verb(word)
        val isNoun = word.key in Words.NOUNS_TOO || isFood(word) || isPortion(word)
        if (isNoun || verb == null && word.key !in Words.ACTIONS) return false
        val next = words.getOrNull(i + 1) ?: return verb != null && verb != word.key
        return next.detached || next.key in Words.GLUE
    }

    /** "and" is a prefix in Hebrew; vanilla and vodka just begin like that. */
    private fun isHebrewAnd(word: Word) = word.stem != word.key && !word.key.startsWith("וניל") && !word.key.startsWith("וו")

    /** The thing named right before an amount: "flour" in "the flour (300[g])", "water" in "Water 2[cups]". */
    fun nounBefore(words: List<Word>, isLoose: (Word) -> Boolean = { it.key in Words.ADVERBS }): String {
        val end = words.indexOfLast { !isLoose(it) } + 1
        var start = end
        while (start > 0 && end - start < 3 && isNoun(words, start - 1) && (start == end || !words[start].detached)) start--
        val noun = words.subList(start, end)
        if (noun.all(::isPortion) || isTaken(words, start)) return ""
        val name = noun.joinToString(" ") { it.text }
        return if (start == 0) name.uncapitalized() else name
    }

    private fun isNoun(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        // "Brown sugar 100[g]", "Cream 200[ml]"
        val isOrder = Activities.isOrder(words, i) && !Activities.describesNext(words, i) && word.key != "cream"
        return !word.isNumber && word.key !in NOT_A_THING && !isOrder
    }

    /** True if the words from [start] on already name the amount before them: "2[cups] flour 1[tsp]". */
    private fun isTaken(words: List<Word>, start: Int): Boolean {
        val last = words.indexOfLast { it.followsAmount }
        return last in 0..start && words.subList(last, start).all { isSkipped(it) }
    }

    // ------------------------------------------------------------ temperatures

    private fun temperature(text: StepText, span: IntRange): String {
        val around = text.around(span)
        val before = Words.split(around.before)
        val after = Words.split(around.after)
        val activity = Activities.at(text, span)
        val place = Activities.oven(before) ?: Activities.place(before.asReversed() + after)
        return when {
            INSIDE.containsMatchIn(around.before) || INSIDE.containsMatchIn(around.after) -> "core"
            place != null -> place.name
            activity.name in CHANGES_TEMPERATURE && activity.thing.isNotBlank() -> activity.thing
            // "Bake for 10 min, reduce to 180 °C"
            activity.name in OVEN_WORK || (Words.split(around.earlier) + before + after).any { Words.verb(it) in OVEN_WORK } -> "oven"
            else -> nounBefore(before) { it.key in Words.GLUE }.ifBlank { activity.name }
        }
    }
}

internal fun String.uncapitalized(): String = replaceFirstChar { it.lowercase() }
