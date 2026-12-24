package com.lioravrahami.souschef.core.backup

import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.units.IngredientFact
import kotlinx.serialization.Serializable

/**
 * The backup file: `{"format":"souschef-android","formatVersion":2,"exportedAt":…,"recipes":[…],…}`.
 * Version 1 (the first Android app) has the same shape with fewer fields and must stay readable forever.
 */
@Serializable
data class BackupFile(
    val format: String = BackupCodec.FORMAT,
    val formatVersion: Int = BackupCodec.FORMAT_VERSION,
    val exportedAt: Long,
    val recipes: List<Recipe> = emptyList(),
    val versions: List<RecipeVersion> = emptyList(),
    val trials: List<Trial> = emptyList(),
    val labNotes: List<LabNote> = emptyList(),
    val ingredients: List<IngredientFact> = emptyList(),
)

/** Everything an import will add. */
data class ImportPlan(
    val recipes: List<Recipe>,
    val versions: List<RecipeVersion>,
    val trials: List<Trial>,
    val labNotes: List<LabNote> = emptyList(),
    val ingredients: List<IngredientFact> = emptyList(),
    val recipesSkipped: Int = 0,
)

/** What is already on the device; imports only ever add to it. */
data class ExistingData(
    val recipes: List<Recipe> = emptyList(),
    val versionIds: Set<String> = emptySet(),
    val trialIds: Set<String> = emptySet(),
    val noteIds: Set<String> = emptySet(),
    val ingredientNames: Set<String> = emptySet(),
)

/** Pure conversion between stored data and backup JSON. Nothing in here ever removes or replaces existing data. */
object BackupCodec {
    const val FORMAT = "souschef-android"
    const val FORMAT_VERSION = 2

    /** Serializes everything given (trashed recipes and aborted runs included). */
    fun encode(file: BackupFile): String = TODO()

    /**
     * Works out what importing [text] would add. Understands this app's backups (version 1 and 2), a single
     * shared recipe (same format) and the original web app's `recipes.json`. Imported recipes are already brought into shape
     * with `Knobs.sync`; runs that were in progress come in as aborted.
     * @throws IllegalArgumentException with a readable message if the file is not understood.
     */
    fun planImport(text: String, existing: ExistingData, now: Long = System.currentTimeMillis()): ImportPlan = TODO()
}
