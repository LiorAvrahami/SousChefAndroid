package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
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
    fun effect(scale: String, ingredient: String): Double = when (scale) {
        "salt" -> if (SALTY.containsMatchIn(ingredient)) 1.0 else 0.0
        "moisture" -> if (LEAVENING.containsMatchIn(ingredient)) 0.0 else moisture(ingredient)
        else -> 0.0
    }

    /** The main word decides: "oat milk" is wet, "milk powder" is dry. It stands last in English and first in Hebrew. */
    private fun moisture(ingredient: String): Double {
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

    private val SALTY = Regex(
        """(?i)\bsalt\b|\b(?:soy|soya|fish|oyster|teriyaki|worcestershire)[ -]sauce\b|\btamari\b|\bbouillon\b|""" +
            """\b(?:soup|stock|broth|consomm[eé])[ -](?:powder|cubes?|mix)\b|\bmiso\b|\bparmesan\b|\bfeta\b|\banchov|\bcapers?\b|\bolives?$|\bbacon\b|""" +
            """מלח|רוטב סויה|סויה|אבקת מרק|קוביית מרק|קוביות מרק|מיסו|פרמזן|פטה|אנשובי|צלפים|זיתים""",
    )

    private val LEAVENING = Regex("""(?i)\b(?:baking[ -](?:powder|soda)|yeast)\b|אבקת אפייה|אבקת אפיה|סודה לשתייה|סודה לשתיה|שמרים""")
}
