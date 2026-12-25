package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a cook expects of sentences and whole recipes written the way people write them. */
class EverydayRecipesTest {
    private fun steps(vararg typed: String) = typed.map { Step.Text(RecipeText.bracket(it)) }

    private fun plan(vararg typed: String, scale: Double = 1.0) = CookPlanner.plan(steps(*typed), scale = scale)

    private fun timers(vararg typed: String) =
        plan(*typed).pages.filterIsInstance<CookPage.Wait>().map { "${it.label} ${AmountFormatter.duration(it.seconds)}" }

    private fun cards(typed: String, scale: Double = 1.0) =
        plan(typed, scale = scale).pages.filterIsInstance<CookPage.Do>().flatMap { it.cards }.map { "${it.name} ${it.view.written}" }

    private fun sentence(typed: String) = (plan(typed).pages.first() as CookPage.Do).plainText

    // ---------------------------------------------------------------- waits

    @Test
    fun aWaitBeforeTheNextJobIsAWait() = listOf(
        "Let the steak rest for 10 minutes before slicing",
        "Cool on the baking sheet for 10 minutes before transferring to a wire rack",
        "Chill for 2 hours before serving",
        "Marinate the chicken for 2 hours before grilling",
        "Bake for 20 minutes before adding the cheese",
        "מצננים 20 דקות לפני שחותכים",
    ).forEach { assertEquals(it, 1, timers(it).size) }

    @Test
    fun aChickenKeepsItsFloorBeforeThePotatoes() {
        fun floors(vararg typed: String) = Safety.floors(RecipeVersion(recipeId = "r", name = "v", steps = steps(*typed))).values.toSet()
        assertEquals(setOf(200.0, 40.0), floors("Roast the chicken at 200 C for 40 minutes, then add the potatoes"))
        assertEquals(setOf(200.0, 40.0), floors("Roast the chicken at 200 C for 40 minutes before adding the potatoes"))
    }

    @Test
    fun twoMinutesLessThanThePackageIsNoTimer() =
        assertEquals(emptyList<String>(), timers("Cook the pasta 2 minutes less than the package says"))

    /** Another way to do the same is not the next thing to wait for. */
    @Test
    fun aChoiceOfTimesIsOneTimer() {
        assertEquals(listOf("Chill 1 h"), timers("Chill for 1 hour or up to 4 hours"))
        assertEquals(listOf("Refrigerate 4 h"), timers("Refrigerate for 4 hours (or at least 30 minutes)"))
        assertEquals(listOf("Cook 8 h"), timers("Cook on low for 8 hours or on high for 4 hours"))
        assertEquals(listOf("Freezer 10 min"), timers("Place the molds into the freezer for 10 minutes, or in the fridge for 1 hour"))
        assertEquals(listOf("Bake 1 h 20 min"), timers("Bake for 1 hour 20 minutes to 1 hour 30 minutes"))
        assertEquals(1, timers("מקררים 30 דקות או עד 4 שעות").size)
        assertEquals("golden is no other way", 2, timers("Fry for 5 minutes or until golden and bake for 20 minutes").size)
        assertEquals(2, timers("Bake for 15 minutes, then for another 10 minutes or so").size)
        assertEquals(
            listOf("Cool 15 min", "Move it to a rack and let it cool completely 2 h"),
            timers("Cool for 15 minutes, then move it to a rack and let it cool completely, or for about 2 hours"),
        )
    }

