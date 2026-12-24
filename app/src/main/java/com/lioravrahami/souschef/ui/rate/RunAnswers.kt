package com.lioravrahami.souschef.ui.rate

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the cook can do on the form. */
internal interface RunFormActions {
    fun score(score: Double)

    /** A tap on the low (-1), the middle (0) or the high (1) part of a taste scale. */
    fun taste(axisId: String, side: Int)

    fun comment(text: String)

    /** One step more or less of an amount. */
    fun amount(index: Int, up: Boolean)
}

/** Holds the cook's answers while a form is open. Lives in a view model and is used on the main thread. */
internal class RunAnswers(
    /** Knows how the amounts are measured; null while they cannot be changed. */
    private val amounts: () -> RunAmounts?,
    private val onChange: () -> Unit = {},
) : RunFormActions {
    /** Null until [open]. Compose state, because a text field has to see its own letters without a detour. */
    var draft by mutableStateOf<RunDraft?>(null)
        private set

    private val currentValues = MutableStateFlow<List<Double>?>(null)

    /** The amounts alone: the only answers that other texts on the page are made of. */
    val values: StateFlow<List<Double>?> = currentValues.asStateFlow()

    fun open(draft: RunDraft) {
        this.draft = draft
        currentValues.value = draft.values
    }

    fun change(block: (RunDraft) -> RunDraft) {
        val old = draft ?: return
        val new = block(old)
        if (new == old) return
        open(new)
        onChange()
    }

    override fun score(score: Double) = change { it.copy(score = score) }

    override fun taste(axisId: String, side: Int) = change { it.tasted(axisId, side) }

    override fun comment(text: String) = change { it.copy(comment = text) }

    override fun amount(index: Int, up: Boolean) = change { draft ->
        val next = draft.values.getOrNull(index)?.let { amounts()?.step(index, it, up) } ?: return@change draft
        draft.copy(values = draft.values.toMutableList().also { it[index] = next })
    }
}
