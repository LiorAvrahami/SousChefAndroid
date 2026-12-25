package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step

/**
 * Hard limits that no experiment, no rating and no idea of the AI may cross: cooking times and temperatures of steps where
 * undercooking is dangerous (poultry, meat, fish, eggs, kidney beans ...) are not reduced below what the cook originally wrote.
 * Only the cook may go lower, by hand.
 *
 * In doubt there is a limit: it only costs the optimizer a little freedom. The exception are eggs, which are in
 * every cake: they only count where they are what is being cooked.
 */
object Safety {
    /** Lowest allowed value per amount index of [version] (unit as written), only for the amounts that have a limit. */
    fun floors(version: RecipeVersion): Map<Int, Double> {
        val amounts = RecipeText.amounts(version.steps)
        val original = version.original?.let(RecipeText::amounts)?.takeIf { it.size == amounts.size }
        return risks(version.steps, amounts).mapValues { (index, _) ->
            val now = amounts[index]
            // Whatever changes a recipe by itself respects this limit. So if the number is below the original, the cook has put it there.
            original?.get(index)?.takeIf { it.unit == now.unit }?.let { minOf(it.value, now.value) } ?: now.value
        }
    }

    /** Why there is a floor, for the cook: "Chicken has to be cooked through". Null when there is none. */
    fun reason(version: RecipeVersion, amountIndex: Int): String? =
        risks(version.steps, RecipeText.amounts(version.steps))[amountIndex]?.reason

    // ------------------------------------------------------------ dangerous food

    private class Danger(english: String, hebrew: String, val reason: String) {
        // Hebrew glues "the", "and", "in" to the word.
        private val words = Regex(
            """(?i)(?<!\p{L})(?<!(?:$HARMLESS_BEFORE)$GAP)(?:(?:$english)|[והבלמשכ]{0,3}(?:$hebrew))""" +
                """(?!\p{L}|-free|$GAP+(?:$HARMLESS_BEHIND)(?!\p{L}))""",
        )

        fun isIn(text: String) = words.containsMatchIn(text)
    }

    /** "chicken stock" is no chicken. */
    private const val HARMLESS_BEHIND =
        "stock|broth|bouillon|sauce|seasoning|spices?|rub|powder|cubes?|fat|paste|gravy|flavou?r(?:ing)?|buns?|mushrooms?|noodles"
    private const val HARMLESS_BEFORE = "vegan|vegetarian|veggie|meatless|mock|ציר|אבקת|מרק|רוטב|תבלין|שומן"

    /** In order of preference when a sentence names several. */
    private val DANGERS = listOf(
        Danger(
            "chickens?|hens?|poultry|wings|drumsticks?", "עוף|פרגית|פרגיות|תרנגולת|כנפיים|כרעיים|שוקיים",
            "Chicken has to be cooked through",
        ),
        Danger("turkey", "הודו", "Turkey has to be cooked through"),
        Danger("ducks?|goose", "ברווז|אווז", "Duck has to be cooked through"),
        Danger(
            // "Brown the mince", but not "mince the garlic"
            """(?<=[\p{L}\]]$GAP)(?<!(?:and|then|finely)$GAP)mince|(?:ground|minced)$GAP+(?:beef|meat|lamb|pork|veal)|""" +
                "meat-?balls?|meat-?loaf|(?:ham)?burgers?|kebabs?|kofta",
            "בשר$GAP+טחון|קציצות|קציצה|המבורגר|המבורגרים|קבב|קבבים|קובה", "Ground meat has to be cooked through",
        ),
        Danger("sausages?|bratwurst|chorizo", "נקניקיות|נקניקיה|נקניקייה", "Sausages have to be cooked through"),
        Danger("pork|bacon|gammon", "חזיר|בייקון", "Pork has to be cooked through"),
        Danger("meat|liver", "בשר", "Meat has to be cooked through"),
        Danger(
            "fish|salmon|cod|trout|tilapia|halibut|haddock|hake|sea$GAP?bass|bream|mackerel|sardines?|tuna",
            "דג|דגים|סלמון|דניס|לברק|אמנון|פורל|טונה|בורי|מוסר", "Fish has to be cooked through",
        ),
        Danger(
            "seafood|shrimps?|prawns?|mussels?|clams?|oysters?|scallops?|crabs?|lobsters?|squid|calamari",
            "פירות$GAP+ים|שרימפס|צדפות|קלמרי|סרטן|לובסטר", "Seafood has to be cooked through",
        ),
        Danger("kidney$GAP+beans?|red$GAP+beans", "שעועית$GAP+אדומה", "Kidney beans are poisonous until they have boiled long enough"),
        Danger(
            "custards?|cr[eè]me$GAP+(?:br[uû]l[eé]e|caramel|anglaise|p[aâ]tissi[eè]re)|pastry$GAP+cream|flan|sabayon|hollandaise",
            "קרם$GAP+ברולה|קרם$GAP+קרמל|קרם$GAP+פטיסייר|פלאן", "Egg custard has to get hot enough to be safe",
        ),
    )
    private val EGGS = Danger("eggs?|yolks?|omelett?es?", "ביצה|ביצים|חביתה|חלמון|חלמונים", "Eggs have to be cooked through")
    private val EGG_COOKING = setOf("boil", "poach", "fry", "scramble", "cook", "steam", "simmer")

