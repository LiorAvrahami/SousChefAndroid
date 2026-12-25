package com.lioravrahami.souschef.ui.cook

import android.text.format.DateFormat
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.AmountCardView
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.CardSize
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.TimerFace
import com.lioravrahami.souschef.ui.components.isOnItsSide
import com.lioravrahami.souschef.ui.components.largestFitting
import com.lioravrahami.souschef.ui.components.rememberTimerFace
import com.lioravrahami.souschef.ui.components.sized
import com.lioravrahami.souschef.ui.components.styled
import com.lioravrahami.souschef.ui.theme.SousTheme
import java.util.Date
import kotlinx.coroutines.launch

/** Digits of equal width, so that a countdown does not wobble. */
internal fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private val PagePadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 16.dp)

/** What there is to read, with the buttons below it; or beside it, when the phone stands on its side against the kitchen wall. */
@Composable
private fun PageFrame(
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    if (isOnItsSide()) {
        Row(modifier.fillMaxSize().padding(PagePadding), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            content(Modifier.weight(1f).fillMaxHeight())
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(gap, Alignment.Bottom),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = buttons,
            )
        }
    } else {
        Column(
            modifier.fillMaxSize().padding(PagePadding),
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            content(Modifier.weight(1f).fillMaxWidth())
            buttons()
        }
    }
}

@Composable
private fun Centered(modifier: Modifier, gap: Dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier, Arrangement.spacedBy(gap, Alignment.CenterVertically), Alignment.CenterHorizontally, content)

/** Something to do: one sentence, its amounts, one giant button. */
@Composable
internal fun DoPage(
    page: CookPage.Do,
    /** What follows, in a few words; null when the button already says it. */
    then: String?,
    /** The next page is a wait that has not started: the button starts it. */
    startSeconds: Int?,
    isLast: Boolean,
    onBack: (() -> Unit)?,
    onNext: () -> Unit,
) {
    PageFrame(buttons = {
        if (then != null) Then(then)
        PageButtons(onBack) {
            if (startSeconds != null) {
                StartButton(startSeconds, onNext, it, narrow = onBack != null)
            } else {
                GiantButton(if (isLast) "Done" else "Next", onNext, it, icon = if (isLast) Icons.Default.Check else Icons.AutoMirrored.Filled.ArrowForward)
            }
        }
    }) { Instruction(page, it) }
}

/** As chosen in the settings of the phone. Next to them there is only room for what matters most. */
@Composable
private fun lettersAreHuge() = LocalDensity.current.fontScale > 1.3f

/** "Start 15:00", on two lines when it has to share the row. "1 h 15 min" is too long for that and stands below in small letters. */
@Composable
private fun StartButton(seconds: Int, onStart: () -> Unit, modifier: Modifier, narrow: Boolean) {
    val icon = SousIcons.Timer.takeUnless { narrow && lettersAreHuge() }
    if (seconds >= 3600) GiantButton("Start", onStart, modifier, ButtonRole.TIMER, icon, detail = AmountFormatter.duration(seconds))
    else GiantButton("Start" + (if (narrow) "\n" else " ") + AmountFormatter.clock(seconds), onStart, modifier, ButtonRole.TIMER, icon)
}

/**
 * The sentence as large as the space allows, and below it the amounts, in the largest cards that leave it enough room. The cards are
 * measured: how high they are depends on what the recipe calls its ingredients. Everything scrolls only when there is no other way.
 */
@Composable
private fun Instruction(page: CookPage.Do, modifier: Modifier) {
    val text = page.text.styled()
    val style = MaterialTheme.typography.headlineLarge
    val measurer = rememberTextMeasurer()
    val sizes = CardSize.entries.filter { it != CardSize.LARGE || page.cards.size <= 2 }
    SubcomposeLayout(modifier) { room ->
        val wide = Constraints.fixedWidth(room.maxWidth)
        val left = sizes.associateWith { size ->
            room.maxHeight - subcompose(size) { Cards(page.cards, size, Modifier.clearAndSetSemantics {}) }.sumOf { it.measure(wide).height }
        }
        fun sentence(size: CardSize, minSp: Float) = measurer.largestFitting(text, style, room.maxWidth, left.getValue(size), minSp)
        val size = sizes.firstOrNull { sentence(it, GOOD_SP) != null } ?: sizes.last()
        val fitted = sentence(size, SMALLEST_SP)
        val shown = subcompose(Unit) {
            if (fitted != null) FittingInstruction(text, fitted, page.cards, size)
            else ScrollingInstruction(text, style.sized(28f), page.cards)
        }.map { it.measure(room) }
        layout(room.maxWidth, room.maxHeight) { shown.forEach { it.place(0, 0) } }
    }
}

