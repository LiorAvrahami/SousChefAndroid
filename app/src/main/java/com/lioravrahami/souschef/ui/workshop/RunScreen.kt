package com.lioravrahami.souschef.ui.workshop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.MessagePage
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.ago
import com.lioravrahami.souschef.ui.rate.AmountsQuestion
import com.lioravrahami.souschef.ui.rate.ChangesStrip
import com.lioravrahami.souschef.ui.rate.CommentQuestion
import com.lioravrahami.souschef.ui.rate.FormPage
import com.lioravrahami.souschef.ui.rate.RunDraft
import com.lioravrahami.souschef.ui.rate.RunFormActions
import com.lioravrahami.souschef.ui.rate.SaveBar
import com.lioravrahami.souschef.ui.rate.ScoreInContext
import com.lioravrahami.souschef.ui.rate.TasteQuestion
import com.lioravrahami.souschef.ui.rate.dayInFull
import com.lioravrahami.souschef.ui.rate.isolated
import com.lioravrahami.souschef.ui.rate.pickerDay
import com.lioravrahami.souschef.ui.rate.shortDay
import com.lioravrahami.souschef.ui.theme.SousTheme

/** One run in detail, editable; or, with [trialId] null, a form for a cooking from memory. */
@Composable
fun RunScreen(app: AppContainer, recipeId: String, trialId: String?, onBack: () -> Unit) {
    val vm: RunViewModel = viewModel(
        key = "$recipeId/$trialId",
        factory = viewModelFactory { initializer { RunViewModel(app, recipeId, trialId, createSavedStateHandle()) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val back = dropUnlessResumed { onBack() }

    when (val s = state) {
        RunState.Loading -> Loading()
        RunState.Gone -> if (vm.leaving) Loading() else MessagePage("Hm.", "This run is no longer here.", button = "Back", onClick = back)
        is RunState.Ready -> vm.answers.draft?.let { draft ->
            RunPage(
                run = s,
                draft = draft,
                canSave = draft.score != null && !vm.leaving,
                answers = vm.answers,
                actions = object : RunActions {
                    override fun cookedOn(day: Long) = vm.cookedOn(day)
                    override fun counts(on: Boolean) = vm.counts(on)
                    override fun makeRecipe() = vm.makeRecipe()
                    override fun undo(noteId: String) = vm.undo(noteId)
                    override fun save() = vm.save(context, onBack)
                    override fun delete() = vm.delete(context, onBack)
                    override fun leave() = back()
                },
            )
        }
    }
}

/** What can be done with a run besides answering the questions about it. */
internal interface RunActions {
    /** [day] is midnight UTC, the way date pickers count. */
    fun cookedOn(day: Long)
    fun counts(on: Boolean)
    fun makeRecipe()
    fun undo(noteId: String)
    fun save()
    fun delete()
    fun leave()
}

@Composable
internal fun RunPage(run: RunState.Ready, draft: RunDraft, canSave: Boolean, answers: RunFormActions, actions: RunActions) {
    var askLeave by rememberSaveable { mutableStateOf(false) }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    val form = run.form
    val changed = draft != run.stored
    val leave: () -> Unit = { if (changed) askLeave = true else actions.leave() }
    BackHandler(enabled = changed) { askLeave = true }

    SousScreen(
        title = if (run.isNew) "An earlier cooking" else "Run of ${draft.cookedAt.shortDay()}",
        onBack = leave,
        bottomBar = { if (run.isNew || changed) SaveBar(canSave, actions::save) },
    ) { padding ->
        FormPage(padding) {
            ScoreInContext(draft.score, form.marks, answers::score) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        form.recipeName,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DateCard(draft.cookedAt, actions::cookedOn)
                    WhatWasSpecial(run)
                }
            }
            TasteQuestion(form.axes, draft.axes, form.readAxes, answers::taste)
            CommentQuestion(draft.comment, answers::comment)
            AmountsQuestion("Amounts and times", "Something wrong? Correct it here.", form.amounts, form.scale, answers::amount)
            if (!run.isNew) {
                RecipeChoice(run.place, actions)
                CountsCard(draft.counts, run.doubt, actions::counts)
                BigButton("Delete this run", { askDelete = true }, role = ButtonRole.QUIET)
            }
        }
    }

    if (askLeave) {
        ConfirmDialog(
            title = "Leave without saving?",
            text = "What you have entered would be lost.",
            confirm = "Leave",
            dismiss = "Stay",
            danger = true,
            onConfirm = {
                askLeave = false
                actions.leave()
            },
            onDismiss = { askLeave = false },
        )
    }
    if (askDelete) {
        ConfirmDialog(
            title = "Delete this run?",
            text = "Its score and your comment would be gone for good. To keep it without counting it, switch off “This run counts”.",
            confirm = "Delete",
            dismiss = "Keep it",
            danger = true,
            onConfirm = {
                askDelete = false
                actions.delete()
            },
            onDismiss = { askDelete = false },
        )
    }
}

/** The amounts that are not those of the recipe today and, for an experiment, the idea behind it. */
@Composable
private fun WhatWasSpecial(run: RunState.Ready) {
    val form = run.form
    if (run.isNew || !form.isExperiment && form.changes.isEmpty()) return
    ChangesStrip(if (form.changes.isEmpty()) "Experiment" else "What was different", form.changes, form.isExperiment, run.why)
}

@Composable
private fun DateCard(cookedAt: Long, onPick: (day: Long) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    SousCard(onClick = { picking = true }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Default.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                Text("Cooked ${ago(cookedAt)}", style = MaterialTheme.typography.titleMedium)
                Text(cookedAt.dayInFull(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (picking) {
        DayPicker(
            selected = cookedAt.pickerDay(),
            onPick = {
                picking = false
                onPick(it)
            },
            onDismiss = { picking = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(selected: Long, onPick: (day: Long) -> Unit, onDismiss: () -> Unit) {
    val today = System.currentTimeMillis().pickerDay()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = selected,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { DialogButton("That day") { state.selectedDateMillis?.let(onPick) } },
        dismissButton = { DialogButton("Cancel", onDismiss) },
    ) {
        DatePicker(state, title = null, headline = null, showModeToggle = false)
    }
}

@Composable
private fun DialogButton(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 60.dp)) { Text(text, style = MaterialTheme.typography.titleMedium) }
}

/** "That was the one!": the amounts of this run become the recipe. */
@Composable
private fun RecipeChoice(place: RunPlace, actions: RunActions) {
    when (place) {
        RunPlace.Outdated -> Unit
        is RunPlace.IsRecipe -> SousCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Check, contentDescription = null, tint = SousTheme.accents.good, modifier = Modifier.size(36.dp))
                Text("This is your recipe today.", style = MaterialTheme.typography.titleLarge)
            }
            place.noteId?.let { BigButton("Undo", { actions.undo(it) }, Modifier.padding(top = 8.dp), role = ButtonRole.QUIET) }
        }
        is RunPlace.CouldBeRecipe -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Make this my recipe", actions::makeRecipe)
            Text(
                if (place.otherVersion == null) "Your recipe gets the amounts and times of this run."
                else "“${place.otherVersion.isolated()}” becomes your recipe, with the amounts and times of this run.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** For cookings that say nothing about the recipe: the phone rang, the oven was broken. */
@Composable
private fun CountsCard(counts: Boolean, doubt: String, onChange: (Boolean) -> Unit) {
    SousCard(Modifier.clip(MaterialTheme.shapes.large).toggleable(counts, role = Role.Switch, onValueChange = onChange)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("This run counts", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (counts) "Experiments learn from it." else "Experiments ignore it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (doubt.isNotBlank()) Text("Sous Chef: ${doubt.isolated()}", style = MaterialTheme.typography.bodyMedium)
            }
            Switch(counts, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp).scale(1.4f))
        }
    }
}
