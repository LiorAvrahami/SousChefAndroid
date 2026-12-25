package com.lioravrahami.souschef.core.recipe

/** Works out what the cook has to get out of the cupboard before starting. */
internal class Cupboard(private val batch: Batch, private val getReady: GetReady) {
    /** Cards for all [ingredients] of a recipe in order of use, equal ones added up. */
    fun gather(ingredients: List<Amount>): List<AmountCard> {
        val groups = ArrayList<MutableList<Amount>>()
        for (amount in ingredients.filter(::isNeeded)) {
            val name = Words.ingredient(amount.name)
            val same = groups.filter { Words.ingredient(it[0].name) == name }
            // "100[g] of the flour" was counted when the flour came out of the cupboard.
            val isPartOfEarlier = IngredientList.OF_THE.containsMatchIn(batch.around(amount).after)
            if (isPartOfEarlier && (same.isNotEmpty() || name.lastOrNull() in MADE_WHEN_TAKEN_FROM)) continue
            val group = same.firstOrNull { batch.canAdd(it[0], amount) }
            if (group == null) groups += mutableListOf(amount) else group += amount
        }
        return groups.map(::card) + getReady.cardsWithoutNumber()
    }

    private fun card(group: List<Amount>): AmountCard =
        if (group.size > 1) batch.sum(group) else getReady.cardOf(group[0]) ?: batch.card(group[0])

    /** What each piece gets is no total, and what is on the list of a pasted recipe is there with everything that is taken from it. */
    private fun isNeeded(amount: Amount) = !batch.isPerPiece(amount) && amount !in getReady.parts && !isMade(Words.ingredient(amount.name))

    /** Dough and pasta water come from the pot, unless somebody buys them: "can of cherry pie filling", "filo dough". */
    private fun isMade(name: List<String>): Boolean = when {
        name.isEmpty() || name.any { it in Words.PORTIONS || it in BOUGHT } -> false
        name.last() in WATER || name.first() == "מי" -> name.any { it in COOKING }
        else -> isMixed(name)
    }

    companion object {
        private val MADE = "batter dough filling mixture בצק הבצק בלילה הבלילה מלית המלית מילוי המילוי תערובת התערובת".split(' ').toSet()
        private val WATER = setOf("water", "liquid")
        private val COOKING = "pasta cooking starchy soaking reserved פסטה הפסטה בישול הבישול השריה".split(' ').toSet()
        private val BOUGHT = "puff filo phyllo bought ready frozen".split(' ').toSet()

        /** Bought as well, but not when it says "2[tbsp] of the sauce". */
        private val MADE_WHEN_TAKEN_FROM = MADE + WATER + setOf("marinade", "sauce", "glaze", "topping")

        /** Whether the ingredient with this [name] was mixed by the cook a moment ago: "pizza dough", but not "filo dough". */
        fun isMixed(name: List<String>): Boolean = name.lastOrNull() in MADE && name.none { it in Words.PORTIONS || it in BOUGHT }
    }
}
