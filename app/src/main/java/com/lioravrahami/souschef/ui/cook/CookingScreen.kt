package com.lioravrahami.souschef.ui.cook

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.BigIconButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.isOnItsSide
import com.lioravrahami.souschef.ui.components.rememberTimerFace
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlinx.coroutines.launch

/** The cooking session: one big page per thing to do. */
@Composable
fun CookingScreen(
    app: AppContainer,
    trialId: String,
    onRate: (trialId: String) -> Unit,
    onOpenSession: (trialId: String) -> Unit,
    onLeave: () -> Unit,
) {
    val vm: CookingViewModel = viewModel(key = trialId, factory = viewModelFactory { initializer { CookingViewModel(app, trialId) } })
    val state by vm.state.collectAsStateWithLifecycle()
    val timers by app.timers.timers.collectAsStateWithLifecycle()
    val choices by app.settings.choices.collectAsStateWithLifecycle()
    val context = LocalContext.current

    when (val s = state) {
        // The database may take a moment; an alarm must not wait for it.
        CookingState.Loading -> CookingSurface {
            TimerStrip(timers.filter { it.state == TimerState.RINGING }, trialId, app.timers.clock, onOpen = {}, onStop = { vm.stopTimer(it.id) })
            Loading()
        }
        CookingState.Over -> OverPage(
            trialId = trialId,
            timers = timers,
            clock = app.timers.clock,
            onExtend = { timer, seconds -> vm.extend(timer.id, seconds) },
            onStop = { vm.stopTimer(it.id) },
            onOpen = { onOpenSession(it.trialId) },
            onLeave = onLeave,
        )
        is CookingState.Ready -> CookingSession(
            session = s,
            trialId = trialId,
            timers = timers,
            clock = app.timers.clock,
            readAloud = choices.readAloud,
            keepScreenOn = choices.keepScreenOn,
            actions = object : CookingActions {
                override fun turnedTo(page: Int) = vm.turnTo(page)
                override fun startWait(page: CookPage.Wait, next: String, more: Int?) = vm.startWait(page, next, more)
                override fun endWait(page: CookPage.Wait) = vm.endWait(page)
                override fun extend(timer: KitchenTimer, seconds: Int) = vm.extend(timer.id, seconds)
                override fun stop(timer: KitchenTimer) = vm.stopTimer(timer.id)
                override fun open(timer: KitchenTimer) = onOpenSession(timer.trialId)
                override fun toggleReadAloud() = vm.toggleReadAloud()
                override fun rateNow() = vm.finish(context, remind = false) { onRate(trialId) }
                override fun rateLater() = vm.finish(context, remind = true, then = onLeave)
                override fun leave() = onLeave()
                override fun throwAway() = vm.throwAway(onLeave)
            },
        )
    }
}

/** Everything a cook can do on the cooking pages. */
internal interface CookingActions {
    fun turnedTo(page: Int)

    /** [more]: the wait was over, but the food is not done, so it gets these seconds in addition. */
    fun startWait(page: CookPage.Wait, next: String, more: Int? = null)

    /** Stops the page's timer, finished or not. */
    fun endWait(page: CookPage.Wait)
    fun extend(timer: KitchenTimer, seconds: Int)

    /** Stops a timer whose page is not on the screen. */
    fun stop(timer: KitchenTimer)

    /** Goes to the other recipe a timer belongs to. */
    fun open(timer: KitchenTimer)
    fun toggleReadAloud()
    fun rateNow()
    fun rateLater()
    fun leave()
    fun throwAway()
}

