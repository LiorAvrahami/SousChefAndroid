package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.scoreText
import com.lioravrahami.souschef.ui.rate.shortDay
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlin.math.ceil
import kotlin.math.hypot

/** The best score up to every run; null as long as no run has counted. */
internal fun bestSoFar(runs: List<ScoredRun>): List<Double?> =
    runs.runningFold(null as Double?) { best, run -> if (run.ignored) best else maxOf(best ?: run.score, run.score) }.drop(1)

/**
 * Where everything is in the score chart. Every run gets a column of the same width: what counts is the order of the runs, and
 * three of them in one weekend must not hide each other.
 */
internal class ChartFrame(private val runs: List<ScoredRun>, private val width: Float, private val top: Float, private val bottom: Float) {
    /** Most scores lie between 5 and 9, so the axis only goes down as far as it has to. */
    val lowest: Int = listOf(4, 2).firstOrNull { limit -> runs.all { it.score >= limit } } ?: 0

    val ticks: List<Int> = (lowest..10 step 2).toList()

    fun x(index: Int): Float = width * (index + 0.5f) / runs.size

    fun y(score: Double): Float = bottom - (bottom - top) * ((score - lowest) / (10 - lowest)).toFloat()

    /** The run nearest to a finger. Being in the right column counts more than hitting the right height. */
    fun runAt(finger: Offset): ScoredRun =
        runs[runs.indices.minBy { hypot(x(it) - finger.x, (y(runs[it].score) - finger.y) / 3) }]
}

private val ChartHeight = 240.dp

/** Room for a label above a perfect 10. */
private val TopRoom = 36.dp

/** Room for the dates. */
private val BottomRoom = 46.dp

/** Narrower columns than this would be hard to hit; a long history scrolls instead. */
private val ColumnWidth = 34.dp

private fun Density.frame(runs: List<ScoredRun>, size: Size) = ChartFrame(runs, size.width, TopRoom.toPx(), size.height - BottomRoom.toPx())

/** How the recipe has been doing so far. */
@Composable
internal fun ScoreCard(runs: List<ScoredRun>, onOpenRun: (trialId: String) -> Unit, modifier: Modifier = Modifier) {
    when (runs.size) {
        0 -> SousCard(modifier) {
            Text("No runs yet", style = MaterialTheme.typography.headlineSmall)
            Explanation("Cook it and say how it was. Every run gets its place here, and you can watch your recipe get better.")
        }
        1 -> SousCard(modifier, onClick = { onOpenRun(runs.single().trialId) }) {
            Headline("The first run", null, runs.single().score)
            Explanation("Cook it again and you will see here whether it gets better.")
        }
        else -> SousCard(modifier) {
            Headline("Best so far", history(runs.size, runs.count { it.isExperiment }), bestSoFar(runs).last())
            ScoreChart(runs, onOpenRun)
            ScoreLegend(runs)
        }
    }
}

@Composable
private fun Headline(text: String, detail: String?, score: Double?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.headlineSmall)
            if (detail != null) Explanation(detail)
        }
        ScoreBadge(score, large = true)
    }
}

