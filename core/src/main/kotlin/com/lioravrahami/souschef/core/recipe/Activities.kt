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

    /** An imperative of a verb that takes time. "the brown rice" and "over medium heat" are none. */
    fun isOrder(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        // Hebrew has a form of its own for orders.
        if (word.isHebrew) return (word.stem in Words.LEADS || Words.verb(word) != null) && !isSecondNoun(words, i)
        return (word.key in Words.LEADS || Words.verb(word) == word.key) && canStartOrder(words, i)
    }

    /** Any imperative, also of what is done in a moment: "put", "take". */
    fun startsJob(words: List<Word>, i: Int): Boolean =
        isOrder(words, i) || words[i].stem in Words.ACTIONS && (words[i].isHebrew || canStartOrder(words, i))

    /** At the beginning of a thought, or behind another order: "cover *and* bake". */
    fun canStartOrder(words: List<Word>, i: Int): Boolean {
        if (i == 0 || words[i].detached) return true
        val followsAnother = words[i - 1].key in Words.ADVERBS || words[i - 1].key in setOf("and", "then", "or")
        return followsAnother && !describesNext(words, i)
    }

    /** "אבקת אפייה" is baking powder and "קמח תופח" is rising flour: behind a noun these are part of its name. */
    private fun isSecondNoun(words: List<Word>, i: Int): Boolean {
        val before = words.getOrNull(i - 1)?.takeIf { !words[i].detached && words[i].key in Words.NOUNS_TOO } ?: return false
        val isOrder = before.stem in Words.LEADS || Words.verb(before) != null || Words.isAction(before)
        return !isOrder && !before.isNumber && before.key !in Words.GLUE
    }

    /** Any form of a verb that cannot be anything else, wherever it stands: "resting", "to cool". */
    private fun isClearVerb(words: List<Word>, i: Int): Boolean {
        val isUnmistakable = words[i].isHebrew || words[i].key !in Words.NOUNS_TOO ||
            words.getOrNull(i - 1)?.key == "to" && !describesNext(words, i)
        return Words.verb(words[i]) != null && isUnmistakable && words.getOrNull(i + 1)?.key !in EQUIPMENT
    }

    private val CONDITIONS = setOf("until", "till", "when", "once", "while", "if", "עד", "כאשר", "אם")

    /** Whether the word at [i] only tells how it is or how it should become: "until golden and crisp", "when the oil is hot". */
    fun isCondition(words: List<Word>, i: Int): Boolean {
        val start = (i downTo 0).firstOrNull { words[it].detached } ?: 0
        return words.subList(start, i).any { it.key in CONDITIONS }
    }

    /** "brown sugar", "warm milk" */
    fun describesNext(words: List<Word>, i: Int): Boolean {
        val next = words.getOrNull(i + 1) ?: return false
        return words[i].key in ADJECTIVES_TOO && !next.detached && next.key !in Words.GLUE
    }

    private fun plain(word: Word): Activity {
        val verb = Words.verb(word).orEmpty()
        return Activity(shortName(verb), (if (word.isHebrew) word.stem else verb).capitalized(), kindOf(verb))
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
        val saysMore = end > i || place == RESTING && words[i].isHebrew
        return if (saysMore) Activity(place.name, phrase(words, i, end), place.kind) else place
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

    // ------------------------------------------------------------ how long or when

    private const val ABOUT =
        """(?:about|around|approximately|approx\.?|roughly|at$GAP+least|up$GAP+to|the|first|another|an?|additional|further)"""
    private val SAYS_WHEN_IN_FRONT = Regex(
        """(?i)(?<!\p{L})(?:every|each|after|last|final|within|per|until|till|at|כל|אחרי|לאחר|תוך)(?:$GAP+$ABOUT)*$GAP*$""",
    )
    private val SAYS_WHEN_BEHIND = Regex("""(?i)^$GAP*(?:later|earlier|ahead|ago|into)(?!\p{L})""")

    /** "2 min less than the package says", "10 min longer than usual", "2 min short of al dente": nobody knows how long that is. */
    private val IS_RELATIVE = Regex(
        """(?i)^$GAP*(?:(?:longer|more|shorter)$GAP+than|less|fewer|shorter|short$GAP+of|shy$GAP+of|פחות|יותר$GAP+מ\p{L}*|""" +
            """under$GAP+(?:the$GAP+)?(?:pack(?:et|age)?|box|recommended|suggested|stated|usual))(?!\p{L})""",
    )
    private val BEFORE = Regex("""(?i)^$GAP*(?:before|after|לפני|אחרי|לאחר)(?!\p{L})""")
    private val BEFORE_THE_END = Regex(
        """(?i)^$GAP*(?:before$GAP+(?:the$GAP+end|(?:it|they)(?:['’]s|['’]re|$GAP+is|$GAP+are)$GAP+(?:done|ready|finished|cooked))|""" +
            """לפני$GAP+(?:ה?סוף|תום|ה?סיום))(?!\p{L})""",
    )
    private val SAYS_HOW_LONG = Regex("""(?i)(?:(?<!\p{L})(?:for|במשך|למשך)(?:$GAP+$ABOUT)*$GAP+(?:כ-?)?|(?<!\p{L})ל-?)$""")

    /** "then bake for", "and another" */
    private val THEN =
        Regex("""(?i)(?<!\p{L})(?:(?:then|ואז)(?!\p{L})|(?:and|ו-?|ועוד)(?:$GAP+(?:for|about|around|another))*$GAP*$)""")
    private val OR_ELSE = Regex(
        """(?i)(?:^|[,(–—-])$GAP*(?:or|או)(?!\p{L}),?(?!$GAP+(?:until|till|when|so|more|longer|less|two|עד$GAP+ש\p{L}*|יותר)(?!\p{L}))[^,;]*$""",
    )
    private val UP_TO = Regex("""(?i)(?:^$GAP*(?:to|[-–—])|(?<!\p{L})(?:up$GAP+to|ו?עד))$GAP*$""")
    private val OR = setOf("or", "או")
    private val BEFORE_IT = setOf("before", "לפני")

    /** "Or chill overnight" is a choice that says by itself how long. */
    private val HOW_LONG = setOf("overnight", "until", "till", "לילה", "ללילה", "עד")

    /**
     * False for times that only say when something happens ("stir every 5 min", "after 5 min", "in the last 5 min", "add it 5 min
     * before the end"), how much longer something takes ("2 min less than the package says"), or how else it could be done ("chill for
     * 1 h or up to 4 h", "on low for 8 h or on high for 4 h").
     */
    fun isDuration(text: StepText, span: IntRange): Boolean = isDuration(text.around(span)) && !isAlternative(text, span)

    /** Whether the time at [span] is another choice next to the one before it, and not the next thing to wait for. */
    private fun isAlternative(text: StepText, span: IntRange): Boolean {
        val between = text.sinceLastTime(span) ?: return false
        if (THEN.containsMatchIn(between) || comesToNextJob(Words.split(between))) return false
        return OR_ELSE.containsMatchIn(between) || UP_TO.containsMatchIn(between)
    }

    /**
     * Whether the words [between] two times lead away from the first one: "or overnight *and bake* for", "*cool* for up to". In "or cover
     * and chill for up to" they do not: the order right behind the "or" is the other choice, and the time says how long that takes.
     */
    private fun comesToNextJob(between: List<Word>): Boolean {
        val or = between.indexOfFirst { it.key in OR }
        if (or < 0) return between.indices.any { startsJob(between, it) }
        val choice = between.drop(or + 1)
        return (1..choice.lastIndex).any { i -> isNextJob(choice, i) && (!startsJob(choice, 0) || choice.take(i).any { it.key in HOW_LONG }) }
    }

    /** "and bake", ", bake", "before baking" */
    private fun isNextJob(words: List<Word>, i: Int): Boolean {
        val word = words[i]
        val before = words[i - 1].key
        if (before in BEFORE_IT) return Words.verb(word) != null || Words.isDoing(word)
        return (before == "and" || word.stem != word.key || word.detached) && startsJob(words, i)
    }

    private fun isDuration(around: Surroundings): Boolean = when {
        SAYS_WHEN_IN_FRONT.containsMatchIn(around.before) || IS_RELATIVE.containsMatchIn(around.after) -> false
        SAYS_WHEN_BEHIND.containsMatchIn(around.after) -> false
        !BEFORE.containsMatchIn(around.after) || SAYS_HOW_LONG.containsMatchIn(around.before) -> true
        else -> !BEFORE_THE_END.containsMatchIn(around.after) && goesOn(Words.split(around.before))
    }

    /**
     * "Chill 2 hours before serving" and "knead 5 min before shaping" are waits. "Add the herbs 5 min before serving" says when, and
     * so does "toss the salad 5 min before serving".
     */
    private fun goesOn(words: List<Word>): Boolean {
        val job = words.indices.lastOrNull { startsJob(words, it) || isClearVerb(words, it) || Words.isDoing(words[it]) }
            ?: return place(words) != null
        val rest = words.drop(job + 1)
        return when {
            words[job].stem in Words.PUTTING -> place(rest) != null
            Words.verb(words[job]) == null -> words[job].stem in Words.LEADS
            kindOf(Words.verb(words[job]).orEmpty()) == Activity.Kind.WORKING -> rest.all { it.key in Words.GLUE }
            else -> true
        }
    }
}

internal fun String.capitalized(): String = replaceFirstChar { it.uppercase() }
