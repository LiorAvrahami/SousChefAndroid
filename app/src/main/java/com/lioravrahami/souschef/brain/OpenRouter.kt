package com.lioravrahami.souschef.brain

import com.lioravrahami.souschef.core.chef.ModelMemory
import com.lioravrahami.souschef.core.chef.ModelTier
import com.lioravrahami.souschef.core.chef.OpenRouterClient
import com.lioravrahami.souschef.core.chef.Remembered
import com.lioravrahami.souschef.data.settings.AppSettings

/** The OpenRouter client with the cook's key, model choice, and a memory for automatically chosen models. */
internal fun openRouterClient(settings: AppSettings) = OpenRouterClient(
    apiKey = { settings.now.openRouterKey },
    choice = { settings.now.openRouterModel },
    memory = object : ModelMemory {
        override fun load(tier: ModelTier): Remembered? {
            val (time, id) = settings.memo(tier.setting)?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return null
            return Remembered(id, time.toLongOrNull() ?: return null)
        }

        override fun save(tier: ModelTier, remembered: Remembered) = settings.memo(tier.setting, "${remembered.time} ${remembered.id}")
    },
)
