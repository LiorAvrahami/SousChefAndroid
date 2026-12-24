# Sous Chef's brain: your own Claude

The app can use your Claude subscription (Pro or Max) to read your comments and manage the experiments. It never logs in to
Claude and never sees your password. Instead you create one saved task in Claude Code that only the app can start. The app
leads you through it (Workshop → Settings → Sous Chef's brain); this is the same on one page. The buttons of claude.ai are described in
[its documentation](https://code.claude.com/docs/en/routines).

**A new task**

1. Open <https://claude.ai/code/routines> and press **New task**. If it asks, choose **Set up manually**.
2. Name it "Sous Chef brain". Prompt: the text of [TASK.md](TASK.md) (the app has a copy button). Trigger: **API**. Repository: this one.
   Advanced settings → Connectors: remove all.
3. Press **Create**. A window shows the token, only this once. Copy it and paste it in the app.
4. Close the window, open the menu next to the task's name and press **Edit**. In the row Trigger press **API**, copy the **Fire URL** and paste it in
   the app as well.
5. Press **Say hello** in the app.

**A task that is there already**

1. Open it, then the menu next to its name, then **Edit**. If it is older, replace the prompt with the text of [TASK.md](TASK.md). If there is no
   repository, choose this one: without it no answer can come back.
2. In the row Trigger press **API**, or **+** and then **API**. Press **Generate token** or **Regenerate**, copy the token and the **Fire URL** and
   paste both in the app.
3. Press **Save changes**. The token counts at once, everything else only after this.
4. Press **Say hello** in the app.

**What happens after a cooking.** The phone starts the task with the recipe, the runs, the new comment and a key that is used only once. Claude
thinks and hands its answer to [send.mjs](send.mjs). This repository is public, so nothing readable may be left in it: the script encrypts the answer
with the one-time key before it commits anything, and pushes only the encrypted text to the branch `claude/lab`. The phone finds it there, and
only the phone can open it. Then it checks every decision and applies what is allowed.

**What it costs.** One run per rated cooking counts against your normal Claude usage, and one when a recipe is new or its steps were rewritten. If no
answer comes, the app asks again after three hours and once more after a day; then it stops and tells you.

To disconnect, delete the token or the task on the same page.
