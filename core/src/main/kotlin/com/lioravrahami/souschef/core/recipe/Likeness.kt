package com.lioravrahami.souschef.core.recipe

/** Compares what cooks call an ingredient. A name is the list of those of its words that tell it from others, see [words]. */
internal object Likeness {
    const val SAME = 100

    /** "all-purpose flour" and "the flour"; the more words they share, the better. */
    const val KIND = 50

    /** "chicken breast" and "the chicken", "vanilla extract" and "the vanilla", "spaghetti" and "the pasta" */
    const val PART = 30

    /** "tamarind paste" and "the tamarind", "lemons" and "the lemon juice", but also "tomato paste" and "the tomatoes" */
    const val MAYBE = 1

    /** How well the [name] in a sentence fits an [item] of a list; 0 when it is something else. */
    fun of(item: List<String>, name: List<String>): Int = when {
        item.isEmpty() || name.isEmpty() -> 0
        item == name -> SAME
        Words.isKind(item, name) -> KIND + item.intersect(name.toSet()).size
        Words.isKind(item - DETAILS, name - DETAILS) || isOneOf(item, name.singleOrNull()) -> PART
        Words.isKind(item - FORMS, name - FORMS) -> MAYBE
        else -> 0
    }

    /**
     * The same for a [name] with an amount of its own. In doubt that is something else, or the ingredient of the list would seem to be
     * used up: "100 g almond flour" says more than "flour".
     */
    fun ofMeasured(item: List<String>, name: List<String>): Int {
        val saysMore = (ordinary(name) - DETAILS).any { it !in item } && !isOneOf(item, name.singleOrNull())
        return if (saysMore) 0 else of(item, name).takeIf { it > MAYBE } ?: 0
    }

    private fun isOneOf(item: List<String>, general: String?): Boolean =
        item.isNotEmpty() && Words.noun((item - DETAILS).ifEmpty { item }) in GENERAL[general].orEmpty()

    /** "3[] large cloves of garlic, crushed" -> "garlic": without how much, how big and how prepared. */
    fun words(name: String): List<String> {
        val words = Words.ingredient(name).map(::stem)
        return words.filter { it !in PORTIONS && it !in STATES }.ifEmpty { words }
    }

    /** "all-purpose flour" -> "flour". Many lists say it in full once and then no more. */
    fun ordinary(words: List<String>): List<String> = words.filter { it !in ORDINARY || it == Words.noun(words) }

    /**
     * "סוכר לקצף" is the sugar for the foam and "שמן במחבת" the oil in the pan. Only the words [known] from the list tell this from "קמח
     * לבן" (white flour).
     */
    fun withoutPurpose(words: List<String>, known: Set<String>): List<String> =
        words.take(1) + words.drop(1).takeWhile { it in known || it.first() !in "בל" }

    private val ORDINARY =
        list("all purpose plain bread strong granulated caster unsalted salted kosher sea table fine virgin regular רגיל רגילה")

    /** Singular and plural of a Hebrew word have the same stem: "ביצה" and "ביצים". English is done with that already. */
    fun stem(word: String): String {
        if (!Quantities.isHebrew(word.first())) return word
        val simple = word.replace("יי", "י").replace("וו", "ו")
        val ending = listOf("ים", "ות", "ה").firstOrNull { simple.endsWith(it) && simple.length >= it.length + 3 }.orEmpty()
        val stem = simple.removeSuffix(ending)
        val final = "ךםןףץ".indexOf(stem.last())
        return if (final < 0) stem else stem.dropLast(1) + "כמנפצ"[final]
    }

    private fun list(words: String): Set<String> = words.split(' ').map(::stem).toSet()

    private val PORTIONS = Words.PORTIONS.map(::stem).toSet()

    /** What the potatoes are like now and the list did not know: unpeeled, later boiled. And how large, warm and fresh things are. */
    private val STATES = list(
        "unpeeled boiled marinated seasoned browned prepared " +
            "גדול גדולה גדולים גדולות קטן קטנה קטנים קטנות בינוני בינונית בינוניים בינוניות חם חמה חמים חמות קר קרה קרים קרות " +
            "פושר פושרת פושרים פושרות רותח רותחת רותחים רותחות רך רכה רכים רכות טרי טרייה טריים טריות בשל בשלה בשלים בשלות",
    )

    /** Which part of the chicken, and that the vanilla comes in a bottle. */
    private val DETAILS = list(
        "extract essence תמצית breast thigh wing leg drumstick fillet filet steak chop cutlet mince shoulder belly loin " +
            "floret spear kernel tip heart bulb " +
            "חזה חזות ירכי כרעי כנפי פילה גרגרי גרגירי קוביות רצועות טבעות עיגולי חתיכות פלחי פרחי שברי",
    )
    private val FORMS = list("powder paste chip flake cheese juice zest peel rind מיץ גרידת")

    /** Words for many things. If only one of them is on the list, it is clear which one is meant. */
    private val GENERAL = mapOf(
        "meat" to "beef chicken lamb pork turkey veal mince steak flank sirloin brisket chuck rump ribeye",
        "beef" to "steak flank sirloin brisket chuck rump ribeye",
        "steak" to "flank sirloin rump ribeye",
        "mince" to "beef chicken lamb pork turkey veal",
        "fish" to "salmon cod trout tuna halibut haddock tilapia bass bream",
        "pasta" to "spaghetti penne macaroni linguine fusilli tagliatelle fettuccine rigatoni farfalle",
        "cheese" to "parmesan mozzarella cheddar feta gouda ricotta halloumi gruyere",
        "nut" to "walnut almond pecan hazelnut cashew pistachio",
        "herb" to "parsley basil coriander cilantro dill mint thyme",
        "בשר" to "עוף בקר טלה כבש הודו פרגיות",
        "דג" to "סלמון דניס לברק אמנון",
        "פסטה" to "ספגטי פנה מקרוני פוזילי",
        "גבינה" to "פרמזן מוצרלה פטה צ'דר",
        "אגוזים" to "שקדים פקאן פיסטוק קשיו",
    ).entries.associate { (general, kinds) -> stem(general) to list(kinds) }

    val generalWords: Set<String> get() = GENERAL.keys
}
