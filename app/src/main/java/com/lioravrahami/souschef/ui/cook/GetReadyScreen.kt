package com.lioravrahami.souschef.ui.cook

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.timer.TimerCheckItem
import com.lioravrahami.souschef.timer.TimerRisk
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.AmountCardView
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ChangeRow
import com.lioravrahami.souschef.ui.components.GiantButton
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.MessagePage
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.theme.SousTheme

/** The first page of every cooking: what to get out of the cupboard, how much of it, normal or experiment. */
@Composable
fun GetReadyScreen(
    app: AppContainer,
    recipeId: String,
    experiment: Boolean,
    onStarted: (trialId: String) -> Unit,
    onEditRecipe: (recipeId: String) -> Unit,
    onTweaks: (recipeId: String) -> Unit,
    onAddRun: (recipeId: String) -> Unit,
    onBack: () -> Unit,
) {
    val vm: GetReadyViewModel = viewModel(
        key = recipeId,
        factory = viewModelFactory { initializer { GetReadyViewModel(app, recipeId, experiment) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()

    SousScreen(
        title = (state as? GetReadyState.Ready)?.recipeName.orEmpty(),
        onBack = onBack,
        bottomBar = {
            (state as? GetReadyState.Ready)?.let { ready ->
                GiantButton(
                    text = if (ready.isExperiment) "Start experiment" else "Start",
                    icon = if (ready.isExperiment) SousIcons.Flask else Icons.Default.PlayArrow,
                    role = if (ready.isExperiment) ButtonRole.EXPERIMENT else ButtonRole.PRIMARY,
                    enabled = ready.canStart,
                    onClick = { vm.start(onStarted) },
                    modifier = Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).testTag(TestTags.START),
                )
            }
        },
    ) { padding ->
        when (val s = state) {
            GetReadyState.Loading -> Loading(Modifier.padding(padding))
            GetReadyState.Gone -> MessagePage("Hm.", "This recipe is no longer here.", Modifier.padding(padding), "Back", onBack)
            GetReadyState.Empty -> MessagePage(
                "Nothing to cook yet", "This recipe has no steps.", Modifier.padding(padding), "Write them down", { onEditRecipe(recipeId) },
            )
            is GetReadyState.Ready -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                ModeSwitch(s.wantsExperiment, vm::chooseMode)
                if (s.wantsExperiment) ExperimentPart(s, vm::toggleChange, onAddRun = { onAddRun(recipeId) }, onTweaks = { onTweaks(recipeId) })
                if (s.hasWaits) TimerWarning(app)
                BatchSize(s.scale, vm::chooseScale)
                if (s.gather.isNotEmpty()) {
                    Text("Get this ready", style = MaterialTheme.typography.headlineSmall)
                    s.gather.forEach { card -> GatherRow(card, card.name in s.ticked) { vm.tick(card.name) } }
                }
                Text(
                    s.outlook,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
    }
    AskForNotificationsOnce(enabled = (state as? GetReadyState.Ready)?.hasWaits == true)
}

@Composable
private fun ModeSwitch(experiment: Boolean, onChoose: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Segment("My recipe", SousIcons.Cook, !experiment, scheme.primary, scheme.onPrimary) { onChoose(false) }
            Segment("Experiment", SousIcons.Flask, experiment, scheme.tertiary, scheme.onTertiary) { onChoose(true) }
        }
    }
}

@Composable
private fun RowScope.Segment(text: String, icon: ImageVector?, selected: Boolean, color: Color, onColor: Color, onClick: () -> Unit) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) color else Color.Transparent,
        contentColor = if (selected) onColor else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.weight(1f).heightIn(min = 68.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ExperimentPart(s: GetReadyState.Ready, onToggle: (Int) -> Unit, onAddRun: () -> Unit, onTweaks: () -> Unit) {
    val plan = s.plan
    SousCard(color = MaterialTheme.colorScheme.tertiaryContainer, padding = androidx.compose.foundation.layout.PaddingValues(24.dp)) {
        when {
            plan == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(36.dp), color = MaterialTheme.colorScheme.tertiary)
                Text("Thinking about the next experiment …", style = MaterialTheme.typography.titleMedium)
            }
            plan.kind == PlanKind.BASELINE -> {
                Text("First, your recipe as it is", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "I need to know how it tastes today, so that I can tell what gets better. Cook it normally and rate it. After that the experiments begin.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                BigButton("I know how it tastes", onAddRun, role = ButtonRole.QUIET)
            }
            plan.kind == PlanKind.NOTHING_TO_TRY -> {
                Text("Nothing to try", style = MaterialTheme.typography.headlineSmall)
                Text(plan.why.ifBlank { "Every amount of this recipe is fixed." }, style = MaterialTheme.typography.bodyLarge)
                BigButton("Choose what may change", onTweaks, role = ButtonRole.QUIET)
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(SousIcons.Flask, contentDescription = null, modifier = Modifier.size(32.dp))
                    Text("Today's experiment", style = MaterialTheme.typography.headlineSmall)
                }
                s.otherVersion?.let { Text("Another way to cook it: “$it”", style = MaterialTheme.typography.titleMedium) }
                Text(plan.why, style = MaterialTheme.typography.bodyLarge)
                s.changes.forEach { change ->
                    val on = change.amount.index !in s.skipped
                    ChangeRow(change, Modifier.clickable { onToggle(change.amount.index) }.heightIn(min = 72.dp).alpha(if (on) 1f else 0.45f)) {
                        Checkbox(on, onCheckedChange = { onToggle(change.amount.index) }, modifier = Modifier.size(64.dp).scale(1.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchSize(scale: Double, onChoose: (Double) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("How much?", style = MaterialTheme.typography.headlineSmall)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0.5, 1.0, 1.5, 2.0, 3.0).forEach { s ->
                    Segment("${AmountFormatter.number(s)}×", null, s == scale, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary) { onChoose(s) }
                }
            }
        }
    }
}

/** One thing to fetch; tap when it stands on the counter. */
@Composable
private fun GatherRow(card: AmountCard, ticked: Boolean, onTick: () -> Unit) {
    Surface(onClick = onTick, color = Color.Transparent, shape = MaterialTheme.shapes.large) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmountCardView(card, Modifier.weight(1f).alpha(if (ticked) 0.4f else 1f), large = false)
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = if (ticked) "Ready" else "Not ready yet",
                tint = if (ticked) SousTheme.accents.good else MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.size(52.dp),
            )
        }
    }
}

/** Shown only when something on this phone could silence the alarm. */
@Composable
private fun TimerWarning(app: AppContainer) {
    val context = LocalContext.current
    var problems by remember { mutableStateOf(emptyList<TimerCheckItem>()) }
    LifecycleResumeEffect(Unit) {
        // The strongest alarms ring in spite of battery saving, so that hint may be put off. (It stays in the timer check.)
        problems = app.timerHealth.problems().filter { it.risk != TimerRisk.BATTERY || app.settings.memo(BATTERY_HINT_PUT_OFF) == null }
        onPauseOrDispose {}
    }
    if (problems.isEmpty()) return
    SousCard(color = SousTheme.accents.timerContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(SousIcons.Timer, contentDescription = null, modifier = Modifier.size(32.dp))
            Text("Your phone could silence the timer", style = MaterialTheme.typography.titleLarge)
        }
        problems.forEach { problem ->
            Text(problem.risk.inWords, style = MaterialTheme.typography.bodyLarge)
            problem.fix?.let { fix ->
                BigButton("Fix it", { runCatching { context.startActivity(fix.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, role = ButtonRole.TIMER)
            }
        }
        if (problems.all { it.risk == TimerRisk.BATTERY }) {
            BigButton(
                "Not now",
                onClick = {
                    app.settings.memo(BATTERY_HINT_PUT_OFF, "yes")
                    problems = emptyList()
                },
                role = ButtonRole.QUIET,
            )
        }
    }
}

private const val BATTERY_HINT_PUT_OFF = "battery_hint_put_off"

/** What is wrong, in one sentence. */
val TimerRisk.inWords: String
    get() = when (this) {
        TimerRisk.NOTIFICATIONS -> "Notifications are switched off, so the alarm can't be shown."
        TimerRisk.EXACT_ALARMS -> "The phone does not let me set exact alarms, so the timer could ring late."
        TimerRisk.FULL_SCREEN -> "The alarm can't light up a locked phone."
        TimerRisk.BATTERY -> "The phone may put me to sleep to save battery."
        TimerRisk.VOLUME -> "The alarm volume is almost zero."
        TimerRisk.DO_NOT_DISTURB -> "“Do not disturb” silences alarms too."
    }

@Composable
private fun AskForNotificationsOnce(enabled: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    var asked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // The system remembers a "no" and will not show the question again.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(enabled) {
        if (enabled && !asked) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
