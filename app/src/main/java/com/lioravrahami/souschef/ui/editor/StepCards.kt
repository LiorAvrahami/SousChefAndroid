package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigIconButton
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.theme.SousTheme

/**
 * One step: the sentence and below it what the app has understood, or what to wait for and how long. A tap anywhere on it is enough
 * to write on it; then it also shows the tools to move and delete it.
 */
@Composable
internal fun WritableCard(card: StepCard, isOpen: Boolean, isLast: Boolean, round: Int, actions: EditorActions, modifier: Modifier = Modifier) {
    val (id, text, seconds, source) = card.draft
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(isOpen) { if (isOpen) requester.requestFocus() }

    val frame = BorderStroke(3.dp, if (isOpen) MaterialTheme.colorScheme.primary else Color.Transparent)
    SousCard(
        modifier = modifier.border(frame, MaterialTheme.shapes.large),
        color = if (seconds == null) MaterialTheme.colorScheme.surfaceContainerLow else SousTheme.accents.timerContainer,
        onClick = {
            requester.requestFocus()
            keyboard?.show()
        },
        padding = PaddingValues(start = 16.dp, end = 20.dp, top = 18.dp, bottom = if (isOpen) 8.dp else 18.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StepNumber(card.number, card.draft.isWait)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WritingField(
                    text = text,
                    onText = { actions.write(id, it) },
                    placeholder = placeholder(card),
                    style = MaterialTheme.typography.titleMedium,
                    resetKey = round to source,
                    onEnter = { actions.finish(id) },
                    onPasteLines = actions::openPaste,
                    modifier = Modifier.focusRequester(requester).reportFocus(id, actions).testTag(TestTags.EDITOR_STEP),
                )
                if (seconds == null) Chips(card.chips) else TimeButton(seconds) { actions.changeTime(id) }
            }
        }
        if (isOpen) CardTools(card, isLast, actions)
    }
}

private fun placeholder(card: StepCard): String = when {
    card.draft.isWait -> "What for? e.g. Let the dough rise"
    card.number == 1 -> "e.g. Mix 2 cups flour with 1 tsp salt"
    else -> "What comes next?"
}

/** A card is open as long as the cursor is on it. */
@Composable
private fun Modifier.reportFocus(card: Int, actions: EditorActions): Modifier {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var isFocused by remember { mutableStateOf(false) }
    return onFocusChanged { now ->
        if (now.isFocused != isFocused) {
            isFocused = now.isFocused
            if (isFocused) actions.open(card)
            // Turning the phone takes the cursor away as well, but only for a moment.
            else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) actions.close(card)
        }
    }
}

@Composable
private fun CardTools(card: StepCard, isLast: Boolean, actions: EditorActions) {
    val id = card.draft.id
    val step = "step ${card.number}"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        BigIconButton(Icons.Default.KeyboardArrowUp, "Move $step up", { actions.move(id, -1) }, enabled = card.number > 1)
        BigIconButton(Icons.Default.KeyboardArrowDown, "Move $step down", { actions.move(id, 1) }, enabled = !isLast)
        BigIconButton(SousIcons.Timer, "Add a waiting time after $step", { actions.addWait(id) }, tint = SousTheme.accents.timer)
        BigIconButton(Icons.Default.Delete, "Delete $step", { actions.delete(id) }, tint = MaterialTheme.colorScheme.error)
    }
}

/** How long to wait; opens the egg timer. */
@Composable
private fun TimeButton(seconds: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = SousTheme.accents.alarm,
        contentColor = SousTheme.accents.onAlarm,
        modifier = Modifier.heightIn(min = 64.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(AmountFormatter.duration(seconds), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Icon(Icons.Default.Edit, contentDescription = "Change the time", modifier = Modifier.size(24.dp))
        }
    }
}

/** What the app has understood: amounts in grams and cups, temperatures, and the times that will start a timer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(chips: List<Chip>) {
    if (chips.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { ChipView(it) }
    }
}

@Composable
private fun ChipView(chip: Chip) {
    val scheme = MaterialTheme.colorScheme
    val accents = SousTheme.accents
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (chip.isTimer) accents.timerContainer else scheme.secondaryContainer,
        contentColor = if (chip.isTimer) accents.onTimerContainer else scheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (chip.isTimer) Icon(SousIcons.Timer, contentDescription = null, modifier = Modifier.size(22.dp))
            Text(chip.sentence(), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** "flour 240 g · 2 cups". When the name is long, the amount moves to the next line in one piece. */
private fun Chip.sentence() = buildAnnotatedString {
    if (name.isNotEmpty()) append(isolated(name) + " ")
    val amount = if (value.length <= SHORT) value.unbroken() else value.split(" · ").joinToString(" · ") { it.unbroken() }
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(amount) }
}

/** This many characters fit into one line of a card, even in large letters. */
private const val SHORT = 16

private fun String.unbroken() = replace(' ', '\u00A0')

/** Where a step was deleted. Stays until the next one is deleted, so there is no need to hurry. */
@Composable
internal fun DeletedCard(card: StepDraft, onBringBack: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Deleted: " + isolated(inOrder(card.text).ifBlank { AmountFormatter.duration(card.seconds ?: 0) }),
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onBringBack, Modifier.heightIn(min = 60.dp)) { Text("Undo", style = MaterialTheme.typography.titleMedium) }
        }
    }
}
