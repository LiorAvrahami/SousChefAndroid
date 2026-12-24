package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.BigIconButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard

/** What is asked after every meal. The cook can add questions, and take back those that are not part of the app. */
@Composable
internal fun TasteQuestions(questions: List<TasteQuestion>, onAsk: (low: String, high: String) -> Unit, onStopAsking: (TasteQuestion) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("What I ask after a meal")
        SousCard {
            questions.forEach { question ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${question.low} or ${question.high.replaceFirstChar { it.lowercase() }}?", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (question.isOwn) BigIconButton(Icons.Default.Close, "Stop asking: ${question.low}", { onStopAsking(question) })
                }
            }
        }
        BigButton("Ask one more thing", { adding = true }, role = ButtonRole.QUIET, icon = Icons.Default.Add)
    }
    if (adding) {
        QuestionSheet(
            onAsk = { low, high ->
                onAsk(low, high)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuestionSheet(onAsk: (low: String, high: String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        QuestionEditor(onAsk, Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding())
    }
}

/** The two ends of a scale; "just right" is always in between. */
@Composable
internal fun QuestionEditor(onAsk: (low: String, high: String) -> Unit, modifier: Modifier = Modifier) {
    var low by rememberSaveable { mutableStateOf("") }
    var high by rememberSaveable { mutableStateOf("") }
    val isReady = low.isNotBlank() && high.isNotBlank()
    Column(modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("What else can go wrong?", style = MaterialTheme.typography.headlineMedium)
        Text(
            "I'll ask about it after every meal of this recipe, and learn what it depends on.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        End("Too little of it", "e.g. Not sweet enough", low, ImeAction.Next) { low = it }
        End("Too much of it", "e.g. Too sweet", high, ImeAction.Done) { high = it }
        BigButton("Ask me that", { onAsk(low, high) }, Modifier.padding(top = 4.dp, bottom = 16.dp), enabled = isReady)
    }
}

@Composable
private fun End(label: String, example: String, text: String, action: ImeAction, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = text,
            onValueChange = { onChange(it.take(LONGEST_LABEL)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium,
            shape = MaterialTheme.shapes.medium,
            placeholder = { Text(example, style = MaterialTheme.typography.titleMedium) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = action),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** It has to fit on a button of the rating page. */
private const val LONGEST_LABEL = 24
