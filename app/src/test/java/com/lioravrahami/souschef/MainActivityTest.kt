package com.lioravrahami.souschef

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class MainActivityTest {
    private val app = AppContainer.from(ApplicationProvider.getApplicationContext<Application>())

    /** Whether somebody who finds the phone could use the app without unlocking it. */
    private fun showsOverLockScreen(): Boolean {
        var shows = false
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val end = System.nanoTime() + 2_000_000_000
            while (System.nanoTime() < end) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
            scenario.onActivity { shows = shadowOf(it).showWhenLocked }
        }
        return shows
    }

    /** Hands are busy while cooking, so the app shows over the lock screen; but only then. A recipe in the trash is not being cooked. */
    @Test
    fun theAppShowsOverTheLockScreenOnlyWhileSomethingIsCooking() {
        assertFalse("nothing is cooking", showsOverLockScreen())
        val id = runBlocking {
            val recipe = app.repository.create("Tea", listOf(Step.Text("Boil 300[ml] water")))
            val version = app.repository.details(recipe.id)!!.current!!
            app.sessions.start(recipe.id, version.id, RecipeText.values(version.steps), TrialMode.BEST)
            recipe.id
        }
        assertTrue("something is cooking", showsOverLockScreen())
        runBlocking { app.repository.moveToTrash(id) }
        assertFalse("it is in the trash", showsOverLockScreen())
    }
}
