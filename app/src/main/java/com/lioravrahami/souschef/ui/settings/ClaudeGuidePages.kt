package com.lioravrahami.souschef.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.BigIconButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.theme.SousTheme

/** The guide to the cook's own Claude. Its pages are like cooking pages: one thing to do, one obvious button, and they slide. */
@Composable
internal fun GuideView(guide: BrainPage.Guide, actions: BrainActions) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            GuideStrip(guide.page.step, onBack = actions::back, onLater = actions::later)
            AnimatedContent(
                targetState = guide.page,
                transitionSpec = {
                    val way = if (targetState > initialState) SlideDirection.Start else SlideDirection.End
                    slideIntoContainer(way) togetherWith slideOutOfContainer(way)
                },
                label = "page",
                modifier = Modifier.weight(1f),
            ) { page -> OnePage(guide.copy(page = page), actions) }
        }
    }
}

@Composable
private fun OnePage(guide: BrainPage.Guide, actions: BrainActions) {
    Column(Modifier.fillMaxSize()) {
        if (guide.page == GuidePage.HELLO) ReadyToCall(Modifier.weight(1f)) else ThingsToDo(guide, actions, Modifier.weight(1f))
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            guide.hint?.let { Hint(it.on(guide.page), good = it == PasteHint.OTHER_HALF) }
            GuideButtons(guide, actions)
        }
    }
}

@Composable
private fun ThingsToDo(guide: BrainPage.Guide, actions: BrainActions, modifier: Modifier) {
    val words = guide.page.words
    // On a small phone the points matter more than a huge title.
    val isRoomy = LocalConfiguration.current.screenHeightDp >= 720
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(words.title, style = if (isRoomy) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium)
        words.points.forEachIndexed { i, point ->
            Point(i + 1, point)
            if (REPOSITORY in point) CopyButton("Copy this name", actions::copyRepository)
            // For a new task this is the main button of the page.
            if (MY_TEXT in point && guide.page != GuidePage.WRITE) CopyButton("Copy my text", actions::copyInstructions)
        }
        Extras(guide, actions)
    }
}

@Composable
private fun ReadyToCall(modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(SousIcons.Sparkle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(104.dp))
        Text(GuidePage.HELLO.words.title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Text(
            "Let's see whether Claude answers. It takes a minute or two.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** How far we are; one page back, or the rest some other time. */
@Composable
private fun GuideStrip(step: Int, onBack: () -> Unit, onLater: () -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    Column(Modifier.padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp).height(10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 1..GuidePage.STEPS) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (i <= step) color else color.copy(alpha = 0.22f)))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BigIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
            Text(
                "Step $step of ${GuidePage.STEPS}",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            BigIconButton(Icons.Default.Close, "Do this later", onLater)
        }
    }
}

@Composable
private fun Point(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Text("$number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        }
        Text(text.marked(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(top = 5.dp))
    }
}

/** `*Words between stars*` stand out: they are what to look for on the web page. */
@Composable
private fun String.marked(): AnnotatedString {
    val look = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    return buildAnnotatedString {
        split('*').forEachIndexed { i, part -> if (i % 2 == 1) withStyle(look) { append(part) } else append(part) }
    }
}

/** What a page offers besides its points. */
@Composable
private fun ColumnScope.Extras(guide: BrainPage.Guide, actions: BrainActions) {
    when (guide.page) {
        GuidePage.OPEN -> Small("It is this page: ${CLAUDE_TASKS_URL.removePrefix("https://")}")
        GuidePage.LOOK -> QuietLink("Open the page again", actions::openTasks)
        GuidePage.CHOOSE -> {
            Small("If claude.ai asks you to connect GitHub, do that first.")
            Small("Claude leaves its answers in this repository. Everybody can look into it, so each answer is locked first, with a key that is used only once. Nobody but your phone can open it.")
        }
        GuidePage.TOKEN_OF_NEW ->
            if (guide.hasToken) GotAlready("I have the token.", actions) else QuietLink("The window is gone", actions::tokenIsGone)
        GuidePage.TOKEN -> if (guide.hasToken) GotAlready("I have the token.", actions)
        GuidePage.ADDRESS_OF_NEW, GuidePage.ADDRESS -> {
            Got("I have the token.")
            if (guide.hasAddress) GotAlready("I have the address.", actions)
        }
        GuidePage.WRITE -> if (guide.copied) {
            Got("My text is copied. Paste it there.")
            QuietLink("Copy it again", actions::copyInstructions)
        }
        GuidePage.HELLO -> Unit
    }
}

@Composable
private fun CopyButton(text: String, onCopy: () -> Unit) {
    var copied by remember { mutableStateOf(false) }
    BigButton(
        if (copied) "Copied" else text,
        onClick = {
            onCopy()
            copied = true
        },
        role = ButtonRole.QUIET,
        icon = if (copied) Icons.Default.Check else SousIcons.Copy,
    )
}

/** After going back to a page that is done already. */
@Composable
private fun ColumnScope.GotAlready(text: String, actions: BrainActions) {
    Got(text)
    QuietLink("Paste another one", actions::paste)
}

@Composable
private fun Got(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Default.Check, contentDescription = null, tint = SousTheme.accents.good, modifier = Modifier.size(40.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = SousTheme.accents.good)
    }
}

@Composable
private fun Small(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun QuietLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, modifier.heightIn(min = 60.dp), contentPadding = PaddingValues(0.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** What came of something the cook has just done. */
@Composable
internal fun Hint(text: String, good: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(if (good) Icons.Default.Check else Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(text, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun GuideButtons(guide: BrainPage.Guide, actions: BrainActions) {
    val forward = Icons.AutoMirrored.Filled.ArrowForward
    when (guide.page) {
        GuidePage.OPEN -> GiantButton("Open the page", actions::openTasks, icon = forward)
        GuidePage.LOOK -> {
            GiantButton("Yes, it is", { actions.answer(taskIsThere = true) })
            GiantButton("No, not yet", { actions.answer(taskIsThere = false) })
        }
        GuidePage.WRITE ->
            if (guide.copied) ThereAndOn(actions) { GiantButton("Next", actions::next, it) }
            else GiantButton("Copy my text", actions::copyInstructions, icon = SousIcons.Copy)
        GuidePage.CHOOSE -> ThereAndOn(actions) { GiantButton("Next", actions::next, it) }
        GuidePage.TOKEN_OF_NEW, GuidePage.TOKEN -> ThereAndOn(actions) { PasteOrNext(guide.hasToken, actions, it) }
        GuidePage.ADDRESS_OF_NEW, GuidePage.ADDRESS -> ThereAndOn(actions) { PasteOrNext(guide.hasAddress, actions, it) }
        GuidePage.HELLO -> GiantButton("Say hello", actions::sayHello, icon = SousIcons.Sparkle)
    }
}

/** Back to the web page on the left, on with the guide on the right. */
@Composable
private fun ThereAndOn(actions: BrainActions, main: @Composable (Modifier) -> Unit) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            onClick = actions::returnToTasks,
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.8f).heightIn(min = 120.dp).fillMaxHeight(),
        ) {
            Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Go to", style = MaterialTheme.typography.titleSmall)
                Text("claude.ai", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        main(Modifier.weight(1f))
    }
}

@Composable
private fun PasteOrNext(isThere: Boolean, actions: BrainActions, modifier: Modifier) {
    if (isThere) GiantButton("Next", actions::next, modifier) else GiantButton("Paste", actions::paste, modifier)
}
