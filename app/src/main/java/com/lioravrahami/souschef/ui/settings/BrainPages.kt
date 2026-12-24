package com.lioravrahami.souschef.ui.settings

import android.text.format.DateFormat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.brain.Hello
import com.lioravrahami.souschef.brain.LineProblem
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.ModelTier
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.ago
import com.lioravrahami.souschef.ui.cook.tabular
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Date

/** Everything the cook can do on the pages about Sous Chef's brain. */
internal interface BrainActions {
    /** One page back, or out of here. */
    fun back()

    /** Begins the guide to Claude, or goes on with it. */
    fun connect()

    /** Lays the guide aside. */
    fun later()

    /** Opens the page with the Claude tasks anew ... */
    fun openTasks()

    /** ... or goes back to it as it was left. */
    fun returnToTasks()
    fun answer(taskIsThere: Boolean)
    fun copyInstructions()
    fun copyRepository()
    fun next()
    fun paste()

    /** The window that shows the token once was closed too early. */
    fun tokenIsGone()

    /** Forgets everything about the task and begins the guide anew. */
    fun startOver()

    fun sayHello()
    fun watch(url: String)

    /** Does not wait any longer, or has seen what came of it. */
    fun hangUp()

    /** It works, the guide is done. */
    fun great()

    fun disconnect()
    fun useOpenRouter()
    fun switchOff()

    fun openPage(url: String)
    fun type(key: String)
    fun pasteKey()
    fun saveKey()
    fun removeKey()
    fun choose(tier: ModelTier)
}

@Composable
internal fun BrainPageView(page: BrainPage, actions: BrainActions, today: LocalDate = LocalDate.now()) {
    if (page is BrainPage.Guide) {
        GuideView(page, actions)
        return
    }
    SousScreen("Sous Chef's brain", onBack = actions::back, bottomBar = { MainButton(page, actions) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (page) {
                is BrainPage.Guide -> Unit
                is BrainPage.Intro -> Intro(actions)
                is BrainPage.Calling -> when (val hello = page.hello) {
                    Hello.None -> Unit
                    is Hello.Waiting -> Waiting(hello, page.brain, actions)
                    is Hello.Answered -> Answered(hello.words, page.brain, page.unread)
                    is Hello.Failed -> Trouble(hello.problem, hello.watchUrl, page.brain, page.hint, actions)
                }
                is BrainPage.Connected -> Connected(page, today, actions)
                is BrainPage.OpenRouter -> OpenRouter(page, today, actions)
                is BrainPage.Off -> Off(page.guideStep, actions)
            }
        }
    }
}

/** The one obvious thing to do, where there is one. */
@Composable
private fun MainButton(page: BrainPage, actions: BrainActions) {
    val modifier = Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)
    when {
        page is BrainPage.Intro && page.guideStep == null ->
            GiantButton("Connect", actions::connect, modifier, icon = SousIcons.Sparkle, detail = "once, about 5 minutes")
        page is BrainPage.Intro ->
            GiantButton("Go on", actions::connect, modifier, icon = SousIcons.Sparkle, detail = "step ${page.guideStep} of ${GuidePage.STEPS}")
        page is BrainPage.Calling && page.hello is Hello.Answered -> GiantButton("Great", actions::great, modifier)
    }
}

// ---------------------------------------------------------------- nothing connected yet

