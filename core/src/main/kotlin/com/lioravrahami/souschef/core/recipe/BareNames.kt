package com.lioravrahami.souschef.core.recipe

/** A place in the text where something is named without an amount of its own. */
internal data class Mention(
    /** Comparable, see [Likeness.words]. */
    val name: List<String>,
    val step: Int,
    /** Where in the text of the step. */
    val position: Int,
    /** False where it is hardly used up: "grease a pan with butter", "until the butter has melted". */
    val isSure: Boolean,
    /** "the rest of the oil" */
    val isRest: Boolean,
)

/**
 * Reads what sentences name without saying how much: "sugar" and "beaten egg" in "Stir in the sugar and beaten egg".
 *
 * @param known the words of the ingredients in the recipe. Without them nobody can tell that "בקמח" is "in flour" and "ביצה" is an
 *   egg, or that "butter" is an order in "butter a pan" and a thing in "add the milk, butter and flour".
 */
internal class BareNames(private val known: Set<String>) {
    fun read(step: Int, text: StepText): List<Mention> {
        val words = text.words.indices.flatMap { i -> text.words[i].let { if (isOrder(text.words, i)) listOf(it) else unglued(it) } }
        val mentions = ArrayList<Mention>()
        var i = 0
        while (i < words.size) {
            val phrase = words.subList(i, phraseEnd(words, i))
            val name = phrase.dropWhile { it.key in ROUGHLY }
            if (name.isNotEmpty() && !Naming.isTaken(words.subList(0, i + 1), i) && !isWith(COOKWARE, phrase)) {
                val before = words.subList(0, i).lastOrNull { it.key !in Words.OF && it.key != "the" }
                val isSure = isUsed(text, words, i) && !isWith(ROUGHLY, phrase)
                mentions += Mention(comparable(name), step, words[i].start, isSure, isRest = before != null && isRest(before))
            }
            i += maxOf(phrase.size, 1)
        }
        return mentions
    }

    /** Where what is named at [i] ends (exclusive): at [i] itself when nothing is. */
    private fun phraseEnd(words: List<Word>, i: Int): Int {
        if (Naming.isSkipped(words[i]) || isRest(words[i]) || words[i].stem in PART_OF || isOrder(words, i)) return i
        // "במיקסר קמח ושמרים": in the mixer, flour and yeast
        if (saysWhereOrHow(words[i], words[i])) return i + 1
        val end = Naming.nameEnd(words, i)
        return (i + 1 until end).firstOrNull { isRest(words[it]) || saysWhereOrHow(words[it], words[i]) } ?: end
    }

    /**
     * Hebrew has no sign for it: "הקמח פנימה" is the flour (inside) and "השמן בסוטאז'" the oil in the pan. But "אבקת סוכר" is powdered
     * sugar, even if the only powder of the list is baking powder.
     */
    private fun saysWhereOrHow(word: Word, noun: Word): Boolean =
        noun.isHebrew && !isKnown(word) && !hasArticle(word) && (noun.isDefinite || word.key[0] in "בל")

    private fun isKnown(word: Word) = Likeness.stem(word.key) in known

    private fun hasArticle(word: Word) = word.isDefinite || word.isHebrew && word.key.startsWith("ה") && !isKnown(word)

    private fun comparable(name: List<Word>): List<String> =
        Likeness.words(name.joinToString(" ") { if (hasArticle(it) && !it.isDefinite) it.withoutArticle().text else it.text })

    private fun isUsed(text: StepText, words: List<Word>, i: Int): Boolean {
        val sentence = text.around(words[i].start until words[i].start)
        return !Activities.isCondition(words, i) && words.getOrNull(i - 1)?.key !in A_LITTLE &&
            !GREASING.containsMatchIn(sentence.before + sentence.after)
    }

    /** "a pinch of salt", "a large pot of water" */
    private fun isWith(measures: Set<String>, phrase: List<Word>): Boolean {
        val front = phrase.takeWhile { it.key !in Words.OF }
        return (if (front.size < phrase.size) front else phrase.take(1)).any { it.key in measures }
    }

    // ------------------------------------------------------------ orders

