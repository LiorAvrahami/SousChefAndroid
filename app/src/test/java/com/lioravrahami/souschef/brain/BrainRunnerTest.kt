package com.lioravrahami.souschef.brain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.chef.Asked
import com.lioravrahami.souschef.core.chef.ChefMessenger
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.LlmRequest
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.data.RecipeRepository
import com.lioravrahami.souschef.data.db.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BrainRunnerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val repository = RecipeRepository(Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** An AI that cannot be reached until the [trouble] is over, and then takes its time. */
    private var trouble: LlmException? = LlmException("Claude cannot be reached. Are you online?", LlmException.Kind.OFFLINE)
    private val messenger = object : ChefMessenger {
        override suspend fun ask(errand: Errand, request: LlmRequest): Asked {
            trouble?.let { throw it }
            return Asked()
        }

        override suspend fun collect(errand: Errand) = null
    }
    private val brain = BrainRunner(context, Laboratory(repository, { Lab() }, { messenger }, { Boldness.BALANCED }), scope)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun screensLearnWhySousChefCouldNotBeAsked() = runBlocking {
        val recipe = repository.create("Rice", listOf(Step.Text("Add 400[g] water and 6[g] salt"), Step.Wait("Microwave", 900)))
        brain.run { afterEdit(recipe.id) }
        val problem = withTimeout(PATIENCE_MS) { brain.problem.first { it != null } }
        assertEquals(LlmException.Kind.OFFLINE, problem!!.kind)

        trouble = null
        brain.run { afterEdit(recipe.id) }
        assertNull("a new round starts without the old trouble", brain.problem.value)
        withTimeout(PATIENCE_MS) { repository.openErrands.first { it.isNotEmpty() } }
        assertNull(brain.problem.value)
    }

    private companion object {
        const val PATIENCE_MS = 60_000L
    }
}
