package com.lioravrahami.souschef.ui.editor

import androidx.compose.runtime.Immutable

internal sealed interface EditorState {
    data object Loading : EditorState

    /** The recipe was deleted. */
    data object Gone : EditorState

    data class Ready(
        val isNew: Boolean,
        val name: String,
        val notes: String,
        val cards: List<StepCard>,
        /** The card that is being written on. */
        val openCard: Int?,
        val page: Page,
        /** Shows what an earlier visit left unsaved. */
        val isResumed: Boolean,
        /** What has to be written before the recipe can be saved; null while the cook has not tried. */
        val missing: Missing?,
        /** The cook wants to go, but something is not saved yet: asks whether it may be lost. */
        val farewell: Farewell?,
        val isSaving: Boolean,
        val hasFailed: Boolean,
        /** Set when the cook is done here. */
        val outcome: Outcome?,
        /** Counts how often everything was replaced at once: fields then have to forget what was typed. */
        val round: Int,
    ) : EditorState
}

/** A card with everything there is to show on it. */
@Immutable
internal data class StepCard(val draft: StepDraft, val number: Int, val chips: List<Chip>)

/** [tries] counts, so that every press of "Save" gets an answer. */
internal data class Missing(val part: Part, val tries: Int) {
    enum class Part { NAME, STEPS }
}

/** What comes after unsaved work was thrown away. */
internal enum class Farewell { LEAVE, START_FRESH }

internal sealed interface Outcome {
    data class Saved(val recipeId: String) : Outcome

    /** Nothing to save, or nothing worth saving. */
    data object Left : Outcome
}

/** What fills the screen. */
internal sealed interface Page {
    data object Writing : Page

    /** The egg timer, for a new waiting time or an old one. */
    data class Dial(val seconds: Int) : Page

    /** [isAddition] when there are steps already, which stay. */
    data class Paste(val text: String, val recipe: ReadRecipe?, val help: Help, val isAddition: Boolean = false) : Page

    /** Other ingredients: does the recipe change, or are there two of them now? */
    data class Question(val difference: Difference) : Page
}

/** What was understood of a pasted text. Without [steps] nothing was. */
@Immutable
internal data class ReadRecipe(
    val name: String?,
    val steps: List<StepDraft>,
    val notes: String = "",
    /** The [name] may just as well be the first step. */
    val nameIsGuess: Boolean = false,
)

/** Whether Sous Chef reads the pasted text, too. */
internal sealed interface Help {
    /** No AI is connected. */
    data object None : Help
    data object Offered : Help
    data object Reading : Help

    /** The recipe on the page is Sous Chef's reading. */
    data object Done : Help
    data class Failed(val why: String) : Help
}

/** Everything the cook can do in the editor. */
internal interface EditorActions {
    fun rename(name: String)
    fun note(notes: String)
    fun write(card: Int, text: String)

    /** The cursor went to a card, or left it. */
    fun open(card: Int)
    fun close(card: Int)

    /** Enter: this step is written, on to the next one. */
    fun finish(card: Int)
    fun addStep()

    /** Opens the dial for a new waiting time behind card [after], null = at the end. */
    fun addWait(after: Int?)

    /** Opens the dial for the time of a waiting card. */
    fun changeTime(card: Int)
    fun setTime(seconds: Int)
    fun move(card: Int, by: Int)
    fun delete(card: Int)
    fun bringBack(card: Int)

    /** Opens the page for pasted recipes; [text] is added to what may still be there. */
    fun openPaste(text: String = "")

    /** Adds something from the clipboard. */
    fun paste(text: String)

    /** The pasted text was changed by hand. */
    fun rewritePasted(text: String)
    fun clearPasted()
    fun askSousChef()
    fun stopSousChef()
    fun usePasted()

    /** Back to the cards from any other page. */
    fun closePage()
    fun save()

    /** Answers [Page.Question]. */
    fun saveAs(way: Way)
    fun forgetFailure()

    /** Leaves, or asks first when that would lose something. */
    fun leave()

    /** Asks whether everything that is not saved may be forgotten. */
    fun startFresh()

    /** Answers [EditorState.Ready.farewell]. */
    fun throwAway()
    fun keepWriting()
}
