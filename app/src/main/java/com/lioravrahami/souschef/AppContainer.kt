package com.lioravrahami.souschef

import android.content.Context
import android.util.Log
import com.lioravrahami.souschef.brain.BrainLine
import com.lioravrahami.souschef.brain.BrainRunner
import com.lioravrahami.souschef.brain.openRouterClient
import com.lioravrahami.souschef.core.chef.ApiMessenger
import com.lioravrahami.souschef.core.chef.ChefMessenger
import com.lioravrahami.souschef.core.chef.ClaudeTaskMessenger
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.data.RecipeRepository
import com.lioravrahami.souschef.data.backup.Backups
import com.lioravrahami.souschef.data.db.AppDatabase
import com.lioravrahami.souschef.data.settings.AppSettings
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.session.CookingSessions
import com.lioravrahami.souschef.timer.KitchenTimers
import com.lioravrahami.souschef.timer.TimerHealth
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Builds and holds everything that lives as long as the app. Everything is lazy on purpose: after a reboot the process may be
 * started before the phone is unlocked, just to ring a timer. Then only [timers] may be touched.
 */
class AppContainer(private val context: Context) {
    /** Work that outlives a screen. When some of it fails (a full disk, say), that is no reason to crash next to a running timer. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("SousChef", "Background work failed", e) })

    val timers by lazy { KitchenTimers(context) }
    val timerHealth by lazy { TimerHealth(context) }

    val settings by lazy { AppSettings(context) }
    val database by lazy { AppDatabase.build(context) }
    val repository by lazy { RecipeRepository(database, kitchen = { settings.now.kitchen }) }

    /** Ingredient weights and the cook's cup size, always current. */
    val formatter: StateFlow<AmountFormatter> by lazy {
        combine(repository.ingredients, settings.choices) { own, choices -> AmountFormatter(Pantry(own), choices.kitchen) }
            .stateIn(scope, SharingStarted.Eagerly, AmountFormatter(Pantry(), settings.now.kitchen))
    }

    val lab: Lab get() = formatter.value.let { Lab(it.pantry, it) }

    val laboratory: Laboratory by lazy {
        Laboratory(
            repository, { lab }, ::messenger, boldness = { settings.now.boldness },
            // Other AIs answer on the spot; if one did not, the app was closed too early.
            onSilence = { if (settings.now.brain == BrainKind.CLAUDE) brainLine.unanswered(it) },
            onTrouble = { e -> Log.e("SousChef", "No experiment could be worked out", e) },
        )
    }
    val brain by lazy { BrainRunner(context, laboratory, scope) }
    val sessions by lazy { CookingSessions(repository, timers, onRated = { id -> brain.run { afterRun(id) } }) }
    val backups by lazy { Backups(context, repository, settings, scope, onRestored = { brain.catchUp() }) }

    /** Whether the connected AI answers. */
    val brainLine: BrainLine by lazy {
        BrainLine(settings, scope, onNewLine = { laboratory.forgetQuestions() }) { onAsked ->
            val words = when (settings.now.brain) {
                // "Anthropic: Claude Haiku 5.5"
                BrainKind.OPENROUTER -> "${openRouter.test().substringAfter(": ")} answered."
                else -> laboratory.sayHello(onAsked)
            }
            // It works: time to read whatever was left unread, and to ask again about what was lost.
            brain.catchUp(afresh = true)
            words
        }
    }

    /** Remembers where it has already looked for answers. */
    private val claude by lazy { ClaudeTaskMessenger({ settings.now.claude }) }

    /** The way to the AI the cook has connected, or null. */
    fun messenger(): ChefMessenger? {
        val choices = settings.now
        if (!choices.brainConnected) return null
        return when (choices.brain) {
            BrainKind.CLAUDE -> claude
            BrainKind.OPENROUTER -> ApiMessenger(openRouter)
            BrainKind.OFF -> null
        }?.let(brainLine::watched)
    }

    val openRouter by lazy { openRouterClient(settings) }

    companion object {
        fun from(context: Context): AppContainer = (context.applicationContext as SousChefApp).container
    }
}