@Composable
internal fun CookingSession(
    session: CookingState.Ready,
    trialId: String,
    timers: List<KitchenTimer>,
    clock: TimerClock,
    readAloud: Boolean,
    keepScreenOn: Boolean,
    actions: CookingActions,
) {
    val pages = session.pages
    val pager = rememberPagerState(initialPage = session.currentPage) { pages.size + 1 }
    val scope = rememberCoroutineScope()
    var overview by rememberSaveable { mutableStateOf(false) }
    /** The id of a timer the cook has tapped although it has no page: it was started before an update of the app. */
    var homeless by rememberSaveable { mutableStateOf<String?>(null) }
    fun goTo(page: Int) {
        scope.launch { pager.animateScrollToPage(page.coerceIn(0, pages.size)) }
    }
    fun open(timer: KitchenTimer) {
        val page = pages.indexOfFirst { timer.isFor(trialId, it) }
        when {
            page >= 0 -> goTo(page)
            timer.trialId == trialId -> homeless = timer.id
            timer.trialId.isNotEmpty() -> actions.open(timer)
        }
    }

    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { actions.turnedTo(it) } }
    BackHandler { if (pager.currentPage > 0) goTo(pager.currentPage - 1) else actions.leave() }

    val shown = pages.getOrNull(pager.currentPage)
    val ownTimer = timers.firstOrNull { it.trialId == trialId && it.pageKey == shown?.key }
    val ownFace = ownTimer?.let { rememberTimerFace(it, clock) }
    val timeIsUp = ownFace?.done == true

    // During a long wait the phone may sleep: the alarm wakes it, and the battery lives to see dessert.
    val longWait = ownFace != null && ownFace.left > LONG_WAIT_SECONDS
    KeepScreenOn(keepScreenOn && !longWait)
    if (readAloud) ReadPagesAloud(pages.getOrNull(pager.settledPage))

    CookingSurface(timeIsUp, Modifier.pullDown { overview = true }) {
        val others = timers.filter { it.id != ownTimer?.id }
        // Below each other, or side by side where height is precious.
        SideBySide(isOnItsSide() && others.isNotEmpty(), first = {
            TopStrip(
                session, pager.currentPage, readAloud,
                onOverview = { overview = true },
                onReadAloud = actions::toggleReadAloud,
            )
        }) {
            TimerStrip(
                timers = others,
                trialId = trialId,
                clock = clock,
                onOpen = ::open,
                onStop = actions::stop,
            )
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
            val next = { goTo(index + 1) }
            val back = if (index > 0) ({ goTo(index - 1) }) else null
            when (val page = pages.getOrNull(index)) {
                null -> EnjoyPage(
                    running = timers.firstOrNull { it.trialId == trialId && it.state == TimerState.RUNNING },
                    clock = clock,
                    onBackToTimer = { timers.firstOrNull { it.trialId == trialId && it.state == TimerState.RUNNING }?.let(::open) },
                    onRateNow = actions::rateNow,
                    onRateLater = actions::rateLater,
                )
                is CookPage.Do -> {
                    val wait = pages.getOrNull(index + 1) as? CookPage.Wait
                    val waitIsOpen = wait != null && wait.key !in session.waited && timers.none { it.isFor(trialId, wait) }
                    DoPage(
                        page = page,
                        then = pages.inFewWords(index + 1).takeIf { wait == null },
                        startSeconds = wait?.seconds?.takeIf { waitIsOpen },
                        isLast = index == pages.lastIndex,
                        onBack = back,
                        onNext = {
                            if (waitIsOpen && wait != null) actions.startWait(wait, pages.inFewWords(index + 2))
                            next()
                        },
                    )
                }
                is CookPage.Wait -> WaitPage(
                    page = page,
                    timer = timers.firstOrNull { it.isFor(trialId, page) },
                    clock = clock,
                    isOver = page.key in session.waited,
                    more = TimerLogic.someMore(page.seconds, session.timed[page.key]),
                    then = pages.inFewWords(index + 1),
                    onStart = { more -> actions.startWait(page, pages.inFewWords(index + 1), more) },
                    onExtend = actions::extend,
                    onEnd = {
                        actions.endWait(page)
                        next()
                    },
                    onBack = back,
                    onNext = next,
                )
            }
        }
    }

    timers.firstOrNull { it.id == homeless && it.state == TimerState.RUNNING }?.let { timer ->
        AskStop(rememberTimerFace(timer, clock), onStop = { homeless = null; actions.stop(timer) }, onDismiss = { homeless = null })
    }
    if (overview) {
        Overview(
            session = session,
            current = pager.currentPage,
            onDismiss = { overview = false },
            onJump = { overview = false; goTo(it) },
            actions = actions,
        )
    }
}

