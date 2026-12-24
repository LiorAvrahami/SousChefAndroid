package com.lioravrahami.souschef.ui.workshop

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.show
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** The three tabs of a recipe from top to bottom, on a phone as tall as a tower: only to be looked at. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h2700dp-xhdpi")
class WorkshopPagesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val nothing = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(RecipeActions::class.java)) { _, _, _ -> } as RecipeActions

    @Test
    fun allTabs() {
        val tweaks = WorkshopSamples.tweaks.let { it.copy(tweaks = it.tweaks + WorkshopSamples.oliveOil) }
        rule.show { RecipePages(WorkshopSamples.riceRecipe.copy(tweaks = tweaks), AmountFormatter(), nothing, onBack = {}) }
        Shots.save(rule, "workshop-page-experiments")
        rule.onNodeWithText("Tweaks").performClick()
        Shots.save(rule, "workshop-page-tweaks")
        rule.onNodeWithText("Recipe").performClick()
        Shots.save(rule, "workshop-page-recipe")
    }
}
