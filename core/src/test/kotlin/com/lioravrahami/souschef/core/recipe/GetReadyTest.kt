package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of ingredients of a pasted recipe, "Get ready: 183[g] flour", and the pages its cards turn up on. */
class GetReadyTest {
    private fun lines(text: String) = text.trimIndent().lines().filter { it.isNotBlank() }

    private fun recipe(list: String, method: String): List<Step> =
        (lines(list).map { GetReady.PREFIX + ListedItem.bracket(it) } + lines(method).map(RecipeText::bracket)).map(Step::Text)

    private fun check(list: String, method: String, vararg pages: String) =
        assertEquals(method, pages.toList(), CookPlanner.plan(recipe(list, method)).lines())

    // ---------------------------------------------------------------- pages

    @Test
    fun aCardIsWhereItsIngredientIsNamedFirst() = check(
        """
        183 g all-purpose flour
        100 g sugar
        1 egg, beaten
        """,
        """
        Preheat the oven.
        Stir in the sugar and beaten egg.
        Mix in the flour.
        Knead until the flour is gone.
        """,
        "Preheat the oven.",
        "Stir in the sugar and beaten egg. > sugar 100 g, egg 1",
        "Mix in the flour. > all-purpose flour 183 g",
        "Knead until the flour is gone.",
    )

    @Test
    fun inHebrewAsWell() = check(
        """
        2 כוסות קמח תופח
        3 ביצים
        כוס סוכר
        כפית אבקת אפייה
        """,
        """
        מחממים תנור.
        טורפים את הביצים עם הסוכר.
        מקפלים פנימה את הקמח ואבקת האפייה.
        """,
        "מחממים תנור.",
        "טורפים את הביצים עם הסוכר. > ביצים 3, סוכר 1 cup",
        "מקפלים פנימה את הקמח ואבקת האפייה. > קמח תופח 2 cups, אבקת אפייה 1 tsp",
    )

    /** Nobody can tell what the dry ingredients are, so they have to be somewhere. One page is enough for all of them. */
    @Test
    fun whatNoSentenceNamesIsOnOneFirstPage() = check(
        """
        200 g flour
        1 tsp baking powder
        2 eggs
        1 tsp salt
        """,
        """
        Mix the dry ingredients.
        Beat in the eggs.
        """,
        "Get ready: flour, baking powder, salt > flour 200 g, baking powder 1 tsp, salt 1 tsp",
        "Mix the dry ingredients.",
        "Beat in the eggs. > eggs 2",
    )

    /** What is measured in the sentence is there already, however it is written. */
    @Test
    fun nothingIsShownTwice() = check(
        """
        250 g flour
        2 eggs
        100 g butter
        """,
        """
        Mix 250 g flour with the eggs.
        Rub in 100 g butter.
        Dust the board with flour and roll out the dough.
        """,
        "Mix flour with the eggs. > flour 250 g, eggs 2",
        "Rub in butter. > butter 100 g",
        "Dust the board with flour and roll out the dough.",
    )

    /** One line may be about two things, but never on two pages. */
    @Test
    fun linesStayWhole() = check(
        """
        100 g sugar and 200 g flour
        1 tsp salt
        """,
        """
        Stir in the sugar.
        Add the salt.
        """,
        "Get ready: sugar and flour > sugar 100 g, flour 200 g",
        "Stir in the sugar.",
        "Add the salt. > salt 1 tsp",
    )

    /** These have to start before anything else, and need more than a card. */
    @Test
    fun whatHasToSoakIsOnTheFirstPage() = check(
        "100 g cashews, soaked for 4 hours",
        "Blend the cashews.",
        "Get ready: cashews, soaked for 4 h > cashews 100 g",
        "(Cashews, soaked 4 h)",
        "Blend the cashews.",
    )

    /** "Soak the chickpeas" is only a timer, but somebody has to weigh them first. */
    @Test
    fun aWaitThatNamesAnIngredientHasAPageInFront() {
        val steps = recipe("250 g chickpeas", "") + Step.Wait("Soak the chickpeas", 12 * 3600) + Step.Text("Drain and boil them.")
        assertEquals(
            listOf("Soak the chickpeas, 12 h > chickpeas 250 g", "(Soak the chickpeas 12 h)", "Drain and boil them."),
            CookPlanner.plan(steps).lines(),
        )
    }

