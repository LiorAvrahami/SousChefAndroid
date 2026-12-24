package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousScreen

/** Asked only when the ingredients have changed: is this the recipe from now on, or a second way to cook it? */
@Composable
internal fun QuestionPage(difference: Difference, onAnswer: (Way) -> Unit, onBack: () -> Unit) {
    SousScreen("One recipe or two?", onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(difference.inWords(), style = MaterialTheme.typography.bodyLarge)
            Answer(
                button = if (difference.otherVersion == null) "Replace my recipe" else "Replace “${difference.otherVersion}”",
                explanation = "The new one takes its place. The old one goes to the archive" +
                    if (difference.runs == 0) "." else " with its ${runs(difference.runs)}.",
                onClick = { onAnswer(Way.REPLACE) },
            )
            Answer(
                button = "Keep both, try it as another version",
                explanation = "The old one stays as it is. Experiments will find out which one tastes better.",
                onClick = { onAnswer(Way.KEEP_BOTH) },
            )
        }
    }
}

@Composable
private fun Answer(button: String, explanation: String, onClick: () -> Unit) {
    SousCard {
        BigButton(button, onClick)
        Text(explanation, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    }
}

private fun runs(count: Int) = if (count == 1) "1 run" else "$count runs"

/** "New: cumin. Gone: salt. Your 12 runs belong to the recipe as it was." */
private fun Difference.inWords(): String {
    val ingredients = listOfNotNull(
        added.takeIf { it.isNotEmpty() }?.joinToString(prefix = "New: ", postfix = ".") { isolated(it) },
        removed.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Gone: ", postfix = ".") { isolated(it) },
    ).joinToString(" ").ifEmpty { "Some amounts or times are new, gone, in another order or in another unit." }
    return when (runs) {
        0 -> ingredients
        1 -> "$ingredients Your 1 run belongs to the recipe as it was."
        else -> "$ingredients Your $runs runs belong to the recipe as it was."
    }
}
