package com.lioravrahami.souschef.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.lioravrahami.souschef.core.model.TrialExtra
import kotlinx.coroutines.flow.Flow

/** The few columns the recipe lists need. */
data class RatedRun(
    val recipeId: String,
    val mode: String,
    val overallScore: Double?,
    val cookedAt: Long,
    val extra: String,
) {
    /** False for a run that is ignored because something went wrong. */
    fun counts(): Boolean = rowJson.decodeFromString<TrialExtra>(extra).trust > 0
}

@Dao
interface KitchenDao {
    // ---- recipes
    @Query("SELECT * FROM recipes WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeRecipes(): Flow<List<RecipeRow>>

    @Query("SELECT * FROM recipes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<RecipeRow>>

    @Query("SELECT * FROM recipes WHERE id = :id")
    fun observeRecipe(id: String): Flow<RecipeRow?>

    @Query("SELECT * FROM recipes WHERE id = :id")
    suspend fun recipe(id: String): RecipeRow?

    @Query("SELECT * FROM recipes")
    suspend fun allRecipes(): List<RecipeRow>

    @Upsert
    suspend fun putRecipes(rows: List<RecipeRow>)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: String)

    // ---- versions
    @Query("SELECT * FROM versions WHERE recipeId = :recipeId ORDER BY createdAt")
    fun observeVersions(recipeId: String): Flow<List<VersionRow>>

    @Query("SELECT * FROM versions WHERE recipeId = :recipeId ORDER BY createdAt")
    suspend fun versions(recipeId: String): List<VersionRow>

    @Query("SELECT * FROM versions")
    suspend fun allVersions(): List<VersionRow>

    @Upsert
    suspend fun putVersions(rows: List<VersionRow>)

    @Query("DELETE FROM versions WHERE recipeId = :recipeId")
    suspend fun deleteVersions(recipeId: String)

    // ---- runs
    @Query("SELECT * FROM trials WHERE recipeId = :recipeId ORDER BY createdAt")
    fun observeTrials(recipeId: String): Flow<List<TrialRow>>

    @Query("SELECT * FROM trials WHERE recipeId = :recipeId ORDER BY createdAt")
    suspend fun trials(recipeId: String): List<TrialRow>

    @Query("SELECT * FROM trials")
    suspend fun allTrials(): List<TrialRow>

    @Query("SELECT * FROM trials WHERE id = :id")
    suspend fun trial(id: String): TrialRow?

    @Query("SELECT * FROM trials WHERE id = :id")
    fun observeTrial(id: String): Flow<TrialRow?>

    @Query(
        "SELECT * FROM trials WHERE status = 'IN_PROGRESS' AND recipeId IN (SELECT id FROM recipes WHERE deletedAt IS NULL) " +
            "ORDER BY createdAt DESC",
    )
    fun observeOpenTrials(): Flow<List<TrialRow>>

    @Query(
        "SELECT recipeId, mode, overallScore, COALESCE(finishedAt, createdAt) AS cookedAt, extra FROM trials " +
            "WHERE status = 'DONE' ORDER BY cookedAt",
    )
    fun observeRatedRuns(): Flow<List<RatedRun>>

    @Upsert
    suspend fun putTrials(rows: List<TrialRow>)

    @Query("DELETE FROM trials WHERE id = :id")
    suspend fun deleteTrial(id: String)

    @Query("DELETE FROM trials WHERE recipeId = :recipeId")
    suspend fun deleteTrials(recipeId: String)

    // ---- lab notes
    @Query("SELECT * FROM lab_notes WHERE recipeId = :recipeId ORDER BY createdAt")
    fun observeNotes(recipeId: String): Flow<List<LabNoteRow>>

    @Query("SELECT * FROM lab_notes WHERE recipeId = :recipeId ORDER BY createdAt")
    suspend fun notes(recipeId: String): List<LabNoteRow>

    @Query("SELECT * FROM lab_notes")
    suspend fun allNotes(): List<LabNoteRow>

    @Upsert
    suspend fun putNotes(rows: List<LabNoteRow>)

    @Query("DELETE FROM lab_notes WHERE recipeId = :recipeId")
    suspend fun deleteNotes(recipeId: String)

    // ---- ingredient weights
    @Query("SELECT * FROM ingredients ORDER BY name")
    fun observeIngredients(): Flow<List<IngredientRow>>

    @Query("SELECT * FROM ingredients")
    suspend fun ingredients(): List<IngredientRow>

    @Upsert
    suspend fun putIngredients(rows: List<IngredientRow>)

    @Query("DELETE FROM ingredients WHERE name = :name")
    suspend fun deleteIngredient(name: String)

    // ---- questions to the AI
    @Query("SELECT * FROM errands ORDER BY sentAt")
    fun observeErrands(): Flow<List<ErrandRow>>

    @Query("SELECT * FROM errands ORDER BY sentAt")
    suspend fun errands(): List<ErrandRow>

    @Upsert
    suspend fun putErrand(row: ErrandRow)

    @Query("DELETE FROM errands WHERE id = :id")
    suspend fun deleteErrand(id: String)
}
