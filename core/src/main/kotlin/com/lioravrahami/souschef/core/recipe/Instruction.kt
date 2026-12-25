package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind

/**
 * One text step in cooking mode: decides which amounts get a card of their own, and rewrites the
 * sentence without them so that it still sounds like something a person would say.
 *
 * @param shown the amount the cook will see (this run, this batch).
 */
internal class Instruction(private val text: StepText, private val amounts: List<Amount>, private val shown: (Amount) -> Double) {
    private enum class Place {
        /** Stays in the sentence and has no card: times, temperatures, sizes, amounts of nobody knows what. */
        SENTENCE,

        /** Gets a card and leaves the sentence. */
        CARD,

        /** Gets a card, but the sentence needs it as well: "another 100 g flour". */
        BOTH,
    }

    /** One for each of [amounts]. */
    private val places: List<Place> = amounts.fold(emptyList()) { places, amount -> places + placeOf(amount, places.lastOrNull()) }

    /** The amounts to show as cards. */
    val ingredients: List<Amount> = amounts.filterIndexed { i, _ -> places[i] != Place.SENTENCE }

    private fun placeOf(amount: Amount, previous: Place?): Place {
        val around = text.around(checkNotNull(amount.span))
        return when {
            !isIngredient(amount, around) -> Place.SENTENCE
            // A card alone would say "do this once".
            PerPiece.isPerPiece(amount.unit, around) -> if (PerPiece.isForEach(around)) Place.BOTH else Place.SENTENCE
            // "1[cup] and 2[tbsp] of water" stays together.
            previous != null && previous != Place.CARD && JOINT.containsMatchIn(around.before) -> Place.BOTH
            isMissed(amount, around) -> Place.BOTH
            else -> Place.CARD
        }
    }

    private fun isIngredient(amount: Amount, around: Surroundings) = amount.kind == AmountKind.INGREDIENT &&
        amount.name.isNotBlank() && !Naming.isSize(amount.unit) && !isResult(amount, around)

    /** "Cut into 4[] pieces", "bake in 2[] batches": a count, but not of anything to get out of the cupboard. */
    private fun isResult(amount: Amount, around: Surroundings): Boolean {
        if (!isCount(amount) && amount.unit.lowercase().let(Words::singular) !in Naming.SHARES) return false
        val counted = Words.split("${amount.unit} ${around.after}")
        return RESULT.containsMatchIn(around.before) ||
            INTO.containsMatchIn(around.before) && !Naming.goesIn(Words.split(around.before), counted)
    }

    private fun isCount(amount: Amount) = amount.unit.isEmpty() || Naming.isThing(amount.unit)

    /** Whether the sentence would sound odd or say something else without the number. */
    private fun isMissed(amount: Amount, around: Surroundings): Boolean {
        val isSinglePiece = isCount(amount) && amount.value <= 1 && shown(amount) <= 1
        if (isSinglePiece || isCount(amount) && isBarePortion(amount.name)) return true
        // "salt (about 1[tsp])": the whole note can go
        if (NOTE_START.containsMatchIn(around.before) && NOTE_END.containsMatchIn(around.after)) return false
        if (NEEDS_NUMBER_BEFORE.containsMatchIn(around.before) || NEEDS_NUMBER_AFTER.containsMatchIn(around.after)) return true
        // "the flour (200[g])", "water 2[cups]": the name came first, so the sentence must be able to go on behind it.
        val isNamedAfter = Words.split(around.after).takeWhile { !it.detached }.any { it.text == amount.name.substringBefore(' ') }
        return !isNamedAfter && !Naming.isThing(amount.unit) && !GOES_ON.containsMatchIn(around.after)
    }

    /** "Add 2 cloves garlic" cannot do without its number, "add cloves of garlic" can. */
    private fun isBarePortion(name: String): Boolean {
        val words = Words.split(name)
        return words.size > 1 && Naming.isPortion(words[0]) && words[1].key !in Words.OF
    }

    /** The sentence without the amounts that have moved to cards; [render] draws the ones that stay. */
    fun pieces(render: (Amount) -> TextPiece): List<TextPiece> {
        // Copied rich text may contain the mark itself, where a picture was.
        val sentence = StringBuilder(text.text.replace(AMOUNT_MARK, ' ').replace(MOVED, ' '))
        for ((amount, place) in amounts.zip(places).asReversed()) {
            val span = checkNotNull(amount.span)
            sentence.setRange(span.first, span.last + 1, if (place == Place.CARD) hole(amount) else "$AMOUNT_MARK")
        }
        val words = tidy(sentence.toString()).capitalized().split(AMOUNT_MARK).map { TextPiece(it) }
        val numbers = amounts.filterIndexed { i, _ -> places[i] != Place.CARD }.map(render)
        return words.zip(numbers + TextPiece("")) { text, number -> listOf(text, number) }.flatten().filter { it.text.isNotEmpty() }
    }

