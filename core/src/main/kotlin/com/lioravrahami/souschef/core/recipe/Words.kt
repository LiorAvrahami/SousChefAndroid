package com.lioravrahami.souschef.core.recipe

/**
 * A word of a recipe sentence. [gap] is what stands between it and the word before, [start] its place in the text. [isDefinite] if a
 * Hebrew "the" has been taken off it.
 */
internal class Word(val text: String, private val gap: String, val start: Int, val isDefinite: Boolean = false) {
    val key: String = text.lowercase()

    /** Without the Hebrew "and", which is glued to the next word: "ומטגנים" -> "מטגנים". */
    val stem: String get() = if (key.length > 2) key.removePrefix("ו") else key

    val isHebrew: Boolean get() = text.first() in '\u05D0'..'\u05EA'

    /** A comma, a bracket, another amount or anything else but blank space stands right before it. */
    val detached: Boolean = !isBlank(gap)

    val followsComma: Boolean get() = gap.trim() == ","

    /** Directly, without a comma in between. */
    val followsAmount: Boolean get() = AMOUNT_MARK in gap && isBlank(gap.substringAfterLast(AMOUNT_MARK))

    val isNumber: Boolean get() = text.first().isDigit()

    /** Hebrew glues "and", "in" and "from" to the next word: "בקמח" (in flour) in two parts behind so many [letters]. */
    fun unglued(letters: Int): List<Word> = listOf(Word("ו", gap, start), Word(text.drop(letters), " ", start + letters))

    /** "הקמח" (the flour) without its "the". */
    fun withoutArticle(): Word = Word(text.drop(1), gap, start + 1, isDefinite = true)

    /** Apostrophes count as blank for "confectioners' sugar". */
    private fun isBlank(text: String) = text.all { it.isWhitespace() || it in "\u200B\u200E\u200F'’" }
}

/** The vocabulary of recipes, English and Hebrew, as far as the app needs it to understand a sentence. */
internal object Words {
    private val WORD = Regex("""[\p{L}\p{N}](?:[\p{L}\p{N}]|['’"״׳-](?=[\p{L}\p{N}]))*""")
    private val BLANKS = Regex("""\s+""")

    fun split(text: String): List<Word> {
        val words = ArrayList<Word>()
        var end = 0
        for (match in WORD.findAll(text)) {
            words += Word(match.value, text.substring(end, match.range.first), match.range.first)
            end = match.range.last + 1
        }
        return words
    }

    private fun list(text: String): Set<String> = text.trim().split(BLANKS).toSet()

    // ------------------------------------------------------------ glue between the interesting words

    /** Prepositions and conjunctions: whatever comes next is something else. */
    val PREPOSITIONS = list(
        """
        and or then with without within until till for from to into onto in inside on over under above below at by per
        as if when while where before after during between through against around so but plus minus via except than like according using
        ו ב ל כ מ עם בלי עד על אל או ואז אחרי אחר לאחר לפני במשך למשך תוך לתוך בתוך מתוך מעל מתחת ליד כדי כאשר אם וגם בערך לערך עוד
        לקערה בקערה לסיר בסיר למחבת במחבת לתבנית בתבנית לתערובת לתנור בתנור למיקרוגל במיקרוגל למקרר במקרר למים במים
        מהמקרר מהמקפיא מהתנור מהסיר מהמחבת מהאש לכל בכל מכל מצד
        """,
    )

    /** Skipped in front of a name, but they end one: "eggs the way you like them". */
    val DETERMINERS = list("the a an some any your my our this that these those each every other another both את כל אחת אחד")

    val PRONOUNS = list("it them they itself which everything is are was be has have אותו אותה אותם הכל זה זו זאת בזה בזו")

    val NUMBER_WORDS = list("one two three four five six seven eight nine ten eleven twelve dozen half third quarter once twice")

    /** How something is done. In front of a preparation they belong to it: "finely chopped". */
    val ADVERBS = list(
        """
        very well finely freshly coarsely roughly thinly thickly lightly loosely firmly tightly slightly gently stiffly softly
        slowly gradually quickly carefully evenly thoroughly completely constantly continuously occasionally generously
        frequently immediately directly briefly separately together again now later finally next also too just overnight meanwhile
        only almost nearly about approximately approx least most first last aside away back down up off out
        היטב דק בעדינות לאט בהדרגה מעט בינתיים
        """,
    )