    @Test
    fun theListAloneIsOnePage() = check("2 eggs\n100 g sugar", "", "Get ready: eggs, sugar > eggs 2, sugar 100 g")

    // ---------------------------------------------------------------- amounts

    @Test
    fun aCardFromTheListIsLikeAnyOther() {
        val steps = recipe("200 g flour\n2 eggs", "Preheat the oven to 180 C.\nMix the flour and the eggs.")
        val plan = CookPlanner.plan(steps, values = listOf(220.0, 2.0, 180.0), scale = 2.0)
        val (flour, eggs) = (plan.pages.last() as CookPage.Do).cards
        assertEquals("changed in this run and doubled", "440 g" to "400 g", flour.view.written to flour.usual?.written)
        assertEquals("4" to null, eggs.view.written to eggs.usual?.written)
        assertEquals("the number in the recipe", listOf(0, 1), listOf(flour.amountIndex, eggs.amountIndex))
        assertEquals("what is needed is what is used", (plan.pages.last() as CookPage.Do).cards, plan.gather)
        assertEquals("pages belong to their step", listOf("do-2", "do-3"), plan.pages.map { it.key })
    }

    /** 3 tbsp in all: one now and what is left later, also when a run or a batch has more of it. */
    @Test
    fun whatIsLeftIsCounted() {
        val list = "3 tbsp oil"
        val method = "Heat 1 tbsp of the oil.\nFry the onions in the rest of the oil."
        check(list, method, "Heat 1 tbsp of the oil. > oil 1 tbsp", "Fry the onions in the rest of the oil. > oil 2 tbsp")
        // 510 g are nearly everything, but the text goes on with the rest
        check(
            "560 g water", "Mix with 510 g of the water.\nAdd the remaining water.",
            "Mix with 510 g of the water. > water 510 g", "Add the remaining water. > water 50 g",
        )
        check(
            "כוס סוכר", "מקציפים עם חצי כוס סוכר לקצף יציב.\nמערבבים את הגבינה, יתרת הסוכר והקורנפלור.",
            "מקציפים עם סוכר לקצף יציב. > סוכר לקצף יציב ½ cup", "מערבבים את הגבינה, יתרת הסוכר והקורנפלור. > סוכר ½ cup",
        )
        check(
            "3 כפות שמן", "מחממים כף מהשמן.\nמטגנים את הבצל ביתרת השמן.",
            "מחממים 1 tbsp מהשמן. > שמן 1 tbsp", "מטגנים את הבצל ביתרת השמן. > שמן 2 tbsp",
        )
        val plan = CookPlanner.plan(recipe(list, method), values = listOf(5.0, 1.0), scale = 2.0)
        val rest = (plan.pages.last() as CookPage.Do).cards.single()
        assertEquals("½ cup" to "¼ cup", rest.view.written to rest.usual?.written)
        assertNull("no number of the recipe", rest.amountIndex)
        assertEquals(1, plan.gather.size)
    }

    /** Half of it is gone, but nobody knows how much that was. */
    @Test
    fun anUnknownRestStaysOnTheFirstPage() = check(
        "200 g sugar", "Whisk half of it until fluffy.\nStir in the rest of the sugar.",
        "Get ready: sugar > sugar 200 g", "Whisk half of it until fluffy.", "Stir in the rest of the sugar.",
    )

    /** Two kinds of butter on the list, two pages that use butter. */
    @Test
    fun sameNamesAreUsedOneAfterTheOther() = check(
        """
        200 g flour
        100 g butter, cold
        50 g butter, melted
        """,
        """
        Rub the butter into the flour.
        Brush the dough with the butter.
        """,
        "Rub the butter into the flour. > butter, cold 100 g, flour 200 g",
        "Brush the dough with the butter. > butter, melted 50 g",
    )

