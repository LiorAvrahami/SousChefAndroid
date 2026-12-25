package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CookPlannerTest {
    /** Weights are tested elsewhere; these two win over whatever the built-in table says. */
    private val formatter =
        AmountFormatter(Pantry(listOf(IngredientFact("water", gramsPerMl = 1.0), IngredientFact("sugar", gramsPerMl = 0.8))))

    private fun plan(vararg steps: Step, values: List<Double>? = null, scale: Double = 1.0) =
        CookPlanner.plan(steps.toList(), values, scale, formatter)

    private fun page(text: String, values: List<Double>? = null, scale: Double = 1.0) =
        plan(Step.Text(text), values = values, scale = scale).pages.first() as CookPage.Do

    private fun waits(vararg steps: Step) = plan(*steps).pages.filterIsInstance<CookPage.Wait>().map { it.label to it.seconds }

    // ---------------------------------------------------------------- sentences

    /** What remains of a sentence and what is on the cards: name and amount as written. */
    private fun checkSentences(vararg cases: Triple<String, String, List<String>>) = cases.forEach { (text, sentence, cards) ->
        val page = page(text)
        assertEquals(text, sentence, page.plainText)
        assertEquals(text, cards, page.cards.map { "${it.name} ${it.view.written}" })
    }

    @Test
    fun sentencesReadNaturallyWithoutTheirAmounts() = checkSentences(
        Triple("Whisk 2[] eggs with 100[ml] milk and a pinch of salt", "Whisk eggs with milk and a pinch of salt", listOf("eggs 2", "milk 100 ml")),
        Triple("1[cups] rice", "Rice", listOf("rice 1 cup")),
        Triple("Fold in the remaining 50[g] sugar", "Fold in the remaining sugar", listOf("sugar 50 g")),
        Triple(
            "Add 200[g] flour, 100[g] sugar and 5[g] baking powder, then mix", "Add flour, sugar and baking powder, then mix",
            listOf("flour 200 g", "sugar 100 g", "baking powder 5 g"),
        ),
        Triple("Pour 2[tbsp] oil into a hot pan", "Pour oil into a hot pan", listOf("oil 2 tbsp")),
        Triple("Dissolve 10[g] of yeast in 100[ml] of warm water", "Dissolve yeast in warm water", listOf("yeast 10 g", "warm water 100 ml")),
        Triple("3[eggs], beaten", "Eggs, beaten", listOf("eggs 3")),
        Triple("Boil water. 200[g] pasta, then salt.", "Boil water. Pasta, then salt.", listOf("pasta 200 g")),
        Triple("Add a 250[g] aubergine", "Add an aubergine", listOf("aubergine 250 g")),
        Triple("Add an 8[oz] steak", "Add a steak", listOf("steak 8 oz")),
        Triple("להוסיף 2[כוסות] קמח ו-3[כפות] סוכר", "להוסיף קמח וסוכר", listOf("קמח 2 cups", "סוכר 3 tbsp")),
        Triple("Beat in 2[] eggs", "Beat in eggs", listOf("eggs 2")),
        Triple("Add the sugar to 4[] egg yolks", "Add the sugar to egg yolks", listOf("egg yolks 4")),
        Triple("טובלים ב-2[] ביצים", "טובלים בביצים", listOf("ביצים 2")),
    )

    @Test
    fun amountsBehindTheirNameLeaveNoHoles() = checkSentences(
        Triple("Water: 1.75[cups]", "Water", listOf("water 1¾ cups")),
        Triple("Flour - 300[g], sifted", "Flour, sifted", listOf("flour 300 g")),
        Triple("Add the flour (300[g]) and salt (about 2[tsp])", "Add the flour and salt", listOf("flour 300 g", "salt 2 tsp")),
        Triple("Add the butter (100[g], softened)", "Add the butter (softened)", listOf("butter 100 g")),
        Triple("1 can (400[g]) tomatoes", "1 can tomatoes", listOf("tomatoes 400 g")),
    )

    /** Without the number these would sound odd or say something else. */
    @Test
    fun aSentenceKeepsTheNumbersItNeeds() = checkSentences(
        Triple("Add another 100[g] flour", "Add another 100 g flour", listOf("flour 100 g")),
        Triple("Add about 2[tbsp] oil", "Add about 2 tbsp oil", listOf("oil 2 tbsp")),
        Triple("Add 2[tbsp] of the sugar", "Add 2 tbsp of the sugar", listOf("sugar 2 tbsp")),
        Triple("Add 1[tsp] each of salt and pepper", "Add 1 tsp each of salt and pepper", listOf("salt 1 tsp")),
        Triple("Peel 1[] onion", "Peel 1 onion", listOf("onion 1")),
        Triple("Chop 0.5[] onion", "Chop ½ onion", listOf("onion ½")),
        Triple("Add 2[] cloves garlic", "Add 2 cloves garlic", listOf("cloves garlic 2")),
        Triple("Add 1[cup] and 2[tbsp] of milk", "Add 1 cup and 2 tbsp of milk", listOf("milk 2 tbsp")),
        Triple("2-3[cups] flour", "2-3 cups flour", listOf("flour 3 cups")),
    )

    @Test
    fun numbersThatAreNoIngredientsStayWithoutACard() = checkSentences(
        Triple("Cut 300[g] of chicken into 2[cm] cubes", "Cut chicken into 2 cm cubes", listOf("chicken 300 g")),
        Triple("Divide the dough into 4[] balls", "Divide the dough into 4 balls", emptyList()),
        Triple("Microwave at 500[W] for 3[min]", "Microwave at 500 W for 3 min", emptyList()),
        Triple("Reduce the sauce to 200[ml]", "Reduce the sauce to 200 ml", emptyList()),
        Triple("Shape into balls (about 85[g] each)", "Shape into balls (about 85 g each)", emptyList()),
        Triple("Divide in 6[] buns", "Divide in 6 buns", emptyList()),
        // stored by an earlier version of the app
        Triple("מחלקים את הבצק ל-4[חלקים] ומשטחים", "מחלקים את הבצק ל-4 חלקים ומשטחים", emptyList()),
    )

    /** What one piece gets: as much as ever in a double batch, no card that says "do this once", nothing to get ready. */
    @Test
    fun whatEachPieceGetsStaysInTheSentence() = mapOf(
        "Shape into 40[g] balls" to "Shape into 40 g balls",
        "Roll into balls of about 40[g]" to "Roll into balls of about 40 g",
        "Shape into patties, 100[g] each, and chill" to "Shape into patties, 100 g each, and chill",
        "Drop 1[tbsp] of dough per cookie onto the tray" to "Drop 1 tbsp of dough per cookie onto the tray",
        "Fill each pita with 2[tbsp] hummus" to "Fill each pita with 2 tbsp hummus",
        "Put 1[tbsp] of filling in the center of each circle" to "Put 1 tbsp of filling in the center of each circle",
        "Use 80[g] pasta per person" to "Use 80 g pasta per person",
        "Add the sugar, 1[tbsp] at a time" to "Add the sugar, 1 tbsp at a time",
        "Weigh out 50[g] pieces" to "Weigh out 50 g pieces",
        "Add 1[] egg per 500[g] flour" to "Add 1 egg per 500 g flour",
        "Put 1[tbsp] sauce and 30[g] cheese on each pizza" to "Put 1 tbsp sauce and 30 g cheese on each pizza",
        "יוצרים כדורים של 40[גרם]" to "יוצרים כדורים של 40 g",
        "ממלאים כל פיתה ב-2[כפות] חומוס" to "ממלאים כל פיתה ב-2 tbsp חומוס",
        "שמים 1[כף] מלית במרכז כל עיגול" to "שמים 1 tbsp מלית במרכז כל עיגול",
        "שמים 1[כף] רוטב ו-2[כפות] גבינה על כל פיצה" to "שמים 1 tbsp רוטב ו-2 tbsp גבינה על כל פיצה",
    ).forEach { (text, sentence) ->
        val plan = plan(Step.Text(text), scale = 2.0)
        val page = plan.pages.single() as CookPage.Do
        assertEquals(sentence, page.plainText)
        assertEquals(text, emptyList<AmountCard>(), page.cards + plan.gather)
    }

    /** Poured again for every pancake, so the ladle needs a card, but the sentence says that it is not all. */
    @Test
    fun whatIsMeasuredForEachPieceHasACard() {
        val page = page("Pour 1/4[cup] batter for each pancake", scale = 2.0)
        assertEquals("Pour ¼ cup batter for each pancake", page.plainText)
        assertEquals(listOf("batter ¼ cup"), page.cards.map { "${it.name} ${it.view.written}" })
        assertEquals("¼ cup", page("יוצקים 0.25[כוס] בלילה לכל פנקייק", scale = 2.0).cards.single().view.written)
    }

    /** These only sound like it. */
    @Test
    fun whatIsForAllGrowsWithTheBatch() = mapOf(
        "Mix 1[cup] each of flour and sugar" to "2 cups", "Add 1[tsp] of each spice" to "2 tsp",
        "Add 3[] eggs, beating well after each" to "6",
        "Fill each pita with hummus and drizzle with 1[cup] tahini" to "2 cups", "Add 200[g] meatballs" to "400 g",
        "Coat each schnitzel in 2[] beaten eggs" to "4", "Add 3[] eggs, 1[tbsp] at a time" to "6",
        "Add 3[] eggs one at a time" to "6", "Take 500[g] meatballs out of the freezer" to "1000 g",
        "מוסיפים 3[] ביצים אחת אחרי השנייה" to "6",
        "Cook 500[g] pasta with 1[tbsp] salt per litre of water" to "1000 g", "Knead 500[g] flour into a dough" to "1000 g",
        "Add 200[ml] 3.5 per cent milk" to "400 ml",
        "מוסיפים את כל הקמח ו-2[כפות] סוכר" to "¼ cup",
    ).forEach { (text, amount) -> assertEquals(text, amount, page(text, scale = 2.0).cards.single().view.written) }

    /** A sign of a portion is there, but it belongs to the ladle, the pan or the cutlets. */
    @Test
    fun whatIsUsedBitByBitIsATotal() = mapOf(
        "Gradually add 100[g] sugar a little at a time" to "200 g", "Add 250[g] butter, 1[] piece at a time" to "500 g",
        "Add 500[g] flour a cup at a time" to "1000 g", "Add 1[l] hot stock a ladle at a time" to "2 l",
        "Add 3[] eggs one egg at a time" to "6",
        "Cook 500[g] pasta per package directions" to "1000 g", "Soak 200[g] rice noodles per the packet" to "400 g",
        "Brown 800[g] beef on each side" to "1600 g", "Sear 800[g] beef per side" to "1600 g",
        "Put 4[] chicken thighs in the pan and brown them on each side" to "8",
        "Brush 4[] steaks on each side with oil" to "8", "Brown the chicken on each side in 2[tbsp] oil" to "¼ cup",
        "Dip the cutlets in 150[g] breadcrumbs and repeat with the remaining cutlets" to "300 g",
        "מוסיפים 100[גרם] סוכר מעט בכל פעם" to "200 g", "מוסיפים 200[גרם] חמאה קוביה בכל פעם" to "400 g",
        "לטגן 500[גרם] שניצל על כל צד עד הזהבה" to "1000 g",
    ).forEach { (text, amount) ->
        val plan = plan(Step.Text(text), scale = 2.0)
        assertEquals(text, amount, (plan.pages.single() as CookPage.Do).cards.single().view.written)
        assertEquals("to get ready: $text", amount, plan.gather.single().view.written)
    }

    /** The same signs, and here they do mean the amount. */
    @Test
    fun whatIsTakenAgainAndAgainIsNoTotal() = listOf(
        "Add 1[cup] of flour at a time", "Add 1/2[cup] of the flour at a time", "Fry 2[] chicken breasts at a time",
        "Add 1[cup] water per packet of noodles",
        "Spread 1[tbsp] butter on each side of the bread", "Brush each side with 1[tbsp] oil", "Fill each roll with 2[tbsp] cream",
        "Put 1[tbsp] jam and cream on each scone",
        "Roll 40[g] of dough into a ball and repeat", "Roll 40[g] of the dough into a ball and repeat with the remaining dough",
        "Fry 4[] patties and repeat with the other patties",
        "מוסיפים 2[כפות] קמח בכל פעם", "מורחים 1[כף] חמאה על כל צד",
        "יוצקים 0.25[כוס] בלילה למחבת וחוזרים על הפעולה עם שאר הבלילה",
    ).forEach { text ->
        val plan = plan(Step.Text(text), scale = 2.0)
        assertEquals(text, emptyList<AmountCard>(), (plan.pages.single() as CookPage.Do).cards + plan.gather)
    }

    @Test
    fun strayMarksInCopiedTextDoNoHarm() {
        assertEquals("Add rice and bake 5 min", page("Add 1[cup] rice \uFFFC and bake 5[min]").plainText)
    }

    // ---------------------------------------------------------------- this run, this batch

    @Test
    fun changedNumbersInTheSentenceAreMarked() {
        val pieces = page("Bake at 180[°C] for 20[min]", values = listOf(180.0, 18.0)).text.filter { it.strong }
        assertEquals(listOf(TextPiece("180 °C", strong = true), TextPiece("18 min", strong = true, changed = true)), pieces)
    }

    @Test
    fun aBatchGrowsIngredientsOnly() {
        val page = page("Cut 300[g] chicken into 2[cm] cubes, add 1[] egg and fry 5[min]", scale = 2.0)
        assertEquals("Cut chicken into 2 cm cubes, add egg and fry 5 min", page.plainText)
        assertEquals(listOf("600 g", "2"), page.cards.map { it.view.written })
        assertEquals("Make 8 balls of 85 g each", page("Make 4[] balls of 85[g] each", scale = 2.0).plainText)
    }

    @Test
    fun aDifferenceNobodyCanSeeIsNoDifference() {
        assertNull("1.8125 cups are written as 1.813", page("1.813[cups] flour", values = listOf(1.8125)).cards.single().usual)
        assertNull("both are 5 cups", page("5[cups] grandma's mix", values = listOf(5.0625)).cards.single().usual)
    }

    @Test
    fun valuesOfAnotherVersionAreNotCooked() {
        assertEquals("100 g", page("100[g] flour", values = listOf(500.0, 3.0)).cards.single().view.primary)
        assertEquals("100 g", page("100[g] flour", values = listOf(Double.NaN)).cards.single().view.primary)
        assertEquals("100 g", page("100[g] flour", scale = Double.NaN).cards.single().view.primary)
    }

    // ---------------------------------------------------------------- waits

    @Test
    fun labelsSayWhatIsGoingOn() {
        val expected = mapOf(
            "Bake the cake at 180[°C] for 40[min]" to "Bake the cake",
            "Rest the dough for 30[min]" to "Rest the dough",
            "Cover and let the dough rise in a warm place for 1[hour]" to "Let the dough rise",
            "Add the onions and fry for 5[min]" to "Fry",
            "Boil 6[] eggs for 7[min]" to "Boil eggs",
            "Cook, stirring, for 5[min]" to "Cook",
            "Bring to a boil and simmer 10[min]" to "Simmer",
            "Set aside for 10[min]" to "Set aside",
            "15[minuets] in the microwave" to "Microwave",
            "Put it in the fridge for 1[hour]" to "Fridge",
            "Leave the pan on the heat for 5[min]" to "Leave the pan",
            "Put the bread in the oven. 40[min]." to "Oven",
            "20[min] at 180[°C]" to "Bake",
            "Pasta 10[min], drain" to "Pasta",
            "Move to a rack to cool for at least 10[min]" to "Cool",
            "Roast the marinated boneless chicken thighs for 1[hour]" to "Roast",
            "להתפיח את הבצק במשך 1[שעה]" to "להתפיח את הבצק",
            "מחממים שמן במחבת ומטגנים את הבצל 10[דקות]" to "מטגנים את הבצל",
            "10[min]" to "Wait",
        )
        expected.forEach { (text, label) -> assertEquals(text, label, waits(Step.Text(text)).single().first) }
    }

    @Test
    fun timesThatSayWhenStartNoTimer() = listOf(
        "Stir every 5[min]", "After 5[min] add the garlic", "After about 5[min], stir", "In the last 5[min] add the cheese",
        "Add the herbs 5[min] before the end", "Serve within 5[min]", "לערבב כל 5[דקות]", "Bake for 0[min]",
        "Take the butter out of the fridge 1[hour] before baking", "Season the steak 40[min] before frying",
        "5[min] before the end, add salt",
        "Stir in the cream 5[min] before serving", "Drain the pasta 2[min] before it is done", "Add the peas 5[min] after the carrots",
        "Start checking at 20[min]", "Boil until 2[min] before the time on the package",
        "מוציאים את החמאה מהמקרר 1[שעה] לפני האפייה", "מוסיפים את השמנת 5[דקות] לפני הסוף",
    ).forEach { assertEquals(it, emptyList<Any>(), waits(Step.Text(it))) }

    /** "Before" may also only say what comes next. */
    @Test
    fun aWaitBeforeSomethingElseIsAWait() = mapOf(
        "Rest for 10[min] before slicing" to "Rest", "Chill 2[hours] before serving" to "Chill",
        "Soak the beans 8[hours] before cooking" to "Soak the beans", "Bake for 20[min] before adding the cheese" to "Bake",
        "Knead 10[min] before shaping" to "Knead", "Leave the cake for 15[min] before turning it out" to "Leave the cake",
        "Put it in the fridge 1[hour] before rolling it out" to "Fridge", "Rest 10[min] after baking" to "Rest",
        "מצננים 20[דקות] לפני שחותכים" to "מצננים", "מבשלים את העוף 45[דקות] לפני שמוסיפים אורז" to "מבשלים את העוף",
    ).forEach { (text, label) -> assertEquals(text, label, waits(Step.Text(text)).single().first) }

    /** How long is that? Only the package knows. */
    @Test
    fun aDifferenceIsNoWait() = listOf(
        "Cook the pasta 2[min] less than the package says", "Cook the pasta for 1[min] less", "Boil it 10[min] longer than usual",
        "Boil until it is 2[min] short of al dente", "Cook it 1[min] under the packet time", "מבשלים 2[דקות] פחות מהכתוב על האריזה",
    ).forEach { assertEquals(it, emptyList<Any>(), waits(Step.Text(it))) }

    /** The alarm of the wait before announces it. */
    @Test
    fun aLaterWaitSaysWhatToDoFirst() = mapOf(
        "Bake at 250[°C] for 15[min] with the lid on, then lower to 200[°C], take the lid off and bake for another 30[min]" to
            listOf("Bake", "Lower to 200 °C, take the lid off and bake"),
        "Boil 6[] eggs for 7[min] and put them in cold water for 5[min]" to listOf("Boil eggs", "Put them in cold water"),
        "Fry 1[] onion for 10[min], add 2[] cloves garlic and fry 1[min]" to listOf("Fry onion", "Add 2 cloves garlic and fry"),
        "Cook 2[min] until bubbles form, flip and cook 1[min] more" to listOf("Cook", "Flip and cook"),
        "Bake 10[min] until golden and crisp, then turn and bake 5[min]" to listOf("Bake", "Turn and bake"),
        "Cook for 18[min]. Take it off the heat and let stand, covered, for 10[min]." to
            listOf("Cook", "Take it off the heat and let stand, covered"),
        // a verb nobody told the app about
        "Let rise 1[hour], punch down and let rise 30[min]" to listOf("Let rise", "Punch down and let rise"),
        // nothing to do, but something is different
        "Bake 20[min] with the lid on, then 20[min] without the lid" to listOf("Bake", "Bake without the lid"),
        "Bake covered for 30[min], then uncovered for another 15[min]" to listOf("Bake", "Bake uncovered"),
        "Bake 10[min] at 250[°C] and 20[min] at 200[°C]" to listOf("Bake", "Bake at 200 °C"),
        "Boil the potatoes for 20[min] and the beans for 5[min]" to listOf("Boil the potatoes", "Boil the beans"),
        "Chill for 1[hour] before baking for 40[min]" to listOf("Chill", "Bake"),
        "Cool about 30[min] before covering the bowl and refrigerating for 4[hours]" to listOf("Cool", "Refrigerate"),
        "Rest 10[min], 5[min] more" to listOf("Rest", "Rest"),
        "לבשל את הביצים 7[דקות] ולהעביר למים קרים ל-5[דקות]" to listOf("לבשל את הביצים", "להעביר למים קרים"),
        "לאפות 20[דקות], להסיר את המכסה ולאפות עוד 15[דקות]" to listOf("לאפות", "להסיר את המכסה ולאפות"),
        "לאפות 10[דקות] ב-250[°C] ו-20[דקות] ב-200[°C]" to listOf("לאפות", "לאפות ב-200 °C"),
    ).forEach { (text, labels) -> assertEquals(text, labels, waits(Step.Text(text)).map { it.first }) }

    @Test
    fun theLabelKnowsWhatIsDifferentThisTime() {
        val text = Step.Text("Bake 15[min], then lower to 200[°C], add 100[g] cheese and bake 30[min]")
        val waits = plan(text, values = listOf(15.0, 190.0, 120.0, 30.0), scale = 2.0).pages.filterIsInstance<CookPage.Wait>()
        assertEquals("Lower to 190 °C, add 240 g cheese and bake", waits[1].label)
    }

    @Test
    fun eachSideHasItsOwnTimer() {
        val expected = mapOf(
            "Fry the fish for 3[min] on each side" to listOf("Fry the fish, first side", "Now the other side"),
            "Grill 4[min] per side until done" to listOf("Grill, first side", "Now the other side"),
            "Sear each side for 2[min]" to listOf("Sear, first side", "Now the other side"),
            "Fry 5[min], then brush with oil and fry 1[min] a side" to
                listOf("Fry", "Brush with oil and fry, first side", "Now the other side"),
            "Brown on all sides, 8[min]" to listOf("Brown"),
            "לטגן כ-3[דקות] מכל צד" to listOf("לטגן, צד ראשון", "עכשיו הצד השני"),
        )
        expected.forEach { (text, labels) -> assertEquals(text, labels, waits(Step.Text(text)).map { it.first }) }

        val (first, second) = plan(Step.Text("Fry 3[min] per side"), values = listOf(4.0)).pages.filterIsInstance<CookPage.Wait>()
        assertEquals("one number of the recipe", listOf(0, 0), listOf(first.amountIndex, second.amountIndex))
        assertEquals(listOf(240 to 180, 240 to 180), listOf(first, second).map { it.seconds to it.usualSeconds })
        assertTrue("timers are remembered by the page", first.key != second.key)
    }

    @Test
    fun everyDurationGetsItsTimer() = assertEquals(
        listOf("Whisk" to 120, "Rest" to 600, "Bake" to 5400),
        waits(Step.Text("Whisk for 2[min], then rest for 10[min] and bake for 1.5[hours]")),
    )

    @Test
    fun aWaitStepBehindTheSameTimeIsTheTimer() {
        assertEquals(listOf("In the oven" to 1200), waits(Step.Text("Bake for 20[min]"), Step.Wait("in the oven", 1200)))
        assertEquals(listOf("Bake" to 1200, "Cool" to 600), waits(Step.Text("Bake for 20[min]"), Step.Wait("Cool", 600)))
        assertEquals(
            "only the last one is meant", listOf("Bake" to 600, "Oven off" to 600),
            waits(Step.Text("Bake 10[min], turn, bake 10[min]"), Step.Wait("Oven off", 600)),
        )
    }

    @Test
    fun aWaitWithoutALabelIsAboutTheStepBefore() {
        assertEquals(listOf("Let it rise" to 3600), waits(Step.Text("Cover the dough and let it rise"), Step.Wait(seconds = 3600)))
        assertEquals(listOf("Wait" to 60), waits(Step.Wait(seconds = 60)))
    }

    @Test
    fun keysAreStableAndEmptyStepsAreSkipped() {
        val plan = plan(Step.Text("Fry 5[min], then bake 10[min]"), Step.Text("  "), Step.Wait("Rest", 60), Step.Text("Eat"))
        assertEquals(listOf("do-0", "wait-0-0", "wait-0-1", "wait-2-0", "do-3"), plan.pages.map { it.key })
        assertTrue(CookPlanner.plan(emptyList()).pages.isEmpty())
    }

    // ---------------------------------------------------------------- gather

    private fun gathered(vararg texts: String) = plan(*texts.map { Step.Text(it) }.toTypedArray()).gather.map { "${it.name} ${it.view.written}" }

    @Test
    fun equalIngredientsAreAddedUp() {
        assertEquals(listOf("water 2 cups"), gathered("Add 1[cup] lukewarm water", "Add 240[g] water"))
        assertEquals("needs the weight of a spoonful", listOf("sugar 112 g"), gathered("Add 100[g] sugar", "Add 1[tbsp] sugar"))
        assertEquals(listOf("eggs 3"), gathered("Beat 1[] egg", "Add 2[] eggs"))
        assertEquals("nobody knows how much a shake is", listOf("salt 3 shakes", "salt 1 tsp"), gathered("3[shakes] of salt", "1[tsp] salt"))
        assertEquals("not the same thing", listOf("rice 1 cup", "rice vinegar 1 tbsp"), gathered("1[cup] rice", "1[tbsp] rice vinegar"))
    }

    @Test
    fun whatIsTakenFromSomethingIsNotCountedTwice() =
        assertEquals(listOf("flour 500 g"), gathered("Weigh 500[g] flour", "Add 100[g] of the flour", "Put 2[tbsp] of the mixture on a plate"))

    /** Nobody finds these in a cupboard, unless somebody sells them. */
    @Test
    fun whatIsMadeOnTheWayIsNotToGetReady() {
        listOf(
            "Take 100[g] of dough", "Save 1[cup] of pasta water", "Add 2[tbsp] cooking liquid", "Spread 200[g] filling",
            "Pour 1[cup] batter",
            "לוקחים 100[גרם] בצק", "שומרים 1[כוס] מי פסטה", "מוסיפים 0.5[כוס] ממי הבישול",
        ).forEach { assertEquals(it, emptyList<String>(), gathered(it)) }
        assertEquals(listOf("can of cherry pie filling 1"), gathered("Open 1[] can of cherry pie filling"))
        assertEquals(listOf("בצק עלים 500 g"), gathered("מרדדים 500[גרם] בצק עלים"))
    }

    @Test
    fun sumsKnowWhatIsUsual() {
        val steps = arrayOf(Step.Text("100[g] sugar"), Step.Text("50[g] sugar"))
        val sum = plan(*steps, values = listOf(100.0, 60.0), scale = 2.0).gather.single()
        assertNull(sum.amountIndex)
        assertEquals("320 g", sum.view.primary)
        assertEquals("300 g", sum.usual!!.primary)
        assertNull(plan(*steps, scale = 2.0).gather.single().usual)
    }

    /** Somebody adds a line to the recipe while the rice is in the microwave: the timer still belongs to the microwave. */
    @Test
    fun aTimerStaysWithItsPageWhenTheRecipeGrows() {
        val rice = listOf(Step.Text("Fry 1[] onion for 5[min]", knobs = listOf("onion", "fry_time")), Step.Wait("Microwave", 900, knob = "microwave_time"))
        fun keys(steps: List<Step>) = CookPlanner.plan(steps).pages.filterIsInstance<CookPage.Wait>().associate { it.label to it.key }
        assertEquals(keys(rice), keys(listOf(Step.Text("Take out the big bowl")) + rice))
        val sides = listOf(Step.Text("Fry it for 3[min] on each side", knobs = listOf("fry_time")))
        assertEquals("two waits, two pages", 2, keys(sides).values.distinct().size)
    }
}
