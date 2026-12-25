package com.lioravrahami.souschef.core.units

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** What the app knows about the weight of an ingredient. */
@Serializable
data class IngredientFact(
    /** Lower-case name it is found by: "whole wheat flour". */
    val name: String,
    /** Weight of one millilitre, spooned/poured the usual way; null if it is not measured by volume. */
    val gramsPerMl: Double? = null,
    /** Weight of one piece without shell/peel ("egg" 50 g); null if it does not come in pieces. */
    val gramsPerPiece: Double? = null,
    /** False = a typical value from the built-in table or an AI estimate; true = the word of the cook, who may also want no weight at all. */
    val measured: Boolean = false,
)

/**
 * Weights of common ingredients: a large built-in table (flours, sugars, dairy, fats, grains,
 * nuts, spices, liquids, vegetables, pieces such as eggs and garlic cloves; English and Hebrew
 * names), overridden by [extra] facts entered by the cook or estimated by Sous Chef.
 *
 * Safe to use from any thread. The very first lookup reads the table, which may take a tenth of a second.
 */
class Pantry(extra: List<IngredientFact> = emptyList()) {
    private val names by lazy { if (extra.isEmpty()) builtInNames else builtInNames.with(extra) }

    private val leftOpen = extra.filter { it.measured && it.gramsPerMl == null && it.gramsPerPiece == null }.mapTo(HashSet()) { it.name }

    /** Screens ask for the same few names again and again. */
    private val cache = ConcurrentHashMap<String, Optional<IngredientFact>>()

    /**
     * The best fact for an ingredient as written in a recipe: "lukewarm water", "sifted all-purpose
     * flour", "ground black pepper", "soup-powder". Ignores case, punctuation, plural and
     * preparation words; prefers the most specific name ("brown sugar" before "sugar",
     * "rice flour" is a flour and "coconut milk" is not milk). [extra] wins over the table. Null when unknown.
     */
    fun find(ingredient: String): IngredientFact? {
        if (cache.size >= CACHE_SIZE) cache.clear()
        return cache.getOrPut(ingredient) { Optional.ofNullable(names.find(ingredient)) }.orElse(null)
    }

    /** Whether the cook has taken back an estimate of [ingredient], so that nobody estimates it again. */
    fun isLeftOpen(ingredient: String): Boolean = ingredient.trim().lowercase() in leftOpen

    companion object {
        private const val CACHE_SIZE = 1000

        /** The built-in table. */
        val builtIn: List<IngredientFact> by lazy { PantryTable.entries.map { it.fact } }

        private val builtInNames by lazy {
            NameIndex().apply { for (entry in PantryTable.entries) for (name in entry.names) add(name, entry) }
        }
    }
}

/**
 * Finds an ingredient by what a cook calls it. The main word decides: the nouns of a name have to be the last ones of the
 * text, so "rice flour" is a flour and "peanut butter cookies" are not butter. The longest such name wins, then the one that
 * shares the most preparation words ("cooked rice" before "rice").
 */
private class NameIndex(base: NameIndex? = null) {
    private class Named(val fact: IngredientFact, val anyKind: Boolean)

    /** By the complete name, commas included. */
    private val entries: MutableMap<String, PantryTable.Entry> = HashMap(base?.entries.orEmpty())

    /** By the nouns of the name, then by the preparation words that have to be in the text as well. */
    private val phrases: MutableMap<String, Map<Set<String>, Named>> = HashMap(base?.phrases.orEmpty())

    /** All words of all names; tells a Hebrew prefix ("the", "and") from the first letter of a word. */
    private val vocabulary: MutableSet<String> = HashSet(base?.vocabulary.orEmpty())

    /** [name] may carry the marks of [PantryTable]. An equal name added earlier is replaced. */
    fun add(name: String, entry: PantryTable.Entry) {
        val words = Wording.read(name, vocabulary)
        if (words.all { it == Wording.BREAK }) return
        entries[key(words)] = entry
        vocabulary += words
        if (name.startsWith("=")) return

        val (preparation, nouns) = Wording.mainWordLast(words - setOf(Wording.BREAK)).partition(Wording::isPreparation)
        val named = Named(entry.fact, anyKind = name.startsWith("*"))
        phrases[key(nouns)] = phrases[key(nouns)].orEmpty() + (preparation.toSet() to named)
    }

