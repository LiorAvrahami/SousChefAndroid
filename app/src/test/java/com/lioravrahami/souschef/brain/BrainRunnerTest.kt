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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BrainRunnerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val repository = RecipeRepository(Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** An AI that cannot be reached until the [trouble] is over, and then takes its time. */
    private var trouble: LlmException? = LlmException("Claude cannot be reached. Are you online?", LlmException.Kind.OFFLINE)
    private val asked = AtomicInteger()
    private val messenger = object : ChefMessenger {
        override suspend fun ask(errand: Errand, request: LlmRequest): Asked {
            asked.incrementAndGet()
            trouble?.let { throw it }
            return Asked()
        }

        override suspend fun collect(errand: Errand) = null
    }
    private val laboratory = Laboratory(repository, { Lab() }, { messenger }, { Boldness.BALANCED })
    private val brain = BrainRunner(context, laboratory, scope)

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

    @Test
    fun aRepairedConnectionIsNoLongerBlamed() = runBlocking {
        trouble = LlmException("The token does not fit this task.", LlmException.Kind.BAD_KEY)
        val recipe = repository.create("Rice", listOf(Step.Text("Add 400[g] water and 6[g] salt"), Step.Wait("Microwave", 900)))
        brain.run { afterEdit(recipe.id) }
        withTimeout(PATIENCE_MS) { brain.problem.first { it != null } }
        assertFalse("only the cook can put that right", brain.catchUpNow())

        // The cook pastes a new token and says hello.
        trouble = null
        assertTrue("an answer is on its way, so somebody has to come back for it", brain.catchUpNow(afresh = true))
        assertNull(brain.problem.value)
        assertEquals(1, repository.openErrands.first().size)
    }

    @Test
    fun whatCouldNotBeAskedIsNotDone() = runBlocking {
        repository.create("Rice", listOf(Step.Text("Add 400[g] water and 6[g] salt")))
        trouble = LlmException("Claude has been asked a lot in the last hour.", LlmException.Kind.BUSY)
        assertTrue("the background job tries again later", brain.catchUpNow())
        trouble = LlmException("The AI's answer got too long and was cut off.", LlmException.Kind.BAD_REPLY)
        assertFalse("but not when it would only cost more", brain.catchUpNow())
        assertNull("that is told on the page of the recipe, not on every page", brain.problem.value)
    }

    /** The job starts the app, and then both of them look after what is unread. */
    @Test
    fun theAppAndItsBackgroundJobAskOnlyOnce() = runBlocking {
        trouble = null
        repeat(6) { repository.create("Rice $it", listOf(Step.Text("Add 400[g] water and 6[g] salt"), Step.Wait("Microwave", 900))) }
        for (apart in listOf(0L, 5L, 20L, 60L)) {
            repository.errands().forEach { repository.removeErrand(it.id) }
            asked.set(0)
            coroutineScope {
                launch(Dispatchers.Default) { laboratory.catchUp() }
                launch(Dispatchers.Default) {
                    delay(apart)
                    laboratory.catchUp()
                }
            }
            assertEquals("$apart ms apart", Laboratory.AT_ONCE, asked.get())
        }
    }

    private companion object {
        const val PATIENCE_MS = 60_000L
    }
}
