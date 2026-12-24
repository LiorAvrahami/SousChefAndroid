package com.lioravrahami.souschef.timer

import android.util.Log

internal const val TAG = "SousChefTimer"

/**
 * Does one part of an alarm. Phones refuse the strangest things (another volume, one alarm too many, a sound that has just
 * been deleted), and no such refusal may keep the other parts from doing their job.
 */
internal inline fun attempt(what: String, part: () -> Unit) {
    try {
        part()
    } catch (e: RuntimeException) {
        Log.e(TAG, "Could not $what", e)
    }
}