    companion object {
        /** Stands where an amount was taken out. */
        private const val MOVED = '\uE000'

        /** What an [amount] leaves behind when it is taken out; [tidy] closes the hole. */
        fun hole(amount: Amount): String = if (Naming.isThing(amount.unit)) "$MOVED ${amount.unit}" else "$MOVED"

        private val RESULT = Regex("""(?i)(?<!\p{L})(?:by|for|serves?|makes?|yields?)$GAP+$""")
        private val INTO = Regex("""(?i)(?<!\p{L})(?:(?:in|into|to)$GAP+|[לב]-?$GAP*)$""")
        private val JOINT = Regex("""(?i)$AMOUNT_MARK$GAP*(?:and|or|to|plus|\+|&|,|/|-|–|—|או|ו-?|עד)?$GAP*$""")
        private val NEEDS_NUMBER_BEFORE = Regex(
            """(?i)(?<!\p{L})(?:another|about|around|approximately|approx\.?|roughly|nearly|almost|exactly|only|just|least|most|than|""" +
                """up to|total of|extra|additional|further|first|last|next|second|per|every|each|x|עוד|בערך|רק|לפחות|עד|כ-?)$GAP*$|""" +
                """[0-9$AMOUNT_MARK]$GAP*[-–—]?$GAP*$|[0-9$AMOUNT_MARK]$GAP+(?:to|or)$GAP+$|[/×~≈<>]$GAP*$""",
        )
        private val NEEDS_NUMBER_AFTER = Regex(
            """(?i)^$GAP*(?:\(|(?:of$GAP+(?:the|this|that|these|those|your|it|them|each)|each|at a time)(?!\p{L})|""" +
                """(?:or|to|-|–|—|/)$GAP*[0-9$AMOUNT_MARK]|${Naming.FROM_THE})""",
        )
        private val GOES_ON = Regex("""(?i)^$GAP*(?:$|[,.;:!?)]|(?:and|then|or|to|into|in|with|until|on|over)(?!\p{L}))""")

        private const val NOTE_FILLING = """(?:$GAP|about|around|approximately|approx\.?|roughly|ca\.?|total|in total|or so|~|≈)*"""
        private val NOTE_START = Regex("""(?i)\($NOTE_FILLING$""")
        private val NOTE_END = Regex("""(?i)^$NOTE_FILLING\)""")
        private val EMPTY_NOTE = Regex("""(?i)$GAP*\($NOTE_FILLING$MOVED$NOTE_FILLING\)""")
        private val HEBREW_PREFIX = Regex("""(?<=[\u05D0-\u05EA])-$MOVED$GAP*""")
        private val SEPARATOR = Regex("""$GAP*[:–—-]$GAP*$MOVED(?=$GAP*(?:[,.;)]|$))|$GAP*,$GAP*$MOVED$GAP*$""")
        private val SENTENCE_START = Regex("""(^|[.!?\n]$GAP*)$MOVED$GAP*(?:(?:of|של)$GAP+)?(\p{L})""")
        private val ARTICLE = Regex("""(?i)(?<!\p{L})(a)n?($GAP+)$MOVED$GAP*(?:of$GAP+)?(\p{L})""")
        private val GONE = Regex("""$MOVED$GAP*(?:(?:of|של)$GAP+)?""")
        private val GAP_BEFORE_PUNCTUATION = Regex("""$GAP+(?=[,.;:!?)])""")
        private val PUNCTUATION_IN_FRONT = Regex("""(?<=\()[\s,;:]+""")
        private val DOUBLE_GAP = Regex("""[ \t\u00A0]{2,}""")
        private val LOOSE_START = Regex("""^[\s,;:.–—-]+""")
        private val LOOSE_END = Regex("""[\s,:–—-]+$""")

        /** Closes the holes the amounts left. A sentence that lost nothing stays exactly as the cook wrote it. */
        fun tidy(sentence: String): String {
            if (MOVED !in sentence) return sentence
            return sentence
                .replace(EMPTY_NOTE, "")
                .replace(HEBREW_PREFIX, "")
                .replace(SEPARATOR, "")
                .replace(SENTENCE_START) { it.groupValues[1] + it.groupValues[2].uppercase() }
                .replace(ARTICLE) { match ->
                    val (a, gap, letter) = match.destructured
                    a + (if (letter.lowercase() in "aeiou") "n" else "") + gap + letter
                }
                .replace(GONE, "")
                .replace(GAP_BEFORE_PUNCTUATION, "")
                .replace(PUNCTUATION_IN_FRONT, "")
                .replace(DOUBLE_GAP, " ")
                .replace(LOOSE_START, "")
                .replace(LOOSE_END, "")
        }
    }
}
