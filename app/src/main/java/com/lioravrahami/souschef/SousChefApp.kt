package com.lioravrahami.souschef

import android.app.Application
import androidx.core.os.UserManagerCompat
import androidx.work.Configuration
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.launch

class SousChefApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    /** Background jobs are set up when the first one is needed, not at every start of the app (which may be just to ring a timer). */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Timers first: if anything is due or its alarm got lost, this puts it right.
        container.timers.sync("app")
        // Before the first unlock after a reboot, recipes and settings are still encrypted.
        if (UserManagerCompat.isUserUnlocked(this)) {
            // Reads the table of ingredient weights, so that the first page does not have to wait for it.
            container.scope.launch { Pantry().find("water") }
            // After the update from the first app, and whenever the app was closed too early, there is something to make up for.
            container.scope.launch {
                container.repository.tidyUp()
                container.brain.catchUp()
            }
        }
    }
}
