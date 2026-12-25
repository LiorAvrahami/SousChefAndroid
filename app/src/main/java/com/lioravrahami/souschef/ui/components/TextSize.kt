package com.lioravrahami.souschef.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp

/**
 * [style] with the largest letters, between [maxSp] and [minSp], with which [text] fits into [width] x [height] pixels. Null if it
 * does not even fit with the smallest ones.
 */
fun TextMeasurer.largestFitting(text: AnnotatedString, style: TextStyle, width: Int, height: Int, minSp: Float, maxSp: Float = 44f): TextStyle? =
    generateSequence(maxSp) { size -> (size - 2f).takeIf { it >= minSp } }
        .map { style.sized(it) }
        .firstOrNull { candidate ->
            val result = measure(text, candidate, constraints = Constraints(maxWidth = width))
            result.size.height <= height && !result.hasBrokenWord(text)
        }

/** For a text of any length. Hebrew and Arabic text runs from right to left by itself. */
fun TextStyle.sized(sp: Float) = copy(
    fontSize = sp.sp,
    lineHeight = (sp * 1.22f).sp,
    textDirection = TextDirection.Content,
)

/** Whether a line ends in the middle of a word, which only happens when the word is too long for the line. */
private fun TextLayoutResult.hasBrokenWord(text: AnnotatedString): Boolean =
    (0 until lineCount - 1).any { line ->
        val end = getLineEnd(line)
        end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
    }
