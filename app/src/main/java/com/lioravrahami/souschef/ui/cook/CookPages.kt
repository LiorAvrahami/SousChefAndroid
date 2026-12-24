package com.lioravrahami.souschef.ui.cook

import android.text.format.DateFormat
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.TextPiece
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.AmountCardView
import com.lioravrahami.souschef.ui.components.AutoSizeText
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.TimerFace
import com.lioravrahami.souschef.ui.components.rememberTimerFace
import com.lioravrahami.souschef.ui.theme.SousTheme
import java.util.Date

/** Digits of equal width, so that a countdown does not wobble. */
internal fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private val PagePadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 16.dp)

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
    Column(Modifier.fillMaxSize().padding(PagePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Instruction(page, Modifier.weight(1f).fillMaxWidth())
        if (then != null) Then(then)
        PageButtons(onBack) {
            if (startSeconds != null) {
                StartButton(startSeconds, onNext, it, narrow = onBack != null)
            } else {
                GiantButton(if (isLast) "Done" else "Next", onNext, it, icon = if (isLast) Icons.Default.Check else Icons.AutoMirrored.Filled.ArrowForward)
            }
        }
    }
}

/** "Start 15:00", on two lines when it has to share the row. */
@Composable
private fun StartButton(seconds: Int, onStart: () -> Unit, modifier: Modifier, narrow: Boolean) =
    GiantButton("Start" + (if (narrow) "\n" else " ") + AmountFormatter.clock(seconds), onStart, modifier, ButtonRole.TIMER, SousIcons.Timer)

/** The sentence as large as the space allows, the amounts below it; everything scrolls only when there is no other way. */
@Composable
private fun Instruction(page: CookPage.Do, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val fontScale = LocalDensity.current.fontScale
        fun height(sentence: Int, card: (AmountCard) -> Int) = (page.cards.sumOf { card(it) + 12 } * fontScale + sentence).dp
        val large = page.cards.size <= 2 && maxHeight >= height(130) { if (it.usual != null) 216 else 186 }
        val fits = large || maxHeight >= height(110) { if (it.usual != null) 142 else 104 }
        val text = page.text.styled()
        val style = MaterialTheme.typography.headlineLarge
        if (fits) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AutoSizeText(text, style, Modifier.weight(1f).fillMaxWidth())
                page.cards.forEach { AmountCardView(it, large = large) }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text, style = style.copy(fontSize = 30.sp, lineHeight = 38.sp, textDirection = TextDirection.Content))
                page.cards.forEach { AmountCardView(it, large = false) }
            }
        }
    }
}

/** Numbers jump out; numbers of an experiment in its colour. */
@Composable
internal fun List<TextPiece>.styled(): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    val rightToLeft = any { piece -> piece.text.any { it in '\u0590'..'\u08FF' } }
    return buildAnnotatedString {
        forEach { piece ->
            if (!piece.strong && !piece.changed) {
                append(piece.text)
                return@forEach
            }
            // A number and its unit stay on one line, and in this order even in a Hebrew sentence.
            val number = piece.text.replace(' ', '\u00A0').let { if (rightToLeft) "\u2066$it\u2069" else it }
            withStyle(SpanStyle(color = if (piece.changed) scheme.tertiary else scheme.primary, fontWeight = FontWeight.ExtraBold)) { append(number) }
        }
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
                modifier = Modifier.width(84.dp).heightIn(min = 120.dp).fillMaxHeight().testTag(TestTags.COOK_BACK),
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
    then: String,
    onStart: () -> Unit,
    onExtend: (KitchenTimer, Int) -> Unit,
    onEnd: () -> Unit,
    onBack: (() -> Unit)?,
    onNext: () -> Unit,
) {
    if (timer == null) {
        RestingWait(page, isOver, then, onStart, onBack, onNext)
        return
    }
    val face = rememberTimerFace(timer, clock)
    if (face.done) {
        TimeIsUp(timer, face, then, onStop = onEnd, onMore = { onExtend(timer, 60) })
    } else {
        RunningWait(page, timer, face, then, onExtend, onEnd, onBack, onNext)
    }
}

