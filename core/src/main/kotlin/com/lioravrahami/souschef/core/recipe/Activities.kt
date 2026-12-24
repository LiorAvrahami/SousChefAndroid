package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.Units

/** What goes on during a time or at a temperature, as far as the sentence tells. */
internal class Activity(
    /** One word: "bake", "rise". Blank when unknown. */
    val name: String,
    /** For the timer page: "Bake the cake", "Let the dough rise". Never blank. */
    val label: String,
    val kind: Kind,
    /** What it is done to: "milk" in "Heat the milk". Blank when the sentence does not say. */
    val thing: String = "",
) {
    enum class Kind { HEATING, RESTING, WORKING, UNKNOWN }
}

/** Finds out what a time in a recipe is for. */
internal object Activities {
    private val UNKNOWN = Activity("", "Wait", Activity.Kind.UNKNOWN)
    private val BAKING = Activity("bake", "Bake", Activity.Kind.HEATING)
    private val RESTING = Activity("rest", "Wait", Activity.Kind.RESTING)

    /** "Put it in the oven for 20 min" names no verb worth showing, but the place says it all. */
    private val PLACES: Map<String, Activity> = listOf(
        Activity("oven", "Oven", Activity.Kind.HEATING) to "oven",
        Activity("pan", "Pan", Activity.Kind.HEATING) to "pan skillet wok",
        Activity("pot", "Pot", Activity.Kind.HEATING) to "pot saucepan casserole",
        Activity("air fryer", "Air fryer", Activity.Kind.HEATING) to "fryer airfryer",
        Activity("cooker", "Cooker", Activity.Kind.HEATING) to "cooker",
        Activity("fridge", "Fridge", Activity.Kind.RESTING) to "fridge refrigerator",
        Activity("freezer", "Freezer", Activity.Kind.RESTING) to "freezer",
        Activity("oven", "תנור", Activity.Kind.HEATING) to "תנור בתנור לתנור התנור",
        Activity("microwave", "מיקרוגל", Activity.Kind.HEATING) to "מיקרוגל במיקרוגל למיקרוגל",
        Activity("pan", "מחבת", Activity.Kind.HEATING) to "מחבת במחבת למחבת",
        Activity("pot", "סיר", Activity.Kind.HEATING) to "סיר בסיר לסיר",
        Activity("fridge", "מקרר", Activity.Kind.RESTING) to "מקרר במקרר למקרר",
        Activity("freezer", "מקפיא", Activity.Kind.RESTING) to "מקפיא במקפיא למקפיא",
    ).flatMap { (place, words) -> words.split(' ').map { it to place } }.toMap()

    /** "Rest" is what all of these come down to. */
    private val JUST_WAITING = setOf("stand", "sit", "settle", "relax")

    /** Adjectives as well: "and brown sugar" is no order, "and brown the meat" is. */
    private val ADJECTIVES_TOO = setOf("brown", "dry", "cool", "warm", "cream")

    /** "a baking tray" is not baking. */
    private val EQUIPMENT = setOf("powder", "soda", "tray", "sheet", "paper", "dish", "bowl", "board", "pin", "water")

    private const val COOLEST_OVEN = 100.0
    private const val LONGEST_OBJECT = 3
    private const val LONGEST_LEAD = 5

    /**
     * What the time or temperature at [span] of [text] belongs to. Usually the last order given before it
     * ("Add the onions and *fry* for 5 min"), else something behind it ("15 min in the *microwave*"),
     * else what the sentences before were about.
     */
    fun at(text: StepText, span: IntRange): Activity {
        val around = text.around(span)
        val before = Words.split(around.before)
        // "Simmer for 30 min, stirring every 5 min"
        if (!isDuration(around)) before.indices.lastOrNull { isClearVerb(before, it) }?.let { return plain(before[it]) }
        return find(before, Words.split(around.after))
            ?: find(Words.split(around.earlier), emptyList())
            ?: Naming.nounBefore(before).takeIf { it.isNotBlank() }?.let { Activity(it, it.capitalized(), Activity.Kind.UNKNOWN) }
            ?: if (text.amounts.any(::isOvenHeat)) BAKING else UNKNOWN
    }

    /** "20 min at 180 °C" */
    private fun isOvenHeat(amount: WrittenAmount): Boolean {
        val unit = Units.parse(amount.unit)?.takeIf { it.dimension == Dimension.TEMPERATURE } ?: return false
        return Units.toCelsius(amount.value, unit) >= COOLEST_OVEN
    }

    /** What a whole text ("Let the dough rise") is about. */
    fun of(text: String): Activity = at(StepText(text), text.length until text.length)

    /** The first kitchen equipment in [words]. */
    fun place(words: List<Word>): Activity? = words.firstNotNullOfOrNull { PLACES[it.key] }

    /** The oven the last order of [words] is about, even if something else stands in it: "Preheat the oven with the pot in it". */
    fun oven(words: List<Word>): Activity? =
        place(words.drop(words.indices.lastOrNull { isOrder(words, it) } ?: 0).filter { PLACES[it.key]?.name == "oven" })

    private fun find(before: List<Word>, after: List<Word>): Activity? {
        // "For 10 min, stir" goes on behind the comma; in "Pasta 10 min, drain" that is the next job.
        val behind = if (before.all { it.key in Words.GLUE }) after else after.takeWhile { !it.detached }
        return nearest(before, before.indices.reversed()) ?: nearest(behind, behind.indices)
    }

    /** What [words] are about, looked through in the given order: an order, else any verb, else a place. */
    private fun nearest(words: List<Word>, order: IntProgression): Activity? =
        order.firstOrNull { isOrder(words, it) }?.let { follow(words, it) }
            ?: order.firstOrNull { isClearVerb(words, it) }?.let { plain(words[it]) }
            ?: place(order.map { words[it] })