    /** Whatever else may be behind the first time, "and bake for 40 minutes" is no other choice. */
    @Test
    fun theNextJobHasItsOwnTimer() = mapOf(
        "Refrigerate for 2 hours or overnight and bake for 40 minutes at 180C" to listOf("Refrigerate 2 h", "Bake 40 min"),
        "Marinate 30 minutes or overnight and grill for 10 minutes" to listOf("Marinate 30 min", "Grill 10 min"),
        "Bake for 25 minutes or just until set and cool for 1 hour" to listOf("Bake 25 min", "Cool 1 h"),
        "Bake 20 minutes or to a golden brown and leave in the tin for 10 minutes" to listOf("Bake 20 min", "Leave in the tin 10 min"),
        "Boil the pasta for 8 minutes or according to the package and simmer in the sauce for 2 minutes" to
            listOf("Boil the pasta 8 min", "Simmer in the sauce 2 min"),
        "Marinate for 2 hours or chill overnight and grill for 10 minutes" to listOf("Marinate 2 h", "Grill 10 min"),
        "Refrigerate for 2 hours or overnight before baking for 40 minutes" to listOf("Refrigerate 2 h", "Bake 40 min"),
        "Marinate for 1 hour or overnight in the fridge and 30 minutes at room temperature" to
            listOf("Marinate 1 h", "Marinate at room temperature 30 min"),
        "Bake for 20 minutes and let cool for up to 10 minutes" to listOf("Bake 20 min", "Let cool 10 min"),
        "לשים 10 דקות או עד לקבלת בצק חלק ומתפיחים שעה" to listOf("לשים 10 min", "מתפיחים 1 h"),
        "אופים 40 דקות או עד להזהבה ומצננים 20 דקות" to listOf("אופים 40 min", "מצננים 20 min"),
        "מקררים שעתיים או לילה שלם ואופים 40 דקות" to listOf("מקררים 2 h", "אופים 40 min"),
        "אופים חצי שעה או קצת יותר ומצננים רבע שעה" to listOf("אופים 30 min", "מצננים 15 min"),
    ).forEach { (typed, both) -> assertEquals(typed, both, timers(typed)) }

    /** "Or microwave" is what else could be done, not what comes next. */
    @Test
    fun anotherWayToDoItIsNoSecondTimer() = listOf(
        "Steam for 12 minutes or microwave for 4 minutes",
        "Fry the chicken for 10 minutes or the beef and onions for 5 minutes",
        "Let it rest for 10 minutes or cover and chill for up to 24 hours",
        "Marinate for 2 hours or, for a deeper flavour, up to 24 hours",
        "מבשלים על אש נמוכה 3 שעות או בסיר לחץ 45 דקות",
        "מקררים 30 דקות או מכסים ומשאירים עד 4 שעות",
        "משרים שעה ועד 4 שעות",
    ).forEach { assertEquals(it, 1, timers(it).size) }

    @Test
    fun theSecondTimerSaysWhatToDoNow() {
        val eggs = timers("Boil 6 eggs for 7 minutes and put them in cold water for 5 minutes")
        assertEquals("Boil eggs 7 min", eggs[0])
        assertTrue("the eggs are in cold water now, but the timer says: ${eggs[1]}", !eggs[1].startsWith("Boil"))
    }

    // ---------------------------------------------------------------- amounts

    @Test
    fun halfACupInDigits() {
        assertEquals(listOf("sugar ½ cup"), cards("Add half a cup of sugar"))
        assertEquals(listOf("sugar ½ cup"), cards("Add 1/2 a cup of sugar"))
    }

    @Test
    fun halfAnOnionInDigits() = assertEquals(listOf("onion ½"), cards("Add 1/2 an onion, chopped"))

    @Test
    fun oneAndAHalfCupsInHebrew() {
        assertEquals(listOf("סוכר 1½ cups"), cards("להוסיף 1.5 כוסות סוכר"))
        assertEquals(listOf("סוכר 1½ cups"), cards("להוסיף 1 ו-1/2 כוסות סוכר"))
    }

    @Test
    fun threeQuartersInHebrew() = assertEquals(listOf("סוכר ¾ cup"), cards("להוסיף 3 רבעי כוס סוכר"))

    @Test
    fun beatInTheEggs() {
        assertEquals(listOf("eggs 2"), cards("Beat 2 eggs"))
        assertEquals(listOf("eggs 2"), cards("Beat in 2 eggs"))
    }

    @Test
    fun aDoubleBatchHasTwiceTheEggs() {
        val plan = plan("Cream 200 g butter with 200 g sugar", "Beat in 3 eggs", "Fold in 200 g flour", scale = 2.0)
        assertEquals(listOf("butter 400 g", "sugar 400 g", "eggs 6", "flour 400 g"), plan.gather.map { "${it.name} ${it.view.written}" })
    }

    @Test
    fun aDoubleBatchHasMoreBallsNotBiggerOnes() {
        assertEquals("Shape into 40 g balls", (plan("Shape into 40 g balls", scale = 2.0).pages.first() as CookPage.Do).plainText)
        assertEquals(listOf("batter ¼ cup"), cards("Pour 1/4 cup batter for each pancake", scale = 2.0))
    }

