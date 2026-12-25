package com.lioravrahami.souschef.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.ui.theme.SousTheme

/** A ringing alarm can be stopped wherever the cook is in the app, not only on the page it belongs to. Null = all is quiet. */
@Composable
internal fun AlarmBanner(ringing: KitchenTimer?, onStop: (KitchenTimer) -> Unit, onOpen: (KitchenTimer) -> Unit, modifier: Modifier = Modifier) {
    // Still needed while it slides away.
    var shown by remember { mutableStateOf(ringing) }
    if (ringing != null) shown = ringing
    AnimatedVisibility(ringing != null, modifier, enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
        val timer = shown ?: return@AnimatedVisibility
        Surface(
            color = SousTheme.accents.alarm,
            contentColor = SousTheme.accents.onAlarm,
            shape = MaterialTheme.shapes.large,
            shadowElevation = 12.dp,
            modifier = Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth(),
        ) {
            Row(
                Modifier.clickable(enabled = timer.trialId.isNotEmpty()) { onOpen(timer) }.padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("${timer.label} is done!", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (timer.title.isNotBlank()) Text(timer.title, style = MaterialTheme.typography.titleSmall)
                }
                Button(
                    onClick = { onStop(timer) },
                    colors = ButtonDefaults.buttonColors(containerColor = SousTheme.accents.onAlarm, contentColor = SousTheme.accents.alarm),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    modifier = Modifier.heightIn(min = 80.dp).widthIn(min = 120.dp),
                ) {
                    Text("STOP", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