    /** What was done to an ingredient. After its name they end it ("onions chopped"), before it they are part of it. */
    val PREPARATION = list(
        """
        chopped sliced diced minced grated shredded sifted melted softened crushed peeled beaten whisked squeezed
        cubed halved quartered pitted seeded deseeded rinsed washed drained trimmed torn mashed cut mixed divided
        separated toasted warmed cooled chilled cored crumbled covered uncovered dissolved combined thawed soaked
        קצוץ קצוצה קצוצים קצוצות חתוך חתוכה חתוכים חתוכות פרוס פרוסים מגורר מגוררת מגוררים מומס מומסת מרוכך
        מרוככת כתוש כתושה כתושות קלוף קלופה קלופים מנופה טרוף טרופה טרופות שטוף שטופים
        """,
    )

    /** How a spoon or cup is filled: "2 heaped tablespoons". */
    val FILLINGS = list("heaped heaping level rounded scant generous packed גדושה גדושות שטוחה שטוחות מחוקה")

    val OF = setOf("of", "של")

    /** Says how, where or which, but not what. */
    val GLUE = PREPOSITIONS + ADVERBS + DETERMINERS

    /** Never part of the name of a thing. */
    val NOT_IN_NAMES = GLUE + PRONOUNS + NUMBER_WORDS

    // ------------------------------------------------------------ things to count (singular)

    /** Rough measures; the word is as good as a unit: "3[shakes] of salt". */
    val MEASURES = list(
        """
        shake handful drop splash drizzle sprinkle scoop dollop glug squirt grind knob part glass mug ladle fistful
        חופן חופנים טיפה טיפות חלק חלקים
        """,
    )

    /** Portions and packages of something that is named next: "2 cloves garlic", "1 can of tomatoes". */
    val PORTIONS = list(
        """
        piece slice clove stick can tin jar packet pack package bag box bottle carton tub sachet envelope bunch head ear cob
        stalk rib sprig leaf cube sheet bar square rasher wedge strip block loaf pod pc unit item
        שן שיני פרוסה פרוסת פרוסות חבילה חבילת חבילות שקית שקיות שקיק שקיקי קופסה קופסא קופסת קופסאות פחית עלה עלי מקל מקלות
        ענף ענפי גבעול גבעולי ראש יחידה יחידות קוביה קוביית גביע גביעי גביעים מיכל מיכלי מיכלים צרור קרטון בקבוק צנצנת
        כיכר טבלת חתיכת חלקי נתח נתחי בלוק
        """,
    )

    /** Food that comes in pieces. */
    val FOODS = list(
        """
        egg yolk onion shallot tomato potato carrot pepper chili chilli chile jalapeno lemon lime orange apple banana avocado
        zucchini courgette eggplant aubergine cucumber leek scallion mushroom date fig olive anchovy breast thigh drumstick
        wing leg fillet filet steak chop cutlet schnitzel sausage chicken duck fish tortilla pita bun roll bagel baguette
        croissant biscuit cookie cracker marshmallow shrimp prawn scallop mussel clam peach pear plum mango pineapple kiwi
        grapefruit clementine mandarin tangerine apricot nectarine pomegranate quince persimmon melon watermelon papaya cherry
        beet beetroot turnip radish parsnip squash pumpkin cabbage cauliflower lettuce fennel artichoke kohlrabi almond walnut
        pecan cashew hazelnut pistachio prune patty burger bean peppercorn seed berry strawberry
        ביצה ביצים חלמון חלמונים חלבון חלבונים בצל בצלים עגבנייה עגבניה עגבניות תפוח תפוחי תפוחים גזר גזרים פלפל פלפלים
        לימון לימונים מלפפון מלפפונים קישוא קישואים חציל חצילים בננה בננות אבוקדו תפוז תפוזים פיתה פיתות פטרייה פטריות
        בטטה בטטות תמר תמרים עוף עופות חזה חזות ירך ירכי ירכיים שוק שוקי שוקיים כרע כרעי כרעיים כנף כנפי כנפיים פילה סטייק סטייקים
        דג דגים כרוב כרובית דלעת סלק סלקים קולורבי כרישה כרישות חסה אגס אגסים אפרסק אפרסקים שזיף שזיפים מנגו אננס רימון רימונים
        לחמנייה לחמניה לחמניות טורטייה טורטיה טורטיות נקניקייה נקניקיות
        """,
    )

    // ------------------------------------------------------------ verbs

