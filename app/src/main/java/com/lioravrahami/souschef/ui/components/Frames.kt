package com.lioravrahami.souschef.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.theme.SousTheme

/** A screen with a big title, an optional back arrow and content below. */
@Composable
fun SousScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .heightIn(min = 80.dp)
                    .padding(start = if (onBack == null) 24.dp else 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) BigIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = if (onBack == null) 0.dp else 8.dp),
                )
                actions()
            }
        },
        bottomBar = bottomBar,
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading), modifier = modifier.padding(top = 8.dp))
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(72.dp)) }
}

/** A friendly full-page message with at most one thing to do. */
@Composable
fun MessagePage(title: String, text: String, modifier: Modifier = Modifier, button: String? = null, onClick: () -> Unit = {}) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (button != null) BigButton(button, onClick)
    }
}

/** Asks before something cannot be taken back. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismiss: String = "Cancel",
    danger: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 60.dp)) {
                Text(
                    confirm,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 60.dp)) {
                Text(dismiss, style = MaterialTheme.typography.titleMedium)
            }
        },
    )
}

/** The scores of a recipe as a tiny line, oldest to newest; the last one as a dot in its colour. */
@Composable
fun ScoreLine(scores: List<Double>, modifier: Modifier = Modifier) {
    if (scores.size < 2) return
    val line = MaterialTheme.colorScheme.outline
    val dot = SousTheme.accents.score(scores.last())
    Canvas(modifier) {
        val low = (scores.min() - 0.5).coerceAtLeast(0.0)
        val high = (scores.max() + 0.5).coerceAtMost(10.0)
        val inset = 6.dp.toPx()
        fun point(i: Int) = Offset(
            x = inset + (size.width - 2 * inset) * i / (scores.size - 1),
            y = inset + (size.height - 2 * inset) * (1 - ((scores[i] - low) / (high - low))).toFloat(),
        )
        val path = Path().apply {
            scores.indices.forEach { i -> point(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
        }
        drawPath(path, line, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(dot, radius = 6.dp.toPx(), center = point(scores.lastIndex))
    }
}

@Composable
fun Gap(size: androidx.compose.ui.unit.Dp) {
    Spacer(Modifier.width(size).heightIn(min = size))
}
