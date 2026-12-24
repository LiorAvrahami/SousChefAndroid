package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.BigIconButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen

/** A recipe from a web page, a chat or an old note: paste it, look at what was understood, use it. */
@Composable
internal fun PastePage(page: Page.Paste, round: Int, actions: EditorActions) {
    val steps = page.recipe?.steps.orEmpty()
    SousScreen(
        title = "Paste a recipe",
        onBack = actions::closePage,
        bottomBar = { if (steps.isNotEmpty()) UseButton(steps.size, page.isAddition, actions::usePasted) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "paste") { PasteButtons(isFirst = page.text.isBlank(), actions) }
            item(key = "text") { PastedText(page.text, round, actions::rewritePasted) }
            if (page.text.isNotBlank()) {
                item(key = "help") { SousChefHelp(page.help, hasSteps = steps.isNotEmpty(), actions) }
                if (page.recipe != null) item(key = "title") { Understood(page) }
                items(steps, key = { it.id }) { StepLine(it) }
            }
        }
    }
}

@Composable
private fun UseButton(steps: Int, isAddition: Boolean, onUse: () -> Unit) {
    BigButton(
        (if (isAddition) "Add " else "Use ") + if (steps == 1) "this step" else "these $steps steps",
        onUse,
        Modifier.imePadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
    )
}

@Composable
private fun PasteButtons(isFirst: Boolean, actions: EditorActions) {
    val clipboard = LocalClipboardManager.current
    var isClipboardEmpty by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BigButton(
                if (isFirst) "Paste" else "Paste more",
                onClick = {
                    // Read only now: the phone tells the cook every time an app looks at the clipboard.
                    val copied = clipboard.getText()?.text.orEmpty()
                    isClipboardEmpty = copied.isBlank()
                    if (copied.isNotBlank()) actions.paste(copied)
                },
                modifier = Modifier.weight(1f),
                role = if (isFirst) ButtonRole.PRIMARY else ButtonRole.QUIET,
                icon = SousIcons.Paste,
            )
            if (!isFirst) BigIconButton(Icons.Default.Delete, "Throw this text away", actions::clearPasted, tint = MaterialTheme.colorScheme.error)
        }
        if (isClipboardEmpty) {
            Text("There is no text to paste yet. Copy the recipe first.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun PastedText(text: String, round: Int, onText: (String) -> Unit) {
    SousCard {
        WritingField(
            text = text,
            onText = onText,
            placeholder = "Copy a recipe from a web page, a chat or your notes and paste it. Or write it here, one step per line.",
            style = MaterialTheme.typography.bodyLarge,
            resetKey = round,
            startsAtEnd = false,
            minLines = 4,
            maxLines = 5,
        )
    }
}

/** The offer to let the AI read the text as well, and how that is going. The steps below can be used at any time. */
@Composable
private fun SousChefHelp(help: Help, hasSteps: Boolean, actions: EditorActions) {
    when (help) {
        Help.None, Help.Done -> Unit
        Help.Offered -> BigButton("Let Sous Chef read it", actions::askSousChef, role = ButtonRole.QUIET, icon = SousIcons.Sparkle, tight = true)
        Help.Reading -> SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(36.dp))
                Text("Sous Chef is reading …", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "This takes a minute or two." + if (hasSteps) " You don't have to wait: the steps below are ready." else "",
                style = MaterialTheme.typography.bodyLarge,
            )
            TextAction("Stop", actions::stopSousChef)
        }
        is Help.Failed -> SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
            Text("Sous Chef could not read it", style = MaterialTheme.typography.titleMedium)
            Text((help.why + if (hasSteps) " The steps below are what I understood myself." else "").trim(), style = MaterialTheme.typography.bodyLarge)
            TextAction("Try again", actions::askSousChef)
        }
    }
}

/** Whose reading this is, and the name of the dish; or why there is nothing to see. */
@Composable
private fun Understood(page: Page.Paste) {
    val recipe = page.recipe ?: return
    if (recipe.steps.isEmpty()) {
        val isLink = page.text.trim().let { it.startsWith("http") && ' ' !in it }
        Text(
            if (isLink) "This is only a link. Open it, copy the recipe itself and paste that." else "I can't find a recipe in this text.",
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    val bySousChef = page.help == Help.Done
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (bySousChef) Icon(SousIcons.Sparkle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
            Text(
                if (bySousChef) "What Sous Chef understood" else "What I understood",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (recipe.name != null) {
            Text(recipe.name, style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content))
        }
    }
}

/** One step, only to look at. */
@Composable
private fun StepLine(step: StepDraft) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StepNumber(step.id + 1, step.isWait)
        val time = step.seconds?.let(AmountFormatter::duration)
        Text(
            if (time == null) inOrder(step.text) else isolated(step.text.ifBlank { "Wait" }) + ", " + time,
            style = MaterialTheme.typography.titleMedium.copy(textDirection = if (time == null) TextDirection.Content else TextDirection.Ltr),
            modifier = Modifier.weight(1f),
        )
    }
}
