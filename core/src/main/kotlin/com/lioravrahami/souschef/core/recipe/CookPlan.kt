package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.AmountView

/**
 * A cooking session as the cook sees it: big pages, one thing at a time. Built by
 * `CookPlanner.plan` from a version, the values of a run and the batch size. The same input
 * always gives the same pages, so a page index survives the app being killed.
 */
data class CookPlan(
    /** Everything to get out of the cupboard before starting, in order of use, equal ingredients added up. */
    val gather: List<AmountCard>,
    val pages: List<CookPage>,
)

sealed interface CookPage {
    /** Stable identity of the page, e.g. "do-3", "wait-3-0", or "wait-3-0-2" for the other side. Timers are remembered by it. */
    val key: String

    /** Index of the recipe step the page comes from. */
    val stepIndex: Int

    /** Something to do. */
    data class Do(
        override val key: String,
        override val stepIndex: Int,
        /**
         * The instruction without the amounts that are shown as [cards]:
         * "Add 1.75[cups] of water and 1[tsp] salt" reads "Add water and salt".
         */
        val text: List<TextPiece>,
        /** The amounts of this step and of what it names from the list of a pasted recipe, to be shown big, in grams and in cups. */
        val cards: List<AmountCard>,
    ) : CookPage {
        val plainText: String get() = text.joinToString("") { it.text }
    }

    /** A wait with a timer. */
    data class Wait(
        override val key: String,
        override val stepIndex: Int,
        /** "Microwave", "Let the dough rise"; never blank ("Wait" if nothing better is known). */
        val label: String,
        val seconds: Int,
        /** The amount this wait is about (index into the values). The two sides of a steak share one. */
        val amountIndex: Int,
        /** The usual duration when this run deliberately differs from the recipe; else null. */
        val usualSeconds: Int? = null,
    ) : CookPage
}

/** A run of text; [strong] pieces are numbers the cook must notice, [changed] ones differ from the usual recipe. */
data class TextPiece(val text: String, val strong: Boolean = false, val changed: Boolean = false)

/** One ingredient amount, ready to display. */
data class AmountCard(
    /** Index into the values; null for a sum over several steps, for "the rest of the oil" and for "a pinch". */
    val amountIndex: Int?,
    /** "flour"; from the list of a pasted recipe with what it says there: "onion, finely chopped". */
    val name: String,
    val view: AmountView,
    /** What it usually is, when this run deliberately differs from the recipe; else null. */
    val usual: AmountView? = null,
)
