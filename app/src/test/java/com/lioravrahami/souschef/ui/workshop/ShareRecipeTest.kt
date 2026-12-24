package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRecipeTest {
    private val rice = listOf(
        Step.Text("Put 1[cups] rice into a bowl"), Step.Text("Add 1.75[cups] water"), Step.Text("Add 3[shakes] of salt"),
        Step.Wait("Microwave", 900), Step.Text("Fluff it with a fork"),
    )

    @Test
    fun aSharedRecipeReadsWellAndCanBePastedAgain() {
        val text = plainRecipe("Microwaved Rice", rice, "Enough for two.", AmountFormatter())
        assertTrue(text, text.startsWith("Microwaved Rice\n\nIngredients\n- rice: "))
        assertTrue(text, "- water: 420 g (1¾ cups)" in text)
        assertTrue(text, "- salt: 3 shakes\n" in text)
        assertTrue(text, "\n\nMethod\n1. Put 1 cup rice into a bowl\n2. Add 1¾ cups water\n" in text)
        assertTrue(text, text.endsWith("\n\nEnough for two."))
        assertTrue("no brackets for the reader", '[' !in text)

        val pasted = RecipeText.parsePasted(plainRecipe("Microwaved Rice", rice, "", AmountFormatter()))
        assertEquals("Microwaved Rice", pasted.name)
        val same = CookPlanner.plan(pasted.steps)
        assertEquals(CookPlanner.plan(rice).gather, same.gather)
        assertEquals("the timer as well", listOf(900), same.pages.filterIsInstance<CookPage.Wait>().map { it.seconds })
    }

    @Test
    fun aHebrewRecipeStaysHebrew() {
        val text = plainRecipe("חלה", listOf(Step.Text("מערבבים 500[גרם] קמח עם 7[גרם] שמרים"), Step.Text("אופים 30[דקות]")), "", AmountFormatter())
        assertTrue(text, "\nמצרכים\n" in text && "\nאופן ההכנה\n" in text)
    }

    @Test
    fun fileNamesAreHarmlessInEveryLanguage() {
        assertEquals("Grandma's cake (half).json", SharedRecipes.fileName("Grandma's cake (half)"))
        assertEquals("חלה לשבת.json", SharedRecipes.fileName("חלה לשבת"))
        assertEquals("etc passwd.json", SharedRecipes.fileName("../etc/passwd"))
        assertEquals("Recipe.json", SharedRecipes.fileName(" ?? "))
        assertTrue(SharedRecipes.fileName("x".repeat(300)).length < 80)
    }
}
