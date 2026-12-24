package com.lioravrahami.souschef.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.Jump
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.cook.CookingScreen
import com.lioravrahami.souschef.ui.cook.GetReadyScreen
import com.lioravrahami.souschef.ui.editor.EditorScreen
import com.lioravrahami.souschef.ui.home.CookTab
import com.lioravrahami.souschef.ui.home.WorkshopTab
import com.lioravrahami.souschef.ui.rate.RateScreen
import com.lioravrahami.souschef.ui.settings.ClaudeScreen
import com.lioravrahami.souschef.ui.settings.SettingsScreen
import com.lioravrahami.souschef.ui.settings.TimerCheckScreen
import com.lioravrahami.souschef.ui.settings.TrashScreen
import com.lioravrahami.souschef.ui.workshop.RecipeScreen
import com.lioravrahami.souschef.ui.workshop.RunScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private object Routes {
    const val COOK = "cook"
    const val WORKSHOP = "workshop"
    const val READY = "ready/{recipeId}?experiment={experiment}"
    const val SESSION = "session/{trialId}"
    const val RATE = "rate/{trialId}"
    const val RECIPE = "recipe/{recipeId}?tweaks={tweaks}"
    const val RUN = "run/{recipeId}?trialId={trialId}"
    const val EDITOR = "editor?recipeId={recipeId}&versionId={versionId}"
    const val SETTINGS = "settings"
    const val CLAUDE = "settings/claude"
    const val TIMERS = "settings/timers"
    const val TRASH = "settings/trash"

    fun ready(recipeId: String, experiment: Boolean) = "ready/$recipeId?experiment=$experiment"
    fun session(trialId: String) = "session/$trialId"
    fun rate(trialId: String) = "rate/$trialId"
    fun recipe(recipeId: String, tweaks: Boolean = false) = "recipe/$recipeId?tweaks=$tweaks"
    fun run(recipeId: String, trialId: String? = null) = "run/$recipeId?trialId=${trialId.orEmpty()}"
    fun editor(recipeId: String? = null, versionId: String? = null) =
        "editor?recipeId=${recipeId.orEmpty()}&versionId=${versionId.orEmpty()}"
}

/**
 * The two modes of the app: *Cook* (tap a recipe, get walked through it) and *Workshop* (write recipes, look at experiments,
 * decide what is tweaked), and everything reachable from them.
 */