    /** It says when to stop pouring, not how much there is. */
    @Test
    fun whatGoesInLittleByLittleShowsItsTotalThere() = check(
        """
        100 g butter
        2 1/2 cups all-purpose flour
        """,
        """
        Cream the butter.
        Start adding in the flour, 1/2 cup at a time.
        Roll out the dough, using extra flour as needed.
        """,
        "Cream the butter. > butter 100 g",
        "Start adding in the flour, ½ cup at a time. > all-purpose flour 2½ cups",
        "Roll out the dough, using extra flour as needed.",
    )

    /** Most of it is in the bowl already, but nobody knows if that was all from the list. So the whole is only on the first page. */
    @Test
    fun nothingGoesInTwice() {
        check(
            """
            5 cups flour
            2 eggs
            """,
            """
            Mix 500 g flour with one egg.
            Add the second egg.
            Knead, adding more flour as necessary.
            """,
            "Get ready: flour, eggs > flour 5 cups, eggs 2",
            "Mix flour with 1 egg. > flour 500 g, egg 1",
            "Add the second egg.",
            "Knead, adding more flour as necessary.",
        )
        check(
            """
            200 g cashews
            5 tbsp water
            """,
            """
            Soak the cashews in hot water.
            Blend them with 60 ml water.
            """,
            "Get ready: water > water ¼ cup + 1 tbsp",
            "Soak the cashews in hot water. > cashews 200 g",
            "Blend them with water. > water 60 ml",
        )
    }

    /** The crust, the cream and the soak have sugar or milk of their own. */
    @Test
    fun aMeasuredPartBelongsToTheLineItFits() {
        check(
            """
            1/4 cup sugar
            1 1/2 cups sugar
            """,
            """
            Heat the cream with 1/2 cup sugar.
            Beat the yolks with 1 cup sugar.
            Mix the crumbs with the sugar.
            """,
            "Heat the cream with sugar. > sugar ½ cup",
            "Beat the yolks with sugar. > sugar 1 cup",
            "Mix the crumbs with the sugar. > sugar ¼ cup",
        )
        check(
            """
            1/3 cup whole milk
            1/2 cup whole milk
            1 tsp vanilla
            """,
            """
            Stir in 1/3 cup whole milk and 1 tsp vanilla.
            Pour the whole milk over the cake.
            """,
            "Stir in whole milk and vanilla. > whole milk ⅓ cup, vanilla 1 tsp",
            "Pour the whole milk over the cake. > whole milk ½ cup",
        )
        check(
            """
            2 tbsp olive oil
            2 tbsp olive oil
            """,
            """
            Rub the fish with 2 tbsp olive oil.
            Toss the tomatoes with 2 tbsp olive oil.
            Spread them out, still coated in oil.
            """,
            "Rub the fish with olive oil. > olive oil 2 tbsp",
            "Toss the tomatoes with olive oil. > olive oil 2 tbsp",
            "Spread them out, still coated in oil.",
        )
    }

    /** The cake has butter as well, but its step does not say so. What stands around it on the list tells that this is the other one. */
    @Test
    fun namesakesAreKnownByTheirNeighbours() = check(
        """
        250 g flour
        85 g butter, melted
        1 tsp vanilla
        3 eggs
        85 g butter, softened
        1 tbsp milk
        1/2 tsp vanilla
        200 g icing sugar
        """,
        """
        Beat all the cake ingredients together.
        For the frosting, work the butter, milk and vanilla into the icing sugar.
        """,
        "Get ready: flour; butter, melted; vanilla; eggs > flour 250 g, butter 85 g, vanilla 1 tsp, eggs 3",
        "Beat all the cake ingredients together.",
        "For the frosting, work the butter, milk and vanilla into the icing sugar. > " +
            "butter, softened 85 g, milk 1 tbsp, vanilla ½ tsp, icing sugar 200 g",
    )

    /** One place too few or too many, and nothing else to go by: then both are on the first page. */
    @Test
    fun namesakesNobodyCanTellApartStayTogether() {
        check(
            """
            100 g butter, cold
            50 g butter, melted
            200 g flour
            """,
            "Rub the butter into the flour.",
            "Get ready: butter, cold; butter, melted > butter 100 g, butter 50 g",
            "Rub the butter into the flour. > flour 200 g",
        )
        check(
            """
            125 g butter
            2 eggs
            50 g butter, cubed
            1 tsp vanilla
            """,
            """
            Melt the butter in a pan.
            Beat the eggs into the butter.
            Stir in the butter and the vanilla.
            """,
            "Get ready: butter; butter, cubed > butter 125 g, butter 50 g",
            "Melt the butter in a pan.",
            "Beat the eggs into the butter. > eggs 2",
            "Stir in the butter and the vanilla. > vanilla 1 tsp",
        )
    }

