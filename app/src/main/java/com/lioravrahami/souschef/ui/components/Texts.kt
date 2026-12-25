package com.lioravrahami.souschef.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.lioravrahami.souschef.core.recipe.TextPiece

/** Numbers jump out of an instruction; numbers of an experiment do so in its colour. */
@Composable
fun List<TextPiece>.styled(): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    return buildAnnotatedString {
        orderly().forEach { piece ->
            if (piece.strong || piece.changed) {
                withStyle(SpanStyle(color = if (piece.changed) scheme.tertiary else scheme.primary, fontWeight = FontWeight.ExtraBold)) { append(piece.text) }
            } else {
                append(piece.text)
            }
        }
    }
}

/** The instruction as one text, fit for Hebrew as well. */
fun List<TextPiece>.plain(): String = orderly().joinToString("") { it.text }.trim()

/**
 * A number and its unit stay on one line, and in a sentence that runs from right to left they keep their order: without the
 * marks around it, "180 °C" would be shown as "C° 180".
 */
private fun List<TextPiece>.orderly(): List<TextPiece> {
    val isRightToLeft = any { piece -> piece.text.any(::isRightToLeft) }
    return map { piece ->
        val together = piece.text.replace(' ', NO_BREAK)
        when {
            !piece.strong && !piece.changed -> piece
            isRightToLeft && piece.text.none(::isRightToLeft) -> piece.copy(text = LEFT_TO_RIGHT + together + END)
            else -> piece.copy(text = together)
        }
    }
}

/** Whether [char] belongs to Hebrew or another language that is written from right to left. */
fun isRightToLeft(char: Char): Boolean = when (Character.getDirectionality(char)) {
    Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
    else -> false
}

private const val NO_BREAK = '\u00A0'
private const val LEFT_TO_RIGHT = "\u2066"
private const val END = "\u2069"
