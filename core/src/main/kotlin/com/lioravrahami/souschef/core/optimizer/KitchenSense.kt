package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.Activities
import com.lioravrahami.souschef.core.recipe.Activity
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.StepText
import com.lioravrahami.souschef.core.recipe.Word
import com.lioravrahami.souschef.core.recipe.Words
import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.Units

/**
 * What every cook knows before the first experiment: more water makes it wetter, more flour drier, a longer time in the oven
 * more done. Only a starting point for the optimizer; the runs (and what Sous Chef says) have the last word.
 */
internal object KitchenSense {
    /** Whether a time or a temperature is about heating the food rather than resting, cooling or lukewarm water. */
    fun isHeat(amount: Amount, steps: List<Step>): Boolean = when (amount.kind) {
        AmountKind.INGREDIENT -> false
        AmountKind.TEMPERATURE -> {
            val unit = Units.parse(amount.unit)?.takeIf { it.dimension == Dimension.TEMPERATURE }
            unit == null || Units.toCelsius(amount.value, unit) >= COOKING_STARTS_AT
        }
        AmountKind.TIME -> activity(amount, steps).kind == Activity.Kind.HEATING
    }

    /** "Bake 20 min" says it itself; "Wait 10 min" is about whatever the step before has started. */
    private fun activity(amount: Amount, steps: List<Step>): Activity {
        val own = when (val step = steps[amount.stepIndex]) {
            is Step.Text -> Activities.at(StepText(step.text), checkNotNull(amount.span))
            is Step.Wait -> Activities.of(step.label)
        }
        val before = (steps.getOrNull(amount.stepIndex - 1) as? Step.Text)?.text
        return if (own.kind == Activity.Kind.UNKNOWN && before != null) Activities.of(before) else own
    }

    /** Where a scale moves when there is a notch more of an ingredient: 1 = clearly up, -1 = clearly down, 0 = no idea. */
    fun effect(scale: RatingAxis, ingredient: String): Double = when (scale.id) {
        "salt" -> if (SALTY.containsMatchIn(ingredient)) 1.0 else 0.0
        "moisture" -> moisture(ingredient)
        "doneness" -> 0.0
        // The cook's own question, for example from "Not sweet enough" to "Too sweet".
        else -> (leadsTo(scale.highLabel, ingredient) - leadsTo(scale.lowLabel, ingredient)).coerceIn(-1.0, 1.0)
    }

    /** Whether more of an ingredient leads to what [label] complains about (1), or helps against it (-1). */
    private fun leadsTo(label: String, ingredient: String): Double {
        val complaint = Words.split(label).flatMap { Words.ingredient(it.text) + it.key }.toSet()
        val food = Words.split(ingredient).flatMap { Words.ingredient(it.text) + it.key }.toSet()
        val direction = if (complaint.any { it in TOO_LITTLE }) -1.0 else 1.0
        // "Too much garlic" says it itself.
        if (food.any { it in complaint && it !in TOO_LITTLE }) return direction
        return TASTES.firstOrNull { taste -> complaint.any { it in taste.words } }?.let { taste ->
            when {
                food.any { it in taste.more } -> direction
                food.any { it in taste.less } -> -direction
                else -> 0.0
            }
        } ?: 0.0
    }

    /** Words for a taste, and what makes more or less of it. */
    private class Taste(words: String, more: String, less: String = "") {
        val words = list(words)
        val more = list(more)
        val less = list(less)
    }

    /**
     * How much wetter an ingredient makes the dish. The main word decides: "oat milk" is wet, "milk powder" is dry. It stands last in
     * English and first in Hebrew.
     */
    fun moisture(ingredient: String): Double {
        if (LEAVENING.containsMatchIn(ingredient)) return 0.0
        val words = Words.split(ingredient)
        val byWeight = if (ingredient.any { it in 'א'..'ת' }) words else words.asReversed()
        return byWeight.firstNotNullOfOrNull(::moistureOf) ?: 0.0
    }

    private fun moistureOf(word: Word): Double? {
        val names = Words.ingredient(word.text) + word.key
        return when {
            names.any { it in WET } -> 1.0
            names.any { it in RICH } -> 0.5
            names.any { it in DRY } -> -1.0
            else -> null
        }
    }

