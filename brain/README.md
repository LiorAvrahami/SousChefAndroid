# Sous Chef's brain: your own Claude

The app can use your Claude subscription (Pro or Max) to read your comments and manage the experiments. It never logs in to
Claude and never sees your password. Instead you create one saved task in Claude Code that only the app can start:

1. Open <https://claude.ai/code/routines> and create a new task (cloud, manual setup), or open the existing "Sous Chef brain".
2. Prompt: the text of [TASK.md](TASK.md) (the app has a copy button). Repository: this one. Connectors: remove all.
3. Trigger: **API**. Press **Generate token** and copy the URL and the token.
4. In the app: Workshop → Settings → Sous Chef's brain → paste both. Press **Say hello**.

What happens after a cooking: the phone starts the task with the recipe, the runs and the new comment. Claude thinks and runs
[send.mjs](send.mjs), which puts the encrypted answer on the branch `claude/lab`. The phone finds it there, decrypts it, checks every
decision and applies what is allowed. Only the phone has the key. One run per rated cooking counts against your normal Claude usage.

To disconnect, delete the token or the task on the same page.
