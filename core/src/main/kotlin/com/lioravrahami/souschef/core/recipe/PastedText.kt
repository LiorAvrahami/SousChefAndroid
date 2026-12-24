package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.roundToInt

/** Reads recipes copied from web pages, chats and notes. */
internal object PastedText {
    private const val LONGEST_TITLE = 70

    /** What fits on one page in cooking mode. */
    private const val LONGEST_PAGE = 80
    private const val MOST_SENTENCES = 2
    private const val NEARLY_ALL = 0.9

    fun read(text: String): PastedRecipe {
        val lines = clean(text)
        val title = lines.firstOrNull()?.takeIf { startsWithTitle(lines) }
        val parts = sort(if (title == null) lines else lines.drop(1))
        val steps = withSubheadings(parts.method).flatMap { pages(it, isAlone = parts.method.size == 1) }.map(::toStep)
        val getReady = unmeasured(parts.ingredients, steps).map { Step.Text("Get ready: " + RecipeText.bracket(it)) }
        val name = title?.text?.replace(TITLE_PREFIX, "")?.trimEnd(':', ' ')
        return PastedRecipe(name, getReady + steps, parts.notes.joinToString("\n"))
    }

    // ------------------------------------------------------------ lines

    private class Line(
        val text: String,
        val isNumbered: Boolean,
        val isBulleted: Boolean,
        val isHeadline: Boolean,
        val followsBlank: Boolean,
    )

    private val LINE_END = Regex("""\r\n|[\n\r\u0085\u2028\u2029]""")
    private val INVISIBLE = Regex("""[\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF\uFFFC\u00AD]""")
    private val BLANKS = Regex("$GAP+")
    private val HEADLINE = Regex("""^#+$GAP*|^(?:\*\*|__)(?=.*(?:\*\*|__):?$)""")
    private val MARKDOWN = Regex("""\*\*|__|^>$GAP*""")
    private val BULLET = Regex("""^(?:[-\u2212–—*•·‣▪◦●○◆►➤✓✔☐☑□■]|\[[ xX]?\])$GAP*""")

    /** "1.", "2)", "Step 3:", but not the "1.5" or "2 - 3" of an amount. */
    private val NUMBERING = Regex(
        """(?i)^(?:(?:step|שלב)$GAP*[0-9]{1,2}(?:[.):]|$GAP+[-–—])?(?=$GAP)|""" +
            """\(?[0-9]{1,2}(?:[.):](?![0-9])|$GAP[-–—](?=$GAP+[^\s0-9])))$GAP*""",
    )
    private val LONE_NUMBER = Regex("""(?i)(?:(?:step|שלב)$GAP*)?\(?[0-9]{1,2}[.):]?""")

    /** What web pages put around the recipe itself. */
    private val CLUTTER = Regex(
        """(?i)https?://.*|(?:print|share|save|pin|jump to|rate)(?: this)?(?: recipe)?|(?:serves|servings?|yields?|makes|""" +
            """(?:prep(?:aration)?|cook(?:ing)?|bak(?:e|ing)|rest(?:ing)?|chill(?:ing)?|rising|total|active)$GAP+time|""" +
            """ready in|difficulty|course|cuisine|category|calories|author|rating|source|""" +
            """מנות|זמן|דרגת קושי|כשרות|קלוריות)(?!\p{L}).{0,40}""",
    )

    private fun clean(text: String): List<Line> {
        val lines = ArrayList<Line>()
        var followsBlank = false
        for (raw in text.split(LINE_END)) {
            val plain = raw.replace(INVISIBLE, "").replace(BLANKS, " ").trim()
            val line = lineOf(plain, followsBlank)
            if (line != null) lines += line
            followsBlank = plain.isEmpty() || line == null && followsBlank
        }
        return lines
    }

    private fun lineOf(plain: String, followsBlank: Boolean): Line? {
        val marked = plain.replace(HEADLINE, "").replace(MARKDOWN, "").trim()
        // "- [ ] 2 cups flour" has two
        val numbered = marked.replace(BULLET, "").replace(BULLET, "")
        val text = numbered.replace(NUMBERING, "").trim()
        if (text.isEmpty() || LONE_NUMBER.matches(text) || CLUTTER.matches(text)) return null
        val isHeadline = HEADLINE.containsMatchIn(plain)
        return Line(text, isNumbered = text != numbered.trim(), isBulleted = numbered != marked, isHeadline, followsBlank)
    }

    // ------------------------------------------------------------ title

    private val TITLE_PREFIX = Regex("""(?i)^(?:recipe|מתכון)$GAP*:$GAP*""")