    private const val COOKING_STARTS_AT = 70.0

    private fun list(words: String) = words.trim().split(Regex("""\s+""")).toSet()

    private val WET = list(
        """
        water milk buttermilk stock broth juice wine beer cream yogurt yoghurt kefir vinegar passata puree tomato coffee tea syrup
        מים מי חלב רוויון ציר מיץ יין בירה שמנת יוגורט קפיר חומץ עגבניות עגבניה קפה תה סירופ
        """,
    )

    /** Fat and eggs keep things moist without being water. */
    private val RICH = list("oil butter margarine egg honey mayonnaise שמן חמאה מרגרינה ביצה ביצים דבש מיונז")

    private val DRY = list(
        """
        flour rice pasta spaghetti macaroni noodle oat oatmeal couscous bulgur semolina breadcrumb crumb cornstarch starch cornflour
        cocoa polenta cornmeal quinoa lentil bean chickpea barley buckwheat bran powder matzo meal potato
        קמח אורז פסטה ספגטי מקרוני אטריות שיבולת קוסקוס בורגול סולת פירורי קורנפלור עמילן קקאו פולנטה קינואה עדשים שעועית חומוס
        גריסים כוסמת סובין אבקת תפוחי
        """,
    )

    private val TOO_LITTLE = list("not no enough little less lacks lacking missing hardly barely without לא מעט חסר חסרה פחות בלי")

    private val TASTES = listOf(
        Taste(
            "sweet sweetness sugary מתוק מתוקה מתיקות",
            "sugar honey syrup molasses maple agave jam marmalade caramel sweetener stevia date raisin סוכר דבש סירופ סילאן מייפל ריבה קרמל ממתיק תמרים תמר צימוקים",
        ),
        Taste(
            "sour acidic acid tart tangy lemony חמוץ חמוצה חמצמץ חמיצות",
            "lemon lime vinegar sumac tamarind לימון ליים חומץ סומק תמרהינדי",
            "sugar honey סוכר דבש",
        ),
        Taste(
            "spicy hot fiery heat pungent חריף חריפה חריפות",
            "chili chilli chile cayenne jalapeno harissa sriracha tabasco wasabi צילי צ'ילי חריף חריפה הריסה סחוג סריראצה טבסקו",
        ),
        Taste("bitter מר מרה מרירות", "cocoa coffee espresso קקאו קפה אספרסו", "sugar honey סוכר דבש"),
        Taste(
            "oily greasy fatty rich heavy שמנוני שמנונית כבד כבדה",
            "oil butter margarine ghee lard cream שמן חמאה מרגרינה שמנת",
        ),
        Taste("thick stodgy סמיך סמיכה", "flour starch cornstarch cornflour קמח קורנפלור עמילן", "water milk stock broth מים חלב ציר"),
        Taste("thin runny watery דליל דלילה מימי", "water milk stock broth מים חלב ציר", "flour starch cornstarch cornflour קמח קורנפלור עמילן"),
        Taste("fluffy airy light אוורירי אוורירית", "yeast baking שמרים אפייה אפיה"),
        Taste("dense compact flat דחוס דחוסה שטוח", "", "yeast baking שמרים אפייה אפיה"),
    )

    private val SALTY = Regex(
        """(?i)\bsalt\b|\b(?:soy|soya|fish|oyster|teriyaki|worcestershire)[ -]sauce\b|\btamari\b|\bbouillon\b|""" +
            """\b(?:soup|stock|broth|consomm[eé])[ -](?:powder|cubes?|mix)\b|\bmiso\b|\bparmesan\b|\bfeta\b|\banchov|\bcapers?\b|\bolives?$|\bbacon\b|""" +
            """מלח|רוטב סויה|סויה|אבקת מרק|קוביית מרק|קוביות מרק|מיסו|פרמזן|פטה|אנשובי|צלפים|זיתים""",
    )

    private val LEAVENING = Regex("""(?i)\b(?:baking[ -](?:powder|soda)|yeast)\b|אבקת אפייה|אבקת אפיה|סודה לשתייה|סודה לשתיה|שמרים""")
}
