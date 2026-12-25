package com.lioravrahami.souschef.core.recipe

/** One thing on a list of ingredients. */
internal class ListedItem(
    /** Null for "pinch of salt" and "oil for frying". */
    val amount: Amount?,
    val name: String,
    /** "a pinch", when that is all the list says. */
    val quantity: String = "",
    /** Where the line describes it: "3[] ripe bananas, mashed". Null when the line is about several things. */
    val description: IntRange? = null,
) {
    companion object {
        private const val ONE_IN_HEBREW =
            "שקית|שקיק|חבילה|חבילת|קופסה|קופסת|קופסא|פחית|גביע|מיכל|קרטון|בקבוק|צנצנת|כיכר|צרור|ראש|שן|פרוסת|קוביית|טבלת|חתיכת|בלוק|מקל|ענף"

        private val ONE_OF_IT = Regex(
            """(?i)^(?:(?:small|large|big|good|generous|\p{L}+-sized)$GAP+)?(?:${(Words.PORTIONS + Words.MEASURES).joinToString("|")}|""" +
                """cup|tablespoon|teaspoon|pint|pound|lit(?:er|re)|kilo)$GAP+of$GAP|^(?:$ONE_IN_HEBREW)$GAP+\p{L}""",
        )

        /** The [line] of a list with its amount in brackets. "Can of beans" and "שקית אבקת אפייה" mean one of it there. */
        fun bracket(line: String): String {
            val bracketed = RecipeText.bracket(line)
            return if (bracketed == line && ONE_OF_IT.containsMatchIn(line)) RecipeText.bracket("1 ${line.uncapitalized()}") else bracketed
        }

        /** "1 (400[g]) can tomatoes": the first number is no amount, so it would stay the same in a double batch. */
        private val COUNT = Regex("""^$GAP*[0-9]+$GAP+(?=[(\p{L}])""")

        /** Everything in the [line] behind [start]; [amounts] are the amounts in it. */
        fun read(line: String, start: Int, amounts: List<Amount>): List<ListedItem> {
            val measured = Instruction(StepText(line), amounts) { it.value }.ingredients
            if (measured.isEmpty()) return readWithoutNumber(line, start until line.length)
            val count = COUNT.find(line.substring(start))?.value.orEmpty()
            val description = (start + count.length until line.length).takeIf { measured.size == 1 }
            return measured.map { ListedItem(it, it.name, description = description) }
        }

        private const val ROUGHLY = "pinch|dash|handful|splash|drizzle|drop|knob|bit|glug|dollop|sprinkle|sprinkling|few|little"
        private val QUANTITY = Regex(
            """(?i)^$GAP*((?:an?$GAP+)?(?:(?:small|large|big|good|generous)$GAP+)?(?:$ROUGHLY)(?:e?s)?|some|""" +
                """קורט|קמצוץ|חופן|מעט|קצת|כמה)$GAP+(?:of$GAP+)?(?=\p{L})""",
        )
        private val NOTE = Regex("""[,(]""")
        private val AND = Regex("""$GAP+(?:and|&|\+)$GAP+|$GAP+ו(?!ניל)(?=\p{L})""")

        /** "Pinch of salt", "salt and pepper, to taste" */
        private fun readWithoutNumber(line: String, whole: IntRange): List<ListedItem> {
            val quantity = QUANTITY.find(line.substring(whole))
            val start = whole.first + (quantity?.let { it.range.last + 1 } ?: 0)
            val end = NOTE.find(line, start)?.range?.first ?: line.length
            val names = line.substring(start, end).split(AND).map(::nameIn).filter { it.isNotEmpty() }
            val description = (start until line.length).takeIf { names.size == 1 }
            return names.map { ListedItem(amount = null, it, quantity?.groupValues?.get(1)?.let(::inWords).orEmpty(), description) }
        }

        /** "oil" in "oil for frying" */
        private fun nameIn(text: String): String = Words.split(text).dropWhile(Naming::isSkipped)
            .let { it.subList(0, Naming.nameEnd(it, 0)) }.joinToString(" ") { it.text }

        private val WITHOUT_ARTICLE = Regex("""(?:small|large|big|good|generous|$ROUGHLY).*""")

        /** "Pinch" -> "a pinch" */
        private fun inWords(quantity: String): String = quantity.lowercase().let { if (WITHOUT_ARTICLE.matches(it)) "a $it" else it }
    }
}
