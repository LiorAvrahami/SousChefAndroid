package com.lioravrahami.souschef.core.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** How ingredients are recognised in what people write. */
class PantryTest {
    private val pantry = Pantry()

    private fun check(expected: Map<String, String?>, pantry: Pantry = this.pantry) {
        val wrong = expected.filter { (text, name) -> pantry.find(text)?.name != name }
            .map { (text, name) -> "'$text' is ${pantry.find(text)?.name}, not $name" }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun theMainWordDecides() = check(
        mapOf(
            "rice flour" to "rice flour", "rice vinegar" to "vinegar", "rice" to "rice", "cooked rice noodles" to "cooked rice noodles",
            "coconut milk" to "coconut milk", "coconut water" to "water", "soy milk" to "milk", "soy sauce" to "soy sauce",
            "buttermilk" to "buttermilk", "butter milk" to "buttermilk", "peanut butter" to "peanut butter", "butter beans" to "butter beans",
            "butternut squash" to "butternut squash", "eggplant" to "eggplant", "egg noodles" to "egg noodles", "egg whites" to "egg white",
            "ice cream" to "ice cream", "sour cream" to "sour cream", "cream cheese" to "cream cheese", "cream of tartar" to "cream of tartar",
            "chocolate milk" to "hot chocolate", "milk chocolate" to "chocolate", "garlic powder" to "garlic powder",
            "onion powder" to "onion powder", "sweet potatoes" to "sweet potato", "green onions" to "green onion",
            "sliced green onions" to "green onion", "green beans" to "green beans", "chicken stock" to "stock",
            "chicken soup powder" to "soup powder", "vanilla sugar" to "vanilla sugar", "baking soda" to "baking soda",
        ),
    )

    @Test
    fun namedAfterAnIngredientIsNotThatIngredient() = check(
        listOf(
            "peanut butter cookies", "walnut butter", "garlic butter", "cocoa butter", "butter chicken", "butter crackers", "garlic salt",
            "banana flour", "chocolate eggs", "chocolate cake", "jelly beans", "vanilla beans", "cauliflower rice", "cream soda", "rice cooker",
            "water bath", "garlic press", "cinnamon stick", "lime leaves", "edible flowers", "flowers", "potato chips", "celery salt",
            "honey mustard", "flour mixture", "olive oil spray", "עוגיות חמאת בוטנים", "עוגת שוקולד", "קמח בננות", "אגוז קוקוס", "מקל קינמון",
            "אטריות אורז", "חלבה", "חומצת לימון", "גביע יוגורט",
        ).associateWith { null },
    )

    @Test
    fun varietiesAndBrandsAreFoundUnderTheMainWord() = check(
        mapOf(
            "red onions" to "onion", "Granny Smith apples" to "apple", "Yukon Gold potatoes" to "potato", "jasmine rice" to "rice",
            "kidney beans" to "beans", "King Arthur flour" to "all-purpose flour", "Philadelphia cream cheese" to "cream cheese",
            "Himalayan pink salt" to "salt", "good-quality dark chocolate (70%), roughly chopped" to "chocolate",
            "sharp cheddar cheese" to "cheddar", "goat cheese" to "grated cheese", "walnut oil" to "vegetable oil", "raspberry jam" to "jam",
            "vanilla ice cream" to "ice cream", "dry white wine" to "wine", "chickpea pasta" to "pasta",
        ),
    )

    @Test
    fun preparationCountsOnlyWhereItChangesTheWeight() = check(
        mapOf(
            "melted butter" to "butter", "butter, cold and cubed" to "butter", "room-temperature eggs" to "egg", "lightly beaten eggs" to "egg",
            "cooked rice" to "cooked rice", "uncooked rice" to "rice", "pureed cooked carrots" to "mashed carrot", "leftover cooked basmati rice" to "cooked rice",
            "rice, rinsed and cooked" to "cooked rice", "canned black beans, drained" to "cooked beans", "dried black beans" to "beans",
            "chickpeas, rinsed and drained" to "cooked chickpeas", "ground ginger" to "ground ginger", "fresh ginger, grated" to "ginger",
            "powdered sugar" to "powdered sugar", "powdered eggs" to "egg powder", "sliced almonds" to "sliced almonds",
            "almonds, ground" to "almond flour", "carrots, grated" to "grated carrot", "coriander" to "ground coriander",
            "fresh coriander" to "cilantro", "minced beef" to "ground beef", "cubed beef" to null, "whole milk" to "milk",
            "whole-wheat flour" to "whole wheat flour",
        ),
    )

    @Test
    fun wordOrderAndPunctuationDoNotMatter() = check(
        mapOf(
            "flour, almond" to "almond flour", "flour (all-purpose)" to "all-purpose flour", "Cheese, cottage, low-fat" to "cottage cheese",
            "beans, snap, green" to "green beans", "Salt (kosher, Morton's)" to "morton kosher salt", "sugar, brown, packed" to "brown sugar", "pepper, black, ground" to "black pepper",
            "cloves of garlic, minced" to "garlic", "garlic, 3 cloves" to "garlic", "zest of half a lemon" to "lemon zest",
            "juice of 1/2 lemon" to "lemon juice", "slices of whole wheat bread" to "slice of bread", "rest of the flour" to "all-purpose flour",
            "2 cups of flour" to "all-purpose flour", "corn starch" to "cornstarch", "bread crumbs" to "breadcrumbs",
            "chick peas" to "chickpeas", "soup_powder" to "soup powder", "butter - cold" to "butter", "fresh, ripe tomatoes" to "tomato",
            "for the sauce: tomatoes" to "tomato", "half & half" to "half and half", "jalapeño" to "jalapeno",
            "crème fraîche" to "creme fraiche", "tomato purée" to "tomato puree", "ﬂour" to "all-purpose flour",
        ),
    )

    @Test
    fun whatFollowsTheNameIsIgnored() = check(
        mapOf(
            "butter at room temperature" to "butter", "oil for frying" to "vegetable oil", "olive oil plus more for drizzling" to "olive oil",
            "salt to taste" to "salt", "milk or cream" to "milk", "butter/margarine" to "butter", "tomatoes with their juice" to "tomato",
            "gluten-free oats" to "rolled oats", "sugar-free chocolate chips" to "chocolate chips", "gluten-free flour" to "gluten-free flour",
        ),
    )

    @Test
    fun twoIngredientsAreNeither() = check(
        mapOf(
            "salt and pepper" to null, "juice and zest of 1 lemon" to null, "מלח ופלפל" to null, "carrots and stir" to "carrot",
            "peeled and chopped carrots" to "carrot", "mac and cheese" to null,
        ),
    )

    @Test
    fun hebrewPutsTheMainWordFirst() = check(
        mapOf(
            "קמח אורז" to "rice flour", "קמח מלא" to "whole wheat flour", "קמח כוסמין מלא" to "spelt flour",
            "קמח רב תכליתי ללא גלוטן" to "gluten-free flour", "חלב קוקוס" to "coconut milk", "חלב סויה" to "milk",
            "חמאת בוטנים" to "peanut butter", "חמאה מומסת" to "butter", "שמן זית כתית מעולה" to "olive oil", "סוכר חום כהה" to "brown sugar",
            "אבקת סוכר" to "powdered sugar", "סודה לשתיה" to "baking soda", "ריבת חלב" to "dulce de leche", "ריבת תות" to "jam",
            "אורז בסמטי מבושל" to "cooked rice", "עדשים כתומות" to "lentils", "שוקולד לבן" to "chocolate", "לבנה" to "labneh",
            "לבנה 5%" to "labneh", "גבינה לבנה 5%" to "white cheese", "תפוח אדמה" to "potato", "תפוח" to "apple",
            "קמח תפו\"א" to "potato starch", "פלפלים אדומים" to "bell pepper", "פלפל שחור גרוס" to "black pepper", "ביצים" to "egg",
            "2 ביצים גדולות" to "egg", "ביצי חופש" to "egg", "שיני שום כתושות" to "garlic", "עגבניה" to "tomato", "עגבנייה" to "tomato",
            "בולגרית 5%" to "bulgarian cheese", "חלבוני ביצים" to "egg white", "פירות" to "fruit", "עגבניות רומה" to "plum tomato",
            "בזיליקום מהגינה" to "basil", "פירה" to "mashed potatoes", "כפית גדושה סוכר" to "sugar", "אבקת מרק עוף" to "soup powder",
            "מיץ של לימון" to "lemon juice", "כוס קמח" to "all-purpose flour",
        ),
    )

    @Test
    fun hebrewPrefixesPointsAndDirectionMarks() = check(
        mapOf(
            "הקמח" to "all-purpose flour", "חצי מהסוכר" to "sugar", "הסוכר החום" to "brown sugar", "הל" to "cardamom", "ההל" to "cardamom",
            "וניל" to "vanilla extract", "קֶמַח" to "all-purpose flour", "\u200Fקמח\u200F" to "all-purpose flour", "קוטג׳" to "cottage cheese",
            "קוטג'" to "cottage cheese", "קמח (flour)" to "all-purpose flour",
        ),
    )

    @Test
    fun commonMisspellingsAreUnderstood() = check(
        mapOf(
            "suger" to "sugar", "all purpose flower" to "all-purpose flour", "brown suger" to "brown sugar", "brocolli" to "broccoli",
            "potatos" to "potato", "parmesean cheese" to "parmesan",
        ),
    )

    @Test
    fun ownWeightsCountForAllNamesOfTheIngredient() {
        val own = Pantry(
            listOf(
                IngredientFact("flour", gramsPerMl = 0.6, measured = true), IngredientFact("לבנה", gramsPerMl = 0.9),
                IngredientFact("harissa", gramsPerMl = 1.2),
            ),
        )
        listOf("flour", "sifted all-purpose flour", "קמח", "הקמח").forEach { assertEquals(it, 0.6, own.find(it)!!.gramsPerMl!!, 1e-9) }
        assertEquals("a more specific name still wins", "whole wheat flour", own.find("whole wheat flour")!!.name)
        check(mapOf("שוקולד לבן" to "chocolate", "לבנה" to "לבנה", "labneh" to "לבנה"), own)
        assertEquals("what happens to weigh the same is not the same", pantry.find("curry paste"), own.find("curry paste"))
        assertTrue("other pantries are not affected", pantry.find("flour")!!.gramsPerMl!! < 0.55)
    }

    @Test
    fun ownNamesAreMatchedLikeThoseOfTheTable() {
        val own = Pantry(
            listOf(
                IngredientFact("rice", gramsPerMl = 0.9), IngredientFact("grandma's mix", gramsPerMl = 0.7),
                IngredientFact("basmati rice", gramsPerMl = 0.8),
                IngredientFact("olives in brine, pitted", gramsPerMl = 0.5), IngredientFact("dragon fruit", gramsPerPiece = 200.0),
                IngredientFact("5% cheese", gramsPerMl = 1.1),
            ),
        )
        check(
            mapOf(
                "Grandma’s mix, sifted" to "grandma's mix", "basmati rice, rinsed" to "basmati rice", "jasmine rice" to "rice",
                "cooked rice" to "cooked rice", "olives in brine, pitted" to "olives in brine, pitted", "olives" to "olive",
                "dragon fruits" to "dragon fruit", "dragon fruit juice" to "juice", "5% cheese" to "5% cheese", "cheese" to "grated cheese",
            ),
            own,
        )
    }

    @Test
    fun measurementsBeatEstimatesAndTheTableFillsGaps() {
        val own = Pantry(
            listOf(
                IngredientFact("onion", gramsPerMl = 0.5), IngredientFact("onion", gramsPerMl = 0.6, measured = true),
                IngredientFact("onion", gramsPerMl = 0.7, measured = true),
                IngredientFact("sugar", gramsPerMl = 0.0), IngredientFact("salt", gramsPerMl = Double.NaN, measured = true),
                IngredientFact("honey", gramsPerMl = -1.0),
                IngredientFact("milk", gramsPerMl = Double.POSITIVE_INFINITY), IngredientFact("", gramsPerMl = 1.0),
                IngredientFact("?!", gramsPerMl = 1.0),
            ),
        )
        assertEquals(IngredientFact("onion", gramsPerMl = 0.6, gramsPerPiece = 110.0, measured = true), own.find("onions"))
        listOf("sugar", "salt", "honey", "milk").forEach { assertEquals("nonsense is ignored", pantry.find(it), own.find(it)) }
        listOf("", "?!", "...").forEach { assertNull(own.find(it)) }
    }

    @Test
    fun oddInputIsSimplyUnknown() {
        listOf(
            "", " ", "\n", "?!", "123", "½", "%", "&", "/", "and", "of", "of of of", "the", "or", "\uD83C\uDF45", "\uD83C", "мука", "面粉",
            "a".repeat(100_000),
        ).forEach { assertNull("'${it.take(20)}'", pantry.find(it)) }
        assertNotNull(pantry.find("flour" + " ".repeat(50) + "!".repeat(100_000)))
    }

    @Test
    fun randomTextNeverCrashes() {
        val pieces = listOf(
            "flour", "of", "and", "free", "sugar", "cooked", "ed", "s", "é", "ללא", "קמח", "ו", "ה", "חלב", "\u200F", ",", "(", ")", "-", ".",
            "/", "&", "+", "1", "½", "'", "\"", "\t",
        )
        val random = Random(7)
        repeat(5_000) {
            val text = List(random.nextInt(1, 9)) { pieces.random(random) + " ".repeat(random.nextInt(2)) }.joinToString("")
            assertEquals("the same answer every time", pantry.find(text), Pantry().find(text))
        }
    }
}