    // ---------------------------------------------------------------- names and sentences in Hebrew

    @Test
    fun bakingPowderIsNotJustPowder() = assertEquals(listOf("אבקת אפייה 1 tsp"), cards("להוסיף כפית אבקת אפייה"))

    @Test
    fun selfRaisingFlourIsNotFlour() {
        val plan = plan("לערבב 2 כוסות קמח תופח עם כוס סוכר", "לקמח את התבנית עם 2 כפות קמח")
        assertEquals(listOf("קמח תופח", "סוכר", "קמח"), plan.gather.map { it.name })
    }

    @Test
    fun dividingADough() = assertEquals("מחלקים את הבצק ל-4 חלקים ומשטחים", sentence("מחלקים את הבצק ל-4 חלקים ומשטחים"))

    // ---------------------------------------------------------------- the oven

    @Test
    fun aCelsiusOvenKeepsItsCelsius() {
        val page = plan("Preheat the oven to 350°F (175°C)").pages.first() as CookPage.Do
        assertTrue(page.plainText, "175" in page.plainText)
    }

    // ---------------------------------------------------------------- pasted

    @Test
    fun aPastedRecipeStartsWithCooking() {
        val recipe = RecipeText.parsePasted(
            """
            Easy Banana Bread
            Ingredients
            - 3 ripe bananas, mashed
            - 1/3 cup melted butter
            - 3/4 cup sugar
            - 1 egg, beaten
            - 1 teaspoon baking soda
            - Pinch of salt
            - 1 1/2 cups all-purpose flour
            Instructions
            1. Preheat the oven to 350°F and butter a loaf pan.
            2. Stir the melted butter into the mashed bananas.
            3. Mix in the baking soda and salt. Stir in the sugar and beaten egg. Mix in the flour.
            4. Bake for 55 minutes.
            """.trimIndent(),
        )
        val pages = CookPlanner.plan(recipe.steps).pages.filterIsInstance<CookPage.Do>()
        val flour = pages.single { it.plainText == "Mix in the flour." }
        assertEquals("how much flour?", listOf("1½ cups"), flour.cards.map { it.view.cups })
        assertEquals("pages before the first thing to do", 0, pages.indexOfFirst { it.plainText.startsWith("Preheat") })
    }

    /** Every line of the ingredient list has to turn up somewhere, with its amount. */
    private fun lost(pasted: String, vararg wanted: String): List<String> {
        val names = RecipeText.amounts(RecipeText.parsePasted(pasted.trimIndent()).steps).map { it.name }
        return wanted.filter { it !in names }
    }

    @Test
    fun pastingKeepsTheSesameOil() = assertEquals(
        emptyList<String>(),
        lost(
            """
            Egg fried rice
            Ingredients
            2 cups cooked rice
            3 eggs
            1 tbsp sesame oil
            3 tbsp oil
            Method
            Heat 1 tbsp of the oil in a wok, scramble the eggs for 1 minute and take them out.
            Heat the remaining 2 tbsp oil and fry the rice for 3 minutes.
            Add the sesame oil and the eggs.
            """,
            "cooked rice", "eggs", "sesame oil", "oil",
        ),
    )

    @Test
    fun pastingKeepsTheStockAndTheVinegar() {
        assertEquals(
            emptyList<String>(),
            lost(
                """
                Thai soup
                Ingredients
                1 litre chicken stock
                400 ml coconut milk
                200 g chicken
                Method
                Fry 200 g chicken for 5 minutes.
                Add the stock and the coconut milk and simmer for 15 minutes.
                """,
                "chicken stock", "coconut milk", "chicken",
            ),
        )
    }

    // ---------------------------------------------------------------- whole recipes, page by page

    private fun pasted(recipe: String, scale: Double = 1.0) =
        CookPlanner.plan(RecipeText.parsePasted(recipe.trimIndent()).steps, scale = scale)

    private fun check(plan: CookPlan, vararg pages: String) = assertEquals(pages.joinToString("\n"), plan.lines().joinToString("\n"))