    /** This index plus [own] facts. Each counts for every name of its ingredient, and for its own name above all others. */
    fun with(own: List<IngredientFact>): NameIndex {
        val index = NameIndex(this)
        // What is added last wins: measurements over estimates, then the first of the list.
        val added = own.map { it.copy(gramsPerMl = it.gramsPerMl.ifSensible(), gramsPerPiece = it.gramsPerPiece.ifSensible()) }
            .filter { it.gramsPerMl != null || it.gramsPerPiece != null }
            .asReversed().sortedBy { it.measured }
            .map(::entryFor)
        for (entry in added) entry.names.forEach { index.add(it, entry) }
        for (entry in added) index.add(entry.names.first(), entry)
        return index
    }

    private fun Double?.ifSensible(): Double? = this?.takeIf { it > 0.0 && it.isFinite() }

    /**
     * The entry for an [own] fact. It takes the place of the table's entry with that name, and what it does not say is
     * filled in from there: who weighed a cup of onions still wants to know what one onion weighs.
     */
    private fun entryFor(own: IngredientFact): PantryTable.Entry {
        fun keyOf(name: String) = key(Wording.read(name, vocabulary))
        val known = entries[keyOf(own.name)] ?: return PantryTable.Entry(listOf(own.name), own)
        val (ownName, otherNames) = known.names.partition { keyOf(it) == keyOf(own.name) }
        val fact = own.copy(
            gramsPerMl = own.gramsPerMl ?: known.fact.gramsPerMl,
            gramsPerPiece = own.gramsPerPiece ?: known.fact.gramsPerPiece,
        )
        return PantryTable.Entry(ownName + otherNames, fact)
    }

    /** Spaces do not count: "corn starch" is cornstarch. */
    private fun key(words: List<String>): String = words.joinToString("")

    fun find(ingredient: String): IngredientFact? {
        val words = Wording.read(ingredient, vocabulary)
        val withoutNumbers = words.filter { it.none(Char::isDigit) } // "5% cottage cheese"
        (entries[key(words)] ?: entries[key(withoutNumbers)])?.let { return it.fact }

        val things = withoutNumbers.splitAt(Wording.AND).map { Description(it.splitAt(Wording.BREAK)) }
        val preparation = things.flatMap { it.preparation }.toSet()
        val found = things.filter { it.main.isNotEmpty() }.map { match(it, preparation) }
        // "Salt and pepper" is neither of them; "carrots and stir" is carrots.
        return found.firstOrNull()?.takeIf { first -> found.all { it == null || it == first } }
    }

    /** Reads "flour, almond" as flour and as almond flour, and takes the more specific one. */
    private fun match(thing: Description, preparation: Set<String>): IngredientFact? {
        val readings = listOf(thing.main) + thing.asides.map { it + thing.main }
        val (length, hit) = readings.mapNotNull { longestName(it, preparation) }.maxByOrNull { it.first } ?: return null
        val unmatched = thing.main.dropLast(length)
        return hit.fact.takeIf { hit.anyKind || !namesAnother(unmatched, preparation, hit.fact) }
    }

    /** The longest name that [words] end with, and the number of its words. */
    private fun longestName(words: List<String>, preparation: Set<String>): Pair<Int, Named>? =
        words.size.downTo(1).firstNotNullOfOrNull { length -> best(words.takeLast(length), preparation)?.let { length to it } }

    private fun best(nouns: List<String>, preparation: Set<String>): Named? =
        phrases[key(nouns)]?.filterKeys { preparation.containsAll(it) }?.maxByOrNull { it.key.size }?.value