/** The page of a dish, in the colour of the alarm when [timeIsUp]. */
@Composable
internal fun CookingSurface(timeIsUp: Boolean = false, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val background by animateColorAsState(
        if (timeIsUp) SousTheme.accents.alarm else MaterialTheme.colorScheme.background, tween(300), label = "page colour",
    )
    val onBackground = if (timeIsUp) SousTheme.accents.onAlarm else MaterialTheme.colorScheme.onBackground
    Surface(Modifier.fillMaxSize(), color = background, contentColor = onBackground) {
        Column(modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), content = content)
    }
}

private fun KitchenTimer.isFor(trialId: String, page: CookPage) = this.trialId == trialId && pageKey == page.key

/** While waiting longer than this the screen may turn off. */
private const val LONG_WAIT_SECONDS = 20 * 60

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun ReadPagesAloud(page: CookPage?) {
    val context = LocalContext.current
    val voice = remember { ReadAloud(context) }
    DisposableEffect(voice) { onDispose { voice.close() } }
    LaunchedEffect(page) { if (page != null) voice.say(Spoken.page(page)) else voice.hush() }
}

/** Sliding a finger down anywhere (where nothing scrolls) calls [action]. */
private fun Modifier.pullDown(action: () -> Unit) = pointerInput(Unit) {
    var pulled = 0f
    detectVerticalDragGestures(onDragStart = { pulled = 0f }) { _, amount ->
        val before = pulled
        pulled += amount
        if (before < PULL.toPx() && pulled >= PULL.toPx()) action()
    }
}

private val PULL = 90.dp

@Composable
private fun SideBySide(yes: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (yes) {
        Row {
            Box(Modifier.weight(1f)) { first() }
            Box(Modifier.weight(1f)) { second() }
        }
    } else {
        first()
        second()
    }
}

/** How far we are, the recipe's name, all steps, read aloud. */
@Composable
private fun TopStrip(session: CookingState.Ready, current: Int, readAloud: Boolean, onOverview: () -> Unit, onReadAloud: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp).height(10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            session.pages.forEachIndexed { i, page ->
                val color = if (page is CookPage.Wait) SousTheme.accents.timer else scheme.primary
                Box(
                    Modifier.weight(if (page is CookPage.Wait) 1.6f else 1f).fillMaxHeight().clip(CircleShape)
                        .background(if (i <= current) color else color.copy(alpha = 0.22f)),
                )
            }
        }
        Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            BigIconButton(Icons.AutoMirrored.Filled.List, "All steps", onOverview, Modifier.testTag(TestTags.COOK_OVERVIEW))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (session.isExperiment) {
                    Icon(SousIcons.Flask, "Experiment", Modifier.padding(end = 8.dp).size(26.dp), tint = scheme.tertiary)
                }
                Text(session.recipeName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BigIconButton(
                if (readAloud) SousIcons.SpeakerOn else SousIcons.SpeakerOff,
                if (readAloud) "Stop reading aloud" else "Read the steps aloud",
                onReadAloud,
            )
        }
    }
}

