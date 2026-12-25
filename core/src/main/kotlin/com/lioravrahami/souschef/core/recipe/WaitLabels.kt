package com.lioravrahami.souschef.core.recipe

/**
 * What the timers of one step are called. The first one is called after what goes on: "Bake". But the alarm of a timer announces
 * the next one, so that has to say what the cook must do first: "Lower to 200 °C, take the lid off and bake".
 */
internal object WaitLabels {
    /**
     * The label of a later wait.
     *
     * @param between what is written between the time before and this one.
     * @param behind the rest of the sentence.
     * @param activity what goes on meanwhile, as far as [Activities] can tell.
     */
    fun next(between: String, behind: String, activity: Activity): String {
        val last = lastThought(between)
        return job(between)
            ?: jobBehindBefore(between)
            ?: (way(last) ?: way(behind))?.let { "${activity.label} $it" }
            ?: thing(last)?.let { "${activity.label.substringBefore(' ')} $it" }
            ?: activity.label
    }

    /** "Lower to 200 °C, take off the lid and bake" in " with the lid on, then lower to 200 °C, take off the lid and bake for another ". */
    private fun job(between: String): String? {
        val words = Words.split(between)
        // "or chill overnight and grill for": what stands behind "or" was another way to do the job before.
        fun isChoice(i: Int) = words.getOrNull(i - 1)?.key in setOf("or", "או")
        val order = words.indices.firstOrNull { !Activities.isCondition(words, it) && !isChoice(it) && Activities.startsJob(words, it) } ?: return null
        val first = words[beginning(words, order)]
        val and = first.key.length - first.stem.length
        return withoutTime(between.substring(first.start + and)).replace('\n', ' ').capitalized().ifEmpty { null }
    }

    /** "Bake" in " or overnight before baking for " */
    private fun jobBehindBefore(between: String): String? {
        val behind = Words.split(between).dropWhile { it.key != "before" && it.key != "לפני" }
        val job = behind.lastOrNull { Words.verb(it) != null } ?: return null
        return (if (job.isHebrew) job.stem else Words.verb(job))?.capitalized()
    }

    /**
     * Where the thought with the [order] begins, in case it starts with a verb nobody told the app about: "punch down and let rise".
     * What stands directly behind the time is about the wait before: "for 5 min with the lid on and ...".
     */
    private fun beginning(words: List<Word>, order: Int): Int {
        val start = (order downTo 0).firstOrNull { words[it].detached || it > 0 && words[it - 1].key == "then" } ?: return order
        val first = (start..order).first { it == order || words[it].key !in CONNECTING }
        return if (words[first].key in Words.PREPOSITIONS) order else first
    }

    private val CONNECTING = setOf("and", "then", "or", "ו", "ואז")

    // ------------------------------------------------------------ the same in another way

    private val WAYS =
        "with without on in at over under by inside until covered uncovered עם בלי ללא על עד".split(' ').toSet()

    private val BREAK = Regex("""[,;:()\n]|\.(?=$GAP|$)""")

    /** "on low for " in " on high and then on low for ". What stands before the last "and" is about the wait before. */
    private fun lastThought(between: String): String {
        val and = Words.split(between).lastOrNull { it.key in CONNECTING || it.stem != it.key }
        val behindAnd = if (and == null) 0 else and.start + if (and.key in CONNECTING) and.text.length else 1
        val start = maxOf(behindAnd, BREAK.findAll(between).lastOrNull()?.let { it.range.last + 1 } ?: 0)
        return if (start > 0) between.substring(start) else ""
    }

    /** "without the lid" in " without the lid, turning once" */
    private fun way(text: String): String? = thought(text) { it.key in WAYS || it.isHebrew && it.key.startsWith("ב") }

    /** "Boil the potatoes for 20 min and the beans for 5 min" */
    private fun thing(text: String): String? = thought(text) { it.key in Words.DETERMINERS }

    /** The beginning of [text] up to the first comma or "and", if its first word is right. */
    private fun thought(text: String, begins: (Word) -> Boolean): String? {
        val thought = text.substring(0, BREAK.find(text)?.range?.first ?: text.length)
        val words = Words.split(thought).dropWhile { it.key == "more" }
        val first = words.firstOrNull()?.takeIf(begins) ?: return null
        val end = words.firstOrNull { it.key in CONNECTING }?.start ?: thought.length
        return withoutTime(thought.substring(first.start, end)).ifEmpty { null }
    }

    // ------------------------------------------------------------ in front of a time

    private val TIME_COMES = Regex(
        """(?i)(?:$GAP|[,;:(–—-])*(?:$GAP+(?:or|and|for|about|around|approximately|roughly|at$GAP+least|up$GAP+to|another|additional|further|""" +
            """an?|the|first|או|במשך|למשך|עוד|לעוד|לפחות|בערך|ל-?|כ-?))*(?:$GAP|[,;:(–—-])*$""",
    )

    /** "Let the batter rest" in "Let the batter rest for another " */
    fun withoutTime(text: String): String = text.replace(TIME_COMES, "").trim()

    // ------------------------------------------------------------ both sides

    private val EACH_SIDE_BEHIND = Regex(
        """(?i)^$GAP*(?:more$GAP+)?(?:(?:(?:on|for)$GAP+)?(?:each|every|either|both|per)$GAP+sides?|a$GAP+side|/$GAP*side|""" +
            """(?:[מבל]?כל|על$GAP+כל)$GAP+צד|(?:[מבל]|על$GAP+)שני$GAP+ה?צדדים|לצד)(?!\p{L})""",
    )
    private val EACH_SIDE_IN_FRONT =
        Regex("""(?i)(?<!\p{L})(?:(?:each|every|per)$GAP+side|[מבל]?כל$GAP+צד)(?:$GAP+(?:for|about|במשך|כ-?))*$GAP*$""")

    /** "3[min] on each side" */
    fun isEachSide(around: Surroundings): Boolean =
        EACH_SIDE_BEHIND.containsMatchIn(around.after) || EACH_SIDE_IN_FRONT.containsMatchIn(around.before)

    private val EACH_SIDE = Regex("""(?i)$GAP+(?:on$GAP+)?(?:(?:each|every|both)$GAP+sides?|[מבל]?כל$GAP+צד)$""")

    /** The two waits that "fry for 3 min on each side" really means. */
    fun ofBothSides(label: String): List<String> {
        val job = label.replace(EACH_SIDE, "")
        return if (job.any(Quantities::isHebrew)) listOf("$job, צד ראשון", "עכשיו הצד השני")
        else listOf("$job, first side", "Now the other side")
    }
}
