package com.lioravrahami.souschef.data.backup

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.backup.ImportPlan
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.data.RecipeRepository
import com.lioravrahami.souschef.data.db.AppDatabase
import com.lioravrahami.souschef.data.settings.AppSettings
import com.lioravrahami.souschef.data.settings.FakeKeystore
import com.lioravrahami.souschef.startFileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var settings: AppSettings
    private val databases = mutableListOf<AppDatabase>()
    private val file = File(context.cacheDir, "backup.json")

    @get:Rule
    val keystore = FakeKeystore()

    @Before
    fun setUp() {
        settings = AppSettings(context)
    }

    @After
    fun tearDown() = databases.forEach { it.close() }

    /** Another phone with nothing on it. */
    private fun kitchen() = RecipeRepository(
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also { databases += it },
    )

    private fun backups(repository: RecipeRepository) = Backups(context, repository, settings, CoroutineScope(Dispatchers.Default), now = { 42 })

    private fun Backups.result(): BackupState = runBlocking {
        withTimeout(20_000) { state.first { it !is BackupState.Busy } }
    }

    /** Puts a recipe with one run and one note on the phone. */
    private suspend fun RecipeRepository.cooked(name: String, score: Double? = 8.0): Recipe {
        val blank = Recipe(name = name)
        val version = RecipeVersion(
            recipeId = blank.id, name = "Original",
            steps = listOf(Step.Text("Simmer 800[g] tomatoes and 1[tsp] salt"), Step.Wait("Simmer", 1500)),
        )
        val recipe = blank.copy(currentVersionId = version.id)
        val run = Trial(
            recipeId = recipe.id, versionId = version.id, values = listOf(800.0, 1.0, 1500.0), mode = TrialMode.BEST, createdAt = 1, finishedAt = 2,
            status = if (score == null) TrialStatus.ABORTED else TrialStatus.DONE, overallScore = score, notes = "a little more cumin next time",
        )
        val note = LabNote(recipeId = recipe.id, by = DecidedBy.CHEF, text = "The salt is right.")
        add(ImportPlan(listOf(recipe), listOf(version), listOf(run), listOf(note)))
        return recipe
    }

    @Test
    fun aFileBringsEverythingToANewPhone() = runBlocking {
        settings.keepOfClaude(ClaudeTaskLink.Found("https://api.anthropic.com/v1/claude_code/routines/trig_1/fire", "sk-ant-oat01-very-secret-token-123"))
        val old = kitchen()
        val shakshuka = old.cooked("Shakshuka")
        old.cooked("Grandma's lentil soup", score = null)
        old.moveToTrash(old.cooked("Burnt toast").id)

        val oldBackups = backups(old)
        assertNull(oldBackups.lastSaved)
        oldBackups.saveTo(Uri.fromFile(file))
        assertEquals("the trash is in the file, but not worth a word", BackupState.Saved(recipes = 2, runs = 2), oldBackups.result())
        assertEquals(42L, oldBackups.lastSaved)
        oldBackups.dismiss()
        assertEquals(BackupState.Idle, oldBackups.state.value)
        assertFalse("secrets stay on the phone", "sk-ant" in file.readText())

        val new = kitchen()
        val newBackups = backups(new)
        newBackups.restoreFrom(Uri.fromFile(file))
        assertEquals(BackupState.Restored(Added(recipes = 2, runs = 2, notes = 3, toTrash = 1)), newBackups.result())
        val before = old.details(shakshuka.id)!!
        val after = new.details(shakshuka.id)!!
        assertEquals("Shakshuka", after.recipe.name)
        assertEquals(before.trials, after.trials)
        assertEquals(before.labNotes, after.labNotes)
        assertEquals("Burnt toast", new.trash.first().single().name)

        newBackups.restoreFrom(Uri.fromFile(file))
        assertEquals("twice does no harm", BackupState.Restored(Added(known = 3, trashInUse = true)), newBackups.result())
    }

    @Test
    fun restoringNeverTouchesWhatIsNewer() = runBlocking {
        val repository = kitchen()
        val recipe = repository.cooked("Shakshuka")
        val backups = backups(repository)
        backups.saveTo(Uri.fromFile(file))
        backups.result()
        // Meanwhile the recipe got better, and there is a new run.
        repository.update(recipe.id) { it.copy(recipe = it.recipe.copy(name = "Shakshuka deluxe")) }
        repository.saveTrial(repository.details(recipe.id)!!.trials.single().copy(id = "new", overallScore = 9.5))
        val before = repository.details(recipe.id)!!
        repository.cooked("Challah")

        backups.restoreFrom(Uri.fromFile(file))
        assertEquals(BackupState.Restored(Added(known = 1)), backups.result())
        assertEquals(before, repository.details(recipe.id))
        assertEquals(2, repository.summaries.first().size)
    }

    @Test
    fun theFirstWebAppIsUnderstood() {
        file.writeText(
            """[{"name":"Microwaved Rice","versions":[{"BaseRecipe":["1[cups] rice","1.75[cups] water","15[minuets] in the microwave"],
                "Trials":[{},{"rating":7,"freeText":"a bit dry","TrialSteps":["1[cups] rice","2[cups] water","15[minuets] in the microwave"]}]}]}]""",
        )
        val backups = backups(kitchen())
        backups.restoreFrom(Uri.fromFile(file))
        assertEquals(BackupState.Restored(Added(recipes = 1, runs = 1)), backups.result())
    }

    @Test
    fun strangeFilesGetAKindWord() {
        val backups = backups(kitchen())
        fun reasonFor(content: File.() -> Unit): String {
            file.delete()
            file.content()
            backups.restoreFrom(Uri.fromFile(file))
            return (backups.result() as BackupState.Failed).also { assertEquals(BackupTask.RESTORE, it.task) }.reason
        }
        assertEquals("The file is empty.", reasonFor { writeText("") })
        assertEquals("This file is not a Sous Chef backup.", reasonFor { writeBytes(ByteArray(5_000) { (it * 31).toByte() }) })
        assertEquals("This file is not a Sous Chef backup.", reasonFor { writeText("""{"shopping":["milk","eggs"]}""") })
        assertTrue("damaged" in reasonFor { writeText("""{"format":"souschef-android","recipes":7}""") })
        assertTrue("too big" in reasonFor { RandomAccessFile(this, "rw").use { it.setLength(40L * 1024 * 1024) } })
        assertTrue("could not be opened" in reasonFor { /* deleted in the meantime */ })
    }

    @Test
    fun aFileThatCannotBeWrittenIsNotCalledSaved() {
        val backups = backups(kitchen())
        backups.saveTo(Uri.fromFile(File(context.cacheDir, "no/such/folder/backup.json")))
        val failed = backups.result() as BackupState.Failed
        assertEquals(BackupTask.SAVE, failed.task)
        assertTrue("could not be written" in failed.reason)
        assertNull(backups.lastSaved)
    }

    @Test
    fun sharingLendsOneFileToOneApp() = runBlocking {
        startFileProvider(context)
        val repository = kitchen()
        repository.cooked("Shakshuka")
        val leftover = File(context.cacheDir, "shared/backup/souschef-backup-2020-01-01.json").apply { parentFile!!.mkdirs(); writeText("old") }
        val recipe = File(context.cacheDir, "shared/challah.json").apply { writeText("shared from somewhere else in the app") }
        val backups = backups(repository)
        backups.share()
        assertEquals("nothing to say: the share sheet speaks for itself", BackupState.Idle, backups.result())

        val chooser = shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("application/json", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        @Suppress("DEPRECATION")
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.files", uri.authority)
        assertEquals(Backups.fileName(), uri.lastPathSegment)
        assertTrue("the other app can read it", "Shakshuka" in context.contentResolver.openInputStream(uri)!!.use { it.reader().readText() })
        assertFalse("old backups are cleared away", leftover.exists())
        assertTrue("and nothing else", recipe.exists())
    }

    @Test
    fun theFileSaysWhatItIs() = assertEquals("souschef-backup-2026-12-24.json", Backups.fileName(LocalDate.of(2026, 12, 24)))
}
