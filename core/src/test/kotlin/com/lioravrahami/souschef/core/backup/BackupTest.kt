package com.lioravrahami.souschef.core.backup

import com.lioravrahami.souschef.core.chef.matter
import com.lioravrahami.souschef.core.chef.needsReading
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.IngredientFact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val file: BackupFile = run {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "r1", name = "Rice", wishes = "fluffy", createdAt = 1),
            listOf(RecipeVersion(id = "v1", recipeId = "r1", name = "Original", steps = listOf(Step.Text("Add 1.75[cups] water"), Step.Wait("Microwave", 900)), createdAt = 1)),
        )
        BackupFile(
            exportedAt = 5,
            recipes = listOf(recipe),
            versions = versions,
            trials = listOf(
                Trial("t1", "r1", "v1", listOf(2.0, 840.0), TrialStatus.DONE, TrialMode.EXPLORE, 2, 3, 8.5, mapOf("moisture" to 1.0), "good", extra = TrialExtra(trust = 0.5)),
                Trial("t2", "r1", "v1", listOf(2.0, 840.0), TrialStatus.IN_PROGRESS, TrialMode.BEST, 4),
            ),
            labNotes = listOf(LabNote("n1", "r1", "t1", 4, DecidedBy.CHEF, "Hello")),
            ingredients = listOf(IngredientFact("soup powder", 0.8, measured = true)),
        )
    }

    @Test
    fun everythingComesBack() {
        val plan = BackupCodec.planImport(BackupCodec.encode(file), ExistingData())
        assertEquals(file.recipes, plan.recipes)
        assertEquals(file.versions, plan.versions)
        assertEquals(file.trials[0], plan.trials[0])
        assertEquals("a running session cannot move to another phone", TrialStatus.ABORTED, plan.trials[1].status)
        assertEquals(file.labNotes, plan.labNotes)
        assertEquals(file.ingredients, plan.ingredients)
    }

    /** The questions stay on the old phone. Whatever went wrong there must not keep Sous Chef from reading the comments here. */
    @Test
    fun anotherPhoneMayAskSousChefOnceMore() {
        val given = RecipeDetails(file.recipes.single(), file.versions, file.trials)
        val gaveUp = given.recipe.copy(brain = given.brain.copy(setAside = given.matter()))
        assertFalse(given.copy(recipe = gaveUp).needsReading)
        val recipe = BackupCodec.planImport(BackupCodec.encode(file.copy(recipes = listOf(gaveUp))), ExistingData()).recipes.single()
        assertTrue(given.copy(recipe = recipe).needsReading)
    }

    @Test
    fun importingTwiceAddsNothing() {
        val existing = ExistingData(file.recipes, setOf("v1"), setOf("t1", "t2"), setOf("n1"), setOf("soup powder"))
        val plan = BackupCodec.planImport(BackupCodec.encode(file), existing)
        assertTrue(plan.recipes.isEmpty() && plan.versions.isEmpty() && plan.trials.isEmpty() && plan.labNotes.isEmpty() && plan.ingredients.isEmpty())
        assertEquals(1, plan.recipesSkipped)
    }

    /** Written by the first Android app; must stay readable forever. */
    @Test
    fun readsBackupsOfTheFirstApp() {
        val old = """{"format":"souschef-android","formatVersion":1,"exportedAt":1,
            "recipes":[{"id":"r","name":"Old rice","createdAt":1,"updatedAt":1,"deletedAt":null,"customAxes":[{"id":"crunch","lowLabel":"Soggy","highLabel":"Hard"}],"notes":"n"}],
            "versions":[{"id":"v","recipeId":"r","name":"v1","steps":[{"type":"text","text":"Add 1.75[cups] water and 3[shakes] of salt","locked":[1]},{"type":"wait","label":"Microwave","seconds":900,"locked":false}],"parentVersionId":null,"createdAt":1,"archived":false,"origin":"MANUAL","note":""}],
            "trials":[{"id":"t","recipeId":"r","versionId":"v","values":[2.0,3.0,840.0],"status":"DONE","mode":"EXPLORE","createdAt":1,"finishedAt":2,"overallScore":8.5,"axes":{"moisture":1.0},"notes":"wet","rationale":"","currentStep":0,"timerStepIndex":null,"timerEndAt":null,"timerStartedAt":null}]}"""
        val plan = BackupCodec.planImport(old, ExistingData())
        val recipe = plan.recipes.single()
        assertEquals("v", recipe.currentVersionId)
        assertEquals("the old lock became a fixed knob", false, recipe.brain.knobs.first { it.id == "salt" }.tuning)
        assertEquals(listOf(2.0, 3.0, 840.0), plan.trials.single().values)
        assertEquals(1, recipe.customAxes.size)
    }

    /** First an older backup, then a newer one: what comes in has to know which water is meant. */
    @Test
    fun aFurtherVersionOfAKnownRecipeIsRecognised() {
        fun version(id: String, at: Long, text: String) =
            """{"id":"$id","recipeId":"r","name":"$id","steps":[{"type":"text","text":"$text","locked":[]}],"parentVersionId":null,"createdAt":$at,"archived":false,"origin":"MANUAL","note":""}"""
        fun file(vararg versions: String) =
            """{"format":"souschef-android","formatVersion":1,"exportedAt":1,"recipes":[{"id":"r","name":"Rice","createdAt":1,"updatedAt":1,"deletedAt":null,"customAxes":[],"notes":""}],"versions":[${versions.joinToString(",")}],"trials":[]}"""
        val first = version("v1", 1, "Add 400[g] water to 200[g] rice")
        val older = BackupCodec.planImport(file(first), ExistingData())
        val newer = BackupCodec.planImport(file(first, version("v2", 2, "Add 420[g] lukewarm water and 1[tsp] oil to 200[g] rice")), ExistingData(older.recipes, setOf("v1")))
        assertEquals("the recipe itself is here already", emptyList<Recipe>(), newer.recipes)
        assertEquals(listOf("water", "oil", "rice"), RecipeText.amounts(newer.versions.single().steps).map { it.knobId })
    }

    /** The very first web app's file format. */
    @Test
    fun readsTheOriginalWebApp() {
        val web = """[{"name":"Microwaved Rice","versions":[{"BaseRecipe":["1[cups] rice","1.75[cups] water","15[minuets] in the microwave"],
            "Trials":[{},{"rating":7,"freeText":"a bit dry","TrialSteps":["1[cups] rice","2[cups] water","15[minuets] in the microwave"]}]}]}]"""
        val plan = BackupCodec.planImport(web, ExistingData(), now = 1000)
        assertEquals("Microwaved Rice", plan.recipes.single().name)
        assertEquals(listOf("rice", "water", "microwave_time"), RecipeText.amounts(plan.versions.single().steps).map { it.knobId })
        val run = plan.trials.single()
        assertEquals(listOf(1.0, 2.0, 15.0), run.values)
        assertEquals(7.0, run.overallScore!!, 0.0)
        assertEquals("a bit dry", run.notes)
        assertNotNull(run.finishedAt)
        assertEquals("a recipe of that name is not added twice", 0, BackupCodec.planImport(web, ExistingData(plan.recipes)).recipes.size)
    }

    @Test
    fun otherFilesAreRefusedWithAReason() {
        listOf("", "hello", "{}", "[1,2]", """{"format":"something else"}""", """{"format":"souschef-android","recipes":5}""").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { BackupCodec.planImport(it, ExistingData()) }
        }
    }
}