    /** Said twice in one line it is still one thing. */
    @Test
    fun oneLineGoesToOnePlace() = check(
        """
        2 cups bananas, mashed (about 4 bananas)
        2 eggs
        """,
        """
        Beat the eggs.
        Stir in the bananas.
        """,
        "Beat the eggs. > eggs 2",
        "Stir in the bananas. > bananas 2 cups, bananas 4",
    )

    /** Whatever the list says about how much must not get lost with its page. */
    @Test
    fun roughAmountsAreCardsToo() = check(
        """
        Pinch of salt
        A little oil for frying
        Can of beans, drained
        שקית אבקת אפייה
        קצת שמן
        """,
        """
        Heat the oil and add the beans and the salt.
        מחממים את השמן ומוסיפים את אבקת האפייה.
        """,
        "Heat the oil and add the beans and the salt. > oil for frying a little, can of beans, drained 1, salt a pinch",
        "מחממים את השמן ומוסיפים את אבקת האפייה. > שמן קצת, שקית אבקת אפייה 1",
    )

    /** There is no card for the second onion, so it must not disappear. */
    @Test
    fun twoOfAKindWithoutAmounts() = check(
        "1 tsp salt\nGrated onion\nChopped onion", "Fry the onion.\nAdd the salt.",
        "Get ready: Grated onion, Chopped onion", "Fry the onion.", "Add the salt. > salt 1 tsp",
    )

    /** What the list says about an ingredient, unless the sentence says so itself. */
    @Test
    fun remarksAreKept() = check(
        """
        1 onion, finely chopped
        3 ripe bananas, mashed
        1 (400 g) can tomatoes
        """,
        """
        Fry the onion.
        Add the mashed bananas.
        Add the tomatoes.
        """,
        "Fry the onion. > onion, finely chopped 1",
        "Add the mashed bananas. > ripe bananas 3",
        "Add the tomatoes. > tomatoes 400 g",
    )

    /** The crust needs all of the flour, not the two spoons that are for the filling. */
    @Test
    fun aShorterNameMayBeTheSameThing() {
        check(
            """
            2 1/2 cups all-purpose flour
            6 apples
            2 tbsp flour
            """,
            """
            Rub the butter into the flour.
            Toss the apples with the flour.
            """,
            "Rub the butter into the flour. > all-purpose flour 2½ cups",
            "Toss the apples with the flour. > apples 6, flour 2 tbsp",
        )
        // each by its name
        check(
            "400 g bread flour\n100 g plain flour", "Mix the plain flour with water.\nKnead in the bread flour.",
            "Mix the plain flour with water. > plain flour 100 g",
            "Knead in the bread flour. > bread flour 400 g",
        )
    }

    // ---------------------------------------------------------------- names

    private fun cards(list: String, sentence: String) =
        (CookPlanner.plan(recipe(list, sentence)).pages.last() as CookPage.Do).cards.map { it.name }

