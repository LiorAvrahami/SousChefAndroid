package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.rate.unbroken

/** Everything the cook can do on the tab "Tweaks". */
internal interface TweaksActions {
    fun keepWishes(text: String)
    fun thinkAgain()
    fun allowTweaks(tweak: Tweak, on: Boolean)
    fun limitTweaks(tweak: Tweak, low: Double, high: Double)

    /** As far as experiments go when nobody has said anything. */
    fun usualLimits(tweak: Tweak)
    fun leaveToChef(tweak: Tweak)

    /** One more question after every meal, with its two ends. */
    fun ask(low: String, high: String)
    fun stopAsking(question: TasteQuestion)
}

/** What experiments may change, how far, and what every amount does to the score. */
@Composable
internal fun TweaksTab(state: TweaksState, formatter: AmountFormatter, actions: TweaksActions, list: LazyListState = rememberLazyListState()) {
    // A card must not jump away under the finger when it is switched: the order is made anew only when the tab is opened again.
    val order = rememberSaveable { state.tweaks.map { it.amount.knobId } }
    var limiting by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = TabPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(key = "wishes") { Wishes(state, actions) }
        item(key = "headline") { Headline(state) }
        items(
            state.tweaks.sortedBy { tweak -> order.indexOf(tweak.amount.knobId).takeIf { it >= 0 } ?: Int.MAX_VALUE },
            key = { it.amount.knobId },
        ) { tweak ->
            TweakCard(tweak, state.chefConnected, actions, onLimit = { limiting = tweak.amount.knobId })
        }
        if (state.questions.isNotEmpty()) item(key = "questions") { TasteQuestions(state.questions, actions::ask, actions::stopAsking) }
    }

    state.tweaks.firstOrNull { it.amount.knobId == limiting }?.let { tweak ->
        RangeSheet(
            tweak = tweak,
            formatter = formatter,
            onSave = { low, high ->
                actions.limitTweaks(tweak, low, high)
                limiting = null
            },
            onUsual = {
                actions.usualLimits(tweak)
                limiting = null
            },
            onDismiss = { limiting = null },
        )
    }
}

@Composable
private fun Wishes(state: TweaksState, actions: TweaksActions) {
    var unread by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.chefThinking) { if (state.chefThinking) unread = false }
    Column {
        KeptTextField(
            label = "Wishes for Sous Chef",
            text = state.wishes,
            placeholder = "e.g. less sweet, never change the yeast",
            onKeep = {
                actions.keepWishes(it)
                unread = true
            },
            fieldModifier = Modifier.testTag(TestTags.WISHES),
        )
        when {
            !state.chefConnected -> Hint("Sous Chef can read them once Claude is connected.")
            state.chefThinking -> Hint("Sous Chef is thinking …")
            unread -> Row(verticalAlignment = Alignment.CenterVertically) {
                Hint("Kept for the next time Sous Chef thinks.", Modifier.weight(1f))
                QuietLink("Think now", actions::thinkAgain)
            }
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier.padding(start = 4.dp, top = 8.dp),
)

@Composable
private fun Headline(state: TweaksState) {
    val style = MaterialTheme.typography.bodyMedium.balanced()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("What experiments may change")
        if (state.tweaks.isEmpty()) {
            Text("Nothing yet: the steps have no amounts. Write them down, like “Add 2 cups of flour”.", style = style, color = quiet)
        } else {
            Text("Switch off what must always stay the same.", style = style, color = quiet)
            Text(state.outlook, style = style, color = quiet)
        }
        if (state.tweaks.any { it.picture is Picture.Curve }) CurveLegend(Modifier.padding(top = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TweakCard(tweak: Tweak, chefConnected: Boolean, actions: TweaksActions, onLimit: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // The switch answers at once, the database follows.
    var on by remember(tweak.tuning) { mutableStateOf(tweak.tuning) }
    SousCard(color = if (on) scheme.surfaceContainerLow else scheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tweak.name, style = MaterialTheme.typography.titleLarge.balanced())
                tweak.where?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tweak.view.primary.unbroken(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    tweak.view.secondary?.let { Text(it.unbroken(), style = MaterialTheme.typography.titleMedium, color = scheme.primary) }
                }
            }
            TweakSwitch(on, tweak.name) {
                on = it
                actions.allowTweaks(tweak, it)
            }
        }
        Text(tweak.story, style = MaterialTheme.typography.bodyLarge)
        if (on) {
            when (tweak.picture) {
                Picture.None -> Unit
                Picture.Pending -> Box(Modifier.fillMaxWidth().height(CurveHeight).background(scheme.surfaceContainer, MaterialTheme.shapes.medium))
                is Picture.Curve -> KnobCurve(tweak.picture)
            }
            RangeButton(tweak.range, onLimit)
        }
        WhoDecided(tweak, chefConnected) { actions.leaveToChef(tweak) }
    }
}

@Composable
private fun TweakSwitch(on: Boolean, name: String, onChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .testTag(TestTags.TWEAK_SWITCH)
            .clip(MaterialTheme.shapes.medium)
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = "Tweak: $name" }
            .heightIn(min = 88.dp)
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Switch(
            checked = on,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = scheme.tertiary, checkedThumbColor = scheme.onTertiary),
            modifier = Modifier.scale(1.3f),
        )
        Text("Tweak this", style = MaterialTheme.typography.labelSmall)
    }
}

/** The ends of the range, written where the picture above ends; tap to move them. */
@Composable
private fun RangeButton(range: TweakRange, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(range.lowText, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Default.Edit, contentDescription = "Change how far experiments may go", Modifier.size(22.dp))
            Text("Range", style = MaterialTheme.typography.labelMedium)
            Text(range.highText, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
        }
    }
}

/** Why it is so, and who said it. */
@Composable
private fun WhoDecided(tweak: Tweak, chefConnected: Boolean, onLeaveToChef: () -> Unit) {
    when (tweak.decidedBy) {
        DecidedBy.APP -> if (tweak.reason.isNotEmpty()) Decision(Icons.Default.Info, tweak.reason)
        DecidedBy.CHEF -> if (tweak.reason.isNotEmpty()) Decision(SousIcons.Sparkle, tweak.reason)
        DecidedBy.COOK -> Column {
            Decision(Icons.Default.Person, "You decided this.")
            if (chefConnected) QuietLink("Let Sous Chef decide", onLeaveToChef, Modifier.offset(x = 20.dp))
        }
    }
}

@Composable
private fun Decision(icon: ImageVector, text: String) {
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