@Composable
private fun RestingWait(page: CookPage.Wait, isOver: Boolean, then: String, onStart: () -> Unit, onBack: (() -> Unit)?, onNext: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(PagePadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Label(page.label)
        if (isOver) {
            Icon(Icons.Default.Check, "Done", Modifier.size(120.dp), tint = SousTheme.accents.good)
        } else {
            Text(AmountFormatter.duration(page.seconds), style = MaterialTheme.typography.displayLarge, textAlign = TextAlign.Center)
            Usually(page)
        }
        Spacer(Modifier.weight(1f))
        Then(then)
        PageButtons(onBack) {
            if (isOver) GiantButton("Next", onNext, it, icon = Icons.AutoMirrored.Filled.ArrowForward)
            else StartButton(page.seconds, onStart, it, narrow = onBack != null)
        }
        if (isOver) BigButton("Time it again", onStart, role = ButtonRole.QUIET)
        else BigButton("Skip", onNext, Modifier.testTag(TestTags.WAIT_SKIP), role = ButtonRole.QUIET)
    }
}

/** The page empties like an hourglass while the time runs. */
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
    var askStop by remember { mutableStateOf(false) }
    val sand = SousTheme.accents.timerContainer
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(sand, topLeft = Offset(0f, size.height * (1 - face.fraction))) }
            .padding(PagePadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Label(page.label, maxLines = 2)
            // Measured last, so the digits take what the other lines leave.
            Countdown(face.left, Modifier.weight(1f, fill = false))
            Text("ready at " + DateFormat.getTimeFormat(context).format(Date(timer.endWall)), style = MaterialTheme.typography.titleLarge)
            Usually(page)
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("−1 min", { onExtend(timer, -60) }, Modifier.weight(1f), ButtonRole.QUIET, enabled = face.left > 60, tight = true)
            BigButton("+1 min", { onExtend(timer, 60) }, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
            BigButton(
                "Done",
                // A wet finger must not end a long wait by accident.
                onClick = { if (face.left > 60) askStop = true else onEnd() },
                modifier = Modifier.weight(1f).testTag(TestTags.WAIT_SKIP),
                role = ButtonRole.QUIET,
                tight = true,
            )
        }
        Then(then)
        PageButtons(onBack) { GiantButton("Go on", onNext, it, detail = "timer keeps running") }
    }
    if (askStop) {
        ConfirmDialog(
            title = "Done already?",
            text = "The timer has ${AmountFormatter.clock(face.left)} left.",
            confirm = "Stop it",
            dismiss = "Keep it running",
            onConfirm = { askStop = false; onEnd() },
            onDismiss = { askStop = false },
        )
    }
}

/** Visible from the other end of the flat; the button can be hit with an elbow. */
@Composable
private fun TimeIsUp(timer: KitchenTimer, face: TimerFace, then: String, onStop: () -> Unit, onMore: () -> Unit) {
    val accents = SousTheme.accents
    Column(
        Modifier.fillMaxSize().padding(PagePadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${timer.label} is done!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center, maxLines = 3)
            if (face.ago >= 60) {
                Text("${AmountFormatter.duration(face.ago / 60 * 60)} ago", style = MaterialTheme.typography.headlineSmall)
            }
            Text(
                "Then: $then",
                style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
private fun Usually(page: CookPage.Wait) {
    val usual = page.usualSeconds ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(SousIcons.Flask, contentDescription = "Experiment", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(26.dp))
        Text("usually ${AmountFormatter.duration(usual)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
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

/** The last page. */
@Composable
internal fun EnjoyPage(onRateNow: () -> Unit, onRateLater: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(PagePadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(SousIcons.Pot, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(120.dp))
            Text("Enjoy your meal!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
            Text(
                "Taste it with a critical mind: every rating makes the next one better.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        GiantButton("Rate it now", onRateNow, Modifier.testTag(TestTags.COOK_NEXT), icon = Icons.Default.Star)
        BigButton("Later, I'm hungry", onRateLater, role = ButtonRole.QUIET)
    }
}
