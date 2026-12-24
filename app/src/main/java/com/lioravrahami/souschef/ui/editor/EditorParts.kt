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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.components.SousIcons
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

/** Invisible marks around the cook's own words keep Hebrew from mixing with the numbers and the English next to it. */
internal fun isolated(text: String) = "\u2068$text\u2069"
