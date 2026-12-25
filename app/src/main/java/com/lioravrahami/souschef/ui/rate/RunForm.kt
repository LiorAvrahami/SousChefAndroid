package com.lioravrahami.souschef.ui.rate

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Everything the form shows besides the cook's own answers. */
data class RunForm(
    val recipeName: String,
    val isExperiment: Boolean,
    /** What was different from the recipe. */
    val changes: List<AmountRow>,
    val marks: ScoreMarks,
    val axes: List<RatingAxis>,
    /** What Sous Chef has read out of the comment, by taste scale. */
    val readAxes: Map<String, Double> = emptyMap(),
    /** Empty when the amounts no longer fit the recipe. */
    val amounts: List<AmountRow>,
    /** 2.0 = a double batch, and the amounts are those of a double batch. */
    val scale: Double = 1.0,
)

/** The scrolling page both forms stand on. It keeps the line being typed above the keyboard. */
@Composable
internal fun FormPage(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
        content = content,
    )
}

/** Always within reach of a thumb. Smaller while the keyboard needs the space. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SaveBar(enabled: Boolean, onSave: () -> Unit) {
    val typing = WindowInsets.isImeVisible
    if (typing && !enabled) return
    val modifier = Modifier.imePadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).testTag(TestTags.RATE_SAVE)
    if (typing) BigButton("Save", onSave, modifier) else GiantButton("Save", onSave, modifier, icon = Icons.Default.Check, enabled = enabled)
}

/** What was special about the run, short enough to leave room for the question below it. */
@Composable
internal fun ChangesStrip(title: String, changes: List<AmountRow>, isExperiment: Boolean, why: String = "") {
    val scheme = MaterialTheme.colorScheme
    SousCard(
        color = if (isExperiment) scheme.tertiaryContainer else scheme.surfaceContainerLow,
        padding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isExperiment) Icon(SousIcons.Flask, contentDescription = "Experiment", modifier = Modifier.size(26.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        if (why.isNotBlank()) Text(why, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content))
        changes.forEach { change ->
            Text(
                buildAnnotatedString {
                    append(change.name.isolated() + " ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(change.text.unbroken()) }
                    append(" " + change.remark.orEmpty().unbroken())
                },
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

/** A number and its unit stay on one line. */
internal fun String.unbroken() = replace(AFTER_NUMBER, "\u00A0")

private val AFTER_NUMBER = Regex("""(?<=[≈+\d¼⅓½⅔¾⅛]) """)

// ---------------------------------------------------------------- taste

private val GAP = 6.dp
private val AIR = 8.dp
private const val JUST_RIGHT = "Just right"

/** One row per taste scale. Nothing selected means "not answered". */
@Composable
internal fun TasteQuestion(axes: List<RatingAxis>, answers: Map<String, Double>, read: Map<String, Double>, onTap: (axisId: String, side: Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Anything off?")
        Text(
            "Tap once for a bit, twice for a lot.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BoxWithConstraints {
            // "Just right" fits on two short lines, so the long words left and right of it get the space.
            val middle = maxWidth * 0.21f
            val side = (maxWidth - middle - GAP * 4) / 2
            val style = labelStyle(axes, side - AIR * 2)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                axes.forEach { axis ->
                    TasteScale(axis, answers[axis.id]?.roundToInt(), middle, style) { onTap(axis.id, it) }
                    val hint = read[axis.id]?.roundToInt()?.takeIf { axis.id !in answers }
                    if (hint != null) ReadByChef(axis, hint)
                }
            }
        }
    }
}

/** One size for all labels: the largest one that does not break a word. */
@Composable
private fun labelStyle(axes: List<RatingAxis>, room: Dp): TextStyle {
    val style = MaterialTheme.typography.titleSmall.copy(textAlign = TextAlign.Center, textDirection = TextDirection.Content)
    val measurer = rememberTextMeasurer()
    val available = with(LocalDensity.current) { room.toPx() }
    return remember(axes, style, available, measurer) {
        fun width(word: String, size: Float) =
            measurer.measure(word, style.copy(fontWeight = FontWeight.Bold, fontSize = size.sp), softWrap = false).size.width
        val largest = style.fontSize.value
        val words = axes.flatMap { listOf(it.lowLabel, it.highLabel) }.flatMap { label -> (0..2).flatMap { tasteWords(label, it).split(' ') } }
        val longest = words.distinct().maxByOrNull { width(it, largest) }.orEmpty()
        val size = generateSequence(largest) { it - 1 }.first { it <= SMALLEST || width(longest, it) <= available }
        style.copy(fontSize = size.sp, lineHeight = (size * 1.35f).sp)
    }
}

/** Better a broken word than letters nobody can read. */
private const val SMALLEST = 12f

@Composable
private fun TasteScale(axis: RatingAxis, answer: Int?, middle: Dp, style: TextStyle, onTap: (side: Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHighest) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(GAP), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            Side(axis.lowLabel, -(answer ?: 0), style, Modifier.weight(1f)) { onTap(-1) }
            Answer(
                JUST_RIGHT,
                selected = answer == 0,
                color = if (answer == 0) SousTheme.accents.good else scheme.surfaceContainerLow,
                onColor = if (answer == 0) scheme.surfaceContainerLowest else scheme.onSurface,
                style = style,
                modifier = Modifier.width(middle),
                onClick = { onTap(0) },
            )
            Side(axis.highLabel, answer ?: 0, style, Modifier.weight(1f)) { onTap(1) }
        }
    }
}

/**
 * "Too dry", which becomes "A bit too dry" (outlined) and "Way too dry" (filled). [strength] is 0 or less when the other side
 * was chosen.
 */
@Composable
private fun Side(label: String, strength: Int, style: TextStyle, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (color, onColor) = when {
        strength <= 0 -> scheme.surfaceContainerLow to scheme.onSurface
        strength == 1 -> scheme.primaryContainer to scheme.onPrimaryContainer
        else -> scheme.primary to scheme.onPrimary
    }
    Answer(
        text = tasteWords(label, strength.coerceIn(0, 2)),
        selected = strength > 0,
        color = color,
        onColor = onColor,
        style = style,
        modifier = modifier,
        border = if (strength == 1) BorderStroke(3.dp, scheme.primary) else null,
        onClick = onClick,
    )
}

@Composable
private fun Answer(
    text: String,
    selected: Boolean,
    color: Color,
    onColor: Color,
    style: TextStyle,
    modifier: Modifier,
    border: BorderStroke? = null,
    onClick: () -> Unit,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = color,
        contentColor = onColor,
        border = border,
        modifier = modifier.heightIn(min = 76.dp).fillMaxHeight(),
    ) {
        Box(Modifier.padding(horizontal = AIR / 2, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(text, style = style, fontWeight = if (selected) FontWeight.Bold else null)
        }
    }
}

@Composable
private fun ReadByChef(axis: RatingAxis, answer: Int) {
    val words = if (answer == 0) JUST_RIGHT else tasteWords(if (answer < 0) axis.lowLabel else axis.highLabel, abs(answer).coerceAtMost(2))
    Text(
        "Sous Chef read in your comment: “${words.isolated()}”",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

// ---------------------------------------------------------------- comment

@Composable
internal fun CommentQuestion(comment: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Tell Sous Chef more")
        OutlinedTextField(
            value = comment,
            onValueChange = onChange,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            shape = MaterialTheme.shapes.large,
            minLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            placeholder = { Text("e.g. the crust was perfect, the inside a bit dense", style = MaterialTheme.typography.bodyLarge) },
            modifier = Modifier.fillMaxWidth().testTag(TestTags.RATE_COMMENT),
        )
    }
}

// ---------------------------------------------------------------- amounts

/** Every amount with a big − and +. Closed until it is needed, because usually nothing was different. */
@Composable
internal fun AmountsQuestion(
    title: String,
    /** Shown while nothing is different. */
    invitation: String,
    rows: List<AmountRow>,
    scale: Double,
    onStep: (index: Int, up: Boolean) -> Unit,
) {
    if (rows.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val special = rows.filter { it.remark != null }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SousCard(padding = PaddingValues(0.dp)) {
            Row(
                Modifier
                    .clickable(onClickLabel = if (open) "Hide" else "Show") { open = !open }
                    .heightIn(min = 88.dp)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    if (open) {
                        if (scale != 1.0) Hint("For ${AmountFormatter.number(scale)}× the recipe, as you cooked it.")
                    } else {
                        if (special.isEmpty()) Hint(invitation)
                        special.take(MANY).forEach { Remark(it.summary, it.timed) }
                        if (special.size > MANY) Hint("and ${special.size - MANY} more")
                    }
                }
                Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(40.dp))
            }
        }
        if (open) rows.forEach { row -> AmountStepper(row) { up -> onStep(row.index, up) } }
    }
}

/** More special amounts than this are only counted while the list is closed. */
private const val MANY = 3

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What was different; with a clock when the kitchen timer noticed it. */
@Composable
private fun Remark(text: String, timed: Boolean) {
    val color = if (timed) SousTheme.accents.timer else MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (timed) Icon(SousIcons.Timer, contentDescription = "Timer", tint = color, modifier = Modifier.size(22.dp))
        Text(text.unbroken(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = color)
    }
}

@Composable
private fun AmountStepper(row: AmountRow, onStep: (up: Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                row.name,
                style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(row.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (row.detail != null) Text(row.detail.unbroken(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            row.remark?.let { Remark(it, row.timed) }
        }
        StepButton("−", "Less: ${row.name}", row.canBeLess) { onStep(false) }
        StepButton("+", "More: ${row.name}", enabled = true) { onStep(true) }
    }
}

/** One step per tap; holding it goes on until it is released. */
@Composable
internal fun StepButton(sign: String, description: String, enabled: Boolean, onStep: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val held by touches.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        running = false
        if (!held) return@LaunchedEffect
        delay(HOLD_MS)
        running = true
        while (true) {
            step()
            delay(REPEAT_MS)
        }
    }
    val scheme = MaterialTheme.colorScheme
    Surface(
        // Letting go after holding is not one more step.
        onClick = { if (!running) onStep() },
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = scheme.surfaceContainerHighest,
        contentColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.3f),
        interactionSource = touches,
        modifier = Modifier.size(68.dp).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) { Text(sign, style = MaterialTheme.typography.headlineLarge) }
    }
}

private const val HOLD_MS = 450L
private const val REPEAT_MS = 90L
