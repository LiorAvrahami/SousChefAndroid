package com.lioravrahami.souschef.data.settings

import android.content.Context
import android.content.SharedPreferences
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.units.KitchenUnits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Who does the thinking behind the scenes. */
enum class BrainKind {
    /** The cook's own Claude plan, through a saved Claude Code task. */
    CLAUDE,

    /** Any model on OpenRouter, paid per use with an API key. */
    OPENROUTER,

    /** No AI: the optimizer works alone. */
    OFF,
}

/** Everything the cook can choose. Immutable; [AppSettings.now] always holds the current one. */
data class Choices(
    val boldness: Boldness = Boldness.BALANCED,
    val cupMl: Double = 240.0,
    val keepScreenOn: Boolean = true,
    val readAloud: Boolean = false,
    /** How long an alarm rings before it gives up. */
    val alarmMinutes: Int = 10,
    val brain: BrainKind = BrainKind.CLAUDE,
    val claude: ClaudeTaskLink? = null,
    val openRouterKey: String = "",
    /** "auto:cheap", "auto:smart", "auto:best" or a model id. */
    val openRouterModel: String = "auto:cheap",
) {
    val kitchen: KitchenUnits get() = KitchenUnits(cupMl)

    /** Whether the chosen AI is ready to be asked. */
    val brainConnected: Boolean
        get() = when (brain) {
            BrainKind.CLAUDE -> claude != null
            BrainKind.OPENROUTER -> openRouterKey.isNotBlank()
            BrainKind.OFF -> false
        }

    /** Without the key: safe for logs. */
    override fun toString(): String = "Choices($brain, connected: $brainConnected, $openRouterModel, $boldness, $cupMl ml)"
}