    @Test
    fun breadInAPot() = check(
        plan(
            "Mix 500 g bread flour, 1/4 of a teaspoon dry yeast, 10 g salt and 375 ml water",
            "Cover and let rise for 12 hours",
            "Shape into a ball and let it rest 1 hour before baking",
            "Heat the oven with a pot inside to 250 C for 45 min",
            "Bake at 250 C for 30 min with the lid on, then lower to 220 C, take the lid off and bake for another 15 min",
            "Cool for 1 hour before slicing",
        ),
        "Mix bread flour, dry yeast, salt and water > bread flour 500 g, dry yeast ¼ tsp, salt 10 g, water 375 ml",
        "Cover and let rise for 12 h",
        "(Let rise 12 h)",
        "Shape into a ball and let it rest 1 h before baking",
        "(Let it rest 1 h)",
        "Heat the oven with a pot inside to 250 °C for 45 min",
        "(Heat the oven 45 min)",
        "Bake at 250 °C for 30 min with the lid on, then lower to 220 °C, take the lid off and bake for another 15 min",
        "(Bake 30 min)",
        "(Lower to 220 °C, take the lid off and bake 15 min)",
        "Cool for 1 h before slicing",
        "(Cool 1 h)",
    )

    @Test
    fun shakshukaForMany() = check(
        plan(
            "מחממים 3 כפות שמן זית במחבת רחבה",
            "מטגנים בצל אחד קצוץ ו-2 פלפלים 8 דקות",
            "מוסיפים 3 שיני שום כתושות וכפית פפריקה ומטגנים עוד דקה",
            "מוסיפים קילו עגבניות קצוצות ומבשלים 20 דקות, תוך ערבוב כל 5 דקות",
            "יוצרים 4 גומות ושוברים פנימה 4 ביצים",
            "מכסים ומבשלים 6 דקות, מסירים את המכסה ומבשלים עוד 2 דקות",
            scale = 2.0,
        ),
        "מחממים שמן זית במחבת רחבה > שמן זית ¼ cup + 2 tbsp",
        "מטגנים בצל קצוץ ופלפלים 8 min > בצל 2, פלפלים 4",
        "(מטגנים בצל 8 min)",
        "מוסיפים 6 שיני שום כתושות ופפריקה ומטגנים עוד 1 min > שיני שום 6, פפריקה 2 tsp",
        "(מטגנים 1 min)",
        "מוסיפים עגבניות קצוצות ומבשלים 20 min, תוך ערבוב כל 5 min > עגבניות 2 kg",
        "(מבשלים 20 min)",
        "יוצרים 4 גומות ושוברים פנימה ביצים > ביצים 8",
        "מכסים ומבשלים 6 min, מסירים את המכסה ומבשלים עוד 2 min",
        "(מבשלים 6 min)",
        "(מסירים את המכסה ומבשלים 2 min)",
    )

    @Test
    fun twiceThePancakes() = check(
        pasted(
            """
            Fluffy Pancakes
            Serves 4

            Ingredients
            1 1/2 cups all-purpose flour
            3 teaspoons baking powder
            1 tablespoon white sugar
            1 1/4 cups milk
            1 egg
            3 tablespoons butter, melted

            Directions
            Sift the flour, baking powder and sugar into a large bowl.
            Make a well in the center and pour in the milk, egg and melted butter; mix until smooth.
            Heat a lightly oiled griddle over medium-high heat. Pour 1/4 cup of batter for each pancake.
            Cook until bubbles form, 2 to 3 minutes. Flip and cook for 1 minute.
            """,
            scale = 2.0,
        ),
        "Sift the flour, baking powder and sugar into a large bowl. > all-purpose flour 3 cups, baking powder 2 tbsp, white sugar 2 tbsp",
        "Make a well in the center and pour in the milk, egg and melted butter; mix until smooth. > " +
            "milk 2½ cups, egg 2, butter ¼ cup + 2 tbsp",
        "Heat a lightly oiled griddle over medium-high heat.",
        "Pour ¼ cup of batter for each pancake. > batter ¼ cup",
        "Cook until bubbles form, 2 min 30 s. Flip and cook for 1 min.",
        "(Cook 2 min 30 s)",
        "(Flip and cook 1 min)",
    )