@Composable
fun SousChefNav(app: AppContainer, jump: Jump?, onJumped: () -> Unit, nav: NavHostController = rememberNavController()) {
    fun go(route: String) = nav.navigate(route) { launchSingleTop = true }

    /** One page back, however often it is tapped: a page takes only itself away, also while it is still fading out. */
    fun backFrom(page: NavBackStackEntry): () -> Unit = { if (nav.currentBackStackEntry?.id == page.id) nav.popBackStack() }

    /** To the Cook tab, from wherever. */
    fun home() {
        if (!nav.popBackStack(Routes.COOK, inclusive = false)) nav.navigate(Routes.COOK) { popUpTo(nav.graph.id) { inclusive = true } }
    }

    /** Leaves the current screen for [route]; going back from there does not return here. */
    fun replaceWith(route: String, leaving: String) = nav.navigate(route) {
        popUpTo(leaving) { inclusive = true }
        launchSingleTop = true
    }

    fun switchTab(route: String) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    LaunchedEffect(jump) {
        if (jump != null) {
            go(if (jump.rate) Routes.rate(jump.trialId) else Routes.session(jump.trialId))
            onJumped()
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(nav, startDestination = Routes.COOK) {
            composable(Routes.COOK) {
                CookTab(
                    app = app,
                    onCook = { recipeId, experiment -> go(Routes.ready(recipeId, experiment)) },
                    onResume = { go(Routes.session(it)) },
                    onRate = { go(Routes.rate(it)) },
                    onNewRecipe = { go(Routes.editor()) },
                    bottomBar = { ModeBar(cooking = true, onCook = {}, onWorkshop = { switchTab(Routes.WORKSHOP) }) },
                )
            }
            composable(Routes.WORKSHOP) {
                WorkshopTab(
                    app = app,
                    onOpen = { go(Routes.recipe(it)) },
                    onNewRecipe = { go(Routes.editor()) },
                    onSettings = { go(Routes.SETTINGS) },
                    bottomBar = { ModeBar(cooking = false, onCook = { switchTab(Routes.COOK) }, onWorkshop = {}) },
                )
            }

            composable(
                Routes.READY,
                arguments = listOf(navArgument("experiment") { type = NavType.BoolType; defaultValue = false }),
            ) { entry ->
                GetReadyScreen(
                    app = app,
                    recipeId = entry.text("recipeId"),
                    experiment = entry.arguments?.getBoolean("experiment") ?: false,
                    onStarted = { replaceWith(Routes.session(it), leaving = Routes.READY) },
                    onEditRecipe = { go(Routes.recipe(it)) },
                    onTweaks = { go(Routes.recipe(it, tweaks = true)) },
                    onAddRun = { go(Routes.run(it)) },
                    onBack = backFrom(entry),
                )
            }
            composable(Routes.SESSION) { entry ->
                val trialId = entry.text("trialId")
                // An alarm can bring up another dish right on top of this one, and that has a page of its own to go on with.
                key(trialId) {
                    CookingScreen(
                        app = app,
                        trialId = trialId,
                        onRate = { replaceWith(Routes.rate(it), leaving = Routes.SESSION) },
                        onOpenSession = { replaceWith(Routes.session(it), leaving = Routes.SESSION) },
                        onLeave = ::home,
                    )
                }
            }
            composable(Routes.RATE) { entry ->
                val trialId = entry.text("trialId")
                key(trialId) {
                    RateScreen(
                        app = app,
                        trialId = trialId,
                        onDone = ::home,
                        onOpenRecipe = { replaceWith(Routes.recipe(it), leaving = Routes.RATE) },
                    )
                }
            }

            composable(Routes.RECIPE, arguments = listOf(navArgument("tweaks") { type = NavType.BoolType; defaultValue = false })) { entry ->
                val recipeId = entry.text("recipeId")
                RecipeScreen(
                    app = app,
                    recipeId = recipeId,
                    onBack = backFrom(entry),
                    onEdit = { versionId -> go(Routes.editor(recipeId, versionId)) },
                    onCook = { experiment -> go(Routes.ready(recipeId, experiment)) },
                    onOpenRun = { trialId -> go(Routes.run(recipeId, trialId)) },
                    onAddRun = { go(Routes.run(recipeId)) },
                    onConnectClaude = { go(Routes.CLAUDE) },
                    startWithTweaks = entry.arguments?.getBoolean("tweaks") ?: false,
                )
            }
            composable(Routes.RUN, arguments = listOf(navArgument("trialId") { defaultValue = "" })) { entry ->
                RunScreen(
                    app = app,
                    recipeId = entry.text("recipeId"),
                    trialId = entry.text("trialId").ifEmpty { null },
                    onBack = backFrom(entry),
                )
            }
            composable(
                Routes.EDITOR,
                arguments = listOf(navArgument("recipeId") { defaultValue = "" }, navArgument("versionId") { defaultValue = "" }),
            ) { entry ->
                val recipeId = entry.text("recipeId").ifEmpty { null }
                EditorScreen(
                    app = app,
                    recipeId = recipeId,
                    versionId = entry.text("versionId").ifEmpty { null },
                    onSaved = { id -> if (recipeId == null) replaceWith(Routes.recipe(id), leaving = Routes.EDITOR) else backFrom(entry)() },
                    onBack = backFrom(entry),
                )
            }

            composable(Routes.SETTINGS) { entry ->
                SettingsScreen(
                    app = app,
                    onBack = backFrom(entry),
                    onClaude = { go(Routes.CLAUDE) },
                    onTimerCheck = { go(Routes.TIMERS) },
                    onTrash = { go(Routes.TRASH) },
                )
            }
            composable(Routes.CLAUDE) { entry -> ClaudeScreen(app, onBack = backFrom(entry)) }
            composable(Routes.TIMERS) { entry -> TimerCheckScreen(app, onBack = backFrom(entry)) }
            composable(Routes.TRASH) { entry -> TrashScreen(app, onBack = backFrom(entry)) }
        }

        val here by nav.currentBackStackEntryAsState()
        val timers by app.timers.timers.collectAsStateWithLifecycle()
        val cooking by remember { app.repository.openTrials.map { open -> open.map { it.id }.toSet() } }.collectAsStateWithLifecycle(emptySet())
        AlarmBanner(
            ringing = timers.firstOrNull { it.state == TimerState.RINGING && here?.shows(it, cooking) == false },
            onStop = { timer -> app.scope.launch(Dispatchers.Main.immediate) { app.sessions.stopTimer(timer.id) } },
            onOpen = { go(Routes.session(it.trialId)) },
        )
    }
}

private fun NavBackStackEntry.text(name: String): String = arguments?.getString(name).orEmpty()

/** Whether this page has its own way to stop [timer]. A cooking that is not over ([cooking]) shows the timers of all dishes. */
private fun NavBackStackEntry.shows(timer: KitchenTimer, cooking: Set<String>): Boolean = when (destination.route) {
    Routes.SESSION -> text("trialId") in cooking
    Routes.TIMERS -> timer.trialId.isEmpty()
    else -> false
}

/** The big switch between cooking and tinkering. */
@Composable
private fun ModeBar(cooking: Boolean, onCook: () -> Unit, onWorkshop: () -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        ModeItem("Cook", SousIcons.Cook, cooking, onCook, TestTags.TAB_COOK)
        ModeItem("Workshop", Icons.Default.Build, !cooking, onWorkshop, TestTags.TAB_WORKSHOP)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ModeItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp)) },
        label = { Text(label, style = MaterialTheme.typography.titleSmall) },
        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.testTag(tag),
    )
}
