package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.AmountFormatter

/** A card in short: "flour 183 g". */
internal fun AmountCard.line() = "$name ${view.written}"

/** The pages in short, for comparing whole recipes: "Mix in the flour. > flour 183 g" and "(Bake 20 min)". */
internal fun CookPlan.lines(): List<String> = pages.map { page ->
    when (page) {
        is CookPage.Do -> page.plainText + if (page.cards.isEmpty()) "" else page.cards.joinToString(prefix = " > ") { it.line() }
        is CookPage.Wait -> "(${page.label} ${AmountFormatter.duration(page.seconds)})"
    }
}