@Composable
private fun ColumnScope.Intro(actions: BrainActions) {
    SousCard {
        Icon(SousIcons.Sparkle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text("Let Claude read your notes", style = MaterialTheme.typography.headlineMedium)
        Text(
            "After a meal Claude reads what you wrote, decides what is worth changing next, and tells you why.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Fact("Runs on the Claude plan you already have.")
            Fact("One short run per meal, out of your plan's normal usage.")
            Fact("No login here: this app never sees your password.")
        }
    }
    OtherWays(actions, openRouter = true, off = true)
}

@Composable
private fun Fact(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Default.Check, contentDescription = null, tint = SousTheme.accents.good, modifier = Modifier.size(30.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** What is not in use right now, quietly at the end. */
@Composable
private fun ColumnScope.OtherWays(actions: BrainActions, openRouter: Boolean = false, off: Boolean = false) {
    SectionTitle("Other ways")
    if (openRouter) BigButton("Use an OpenRouter key", actions::useOpenRouter, role = ButtonRole.QUIET)
    if (off) BigButton("No AI, thanks", actions::switchOff, role = ButtonRole.QUIET)
}

// ---------------------------------------------------------------- the test call

@Composable
private fun ColumnScope.Waiting(hello: Hello.Waiting, brain: BrainKind, actions: BrainActions) {
    val seconds by produceState(secondsSince(hello.since), hello.since) {
        while (true) {
            value = secondsSince(hello.since)
            delay(500)
        }
    }
    val isClaude = brain == BrainKind.CLAUDE
    val beat by rememberInfiniteTransition(label = "waiting").animateFloat(
        initialValue = 0.94f, targetValue = 1.08f, animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "size",
    )
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(SousIcons.Sparkle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(104.dp).scale(beat))
        Text(
            if (isClaude) waitingWords(seconds) else "Asking …",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        SousCard {
            Phase(if (hello.arrived) "Claude has my message" else if (isClaude) "Calling Claude" else "Calling OpenRouter", done = hello.arrived)
            if (hello.arrived) Phase("Waiting for the answer", done = false, time = AmountFormatter.clock(seconds))
        }
        if (isClaude) {
            Text(
                "This takes a minute or two. You may leave this page or lock the phone.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
    hello.watchUrl?.let { url -> BigButton("Watch Claude work", { actions.watch(url) }, role = ButtonRole.QUIET) }
    BigButton("Stop waiting", actions::hangUp, role = ButtonRole.QUIET)
}

private fun secondsSince(time: Long): Int = ((System.currentTimeMillis() - time) / 1000).toInt().coerceAtLeast(0)

/** Something that really has happened, or is happening right now. */
@Composable
private fun Phase(text: String, done: Boolean, time: String? = null) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (done) Icon(Icons.Default.CheckCircle, contentDescription = "Done", tint = SousTheme.accents.good, modifier = Modifier.size(32.dp))
        else CircularProgressIndicator(Modifier.padding(2.dp).size(28.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (time != null) Text(time, style = MaterialTheme.typography.titleMedium.tabular())
    }
}

@Composable
private fun Answered(words: String, brain: BrainKind, unread: Int) {
    val isClaude = brain == BrainKind.CLAUDE
    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SousTheme.accents.good, modifier = Modifier.size(104.dp))
        Text("It works!", style = MaterialTheme.typography.displaySmall)
        SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
            Text(if (isClaude) "“$words”" else words, style = MaterialTheme.typography.titleLarge)
            if (isClaude) Text("Claude", style = MaterialTheme.typography.titleSmall)
        }
        val reader = if (isClaude) "Claude" else "Sous Chef"
        Text(
            when (unread) {
                0 -> "From now on your comments are read after every meal."
                1 -> "Next, $reader has a look at your recipe."
                in 2..Laboratory.AT_ONCE -> "Next, $reader has a look at your $unread recipes."
                else -> "Next, $reader has a look at your recipes, ${Laboratory.AT_ONCE} now and the others later."
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- when something is wrong

private fun LineProblem.title(brain: BrainKind): String = when (kind) {
    LlmException.Kind.NOT_CONNECTED -> "Something is missing"
    LlmException.Kind.BAD_KEY -> if (brain == BrainKind.CLAUDE) "Claude said no" else "The key does not work"
    LlmException.Kind.NO_CREDIT -> "No credit left"
    LlmException.Kind.MODEL_GONE -> "This model is gone"
    LlmException.Kind.OFFLINE -> "No connection"
    LlmException.Kind.BUSY -> "Not right now"
    LlmException.Kind.BAD_REPLY -> "I did not understand the answer"
    LlmException.Kind.NO_ANSWER -> "No answer comes back"
    null -> "That did not work"
}

/** What the message alone does not say. */
private fun LineProblem.advice(brain: BrainKind): String? = when {
    brain == BrainKind.CLAUDE && kind == LlmException.Kind.BUSY -> "Maybe your plan's usage is used up for the moment. Then it works again later, by itself."
    brain == BrainKind.CLAUDE && kind == LlmException.Kind.NO_ANSWER ->
        "Did Claude find no repository? Then edit the task on claude.ai, choose $REPOSITORY and press Save changes. " +
            "If your plan's usage is used up, it works again later, by itself."
    kind == LlmException.Kind.OFFLINE -> "Nothing is lost. Your comments are read as soon as there is a connection."
    else -> null
}

/** A way out of trouble. */
private class WayOut(val label: String, val action: () -> Unit)

/** The most promising one first. */
private fun waysOut(problem: LineProblem, watchUrl: String?, brain: BrainKind, actions: BrainActions): List<WayOut> {
    val again = WayOut("Try again", actions::sayHello)
    return when {
        problem.kind == LlmException.Kind.BAD_KEY && brain == BrainKind.CLAUDE -> listOf(
            WayOut("Open claude.ai", actions::openTasks), WayOut("Paste a new token", actions::paste), again, WayOut("Start over", actions::startOver),
        )
        problem.kind == LlmException.Kind.NO_ANSWER && brain == BrainKind.CLAUDE -> listOfNotNull(
            watchUrl?.let { WayOut("See what Claude did", { actions.watch(it) }) },
            WayOut("Open claude.ai", actions::openTasks), again, WayOut("Start over", actions::startOver),
        )
        problem.kind == LlmException.Kind.NOT_CONNECTED && brain == BrainKind.CLAUDE -> listOf(WayOut("Start over", actions::startOver))
        problem.kind == LlmException.Kind.NOT_CONNECTED || problem.kind == LlmException.Kind.BAD_KEY -> listOf(WayOut("Change the key", actions::removeKey), again)
        problem.kind == LlmException.Kind.NO_CREDIT -> listOf(WayOut("Add credit", { actions.openPage(OPENROUTER_CREDITS_URL) }), again)
        problem.kind == LlmException.Kind.MODEL_GONE -> listOf(WayOut("Let the app choose", { actions.choose(ModelTier.CHEAP); actions.sayHello() }), again)
        else -> listOfNotNull(again, watchUrl?.let { WayOut("See what Claude did", { actions.watch(it) }) })
    }
}

/** What went wrong in plain words, and every way out. */
@Composable
private fun ColumnScope.Trouble(problem: LineProblem, watchUrl: String?, brain: BrainKind, hint: PasteHint?, actions: BrainActions) {
    SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(48.dp))
        Text(problem.title(brain), style = MaterialTheme.typography.headlineMedium)
        Text(problem.message, style = MaterialTheme.typography.bodyLarge)
        problem.advice(brain)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
    hint?.let { Hint(it.on(GuidePage.TOKEN), good = false) }
    waysOut(problem, watchUrl, brain, actions).forEachIndexed { i, way ->
        BigButton(way.label, way.action, role = if (i == 0) ButtonRole.PRIMARY else ButtonRole.QUIET)
    }
}

// ---------------------------------------------------------------- connected

@Composable
private fun ColumnScope.Connected(page: BrainPage.Connected, today: LocalDate, actions: BrainActions) {
    var askDisconnect by remember { mutableStateOf(false) }
    if (page.problem != null) {
        Trouble(page.problem, page.problem.watchUrl, BrainKind.CLAUDE, page.hint, actions)
    } else {
        SousCard { Works("Claude is connected", page.lastAnswer, today, page.wasAsked) }
    }
    SousCard {
        Text(
            "Every question is a short run in your own Claude account. It counts towards your plan's usage, and Claude allows 30 of them an hour.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (page.problem == null) {
        if (page.lastAnswer == null) BigButton("Say hello", actions::sayHello, icon = SousIcons.Sparkle)
        else BigButton("Test again", actions::sayHello, role = ButtonRole.QUIET)
        BigButton("My Claude tasks", actions::openTasks, role = ButtonRole.QUIET)
    }
    BigButton("Disconnect", { askDisconnect = true }, role = ButtonRole.QUIET)
    OtherWays(actions, openRouter = true, off = true)
    if (askDisconnect) {
        ConfirmDialog(
            title = "Disconnect Claude?",
            text = "Nobody reads your comments until you connect again. The task stays in your Claude account; you can delete it on claude.ai.",
            confirm = "Disconnect",
            dismiss = "Keep it",
            danger = true,
            onConfirm = {
                askDisconnect = false
                actions.disconnect()
            },
            onDismiss = { askDisconnect = false },
        )
    }
}

@Composable
private fun Works(title: String, lastAnswer: Long?, today: LocalDate, wasAsked: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (lastAnswer != null) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SousTheme.accents.good, modifier = Modifier.size(48.dp))
        else Icon(SousIcons.Sparkle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
    }
    Text(
        when {
            lastAnswer != null -> "Your comments are read after every meal. The last answer came ${momentInWords(lastAnswer, today)}."
            wasAsked -> "It has my first question. The answer usually takes a minute or two."
            else -> "It has not been asked anything yet. The first question goes out when you rate a meal."
        },
        style = MaterialTheme.typography.bodyLarge,
    )
}

/** "today at 19:42" */
@Composable
internal fun momentInWords(time: Long, today: LocalDate): String =
    ago(time, today) + " at " + DateFormat.getTimeFormat(LocalContext.current).format(Date(time)).replace(' ', '\u00A0')

// ---------------------------------------------------------------- the other ways

private const val OPENROUTER_KEYS_URL = "https://openrouter.ai/keys"
private const val OPENROUTER_CREDITS_URL = "https://openrouter.ai/credits"

@Composable
private fun ColumnScope.OpenRouter(page: BrainPage.OpenRouter, today: LocalDate, actions: BrainActions) {
    val hasKey = page.keyEnd != null
    if (page.problem != null && hasKey) {
        Trouble(page.problem, null, BrainKind.OPENROUTER, null, actions)
    } else if (hasKey) {
        SousCard { Works("OpenRouter is connected", page.lastAnswer, today) }
    }
    if (page.keyEnd != null) {
        SousCard {
            Text("Your key", style = MaterialTheme.typography.titleLarge)
            Text(if (page.keyEnd.isEmpty()) "It is stored safely." else "It ends with … ${page.keyEnd}", style = MaterialTheme.typography.bodyLarge)
            BigButton("Remove the key", actions::removeKey, Modifier.padding(top = 8.dp), role = ButtonRole.QUIET)
        }
    } else {
        KeyCard(page, actions)
    }
    SectionTitle("How clever should it be?")
    ChoiceCard {
        val scheme = MaterialTheme.colorScheme
        ModelTier.entries.forEach { tier ->
            val (title, cost) = when (tier) {
                ModelTier.CHEAP -> "Cheap" to "Well under a cent per meal"
                ModelTier.SMART -> "Smart" to "A few cents per meal"
                ModelTier.BEST -> "Best" to "About ten cents per meal"
            }
            OptionRow(title, cost, page.model == tier.setting, { actions.choose(tier) }, scheme.primaryContainer, scheme.onPrimaryContainer)
        }
    }
    if (ModelTier.of(page.model) == null) {
        Text("Right now you use a model of your own choice: ${page.model}", style = MaterialTheme.typography.bodyMedium)
    }
    if (hasKey && page.problem == null) BigButton("Try it", actions::sayHello)
    ClaudeOffer(page.guideStep, actions)
    OtherWays(actions, off = true)
}

@Composable
private fun KeyCard(page: BrainPage.OpenRouter, actions: BrainActions) {
    SousCard {
        Text("Your key", style = MaterialTheme.typography.titleLarge)
        Text(
            "Make one at openrouter.ai and copy it. Every question is paid from your credit there.",
            style = MaterialTheme.typography.bodyLarge,
        )
        QuietLink("Open openrouter.ai", { actions.openPage(OPENROUTER_KEYS_URL) })
        OutlinedTextField(
            value = page.typedKey,
            onValueChange = actions::type,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium,
            shape = MaterialTheme.shapes.large,
            placeholder = { Text("sk-or-…", style = MaterialTheme.typography.titleMedium) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (page.typedKey.isNotBlank()) actions.saveKey() }),
            modifier = Modifier.fillMaxWidth(),
        )
        page.hint?.let {
            Hint(
                when (it) {
                    PasteHint.EMPTY -> "Nothing has been copied yet."
                    PasteHint.NOT_KEPT -> "Your phone did not want to store it. Please try again."
                    else -> "That is not a key: it begins with “sk-or”."
                },
                good = false,
            )
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Paste", actions::pasteKey, Modifier.weight(1f), role = if (page.typedKey.isBlank()) ButtonRole.PRIMARY else ButtonRole.QUIET, tight = true)
            BigButton("Save", actions::saveKey, Modifier.weight(1f), enabled = page.typedKey.isNotBlank(), tight = true)
        }
    }
}

@Composable
private fun ClaudeOffer(guideStep: Int?, actions: BrainActions) {
    SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
        Text("Have a Claude plan?", style = MaterialTheme.typography.headlineSmall)
        Text("Then Claude can do this out of your plan's normal usage.", style = MaterialTheme.typography.bodyLarge)
        BigButton(
            if (guideStep == null) "Connect Claude" else "Go on with step $guideStep",
            actions::connect, Modifier.padding(top = 8.dp), icon = SousIcons.Sparkle,
        )
    }
}

@Composable
private fun ColumnScope.Off(guideStep: Int?, actions: BrainActions) {
    SousCard {
        Text("Sous Chef works alone", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Experiments go on, worked out from your scores. Your comments are kept, but nobody reads them.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    ClaudeOffer(guideStep, actions)
    OtherWays(actions, openRouter = true)
}
