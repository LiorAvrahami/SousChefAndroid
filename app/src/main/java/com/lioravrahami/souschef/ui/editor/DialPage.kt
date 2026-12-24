package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.theme.SousTheme

/** How long to wait: turn the dial, then get it right to the minute with the buttons below. */
@Composable
internal fun DialPage(startSeconds: Int, onBack: () -> Unit, onDone: (seconds: Int) -> Unit) {
    var seconds by rememberSaveable { mutableIntStateOf(startSeconds) }
    var scale by rememberSaveable { mutableStateOf(DialMath.scaleFor(startSeconds)) }

    val scales = @Composable {
        ScaleSwitch(scale) { chosen ->
            scale = chosen
            seconds = seconds.coerceAtMost(chosen.totalSeconds)
        }
    }
    val dial = @Composable { modifier: Modifier -> EggTimerDial(seconds, scale, onTurn = { seconds = it }, modifier) }
    val buttons = @Composable {
        FineButtons(scale, seconds) { up ->
            seconds = DialMath.nudge(seconds, scale, up)
            if (seconds > scale.totalSeconds) scale = scale.longer ?: scale
        }
        BigButton("Done", { onDone(seconds) }, Modifier.testTag(TestTags.DIAL_DONE), enabled = seconds > 0)
    }

    SousScreen("How long?", onBack = onBack) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            when {
                maxWidth > maxHeight -> Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    dial(Modifier.fillMaxHeight())
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        scales()
                        buttons()
                    }
                }
                maxHeight < 440.dp -> Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    scales()
                    dial(Modifier.size(240.dp))
                    buttons()
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    scales()
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                        dial(Modifier.size(minOf(maxWidth, maxHeight, 420.dp)))
                    }
                    buttons()
                }
            }
        }
    }
}

/** How much time fits on the dial. */
@Composable
private fun ScaleSwitch(scale: DialScale, onChoose: (DialScale) -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DialScale.entries.forEach { option ->
                val isChosen = option == scale
                Surface(
                    selected = isChosen,
                    onClick = { onChoose(option) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (isChosen) SousTheme.accents.alarm else Color.Transparent,
                    contentColor = if (isChosen) SousTheme.accents.onAlarm else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).heightIn(min = 60.dp),
                ) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.padding(vertical = 15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FineButtons(scale: DialScale, seconds: Int, onNudge: (up: Boolean) -> Unit) {
    val step = AmountFormatter.duration(scale.fineSeconds)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigButton("−$step", { onNudge(false) }, Modifier.weight(1f), ButtonRole.QUIET, enabled = seconds > 0, tight = true)
        BigButton("+$step", { onNudge(true) }, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
    }
}