    /** Brands and varieties in front of the main word do not matter, but "walnut butter" is not butter. */
    private fun namesAnother(words: List<String>, preparation: Set<String>, fact: IngredientFact): Boolean =
        words.indices.any { from ->
            (from + 1..words.size).any { to -> best(words.subList(from, to), preparation).let { it != null && it.fact != fact } }
        }

    private fun List<String>.splitAt(separator: String): List<List<String>> =
        fold(mutableListOf(mutableListOf<String>())) { parts, word ->
            if (word == separator) parts += mutableListOf<String>() else parts.last() += word
            parts
        }
}

/** What a text says about one thing, taken apart: "flour (almond), finely ground". */
private class Description(parts: List<List<String>>) {
    private val phrases = parts.map { words -> Wording.mainWordLast(words.takeWhile { !Wording.endsName(it) }) }
    private val nouns = phrases.map { it.filterNot(Wording::isPreparation) }.filter { it.isNotEmpty() }

    /** Finely, ground. */
    val preparation: List<String> = phrases.flatten().filter(Wording::isPreparation)

    /** Flour: the first part that names something. */
    val main: List<String> = nouns.firstOrNull().orEmpty()

    /** Almond: the other parts, each of which may belong in front of [main], or all of them: "salt, kosher, Morton". */
    val asides: List<List<String>> = nouns.drop(1).let { it + listOf(it.asReversed().flatten()) }
}

/** Turns the many ways to write an ingredient into one. */
private object Wording {
    /** Stands for any punctuation that separates thoughts. */
    const val BREAK = ","
    const val AND = "and"

    /** Nobody calls an ingredient anything longer. */
    private const val MAX_LENGTH = 200

    private const val BREAKS = ",;:!?()[]{}|•—\n"
    private const val APOSTROPHES = "'’‘ʼ`′\"“”„׳״"

