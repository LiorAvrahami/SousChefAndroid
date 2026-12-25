package com.lioravrahami.souschef.ui.editor

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.PastedRecipe
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the editor knows. */
private data class Work(
    /** The recipe as it was before the cook changed anything. */
    val start: Draft,
    val draft: Draft,
    val chips: Map<Int, List<Chip>>,
    val openCard: Int? = null,
    val dial: OpenDial? = null,
    /** What was understood of the pasted text. */
    val read: ReadRecipe? = null,
    val help: Help = Help.Offered,
    val question: Difference? = null,
    val isResumed: Boolean = false,
    val missing: Missing? = null,
    val farewell: Farewell? = null,
    val isSaving: Boolean = false,
    val hasFailed: Boolean = false,
    val outcome: Outcome? = null,
    val round: Int = 0,
) {
    val isChanged: Boolean get() = !draft.saysTheSameAs(start)
}

/** The egg timer for [card], or for a new waiting time that goes to [place]. */
private data class OpenDial(val card: Int?, val place: Int, val seconds: Int)

/**
 * Writes a new recipe ([recipeId] null) or edits one. Whatever the cook types goes into a [Draft], which is also kept in a file
 * until it is saved or thrown away: so it survives rotation, the death of the app and leaving by accident.
 */
internal class EditorViewModel(
    private val app: AppContainer,
    private val recipeId: String?,
    private val versionId: String?,
    private val drafts: DraftStore,
    /** Reads a pasted text. Takes a minute or two, or throws an [LlmException]. */
    private val sousChefReads: suspend (String) -> PastedRecipe = app.laboratory::importRecipe,
) : ViewModel(), EditorActions {
    private val key = if (recipeId == null) "new" else "$recipeId-${versionId.orEmpty()}"
    private val work = MutableStateFlow<Work?>(null)
    private val isGone = MutableStateFlow(false)
    private var sousChef: Job? = null

    /**
     * What takes time was done before, so this stays on the main thread: the others may all be busy working out an experiment,
     * and Enter must open the next step at once.
     */
    val state: StateFlow<EditorState> = combine(work, isGone, app.settings.choices) { w, gone, choices ->
        if (gone) EditorState.Gone else w?.present(hasHelp = choices.brainConnected) ?: EditorState.Loading
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EditorState.Loading)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val kept = withContext(Dispatchers.IO) { drafts.read(key) }
            val start = if (recipeId == null) Draft() else original(recipeId, kept)
            if (start == null) {
                isGone.value = true
                return@launch
            }
            begin(start, kept)
            launch { understandCards() }
            launch { understandPasted() }
            launch { keepDraft() }
            if (recipeId != null) launch { followRecipe(recipeId) }
        }
    }

    // ---------------------------------------------------------------- behind the scenes

    /** The recipe as it is stored, null when it is gone. A draft goes on with the version it began with. */
    private suspend fun original(recipeId: String, kept: Draft?): Draft? {
        val details = app.repository.details(recipeId)?.takeIf { it.recipe.deletedAt == null } ?: return null
        return Draft.of(details.recipe, details.version(kept?.base?.versionId) ?: details.version(versionId) ?: details.current)
    }

    private fun begin(start: Draft, kept: Draft?) {
        val unsaved = kept?.follow(start.base?.steps.orEmpty())?.takeIf { !it.saysTheSameAs(start) }
        val draft = unsaved ?: start
        work.value = Work(start, draft, understand(draft, app.formatter.value), isResumed = unsaved != null)
    }

    private fun understand(draft: Draft, formatter: AmountFormatter): Map<Int, List<Chip>> = safely {
        val steps = draft.cards.mapNotNull { card -> card.toStep()?.let { card.id to it } }
        steps.map { it.first }.zip(Understanding.of(steps.map { it.second }, formatter)).toMap()
    }.orEmpty()

    /** A draft comes back until it is saved. If its text could stop the app, the cook would never get into the recipe again. */
    private fun <T> safely(read: () -> T): T? = try {
        read()
    } catch (e: RuntimeException) {
        Log.e("SousChef", "Not understood", e)
        null
    }

    private fun <T> changesOf(part: (Draft) -> T): Flow<T> = work.mapNotNull { it?.draft }.map { part(it) }.distinctUntilChanged()

    /** Looks at the cards again as soon as the cook pauses for a moment. */
    private suspend fun understandCards() =
        combine(changesOf { it.cards }, app.formatter) { _, formatter -> formatter }.collectLatest { formatter ->
            delay(TYPING_PAUSE_MS)
            val draft = work.value?.draft ?: return@collectLatest
            val chips = understand(draft, formatter)
            work.update { it?.copy(chips = chips) }
        }

    private suspend fun understandPasted() = changesOf { it.pasted }.collectLatest { text ->
        delay(TYPING_PAUSE_MS)
        val recipe = readMyself(text)
        // Sous Chef may have been quicker.
        work.update { if (it == null || it.help == Help.Done) it else it.copy(read = recipe) }
    }

    /** Null as long as there is no text; without steps if they could not be found. */
    private fun readMyself(text: String): ReadRecipe? =
        if (text.isBlank()) null else safely { RecipeText.parsePasted(text).read() } ?: ReadRecipe(null, emptyList())

    private fun PastedRecipe.read() = ReadRecipe(name, steps.mapIndexed { i, step -> StepDraft.of(i, step) }, notes, nameIsGuess)

    private suspend fun keepDraft() = changesOf { it }.collectLatest {
        delay(KEEP_AFTER_MS)
        withContext(Dispatchers.IO) { keepNow() }
    }

    /** Locked, so that a draft that was just saved or thrown away cannot come back. */
    private fun keepNow() = synchronized(drafts) {
        val w = work.value
        when {
            w == null || w.isSaving || w.outcome != null -> Unit
            w.isChanged -> drafts.write(key, w.draft)
            else -> drafts.delete(key)
        }
    }

    /** What Sous Chef does to the recipe while the cook is writing. */
    private suspend fun followRecipe(recipeId: String) = app.repository.observe(recipeId).collect { details ->
        val now = details?.version(work.value?.draft?.base?.versionId)?.steps ?: return@collect
        change { it.copy(start = it.start.follow(now), draft = it.draft.follow(now)) }
    }

    /** Swiped away in the middle of a word: that word is kept, too. */
    override fun onCleared() {
        app.scope.launch(Dispatchers.IO) { keepNow() }
    }

    private fun Work.present(hasHelp: Boolean): EditorState.Ready {
        var number = 0
        return EditorState.Ready(
            isNew = draft.base == null,
            name = draft.name,
            notes = draft.notes,
            cards = draft.cards.map { StepCard(it, if (it.isDeleted) 0 else ++number, chips[it.id].orEmpty()) },
            openCard = openCard,
            page = page(hasHelp),
            isResumed = isResumed,
            missing = missing,
            farewell = farewell,
            isSaving = isSaving,
            hasFailed = hasFailed,
            outcome = outcome,
            round = round,
        )
    }

    private fun Work.page(hasHelp: Boolean): Page = when {
        question != null -> Page.Question(question)
        dial != null -> Page.Dial(dial.seconds)
        draft.isPasting -> Page.Paste(
            text = draft.pasted,
            recipe = read,
            help = if (help == Help.Offered && !hasHelp) Help.None else help,
            isAddition = draft.cards.any { !it.isDeleted && !it.isBlank },
        )
        else -> Page.Writing
    }

    // ---------------------------------------------------------------- writing

    private inline fun change(block: (Work) -> Work) = work.update { w -> if (w == null || w.isSaving || w.outcome != null) w else block(w) }

    private inline fun changeDraft(block: (Draft) -> Draft) = change { it.copy(draft = block(it.draft)) }

    override fun rename(name: String) = change { it.copy(draft = it.draft.copy(name = name), missing = null) }

    override fun note(notes: String) = changeDraft { it.copy(notes = notes) }

    override fun write(card: Int, text: String) = change { w -> w.copy(draft = w.draft.change(card) { it.copy(text = text) }, missing = null) }

    override fun open(card: Int) = change { it.copy(openCard = card) }

    override fun close(card: Int) = change { w ->
        val stillOpen = w.openCard.takeIf { it != card }
        w.copy(openCard = stillOpen, draft = w.draft.withoutBlankCards(except = stillOpen))
    }

    override fun finish(card: Int) = change { w ->
        val isWritten = w.draft.card(card)?.isBlank == false
        // Enter on an empty card means: that was the last step.
        if (isWritten) w.withNewCard(w.draft.placeBehind(card)) else w.copy(draft = w.draft.withoutBlankCards(), openCard = null)
    }

    override fun addStep() = change { it.withNewCard(it.draft.placeBehind(null)) }

    private fun Work.withNewCard(place: Int, seconds: Int? = null): Work {
        val new = draft.insert(place, seconds = seconds)
        return copy(draft = new.withoutBlankCards(except = new.lastId), openCard = new.lastId, missing = null)
    }

    override fun move(card: Int, by: Int) = changeDraft { it.move(card, by) }

    override fun delete(card: Int) = change { w -> w.copy(draft = w.draft.delete(card), openCard = w.openCard.takeIf { it != card }) }

    override fun bringBack(card: Int) = changeDraft { d -> d.change(card) { it.copy(isDeleted = false) } }

    // ---------------------------------------------------------------- waiting times

    override fun addWait(after: Int?) = change { w ->
        w.copy(dial = OpenDial(null, w.draft.placeBehind(after), NEW_WAIT_SECONDS), draft = w.draft.withoutBlankCards(), openCard = null)
    }

    override fun changeTime(card: Int) = change { w ->
        val seconds = w.draft.card(card)?.seconds ?: return@change w
        w.copy(dial = OpenDial(card, w.draft.placeBehind(card), seconds), draft = w.draft.withoutBlankCards(), openCard = null)
    }

    override fun setTime(seconds: Int) = change { w ->
        val dial = w.dial ?: return@change w
        if (dial.card == null) w.copy(dial = null).withNewCard(dial.place, seconds)
        else w.copy(dial = null, draft = w.draft.change(dial.card) { it.copy(seconds = seconds) })
    }

    // ---------------------------------------------------------------- pasting

    override fun openPaste(text: String) {
        if (text.isNotBlank()) paste(text)
        change { it.copy(draft = it.draft.withoutBlankCards().copy(isPasting = true), openCard = null) }
    }

    override fun paste(text: String) {
        val old = work.value?.draft?.pasted.orEmpty()
        rewritePasted(if (old.isBlank()) text.trim() else old.trimEnd() + "\n\n" + text.trim())
        change { it.copy(round = it.round + 1) }
    }

    override fun rewritePasted(text: String) {
        sousChef?.cancel()
        change { it.copy(draft = it.draft.copy(pasted = text), help = Help.Offered) }
    }

    override fun clearPasted() {
        rewritePasted("")
        change { it.copy(round = it.round + 1) }
    }

    override fun askSousChef() {
        val text = work.value?.draft?.pasted?.takeIf { it.isNotBlank() } ?: return
        sousChef?.cancel()
        change { it.copy(help = Help.Reading) }
        sousChef = viewModelScope.launch(Dispatchers.Default) {
            try {
                val recipe = sousChefReads(text).read()
                answered { it.copy(read = recipe, help = Help.Done) }
            } catch (e: LlmException) {
                answered { it.copy(help = Help.Failed(e.message.orEmpty())) }
            }
        }
    }

    /** Only while somebody waits for it: an answer that comes too late must not replace a newer text. */
    private fun answered(answer: (Work) -> Work) = change { if (it.help == Help.Reading) answer(it) else it }

    override fun stopSousChef() {
        sousChef?.cancel()
        change { it.copy(help = Help.Offered) }
    }

    override fun usePasted() {
        sousChef?.cancel()
        viewModelScope.launch(Dispatchers.Default) {
            val w = work.value ?: return@launch
            // Read once more, because the last words may be only a moment old.
            val recipe = if (w.help == Help.Done) w.read else readMyself(w.draft.pasted)
            if (recipe == null || recipe.steps.isEmpty()) return@launch
            change { if (it.draft.isPasting) it.withSteps(recipe) else it }
        }
    }

    private fun Work.withSteps(recipe: ReadRecipe): Work {
        // The recipe has a name already, so what was only a guess may be its first step. One too many can be thrown out, a lost one is missed too late.
        val first = recipe.name?.takeIf { recipe.nameIsGuess && draft.name.isNotBlank() && !draft.name.trim().equals(it.trim(), ignoreCase = true) }
        val longer = draft.append(listOfNotNull(first?.let { Step.Text(it) }) + recipe.steps.mapNotNull { it.source })
        return copy(
            draft = longer.copy(
                name = longer.name.ifBlank { recipe.name.orEmpty() },
                notes = listOf(longer.notes.trim(), recipe.notes.trim()).filter { it.isNotEmpty() }.joinToString("\n\n"),
                pasted = "",
                isPasting = false,
            ),
            read = null,
            help = Help.Offered,
            missing = null,
        )
    }

    override fun closePage() = change { it.copy(draft = it.draft.copy(isPasting = false), dial = null, question = null) }

    // ---------------------------------------------------------------- saving and leaving

    override fun save() {
        val w = work.value ?: return
        val missing = when {
            w.draft.name.isBlank() -> Missing.Part.NAME
            w.draft.cards.all { it.isBlank || it.isDeleted } -> Missing.Part.STEPS
            else -> null
        }
        when {
            missing != null -> change { it.copy(missing = Missing(missing, tries = (it.missing?.tries ?: 0) + 1)) }
            w.isChanged -> store(way = null)
            else -> end(Outcome.Left)
        }
    }

    override fun saveAs(way: Way) = store(way)

    /** [way] is null as long as the cook was not asked. */
    private fun store(way: Way?) {
        val w = work.value ?: return
        if (w.isSaving || w.outcome != null) return
        work.update { it?.copy(isSaving = true, question = null) }
        // The app's own scope: what was written gets saved even when the screen closes right now.
        app.scope.launch {
            try {
                val question = if (way == null) questionAbout(w.draft) else null
                if (question != null) goOn { it.copy(question = question) } else saved(persist(w.draft, way ?: Way.IN_PLACE))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SousChef", "Saving failed", e)
                goOn { it.copy(hasFailed = true) }
            }
        }
    }

    /** Not saved yet, so the draft has to be kept again. */
    private suspend fun goOn(change: (Work) -> Work) {
        work.update { it?.copy(isSaving = false)?.let(change) }
        withContext(Dispatchers.IO) { keepNow() }
    }

    private suspend fun questionAbout(draft: Draft): Difference? =
        recipeId?.let { app.repository.details(it) }?.let { edit(draft).difference(it) }

    /** Returns the id of the recipe. One that was deleted for good in the meantime is written down as a new one. */
    private suspend fun persist(draft: Draft, way: Way): String {
        val edited = recipeId?.let { id -> app.repository.update(id) { edit(draft).applyTo(it, way) } }
        return edited?.recipe?.id ?: app.repository.create(draft.name, draft.steps(), draft.notes).id
    }

    private fun edit(draft: Draft) = RecipeEdit(draft, app.formatter.value, System.currentTimeMillis())

    private fun saved(id: String) {
        app.brain.run { afterEdit(id) }
        end(Outcome.Saved(id))
    }

    override fun leave() {
        val w = work.value
        if (w?.isChanged == true) change { it.copy(farewell = Farewell.LEAVE) } else end(Outcome.Left)
    }

    override fun startFresh() = change { it.copy(farewell = Farewell.START_FRESH) }

    override fun keepWriting() = change { it.copy(farewell = null) }

    override fun throwAway() {
        if (work.value?.farewell == Farewell.LEAVE) end(Outcome.Left)
        else change { it.copy(draft = it.start, farewell = null, openCard = null, isResumed = false, missing = null, round = it.round + 1) }
    }

    private fun end(outcome: Outcome) {
        sousChef?.cancel()
        work.update { it?.copy(outcome = outcome) }
        app.scope.launch(Dispatchers.IO) { synchronized(drafts) { drafts.delete(key) } }
    }

    override fun forgetFailure() = work.update { it?.copy(hasFailed = false) }

    private companion object {
        /** Long enough not to disturb the typing, short enough to feel immediate. */
        const val TYPING_PAUSE_MS = 150L
        const val KEEP_AFTER_MS = 500L
        const val NEW_WAIT_SECONDS = 300
    }
}