@Composable
private fun Explanation(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** All scores from the oldest to the newest, and the best so far as a staircase. A tap opens the nearest run. */
@Composable
internal fun ScoreChart(runs: List<ScoredRun>, onOpenRun: (trialId: String) -> Unit) {
    val scroll = rememberScrollState(initial = Int.MAX_VALUE)
    ShowNewest(runs.size, scroll)
    Row(Modifier.fillMaxWidth().height(ChartHeight)) {
        ScoreAxis(runs)
        BoxWithConstraints(Modifier.weight(1f).softEdges(scroll, MaterialTheme.colorScheme.surfaceContainerLow)) {
            Plot(runs, onOpenRun, Modifier.horizontalScroll(scroll).size(maxOf(maxWidth, ColumnWidth * runs.size), ChartHeight))
        }
    }
}

/** When a run is added, the chart moves on to it. */
@Composable
private fun ShowNewest(count: Int, scroll: ScrollState) {
    var shown by rememberSaveable { mutableIntStateOf(count) }
    LaunchedEffect(count) {
        if (count > shown) {
            withFrameNanos {} // until the chart has grown
            scroll.animateScrollTo(scroll.maxValue)
        }
        shown = count
    }
}

/** Runs that are not on the screen fade away at the edge instead of being cut off. */
private fun Modifier.softEdges(scroll: ScrollState, background: Color) = drawWithContent {
    drawContent()
    val edge = 28.dp.toPx()
    if (scroll.value > 0) {
        drawRect(Brush.horizontalGradient(listOf(background, background.copy(alpha = 0f)), endX = edge), size = Size(edge, size.height))
    }
    if (scroll.value < scroll.maxValue) {
        val left = size.width - edge
        drawRect(
            Brush.horizontalGradient(listOf(background.copy(alpha = 0f), background), startX = left, endX = size.width),
            topLeft = Offset(left, 0f),
            size = Size(edge, size.height),
        )
    }
}

@Composable
private fun ScoreAxis(runs: List<ScoredRun>) {
    val measurer = rememberTextMeasurer()
    val style = chartText()
    val density = LocalDensity.current
    val width = remember(style, density) { with(density) { measurer.measure("10", style).size.width.toDp() } }
    Spacer(
        Modifier.size(width + 8.dp, ChartHeight).drawWithCache {
            val frame = frame(runs, size)
            val labels = frame.ticks.map { it to measurer.measure("$it", style) }
            onDrawBehind {
                labels.forEach { (tick, label) ->
                    drawText(label, topLeft = Offset(width.toPx() - label.size.width, frame.y(tick.toDouble()) - label.size.height / 2f))
                }
            }
        },
    )
}

@Composable
private fun Plot(runs: List<ScoredRun>, onOpenRun: (trialId: String) -> Unit, modifier: Modifier) {
    val openRun by rememberUpdatedState(onOpenRun)
    val measurer = rememberTextMeasurer()
    val colors = chartColors()
    val dateStyle = chartText()
    val scoreStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
    val summary = "Scores of ${runs.size} runs. The last one: ${scoreText(runs.last().score)}. All of them are in the notebook below."
    Spacer(
        modifier
            .testTag(TestTags.SCORE_CHART)
            .semantics { contentDescription = summary }
            .pointerInput(runs) { detectTapGestures { openRun(frame(runs, Size(size.width.toFloat(), size.height.toFloat())).runAt(it).trialId) } }
            .drawWithCache {
                val frame = frame(runs, size)
                val stairs = stairs(frame, bestSoFar(runs), size.width)
                val dates = dates(runs, frame, measurer, dateStyle)
                val scores = scores(runs, frame, measurer, scoreStyle)
                onDrawBehind {
                    frame.ticks.forEach { tick ->
                        val y = frame.y(tick.toDouble())
                        drawLine(colors.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    }
                    if (stairs != null) {
                        drawPath(stairs.closedAt(frame.y(frame.lowest.toDouble())), colors.reached)
                        drawPath(stairs, colors.best, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    runs.forEachIndexed { i, run -> mark(run.isExperiment, run.ignored, Offset(frame.x(i), frame.y(run.score)), colors) }
                    (dates + scores).forEach { (label, position) -> drawText(label, topLeft = position) }
                }
            },
    )
}

/** Goes straight on until a run is better, then up. */
private fun stairs(frame: ChartFrame, best: List<Double?>, end: Float): Path? {
    val first = best.indexOfFirst { it != null }.takeIf { it >= 0 } ?: return null
    return Path().apply {
        var level = frame.y(best[first]!!)
        moveTo(frame.x(first), level)
        for (i in first + 1..best.lastIndex) {
            val next = frame.y(best[i]!!)
            if (next == level) continue
            lineTo(frame.x(i), level)
            lineTo(frame.x(i), next)
            level = next
        }
        lineTo(end, level)
    }
}

private fun Path.closedAt(bottom: Float): Path {
    val open = this
    val bounds = getBounds()
    return Path().apply {
        addPath(open)
        lineTo(bounds.right, bottom)
        lineTo(bounds.left, bottom)
        close()
    }
}

/** A text and where it goes. */
private typealias PlacedText = Pair<TextLayoutResult, Offset>

/** A date under every so many runs, counted from the newest one. */
private fun CacheDrawScope.dates(runs: List<ScoredRun>, frame: ChartFrame, measurer: TextMeasurer, style: TextStyle): List<PlacedText> {
    val needed = measurer.measure("28 Sep", style).size.width + 14.dp.toPx()
    val every = ceil(needed / (size.width / runs.size)).toInt().coerceAtLeast(1)
    val top = size.height - BottomRoom.toPx() + 20.dp.toPx()
    return (runs.lastIndex downTo 0 step every)
        .map { it to runs[it].at.shortDay() }
        .distinctBy { (_, date) -> date }
        .map { (i, date) ->
            val label = measurer.measure(date, style)
            label to Offset((frame.x(i) - label.size.width / 2f).coerceIn(0f, size.width - label.size.width), top)
        }
}

/** Only two scores are written out: the best one and the last one. The axis is enough for the others. */
private fun CacheDrawScope.scores(runs: List<ScoredRun>, frame: ChartFrame, measurer: TextMeasurer, style: TextStyle): List<PlacedText> {
    val best = runs.indices.filter { !runs[it].ignored }.maxByOrNull { runs[it].score }
    return listOfNotNull(best, runs.lastIndex).distinct().map { i ->
        val label = measurer.measure(scoreText(runs[i].score), style)
        val y = frame.y(runs[i].score)
        val gap = 12.dp.toPx()
        val above = y - gap - label.size.height
        val below = y + gap
        val floor = frame.y(frame.lowest.toDouble()) + 14.dp.toPx()
        // Above the best run there is always air; a label above the last one could sit on the staircase.
        val top = if (i == best && above >= 0 || below + label.size.height > floor) above else below
        label to Offset((frame.x(i) - label.size.width / 2f).coerceIn(0f, size.width - label.size.width), top)
    }
}

// -------------------------------------------------------------------- marks and legend

private class ChartColors(
    val normal: Color,
    val experiment: Color,
    val ignored: Color,
    val best: Color,
    /** Everything up to the best score. */
    val reached: Color,
    val grid: Color,
    val card: Color,
)

@Composable
private fun chartColors(): ChartColors {
    val scheme = MaterialTheme.colorScheme
    val accents = SousTheme.accents
    return ChartColors(
        normal = accents.chartNormal,
        experiment = accents.chartExperiment,
        ignored = scheme.outline,
        best = scheme.outline,
        reached = scheme.primaryContainer.copy(alpha = 0.4f),
        grid = scheme.outlineVariant.copy(alpha = 0.6f),
        card = scheme.surfaceContainerLow,
    )
}

@Composable
internal fun chartText(): TextStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

private val FlaskShape: Path by lazy { (SousIcons.Flask.root[0] as VectorPath).pathData.toPath() }

/** A flask for an experiment, a dot for normal cooking; hollow when the run does not count. The ring keeps it apart from lines. */
private fun DrawScope.mark(isExperiment: Boolean, ignored: Boolean, center: Offset, colors: ChartColors) {
    val color = if (ignored) colors.ignored else if (isExperiment) colors.experiment else colors.normal
    if (!isExperiment) {
        drawCircle(colors.card, 10.dp.toPx(), center)
        if (ignored) drawCircle(color, 6.5.dp.toPx(), center, style = Stroke(2.dp.toPx())) else drawCircle(color, 7.5.dp.toPx(), center)
        return
    }
    val zoom = 30.dp.toPx() / 24 // the icon is drawn on 24 units
    val unit = 1.dp.toPx() / zoom
    withTransform({
        translate(center.x - 12 * zoom, center.y - 12 * zoom)
        scale(zoom, zoom, pivot = Offset.Zero)
    }) {
        drawPath(FlaskShape, colors.card, style = Stroke(5 * unit, join = StrokeJoin.Round))
        drawPath(FlaskShape, if (ignored) colors.card else color)
        if (ignored) drawPath(FlaskShape, color, style = Stroke(2 * unit, join = StrokeJoin.Round))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScoreLegend(runs: List<ScoredRun>) {
    val colors = chartColors()
    FlowRow(
        Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LegendItem("My recipe") { mark(isExperiment = false, ignored = false, center, colors) }
        if (runs.any { it.isExperiment }) LegendItem("Experiment") { mark(isExperiment = true, ignored = false, center, colors) }
        LegendItem("Best so far") {
            drawLine(colors.best, Offset(2.dp.toPx(), center.y), Offset(size.width - 2.dp.toPx(), center.y), 2.5.dp.toPx(), StrokeCap.Round)
        }
        if (runs.any { it.ignored }) LegendItem("Doesn't count") { mark(isExperiment = false, ignored = true, center, colors) }
    }
}

@Composable
internal fun LegendItem(text: String, draw: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(24.dp).drawBehind(draw))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