    /** Accents, Hebrew vowel points, text direction. */
    private val MARKS =
        setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK, CharCategory.FORMAT)

    // stem() needs this one to make the others.
    private val IRREGULAR: Map<String, String> =
        PantryWords.IRREGULAR.trim().split('\n').associate { it.substringBefore(" = ") to it.substringAfter(" = ") }
    private val PREPARATION = wordSet(PantryWords.PREPARATION)
    private val NAME_ENDS = wordSet(PantryWords.NAME_ENDS)
    private val SAME: Map<String, List<String>> = PantryWords.SAME.trim().split('\n').flatMap { line ->
        val (usual, others) = line.split(" = ")
        others.split('|').map { stem(it) to usual.split(' ').map(::stem) }
    }.toMap()

    /** Hebrew "and", "the" and "of the" are written together with the next word. */
    private val HEBREW_PREFIXES = listOf("וה" to listOf(AND), "ו" to listOf(AND), "מה" to emptyList(), "ה" to emptyList())

    private const val FINAL_LETTERS = "ךםןףץ"
    private const val ORDINARY_LETTERS = "כמנפצ"

    /**
     * The words of [text] in their usual basic form, with a [BREAK] where the punctuation separates: "Eggs, beaten" = egg , beaten.
     * A Hebrew prefix is recognised when the rest of the word is in the [vocabulary].
     */
    fun read(text: String, vocabulary: Set<String>): List<String> = wordsOf(text).flatMap { word ->
        val form = usualForm(word)
        if (!isHebrew(word) || isKnown(form, vocabulary)) form else withoutPrefix(word, vocabulary) ?: form
    }

    private fun withoutPrefix(word: String, vocabulary: Set<String>): List<String>? =
        HEBREW_PREFIXES.firstNotNullOfOrNull { (prefix, meaning) ->
            val rest = usualForm(word.removePrefix(prefix))
            (meaning + rest).takeIf { word.startsWith(prefix) && isKnown(rest, vocabulary) }
        }

    private fun isKnown(words: List<String>, vocabulary: Set<String>): Boolean =
        words.all { it in vocabulary || it in PREPARATION || it in NAME_ENDS }

    private fun usualForm(word: String): List<String> = stem(word).let { SAME[it] ?: listOf(it) }

    /** [text] cut into lower-case words without accents, vowel points and apostrophes: "Crème brûlée" = creme, brulee. */
    private fun wordsOf(text: String): List<String> {
        val plain = Normalizer.normalize(text.take(MAX_LENGTH), Normalizer.Form.NFKD).lowercase()
        val spaced = buildString(plain.length + 8) {
            plain.forEachIndexed { i, c ->
                when {
                    c.isLetterOrDigit() || c == ' ' -> append(c)
                    c == '&' -> append(" and ")
                    c == '+' -> append(" plus ")
                    c == '/' -> append(if (i > 0 && plain[i - 1].isDigit()) " " else " or ") // 1/2, butter/margarine
                    c in BREAKS -> append(" , ")
                    c in "-–." && plain.getOrElse(i + 1) { ' ' } == ' ' -> append(" , ") // "butter - cold", but not "all-purpose"
                    c !in APOSTROPHES && c.category !in MARKS -> append(' ')
                }
            }
        }
        return joinFreeFrom(spaced.split(' ').filter(String::isNotEmpty))
    }

    /** "gluten free" and "ללא גלוטן" are one word about the thing, not about gluten. */
    private fun joinFreeFrom(words: List<String>): List<String> = words.fold(ArrayList()) { joined, word ->
        val before = joined.lastOrNull()
        val belongsTogether = before != null && before != BREAK && word != BREAK && (word == "free" || before == "ללא")
        if (belongsTogether) joined[joined.lastIndex] = before + word else joined += word
        joined
    }

    /** As in "garlic clove". The main word comes first before "of" ("clove of garlic") and in Hebrew ("קמח אורז", flour [of] rice). */
    fun mainWordLast(words: List<String>): List<String> {
        if (words.firstOrNull { it.first().isLetter() }?.let(::isHebrew) == true) return words.asReversed()
        val of = words.indexOf("of")
        return if (of < 0) words else mainWordLast(words.drop(of + 1)) + words.take(of)
    }

    fun endsName(word: String): Boolean = word in NAME_ENDS

    fun isPreparation(word: String): Boolean =
        word in PREPARATION ||
            (word.length > 3 && word.endsWith("ed") && !word.endsWith("eed")) || // peeled, but not red or seed
            (word.endsWith("ly") && word != "jelly") || // finely
            word.endsWith("less") || // boneless
            word.endsWith("free") || word.startsWith("ללא") // see joinFreeFrom

    private fun wordSet(words: String): Set<String> = words.trim().split(' ', '\n').map(::stem).toSet()

    /** The same text for singular and plural (and gender); not always a real word. */
    private fun stem(word: String): String = IRREGULAR[word] ?: if (isHebrew(word)) hebrewStem(word) else englishStem(word)

    private fun englishStem(word: String): String = when {
        word.length <= 3 || word.endsWith("ss") || word.endsWith("us") -> word
        word.endsWith("ies") -> word.dropLast(3) + "y"
        word.endsWith("ie") -> word.dropLast(2) + "y" // cookie, like cookies
        word.endsWith("oes") || word.endsWith("ches") || word.endsWith("shes") || word.endsWith("xes") || word.endsWith("sses") ->
            word.dropLast(2)
        else -> word.removeSuffix("s")
    }

    private fun hebrewStem(word: String): String {
        val single = word.replace("יי", "י").replace("וו", "ו")
        val ending = listOf("ים", "ות", "ה").firstOrNull { single.endsWith(it) && single.length >= it.length + 3 }
            ?: "ת".takeIf { single.length >= 5 && single.startsWith("מ") && single.endsWith(it) } // מבושלת, like מבושל
            ?: ""
        val stem = single.removeSuffix(ending)
        val final = FINAL_LETTERS.indexOf(stem.last())
        return if (final < 0) stem else stem.dropLast(1) + ORDINARY_LETTERS[final]
    }

    private fun isHebrew(word: String): Boolean = word.firstOrNull() in '\u05D0'..'\u05EA'
}
