package com.lioravrahami.souschef.core.backup

import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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
    private const val NOT_A_BACKUP = "This file is not a Sous Chef backup."

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Serializes everything given (trashed recipes and aborted runs included). */
    fun encode(file: BackupFile): String = json.encodeToString(BackupFile.serializer(), file)

    /**
     * Works out what importing [text] would add. Understands this app's backups (version 1 and 2), a single
     * shared recipe (same format) and the original web app's `recipes.json`. What comes in is already in shape
     * (`Knobs.sync`), also further versions of a recipe that is here; runs that were in progress come in as aborted.
     * @throws IllegalArgumentException with a readable message if the file is not understood.
     */
    fun planImport(text: String, existing: ExistingData, now: Long = System.currentTimeMillis()): ImportPlan {
        val root = parse(text)
        return when {
            root is JsonObject && (root["format"] as? JsonPrimitive)?.contentOrNull == FORMAT -> native(root, existing)
            LegacyImport.looksLikeLegacy(root) -> LegacyImport.plan(root as JsonArray, existing.recipes, now).let { inShape(it, it.recipes, it.versions) }
            else -> throw IllegalArgumentException(NOT_A_BACKUP)
        }
    }

    private fun parse(text: String): JsonElement {
        val trimmed = text.trim().removePrefix("\uFEFF")
        require(trimmed.isNotEmpty()) { "The file is empty." }
        return try {
            json.parseToJsonElement(trimmed)
        } catch (e: SerializationException) {
            throw IllegalArgumentException(NOT_A_BACKUP, e)
        }
    }

    private fun native(root: JsonObject, existing: ExistingData): ImportPlan {
        val file = try {
            json.decodeFromJsonElement(BackupFile.serializer(), root)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("This Sous Chef backup is damaged and cannot be read.", e)
        }
        val knownRecipes = existing.recipes.mapTo(HashSet()) { it.id }
        val recipes = file.recipes.filter { it.id !in knownRecipes }.distinctBy { it.id }
            // The questions to Sous Chef stay on the other phone, so here nothing has been asked in vain.
            .map { it.copy(brain = it.brain.copy(setAside = null)) }
        val recipeIds = knownRecipes + recipes.map { it.id }

        // A version, run or note only makes sense next to its recipe.
        val versions = file.versions.filter { it.id !in existing.versionIds && it.recipeId in recipeIds }.distinctBy { it.id }
        val versionIds = existing.versionIds + versions.map { it.id }
        val trials = file.trials
            .filter { it.id !in existing.trialIds && it.recipeId in recipeIds && it.versionId in versionIds }
            .distinctBy { it.id }
            // A session that was going on elsewhere cannot be continued here.
            .map { if (it.status == TrialStatus.IN_PROGRESS) it.copy(status = TrialStatus.ABORTED) else it }
        val plan = ImportPlan(
            recipes = recipes,
            versions = versions,
            trials = trials,
            labNotes = file.labNotes.filter { it.id !in existing.noteIds && it.recipeId in recipeIds }.distinctBy { it.id },
            ingredients = file.ingredients.filter { it.name !in existing.ingredientNames }.distinctBy { it.name },
            recipesSkipped = file.recipes.map { it.id }.distinct().count { it in knownRecipes },
        )
        // The amounts of a recipe that is here already are recognised by the versions the file has of it.
        return inShape(plan, existing.recipes + recipes, file.versions.distinctBy { it.id })
    }

    /** Knobs, current version and so on. [recipes] are all that get something new, [versions] everything the file knows of them. */
    private fun inShape(plan: ImportPlan, recipes: List<Recipe>, versions: List<RecipeVersion>): ImportPlan {
        val pantry = Pantry(plan.ingredients)
        val byRecipe = versions.groupBy { it.recipeId }
        val touched = plan.versions.mapTo(HashSet()) { it.recipeId } + plan.recipes.map { it.id }
        val synced = recipes.filter { it.id in touched }.associate { it.id to Knobs.sync(it, byRecipe[it.id].orEmpty(), pantry) }
        val shaped = synced.values.flatMap { it.second }.associateBy { it.id }
        return plan.copy(recipes = plan.recipes.map { synced.getValue(it.id).first }, versions = plan.versions.map { shaped[it.id] ?: it })
    }
}
