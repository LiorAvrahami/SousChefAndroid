package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Where things are in the picture of an amount: the amount from left to right, the score from bottom to top. */
internal class CurveFrame(
    curve: Picture.Curve,
    private val left: Float,
    private val right: Float,
    private val top: Float,
    private val bottom: Float,
) {
    private val from = curve.insight.x.first()
    private val to = curve.insight.x.last()

    /** Only runs within the range can be shown. */
    val dots: List<Dot> = curve.dots.filter { it.amount in from..to }

    // The line decides the scale, not its band: a wide band would press the line flat.
    private val lowest = floor(min(curve.insight.mean.min() - 1, dots.minOfOrNull { it.score } ?: 10.0)).coerceAtLeast(0.0)
    private val highest = ceil(max(curve.insight.mean.max() + 1, dots.maxOfOrNull { it.score } ?: 0.0)).coerceAtMost(10.0)

    val ticks: List<Int> = (lowest.toInt()..highest.toInt()).let { all -> if (all.count() <= 4) all.toList() else all.filter { it % 2 == 0 } }

    fun x(amount: Double): Float = left + (right - left) * ((amount - from) / (to - from)).toFloat().coerceIn(0f, 1f)

    fun y(score: Double): Float = bottom - (bottom - top) * ((score - lowest) / (highest - lowest)).toFloat()
}

/**
 * The predicted score of the recipe when only this amount changes, with a band for the doubt, the real runs, today's amount and the
 * zone where the best amount probably lies. The ends of the range are written on the button right below.
 */
@Composable
internal fun KnobCurve(curve: Picture.Curve, modifier: Modifier = Modifier) {
    val colors = curveColors()
    val measurer = rememberTextMeasurer()
    val style = chartText()
    Spacer(
        modifier.fillMaxWidth().height(CurveHeight).drawWithCache {
            val inset = 8.dp.toPx() // so that dots at the ends are whole
            val now = measurer.measure("now", style)
            val numbers = measurer.measure("10", style).size.width.toFloat()
            val left = numbers + 8.dp.toPx()
            val frame = CurveFrame(curve, left + inset, size.width - inset, now.size.height + 6.dp.toPx(), size.height - inset)
            val ticks = frame.ticks.map { it to measurer.measure("$it", style) }
            val insight = curve.insight
            fun points(scores: List<Double>) = insight.x.zip(scores) { x, score -> Offset(frame.x(x), frame.y(score)) }
            val line = pathThrough(points(insight.mean))
            val band = pathThrough(points(insight.high) + points(insight.low).asReversed())
            onDrawBehind {
                val top = now.size.height + 4.dp.toPx()
                if (curve.showBest) {
                    val zone = frame.x(insight.sweetFrom)
                    drawRoundRect(
                        colors.sweetSpot,
                        topLeft = Offset(zone, top),
                        size = Size((frame.x(insight.sweetTo) - zone).coerceAtLeast(6.dp.toPx()), size.height - top),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                    )
                }
                ticks.forEach { (tick, label) ->
                    val y = frame.y(tick.toDouble())
                    drawLine(colors.grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
                    drawText(label, topLeft = Offset(numbers - label.size.width, y - label.size.height / 2f))
                }
                clipRect(top = top) { drawPath(band, colors.band) }
                val today = frame.x(curve.today)
                val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                drawLine(colors.today, Offset(today, top), Offset(today, size.height), 1.5.dp.toPx(), pathEffect = dashes)
                drawText(now, topLeft = Offset((today - now.size.width / 2f).coerceIn(left, size.width - now.size.width), 0f))
                drawPath(line, colors.line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                frame.dots.forEach { run(Offset(frame.x(it.amount), frame.y(it.score)), colors) }
            }
        },
    )
}

internal val CurveHeight = 136.dp

private fun pathThrough(points: List<Offset>) = Path().apply {
    points.forEachIndexed { i, point -> if (i == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
}

private class CurveColors(val line: Color, val band: Color, val sweetSpot: Color, val run: Color, val today: Color, val grid: Color, val card: Color)

@Composable
private fun curveColors(): CurveColors {
    val scheme = MaterialTheme.colorScheme
    val line = SousTheme.accents.chartNormal
    return CurveColors(
        line = line,
        band = line.copy(alpha = 0.14f),
        sweetSpot = scheme.tertiaryContainer,
        run = scheme.onSurface,
        today = scheme.onSurfaceVariant,
        grid = scheme.outlineVariant.copy(alpha = 0.6f),
        card = scheme.surfaceContainerLow,
    )
}

private fun DrawScope.run(center: Offset, colors: CurveColors) {
    drawCircle(colors.card, 7.dp.toPx(), center)
    drawCircle(colors.run, 5.dp.toPx(), center)
}

/** What the pictures of all amounts have in common, explained once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CurveLegend(modifier: Modifier = Modifier) {
    val colors = curveColors()
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LegendItem("What I expect") {
            drawRect(colors.band, topLeft = Offset(0f, 4.dp.toPx()), size = Size(size.width, size.height - 8.dp.toPx()))
            drawLine(colors.line, Offset(0f, center.y), Offset(size.width, center.y), 3.dp.toPx())
        }
        LegendItem("Your runs") { run(center, colors) }
        LegendItem("Probably best") { drawRoundRect(colors.sweetSpot, cornerRadius = CornerRadius(6.dp.toPx())) }
    }
}