    private fun startsWithTitle(lines: List<Line>): Boolean {
        val first = lines[0]
        val next = lines.getOrNull(1) ?: return false
        val isItem = first.isNumbered || first.isBulleted
        if (isItem || first.text.length > LONGEST_TITLE || first.text.last() in ".;," || headingOf(first) != null) return false
        if (ingredientAmounts(first.text).isNotEmpty()) return false
        // In front of a list even "Roast chicken" is a title; elsewhere it may as well be the first step.
        val startsList = next.isNumbered || next.isBulleted || headingOf(next) != null ||
            next.followsBlank && ingredientAmounts(next.text).firstOrNull()?.span?.first == 0
        return first.isHeadline || startsList || !first.text.first().isLowerCase() && !isInstruction(first.text)
    }

    private fun ingredientAmounts(text: String): List<Amount> =
        RecipeText.amounts(listOf(Step.Text(RecipeText.bracket(text)))).filter { it.kind == AmountKind.INGREDIENT }

    private fun isInstruction(text: String): Boolean {
        val words = Words.split(text)
        // "Drizzle of oil", "Dry yeast 7 g"
        if (words.isEmpty() || words.getOrNull(1)?.key in Words.OF || Activities.describesNext(words, 0)) return false
        return words[0].key in Words.ACTIONS || Activities.isOrder(words, 0)
    }

    // ------------------------------------------------------------ sections

    private enum class Section { INGREDIENTS, METHOD, NOTES, OTHER }

    /** "Ingredients" or "Method: mix everything". */
    private class Heading(val section: Section, val content: String)

    private const val CONTENT = """(?:$GAP*:(.*)|$GAP*\(.*\))?"""
    private val HEADINGS = mapOf(
        Section.INGREDIENTS to Regex(
            """(?i)(?:ingredients?|what you(?:'ll| will)? need|you(?:'ll| will) need|מצרכים|מרכיבים|חומרים|רכיבים)$CONTENT""",
        ),
        Section.METHOD to Regex(
            """(?i)(?:method|directions?|instructions?|preparation|procedure|steps|how to(?: make| cook| prepare)?(?: it)?|""" +
                """(?:אופן|דרך|שלבי|הוראות)(?: ה?הכנה)?|הכנה)$CONTENT""",
        ),
        Section.NOTES to Regex("""(?i)(?:(?:recipe )?notes?|tips?|הערות|הערה|טיפים|טיפ)$CONTENT"""),
        Section.OTHER to Regex(
            """(?i)(?:nutrition(?:al)?(?: facts?| info(?:rmation)?| values?)?|equipment|ערכים תזונתיים)$CONTENT""",
        ),
    )

    private fun headingOf(line: Line): Heading? = HEADINGS.firstNotNullOfOrNull { (section, pattern) ->
        pattern.matchEntire(line.text)?.let { Heading(section, it.groupValues[1].trim()) }
    }

    private class Parts(val ingredients: List<String>, val method: List<String>, val notes: List<String>)

    /** Tells ingredients, method and notes apart. Without any headings everything is an instruction. */
    private fun sort(lines: List<Line>): Parts {
        val sections = lines.mapNotNull { headingOf(it)?.section }
        val introduction = ArrayList<String>()
        val content = Section.entries.associateWith { ArrayList<String>() }
        var current: Section? = null
        for (line in lines) {
            val heading = headingOf(line)
            when {
                heading == null -> {
                    if (current == Section.INGREDIENTS && Section.METHOD !in sections && looksLikeMethod(line)) current = Section.METHOD
                    (content[current] ?: introduction) += line.text
                }
                // "Tip: use cold butter" is about itself only.
                heading.section == Section.NOTES && heading.content.isNotEmpty() -> content.getValue(Section.NOTES) += heading.content
                else -> {
                    current = heading.section
                    content.getValue(heading.section) += contentOf(heading)
                }
            }
        }
        val method = content.getValue(Section.METHOD)
        val notes = content.getValue(Section.NOTES)
        return when {
            Section.INGREDIENTS in sections -> Parts(content.getValue(Section.INGREDIENTS).filterNot(::isSubheading), method, notes)
            Section.METHOD in sections -> Parts(introduction.filterNot(::isSubheading), method, notes)
            else -> Parts(emptyList(), introduction, notes)
        }
    }