    /** An imperative: a plain verb where an order can start. "the brown rice" and "over medium heat" are none. */
    fun isOrder(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        // Hebrew has a form of its own for orders.
        if (word.isHebrew) return word.stem in Words.LEADS || Words.verb(word) != null
        if (word.key !in Words.LEADS && Words.verb(word) != word.key) return false
        if (i == 0 || word.detached) return true
        val followsAnother = words[i - 1].key in Words.ADVERBS || words[i - 1].key in setOf("and", "then", "or")
        return followsAnother && !describesNext(words, i)
    }

    /** Any form of a verb that cannot be anything else, wherever it stands: "resting", "to cool". */
    private fun isClearVerb(words: List<Word>, i: Int): Boolean {
        val isUnmistakable = words[i].key !in Words.NOUNS_TOO || words.getOrNull(i - 1)?.key == "to" && !describesNext(words, i)
        return Words.verb(words[i]) != null && isUnmistakable && words.getOrNull(i + 1)?.key !in EQUIPMENT
    }

    /** "brown sugar", "warm milk" */
    fun describesNext(words: List<Word>, i: Int): Boolean {
        val next = words.getOrNull(i + 1) ?: return false
        return words[i].key in ADJECTIVES_TOO && !next.detached && next.key !in Words.GLUE
    }

    private fun plain(word: Word): Activity {
        val verb = Words.verb(word).orEmpty()
        return Activity(shortName(verb), verb.capitalized(), kindOf(verb))
    }

    /** The order at [i] with its object: "Bake the cake", "Let the dough rise", "Set aside". */
    private fun follow(words: List<Word>, i: Int): Activity {
        if (words.getOrNull(i + 1)?.key == "aside") return Activity("rest", phrase(words, i, i + 1), Activity.Kind.RESTING)
        if (words[i].stem in Words.LEADS) return followLead(words, i)
        val verb = Words.verb(words[i]).orEmpty()
        val end = objectEnd(words, i)
        return Activity(shortName(verb), phrase(words, i, end), kindOf(verb), thing(words, i + 1, end))
    }

    private fun followLead(words: List<Word>, i: Int): Activity {
        val inner = (i + 1..minOf(i + LONGEST_LEAD, words.lastIndex))
            .takeWhile { !words[it].detached && (words[it].key == "to" || words[it].key !in Words.PREPOSITIONS) }
            .lastOrNull { Words.verb(words[it]) != null }
        if (inner != null) {
            val verb = Words.verb(words[inner]).orEmpty()
            return Activity(shortName(verb), phrase(words, i, inner), kindOf(verb), thing(words, i + 1, inner - 1))
        }
        // "Leave the bread in the oven", "leave for 5 min", "continue for 5 min"
        val end = objectEnd(words, i)
        val place = place(words.drop(end + 1)) ?: if (words[i].key in Words.GOING_ON) UNKNOWN else RESTING
        return if (end > i) Activity(place.name, phrase(words, i, end), place.kind) else place
    }

    /** Last word of the object of the verb at [i]; [i] itself if there is none or it is too long for a label. */
    private fun objectEnd(words: List<Word>, i: Int): Int {
        var end = i
        while (end < words.lastIndex && continuesObject(words[end + 1])) end++
        val length = words.subList(i + 1, end + 1).count { it.key !in Words.DETERMINERS && it.key !in Words.OF }
        return if (length in 1..LONGEST_OBJECT) end else i
    }

    private fun continuesObject(word: Word): Boolean = when {
        word.detached && !word.followsAmount || word.isNumber || word.key in Words.PREPARATION -> false
        else -> word.key in Words.DETERMINERS || word.key !in Words.NOT_IN_NAMES
    }

    private fun phrase(words: List<Word>, from: Int, to: Int): String {
        val first = if (words[from].isHebrew) words[from].stem else words[from].text
        return (listOf(first) + words.subList(from + 1, to + 1).filter { !isLooseOf(it) }.map { it.text }).joinToString(" ").capitalized()
    }

    private fun thing(words: List<Word>, from: Int, to: Int) = words.subList(from, maxOf(from, to + 1))
        .filter { it.key !in Words.DETERMINERS && it.key != "to" && !isLooseOf(it) }.joinToString(" ") { it.text }

    /** The "of" of "Fry 200[g] of onions". */
    private fun isLooseOf(word: Word) = word.key in Words.OF && word.followsAmount

    private fun shortName(verb: String) = if (verb in JUST_WAITING) "rest" else verb

    private fun kindOf(verb: String) = when (verb) {
        in Words.HEATING -> Activity.Kind.HEATING
        in Words.RESTING -> Activity.Kind.RESTING
        else -> Activity.Kind.WORKING
    }

    private val SAYS_WHEN_BEFORE = Regex(
        """(?i)(?<!\p{L})(?:every|each|after|last|final|within|per|כל|אחרי|לאחר|תוך)""" +
            """(?:$GAP+(?:about|around|approximately|approx\.?|roughly|the|first|another))*$GAP*$""",
    )
    private val SAYS_WHEN_AFTER = Regex("""(?i)^$GAP*(?:before|later|earlier|ahead|ago|into|לפני)(?!\p{L})""")

    /**
     * False for times that only say when something happens: "stir every 5 min", "after 5 min",
     * "in the last 5 min", "5 min before the end".
     */
    fun isDuration(text: StepText, span: IntRange): Boolean = isDuration(text.around(span))

    private fun isDuration(around: Surroundings) =
        !SAYS_WHEN_BEFORE.containsMatchIn(around.before) && !SAYS_WHEN_AFTER.containsMatchIn(around.after)
}

internal fun String.capitalized(): String = replaceFirstChar { it.uppercase() }
