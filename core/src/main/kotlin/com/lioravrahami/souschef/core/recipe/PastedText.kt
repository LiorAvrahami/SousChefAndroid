package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.roundToInt

/** Reads recipes copied from web pages, chats and notes. */
internal object PastedText {
    private const val LONGEST_TITLE = 70

    /** What fits on one page in cooking mode. */
    private const val LONGEST_PAGE = 80
    private const val MOST_SENTENCES = 2
    private val pantry by lazy { Pantry() }

    fun read(text: String): PastedRecipe {
        val lines = clean(withCelsius(text))
        val title = lines.firstOrNull()?.takeIf { startsWithTitle(lines) }
        val parts = sort(if (title == null) lines else lines.drop(1))
        val steps = withSubheadings(parts.method).flatMap { pages(it, isAlone = parts.method.size == 1) }.map(::toStep)
        val getReady = unmeasured(parts.ingredients.map(ListedItem::bracket), steps).map { Step.Text(GetReady.PREFIX + it) }
        val name = title?.text?.replace(TITLE_PREFIX, "")?.trimEnd(':', ' ')
        val isGuess = title != null && !title.isHeadline && !startsList(lines)
        return PastedRecipe(name, getReady + steps, parts.notes.joinToString("\n"), isGuess)
    }

    private const val DEGREES = """$GAP?(?:[°º˚]|degrees?)?$GAP?"""
    private val BOTH_SCALES = Regex("""(?i)([0-9]{3})${DEGREES}F$GAP*[(/]$GAP*([0-9]{2,3})${DEGREES}C(?!\p{L})""")

    /** "350°F (175°C)" is explained only once in most recipes. The page that says "bake at 350°F" needs the °C as well. */
    private fun withCelsius(text: String): String = BOTH_SCALES.findAll(text).toList().fold(text) { known, pair ->
        val (fahrenheit, celsius) = pair.destructured
        known.replace(Regex("""(?i)(?<![0-9])$fahrenheit${DEGREES}F(?!\p{L}|$GAP*[(/])""")) { "${it.value} ($celsius°C)" }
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
            """מנות|זמן|דרגת קושי|כשרות|קלוריות)(?!\p{L}).{0,40}|\((?:serves|makes|yields?|enough|מספיק|יוצא|ל-)(?!\p{L})[^()]*\)""",
    )

