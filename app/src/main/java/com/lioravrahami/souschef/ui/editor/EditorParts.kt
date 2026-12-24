package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.isRightToLeft
import com.lioravrahami.souschef.ui.theme.SousTheme

/** The place of a step in the recipe; for waiting times a timer, as in the list of all steps while cooking. */
@Composable
internal fun StepNumber(number: Int, isWait: Boolean) {
    Box(Modifier.widthIn(min = 30.dp).heightIn(min = 30.dp), contentAlignment = Alignment.Center) {
        if (isWait) {
            Icon(SousIcons.Timer, contentDescription = null, tint = SousTheme.accents.timer, modifier = Modifier.size(30.dp))
        } else {
            Text("$number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A button on a coloured card: nothing but its text, and still easy to hit. */
@Composable
internal fun ColumnScope.TextAction(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 60.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

// ---------------------------------------------------------------- Hebrew and English in one line

private const val LEFT_TO_RIGHT = "\u2066"
private const val AS_IT_IS = "\u2068"
private const val END = "\u2069"

/** Invisible marks around the cook's own words keep Hebrew from mixing with the numbers and the English next to it. */
internal fun isolated(text: String) = AS_IT_IS + text + END

/** "180 °C", "1 1/2", "8 fl oz": would be shown back to front in the middle of a Hebrew sentence. */
private val LEFT_TO_RIGHT_PIECE = Regex("""[0-9½¼¾⅓⅔⅛](?:[0-9½¼¾⅓⅔⅛.,/ –-]*[0-9½¼¾⅓⅔⅛])?(?: ?[A-Za-z°][A-Za-z°.'-]*)*""")

private fun leftToRightPieces(text: String): List<IntRange> =
    if (text.none(::isRightToLeft)) emptyList()
    else LEFT_TO_RIGHT_PIECE.findAll(text).filter { piece -> piece.value.any { it.isLetter() || it == ' ' || it == '°' } }.map { it.range }.toList()

/** A sentence whose amounts can be read, in any language. */
internal fun inOrder(sentence: String): String = marked(sentence, leftToRightPieces(sentence))

private fun marked(text: String, pieces: List<IntRange>): String {
    val result = StringBuilder(text)
    pieces.asReversed().forEach { result.insert(it.last + 1, END).insert(it.first, LEFT_TO_RIGHT) }
    return result.toString()
}

/** The same for a text that is being written on: the cursor does not notice the marks. */
internal object AmountsInOrder : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val pieces = leftToRightPieces(text.text)
        return if (pieces.isEmpty()) TransformedText(text, OffsetMapping.Identity)
        else TransformedText(AnnotatedString(marked(text.text, pieces)), OverMarks(pieces))
    }

    private class OverMarks(private val pieces: List<IntRange>) : OffsetMapping {
        /** Where the marks stand in the text with marks. */
        private val marks = pieces.flatMapIndexed { i, piece -> listOf(piece.first + 2 * i, piece.last + 2 * i + 2) }

        override fun originalToTransformed(offset: Int): Int = offset + pieces.count { it.first < offset } + pieces.count { it.last < offset }

        override fun transformedToOriginal(offset: Int): Int = offset - marks.count { it < offset }
    }
}
