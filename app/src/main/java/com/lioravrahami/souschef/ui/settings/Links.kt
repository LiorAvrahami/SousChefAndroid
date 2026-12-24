package com.lioravrahami.souschef.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens a page in the browser, even if another app would like to have it: the Claude app claims the addresses of claude.ai,
 * but it has no page for tasks. False when the phone has nothing to open it with.
 */
internal fun Context.openInBrowser(url: String): Boolean {
    val anyPage = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    val page = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    page.selector = anyPage
    return start(page) || open(url)
}

/** Opens a page in whatever app likes to have it. */
internal fun Context.open(url: String): Boolean = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** Brings the browser back as it was left. Opening the page anew would lose a form that is half filled in. */
internal fun Context.returnToBrowser(): Boolean =
    start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))

internal fun Context.start(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    false // some phones lock away parts of their settings
}

internal fun Context.copyToClipboard(label: String, text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))

/** What was copied last. Android tells the cook that the app has looked, so call this only when they press "Paste". */
internal fun Context.clipboardText(): String {
    val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return ""
    return (0 until clip.itemCount).joinToString("\n") { clip.getItemAt(it).coerceToText(this) }
}
