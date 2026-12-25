package com.lioravrahami.souschef.ui.cook

import android.content.Context
import android.speech.tts.TextToSpeech
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.AmountView
import java.util.Locale

/** Reads cooking pages aloud with the phone's own voice. */
class ReadAloud(context: Context) {
    private var ready = false
    private var waiting: String? = null
    private val speaker: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        waiting?.let(::say)
        waiting = null
    }

    fun say(text: String) {
        if (!ready) {
            waiting = text
            return
        }
        speaker.language = if (text.any { it in '\u0590'..'\u05FF' }) Locale("he", "IL") else Locale.US
        speaker.speak(text, TextToSpeech.QUEUE_FLUSH, null, "page")
    }

    fun hush() {
        waiting = null
        speaker.stop()
    }

    fun close() = speaker.shutdown()
}

/** Turns pages into sentences that sound right. */
object Spoken {
    private val FRACTIONS = mapOf(
        '¼' to "a quarter", '⅓' to "a third", '½' to "half", '⅔' to "two thirds", '¾' to "three quarters", '⅛' to "an eighth",
    )

    fun page(page: CookPage): String = when (page) {
        is CookPage.Do -> (listOf(page.plainText) + page.cards.map { "${it.name}: ${amount(it.view)}" })
            .joinToString(". ") { it.trim().trimEnd('.') } + "."
        is CookPage.Wait -> "${page.label}, ${AmountFormatter.duration(page.seconds).let(::units)}."
    }

    fun amount(view: AmountView): String = listOfNotNull(view.primary, view.secondary).joinToString(", or ") { units(it) }

    /** "1¾ cups + 1 tbsp" -> "1 and three quarters cups plus 1 tablespoon" */
    fun units(text: String): String {
        var t = text
        FRACTIONS.forEach { (sign, words) ->
            t = t.replace(Regex("""(\d)$sign"""), "$1 and $words")
            t = t.replace("$sign cup", "$words a cup").replace(sign.toString(), words)
        }
        return t
            .replace(" + ", " plus ")
            .replace(Regex("""\b1 tbsp\b"""), "1 tablespoon").replace(Regex("""\btbsp\b"""), "tablespoons")
            .replace(Regex("""\b1 tsp\b"""), "1 teaspoon").replace(Regex("""\btsp\b"""), "teaspoons")
            .replace(Regex("""\b1 min\b"""), "1 minute").replace(Regex("""\bmin\b"""), "minutes")
            .replace(Regex("""\b1 h\b"""), "1 hour").replace(Regex("""\bh\b"""), "hours")
            .replace(Regex("""(\d) s\b"""), "$1 seconds")
            .replace(Regex("""(\d) g\b"""), "$1 grams")
            .replace(Regex("""(\d) °C"""), "$1 degrees").replace(Regex("""(\d) °F"""), "$1 degrees Fahrenheit")
            .replace("≈ ", "about ")
    }
}