    @Test
    fun namesAreMatchedTolerantly() = mapOf(
        ("100 g melted butter" to "Pour in the butter.") to "melted butter",
        ("100 g butter" to "Pour in the melted butter.") to "butter",
        ("200 g plain flour" to "Sift in the flour.") to "plain flour",
        ("1 egg" to "Brush with the beaten eggs.") to "egg",
        ("3 cloves garlic, crushed" to "Add the garlic.") to "cloves garlic, crushed",
        ("2 chicken breasts" to "Fry the chicken.") to "chicken breasts",
        ("400 g spaghetti" to "Boil the pasta.") to "spaghetti",
        ("500 g minced beef" to "Brown the mince.") to "minced beef",
        ("1 lb flank steak" to "Sear the beef.") to "flank steak",
        ("4 cups broccoli florets" to "Steam the broccoli.") to "broccoli florets",
        ("1 kg floury potatoes" to "Boil the unpeeled potatoes.") to "floury potatoes",
        ("4 thick slices of bread" to "Dip each slice of bread.") to "thick slices of bread",
        ("1 tsp vanilla extract" to "Stir in the vanilla.") to "vanilla extract",
        ("1 tbsp sesame oil" to "Add the oil.") to "sesame oil",
        ("250 g cherry tomatoes" to "Halve the tomatoes and add them.") to "cherry tomatoes",
        ("2 ביצים" to "מוסיפים את הביצה והחלב.") to "ביצים",
        ("200 גרם חמאה" to "ממיסים את החמאה.") to "חמאה",
        ("200 גרם חמאה מומסת" to "יוצקים את החמאה.") to "חמאה מומסת",
        ("כוס סוכר" to "מערבבים בסוכר.") to "סוכר",
        ("500 גרם חזה עוף" to "מטגנים את העוף.") to "חזה עוף",
        ("500 גרם קמח" to "שמים במיקסר קמח ומים.") to "קמח",
        ("2 בטטות" to "צולים את קוביות הבטטה.") to "בטטות",
        ("150 גרם גבינה צהובה" to "מוסיפים בצל וחצי מכמות הגבינה הצהובה.") to "גבינה צהובה",
    ).forEach { (case, name) -> assertEquals("$case", listOf(name), cards(case.first, case.second)) }

    /** The wrong amount is worse than none: then it stays on the first page. */
    @Test
    fun inDoubtItIsSomethingElse() {
        fun check(list: String, sentence: String, vararg names: String) =
            assertEquals("$list | $sentence", names.toList(), cards(list, sentence).map { it.substringBefore(',') })
        check("1 tbsp sesame oil\n3 tbsp oil", "Heat the oil.", "oil")
        check("1 tbsp sesame oil\n3 tbsp oil", "Add the sesame oil.", "sesame oil")
        check("1 litre chicken stock\n200 g chicken", "Fry the chicken.", "chicken")
        check("1 tbsp rice vinegar\n2 cups rice", "Rinse the rice.", "rice")
        check("1 tbsp rice vinegar", "Rinse the rice.")
        check("1 tbsp peanut butter\n100 g butter", "Melt the butter.", "butter")
        check("1 tbsp peanut butter", "Melt 100 g butter and pour the butter into a cup.", "butter")
        check("1 tsp baking powder", "Dust with cocoa powder.")
        check("1 red onion\n3 spring onions", "Fry the onions.")
        check("100 g butter", "Butter the tin.")
        check("100 g butter", "Generously butter two round pans.")
        check("100 g cream", "Cream the sugar.")
        check("כף שמן שומשום\n3 כפות שמן", "מחממים את השמן.", "שמן")
        check("כפית אבקת אפייה", "מפזרים אבקת סוכר.")
        check("כפית סוכר וניל\nכוס סוכר", "מוסיפים את הסוכר.", "סוכר")
    }

    // ---------------------------------------------------------------- everything to get ready

    @Test
    fun theListIsWhatHasToBeReady() {
        val plan = CookPlanner.plan(
            recipe(
                """
                500 g flour
                1 onion, chopped
                Pinch of salt
                """,
                """
                Fry the onion.
                Mix 400 g flour with the salt and 300 ml water.
                Knead in the remaining 100 g flour.
                Take 50 g of dough for each roll.
                """,
            ),
            scale = 2.0,
        )
        assertEquals(listOf("flour 1000 g", "onion, chopped 2", "water 600 ml", "salt a pinch"), plan.gather.map { it.line() })
    }

    // ---------------------------------------------------------------- recipes without a list

    /** Whoever types "Get the flour ready" gets that page. */
    @Test
    fun typedRecipesHaveAllTheirPages() {
        val typed = listOf("Get 200 g flour ready", "Mix in the flour", "Prepare 2 eggs", "Add the eggs")
        val pages = CookPlanner.plan(typed.map { Step.Text(RecipeText.bracket(it)) }).pages
        assertEquals(listOf(0, 1, 2, 3), pages.map { it.stepIndex })
        assertTrue((pages[1] as CookPage.Do).cards.isEmpty())
    }
}