/** Smaller letters than these cannot be read from across the kitchen. */
private const val SMALLEST_SP = 26f

/** Before the sentence gets smaller than this, the cards do. */
private const val GOOD_SP = 32f

@Composable
private fun FittingInstruction(text: AnnotatedString, style: TextStyle, cards: List<AmountCard>, size: CardSize) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { Text(text, Modifier.fillMaxWidth(), style = style) }
        Cards(cards, size)
    }
}

@Composable
private fun ScrollingInstruction(text: AnnotatedString, style: TextStyle, cards: List<AmountCard>) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Text(text, style = style)
            Cards(cards, CardSize.SMALL)
        }
        if (scroll.canScrollForward) MoreBelow(scroll, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Cards(cards: List<AmountCard>, size: CardSize, modifier: Modifier = Modifier) {
    Column(modifier) { cards.forEach { AmountCardView(it, Modifier.padding(top = size.gap.dp), size) } }
}

/** An ingredient out of sight would be forgotten, so it is announced. */
@Composable
private fun MoreBelow(scroll: ScrollState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    Surface(
        onClick = { scope.launch { scroll.animateScrollTo(scroll.maxValue) } },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 6.dp,
        modifier = modifier.padding(bottom = 4.dp),
    ) {
        Text("↓ more", Modifier.padding(horizontal = 24.dp, vertical = 10.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Then(text: String, modifier: Modifier = Modifier) {
    Text(
        "Then: $text",
        style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
        color = LocalContentColor.current.copy(alpha = 0.7f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth(),
    )
}

/** The square "back" and the giant main button. */
@Composable
private fun PageButtons(onBack: (() -> Unit)?, main: @Composable (Modifier) -> Unit) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) {
            Surface(
                onClick = onBack,
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(84.dp).fillMaxHeight().testTag(TestTags.COOK_BACK),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(40.dp)) }
            }
        }
        main(Modifier.weight(1f).testTag(TestTags.COOK_NEXT))
    }
}

/** The app is the timer. Four faces: not started, running, time is up, over. */
@Composable
internal fun WaitPage(
    page: CookPage.Wait,
    timer: KitchenTimer?,
    clock: TimerClock,
    isOver: Boolean,
    more: Int,
    then: String,
    onStart: (more: Int?) -> Unit,
    onExtend: (KitchenTimer, Int) -> Unit,
    onEnd: () -> Unit,
    onBack: (() -> Unit)?,
    onNext: () -> Unit,
) {
    if (timer == null) {
        RestingWait(page, isOver, more, then, onStart, onBack, onNext)
        return
    }
    val face = rememberTimerFace(timer, clock)
    if (face.done) {
        TimeIsUp(timer, face, then, onStop = onEnd, onMore = { onExtend(timer, 60) })
    } else {
        RunningWait(page, timer, face, then, onExtend, onEnd, onBack, onNext)
    }
}

/** Not started yet, or over. [more]: the seconds to offer if the food is not done although the wait is over. */
@Composable
private fun RestingWait(
    page: CookPage.Wait,
    isOver: Boolean,
    more: Int,
    then: String,
    onStart: (more: Int?) -> Unit,
    onBack: (() -> Unit)?,
    onNext: () -> Unit,
) {
    PageFrame(buttons = {
        Then(then)
        PageButtons(onBack) {
            if (isOver) GiantButton("Next", onNext, it, icon = Icons.AutoMirrored.Filled.ArrowForward)
            else StartButton(page.seconds, { onStart(null) }, it, narrow = onBack != null)
        }
        if (isOver) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Not done:\n+${AmountFormatter.duration(more)}", { onStart(more) }, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
                BigButton("Next batch:\n${AmountFormatter.duration(page.seconds)}", { onStart(null) }, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
            }
        } else {
            BigButton("Skip", onNext, Modifier.testTag(TestTags.WAIT_SKIP), role = ButtonRole.QUIET)
        }
    }) { place ->
        Centered(place, gap = 12.dp) {
            Label(page.label)
            if (isOver) {
                Icon(Icons.Default.Check, "Done", Modifier.size(120.dp), tint = SousTheme.accents.good)
            } else {
                // It is on the button as well, so where only half of it would fit, it is left out.
                BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                    val time = MaterialTheme.typography.displayLarge
                    if (maxHeight >= with(LocalDensity.current) { time.lineHeight.toDp() }) {
                        Text(AmountFormatter.duration(page.seconds), style = time, textAlign = TextAlign.Center)
                    }
                }
                Usually(page.usualSeconds)
            }
        }
    }
}

