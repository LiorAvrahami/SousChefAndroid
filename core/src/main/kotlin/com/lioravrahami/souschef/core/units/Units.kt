package com.lioravrahami.souschef.core.units

enum class Dimension { MASS, VOLUME, TIME, TEMPERATURE }

/**
 * Units the app understands. [toBase] converts to grams, millilitres or seconds; temperatures
 * are converted by [Units.toCelsius]. The size of a [CUP] is a setting (see [KitchenUnits]).
 */
enum class MeasureUnit(val dimension: Dimension, val toBase: Double, val label: String) {
    MILLIGRAM(Dimension.MASS, 0.001, "mg"),
    GRAM(Dimension.MASS, 1.0, "g"),
    KILOGRAM(Dimension.MASS, 1000.0, "kg"),
    OUNCE(Dimension.MASS, 28.349523125, "oz"),
    POUND(Dimension.MASS, 453.59237, "lb"),

    PINCH(Dimension.VOLUME, 0.3125, "pinch"),
    DASH(Dimension.VOLUME, 0.625, "dash"),
    MILLILITER(Dimension.VOLUME, 1.0, "ml"),
    TEASPOON(Dimension.VOLUME, 5.0, "tsp"),
    CENTILITER(Dimension.VOLUME, 10.0, "cl"),
    TABLESPOON(Dimension.VOLUME, 15.0, "tbsp"),
    FLUID_OUNCE(Dimension.VOLUME, 29.5735295625, "fl oz"),
    DECILITER(Dimension.VOLUME, 100.0, "dl"),

    /** [toBase] is only the default; use [KitchenUnits.toBase]. */
    CUP(Dimension.VOLUME, 240.0, "cup"),
    PINT(Dimension.VOLUME, 473.176473, "pint"),
    QUART(Dimension.VOLUME, 946.352946, "quart"),
    LITER(Dimension.VOLUME, 1000.0, "l"),
    GALLON(Dimension.VOLUME, 3785.411784, "gallon"),

    SECOND(Dimension.TIME, 1.0, "s"),
    MINUTE(Dimension.TIME, 60.0, "min"),
    HOUR(Dimension.TIME, 3600.0, "h"),

    CELSIUS(Dimension.TEMPERATURE, 1.0, "°C"),
    FAHRENHEIT(Dimension.TEMPERATURE, 1.0, "°F"),
}

/** The cook's measuring equipment. */
data class KitchenUnits(
    /** Millilitres in one cup: 240 (Israel, US legal), 236.6 (US customary) or 250 (metric). */
    val cupMl: Double = 240.0,
) {
    fun toBase(unit: MeasureUnit): Double = if (unit == MeasureUnit.CUP) cupMl else unit.toBase
}

