package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Units

/** What becomes of the version that was edited. */
internal enum class Way {
    /** The same dish in better words or numbers: the version itself changes and keeps its runs. */
    IN_PLACE,

    /** The new steps take its place, it goes to the archive. */
    REPLACE,

    /** Both stay, and experiments find out which one is better. */
    KEEP_BOTH,
}

/** The new steps have other amounts (or the same ones in another order or unit), so the runs so far do not fit them. */
internal data class Difference(
    /** Names of the ingredients that are new, and of those that are gone. */
    val added: List<String>,
    val removed: List<String>,
    /** Rated runs of the version that was edited. */
    val runs: Int,
    /** Name of the edited version when it is not the one that is normally cooked. */
    val otherVersion: String?,
)

/**
 * Saving a [draft] of a recipe that exists already. Everything here is a pure function of the recipe as it is at that moment, so
 * that it can run inside the database transaction and nothing that happened meanwhile gets lost.
 */
internal class RecipeEdit(private val draft: Draft, private val formatter: AmountFormatter, private val now: Long) {
    private val base = checkNotNull(draft.base) { "a new recipe is created, not edited" }
    private val written = draft.steps()

    /** What the cook has to decide about, or null when the version can simply be changed. */
    fun difference(recipe: RecipeDetails): Difference? = Revision(recipe).difference()

    fun applyTo(recipe: RecipeDetails, way: Way): RecipeDetails = Revision(recipe).run {
        when {
            way == Way.IN_PLACE && difference() == null -> changeVersion()
            else -> addVersion(replacing = way != Way.KEEP_BOTH)
        }
    }

    /** The edited version of [recipe] side by side with what the cook made of it. */
    private inner class Revision(private val recipe: RecipeDetails) {
        private val old = recipe.version(base.versionId) ?: recipe.current
            ?: RecipeVersion(recipeId = recipe.recipe.id, name = "Original", steps = emptyList())
        private val steps = if (old.steps == base.steps) written else draft.follow(old.steps).steps()
        private val new = Knobs.assign(steps, recipe.brain.knobs, old.steps, formatter.pantry)
        private val before = RecipeText.amounts(old.steps)
        private val after = RecipeText.amounts(new.steps)

        fun difference(): Difference? {
            val isSameDish = before.size == after.size && before.zip(after).all { (a, b) -> a.knobId == b.knobId && isSameUnit(a.unit, b.unit) }
            if (isSameDish || old.steps.isEmpty()) return null
            return Difference(
                added = after.ingredientsNotIn(before),
                removed = before.ingredientsNotIn(after),
                runs = recipe.doneTrials.count { it.versionId == old.id },
                otherVersion = old.name.takeIf { old.id != recipe.current?.id },
            )
        }

        fun changeVersion(): RecipeDetails {
            val changes = Changes(formatter).between(old.steps, null, after.map { it.value })
            val edited = old.copy(steps = new.steps, original = if (changes.isEmpty()) old.original else old.original ?: old.steps)
            val note = LabNote(
                recipeId = old.recipeId, createdAt = now, by = DecidedBy.COOK,
                text = "You changed ${changes.joinToString { it.text }}.",
                change = LabChange.RecipeImproved(old.id, before.map { it.value }, after.map { it.value }),
            )
            return withNewWords(currentVersionId = recipe.current?.id ?: old.id).copy(
                versions = recipe.versions.filterNot { it.id == old.id } + edited,
                labNotes = if (changes.isEmpty()) recipe.labNotes else recipe.labNotes + note,
            )
        }

        fun addVersion(replacing: Boolean): RecipeDetails {
            val version = RecipeVersion(recipeId = old.recipeId, name = newName(), steps = new.steps, parentVersionId = old.id, createdAt = now)
            val current = recipe.current?.id
            return withNewWords(currentVersionId = if (replacing && old.id == current) version.id else current).copy(
                versions = recipe.versions.map { if (replacing && it.id == old.id) it.copy(archived = true) else it } + version,
            )
        }

        /** Name, notes and knobs. Saving a recipe that went to the trash in the meantime takes it out again. */
        private fun withNewWords(currentVersionId: String?): RecipeDetails {
            val r = recipe.recipe
            return recipe.copy(
                recipe = r.copy(
                    name = if (draft.name == base.name) r.name else draft.name.trim(),
                    notes = if (draft.notes == base.notes) r.notes else draft.notes.trim(),
                    currentVersionId = currentVersionId,
                    deletedAt = null,
                    brain = r.brain.copy(knobs = new.knobs),
                ),
            )
        }

        /** "With cumin" says more than "Version 2". */
        private fun newName(): String {
            val difference = difference()
            val telling = listOfNotNull(
                difference?.added?.takeIf { it.isNotEmpty() }?.joinToString(" and ", prefix = "with "),
                difference?.removed?.takeIf { it.isNotEmpty() }?.joinToString(" or ", prefix = "without "),
            ).joinToString(", ").replaceFirstChar { it.uppercase() }
            val taken = recipe.versions.mapTo(HashSet()) { it.name }
            return if (telling.length in 1..LONGEST_NAME && telling !in taken) telling
            else generateSequence(recipe.versions.size + 1) { it + 1 }.map { "Version $it" }.first { it !in taken }
        }
    }

    private companion object {
        const val LONGEST_NAME = 40

        fun List<Amount>.ingredientsNotIn(others: List<Amount>): List<String> {
            val known = others.mapTo(HashSet()) { it.knobId }
            return filter { it.kind == AmountKind.INGREDIENT && it.knobId !in known && it.name.isNotBlank() }.map { it.name }.distinct()
        }

        /** "cup" and "cups", "min" and "minutes", "shake" and "shakes". Runs remember bare numbers, so any other unit would change their meaning. */
        fun isSameUnit(a: String, b: String): Boolean {
            val known = Units.parse(a)
            if (known != null) return known == Units.parse(b)
            val (short, long) = listOf(a.lowercase(), b.lowercase()).sortedBy { it.length }
            return long.startsWith(short) && (short.isNotEmpty() || long.isEmpty()) && long.removePrefix(short) in setOf("", "s", "es")
        }
    }
}
