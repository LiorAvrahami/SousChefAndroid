package com.lioravrahami.souschef

import android.app.Application
import androidx.core.os.UserManagerCompat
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
            container.scope.launch {
                container.repository.tidyUp().forEach { container.laboratory.afterEdit(it) }
                container.brain.catchUp()
            }
        }
    }
}