@Composable
private fun RunningWait(
    page: CookPage.Wait,
    timer: KitchenTimer,
    face: TimerFace,
    then: String,
    onExtend: (KitchenTimer, Int) -> Unit,
    onEnd: () -> Unit,
    onBack: (() -> Unit)?,
    onNext: () -> Unit,
) {
    PageFrame(Modifier.hourglass(face), buttons = {
        MoreOrLess(face, "Done", onExtend = { onExtend(timer, it) }, onEnd)
        Then(then)
        PageButtons(onBack) { GiantButton("Go on", onNext, it, detail = "timer keeps running".takeUnless { lettersAreHuge() }) }
    }) { RunningTime(page.label, timer, face, it, page.usualSeconds) }
}

/** A timer that has outlived its cooking: it can be stopped and gets more time as before, but there is nowhere to go on to. */
@Composable
internal fun OutlivingTimer(timer: KitchenTimer, clock: TimerClock, onExtend: (KitchenTimer, Int) -> Unit, onEnd: () -> Unit, onLeave: () -> Unit) {
    val face = rememberTimerFace(timer, clock)
    if (face.done) {
        TimeIsUp(timer, face, timer.next, onStop = onEnd, onMore = { onExtend(timer, 60) })
        return
    }
    PageFrame(Modifier.hourglass(face), buttons = {
        MoreOrLess(face, "Stop", onExtend = { onExtend(timer, it) }, onEnd)
        GiantButton("Back", onLeave, detail = "timer keeps running")
    }) { RunningTime(timer.label, timer, face, it) }
}

/** The page empties while the time runs. */
@Composable
private fun Modifier.hourglass(face: TimerFace): Modifier {
    val sand = SousTheme.accents.timerContainer
    return drawBehind { drawRect(sand, topLeft = Offset(0f, size.height * (1 - face.fraction))) }
}

@Composable
private fun MoreOrLess(face: TimerFace, end: String, onExtend: (seconds: Int) -> Unit, onEnd: () -> Unit) {
    var askStop by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("−1 min", { onExtend(-60) }, Modifier.weight(1f), ButtonRole.QUIET, enabled = face.left > 60, tight = true)
        BigButton("+1 min", { onExtend(60) }, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
        BigButton(
            end,
            // A wet finger must not end a long wait by accident.
            onClick = { if (face.left > 60) askStop = true else onEnd() },
            modifier = Modifier.weight(1f).testTag(TestTags.WAIT_SKIP),
            role = ButtonRole.QUIET,
            tight = true,
        )
    }
    if (askStop) AskStop(face, onStop = { askStop = false; onEnd() }, onDismiss = { askStop = false })
}

@Composable
internal fun AskStop(face: TimerFace, onStop: () -> Unit, onDismiss: () -> Unit) = ConfirmDialog(
    title = "Done already?",
    text = "The timer has ${AmountFormatter.clock(face.left)} left.",
    confirm = "Stop it",
    dismiss = "Keep it running",
    onConfirm = onStop,
    onDismiss = onDismiss,
)

/** What is running and how long it still takes. The digits come first: on a small phone with huge letters they are all there is room for. */
@Composable
private fun RunningTime(label: String, timer: KitchenTimer, face: TimerFace, modifier: Modifier, usualSeconds: Int? = null) {
    val context = LocalContext.current
    BoxWithConstraints(modifier) {
        val (digits, name, line) = with(LocalDensity.current) { Triple(56.sp.toDp(), 46.sp.toDp(), 34.sp.toDp()) }
        val spare = maxHeight - digits - name * 2
        Centered(Modifier.fillMaxSize(), gap = 4.dp) {
            Label(label, maxLines = if (spare >= 0.dp) 2 else 1)
            // Measured last, so the digits take what the other lines leave.
            Countdown(face.left, Modifier.weight(1f, fill = false))
            if (spare >= line) Text("ready at " + DateFormat.getTimeFormat(context).format(Date(timer.endWall)), style = MaterialTheme.typography.titleLarge)
            if (spare >= line * 2) Usually(usualSeconds)
        }
    }
}

