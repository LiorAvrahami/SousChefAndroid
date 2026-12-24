package com.lioravrahami.souschef.ui.workshop

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.MessagePage
import com.lioravrahami.souschef.ui.components.Segments
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen

/** Everything about one recipe: experiments and scores, what is tweaked, the recipe itself. */
@Composable
fun RecipeScreen(
    app: AppContainer,
    recipeId: String,
    onBack: () -> Unit,
    onEdit: (versionId: String?) -> Unit,
    onCook: (experiment: Boolean) -> Unit,
    onOpenRun: (trialId: String) -> Unit,
    onAddRun: () -> Unit,
    onConnectClaude: () -> Unit,
    startWithTweaks: Boolean = false,
) {
    val vm: RecipeViewModel = viewModel(key = recipeId, factory = viewModelFactory { initializer { RecipeViewModel(app, recipeId) } })
    val state by vm.state.collectAsStateWithLifecycle()
    val formatter by app.formatter.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    /** Goes somewhere else, once: a second tap while this page is already on its way out does nothing. */
    fun go(leave: () -> Unit) {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) leave()
    }

    when (val s = state) {
        RecipeState.Loading -> SousScreen("", onBack = onBack) { Loading(Modifier.padding(it)) }
        RecipeState.Gone -> SousScreen("", onBack = onBack) {
            MessagePage("Hm.", "This recipe is no longer here.", Modifier.padding(it), "Back", onBack)
        }
        is RecipeState.Ready -> RecipePages(
            state = s,
            formatter = formatter,
            startWithTweaks = startWithTweaks,
            onBack = { go(onBack) },
            actions = object : RecipeActions {
                override fun openRun(trialId: String) = go { onOpenRun(trialId) }
                override fun addRun() = go(onAddRun)
                override fun cook(experiment: Boolean) = go { onCook(experiment) }
                override fun undo(noteId: String) = vm.undo(noteId)
                override fun thinkAgain() = vm.thinkAgain()
                override fun watch(url: String) = go { context.open(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                override fun connectClaude() = go(onConnectClaude)
                override fun hideClaudeOffer() = vm.hideClaudeOffer()
                override fun keepWishes(text: String) = vm.keepWishes(text)
                override fun allowTweaks(tweak: Tweak, on: Boolean) = vm.allowTweaks(tweak, on)
                override fun limitTweaks(tweak: Tweak, low: Double, high: Double) = vm.limitTweaks(tweak, low, high)
                override fun usualLimits(tweak: Tweak) = vm.usualLimits(tweak)
                override fun leaveToChef(tweak: Tweak) = vm.leaveToChef(tweak)
                override fun ask(low: String, high: String) = vm.ask(low, high)
                override fun stopAsking(question: TasteQuestion) = vm.stopAsking(question)
                override fun edit(versionId: String?) = go { onEdit(versionId) }
                override fun useVersion(versionId: String) = vm.useVersion(versionId)
                override fun putAway(versionId: String, away: Boolean) = vm.putAway(versionId, away)
                override fun keepNotes(text: String) = vm.keepNotes(text)
                override fun shareText() = vm.shareText { go { context.open(it) } }
                override fun shareFile() = vm.shareFile(context) { go { context.open(it) } }
                override fun moveToTrash() = go {
                    vm.moveToTrash()
                    onBack()
                }
            },
        )
    }
}

/** Opens another app, or says that it did not work ([intent] is null when there is nothing to open). */
private fun Context.open(intent: Intent?) {
    if (intent == null || runCatching { startActivity(intent) }.isFailure) {
        Toast.makeText(this, "That did not work.", Toast.LENGTH_LONG).show()
    }
}

/** Everything the cook can do with a recipe in the workshop. */
internal interface RecipeActions : ExperimentsActions, TweaksActions, WrittenActions

private enum class Page(val label: String, val icon: ImageVector) {
    EXPERIMENTS("Experiments", SousIcons.Flask),
    TWEAKS("Tweaks", SousIcons.Tune),
    WRITTEN("Recipe", SousIcons.Cook),
}

/** The recipe's name, three big tabs and the chosen one of them. A recipe without steps has only the last one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecipePages(
    state: RecipeState.Ready,
    formatter: AmountFormatter,
    actions: RecipeActions,
    onBack: () -> Unit,
    startWithTweaks: Boolean = false,
) {
    var chosen by rememberSaveable { mutableStateOf(if (startWithTweaks) Page.TWEAKS else Page.EXPERIMENTS) }
    val lists = Page.entries.map { rememberLazyListState() }
    val written = state.written.steps.isNotEmpty()
    SousScreen(state.name, onBack = onBack) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (written) {
                Segments(Page.entries, chosen, { chosen = it }, Page::label, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Page::icon)
            }
            when (if (written) chosen else Page.WRITTEN) {
                Page.EXPERIMENTS -> ExperimentsTab(state.experiments, actions, onTweaks = { chosen = Page.TWEAKS }, lists[0])
                Page.TWEAKS -> TweaksTab(state.tweaks, formatter, actions, lists[1])
                Page.WRITTEN -> WrittenTab(state.name, state.written, actions, lists[2])
            }
        }
    }
}
