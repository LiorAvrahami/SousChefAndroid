package com.lioravrahami.souschef

import android.content.Context

/**
 * On a phone the provider that lends files to other apps starts together with the app. In tests nobody starts it, and it would
 * still look for files in the folder of the test before.
 */
fun startFileProvider(context: Context) {
    context.contentResolver.acquireContentProviderClient("${context.packageName}.files")!!.close()
}
