package com.lioravrahami.souschef.ui.settings

import android.app.Activity
import android.media.AudioManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.RingRecord
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.timer.TimerCheckItem
import com.lioravrahami.souschef.timer.TimerRisk
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.rememberTimerFace
import com.lioravrahami.souschef.ui.cook.inWords
import com.lioravrahami.souschef.ui.cook.tabular
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import kotlin.math.abs

internal data class TimerCheckState(
    /** Null while looking. */
    val items: List<TimerCheckItem>? = null,
    /** Risks whose settings page this phone would not open. */
    val lockedAway: Set<TimerRisk> = emptySet(),
    /** The test alarm, while it runs or rings. */
    val test: KitchenTimer? = null,
    /** How the test went that was started from this page. */
    val result: RingRecord? = null,
    /** How punctual the last alarms were, newest first. */
    val diary: List<RingRecord> = emptyList(),
)

internal class TimerCheckViewModel(private val app: AppContainer) : ViewModel() {
    private data class Here(val lockedAway: Set<TimerRisk> = emptySet(), val testEnds: Long? = null)

    private val here = MutableStateFlow(Here())

    // Looked at again and again: volume and "do not disturb" can be changed without leaving the page.
    private val items = flow {
        while (true) {
            emit(app.timerHealth.check())
            delay(1_500)
        }
    }

    val state: StateFlow<TimerCheckState> = combine(items, app.timers.timers, app.timers.diary, here) { items, timers, diary, here ->
        TimerCheckState(
            items = items,
            lockedAway = here.lockedAway,
            test = timers.firstOrNull { it.trialId.isEmpty() },
            result = here.testEnds?.let { due -> diary.firstOrNull { abs(it.dueWall - due) < 2_000 } },
            diary = diary,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), TimerCheckState())

    fun startTest() {
        val timer = app.timers.startSelfTest(TEST_SECONDS)
        here.update { it.copy(testEnds = timer.endWall) }
    }

    fun stopTest(timer: KitchenTimer) {
        app.timers.stop(timer.id)
    }

    fun couldNotOpen(risk: TimerRisk) = here.update { it.copy(lockedAway = it.lockedAway + risk) }
}

private const val TEST_SECONDS = 15

/** Is everything set so that timers will be heard? */
@Composable
fun TimerCheckScreen(app: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: TimerCheckViewModel = viewModel(factory = viewModelFactory { initializer { TimerCheckViewModel(app) } })
    val state by vm.state.collectAsStateWithLifecycle()

    VolumeKeysTurnUpTheAlarm()
    TimerCheckPage(
        state = state,
        clock = app.timers.clock,
        onBack = onBack,
        onFix = { item -> if (item.fix == null || !context.start(item.fix)) vm.couldNotOpen(item.risk) },
        onTest = vm::startTest,
        onStop = vm::stopTest,
    )
}

/** On this page the volume keys mean the alarm, not the music. */
@Composable
private fun VolumeKeysTurnUpTheAlarm() {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(activity) {
        val before = activity.volumeControlStream
        activity.volumeControlStream = AudioManager.STREAM_ALARM
        onDispose { activity.volumeControlStream = before }
    }
}

@Composable
internal fun TimerCheckPage(
    state: TimerCheckState,
    clock: TimerClock,
    onBack: () -> Unit,
    onFix: (TimerCheckItem) -> Unit,
    onTest: () -> Unit,
    onStop: (KitchenTimer) -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    SousScreen("Timer check", onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val problems = state.items.orEmpty().filter { !it.ok }
            val fine = state.items.orEmpty().filter { it.ok }
            Verdict(state.items != null, problems.size)
            problems.forEach { ProblemCard(it, it.risk in state.lockedAway, onFix) }
            SelfTest(state, hasProblems = problems.isNotEmpty(), clock, onTest, onStop)
            if (fine.isNotEmpty()) FineCard(fine)
            if (state.diary.isNotEmpty()) Diary(state.diary, today)
        }
    }
}

