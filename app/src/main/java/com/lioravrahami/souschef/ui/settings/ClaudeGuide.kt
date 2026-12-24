package com.lioravrahami.souschef.ui.settings

import com.lioravrahami.souschef.core.chef.AnswerBox
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.data.settings.AppSettings

/** Where the cook's Claude tasks live. The page cannot be opened filled in, so the guide says what to press there. */
internal const val CLAUDE_TASKS_URL = "https://claude.ai/code/routines"

/**
 * The pages of the guide to the cook's own Claude, one thing to do on each, in the order they come up. The names of the buttons
 * on claude.ai come from
 * https://code.claude.com/docs/en/routines (December 2026).
 */
internal enum class GuidePage(val step: Int) {
    /** Open the page in the browser. */
    OPEN(1),

    /** Is the task there already? */
    LOOK(1),

    /** A new task: its name and its instructions. */
    WRITE(2),

    /** What starts it, and the repository it needs. */
    CHOOSE(2),

    /** Fetch the token: of a task that was just made ... */
    TOKEN_OF_NEW(3),

    /** ... or of one that was there already. */
    TOKEN(3),
    ADDRESS_OF_NEW(4),
    ADDRESS(4),

    /** Everything is there: try it. */
    HELLO(5);

    val previous: GuidePage?
        get() = when (this) {
            OPEN -> null
            LOOK -> OPEN
            WRITE, TOKEN -> LOOK
            CHOOSE -> WRITE
            TOKEN_OF_NEW -> CHOOSE
            ADDRESS_OF_NEW -> TOKEN_OF_NEW
            ADDRESS -> TOKEN
            HELLO -> ADDRESS
        }

    /** The page that follows when everything on this one is done; [LOOK] asks a question instead. */
    val next: GuidePage
        get() = when (this) {
            OPEN, LOOK -> LOOK
            WRITE -> CHOOSE
            CHOOSE -> TOKEN_OF_NEW
            TOKEN_OF_NEW -> ADDRESS_OF_NEW
            TOKEN -> ADDRESS
            ADDRESS_OF_NEW, ADDRESS, HELLO -> HELLO
        }

    /** Where to go on once this is [known]: to the first thing that is still missing. */
    fun goOn(known: ClaudeTaskLink.Found): GuidePage {
        val isNew = this == TOKEN_OF_NEW || this == ADDRESS_OF_NEW
        return when {
            step < TOKEN.step -> this
            known.token == null -> if (isNew) TOKEN_OF_NEW else TOKEN
            known.fireUrl == null -> if (isNew) ADDRESS_OF_NEW else ADDRESS
            else -> HELLO
        }
    }

    companion object {
        const val STEPS = 5
    }
}

/** The page the cook has reached; null = not begun, or finished. Survives everything: fetching the token means leaving the app. */
internal var AppSettings.guidePage: GuidePage?
    get() = memo("claude_guide")?.let { name -> GuidePage.entries.firstOrNull { it.name == name } }?.goOn(knownOfClaude())
    set(value) = memo("claude_guide", value?.name)

internal val NOTHING_KNOWN = ClaudeTaskLink.Found(null, null)

/** What is known after [found] was pasted. A token fits one task only: with another address the old one is worthless. */
internal fun ClaudeTaskLink.Found.with(found: ClaudeTaskLink.Found) = ClaudeTaskLink.Found(
    fireUrl = found.fireUrl ?: fireUrl,
    token = found.token ?: token.takeIf { fireUrl == null || found.fireUrl == null || found.fireUrl == fireUrl },
)

/** Why a paste did not help, or not fully. */
internal enum class PasteHint {
    /** The clipboard is empty. */
    EMPTY,

    /** It still holds the text the app has put there. */
    OWN_TEXT,

    /** It holds something else. */
    SOMETHING_ELSE,

    /** That was the other half: welcome, but this one is still missing. */
    OTHER_HALF,

    /** The phone's safe refused to take it. */
    NOT_KEPT,
}

/** What a page of the guide says. `*Words between stars*` are what to look for on claude.ai. */
internal class GuideText(val title: String, val points: List<String>)

internal val GuidePage.words: GuideText
    get() = when (this) {
        GuidePage.OPEN -> GuideText(
            "Open your Claude tasks",
            listOf(
                "claude.ai opens in your browser. Sign in if it asks.",
                "You see a list of tasks. It may be empty.",
                "Then come back here.",
            ),
        )
        GuidePage.LOOK -> GuideText("Is “$TASK_NAME” in the list?", emptyList())
        GuidePage.WRITE -> GuideText(
            "Start a new task",
            listOf(
                "Press *New task* or *New*. If it asks, choose *Set up manually*.",
                "Name it *$TASK_NAME*.",
                "Paste $MY_TEXT into the big box below.",
            ),
        )
        GuidePage.CHOOSE -> GuideText(
            "Three more settings",
            listOf(
                "*Trigger*: choose *API*.",
                "*Repository*: choose *$REPOSITORY*.",
                "*Connectors*, under *Advanced settings*: remove them all. I need none.",
            ),
        )
        GuidePage.TOKEN_OF_NEW -> GuideText(
            "Bring me the token",
            listOf(
                "Press *Create*.",
                "A window shows the token, only this once. Copy it.",
            ),
        )
        GuidePage.TOKEN -> GuideText(
            "Bring me the token",
            listOf(
                "Open *$TASK_NAME*, press the menu next to its name, then *Edit*.",
                "If you made it a while ago: put $MY_TEXT into the big box again, in place of the old one.",
                "*Repository*: if there is none, choose *$REPOSITORY*.",
                "In the row *Trigger* press *API*, or *+* and then *API*.",
                "Press *Generate token* or *Regenerate*. Copy the token.",
            ),
        )
        GuidePage.ADDRESS_OF_NEW -> GuideText(
            "Now the address",
            listOf(
                "Close the window with the token.",
                "Press the menu next to the task's name, then *Edit*.",
                "In the row *Trigger* press *API*. Copy the *Fire URL*.",
            ),
        )
        GuidePage.ADDRESS -> GuideText(
            "Now the address",
            listOf(
                "Close the window with the token.",
                "Next to the token you find the *Fire URL*. Copy it.",
                "Press *Save changes*.",
            ),
        )
        GuidePage.HELLO -> GuideText("That's everything!", emptyList())
    }

internal const val TASK_NAME = "Sous Chef brain"

/** What the guide calls the instructions for the task. */
internal const val MY_TEXT = "my text"

/** The task hands its answers back through this repository. */
internal val REPOSITORY = AnswerBox().repository

/** What to tell a cook whose paste on [page] did not bring what it asks for. */
internal fun PasteHint.on(page: GuidePage): String {
    val wanted = if (page.step == GuidePage.TOKEN.step) "token" else "address"
    return when (this) {
        PasteHint.EMPTY -> "Nothing has been copied yet."
        PasteHint.OWN_TEXT -> "That is still my own text. Copy the $wanted on claude.ai first."
        PasteHint.SOMETHING_ELSE ->
            if (wanted == "token") "That is not the token: it begins with “sk-ant”." else "That is not the address: it begins with “https://api”."
        PasteHint.OTHER_HALF -> if (wanted == "token") "Got the address! Now the token." else "Got the token! Now the address."
        PasteHint.NOT_KEPT -> "Your phone did not want to store it. Please try again."
    }
}
