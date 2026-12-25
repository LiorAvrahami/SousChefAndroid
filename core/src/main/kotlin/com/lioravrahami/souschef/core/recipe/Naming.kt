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

    /** "3.5 per cent milk", "5% fat minced beef" */
    private val PERCENTAGE = Regex("""(?i)[0-9][0-9.,]*$GAP?(?:%|(?:per$GAP?cent|אחוז(?:ים)?)(?!\p{L}))(?:$GAP+(?:fat|שומן)(?!\p{L}))?""")
    private val NOTE = Regex("""\([^()]*\)""")
    private val INSIDE = Regex("""(?i)(?<!\p{L})(?:core|internal|thermometer|probe|(?:the|its)$GAP+inside)(?!\p{L})""")
    private val CHANGES_TEMPERATURE = setOf("heat", "preheat", "reheat", "warm", "cool", "chill", "melt")
    private val OVEN_WORK = setOf("bake", "roast", "broil", "preheat")
    private val NOT_A_THING =
        Words.NOT_IN_NAMES + Words.OF + Words.ACTIONS + Words.LEADS + setOf("step", "heat", "time", "temperature", "total", "ready")

    fun kind(unit: String): AmountKind = when (Units.parse(unit)?.dimension) {
        Dimension.TIME -> AmountKind.TIME
        Dimension.TEMPERATURE -> AmountKind.TEMPERATURE
        else -> AmountKind.INGREDIENT
    }

    fun isSize(unit: String): Boolean = SIZES.matches(unit.trim().replace('״', '"'))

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
        var start = words.indexOfFirst { !isSkipped(it) }
        // "50[g] each, let rest": whatever stands behind the comma is something else.
        if (start < 0 || words.take(start + 1).any { it.detached }) return ""
        // "very finely chopped onion": the preparation is no part of the name when it is described that closely.
        if (start > 0 && words[start - 1].key in Words.ADVERBS && words[start].key in Words.PREPARATION) start++
        // "400[g] can of tomatoes" is an amount of tomatoes, "2[] cans of tomatoes" one of cans.
        if (Units.parse(unit) != null && nameEnd(words, start) > start + 1 && isPortion(words[start])) {
            start += if (words[start + 1].key in Words.OF) 2 else 1
        }
        val name = words.subList(start, nameEnd(words, start))
        return if (name.all { it.key in Words.PREPARATION }) "" else name.joinToString(" ") { it.text }.replace(FROM, "")
    }

    /** "Of the" is glued to its noun in Hebrew: "כף מהשמן" is a spoon of the oil, "כוס ממי הפסטה" a cup of the pasta water. */
    const val FROM_THE = """מ(?:ה(?=\p{L}{2})|(?=מי$GAP))"""
    private val FROM = Regex("^$FROM_THE")

    private val SKIPPED = Words.OF + Words.DETERMINERS + Words.ADVERBS + Words.FILLINGS + setOf("more", "additional")

    fun isSkipped(word: Word) = word.isNumber || word.key in SKIPPED

    fun isPortion(word: Word): Boolean = Words.singular(word.key) in Words.PORTIONS

    fun isFood(word: Word): Boolean = Words.singular(word.key) in Words.FOODS || word.key.endsWith("berries")

    /**
     * What is counted behind "in", "into" or "to" goes into the food ("beat in 2 eggs", "stir in 1 can of beans"), unless it is
     * what becomes of the food: "cut in 4 pieces", "bake in 2 batches", "divide into 6 buns".
     */
    fun goesIn(before: List<Word>, counted: List<Word>): Boolean {
        val job = before.lastOrNull { Words.verb(it) != null || Words.isAction(it) }
        if (job != null && job.stem in Words.DIVIDING) return false
        val things = counted.takeWhile { !it.detached && !it.isNumber && (it.key in OF_OR_HOW || it.key !in Words.NOT_IN_NAMES) }
        return things.any(::isFood) || things.indices.any { isPortionOfSomething(things, it) }
    }

    /** "cans of beans", "finely chopped onions" */
    private val OF_OR_HOW = Words.OF + Words.ADVERBS

    /** "cans" in "cans of beans", "leaves" in "bay leaves"; but not in "small cans" or "pieces". */
    private fun isPortionOfSomething(things: List<Word>, i: Int): Boolean {
        val word = Words.singular(things[i].key)
        val isPortion = word in Words.PORTIONS || word in Words.MEASURES && word !in SHARES
        return isPortion && (i < things.lastIndex || i > 0 && word in GROWN)
    }

    /** "Divide into 4 parts": of the measures the one that is no measure when something is divided. */
    val SHARES = setOf("part", "חלק", "חלקים")

    private val GROWN = setOf("leaf", "clove", "sprig", "stalk", "stick", "head", "ear")

    /** Where the name that begins at [start] ends (exclusive): at [start] itself when no name can begin there. */
    fun nameEnd(words: List<Word>, start: Int): Int {
        var end = start
        while (end < words.size && end - start < LONGEST_NAME && continuesName(words, start, end)) end++
        return if (end > start && words[end - 1].key in Words.OF) end - 1 else end
    }

    private fun continuesName(words: List<Word>, start: Int, i: Int): Boolean {
        val word = words[i]
        if (i == start) return word.key !in Words.PREPOSITIONS && word.key !in Words.PRONOUNS
        if (word.isNumber || word.key in Words.NOT_IN_NAMES) return false
        if (word.detached) return isDescribedBefore(words, i, start)
        // "cans of chopped tomatoes", "cloves crushed garlic", "large chopped onion"
        val isContent = words[i - 1].key in Words.OF || i == start + 1 && isPortion(words[start]) ||
            words.subList(start, i).all(Words::isAdjective)
        return isContent || word.key !in Words.PREPARATION && !startsNextJob(words, i) && !isHebrewAnd(word)
    }

    /** The comma in "boneless, skinless chicken breasts" does not end the name: nobody has said yet of what. */
    fun isDescribedBefore(words: List<Word>, i: Int, start: Int = 0): Boolean =
        i > start && words[i].followsComma && words.subList(start, i).all(Words::isAdjective)

    /** "water stirring constantly", "water stir well"; but not "whipping cream", "cake mix" or "אבקת אפייה" (baking powder). */
    private fun startsNextJob(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        val verb = Words.verb(word)
        val isNoun = word.key in Words.NOUNS_TOO || isFood(word) || isPortion(word)
        if (isNoun || verb == null && word.key !in Words.ACTIONS) return false
        // Hebrew has forms of its own for orders.
        if (word.isHebrew) return true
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
    fun isTaken(words: List<Word>, start: Int): Boolean {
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