    // ------------------------------------------------------------ dangerous moments

    private val HOT_PLACES = setOf("oven", "pan", "pot", "air fryer", "cooker", "core")
    private val OVER_HEAT = Regex("""(?i)(?<!\p{L})(?:heat|flame|pan|skillet|wok|pot|stove|oven|grill|אש|מחבת|סיר|תנור)(?!\p{L})""")

    private fun risks(steps: List<Step>, amounts: List<Amount>): Map<Int, Danger> {
        val risks = LinkedHashMap<Int, Danger>()
        val inRecipe = steps.firstNotNullOfOrNull { step -> dangerIn(textOf(step)) }
        // What was mentioned stays in the pot: "Season the chicken" - "Roast for 40 min".
        var inPot: Danger? = null
        steps.forEachIndexed { i, step ->
            val text = StepText(textOf(step))
            inPot = dangerIn(text.text) ?: inPot
            val before = (steps.getOrNull(i - 1) as? Step.Text)?.text.orEmpty()
            for (amount in amounts.filter { it.stepIndex == i && it.kind != AmountKind.INGREDIENT }) {
                val danger = when {
                    !isCooking(amount, text, before) -> null
                    // Ovens are heated before anybody touches the chicken.
                    amount.kind == AmountKind.TEMPERATURE -> inPot ?: inRecipe
                    else -> inPot
                } ?: EGGS.takeIf { cooksEggs(amount, text, before) }
                if (danger != null) risks[amount.index] = danger
            }
        }
        return risks
    }

    private fun dangerIn(text: String): Danger? = DANGERS.firstOrNull { it.isIn(text) }

    private fun textOf(step: Step): String = when (step) {
        is Step.Text -> step.text
        is Step.Wait -> step.label
    }

    /** "Another 10 min" goes on with what the step before said. */
    private fun activityOf(amount: Amount, text: StepText, before: String): Activity {
        val own = if (amount.span != null) Activities.at(text, amount.span) else Activities.of(text.text)
        return if (own.kind == Activity.Kind.UNKNOWN) Activities.of(before) else own
    }

    private fun isCooking(amount: Amount, text: StepText, before: String): Boolean {
        if (amount.kind == AmountKind.TIME && amount.span != null && !Activities.isDuration(text, amount.span)) return false
        if (amount.kind == AmountKind.TEMPERATURE && amount.name in HOT_PLACES) return true
        return when (activityOf(amount, text, before).kind) {
            Activity.Kind.HEATING -> true
            Activity.Kind.RESTING -> false
            // "Toss the shrimps in the pan for 3 min"
            Activity.Kind.WORKING -> OVER_HEAT.containsMatchIn(text.text)
            // "Chicken: 40 min"
            Activity.Kind.UNKNOWN -> dangerIn(text.text) != null
        }
    }

    private fun cooksEggs(amount: Amount, text: StepText, before: String): Boolean {
        val sentence = if (amount.span != null) text.around(amount.span).before else "$before ${text.text}"
        return amount.kind == AmountKind.TIME && isCooking(amount, text, before) &&
            EGGS.isIn(sentence) && activityOf(amount, text, before).name in EGG_COOKING
    }
}
