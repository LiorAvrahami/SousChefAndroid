package com.lioravrahami.souschef.ui.rate

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.scoreText
import com.lioravrahami.souschef.ui.cook.tabular
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The one question that matters, with [context] (what there is to know about the run) above it. On a low screen the context
 * comes below, because the scale has to be there without scrolling.
 */
@Composable
internal fun ScoreInContext(score: Double?, marks: ScoreMarks, onScore: (Double) -> Unit, context: @Composable () -> Unit) {
    val low = LocalConfiguration.current.screenHeightDp < 800
    if (!low) context()
    ScoreQuestion(score, marks, if (low) 88.sp else 128.sp, onScore)
    if (low) context()
}

/** A dash instead of a number until the cook has touched the scale. */
@Composable
private fun ScoreQuestion(score: Double?, marks: ScoreMarks, size: TextUnit, onScore: (Double) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            score?.let(::scoreText) ?: "–",
            style = MaterialTheme.typography.displayLarge.tabular().copy(fontSize = size, lineHeight = size * 1.05f),
            color = score?.let { SousTheme.accents.score(it) } ?: MaterialTheme.colorScheme.outline,
        )
        Text(score?.let(::scoreWord) ?: "How was it?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        ScoreScale(score, marks, onScore, Modifier.padding(top = 16.dp))
    }
}

private val TRACK = 64.dp
private val THUMB = 52.dp

/** 0 to 10 in halves: slide along it or tap on it. Other scores stand on it, so that numbers keep their meaning. */
@Composable
private fun ScoreScale(score: Double?, marks: ScoreMarks, onScore: (Double) -> Unit, modifier: Modifier) {
    // Numbers grow to the right, also on a phone that reads from right to left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            marks.best?.let { MarkLabel(it) }
            Track(score, marks, onScore)
            marks.last?.let { MarkLabel(it) }
        }
    }
}

@Composable
private fun MarkLabel(mark: ScoreMark) {
    Text(
        buildAnnotatedString {
            append(mark.label + " ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(scoreText(mark.score)) }
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier.standAt { mark.score.toFloat() },
    )
}

@Composable
private fun Track(score: Double?, marks: ScoreMarks, onScore: (Double) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fill = score?.let { SousTheme.accents.score(it) } ?: Color.Transparent
    val haptics = LocalHapticFeedback.current
    val choose by rememberUpdatedState<(Double) -> Unit> { chosen ->
        if (chosen != score) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onScore(chosen)
        }
    }
    val position = animateFloatAsState((score ?: 0.0).toFloat(), label = "score")
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .height(TRACK)
            .systemGestureExclusion()
            .clearAndSetSemantics {
                testTag = TestTags.RATE_SCORE
                contentDescription = "Score"
                stateDescription = if (score == null) "not rated yet" else "${scoreText(score)}, ${scoreWord(score)}"
                progressBarRangeInfo = ProgressBarRangeInfo((score ?: 5.0).toFloat(), 0f..10f, steps = 19)
                setProgress { choose(inHalves(it)); true }
            }
            .pointerInput(Unit) { detectTapGestures { choose(scoreAt(it)) } }
            // Only sideways, so that scrolling the page with a finger on the scale does not change the score.
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragStart = { choose(scoreAt(it)) }) { change, _ -> choose(scoreAt(change.position)) }
            }
            .drawBehind {
                val thumb = if (score == null) 0f else Ruler(size.width, size.height).x(position.value)
                drawTrack(scheme.surfaceContainerHighest, size.width)
                if (score != null) drawTrack(fill, thumb + size.height / 2)
                val ink = Ink(ahead = scheme.onSurface, passed = scheme.surfaceContainerLowest, thumb)
                drawPoints(ink)
                marks.best?.let { drawMark(it.score, ink, above = true) }
                marks.last?.let { drawMark(it.score, ink, above = false) }
            },
    ) {
        if (score == null || score <= 8) {
            Text(
                "10",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp),
            )
        }
        Box(
            Modifier.standAt { position.value }.size(THUMB).background(scheme.surfaceContainerLowest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (score == null) Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(30.dp), tint = scheme.primary)
        }
    }
}

/** Where scores stand on a track of the given size, in pixels. The first and the last one leave room for the thumb. */
internal class Ruler(private val width: Float, private val height: Float) {
    fun x(score: Float): Float = height / 2 + (width - height) * score / 10

    fun score(x: Float): Double = inHalves((x - height / 2) / (width - height) * 10)
}

private fun inHalves(score: Float): Double = (score * 2).roundToInt().coerceIn(0, 20) / 2.0

private fun PointerInputScope.scoreAt(finger: Offset): Double = Ruler(size.width.toFloat(), size.height.toFloat()).score(finger.x)

/** Stands where [score] is on the scale, but never beyond the ends of it. */
private fun Modifier.standAt(score: () -> Float) = layout { measurable, constraints ->
    val element = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, element.height) {
        val x = Ruler(constraints.maxWidth.toFloat(), TRACK.toPx()).x(score()) - element.width / 2f
        element.place(x.roundToInt().coerceIn(0, constraints.maxWidth - element.width), 0)
    }
}

private fun DrawScope.drawTrack(color: Color, width: Float) =
    drawRoundRect(color, size = Size(width, size.height), cornerRadius = CornerRadius(size.height / 2))

/** What is drawn on the track has to be seen on the empty part [ahead] of the thumb and on the coloured one it has [passed]. */
private class Ink(val ahead: Color, private val passed: Color, private val thumb: Float) {
    fun at(x: Float) = if (x < thumb) passed else ahead

    fun isUnderThumb(x: Float, radius: Float) = abs(x - thumb) < radius
}

/** A dot for every whole point. */
private fun DrawScope.drawPoints(ink: Ink) {
    val ruler = Ruler(size.width, size.height)
    (1..9).forEach { point ->
        val x = ruler.x(point.toFloat())
        drawCircle(ink.at(x), radius = 3.dp.toPx(), center = Offset(x, size.height / 2), alpha = 0.4f)
    }
}

/** A line across the track that reaches out to its label above or below. Under the thumb only the end of it is seen. */
private fun DrawScope.drawMark(score: Double, ink: Ink, above: Boolean) {
    val x = Ruler(size.width, size.height).x(score.toFloat())
    val edge = if (above) 0f else size.height
    val reach = if (above) -7.dp.toPx() else 7.dp.toPx()
    fun line(color: Color, from: Float, to: Float) = drawLine(color, Offset(x, from), Offset(x, to), strokeWidth = 4.dp.toPx())
    if (!ink.isUnderThumb(x, THUMB.toPx() / 2)) line(ink.at(x), 0f, size.height)
    line(ink.ahead, edge, edge + reach)
}
