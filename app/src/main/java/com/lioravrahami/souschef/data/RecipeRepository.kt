package com.lioravrahami.souschef.data

import android.util.Log
import androidx.room.withTransaction
import com.lioravrahami.souschef.core.backup.BackupFile
import com.lioravrahami.souschef.core.backup.ExistingData
import com.lioravrahami.souschef.core.backup.ImportPlan
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.LabStore
import com.lioravrahami.souschef.core.chef.WeightEstimate
import com.lioravrahami.souschef.core.chef.needsReading
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeSummary
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.KitchenUnits
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.data.db.AppDatabase
import com.lioravrahami.souschef.data.db.toRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** Single entry point for everything stored on the phone. */
class RecipeRepository(
    private val db: AppDatabase,
    /** The cook's cup, to translate limits when a recipe changes from cups to grams. */
    private val kitchen: () -> KitchenUnits = { KitchenUnits() },
) : LabStore {
    private val dao = db.dao()

    // ---------------------------------------------------------------- watching

    /** All recipes outside the trash, most recently used first. */
    val summaries: Flow<List<RecipeSummary>> =
        combine(dao.observeRecipes(), dao.observeRatedRuns()) { recipes, runs ->
            val byRecipe = runs.groupBy { it.recipeId }
            recipes.map { row ->
                val done = byRecipe[row.id].orEmpty()
                val scores = done.filter { it.counts() }.mapNotNull { it.overallScore }
                RecipeSummary(
                    recipe = row.toModel(),
                    runCount = done.size,
                    experimentCount = done.count { it.mode == TrialMode.EXPLORE.name || it.mode == TrialMode.AI.name },
                    bestScore = scores.maxOrNull(),
                    lastCookedAt = done.lastOrNull()?.cookedAt,
                    scores = scores,
                )
            }
        }

    val trash: Flow<List<Recipe>> = dao.observeTrash().map { rows -> rows.map { it.toModel() } }

    /**
     * Cooking sessions that are not over: still cooking, or cooked but not rated yet (`finishedAt` set). What lies in the trash is not
     * being cooked; it goes on when the recipe is brought back.
     */
    val openTrials: Flow<List<Trial>> = dao.observeOpenTrials().map { rows -> rows.map { it.toModel() } }

    val ingredients: Flow<List<IngredientFact>> = dao.observeIngredients().map { rows -> rows.map { it.toModel() } }

    /** Questions to Sous Chef without a (useful) answer: those that are on their way, and the last one about a recipe if it was lost. */
    val allErrands: Flow<List<Errand>> = dao.observeErrands().map { rows -> rows.map { it.toModel() } }

    /** Questions Sous Chef is thinking about right now. */
    val openErrands: Flow<List<Errand>> = allErrands.map { errands -> errands.filter { it.isOpen } }

    fun observe(recipeId: String): Flow<RecipeDetails?> = combine(
        dao.observeRecipe(recipeId), dao.observeVersions(recipeId), dao.observeTrials(recipeId), dao.observeNotes(recipeId),
    ) { recipe, versions, trials, notes ->
        recipe?.let { r ->
            RecipeDetails(r.toModel(), versions.map { it.toModel() }, trials.map { it.toModel() }, notes.map { it.toModel() })
        }
    }

    fun observeTrial(id: String): Flow<Trial?> = dao.observeTrial(id).map { it?.toModel() }

    suspend fun trial(id: String): Trial? = dao.trial(id)?.toModel()

    /** Built-in weights plus everything the cook or Sous Chef has added. */
    suspend fun pantry(): Pantry = Pantry(dao.ingredients().map { it.toModel() })

    // ---------------------------------------------------------------- the laboratory's view

    /** The whole recipe at one moment, never half of a change. */
    override suspend fun details(recipeId: String): RecipeDetails? = db.withTransaction {
        dao.recipe(recipeId)?.let { recipe ->
            RecipeDetails(
                recipe.toModel(),
                dao.versions(recipeId).map { it.toModel() },
                dao.trials(recipeId).map { it.toModel() },
                dao.notes(recipeId).map { it.toModel() },
            )
        }
    }

    override suspend fun recipes(): List<String> = dao.allRecipes().filter { it.deletedAt == null }.sortedByDescending { it.updatedAt }.map { it.id }

    override suspend fun unread(): List<String> = dao.allRecipes()
        .filter { it.deletedAt == null }
        .mapNotNull { details(it.id) }
        .filter { it.needsReading }
        .sortedByDescending { d -> d.doneTrials.maxOfOrNull { it.finishedAt ?: it.createdAt } ?: 0 }
        .map { it.recipe.id }

    /**
     * Reads the recipe, applies [change], puts the result in order and writes what is different, all in one transaction. Nothing is
     * ever deleted here: versions, runs and notes missing from the result simply stay as they are.
     */
    override suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails): RecipeDetails? {
        val cup = kitchen()
        return db.withTransaction {
            val old = details(recipeId) ?: return@withTransaction null
            val pantry = pantry()
            // The cook may open a recipe of the first app before anything else has looked at it.
            val new = Knobs.settle(change(if (isUntidy(old.recipe)) old.inShape(pantry) else old), AmountFormatter(pantry, cup))
            if (new == old) return@withTransaction old
            val recipe = if (isUse(old, new)) new.recipe.copy(updatedAt = System.currentTimeMillis()) else new.recipe
            if (recipe != old.recipe) dao.putRecipes(listOf(recipe.toRow()))
            dao.putVersions((new.versions - old.versions.toSet()).map { it.toRow() })
            dao.putTrials((new.trials - old.trials.toSet()).map { it.toRow() })
            dao.putNotes((new.labNotes - old.labNotes.toSet()).map { it.toRow() })
            new.copy(recipe = recipe)
        }
    }

    private fun isUntidy(recipe: Recipe) = recipe.currentVersionId == null

    private fun RecipeDetails.inShape(pantry: Pantry): RecipeDetails {
        val (recipe, versions) = Knobs.sync(recipe, versions, pantry)
        return copy(recipe = recipe, versions = versions)
    }

    /**
     * Whether the cook has done something with the recipe, so that it moves to the top of the list. What the app works out by itself
     * does not count, or the list would be in another order after every start.
     */
    private fun isUse(old: RecipeDetails, new: RecipeDetails): Boolean {
        fun words(recipe: Recipe) = listOf(recipe.name, recipe.notes, recipe.wishes, recipe.deletedAt)
        return words(new.recipe) != words(old.recipe) || new.doneTrials.size > old.doneTrials.size
    }

    private suspend fun moveToTop(recipeId: String) {
        dao.recipe(recipeId)?.let { dao.putRecipes(listOf(it.copy(updatedAt = System.currentTimeMillis()))) }
    }

    override suspend fun remember(weights: List<WeightEstimate>) = db.withTransaction {
        val known = dao.ingredients().associateBy { it.name }
        dao.putIngredients(
            weights.map { w ->
                val name = w.ingredient.trim().lowercase()
                // One recipe takes a cup of it and another one a piece: what is known of the one stays when the other is learned.
                IngredientFact(name, w.gramsPerCup?.div(CHART_CUP_ML) ?: known[name]?.gramsPerMl, w.gramsPerPiece ?: known[name]?.gramsPerPiece)
                // What the cook has weighed, or does not want to hear again, is never replaced by an estimate.
            }.filter { it.name.isNotEmpty() && known[it.name]?.measured != true }.map { it.toRow() },
        )
    }

    /** A weight without numbers, as if the cook had said so: it stays unknown in all recipes, whichever Sous Chef is asked about next. */
    override suspend fun forget(ingredient: String) = db.withTransaction {
        if (dao.ingredients().any { it.name == ingredient && !it.measured }) dao.putIngredients(listOf(IngredientFact(ingredient, measured = true).toRow()))
    }

    override suspend fun errands(): List<Errand> = dao.errands().map { it.toModel() }
    override suspend fun saveErrand(errand: Errand) = dao.putErrand(errand.toRow())
    override suspend fun removeErrand(errandId: String) = dao.deleteErrand(errandId)

    override suspend fun settle(errandId: String, recipeId: String, change: (RecipeDetails) -> RecipeDetails) = db.withTransaction {
        update(recipeId, change)
        removeErrand(errandId)
    }

    // ---------------------------------------------------------------- recipes

    /** Creates a recipe with its first version. */
    suspend fun create(name: String, steps: List<Step>, notes: String = "", wishes: String = ""): Recipe {
        val recipe = Recipe(name = name.trim(), notes = notes.trim(), wishes = wishes.trim())
        val version = RecipeVersion(recipeId = recipe.id, name = "Original", steps = steps)
        val (r, vs) = Knobs.sync(recipe, listOf(version), pantry())
        db.withTransaction {
            dao.putRecipes(listOf(r.toRow()))
            dao.putVersions(vs.map { it.toRow() })
        }
        return r
    }

    /** Brings recipes from the old app into today's shape. Returns the ids of those that needed it. */
    suspend fun tidyUp(): List<String> = dao.allRecipes().filter { it.currentVersionId == null }.map { it.id }.filter { id ->
        try {
            update(id) { it }?.recipe?.let(::isUntidy) == false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // One that is damaged must not keep the others from it.
            Log.e("SousChef", "Recipe not tidied up", e)
            false
        }
    }

    suspend fun moveToTrash(recipeId: String) = setDeleted(recipeId, System.currentTimeMillis())

    suspend fun restore(recipeId: String) = setDeleted(recipeId, null)

    private suspend fun setDeleted(recipeId: String, at: Long?) {
        update(recipeId) { it.copy(recipe = it.recipe.copy(deletedAt = at)) }
    }

    /** Deletes a recipe for good, with everything that belongs to it. */
    suspend fun deleteForever(recipeId: String) = db.withTransaction {
        errands().filter { it.recipeId == recipeId }.forEach { removeErrand(it.id) }
        dao.deleteNotes(recipeId)
        dao.deleteTrials(recipeId)
        dao.deleteVersions(recipeId)
        dao.deleteRecipe(recipeId)
    }

    // ---------------------------------------------------------------- runs

    /** Whoever begins to cook a recipe, or rates it, has used it. */
    suspend fun saveTrial(trial: Trial) = db.withTransaction {
        dao.putTrials(listOf(trial.toRow()))
        if (trial.status != TrialStatus.ABORTED) moveToTop(trial.recipeId)
    }

    /** Reads a run fresh, applies [change] and stores it. Null when the run is gone. */
    suspend fun updateTrial(id: String, change: (Trial) -> Trial): Trial? = db.withTransaction {
        val old = dao.trial(id)?.toModel() ?: return@withTransaction null
        val new = change(old)
        if (new != old) dao.putTrials(listOf(new.toRow()))
        if (new.status == TrialStatus.DONE && old.status != TrialStatus.DONE) moveToTop(new.recipeId)
        new
    }

    suspend fun deleteTrial(id: String) = dao.deleteTrial(id)

    // ---------------------------------------------------------------- ingredient weights

    suspend fun saveIngredient(fact: IngredientFact) =
        dao.putIngredients(listOf(fact.copy(name = fact.name.trim().lowercase()).toRow()))

    // ---------------------------------------------------------------- backup

    /** Everything (one recipe only when [recipeId] is given), ready to be written to a file. */
    suspend fun export(recipeId: String? = null): BackupFile = db.withTransaction {
        BackupFile(
            exportedAt = System.currentTimeMillis(),
            recipes = dao.allRecipes().filter { recipeId == null || it.id == recipeId }.map { it.toModel() },
            versions = dao.allVersions().filter { recipeId == null || it.recipeId == recipeId }.map { it.toModel() },
            trials = dao.allTrials().filter { recipeId == null || it.recipeId == recipeId }.map { it.toModel() },
            labNotes = dao.allNotes().filter { recipeId == null || it.recipeId == recipeId }.map { it.toModel() },
            ingredients = dao.ingredients().map { it.toModel() },
        )
    }

    suspend fun existing(): ExistingData = db.withTransaction {
        ExistingData(
            recipes = dao.allRecipes().map { it.toModel() },
            versionIds = dao.allVersions().mapTo(HashSet()) { it.id },
            trialIds = dao.allTrials().mapTo(HashSet()) { it.id },
            noteIds = dao.allNotes().mapTo(HashSet()) { it.id },
            ingredientNames = dao.ingredients().mapTo(HashSet()) { it.name },
        )
    }

    /** Adds everything of [plan] in one transaction. A recipe that gets another version learns to know its amounts. */
    suspend fun add(plan: ImportPlan) = db.withTransaction {
        dao.putRecipes(plan.recipes.map { it.toRow() })
        dao.putVersions(plan.versions.map { it.toRow() })
        dao.putTrials(plan.trials.map { it.toRow() })
        dao.putNotes(plan.labNotes.map { it.toRow() })
        dao.putIngredients(plan.ingredients.map { it.toRow() })
        val pantry = pantry()
        plan.versions.map { it.recipeId }.distinct().forEach { id -> update(id) { it.inShape(pantry) } }
    }

    companion object {
        /** Weight charts (and the AI's estimates) are per US cup. */
        const val CHART_CUP_ML = 236.6

        /** The numbers a version is cooked with normally. */
        fun RecipeVersion.usualValues(): List<Double> = RecipeText.values(steps)
    }
}
