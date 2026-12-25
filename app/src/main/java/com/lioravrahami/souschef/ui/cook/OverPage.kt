package com.lioravrahami.souschef.ui.cook

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.ui.components.MessagePage
import com.lioravrahami.souschef.ui.components.rememberTimerFace

/**
 * The cooking is rated, thrown away or deleted. If something of it is still in the oven, its timer goes on here, and here the cook
 * can stop it. Like all cooking pages, this one shows the timers of all dishes.
 */
@Composable
internal fun OverPage(
    trialId: String,
    timers: List<KitchenTimer>,
    clock: TimerClock,
    onExtend: (KitchenTimer, Int) -> Unit,
    onStop: (KitchenTimer) -> Unit,
    onOpen: (KitchenTimer) -> Unit,
    onLeave: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val own = timers.filter { it.trialId == trialId }
    val timer = own.firstOrNull { it.id == chosen } ?: own.firstOrNull()
    CookingSurface(timeIsUp = timer != null && rememberTimerFace(timer, clock).done) {
        TimerStrip(
            timers = timers.filter { it.id != timer?.id },
            trialId = trialId,
            clock = clock,
            onOpen = { if (it.trialId == trialId) chosen = it.id else if (it.trialId.isNotEmpty()) onOpen(it) },
            onStop = onStop,
        )
        if (timer == null) {
            MessagePage("All done", "This cooking is over.", button = "Back", onClick = onLeave)
        } else {
            Title(timer.title)
            OutlivingTimer(timer, clock, onExtend, onEnd = { onStop(timer) }, onLeave)
        }
    }
}

@Composable
private fun Title(recipe: String) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(recipe, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("This cooking is over.", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}
