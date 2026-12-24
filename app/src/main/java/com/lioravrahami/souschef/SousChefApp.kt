package com.lioravrahami.souschef

import android.app.Application
import androidx.core.os.UserManagerCompat
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.launch

class SousChefApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Timers first: if anything is due or its alarm got lost, this puts it right.
        container.timers.sync("app")
        // Before the first unlock after a reboot, recipes and settings are still encrypted.
        if (UserManagerCompat.isUserUnlocked(this)) {
            // Reads the table of ingredient weights, so that the first page does not have to wait for it.
            container.scope.launch { Pantry().find("water") }
            container.scope.launch {
                container.repository.tidyUp().forEach { container.laboratory.afterEdit(it) }
                container.brain.catchUp()
            }
        }
    }
}
