package com.lioravrahami.souschef

import androidx.compose.ui.test.junit4.ComposeTestRule

/**
 * Also lets the main thread go on, which Robolectric only does when it is asked to. Planning an experiment takes seconds, on a
 * busy machine many of them.
 */
fun ComposeTestRule.patientlyWaitUntil(condition: () -> Boolean) = waitUntil(90_000) {
    waitForIdle()
    condition()
}
