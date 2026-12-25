package com.lioravrahami.souschef.data.backup

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.lioravrahami.souschef.core.backup.BackupCodec
import com.lioravrahami.souschef.core.backup.ImportPlan
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.data.RecipeRepository
import com.lioravrahami.souschef.data.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate

enum class BackupTask { SAVE, SHARE, RESTORE }

/** What is going on with the backup. A result stays until somebody has seen it ([Backups.dismiss]). */
sealed interface BackupState {
    data object Idle : BackupState
    data class Busy(val task: BackupTask) : BackupState

    /** The file is written. */
    data class Saved(val recipes: Int, val runs: Int) : BackupState
    data class Restored(val added: Added) : BackupState

    /** [reason] is a sentence for the cook. */
    data class Failed(val task: BackupTask, val reason: String) : BackupState
}

/** What a restore has added. Nothing that was here before is ever changed or removed. */
data class Added(
    val recipes: Int = 0,
    val runs: Int = 0,
    val notes: Int = 0,
    /** Versions added to recipes that were here already. */
    val versions: Int = 0,
    /** Recipes that were in the trash when the backup was made, and are in the trash again. */
    val toTrash: Int = 0,
    /** Recipes of the file that were here already. */
    val known: Int = 0,
    /** There is something in this phone's own trash: a recipe that was "already here" may be hiding there. */
    val trashInUse: Boolean = false,
)

/**
 * Saves, shares and restores everything the cook has written; the format itself is [BackupCodec]. Works in the app's own scope, so
 * turning the phone or leaving the page interrupts nothing, and whoever watches [state] learns how it went.
 */
class Backups(
    private val context: Context,
    private val repository: RecipeRepository,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** Called when recipes or runs have come in: time for the laboratory to look at them. */
    private val onRestored: () -> Unit = {},
) {
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    /** When a backup was last saved to a file; null = never. */
    val lastSaved: Long? get() = settings.memo(SAVED_AT)?.toLongOrNull()

    /** Writes everything into the document the cook has chosen. */
    fun saveTo(target: Uri) = work(BackupTask.SAVE, "The file could not be written. Is there enough space left?") {
        // Put together before the file is opened: a failure must not leave half a backup behind.
        val backup = repository.export()
        val bytes = BackupCodec.encode(backup).toByteArray()
        context.contentResolver.write(target, bytes)
        settings.memo(SAVED_AT, now().toString())
        BackupState.Saved(
            recipes = backup.recipes.count { it.deletedAt == null },
            runs = backup.trials.count { it.status == TrialStatus.DONE },
        )
    }

    /** Hands everything as one file to another app: mail, messages, a cloud drive. */
    fun share() = work(BackupTask.SHARE, "The backup could not be shared. Save it to a file instead.") {
        val file = File(emptySharedFolder(), fileName())
        file.writeBytes(BackupCodec.encode(repository.export()).toByteArray())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(MIME_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Sous Chef backup")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        BackupState.Idle
    }

    /** Adds whatever is new in the document: a backup or a shared recipe of this app, or the `recipes.json` of the first web app. */
    fun restoreFrom(source: Uri) = work(BackupTask.RESTORE, "Something got in the way. Nothing was changed.") {
        val text = context.contentResolver.readText(source)
        val existing = repository.existing()
        val plan = try {
            BackupCodec.planImport(text, existing, now())
        } catch (e: IllegalArgumentException) {
            throw Refusal(e.message.orEmpty(), e)
        }
        repository.add(plan)
        onRestored()
        BackupState.Restored(plan.added(trashInUse = existing.recipes.any { it.deletedAt != null }))
    }

    /** The phone has no app to choose a file with. */
    fun noFileChooser(task: BackupTask) {
        _state.value = BackupState.Failed(task, "Your phone has no app to choose a file with.")
    }

    fun dismiss() {
        val seen = _state.value
        if (seen !is BackupState.Busy) _state.compareAndSet(seen, BackupState.Idle)
    }

    /** Does one thing at a time. [excuse] is what the cook reads when it fails and nobody knows better. */
    private fun work(task: BackupTask, excuse: String, job: suspend () -> BackupState) {
        val before = _state.value
        if (before is BackupState.Busy || !_state.compareAndSet(before, BackupState.Busy(task))) return
        scope.launch(Dispatchers.IO) {
            _state.value = try {
                job()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SousChefBackup", "$task failed", e)
                BackupState.Failed(task, (e as? Refusal)?.message ?: excuse)
            }
        }
    }

    /** A backup that was shared before has long been read. */
    private fun emptySharedFolder() = File(context.cacheDir, "shared/backup").apply {
        deleteRecursively()
        mkdirs()
    }

    companion object {
        const val MIME_TYPE = "application/json"
        private const val SAVED_AT = "backup_saved"

        /** "souschef-backup-2026-12-24.json" */
        fun fileName(day: LocalDate = LocalDate.now()) = "souschef-backup-$day.json"
    }
}

/** A failure with a message the cook understands. */
private class Refusal(override val message: String, cause: Throwable? = null) : Exception(message, cause)

private fun ImportPlan.added(trashInUse: Boolean): Added {
    val new = recipes.mapTo(HashSet()) { it.id }
    return Added(
        recipes = recipes.count { it.deletedAt == null },
        runs = trials.count { it.status == TrialStatus.DONE },
        notes = labNotes.size,
        versions = versions.count { it.recipeId !in new },
        toTrash = recipes.count { it.deletedAt != null },
        known = recipesSkipped,
        trashInUse = trashInUse,
    )
}

private fun ContentResolver.write(target: Uri, bytes: ByteArray) {
    // "wt" also shortens a longer file that is being replaced. A few storage apps do not know it.
    val stream = runCatching { openOutputStream(target, "wt") }.getOrNull() ?: openOutputStream(target, "w")
    (stream ?: throw IOException("Nothing to write to")).use { it.write(bytes) }
}

private fun ContentResolver.readText(source: Uri): String = try {
    (openInputStream(source) ?: throw IOException("Nothing to read from")).use { it.readAtMost(MAX_BYTES) }.toString(Charsets.UTF_8)
} catch (e: IOException) {
    throw Refusal(CANNOT_OPEN, e)
} catch (e: SecurityException) {
    throw Refusal(CANNOT_OPEN, e)
}

private fun InputStream.readAtMost(limit: Int): ByteArray {
    val bytes = ByteArrayOutputStream()
    val piece = ByteArray(64 * 1024)
    while (true) {
        val count = read(piece)
        if (count < 0) return bytes.toByteArray()
        bytes.write(piece, 0, count)
        if (bytes.size() > limit) throw Refusal("This file is much too big for a Sous Chef backup.")
    }
}

/** A file in the cloud while the phone is offline, for example. */
private const val CANNOT_OPEN = "This file could not be opened. Copy it to your phone first, then try again."

/** Tens of thousands of runs fit in here; a video picked by mistake does not. */
private const val MAX_BYTES = 30 * 1024 * 1024
