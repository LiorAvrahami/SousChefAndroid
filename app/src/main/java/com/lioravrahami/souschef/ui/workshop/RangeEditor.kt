package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import kotlin.math.abs
import kotlin.math.max

/**
 * Moves the two ends of a range in steps a cook can measure. Today's amount always stays inside, the lower end never goes
 * below what is safe to eat ([floor]).
 */
internal class RangeSteps(private val amount: Amount, floor: Double? = null) {
    private val today = amount.value
    private val lowest = max(if (amount.kind == AmountKind.TEMPERATURE) today - 100 else today / 5, floor ?: Double.NEGATIVE_INFINITY)
    private val highest = if (amount.kind == AmountKind.TEMPERATURE) today + 100 else today * 5

    /** Measurable, but large enough to get somewhere: about a twentieth of the amount. */
    private val step = max(Knobs.resolution(today, amount.unit, amount.kind), abs(today) / 20)

    fun low(from: Double, up: Boolean): Double = move(from, up).coerceIn(minOf(lowest, today), today)

    fun high(from: Double, up: Boolean): Double = move(from, up).coerceIn(today, highest)

    private fun move(from: Double, up: Boolean): Double {
        val step = if (up) step else -step
        // When rounding swallows the step, two of them get through.
        return listOf(step, 2 * step).map { snap((from + it).coerceIn(minOf(lowest, today), highest)) }.firstOrNull { it != from } ?: from
    }

    private fun snap(value: Double) = Knobs.snap(value, amount.unit, amount.kind)
}

/** How far may experiments go with this amount? */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RangeSheet(
    tweak: Tweak,
    formatter: AmountFormatter,
    onSave: (low: Double, high: Double) -> Unit,
    onUsual: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        RangeEditor(tweak, formatter, onSave, onUsual, Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding())
    }
}

@Composable
internal fun RangeEditor(
    tweak: Tweak,
    formatter: AmountFormatter,
    onSave: (low: Double, high: Double) -> Unit,
    onUsual: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val range = tweak.range
    val steps = remember(tweak.amount, range.floor) { RangeSteps(tweak.amount, range.floor) }
    var low by rememberSaveable { mutableDoubleStateOf(range.low) }
    var high by rememberSaveable { mutableDoubleStateOf(range.high) }
    Column(modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tweak.name, style = MaterialTheme.typography.headlineMedium)
            Text(
                "How far may experiments go? Your recipe has ${tweak.view.primary}.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Stepper("At least", low, tweak.amount, formatter, steps::low) { low = it }
        if (range.floorReason != null && low <= (range.floor ?: low)) {
            Text(range.floorReason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Stepper("At most", high, tweak.amount, formatter, steps::high) { high = it }
        Column(Modifier.padding(top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Save", { onSave(low, high) }, enabled = low != range.low || high != range.high)
            if (range.chosen) BigButton("Back to the usual range", onUsual, role = ButtonRole.QUIET)
        }
    }
}

/** An amount between two big buttons. [move] gives the next value, the same one when there is no further to go. */
@Composable
private fun Stepper(
    title: String,
    value: Double,
    amount: Amount,
    formatter: AmountFormatter,
    move: (from: Double, up: Boolean) -> Double,
    onChange: (Double) -> Unit,
) {
    val type = MaterialTheme.typography
    val view = formatter.view(value, amount.unit, amount.name)
    val less = move(value, false)
    val more = move(value, true)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = type.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StepButton("−", "$title: less", enabled = less != value) { onChange(less) }
            Column(Modifier.weight(1f).heightIn(min = 76.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(view.primary, style = type.headlineMedium, textAlign = TextAlign.Center)
                view.secondary?.let {
                    Text(glued(it), style = type.titleSmall, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                }
            }
            StepButton("+", "$title: more", enabled = more != value) { onChange(more) }
        }
    }
}

@Composable
private fun StepButton(sign: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = if (enabled) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (enabled) scheme.onPrimaryContainer else scheme.outline,
        modifier = Modifier.size(84.dp, 76.dp).semantics { contentDescription = description },
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(sign, style = MaterialTheme.typography.displaySmall) }
    }
}
