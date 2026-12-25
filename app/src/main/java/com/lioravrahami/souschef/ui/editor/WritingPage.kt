package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import kotlinx.coroutines.launch

/** The recipe as a stack of cards: the name, one card per step, and what else can be added. */
@Composable
internal fun WritingPage(state: EditorState.Ready, list: LazyListState, actions: EditorActions) {
    SousScreen(
        title = if (state.isNew) "New recipe" else "Edit recipe",
        onBack = actions::leave,
        actions = { SaveButton(enabled = !state.isSaving, actions::save) },
    ) { padding ->
        val lastNumber = state.cards.maxOfOrNull { it.number }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.isResumed) item(key = "resumed") { ResumedCard(actions::startFresh) }
            item(key = "name") { NameCard(state, actions) }
            items(state.cards, key = { it.draft.id }, contentType = { it.draft.isDeleted }) { card ->
                val modifier = Modifier.animateItem()
                if (card.draft.isDeleted) DeletedCard(card.draft, { actions.bringBack(card.draft.id) }, modifier)
                else WritableCard(card, card.draft.id == state.openCard, isLast = card.number == lastNumber, state.round, actions, modifier)
            }
            item(key = "add") { AddButtons(state, actions, Modifier.animateItem()) }
            item(key = "notes") { NotesCard(state, actions, Modifier.animateItem()) }
        }
    }
    KeepInView(list, state)
    LaunchedEffect(state.missing) {
        when (state.missing?.part) {
            Missing.Part.NAME -> list.animateScrollToItem(state.cardsBegin - 1)
            Missing.Part.STEPS -> list.animateScrollToItem(state.cardsBegin + state.cards.size)
            null -> Unit
        }
    }
}

/** Place of the first card in the list: in front of it are the name and sometimes the welcome. */
private val EditorState.Ready.cardsBegin: Int get() = if (isResumed) 2 else 1

@Composable
private fun SaveButton(enabled: Boolean, onSave: () -> Unit) {
    Button(
        onClick = onSave,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        // Slim enough to leave the title on one line, even on a small phone.
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = Modifier.padding(end = 12.dp).heightIn(min = 64.dp).testTag(TestTags.EDITOR_SAVE),
    ) { Text("Save", style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun NameCard(state: EditorState.Ready, actions: EditorActions) {
    val requester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val isBlankPage = state.isNew && state.name.isEmpty() && state.cards.isEmpty()
    val isMissing = state.missing?.part == Missing.Part.NAME
    // A new recipe begins with its name: the keyboard is there already.
    LaunchedEffect(state.missing) { if (isMissing || isBlankPage) requester.requestFocus() }

    SousCard(onClick = { requester.requestFocus() }) {
        WritingField(
            text = state.name,
            onText = actions::rename,
            placeholder = "What is it called?",
            style = MaterialTheme.typography.headlineSmall,
            resetKey = state.round,
            onEnter = { if (state.cards.isEmpty()) actions.addStep() else focusManager.clearFocus() },
            onPasteLines = actions::openPaste,
            modifier = Modifier.focusRequester(requester).testTag(TestTags.EDITOR_NAME),
        )
        if (isMissing) {
            Text("It needs a name before I can save it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AddButtons(state: EditorState.Ready, actions: EditorActions, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.missing?.part == Missing.Part.STEPS) {
            Text("Write down at least one step, then I can save it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        BigButton(
            if (state.cards.none { it.number > 0 }) "First step" else "Next step",
            actions::addStep,
            Modifier.testTag(TestTags.EDITOR_NEW_STEP),
            icon = Icons.Default.Add,
        )
        BigButton("Waiting time", { actions.addWait(after = null) }, Modifier.testTag(TestTags.EDITOR_ADD_WAIT), ButtonRole.QUIET, SousIcons.Timer)
        BigButton("Paste a recipe", { actions.openPaste() }, role = ButtonRole.QUIET, icon = SousIcons.Paste)
    }
}

@Composable
private fun NotesCard(state: EditorState.Ready, actions: EditorActions, modifier: Modifier) {
    val requester = remember { FocusRequester() }
    SousCard(modifier, onClick = { requester.requestFocus() }) {
        Text("Notes", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        WritingField(
            text = state.notes,
            onText = actions::note,
            placeholder = "Where it comes from, what goes well with it …",
            style = MaterialTheme.typography.bodyLarge,
            resetKey = state.round,
            minLines = 2,
            modifier = Modifier.focusRequester(requester),
        )
    }
}

@Composable
private fun ResumedCard(onStartFresh: () -> Unit) {
    SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
        Text("Welcome back", style = MaterialTheme.typography.titleLarge)
        Text("I kept what you wrote last time. It is not saved yet.", style = MaterialTheme.typography.bodyLarge)
        TextAction("Throw it away", onStartFresh)
    }
}

/** While the open card grows, moves or loses room to the keyboard, everything on it stays visible. */
@Composable
private fun KeepInView(list: LazyListState, state: EditorState.Ready) {
    val id = state.openCard
    val place = state.cards.indexOfFirst { it.draft.id == id }
    LaunchedEffect(id, place) {
        if (id == null || place < 0) return@LaunchedEffect
        // Scrolling in jobs of its own, because a finger or the cursor may interrupt it. The watching has to go on.
        if (list.layoutInfo.visibleItemsInfo.none { it.key == id }) launch { list.animateScrollToItem(state.cardsBegin + place) }.join()
        snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.size to list.layoutInfo.viewportSize.height }
            .collect { launch { list.animateScrollBy(list.distanceToView(id).toFloat()) } }
    }
}

/** How far to scroll until the whole item [key] can be seen; 0 when it already can, or when it is taller than the screen. */
private fun LazyListState.distanceToView(key: Any): Int = with(layoutInfo) {
    val item = visibleItemsInfo.firstOrNull { it.key == key } ?: return 0
    val top = viewportStartOffset + beforeContentPadding
    val bottom = viewportEndOffset - afterContentPadding
    when {
        item.size > bottom - top -> 0
        item.offset + item.size > bottom -> item.offset + item.size - bottom
        item.offset < top -> item.offset - top
        else -> 0
    }
}
