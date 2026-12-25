package com.lioravrahami.souschef.ui.editor

import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.Immutable
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** One card of the editor: something to do or, with [seconds], something to wait for. */
@Immutable
@Serializable
internal data class StepDraft(
    val id: Int,
    /** What the cook reads and types: the sentence without brackets, or what is being waited for. */
    val text: String = "",
    val seconds: Int? = null,
    /** The step this card was made from. It knows the cook's own brackets and the identity of every amount. */
    val source: Step? = null,
    /** Thrown out, but the cook can still bring it back. */
    val isDeleted: Boolean = false,
) {
    val isWait: Boolean get() = seconds != null

    /** Nothing written yet, so not a step. */
    val isBlank: Boolean get() = !isWait && text.isBlank()

    val isUntouched: Boolean get() = source != null && copy(isDeleted = false) == of(id, source)

    /** The step as it is stored, or null when there is none. */
    fun toStep(): Step? = when {
        isDeleted || isBlank -> null
        seconds != null -> (source as? Step.Wait ?: Step.Wait(seconds = seconds)).copy(label = text.trim(), seconds = seconds)
        else -> toTextStep(source as? Step.Text ?: Step.Text(""))
    }

    private fun toTextStep(old: Step.Text): Step.Text {
        val stored = PlainText.toStored(text, old.text)
        return if (stored == old.text) old else Step.Text(stored, knobs = keptKnobs(old, stored))
    }

    /**
     * The knobs of [old] for all amounts of [text] that are clearly still the same. The others stay blank; for them
     * `Knobs.assign` compares the whole recipe when it is saved.
     */
    private fun keptKnobs(old: Step.Text, text: String): List<String> {
        fun key(amount: Amount) = amount.kind to amount.name.lowercase()
        val before = RecipeText.amounts(listOf(old)).groupBy(::key)
        val after = RecipeText.amounts(listOf(Step.Text(text)))
        val namesakes = after.groupBy(::key)
        return after.map { amount ->
            val same = namesakes.getValue(key(amount))
            before[key(amount)]?.takeIf { it.size == same.size }?.get(same.indexOf(amount))?.knobId.orEmpty()
        }
    }

    companion object {
        fun of(id: Int, step: Step): StepDraft = when (step) {
            is Step.Text -> StepDraft(id, PlainText.of(step.text), source = step)
            is Step.Wait -> StepDraft(id, step.label, step.seconds, step)
        }
    }
}

/** A recipe while it is being written. */
@Serializable
internal data class Draft(
    val name: String = "",
    val notes: String = "",
    val cards: List<StepDraft> = emptyList(),
    /** What the cook started from; null for a new recipe. */
    val base: Base? = null,
    /** The text on the "Paste a recipe" page. */
    val pasted: String = "",
    /** Whether that page is open. */
    val isPasting: Boolean = false,
    /** Id of the card that was added last. */
    val lastId: Int = 0,
) {
    /** The version being edited and the recipe around it, as they were when the cook started. */
    @Serializable
    data class Base(val versionId: String, val name: String, val notes: String, val steps: List<Step>)

    fun steps(): List<Step> = cards.mapNotNull { it.toStep() }

    fun card(id: Int): StepDraft? = cards.firstOrNull { it.id == id }

    /** Whether the cook would lose nothing if this were replaced by [other]. */
    fun saysTheSameAs(other: Draft): Boolean = content() == other.content()

    private fun content() = listOf(name.trim(), notes.trim(), pasted.trim(), cards.filter { !it.isDeleted && !it.isBlank })

    fun change(id: Int, change: (StepDraft) -> StepDraft): Draft = copy(cards = cards.map { if (it.id == id) change(it) else it })

    /** The place behind card [id], or the place of the card itself while nothing is written on it; null = the end. */
    fun placeBehind(id: Int?): Int {
        val at = cards.indexOfFirst { it.id == id }
        return if (at < 0) cards.size else if (cards[at].isBlank) at else at + 1
    }

    /** Puts a new card at [place]; its id is the new [lastId]. */
    fun insert(place: Int, seconds: Int? = null): Draft {
        val card = StepDraft(lastId + 1, seconds = seconds)
        return copy(cards = cards.toMutableList().apply { add(place.coerceIn(0, size), card) }, lastId = card.id)
    }

    /** Empty cards disappear by themselves as soon as the cook turns to something else. */
    fun withoutBlankCards(except: Int? = null): Draft = copy(cards = cards.filterNot { it.isBlank && it.id != except })

    /** Swaps the card with its neighbour, [by] = -1 for up and 1 for down. */
    fun move(id: Int, by: Int): Draft {
        val from = cards.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = generateSequence(from + by) { it + by }.takeWhile { it in cards.indices }.firstOrNull { !cards[it].isDeleted } ?: return this
        return copy(cards = cards.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Only the card deleted last can be brought back; the ones before it are gone for good. */
    fun delete(id: Int): Draft =
        copy(cards = cards.filterNot { it.isDeleted || it.id == id && it.isBlank }).change(id) { it.copy(isDeleted = true) }

    /** Adds steps that come from somewhere else at the end. */
    fun append(steps: List<Step>): Draft {
        val new = steps.mapIndexed { i, step -> StepDraft.of(lastId + 1 + i, step) }
        return copy(cards = withoutBlankCards().cards + new, lastId = lastId + new.size)
    }

    /** Sous Chef may improve the numbers of a recipe while the cook is writing: cards the cook has not touched take them over. */
    fun follow(now: List<Step>): Draft {
        val before = base?.steps ?: return this
        if (before == now || before.size != now.size) return this
        val fresh = before.zip(now).toMap()
        return copy(
            base = base.copy(steps = now),
            cards = cards.map { card ->
                val step = fresh[card.source]
                if (step == null || !card.isUntouched) card else StepDraft.of(card.id, step).copy(isDeleted = card.isDeleted)
            },
        )
    }

    companion object {
        fun of(recipe: Recipe, version: RecipeVersion?): Draft {
            val steps = version?.steps.orEmpty()
            return Draft(recipe.name, recipe.notes, base = Base(version?.id.orEmpty(), recipe.name, recipe.notes, steps)).append(steps)
        }
    }
}

/** Unsaved recipes, a small file for each, so that neither a phone call nor an empty battery costs the cook a word. */
internal class DraftStore(private val folder: File) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(key: String) = AtomicFile(File(folder, key.filter { it.isLetterOrDigit() || it == '-' }.take(100) + ".json"))

    /** Null when there is none, or one that cannot be read any more. */
    fun read(key: String): Draft? = try {
        json.decodeFromString(Draft.serializer(), file(key).readFully().decodeToString())
    } catch (e: IOException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    /** Not possible when the phone is full. No reason to disturb the cook: the editor still has everything. */
    fun write(key: String, draft: Draft) {
        val file = file(key)
        var stream: FileOutputStream? = null
        try {
            folder.mkdirs()
            stream = file.startWrite()
            stream.write(json.encodeToString(Draft.serializer(), draft).encodeToByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            Log.w("SousChef", "Draft not kept", e)
            file.failWrite(stream)
        }
    }

    fun delete(key: String) = file(key).delete()
}