/** Reading unit names the way people write them. */
object Units {
    private val NAMES: Map<MeasureUnit, String> = mapOf(
        MeasureUnit.MILLIGRAM to "mg|milligram|milligrams|מג|מ\"ג",
        MeasureUnit.GRAM to "g|gr|grs|gm|gms|gram|grams|gramm|gramms|gramme|grammes|grm|ג|ג'|גר|גר'|גרם|גרמים",
        MeasureUnit.KILOGRAM to "kg|kgs|kilo|kilos|kilogram|kilograms|קג|ק\"ג|קילו|קילוגרם",
        MeasureUnit.OUNCE to "oz|ozs|ounce|ounces|אונקיה|אונקיות",
        MeasureUnit.POUND to "lb|lbs|pound|pounds|פאונד",
        MeasureUnit.PINCH to "pinch|pinches|קורט|קמצוץ",
        MeasureUnit.DASH to "dash|dashes",
        MeasureUnit.MILLILITER to "ml|mls|milliliter|milliliters|millilitre|millilitres|cc|מל|מ\"ל|מיליליטר",
        MeasureUnit.TEASPOON to "tsp|tsps|tspn|teaspoon|teaspoons|teaspon|teaspons|teaspoonful|tea spoon|tea spoons|כפית|כפיות",
        MeasureUnit.CENTILITER to "cl|centiliter|centiliters|centilitre|centilitres",
        MeasureUnit.TABLESPOON to "tbsp|tbsps|tbs|tbl|tblsp|tblspn|tablespoon|tablespoons|tablespon|tablespons|tablespoonful|" +
            "table spoon|table spoons|spoon|spoons|spoonful|spoonfuls|כף|כפות",
        MeasureUnit.FLUID_OUNCE to "fl oz|floz|fluid ounce|fluid ounces",
        MeasureUnit.DECILITER to "dl|deciliter|deciliters|decilitre|decilitres",
        MeasureUnit.CUP to "cup|cups|c|cupful|cupfuls|כוס|כוסות",
        MeasureUnit.PINT to "pint|pints|pt|pts",
        MeasureUnit.QUART to "quart|quarts|qt|qts",
        MeasureUnit.LITER to "l|lt|ltr|ltrs|liter|liters|litre|litres|ליטר|ליטרים|ל'",
        MeasureUnit.GALLON to "gallon|gallons|gal|gals",
        MeasureUnit.SECOND to "s|sec|secs|second|seconds|שניה|שנייה|שניות|שנ'",
        MeasureUnit.MINUTE to "min|mins|minute|minutes|minuet|minuets|minuete|minuetes|minut|minuts|mn|'|דקה|דקות|דק'|דק",
        MeasureUnit.HOUR to "h|hr|hrs|hour|hours|שעה|שעות",
        MeasureUnit.CELSIUS to "°c|ºc|° c|c°|℃|°|º|celsius|centigrade|deg|degs|degree|degrees|deg c|degrees c|degrees celsius|מעלות|מעלה",
        MeasureUnit.FAHRENHEIT to "°f|ºf|° f|f°|℉|f|fahrenheit|deg f|degrees f|degrees fahrenheit",
    )

    private val BY_NAME: Map<String, MeasureUnit> =
        NAMES.flatMap { (unit, names) -> names.split('|').map { it to unit } }.toMap()

    private val SPACES = Regex("""\s+""")

    /**
     * The unit meant by [text], or null when it is not a known unit ("shakes", "handful", "").
     * Case-insensitive, except that a lone `T` is a tablespoon, a lone `t` a teaspoon, and a lone
     * `C` is degrees Celsius while `c` is a cup. Understands English, common misspellings and Hebrew.
     */
    fun parse(text: String): MeasureUnit? {
        val t = text.trim().replace('״', '"').replace('׳', '\'').replace('’', '\'')
        when (t) {
            "" -> return null
            "T" -> return MeasureUnit.TABLESPOON
            "t" -> return MeasureUnit.TEASPOON
            "C" -> return MeasureUnit.CELSIUS
        }
        val key = t.lowercase().replace(SPACES, " ")
        return BY_NAME[key] ?: BY_NAME[key.trimEnd('.')]
    }

    /** [value] of temperature [unit] in °C. */
    fun toCelsius(value: Double, unit: MeasureUnit): Double =
        if (unit == MeasureUnit.FAHRENHEIT) (value - 32.0) / 1.8 else value

    /** The inverse of [toCelsius]. */
    fun fromCelsius(celsius: Double, unit: MeasureUnit): Double =
        if (unit == MeasureUnit.FAHRENHEIT) celsius * 1.8 + 32.0 else celsius

    /**
     * [value] [from] expressed in [to]: within one dimension directly, between weight and volume
     * with [gramsPerMl]. Null when that is impossible.
     */
    fun convert(
        value: Double,
        from: MeasureUnit,
        to: MeasureUnit,
        gramsPerMl: Double? = null,
        kitchen: KitchenUnits = KitchenUnits(),
    ): Double? {
        if (from == to) return value
        if (from.dimension == Dimension.TEMPERATURE && to.dimension == Dimension.TEMPERATURE) {
            return fromCelsius(toCelsius(value, from), to)
        }
        val base = value * kitchen.toBase(from)
        if (from.dimension == to.dimension) return base / kitchen.toBase(to)
        val density = gramsPerMl?.takeIf { it > 0.0 } ?: return null
        return when {
            from.dimension == Dimension.VOLUME && to.dimension == Dimension.MASS -> base * density / kitchen.toBase(to)
            from.dimension == Dimension.MASS && to.dimension == Dimension.VOLUME -> base / density / kitchen.toBase(to)
            else -> null
        }
    }
}