/**
 * User settings. Plain values live in SharedPreferences (part of Android's backup), keys and tokens encrypted
 * in the device-bound [SecretStore]. Writes are synchronous on purpose: they are tiny and rare, and an
 * asynchronous write can be lost when the process dies right after it.
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)
    private val state = MutableStateFlow(read())

    val choices: StateFlow<Choices> = state.asStateFlow()

    val now: Choices get() = state.value

    fun change(block: (Choices) -> Choices) {
        val old = state.value
        val new = block(old)
        if (new == old) return
        prefs.edit().write(new).commit()
        if (new.claude != old.claude) {
            secrets.put(CLAUDE_URL, new.claude?.fireUrl.orEmpty())
            secrets.put(CLAUDE_TOKEN, new.claude?.token.orEmpty())
        }
        if (new.openRouterKey != old.openRouterKey) secrets.put(OPENROUTER_KEY, new.openRouterKey)
        state.value = read()
    }

    /** What is known so far of the link to the cook's Claude. */
    fun knownOfClaude() = ClaudeTaskLink.Found(
        fireUrl = secrets.get(CLAUDE_URL)?.takeIf { it.isNotBlank() },
        token = secrets.get(CLAUDE_TOKEN)?.takeIf { it.isNotBlank() },
    )

    /**
     * Keeps exactly this of the link to the cook's Claude, encrypted. The address and the token are copied from a web page one after
     * the other, and Android may close the app in between. With both of them [Choices.claude] is there; with none it is forgotten.
     */
    fun keepOfClaude(known: ClaudeTaskLink.Found) {
        secrets.put(CLAUDE_URL, known.fireUrl.orEmpty())
        secrets.put(CLAUDE_TOKEN, known.token.orEmpty())
        state.value = read()
    }

    private fun read(): Choices {
        val defaults = Choices()
        val url = secrets.get(CLAUDE_URL).orEmpty()
        val token = secrets.get(CLAUDE_TOKEN).orEmpty()
        val openRouterKey = secrets.get(OPENROUTER_KEY).orEmpty()
        return Choices(
            boldness = Boldness.entries.firstOrNull { it.name == prefs.getString(BOLDNESS, null) } ?: boldnessOfTheFirstApp() ?: defaults.boldness,
            cupMl = prefs.getFloat(CUP_ML, defaults.cupMl.toFloat()).toDouble(),
            keepScreenOn = prefs.getBoolean(KEEP_SCREEN_ON, defaults.keepScreenOn),
            readAloud = prefs.getBoolean(READ_ALOUD, defaults.readAloud),
            alarmMinutes = prefs.getInt(ALARM_MINUTES, alarmOfTheFirstApp() ?: defaults.alarmMinutes),
            brain = BrainKind.entries.firstOrNull { it.name == prefs.getString(BRAIN, null) }
                // Whoever already used an OpenRouter key keeps using it.
                ?: if (openRouterKey.isNotBlank()) BrainKind.OPENROUTER else defaults.brain,
            claude = if (url.isNotBlank() && token.isNotBlank()) ClaudeTaskLink(url, token) else null,
            openRouterKey = openRouterKey,
            openRouterModel = listOf(OPENROUTER_MODEL, FIRST_APP_MODEL)
                .firstNotNullOfOrNull { key -> prefs.getString(key, null)?.takeIf { it.isNotBlank() } }
                ?: defaults.openRouterModel,
        )
    }

    // What the cook had chosen in the first app counts until they choose something here: then all of it is written down in the new words.

    /** It had a slider from 2 to 50 %, by how much an experiment changes an amount; untouched it stood at 15 %. */
    private fun boldnessOfTheFirstApp(): Boldness? {
        if (!prefs.contains(FIRST_APP_BOLDNESS)) return null
        val change = prefs.getFloat(FIRST_APP_BOLDNESS, 0f)
        return if (change < 0.1f) Boldness.CAREFUL else if (change > 0.3f) Boldness.BOLD else Boldness.BALANCED
    }

    /** It counted seconds. An alarm that rings a little longer is better than one that is too short. */
    private fun alarmOfTheFirstApp(): Int? {
        if (!prefs.contains(FIRST_APP_ALARM_SECONDS)) return null
        return ((prefs.getInt(FIRST_APP_ALARM_SECONDS, 0) + 59) / 60).coerceIn(1, 60)
    }

    private fun SharedPreferences.Editor.write(c: Choices) = this
        .putString(BOLDNESS, c.boldness.name)
        .putFloat(CUP_ML, c.cupMl.toFloat())
        .putBoolean(KEEP_SCREEN_ON, c.keepScreenOn)
        .putBoolean(READ_ALOUD, c.readAloud)
        .putInt(ALARM_MINUTES, c.alarmMinutes.coerceIn(1, 60))
        .putString(BRAIN, c.brain.name)
        .putString(OPENROUTER_MODEL, c.openRouterModel.trim())

    /** Small remembered facts that are not choices (e.g. which AI model was picked automatically). */
    fun memo(key: String): String? = prefs.getString("memo_$key", null)

    fun memo(key: String, value: String?) {
        prefs.edit().putString("memo_$key", value).apply()
    }

    companion object {
        const val PREFS_NAME = "souschef_settings"
        private const val BOLDNESS = "experiment_boldness"
        private const val CUP_ML = "cup_ml"
        private const val KEEP_SCREEN_ON = "keep_screen_on"
        private const val READ_ALOUD = "read_aloud"
        private const val ALARM_MINUTES = "alarm_minutes"
        private const val BRAIN = "brain"
        private const val OPENROUTER_MODEL = "openrouter_choice"
        private const val OPENROUTER_KEY = "openrouter_api_key"
        private const val FIRST_APP_BOLDNESS = "boldness"
        private const val FIRST_APP_ALARM_SECONDS = "alarm_max_seconds"
        private const val FIRST_APP_MODEL = "openrouter_model"
        private const val CLAUDE_URL = "claude_fire_url"
        private const val CLAUDE_TOKEN = "claude_fire_token"
    }
}
