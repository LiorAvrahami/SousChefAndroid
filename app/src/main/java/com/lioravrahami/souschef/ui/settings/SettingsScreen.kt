package com.lioravrahami.souschef.ui.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.BuildConfig
import com.lioravrahami.souschef.brain.LineState
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.data.backup.BackupState
import com.lioravrahami.souschef.data.backup.BackupTask
import com.lioravrahami.souschef.data.backup.Backups
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.ago
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import kotlin.math.abs

internal data class SettingsState(
    val choices: Choices = Choices(),
    val line: LineState = LineState(),
    /** The step the cook has reached in the guide to Claude, when it is not finished. */
    val guideStep: Int? = null,
    /** How many things could get in the way of an alarm; null while looking. */
    val timerRisks: Int? = null,
    /** Recipes in the trash; null while looking. */
    val trashed: Int? = null,
    val backup: BackupState = BackupState.Idle,
    val lastSaved: Long? = null,
)

internal class SettingsViewModel(private val app: AppContainer) : ViewModel() {
    // Starts anew whenever the page is shown again, so that it knows what has been fixed or finished elsewhere.
    val state: StateFlow<SettingsState> = combine(
        app.settings.choices,
        app.brainLine.state,
        app.repository.trash,
        app.backups.state,
        flow { emit(app.timerHealth.problems().size) },
    ) { choices, line, trash, backup, risks -> describe(choices, line, trash.size, backup, risks) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(),
            describe(app.settings.now, app.brainLine.state.value, null, app.backups.state.value, null),
        )

    private fun describe(choices: Choices, line: LineState, trashed: Int?, backup: BackupState, risks: Int?) = SettingsState(
        choices = choices,
        line = line,
        guideStep = app.settings.guidePage?.step,
        timerRisks = risks,
        trashed = trashed,
        backup = backup,
        lastSaved = app.backups.lastSaved,
    )
}

/** Everything the cook can do on the main page of the settings. */
internal interface SettingsActions {
    fun change(choice: (Choices) -> Choices)
    fun openBrain()
    fun openTimerCheck()
    fun openTrash()
    fun saveBackup()
    fun shareBackup()
    fun restoreBackup()
    fun dismissBackup()
}

@Composable
fun SettingsScreen(app: AppContainer, onBack: () -> Unit, onClaude: () -> Unit, onTimerCheck: () -> Unit, onTrash: () -> Unit) {
    val vm: SettingsViewModel = viewModel(factory = viewModelFactory { initializer { SettingsViewModel(app) } })
    val state by vm.state.collectAsStateWithLifecycle()
    val backups = app.backups
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backups.MIME_TYPE)) { it?.let(backups::saveTo) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(backups::restoreFrom) }
    val toBrain = dropUnlessResumed(block = onClaude)
    val toTimerCheck = dropUnlessResumed(block = onTimerCheck)
    val toTrash = dropUnlessResumed(block = onTrash)

    SettingsPage(
        state = state,
        onBack = onBack,
        actions = object : SettingsActions {
            override fun change(choice: (Choices) -> Choices) = app.settings.change(choice)
            override fun openBrain() = toBrain()
            override fun openTimerCheck() = toTimerCheck()
            override fun openTrash() = toTrash()
            override fun saveBackup() = save.launchOr(Backups.fileName()) { backups.noFileChooser(BackupTask.SAVE) }
            override fun shareBackup() = backups.share()

            // Files that came through a messenger often have lost their type, so every file may be chosen.
            override fun restoreBackup() = restore.launchOr(arrayOf("*/*")) { backups.noFileChooser(BackupTask.RESTORE) }
            override fun dismissBackup() = backups.dismiss()
        },
    )
}

private fun <I> ManagedActivityResultLauncher<I, *>.launchOr(input: I, otherwise: () -> Unit) = try {
    launch(input)
} catch (e: ActivityNotFoundException) {
    otherwise()
}

@Composable
internal fun SettingsPage(state: SettingsState, onBack: () -> Unit, actions: SettingsActions, today: LocalDate = LocalDate.now()) {
    SousScreen("Settings", onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BrainCard(state, actions::openBrain)
            TimerCard(state.timerRisks, actions::openTimerCheck)
            SectionTitle("How daring are experiments?")
            BoldnessCard(state.choices.boldness) { choice -> actions.change { it.copy(boldness = choice) } }
            SectionTitle("In my kitchen")
            CupCard(state.choices.cupMl) { choice -> actions.change { it.copy(cupMl = choice) } }
            WhileCookingCard(state.choices, actions::change)
            AlarmCard(state.choices.alarmMinutes) { choice -> actions.change { it.copy(alarmMinutes = choice) } }
            SectionTitle("Backup")
            BackupCard(state.backup, state.lastSaved, today, actions)
            LinkCard(Icons.Default.Delete, "Trash", trashInWords(state.trashed), actions::openTrash)
            Text(
                "Sous Chef ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
        }
    }
    state.backup.message?.let { (title, text) -> MessageDialog(title, text, actions::dismissBackup) }
}

private fun trashInWords(count: Int?): String = when (count) {
    null -> "…"
    0 -> "Empty"
    else -> counted(count, "recipe")
}

