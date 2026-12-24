package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.cook.tabular
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlin.math.cos
import kotlin.math.sin

/** Size of the disc in the middle, where the time stands, relative to the whole dial. */
private const val HUB = 0.58f

/** Taps this close to the centre do not point anywhere. */
private const val NO_DIRECTION = 0.06f

/**
 * The egg timer of the first SousChef: tap a time or drag the hand around. At the top the hand stops instead of starting over.
 * For a screen reader it is a slider that moves in the steps of its [scale].
 */
@Composable
internal fun EggTimerDial(seconds: Int, scale: DialScale, onTurn: (Int) -> Unit, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(seconds)
    val currentScale by rememberUpdatedState(scale)
    val currentOnTurn by rememberUpdatedState(onTurn)
    val haptic = LocalHapticFeedback.current
    fun turnTo(target: Int) {
        if (target == now) return
        // It ticks like a real one.
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentOnTurn(target)
    }

    BoxWithConstraints(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val numberStyle = MaterialTheme.typography.labelLarge
        val numbers = remember(scale, numberStyle, measurer) { scale.numbers.map { measurer.measure(it, numberStyle) } }
        val colors = dialColors()
        Canvas(
            Modifier
                .fillMaxSize()
                .testTag(TestTags.DIAL)
                .semantics {
                    contentDescription = "Egg timer"
                    stateDescription = AmountFormatter.duration(seconds)
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = seconds.coerceAtMost(scale.totalSeconds).toFloat(),
                        range = 0f..scale.totalSeconds.toFloat(),
                        steps = scale.totalSeconds / scale.stepSeconds - 1,
                    )
                    setProgress("Set the time") { target ->
                        turnTo(DialMath.snap(target.toDouble(), scale))
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { at -> if (pointsSomewhere(at)) turnTo(DialMath.secondsAt(angleAt(at), currentScale)) }
                }
                .pointerInput(Unit) {
                    lateinit var drag: DialMath.Drag
                    fun follow(at: Offset) = turnTo(DialMath.secondsAt(drag.moveTo(angleAt(at)), currentScale))
                    detectDragGestures(
                        onDragStart = { at ->
                            val hand = DialMath.fractionOf(now, currentScale) * DialMath.FULL_TURN
                            drag = DialMath.Drag(DialMath.dragStart(angleAt(at), hand))
                            follow(at)
                        },
                    ) { change, _ ->
                        change.consume()
                        follow(change.position)
                    }
                },
        ) { drawDial(DialMath.fractionOf(seconds, scale), scale, colors, numbers) }
        DialTime(seconds, room = maxWidth * HUB * 0.84f)
    }
}

private fun PointerInputScope.angleAt(at: Offset) = DialMath.angleOf(at.x - size.width / 2f, at.y - size.height / 2f)

private fun PointerInputScope.pointsSomewhere(at: Offset) =
    (at - Offset(size.width / 2f, size.height / 2f)).getDistance() >= size.width * NO_DIRECTION

/** The time in the middle, once like on a clock and once in words. The dial itself tells it to a screen reader. */
@Composable
private fun DialTime(seconds: Int, room: Dp) {
    val clock = AmountFormatter.clock(seconds)
    Column(
        Modifier.clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Measured with eights, so that the size changes only when there are more or fewer digits.
        val widest = clock.map { if (it.isDigit()) '8' else it }.joinToString("")
        FittingLine(clock, widest, MaterialTheme.typography.displayLarge.tabular(), room)
        val words = AmountFormatter.duration(seconds)
        FittingLine(words, words, MaterialTheme.typography.titleSmall, room)
    }
}

/** One line in [style], smaller when [widest] would not fit into the [room]. */
@Composable
private fun FittingLine(text: String, widest: String, style: TextStyle, room: Dp) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val size = remember(widest, style, room, density) {
        val width = measurer.measure(widest, style, softWrap = false).size.width
        with(density) { (style.fontSize.toPx() * minOf(1f, room.toPx() / width)).toSp() }
    }
    Text(text, style = style.copy(fontSize = size, lineHeight = size * 1.2f), maxLines = 1, softWrap = false)
}

private class DialColors(
    val face: Color,
    val time: Color,
    val onTime: Color,
    val tick: Color,
    val hub: Color,
    val number: Color,
)

@Composable
private fun dialColors() = DialColors(
    face = MaterialTheme.colorScheme.surfaceContainerHighest,
    time = SousTheme.accents.alarm,
    onTime = SousTheme.accents.onAlarm,
    tick = MaterialTheme.colorScheme.onSurfaceVariant,
    hub = MaterialTheme.colorScheme.background,
    number = MaterialTheme.colorScheme.onSurface,
)

/** Points at [fraction] of a turn, clockwise from the top. */
private fun direction(fraction: Float): Offset {
    val angle = fraction * DialMath.FULL_TURN
    return Offset(sin(angle).toFloat(), -cos(angle).toFloat())
}

private fun DrawScope.drawDial(fraction: Float, scale: DialScale, colors: DialColors, numbers: List<TextLayoutResult>) {
    val radius = size.minDimension / 2f
    drawCircle(colors.face, radius)
    drawArc(colors.time, startAngle = -90f, sweepAngle = 360f * fraction, useCenter = true)
    drawTicks(radius, fraction, scale, colors)
    drawCircle(colors.hub, radius * HUB)
    // The hand stays outside of the numbers, which are what it is aimed at.
    val hand = center + direction(fraction) * (radius * 0.89f)
    drawCircle(colors.onTime, radius * 0.1f, hand)
    drawCircle(colors.time, radius * 0.06f, hand)
    drawNumbers(radius, colors, numbers)
}

private fun DrawScope.drawTicks(radius: Float, fraction: Float, scale: DialScale, colors: DialColors) {
    for (i in 0 until DialMath.TICKS) {
        val at = i.toFloat() / DialMath.TICKS
        val isLong = i % scale.longTickEvery == 0
        drawLine(
            color = if (at < fraction) colors.onTime else colors.tick,
            start = center + direction(at) * (radius * if (isLong) 0.86f else 0.91f),
            end = center + direction(at) * (radius * 0.96f),
            strokeWidth = (if (isLong) 3.dp else 1.5.dp).toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/** On small plates of their own, readable in front of any colour. */
private fun DrawScope.drawNumbers(radius: Float, colors: DialColors, numbers: List<TextLayoutResult>) {
    val margin = 6.dp.toPx()
    numbers.forEachIndexed { i, number ->
        val at = center + direction(i.toFloat() / numbers.size) * (radius * 0.685f)
        val plate = Size(number.size.width + 2 * margin, number.size.height.toFloat())
        drawRoundRect(colors.hub, at - Offset(plate.width / 2, plate.height / 2), plate, CornerRadius(plate.height / 2))
        drawText(number, colors.number, at - Offset(number.size.width / 2f, number.size.height / 2f))
    }
}