/** Timers that belong to other pages or other recipes. One that is done takes the full width and can be stopped right here. */
@Composable
internal fun TimerStrip(
    timers: List<KitchenTimer>,
    trialId: String,
    clock: TimerClock,
    onOpen: (KitchenTimer) -> Unit,
    onStop: (KitchenTimer) -> Unit,
) {
    if (timers.isEmpty()) return
    val accents = SousTheme.accents
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        timers.forEach { timer ->
            val face = rememberTimerFace(timer, clock)
            val name = if (timer.trialId == trialId) timer.label else "${timer.title}: ${timer.label}"
            Surface(
                onClick = { onOpen(timer) },
                shape = MaterialTheme.shapes.large,
                color = if (face.done) accents.alarm else accents.timerContainer,
                contentColor = if (face.done) accents.onAlarm else accents.onTimerContainer,
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = if (face.done) 88.dp else 60.dp).padding(start = 20.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!face.done) Icon(SousIcons.Timer, contentDescription = null, modifier = Modifier.size(30.dp))
                    Text(
                        if (face.done) "$name is done!" else name,
                        style = if (face.done) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (face.done) {
                        Button(
                            onClick = { onStop(timer) },
                            colors = ButtonDefaults.buttonColors(containerColor = accents.onAlarm, contentColor = accents.alarm),
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            modifier = Modifier.heightIn(min = 68.dp),
                        ) { Text("STOP", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    } else {
                        Text(AmountFormatter.clock(face.left), style = MaterialTheme.typography.titleLarge.tabular(), modifier = Modifier.padding(end = 8.dp))
                    }
                }
            }
        }
    }
}

/** All steps at a glance, and the ways out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Overview(session: CookingState.Ready, current: Int, onDismiss: () -> Unit, onJump: (Int) -> Unit, actions: CookingActions) {
    var throwAway by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        OverviewContent(session, current, onJump, onLeave = actions::leave, onFinish = actions::rateNow, onThrowAway = { throwAway = true })
    }
    if (throwAway) {
        ConfirmDialog(
            title = "Throw away this cooking?",
            text = "All its timers stop, and it won't count as an experiment.",
            confirm = "Throw away",
            dismiss = "Keep cooking",
            danger = true,
            onConfirm = actions::throwAway,
            onDismiss = { throwAway = false },
        )
    }
}

@Composable
internal fun OverviewContent(
    session: CookingState.Ready,
    current: Int,
    onJump: (Int) -> Unit,
    onLeave: () -> Unit,
    onFinish: () -> Unit,
    onThrowAway: () -> Unit,
) {
    Column {
        StepList(session, current, onJump, Modifier.weight(1f, fill = false))
        WaysOut(onLeave, onFinish, onThrowAway)
    }
}

@Composable
private fun StepList(session: CookingState.Ready, current: Int, onJump: (Int) -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(session.pages, key = { _, page -> page.key }) { i, page ->
            val now = i == current
            Surface(
                onClick = { onJump(i) },
                shape = MaterialTheme.shapes.large,
                color = if (now) scheme.primaryContainer else Color.Transparent,
                contentColor = if (now) scheme.onPrimaryContainer else scheme.onSurface,
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        when {
                            i < current -> Icon(Icons.Default.Check, "Done", Modifier.size(32.dp), tint = SousTheme.accents.good)
                            page is CookPage.Wait -> Icon(SousIcons.Timer, null, Modifier.size(32.dp), tint = SousTheme.accents.timer)
                            else -> Text("${i + 1}", style = MaterialTheme.typography.titleLarge, color = scheme.primary)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(session.pages.inFewWords(i), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (page is CookPage.Do && page.cards.isNotEmpty()) {
                            Text(
                                page.cards.joinToString("\n") { "${it.name}: ${it.view.oneLine}" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Always in sight, however long the recipe is. */
@Composable
private fun WaysOut(onLeave: () -> Unit, onFinish: () -> Unit, onThrowAway: () -> Unit) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Leave, I'll come back", onLeave, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
            BigButton("Finish and rate", onFinish, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
        }
        Text(
            "Timers keep running either way.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        TextButton(onThrowAway, Modifier.heightIn(min = 56.dp)) {
            Text("Throw away this cooking", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}