@Composable
private fun Verdict(known: Boolean, problems: Int) {
    val accents = SousTheme.accents
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            !known -> CircularProgressIndicator(Modifier.padding(8.dp).size(48.dp))
            problems == 0 -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = accents.good, modifier = Modifier.size(64.dp))
            else -> Icon(Icons.Default.Warning, contentDescription = null, tint = accents.timer, modifier = Modifier.size(64.dp))
        }
        Text(
            when {
                !known -> "Having a look …"
                problems == 0 -> "All set. Nothing is in the way of an alarm."
                else -> "${counted(problems, "thing")} could get in the way of an alarm."
            },
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

@Composable
private fun ProblemCard(item: TimerCheckItem, lockedAway: Boolean, onFix: (TimerCheckItem) -> Unit) {
    SousCard(color = SousTheme.accents.timerContainer) {
        Text(item.risk.title, style = MaterialTheme.typography.titleLarge)
        Text(item.risk.inWords, style = MaterialTheme.typography.bodyLarge)
        // The volume keys are always the quickest way.
        if (item.fix == null || lockedAway || item.risk == TimerRisk.VOLUME) Text(item.risk.byHand, style = MaterialTheme.typography.bodyLarge)
        if (item.fix != null && !lockedAway) BigButton("Fix it", { onFix(item) }, Modifier.padding(top = 8.dp), role = ButtonRole.TIMER)
    }
}

@Composable
private fun FineCard(items: List<TimerCheckItem>) {
    SousCard {
        items.forEach { item ->
            Row(
                Modifier.heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = "Fine", tint = SousTheme.accents.good, modifier = Modifier.size(36.dp))
                Column {
                    Text(item.risk.title, style = MaterialTheme.typography.titleMedium)
                    Text(item.risk.whenFine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Nothing convinces like hearing it. */
@Composable
private fun SelfTest(state: TimerCheckState, hasProblems: Boolean, clock: TimerClock, onTest: () -> Unit, onStop: (KitchenTimer) -> Unit) {
    val accents = SousTheme.accents
    val test = state.test
    if (test == null) {
        SousCard {
            Text("Hear it yourself", style = MaterialTheme.typography.headlineSmall)
            val result = state.result
            if (result == null) {
                Text("Press the button, then lock your phone at once. In $TEST_SECONDS seconds it has to ring.", style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(
                    if (result.wasOnTime) "It rang right on time." else "It rang ${result.punctuality.withUnitsAttached()}.",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (result.wasOnTime) accents.good else accents.timer,
                )
                if (!result.wasOnTime) {
                    Text(
                        if (hasProblems) "The point above may be the reason. Put it right, then test again."
                        else "Your phone may put apps to sleep on its own. Look for “battery” in its settings and let Sous Chef always run.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            BigButton(
                if (result == null) "Start the test" else "Test again",
                onTest, Modifier.padding(top = 8.dp), role = ButtonRole.TIMER, icon = SousIcons.Timer,
            )
        }
        return
    }
    val face = rememberTimerFace(test, clock)
    SousCard(color = if (face.done) accents.alarm else accents.timerContainer) {
        val content = if (face.done) accents.onAlarm else accents.onTimerContainer
        val gaveUp = test.state == TimerState.MISSED
        Text(
            if (gaveUp) "It rang until it gave up" else if (face.done) "It rings!" else "Lock your phone now",
            style = MaterialTheme.typography.headlineMedium,
            color = content,
        )
        if (face.done) {
            Button(
                onClick = { onStop(test) },
                colors = ButtonDefaults.buttonColors(containerColor = accents.onAlarm, contentColor = accents.alarm),
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 120.dp),
            ) { Text(if (gaveUp) "OK" else "STOP", style = MaterialTheme.typography.displaySmall) }
        } else {
            Text(AmountFormatter.clock(face.left), style = MaterialTheme.typography.displayLarge.tabular(), color = content)
            BigButton("Stop the test", { onStop(test) }, role = ButtonRole.QUIET)
        }
    }
}

@Composable
private fun Diary(diary: List<RingRecord>, today: LocalDate) {
    SectionTitle("The last alarms")
    SousCard {
        TimerLogic.punctuality(diary)?.let { Text(it.withUnitsAttached(), style = MaterialTheme.typography.titleMedium) }
        diary.take(DIARY_ROWS).forEach { record ->
            Row(
                Modifier.heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(record.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(momentInWords(record.dueWall, today), record.circumstances).joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    record.punctuality.withUnitsAttached(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (record.wasOnTime) SousTheme.accents.good else SousTheme.accents.timer,
                )
            }
        }
    }
}

private const val DIARY_ROWS = 6