    /** "Ingredients: flour, milk, 2 eggs" is a list in one line. */
    private fun contentOf(heading: Heading): List<String> {
        val parts = if (heading.section == Section.INGREDIENTS) heading.content.split(',', ';') else listOf(heading.content)
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun looksLikeMethod(line: Line) = line.isNumbered || isInstruction(line.text) || line.text.length > LONGEST_PAGE

    private val FOR_THE = Regex("""(?i)for(?: the)?(?: [\p{L}-]+){1,4}""")

    /** "For the sauce:", "Topping:" */
    private fun isSubheading(text: String) = text.endsWith(':') && Words.split(text).size <= 6 || FOR_THE.matches(text)

    /** A subheading is no step of its own; it introduces the next one. */
    private fun withSubheadings(lines: List<String>): List<String> {
        val result = ArrayList<String>()
        var heading = ""
        for (line in lines) {
            if (isSubheading(line)) {
                heading = line.trimEnd(':') + ": "
            } else {
                result += heading + line
                heading = ""
            }
        }
        return if (heading.isEmpty()) result else result + heading.trim()
    }

    // ------------------------------------------------------------ ingredients

    /** The ingredients whose amounts would be lost because the [method] does not repeat them. */
    private fun unmeasured(ingredients: List<String>, method: List<Step>): List<String> {
        val measured = RecipeText.amounts(method).filter { it.kind == AmountKind.INGREDIENT && it.name.isNotBlank() }
        if (measured.isEmpty()) return ingredients
        return ingredients.filter { line -> ingredientAmounts(line).any { !isUsedUp(it, measured) } }
    }

    /** "200 g sugar" is used up by "100 g sugar" and "the remaining 100 g sugar", but not by "2 tbsp of the sugar". */
    private fun isUsedUp(ingredient: Amount, measured: List<Amount>): Boolean {
        val name = Words.ingredient(ingredient.name)
        val uses = measured.filter { use -> Words.ingredient(use.name).let { it.containsAll(name) || name.containsAll(it) } }
        val parts = uses.map { use -> inUnitOf(ingredient, use) ?: return true }
        return parts.sum() >= NEARLY_ALL * ingredient.value
    }

    /** Null when the units cannot be compared; then the method surely means the same amount in its own way. */
    private fun inUnitOf(ingredient: Amount, use: Amount): Double? {
        val from = Units.parse(use.unit)
        val to = Units.parse(ingredient.unit)
        return if (from != null && to != null) Units.convert(use.value, from, to) else use.value.takeIf { from == to }
    }

    // ------------------------------------------------------------ steps

    private val SENTENCE_GAP = Regex("""(?<=[.!?])$GAP+""")
    private val ABBREVIATED = Regex("""(?i)(?:^|[^\p{L}])(?:tbsp?|tsp|tbs|oz|lbs?|mins?|secs?|hrs?|approx|ca|etc|vs|no|kg|ml|\p{L})\.$""")

    private fun pages(text: String, isAlone: Boolean): List<String> {
        val sentences = sentences(text)
        return if (isAlone || text.length > LONGEST_PAGE || sentences.size > MOST_SENTENCES) sentences else listOf(text)
    }

    private fun sentences(text: String): List<String> = text.split(SENTENCE_GAP).fold(emptyList()) { sentences, part ->
        val last = sentences.lastOrNull()
        when {
            part.isEmpty() -> sentences
            last != null && ABBREVIATED.containsMatchIn(last) && !part.first().isUpperCase() -> sentences.dropLast(1) + "$last $part"
            else -> sentences + part
        }
    }

    private fun toStep(text: String): Step {
        val bracketed = RecipeText.bracket(text)
        return waitOf(bracketed) ?: Step.Text(bracketed)
    }

    private val INTO_THE_TIME =
        Regex("""(?i)(?:$GAP+(?:for|about|around|approximately|at least|another|additional|an|במשך|למשך|ל-?|כ-?))*$GAP*$""")

    /** "Let the batter rest for 30[minutes]" is nothing but a wait; "Cover and rest for 30[minutes]" is work first. */
    private fun waitOf(text: String): Step.Wait? {
        val step = StepText(text)
        val amount = step.amounts.singleOrNull() ?: return null
        val unit = Units.parse(amount.unit)?.takeIf { Naming.kind(amount.unit) == AmountKind.TIME } ?: return null
        val label = text.substring(0, amount.span.first).replace(INTO_THE_TIME, "").trim()
        val words = Words.split(label)
        val isEnd = text.substring(amount.span.last + 1).all { it in ".! " }
        if (!isEnd || words.isEmpty() || words.any { it.detached || it.key == "and" || it.key == "then" }) return null
        val isLeftAlone = words[0].key in Words.LEADS && words[0].key !in Words.GOING_ON
        val justWaits = isLeftAlone || Activities.at(step, amount.span).kind == Activity.Kind.RESTING
        val seconds = (amount.value * unit.toBase).roundToInt()
        return if (justWaits && Activities.isOrder(words, 0) && seconds > 0) Step.Wait(label.capitalized(), seconds) else null
    }
}
