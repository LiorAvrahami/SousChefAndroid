package com.lioravrahami.souschef

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lioravrahami.souschef.ui.SousChefNav
import com.lioravrahami.souschef.ui.theme.SousChefTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Where a notification wants to go. */
data class Jump(val trialId: String, val rate: Boolean)

class MainActivity : ComponentActivity() {
    private val jump = MutableStateFlow<Jump?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = AppContainer.from(this)
        if (savedInstanceState == null) follow(intent)
        // The database may take a moment; an alarm must not wait for it.
        if (app.timers.timers.value.isNotEmpty()) showOverLockScreen(true)

        // While something is cooking the app may show over the lock screen: hands are busy, and a finished timer must
        // be visible at once. At any other time it stays behind the lock like every other app.
        lifecycleScope.launch {
            combine(app.repository.openTrials, app.timers.timers) { trials, timers ->
                timers.isNotEmpty() || trials.any { it.finishedAt == null }
            }.distinctUntilChanged().collect(::showOverLockScreen)
        }

        setContent {
            SousChefTheme {
                val target by jump.collectAsStateWithLifecycle()
                SousChefNav(app, target, onJumped = { jump.value = null })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back is a good moment to repair a lost alarm and to fetch Claude's answers.
        val app = AppContainer.from(this)
        app.timers.sync("app")
        app.brain.waitForAnswers()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent?) {
        val trialId = intent?.getStringExtra(EXTRA_TRIAL_ID)?.takeIf { it.isNotEmpty() } ?: return
        showOverLockScreen(true)
        jump.value = Jump(trialId, rate = intent.getBooleanExtra(EXTRA_RATE, false))
    }

    private fun showOverLockScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(on)
            setTurnScreenOn(on)
        } else {
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (on) window.addFlags(flags) else window.clearFlags(flags)
        }
    }

    companion object {
        private const val EXTRA_TRIAL_ID = "trialId"
        private const val EXTRA_RATE = "rate"

        /** Opens the cooking page (or, with [rate], the rating page) of a run. */
        fun intent(context: Context, trialId: String, rate: Boolean = false): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_TRIAL_ID, trialId)
                .putExtra(EXTRA_RATE, rate)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
