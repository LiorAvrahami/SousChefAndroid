package com.lioravrahami.souschef

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.lioravrahami.souschef.ui.theme.SousChefTheme

/** Pictures of screens, written to app/build/shots/<name>.png for people (and AIs) to look at. */
object Shots {
    /** A Pixel-sized phone in portrait. Use as `@Config(qualifiers = Shots.PHONE)`. */
    const val PHONE = "w411dp-h914dp-xhdpi"

    /** A small phone, where big things get tight. */
    const val SMALL_PHONE = "w360dp-h640dp-xhdpi"
    const val PHONE_DARK = "w411dp-h914dp-night-xhdpi"

    /** Leaning against the kitchen wall. */
    const val LYING_PHONE = "w740dp-h360dp-land-xhdpi"

    fun save(rule: AndroidComposeTestRule<*, *>, name: String) {
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/shots/$name.png")
    }
}

/** Shows [content] in the app's theme. */
fun AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>.show(content: @Composable () -> Unit) {
    setContent { SousChefTheme { content() } }
}