/** Visible from the other end of the flat; the button can be hit with an elbow. */
@Composable
private fun TimeIsUp(timer: KitchenTimer, face: TimerFace, then: String, onStop: () -> Unit, onMore: () -> Unit) {
    val accents = SousTheme.accents
    PageFrame(gap = 16.dp, buttons = {
        Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(containerColor = accents.onAlarm, contentColor = accents.alarm),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth().weight(1.15f).testTag(TestTags.COOK_NEXT),
        ) {
            Text(if (timer.state == TimerState.MISSED) "OK" else "STOP", style = MaterialTheme.typography.displayLarge)
        }
        Surface(
            onClick = onMore,
            shape = MaterialTheme.shapes.large,
            color = accents.onAlarm.copy(alpha = 0.14f),
            contentColor = accents.onAlarm,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Text("1 more minute", style = MaterialTheme.typography.titleLarge) }
        }
    }) { place ->
        Centered(place, gap = 6.dp) {
            Text("${timer.label} is done!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center, maxLines = 3)
            if (face.ago >= 60) {
                Text("${AmountFormatter.duration(face.ago / 60 * 60)} ago", style = MaterialTheme.typography.headlineSmall)
            }
            if (then.isNotBlank()) {
                Text(
                    "Then: $then",
                    style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.Label(text: String, maxLines: Int = 3) {
    Text(
        text,
        style = MaterialTheme.typography.headlineLarge.copy(textDirection = TextDirection.Content),
        textAlign = TextAlign.Center,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    )
}

@Composable
private fun Usually(seconds: Int?) {
    if (seconds == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(SousIcons.Flask, contentDescription = "Experiment", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(26.dp))
        Text("usually ${AmountFormatter.duration(seconds)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
    }
}

/** The remaining time, as large as the page allows. */
@Composable
private fun Countdown(seconds: Int, modifier: Modifier) {
    val text = AmountFormatter.clock(seconds)
    val style = MaterialTheme.typography.displayLarge.tabular()
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        // Measured with eights so that the size only changes when a digit disappears.
        val template = text.map { if (it.isDigit()) '8' else it }.joinToString("")
        val size = remember(template, maxWidth, maxHeight, density) {
            val width = measurer.measure(template, style.copy(fontSize = 100.sp), softWrap = false).size.width
            val byWidth = 100f * constraints.maxWidth / width * 0.96f
            val byHeight = with(density) { maxHeight.toSp().value } / 1.12f
            minOf(byWidth, byHeight).coerceIn(32f, 128f)
        }
        Text(
            text,
            style = style.copy(fontSize = size.sp, lineHeight = (size * 1.1f).sp),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag(TestTags.COUNTDOWN),
        )
    }
}

/** The last page. As long as one of the recipe's timers runs, the meal is not ready: then the way back to it is the big button. */
@Composable
internal fun EnjoyPage(running: KitchenTimer?, clock: TimerClock, onBackToTimer: () -> Unit, onRateNow: () -> Unit, onRateLater: () -> Unit) {
    if (running != null) {
        AlmostThere(running, rememberTimerFace(running, clock), onBackToTimer, onRateNow, onRateLater)
        return
    }
    PageFrame(gap = 16.dp, buttons = {
        GiantButton("Rate it now", onRateNow, Modifier.testTag(TestTags.COOK_NEXT), icon = Icons.Default.Star)
        BigButton("Later, I'm hungry", onRateLater, role = ButtonRole.QUIET)
    }) { place ->
        val isLow = isOnItsSide()
        Centered(place, gap = if (isLow) 8.dp else 20.dp) {
            Icon(
                SousIcons.Pot, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(if (isLow) 72.dp else 120.dp),
            )
            Text("Enjoy your meal!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
            Text(
                "Taste it with a critical mind: every rating makes the next one better.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AlmostThere(timer: KitchenTimer, face: TimerFace, onBackToTimer: () -> Unit, onRateNow: () -> Unit, onRateLater: () -> Unit) {
    PageFrame(gap = 16.dp, buttons = {
        GiantButton("Back to the timer", onBackToTimer, Modifier.testTag(TestTags.COOK_NEXT), ButtonRole.TIMER, SousIcons.Timer)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Rate it now", onRateNow, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
            BigButton("Rate later", onRateLater, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
        }
    }) { place ->
        Centered(place, gap = if (isOnItsSide()) 2.dp else 8.dp) {
            Text("Almost there!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
            Text(timer.label, style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content), textAlign = TextAlign.Center, maxLines = 2)
            Countdown(face.left, Modifier.weight(1f, fill = false))
            Text(
                "It rings when the time is up, whatever you do.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