    /** The food gets hot. */
    val HEATING = verbs(
        """
        bake roast fry deep-fry stir-fry pan-fry air-fry sauté saute sear brown boil parboil simmer poach grill broil
        barbecue bbq cook microwave steam braise stew toast heat preheat reheat warm melt caramelize caramelise reduce
        blanch scald char smoke scramble sweat render
        """,
        """
        bake לאפות אופים אפו אפייה אפיה
        fry לטגן מטגנים טגנו טיגון
        cook לבשל מבשלים בשלו בישול
        boil להרתיח מרתיחים הרתיחו רתיחה
        roast לצלות צולים צלו
        toast לקלות קולים
        steam לאדות מאדים
        heat לחמם מחממים חממו
        brown להזהיב מזהיבים להשחים משחימים
        """,
    )

    /** The food is left alone. */
    val RESTING = verbs(
        """
        rest rise prove proof chill cool refrigerate freeze marinate marinade soak stand sit set steep infuse ferment
        brine cure thaw defrost dry wait thicken bloom drain hydrate relax settle
        """,
        """
        rest לנוח מנוחה
        rise לתפוח תופח להתפיח מתפיחים התפיחו התפחה
        cool לקרר מקררים קירור לצנן מצננים להתקרר להצטנן
        freeze להקפיא מקפיאים
        soak להשרות משרים השריה
        wait להמתין ממתינים המתינו לחכות מחכים
        set להתייצב
        steep לחלוט חולטים
        """,
    )

    /** The cook is busy with it. */
    val WORKING = verbs(
        """
        mix stir whisk beat knead blend whip fold combine process pulse blitz shake toss press rub cream roll massage
        grind mash churn cover turn squeeze pound soften crisp hold baste
        """,
        """
        mix לערבב מערבבים ערבבו לערבל מערבלים
        knead ללוש לשים לושו לישה
        whisk להקציף מקציפים הקציפו לטרוף טורפים טרפו
        fold לקפל מקפלים
        cover לכסות מכסים
        grind לטחון טוחנים
        """,
    )

    /** The next verb says what happens: "let the dough rise", "continue to cook". */
    val LEADS = list("let leave allow keep continue finish לתת נותנים תנו להניח מניחים הניחו להשאיר משאירים")

    /** Leads that carry on with whatever was going on. */
    val GOING_ON = list("keep continue finish")

    /** Done in a moment: they start an instruction but never take a measured time. */
    val ACTIONS = list(
        """
        add put pour place take use get bring remove transfer return spread sprinkle season serve serves top dip drizzle
        brush coat line grease arrange divide split cut chop slice dice mince peel grate crush crack break open wash
        rinse dissolve pop move insert dust garnish fill stuff wrap shape form flatten repeat check taste adjust scrape
        scoop ladle layer strain sift measure weigh prepare make switch lower increase raise start begin lay tip
        decorate reserve discard separate flip rotate uncover unwrap lift scatter tear shred stretch
        להוסיף מוסיפים הוסיפו שמים שימו לשפוך שופכים שפכו לצקת יוצקים צקו לקחת קחו להכניס מכניסים הכניסו להוציא מוציאים
        הוציאו לפזר מפזרים פזרו להגיש מגישים הגישו לחתוך חותכים חתכו לקצוץ קוצצים קצצו לקלף מקלפים קלפו לשטוף שוטפים
        להמיס ממיסים לתבל מתבלים תבלו לשמן משמנים לרפד מרפדים לחלק מחלקים להכין מכינים להעביר מעבירים העבירו
        להפוך הופכים הפכו להסיר מסירים הסירו להנמיך מנמיכים הנמיכו להגביר מגבירים הגבירו לכבות מכבים כבו לסנן מסננים
        סננו להביא מביאים הביאו להחזיר מחזירים החזירו לטבול טובלים טבלו למרוח מורחים מרחו לפרוס פורסים לסחוט סוחטים
        לגרד מגרדים לגלגל מגלגלים לרדד מרדדים לשטח משטחים ליצור יוצרים
        """,
    )

    /** Of the actions those that bring the food to a place, where it then stays for a while. */
    val PUTTING = list(
        "put place return transfer pop move slide להכניס מכניסים הכניסו להעביר מעבירים העבירו להחזיר מחזירים החזירו שמים שימו",
    )

    /** Of the actions those that make several things out of one. */
    val DIVIDING = list("divide split cut shape form make roll לחלק מחלקים לחתוך חותכים חתכו ליצור יוצרים לגלגל מגלגלים")