    /** "Butter a loaf pan", "generously butter two pans", "cream the butter" */
    private fun isOrder(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        if (word.isHebrew) return Activities.startsJob(words, i) || isFirst(words, i) && looksLikeOrder(word)
        if (word.key !in ORDERS_TOO) return Activities.startsJob(words, i) && Words.singular(word.key) !in known
        val next = words.getOrNull(i + 1)?.takeIf { !it.detached }?.key ?: return false
        // "toast until golden", but "beat eggs, sugar until white"
        val isAlone = next == "until" && Words.verb(word) != null
        val hasObject = next in Words.DETERMINERS || next in Words.NUMBER_WORDS || next[0].isDigit()
        return Activities.canStartOrder(words, i) && (hasObject || isFirst(words, i) && (next !in Words.PREPOSITIONS || isAlone))
    }

    private fun isFirst(words: List<Word>, i: Int) = i == 0 || words[i].detached || words[i].stem != words[i].key

    /** There are more orders in Hebrew than the app knows, but they look alike: "מזלפים", "זלפו", "לזלף". */
    private fun looksLikeOrder(word: Word): Boolean = when {
        word.stem.length <= 3 -> false
        // "לקמח" in front is "to flour" rather than "to the flour".
        word.stem.startsWith("ל") -> Likeness.stem(word.stem) !in known
        else -> (word.stem.endsWith("ים") || word.stem.endsWith("ו")) && gluedTo(word) == null
    }

    // ------------------------------------------------------------ Hebrew prefixes

    /** "בקמח" (in flour), "הקמח" (the flour) and "ואת" (and the) without what is glued to them. */
    private fun unglued(word: Word): List<Word> {
        if (word.isHebrew && word.stem != word.key && word.stem in Words.GLUE) return word.unglued(1)
        val letters = gluedTo(word) ?: 0
        return when (word.key.take(letters)) {
            "" -> listOf(word)
            "ה" -> listOf(word.withoutArticle())
            else -> word.unglued(letters)
        }
    }

    /** How many letters stand in front of a word that is [known]; null when there is none. */
    private fun gluedTo(word: Word): Int? = (0..minOf(3, word.key.length - 2)).firstOrNull { n ->
        (n == 0 || word.isHebrew) && word.key.take(n).all { it in "והבלמכש" } && Likeness.stem(word.key.drop(n)) in known
    }

    private companion object {
        /** Ingredients and orders alike. */
        val ORDERS_TOO =
            setOf("butter", "cream", "flour", "oil", "salt", "pepper", "water", "sugar", "toast", "mince", "roll", "juice", "zest", "grill")

        /** "A pinch of salt" may be the salt of the list ... */
        val ROUGHLY = setOf(
            "pinch", "dash", "knob", "handful", "drizzle", "splash", "bit", "drop", "sprinkle", "sprinkling", "touch", "glug", "little",
            "קורט", "קמצוץ", "חופן", "קצת",
        )

        /** ... but "a pot of water" is never the water. */
        val COOKWARE = setOf("pot", "pan", "saucepan", "bowl", "kettle")

        /** "חצי מכמות הסוכר" is half of the sugar. */
        val PART_OF = setOf("half", "most", "amount", "quantity", "חצי", "מחצית", "רוב", "כמות", "מכמות")
        val A_LITTLE = setOf("some", "any", "more", "extra", "enough", "מעט", "עוד")

        const val EQUIPMENT =
            """(?:pans?|tins?|trays?|sheets?|dish|dishes|mou?lds?|skillet|rack|surface|board|counter|table|hands|paper)(?!\p{L})"""

        /** Takes only a little of the butter that is meant for the cake. */
        val GREASING = listOf(
            """(?:grease|line|dust|brush|spray|sprinkle)(?!\p{L}).*(?<!\p{L})$EQUIPMENT""",
            """(?:butter|oil|flour)$GAP+(?:and$GAP+(?:butter|oil|flour)$GAP+)?(?:an?|the|your)(?!\p{L})""",
            """(?:מפזרים|לפזר|מברישים|מורחים)(?!\p{L}).*(?<!\p{L})[בה]?(?:משטח|תבנית|ידיים)(?!\p{L})""",
            """(?:משמנים|לשמן|שמנו|מקמחים|לקמח|קמחו|מרפדים|לרפד)(?!\p{L})""",
        ).joinToString("|", """(?i)(?<!\p{L})(?:""", ")").toRegex()
    }
}

private val RESTS = setOf("rest", "remaining", "remainder", "leftover", "שאר", "שארית", "יתר", "יתרת")

/** "the rest of the oil", "ביתרת השמן" (in the rest of the oil) */
internal fun isRest(word: Word): Boolean = word.key in RESTS || word.isHebrew && word.key.drop(1) in RESTS