    private fun clean(text: String): List<Line> {
        val lines = ArrayList<Line>()
        var followsBlank = false
        for (raw in text.split(LINE_END)) {
            // "| 500 g | flour |" comes from a table.
            val plain = raw.replace(INVISIBLE, "").replace('|', ' ').replace(BLANKS, " ").trim()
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
        if (text.none { it.isLetterOrDigit() } || LONE_NUMBER.matches(text) || CLUTTER.matches(text)) return null
        val isHeadline = HEADLINE.containsMatchIn(plain)
        return Line(text, isNumbered = text != numbered.trim(), isBulleted = numbered != marked, isHeadline, followsBlank)
    }

    // ------------------------------------------------------------ title

    private val TITLE_PREFIX = Regex("""(?i)^(?:recipe|מתכון)$GAP*:$GAP*""")

    private fun startsWithTitle(lines: List<Line>): Boolean {
        val first = lines[0]
        if (lines.size < 2) return false
        val isItem = first.isNumbered || first.isBulleted
        if (isItem || first.text.length > LONGEST_TITLE || first.text.last() in ".;," || headingOf(first) != null) return false
        if (ingredientAmounts(first.text).isNotEmpty()) return false
        // In front of a list even "Roast chicken" is a title; elsewhere it may as well be the first step.
        return first.isHeadline || startsList(lines) || !first.text.first().isLowerCase() && !soundsLikeAStep(first.text)
    }

    private fun startsList(lines: List<Line>): Boolean {
        val next = lines[1]
        return next.isNumbered || next.isBulleted || headingOf(next) != null || next.followsBlank && startsWithAmount(next.text)
    }

    /** "In a large bowl mix the dry things", "Butter the tin", "First, boil the water". */
    private fun soundsLikeAStep(text: String): Boolean {
        val words = Words.split(text)
        val (first, second) = words.getOrNull(0) to words.getOrNull(1)
        return isInstruction(text) || first?.key in STARTS_STEP || first?.key in BUTTERING && second?.key in Words.DETERMINERS ||
            words.indices.any { i -> i > 0 && Activities.startsJob(words, i) && (words[i].isHebrew || words[i].detached) }
    }

    private val STARTS_STEP = Words.ADVERBS + Words.PREPOSITIONS

    /** What is done with the things of these names: "Oil the pan". */
    private val BUTTERING = setOf("butter", "oil", "flour", "salt", "grease", "line", "season", "water", "sugar", "pepper", "dust")

    private fun ingredientAmounts(text: String): List<Amount> =
        RecipeText.amounts(listOf(Step.Text(ListedItem.bracket(text)))).filter { it.kind == AmountKind.INGREDIENT }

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
            """(?i)(?:ingredients?|what you(?:'ll| will)? need|you(?:'ll| will) need|""" +
                """ה?(?:מצרכים|מרכיבים|חומרים|רכיבים)|מה צריך\??)$CONTENT""",
        ),
        Section.METHOD to Regex(
            """(?i)(?:method|directions?|instructions?|preparation|procedure|steps|how to(?: make| cook| prepare)?(?: it)?|""" +
                """(?:אופן|דרך|שלבי|הוראות)(?: ה?הכנה)?|ה?הכנה|(?:מה|איך) (?:עושים|מכינים)\??)$CONTENT""",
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

    /** Tells ingredients, method and notes apart. */
    private fun sort(lines: List<Line>): Parts {
        val sections = lines.mapNotNull { headingOf(it)?.section }
        val introduction = ArrayList<Line>()
        val content = Section.entries.associateWith { ArrayList<String>() }
        var current: Section? = null
        for (line in lines) {
            val heading = headingOf(line)
            when {
                heading == null -> {
                    if (current == Section.INGREDIENTS && Section.METHOD !in sections && looksLikeMethod(line)) current = Section.METHOD
                    content[current]?.add(line.text) ?: introduction.add(line)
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
            Section.METHOD in sections -> Parts(introduction.map { it.text }.filterNot(::isSubheading), method, notes)
            else -> listWithoutHeading(introduction).let { list ->
                Parts(list.map { it.text }.filterNot(::isSubheading), (introduction - list.toSet()).map { it.text }, notes)
            }
        }
    }

    /** Many leave out the word "Ingredients". Some lines with amounts in front of the first instruction are a list all the same. */
    private fun listWithoutHeading(lines: List<Line>): List<Line> {
        val list = lines.takeWhile { startsWithAmount(it.text) && !it.isNumbered || !looksLikeMethod(it) }
            // "A lovely story about my grandmother."
            .dropWhile { it.text.last() in ".!?" }
        val measured = list.count { startsWithAmount(it.text) }
        val isList = measured > 1 && measured * 2 >= list.count { !isSubheading(it.text) }
        return if (isList && list.last() != lines.last()) list else emptyList()
    }

    private fun startsWithAmount(text: String) = ingredientAmounts(text).firstOrNull()?.span?.first == 0

    /** "Ingredients: flour, milk, 2 eggs" is a list in one line. */
    private fun contentOf(heading: Heading): List<String> {
        val parts = if (heading.section == Section.INGREDIENTS) heading.content.split(',', ';') else listOf(heading.content)
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun looksLikeMethod(line: Line) =
        line.isNumbered || line.text.length > LONGEST_PAGE || isInstruction(line.text) || comesToInstruction(line.text)

    /** "In a large bowl, mix flour and salt.", but not "Butter, cut into cubes". Hebrew orders cannot be mistaken. */
    private fun comesToInstruction(text: String): Boolean {
        val words = Words.split(text)
        val hasOrder = words.indices.any { Activities.startsJob(words, it) && (words[it].isHebrew || text.endsWith('.')) }
        return hasOrder && !startsWithAmount(text)
    }

    private val FOR_THE = Regex("""(?i)for(?: the)?(?: [\p{L}-]+){1,4}""")
    private val PART = Regex(
        """(?i)(?:the )?(?:dough|pastry|crust|base|batter|filling|topping|sauce|dressing|marinade|frosting|icing|glaze|garnish)|""" +
            """ל?(?:בצק|בלילה|מילוי|מלית|ציפוי|רוטב|קרם|סירופ|מרינדה|קישוט|הגשה|הברשה)""",
    )

    /** "For the sauce:", "Topping" */
    private fun isSubheading(text: String) =
        text.endsWith(':') && Words.split(text).size <= 6 || FOR_THE.matches(text) || PART.matches(text)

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

    /**
     * The lines of the list that say more than the [method] repeats. In doubt a line stays: seeing an amount twice is better than
     * not seeing it at all.
     */
    private fun unmeasured(lines: List<String>, method: List<Step>): List<String> {
        val measured = RecipeText.amounts(method).filter { it.kind == AmountKind.INGREDIENT && it.name.isNotBlank() }
        if (measured.isEmpty()) return lines
        val texts = method.withIndex().mapNotNull { (i, step) -> (step as? Step.Text)?.let { i to StepText(it.text) } }.toMap()
        val said = Words.content(texts.values.joinToString("\n") { it.text })
        val items = lines.map { ListedItem.read(it, start = 0, RecipeText.amounts(listOf(Step.Text(it)))) }
        val list = IngredientList(items.flatten(), texts, measured, pantry)
        // Butter for the dough and butter for the filling stay together, or one would be taken for the other.
        val usedUp = items.flatten().filterIndexed { i, _ -> list.twinsOf(i).all(list::isUsedUp) }.toSet()
        return lines.filterIndexed { i, line ->
            val isRepeated = if (items[i].any { it.amount != null }) usedUp.containsAll(items[i]) else said.containsAll(Words.content(line))
            !isRepeated
        }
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

    /** "Let the batter rest for 30[minutes]" is nothing but a wait; "Cover and rest for 30[minutes]" is work first. */
    private fun waitOf(text: String): Step.Wait? {
        val step = StepText(text)
        val amount = step.amounts.singleOrNull() ?: return null
        val unit = Units.parse(amount.unit)?.takeIf { Naming.kind(amount.unit) == AmountKind.TIME } ?: return null
        val label = WaitLabels.withoutTime(text.substring(0, amount.span.first))
        val words = Words.split(label)
        val isEnd = text.substring(amount.span.last + 1).all { it in ".! " }
        if (!isEnd || words.isEmpty() || words.any { it.detached || it.key == "and" || it.key == "then" }) return null
        val isLeftAlone = words[0].key in Words.LEADS && words[0].key !in Words.GOING_ON
        val justWaits = isLeftAlone || Activities.at(step, amount.span).kind == Activity.Kind.RESTING
        val seconds = (amount.value * unit.toBase).roundToInt()
        return if (justWaits && Activities.isOrder(words, 0) && seconds > 0) Step.Wait(label.capitalized(), seconds) else null
    }
}
