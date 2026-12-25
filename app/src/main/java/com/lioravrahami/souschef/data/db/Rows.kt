package com.lioravrahami.souschef.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.model.VersionOrigin
import com.lioravrahami.souschef.core.units.IngredientFact
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/*
 * Database rows. Lists and nested objects are JSON text, so the domain model can grow without schema changes.
 * Text that cannot be read raises an exception instead of silently becoming "empty": an unreadable
 * recipe must never be overwritten with nothing.
 */

internal val rowJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Entity(tableName = "recipes")
data class RecipeRow(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val customAxes: String,
    val notes: String,
    @ColumnInfo(defaultValue = "") val wishes: String,
    val currentVersionId: String?,
    @ColumnInfo(defaultValue = "{}") val brain: String,
) {
    fun toModel() = Recipe(
        id = id,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        customAxes = rowJson.decodeFromString(customAxes),
        notes = notes,
        wishes = wishes,
        currentVersionId = currentVersionId,
        brain = rowJson.decodeFromString<Brain>(brain),
    )
}

fun Recipe.toRow() = RecipeRow(
    id, name, createdAt, updatedAt, deletedAt, rowJson.encodeToString(customAxes), notes, wishes, currentVersionId,
    rowJson.encodeToString(brain),
)

@Entity(tableName = "versions", indices = [Index("recipeId")])
data class VersionRow(
    @PrimaryKey val id: String,
    val recipeId: String,
    val name: String,
    val steps: String,
    val parentVersionId: String?,
    val createdAt: Long,
    val archived: Boolean,
    val origin: String,
    val note: String,
    val original: String?,
) {
    fun toModel() = RecipeVersion(
        id = id,
        recipeId = recipeId,
        name = name,
        steps = rowJson.decodeFromString(steps),
        parentVersionId = parentVersionId,
        createdAt = createdAt,
        archived = archived,
        origin = enumOr(origin, VersionOrigin.MANUAL),
        note = note,
        original = original?.let { rowJson.decodeFromString(it) },
    )
}

fun RecipeVersion.toRow() = VersionRow(
    id, recipeId, name, rowJson.encodeToString(steps), parentVersionId, createdAt, archived, origin.name, note,
    original?.let { rowJson.encodeToString(it) },
)

@Entity(tableName = "trials", indices = [Index("recipeId"), Index("versionId"), Index("status")])
data class TrialRow(
    @PrimaryKey val id: String,
    val recipeId: String,
    val versionId: String,
    val values: String,
    val status: String,
    val mode: String,
    val createdAt: Long,
    val finishedAt: Long?,
    val overallScore: Double?,
    val axes: String,
    val notes: String,
    val rationale: String,
    val currentStep: Int,
    @ColumnInfo(defaultValue = "1.0") val scale: Double,
    @ColumnInfo(defaultValue = "{}") val extra: String,
) {
    fun toModel() = Trial(
        id = id,
        recipeId = recipeId,
        versionId = versionId,
        values = rowJson.decodeFromString(values),
        status = enumOr(status, TrialStatus.ABORTED),
        mode = enumOr(mode, TrialMode.BEST),
        createdAt = createdAt,
        finishedAt = finishedAt,
        overallScore = overallScore,
        axes = rowJson.decodeFromString(axes),
        notes = notes,
        rationale = rationale,
        currentStep = currentStep,
        scale = scale,
        extra = rowJson.decodeFromString<TrialExtra>(extra),
    )
}

fun Trial.toRow() = TrialRow(
    id, recipeId, versionId, rowJson.encodeToString(values), status.name, mode.name, createdAt, finishedAt, overallScore,
    rowJson.encodeToString(axes), notes, rationale, currentStep, scale, rowJson.encodeToString(extra),
)

@Entity(tableName = "lab_notes", indices = [Index("recipeId")])
data class LabNoteRow(
    @PrimaryKey val id: String,
    val recipeId: String,
    val trialId: String?,
    val createdAt: Long,
    val decidedBy: String,
    val text: String,
    val change: String?,
    val undone: Boolean,
) {
    fun toModel() = LabNote(
        id = id,
        recipeId = recipeId,
        trialId = trialId,
        createdAt = createdAt,
        by = enumOr(decidedBy, DecidedBy.APP),
        text = text,
        change = change?.let { rowJson.decodeFromString(it) },
        undone = undone,
    )
}

fun LabNote.toRow() = LabNoteRow(
    id, recipeId, trialId, createdAt, by.name, text, change?.let { rowJson.encodeToString(it) }, undone,
)

/** Ingredient weights entered by the cook or estimated by Sous Chef. */
@Entity(tableName = "ingredients")
data class IngredientRow(
    @PrimaryKey val name: String,
    val gramsPerMl: Double?,
    val gramsPerPiece: Double?,
    val measured: Boolean,
) {
    fun toModel() = IngredientFact(name, gramsPerMl, gramsPerPiece, measured)
}

fun IngredientFact.toRow() = IngredientRow(name, gramsPerMl, gramsPerPiece, measured)

/** Questions to the AI whose answers are still on their way. */
@Entity(tableName = "errands")
data class ErrandRow(
    @PrimaryKey val id: String,
    val sentAt: Long,
    val errand: String,
) {
    fun toModel(): Errand = rowJson.decodeFromString(errand)
}

fun Errand.toRow() = ErrandRow(id, sentAt, rowJson.encodeToString(this))

private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback
