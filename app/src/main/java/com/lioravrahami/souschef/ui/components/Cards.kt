package com.lioravrahami.souschef.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.theme.SousTheme

/** The soft white card everything sits on. Give [onClick] to make the whole card a button. */
@Composable
fun SousCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = color, contentColor = contentColorFor(color))
    val body: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    if (onClick != null) {
        Card(onClick = onClick, shape = MaterialTheme.shapes.large, colors = colors, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        Card(shape = MaterialTheme.shapes.large, colors = colors, modifier = modifier.fillMaxWidth(), content = body)
    }
}

/** How large an ingredient is shown, and the [gap] between two of them in dp. */
enum class CardSize(val gap: Int) {
    /** For one or two of them: readable from the other side of the kitchen. */
    LARGE(12),

    /** A row with the cups below the grams. */
    MEDIUM(12),

    /** The cups next to the grams, when there are many or the phone is small. */
    SMALL(8),
}

/** One ingredient: grams first, cups right next to them. */
@Composable
fun AmountCardView(card: AmountCard, modifier: Modifier = Modifier, size: CardSize = CardSize.LARGE) {
    val view = card.view
    val changed = card.usual != null
    SousCard(
        modifier = modifier,
        color = if (changed) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        padding = when (size) {
            CardSize.LARGE -> PaddingValues(horizontal = 24.dp, vertical = 20.dp)
            CardSize.MEDIUM -> PaddingValues(horizontal = 20.dp, vertical = 14.dp)
            CardSize.SMALL -> PaddingValues(horizontal = 16.dp, vertical = 10.dp)
        },
    ) {
        val name = card.name.replaceFirstChar { it.uppercase() }
        when (size) {
            CardSize.LARGE -> {
                Text(name, style = MaterialTheme.typography.titleLarge)
                Text(view.primary, style = MaterialTheme.typography.displayMedium)
                SecondLines(card, MaterialTheme.typography.headlineMedium, TextAlign.Start)
            }
            CardSize.MEDIUM -> NameAndAmount({ Text(name, style = MaterialTheme.typography.titleLarge) }) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(view.primary, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                    SecondLines(card, MaterialTheme.typography.titleMedium, TextAlign.End)
                }
            }
            CardSize.SMALL -> OneLine(card, name)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OneLine(card: AmountCard, name: String) {
    Column(horizontalAlignment = Alignment.End) {
        NameAndAmount({ Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                val middle = Modifier.align(Alignment.CenterVertically)
                Text(card.view.primary, middle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                card.view.secondary?.let {
                    Text(about(card) + it, middle, MaterialTheme.colorScheme.primary, textAlign = TextAlign.End, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        card.usual?.let { Usual(it.primary) }
    }
}

/** The amount stands behind the name; but where that leaves too little room for a long name, below it. */
@Composable
private fun NameAndAmount(name: @Composable () -> Unit, amount: @Composable () -> Unit) {
    Layout(listOf(name, amount)) { (names, amounts), room ->
        val behind = amounts.single().measure(room.copy(minWidth = 0, minHeight = 0))
        val left = room.maxWidth - behind.width - 12.dp.roundToPx()
        val oneRow = left >= minOf(names.single().maxIntrinsicWidth(room.maxHeight), room.maxWidth * 2 / 5)
        val first = names.single().measure(room.copy(minWidth = 0, minHeight = 0, maxWidth = if (oneRow) left else room.maxWidth))
        val height = if (oneRow) maxOf(first.height, behind.height) else first.height + behind.height
        layout(room.maxWidth, height) {
            first.placeRelative(0, if (oneRow) (height - first.height) / 2 else 0)
            behind.placeRelative(room.maxWidth - behind.width, if (oneRow) (height - behind.height) / 2 else first.height)
        }
    }
}

/** "≈ " when the other unit is only an estimate. */
private fun about(card: AmountCard) = if (if (card.view.counted) card.view.gramsEstimated else card.view.cupsEstimated) "≈ " else ""

@Composable
private fun Usual(amount: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(SousIcons.Flask, contentDescription = "Experiment", modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.tertiary)
        Text("usually $amount", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
private fun SecondLines(card: AmountCard, style: androidx.compose.ui.text.TextStyle, align: TextAlign) {
    card.view.secondary?.let { Text(about(card) + it, style = style, color = MaterialTheme.colorScheme.primary, textAlign = align) }
    card.view.asWritten?.let {
        Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align)
    }
    card.usual?.let { Usual(it.primary) }
}

/** "water  400 g → 440 g  +10 %" */
@Composable
fun ChangeRow(change: Changes.Change, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(change.name.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(change.fromText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("→", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(change.toText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        trailing()
    }
}

/** What an experiment is about, in the experiment colour. */
@Composable
fun ExperimentCard(
    title: String,
    plan: ExperimentPlan,
    changes: List<Changes.Change>,
    modifier: Modifier = Modifier,
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    SousCard(modifier, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(SousIcons.Flask, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall)
        }
        Text(plan.why, style = MaterialTheme.typography.bodyLarge)
        changes.forEach { ChangeRow(it) }
        footer()
    }
}

/** A score in its colour: "8.5". */
@Composable
fun ScoreBadge(score: Double?, modifier: Modifier = Modifier, large: Boolean = false) {
    val color = score?.let { SousTheme.accents.score(it) } ?: MaterialTheme.colorScheme.outline
    Surface(
        color = color,
        contentColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier,
    ) {
        Text(
            score?.let { scoreText(it) } ?: "–",
            style = if (large) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

/** "8.5", "7" */
fun scoreText(score: Double): String = AmountFormatter.number(Math.round(score * 10) / 10.0).let {
    // Fractions read badly in scores: always decimal.
    if (it.any { c -> c !in "0123456789." }) String.format(java.util.Locale.US, "%.1f", score) else it
}