    /** Sent by a friend, so nothing says "Ingredients". Chicken and its stock, coconut oil and its milk are four things. */
    @Test
    fun chickenCurry() = check(
        pasted(
            """
            Weeknight chicken curry

            2 tbsp coconut oil
            1 onion, finely chopped
            Thumb-sized piece of ginger, grated
            600 g chicken thighs, cut into 3 cm pieces
            400 ml can coconut milk
            1 cup chicken stock
            Rice, to serve

            1. Melt the coconut oil in a large pan and fry the onion for 8 minutes until soft.
            2. Add the ginger and fry for another 2 minutes.
            3. Add the chicken and brown for 5 minutes, then pour in the coconut milk and the stock and simmer for 15 minutes.
            4. Serve with rice.
            """,
        ),
        "Melt the coconut oil in a large pan and fry the onion for 8 min until soft. > coconut oil 2 tbsp, onion, finely chopped 1",
        "(Fry the onion 8 min)",
        "Add the ginger and fry for another 2 min. > thumb-sized piece of ginger, grated 1",
        "(Fry 2 min)",
        "Add the chicken and brown for 5 min, then pour in the coconut milk and the stock and simmer for 15 min. > " +
            "chicken thighs, cut into 3 cm pieces 600 g, coconut milk 400 ml, chicken stock 1 cup",
        "(Brown 5 min)",
        "(Pour in the coconut milk and the stock and simmer 15 min)",
        "Serve with rice.",
    )

    /** Eggs for the dough and an egg to brush it with. */
    @Test
    fun challah() = check(
        pasted(
            """
            חלה לשבת
            מצרכים:
            קילו קמח לחם
            2 כפות שמרים יבשים
            1/2 כוס סוכר
            2 ביצים
            2 כוסות מים פושרים
            לציפוי:
            ביצה אחת
            3 כפות שומשום
            אופן ההכנה:
            1. מערבבים בקערה את הקמח, השמרים והסוכר.
            2. מוסיפים את הביצים והמים ולשים 10 דקות.
            3. מכסים ומתפיחים שעה וחצי.
            4. מחלקים את הבצק ל-6 חלקים וקולעים 2 חלות.
            5. מורחים בביצה הטרופה ומפזרים את השומשום.
            6. אופים ב-180 מעלות 30 דקות. מצננים 20 דקות לפני שפורסים.
            """,
        ),
        "מערבבים בקערה את הקמח, השמרים והסוכר. > קמח לחם 1 kg, שמרים יבשים 2 tbsp, סוכר ½ cup",
        "מוסיפים את הביצים והמים ולשים 10 min. > ביצים 2, מים פושרים 2 cups",
        "(לשים 10 min)",
        "(מכסים ומתפיחים 1 h 30 min)",
        "מחלקים את הבצק ל-6 חלקים וקולעים 2 חלות.",
        "מורחים בביצה הטרופה ומפזרים את השומשום. > ביצה 1, שומשום 3 tbsp",
        "אופים ב-180 °C 30 min. מצננים 20 min לפני שפורסים.",
        "(אופים 30 min)",
        "(מצננים 20 min)",
    )

    @Test
    fun twiceTheTahiniCookies() = check(
        pasted(
            """
            עוגיות טחינה
            חומרים
            200 גרם חמאה רכה
            3 רבעי כוס סוכר
            כוס טחינה גולמית
            2 כוסות קמח תופח
            שקית סוכר וניל
            קמצוץ מלח
            הכנה
            מחממים תנור ל-170 מעלות.
            מקציפים את החמאה עם הסוכר וסוכר הווניל 3 דקות.
            מוסיפים את הטחינה, הקמח והמלח ומערבבים לבצק.
            יוצרים כדורים של 25 גרם ומניחים על נייר אפייה.
            אופים 12 דקות.
            """,
            scale = 2.0,
        ),
        "מחממים תנור ל-170 °C.",
        "מקציפים את החמאה עם הסוכר וסוכר הווניל 3 min. > חמאה רכה 400 g, סוכר 1½ cups, שקית סוכר וניל 2",
        "(מקציפים את החמאה 3 min)",
        "מוסיפים את הטחינה, הקמח והמלח ומערבבים לבצק. > טחינה גולמית 2 cups, קמח תופח 4 cups, מלח קמצוץ",
        "יוצרים כדורים של 25 g ומניחים על נייר אפייה.",
        "אופים 12 min.",
        "(אופים 12 min)",
    )
}
