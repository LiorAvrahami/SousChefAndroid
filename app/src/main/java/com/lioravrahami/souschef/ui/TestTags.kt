package com.lioravrahami.souschef.ui

/** Stable names of controls for automated tests (`Modifier.testTag`). The cook never sees them. */
object TestTags {
    const val TAB_COOK = "tab_cook"
    const val TAB_WORKSHOP = "tab_workshop"

    /** A recipe card in the Cook tab: tapping it starts cooking. */
    const val COOK_RECIPE = "cook_recipe"

    /** The flask button of a recipe card: start an experiment. */
    const val COOK_EXPERIMENT = "cook_experiment"

    /** START on the "get ready" page. */
    const val START = "start"

    /** The giant button of a cooking page (next / start timer / stop alarm / done). */
    const val COOK_NEXT = "cook_next"
    const val COOK_BACK = "cook_back"
    const val COOK_OVERVIEW = "cook_overview"

    /** The countdown text of a wait page. */
    const val COUNTDOWN = "countdown"
    const val WAIT_SKIP = "wait_skip"

    const val RATE_SCORE = "rate_score"
    const val RATE_COMMENT = "rate_comment"
    const val RATE_SAVE = "rate_save"

    const val WORKSHOP_RECIPE = "workshop_recipe"
    const val NEW_RECIPE = "new_recipe"

    /** The scores of all runs; a tap opens the nearest run. */
    const val SCORE_CHART = "score_chart"

    /** The switch of an amount: may experiments change it? */
    const val TWEAK_SWITCH = "tweak_switch"
    const val WISHES = "wishes"

    const val EDITOR_NAME = "editor_name"

    /** The text field of a step card; the one being written on has the focus. */
    const val EDITOR_STEP = "editor_step"
    const val EDITOR_NEW_STEP = "editor_new_step"
    const val EDITOR_ADD_WAIT = "editor_add_wait"
    const val EDITOR_SAVE = "editor_save"
    const val DIAL = "dial"

    /** Takes over the time of the dial. */
    const val DIAL_DONE = "dial_done"
}
