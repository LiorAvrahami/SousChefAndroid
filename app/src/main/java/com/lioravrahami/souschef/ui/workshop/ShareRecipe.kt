package com.lioravrahami.souschef.ui.workshop

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import java.io.File

/** Hands a recipe file to the app the cook picks, and only that one file. */
class SharedRecipes : FileProvider() {
    companion object {
        private const val FOLDER = "shared/recipe"
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Writes [content] to a file named after the recipe. Older files go, but not those an e-mail may still be waiting to send. */
        fun write(context: Context, recipeName: String, content: String): Uri {
            val folder = File(context.cacheDir, FOLDER).apply { mkdirs() }
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - DAY_MS }?.forEach { it.delete() }
            val file = File(folder, fileName(recipeName)).apply { writeText(content) }
            return FileProvider.getUriForFile(context, "${context.packageName}.recipes", file)
        }

        /** "Grandma's cake.json": every letter of every language may stay, everything a file system could trip over goes. */
        internal fun fileName(recipeName: String): String {
            val safe = recipeName.map { if (it.isLetterOrDigit() || it in " -'&()") it else ' ' }.joinToString("")
            return safe.replace(Regex(" +"), " ").trim().take(60).trim().ifEmpty { "Recipe" } + ".json"
        }
    }
}

/** The system's "share with ..." for a text. */
internal fun shareTextIntent(name: String, text: String): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, name).putExtra(Intent.EXTRA_TEXT, text),
    null,
)

/** The system's "share with ..." for a recipe file. */
internal fun shareFileIntent(name: String, file: Uri): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND)
        .setType("application/json")
        .putExtra(Intent.EXTRA_SUBJECT, name)
        .putExtra(Intent.EXTRA_STREAM, file)
        .apply { clipData = ClipData.newRawUri(name, file) }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    null,
)

/** A recipe as people write it: what is needed, in grams and in cups, then the steps. It can be pasted into this app again. */
internal fun plainRecipe(name: String, steps: List<Step>, notes: String, formatter: AmountFormatter): String {
    val amounts = RecipeText.amounts(steps)
    val method = steps.mapIndexed { i, step -> sentence(step, i, amounts, formatter).trim() }.filter { it.isNotEmpty() }
    val needed = CookPlanner.plan(steps, formatter = formatter).gather.map { card ->
        "- ${card.name}: ${card.view.primary}" + card.view.secondary?.let { " ($it)" }.orEmpty()
    }
    val hebrew = isHebrew(name + method.joinToString(""))
    return buildString {
        appendLine(name)
        if (needed.isNotEmpty()) {
            appendLine().appendLine(if (hebrew) "מצרכים" else "Ingredients")
            needed.forEach(::appendLine)
        }
        appendLine().appendLine(if (hebrew) "אופן ההכנה" else "Method")
        method.forEachIndexed { i, step -> appendLine("${i + 1}. $step") }
        if (notes.isNotBlank()) appendLine().appendLine(notes.trim())
    }.trim()
}

private fun isHebrew(text: String) = text.count { it in HEBREW } > text.count { it in 'a'..'z' || it in 'A'..'Z' }

private val HEBREW = '\u05D0'..'\u05EA'

/** "Add 1¾ cups water", with every amount the way the app shows it. Hebrew units stay as they were written. */
private fun sentence(step: Step, stepIndex: Int, amounts: List<Amount>, formatter: AmountFormatter): String {
    if (step !is Step.Text) return RecipeText.plain(step, stepIndex, amounts)
    return amounts.filter { it.stepIndex == stepIndex }.asReversed().fold(step.text) { text, amount ->
        val written = if (amount.unit.any { it in HEBREW }) "${AmountFormatter.number(amount.value)} ${amount.unit}"
        else formatter.view(amount.value, amount.unit, amount.name).written
        amount.span?.let { text.replaceRange(it, written) } ?: text
    }
}