    /** Verbs that are just as often nouns or adjectives; only their place in the sentence tells. */
    val NOUNS_TOO = list(
        """
        heat cream set stand cover press turn hold roll brown dry mix toast process cool warm smoke crisp mince
        אפייה אפיה טיגון בישול רתיחה מנוחה תופח התפחה קירור השריה לישה
        """,
    )

    /** Every form of every verb with its plain English form: "baking" and "אופים" -> "bake". */
    private fun verbs(english: String, hebrew: String): Map<String, String> {
        val translated = hebrew.trim().lines().map { it.trim().split(BLANKS) }.flatMap { line -> line.drop(1).map { it to line[0] } }
        return list(english).flatMap { verb -> forms(verb).map { it to verb } }.toMap() + translated
    }

    /** "bake", "baking", "stirring"; the wrong guesses ("stiring") do no harm. */
    private fun forms(verb: String) = listOf(verb, verb + "ing", verb.removeSuffix("e") + "ing", verb + verb.last() + "ing")

    /** The plain English form if [word] is any form of a verb that takes time, else null. */
    fun verb(word: Word): String? = HEATING[word.stem] ?: RESTING[word.stem] ?: WORKING[word.stem]

    fun isAction(word: Word): Boolean = word.stem in ACTIONS

    private val DOINGS = ACTIONS.flatMap { forms(it).drop(1) }.toSet()

    /** "adding", "taking" */
    fun isDoing(word: Word): Boolean = word.key in DOINGS

    // ------------------------------------------------------------ comparing names

    private val IRREGULAR = mapOf(
        "leaves" to "leaf", "loaves" to "loaf", "halves" to "half", "cookies" to "cookie", "brownies" to "brownie",
        "chilies" to "chili", "chillies" to "chilli", "chiles" to "chile", "pies" to "pie",
    )
    private val ES_PLURAL = Regex("""(?:[cs]h|ss|x|o)es$""")

    /** "eggs" -> "egg", "tomatoes" -> "tomato". Only for comparing, never shown. */
    fun singular(word: String): String = when {
        word in IRREGULAR -> IRREGULAR.getValue(word)
        word.length < 4 || word.endsWith("ss") || word.endsWith("us") || word.endsWith("is") -> word
        word.endsWith("ies") -> word.dropLast(3) + "y"
        ES_PLURAL.containsMatchIn(word) -> word.dropLast(2)
        else -> word.removeSuffix("s")
    }

    private val STATES = list("lukewarm warm hot cold cool boiling iced large medium small big sized ripe fresh whole more extra")
    private val PRESERVED = list("canned tinned dried frozen raw cooked roasted smoked boneless skinless bone-in skin-on unsalted salted")

    /** "large", "canned": such a word alone is no name yet. */
    fun isAdjective(word: Word): Boolean = word.key in STATES || word.key in PRESERVED || word.key in PREPARATION

    /** [name] in comparable words: "Soup-powder" and "the soup powders" are both "soup", "powder". */
    fun normal(name: String): List<String> = split(name).filter { !it.isNumber }
        .flatMap { it.key.split('-') }
        .filter { it !in DETERMINERS && it !in OF }
        .map(::singular)

    /** The words of a [text] that say something, comparable: "chopped", "onion" in "the chopped onions". */
    fun content(text: String): Set<String> = split(text).filter { it.key !in GLUE && it.key !in OF }.map { singular(it.key) }.toSet()

    /** [name] without size, temperature and preparation: "finely chopped onion" and "onions" are both "onion". */
    fun ingredient(name: String): List<String> {
        val words = normal(name)
        return words.filter { it !in STATES && it !in PREPARATION && it !in ADVERBS && it !in FILLINGS }.ifEmpty { words }
    }

    /** "water" and "lukewarm water", "flour" and "bread flour", but not "rice" and "rice vinegar": the noun has to be the same. */
    fun isKind(a: List<String>, b: List<String>): Boolean =
        a.isNotEmpty() && b.isNotEmpty() && noun(a) == noun(b) && (a.containsAll(b) || b.containsAll(a))

    /** "eggs", "ביצים", but not "ביצה" */
    fun isPlural(word: String): Boolean = singular(word) != word || word.endsWith("ים") || word.endsWith("ות")

    /** At the end in English, at the beginning in Hebrew. */
    fun noun(name: List<String>): String = if (Quantities.isHebrew(name[0].first())) name.first() else name.last()
}