/** Invites the cook to connect Claude; once that is settled, just a row like the others. */
@Composable
private fun BrainCard(state: SettingsState, onOpen: () -> Unit) {
    val choices = state.choices
    val problem = state.line.problem
    when {
        choices.brain == BrainKind.CLAUDE && choices.claude == null ->
            if (state.guideStep == null) {
                BrainNote(
                    "Connect your Claude", "Claude reads your comments and works out what to try next. It runs on the plan you already have.",
                    "Connect", onOpen,
                )
            } else {
                BrainNote("Nearly connected", "You got to step ${state.guideStep} of ${GuidePage.STEPS} with your Claude.", "Go on", onOpen)
            }
        choices.brainConnected && problem != null -> BrainNote("Sous Chef needs you", problem.message, "Put it right", onOpen)
        choices.brainConnected && state.line.lastAnswer != null ->
            LinkCard(SousIcons.Sparkle, "Sous Chef's brain", brainInWords(choices, true), onOpen) { AllFine() }
        else -> LinkCard(SousIcons.Sparkle, "Sous Chef's brain", brainInWords(choices, false), onOpen)
    }
}

private fun brainInWords(choices: Choices, hasAnswered: Boolean): String = when (choices.brain) {
    BrainKind.CLAUDE -> if (hasAnswered) "Claude is connected" else "Claude is set up. Say hello to try it."
    BrainKind.OPENROUTER -> if (choices.brainConnected) "OpenRouter is connected" else "OpenRouter: your key is missing"
    BrainKind.OFF -> "Switched off"
}

/** Asks the cook to do something about it. */
@Composable
private fun BrainNote(title: String, text: String, button: String, onOpen: () -> Unit) {
    SousCard(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(SousIcons.Sparkle, contentDescription = null, modifier = Modifier.size(36.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall)
        }
        Text(text, style = MaterialTheme.typography.bodyLarge)
        BigButton(button, onOpen, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun TimerCard(risks: Int?, onOpen: () -> Unit) {
    when (risks) {
        null -> LinkCard(SousIcons.Timer, "Timer check", "Looking …", onOpen)
        0 -> LinkCard(SousIcons.Timer, "Timer check", "All set", onOpen) { AllFine() }
        else -> LinkCard(
            SousIcons.Timer, "Timer check", "${counted(risks, "thing")} could get in the way", onOpen, color = SousTheme.accents.timerContainer,
        ) { Icon(Icons.Default.Warning, contentDescription = null, tint = SousTheme.accents.timer, modifier = Modifier.size(36.dp)) }
    }
}

@Composable
private fun AllFine() = Icon(Icons.Default.CheckCircle, contentDescription = "All fine", tint = SousTheme.accents.good, modifier = Modifier.size(36.dp))

@Composable
private fun BoldnessCard(chosen: Boldness, onChoose: (Boldness) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ChoiceCard {
        Boldness.entries.forEach { boldness ->
            val (title, detail) = when (boldness) {
                Boldness.CAREFUL -> "Careful" to "Small steps. Dinner is always close to what you know."
                Boldness.BALANCED -> "Balanced" to "A bigger step now and then, when there is much to learn."
                Boldness.BOLD -> "Bold" to "Bigger steps, and more changes at once. Now and then a meal goes wrong."
            }
            OptionRow(title, detail, boldness == chosen, { onChoose(boldness) }, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        }
    }
}

/** A card whose rows reach nearly to its edge. */
@Composable
internal fun ChoiceCard(content: @Composable () -> Unit) {
    SousCard(padding = PaddingValues(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

private enum class CupSize(val ml: Double, val label: String, val where: String) {
    ISRAEL(240.0, "240", "Israel"),
    US(236.6, "236.6", "US"),
    METRIC(250.0, "250", "metric"),
}

@Composable
private fun CupCard(cupMl: Double, onChoose: (Double) -> Unit) {
    SousCard {
        Text("My cup holds (ml)", style = MaterialTheme.typography.titleLarge)
        // Stored as a float, so 236.6 comes back as 236.60000610.
        Segments(CupSize.entries, { abs(it.ml - cupMl) < 0.05 }, { it.label }, { it.where }, { onChoose(it.ml) })
        Text(
            "Not sure? Weigh it with water in it: 1\u00A0g is 1\u00A0ml.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WhileCookingCard(choices: Choices, onChange: ((Choices) -> Choices) -> Unit) {
    SousCard {
        SwitchRow("Screen stays on", "While you cook", choices.keepScreenOn) { on -> onChange { it.copy(keepScreenOn = on) } }
        SwitchRow("Read steps aloud", "Page by page, as you go", choices.readAloud) { on -> onChange { it.copy(readAloud = on) } }
    }
}

@Composable
private fun AlarmCard(minutes: Int, onChoose: (Int) -> Unit) {
    SousCard {
        Text("An alarm rings for", style = MaterialTheme.typography.titleLarge)
        Segments(listOf(5, 10, 20, 30), { it == minutes }, { "$it" }, { "min" }, onChoose)
        Text(
            "Unless you stop it earlier, of course.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BackupCard(state: BackupState, lastSaved: Long?, today: LocalDate, actions: SettingsActions) {
    val busy = state as? BackupState.Busy
    SousCard {
        Text("All recipes, runs and notes in one file. Good for a new phone.", style = MaterialTheme.typography.bodyLarge)
        Text(
            when (busy?.task) {
                null -> if (lastSaved == null) "Never saved to a file so far." else "Last saved ${ago(lastSaved, today)}."
                BackupTask.RESTORE -> "Reading the file …"
                else -> "Packing everything …"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Save to a file", actions::saveBackup, enabled = busy == null)
            BigButton("Share", actions::shareBackup, role = ButtonRole.QUIET, icon = Icons.Default.Share, enabled = busy == null)
            BigButton("Restore", actions::restoreBackup, role = ButtonRole.QUIET, icon = SousIcons.History, enabled = busy == null)
        }
        Text(
            "Restoring only adds what is missing. It never deletes or changes anything.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
