package com.lioravrahami.souschef.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp

/**
 * Text as large as its space allows, between [maxSp] and [minSp]. If it does not even fit at the smallest size it can be
 * scrolled. Give it a bounded height. Hebrew and Arabic text runs from right to left by itself.
 */
@Composable
fun AutoSizeText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxSp: Float = 44f,
    minSp: Float = 26f,
    alignment: Alignment = Alignment.CenterStart,
) {
    BoxWithConstraints(modifier, contentAlignment = alignment) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val fitted = remember(text, style, maxWidth, maxHeight, density, maxSp, minSp) {
            generateSequence(maxSp) { size -> (size - 2f).takeIf { it >= minSp } }
                .map { style.sized(it) }
                .firstOrNull { candidate ->
                    val result = measurer.measure(text, candidate, constraints = Constraints(maxWidth = constraints.maxWidth))
                    result.size.height <= constraints.maxHeight && !result.hasBrokenWord(text)
                }
        }
        if (fitted != null) {
            Text(text, style = fitted, modifier = Modifier.fillMaxWidth())
        } else {
            Box(Modifier.verticalScroll(rememberScrollState())) {
                Text(text, style = style.sized(minSp), modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun TextStyle.sized(size: Float) = copy(
    fontSize = size.sp,
    lineHeight = (size * 1.22f).sp,
    textDirection = TextDirection.Content,
)

/** Whether a line ends in the middle of a word, which only happens when the word is too long for the line. */
private fun androidx.compose.ui.text.TextLayoutResult.hasBrokenWord(text: AnnotatedString): Boolean =
    (0 until lineCount - 1).any { line ->
        val end = getLineEnd(line)
        end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
    }
