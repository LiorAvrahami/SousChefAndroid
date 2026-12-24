# Sous Chef

An Android app that knows your recipes, walks you through them one big step at a time, and helps you make them better.

**Cook.** Tap a recipe and it starts. Every page is one thing to do, with the amounts in grams *and* cups, readable from the other end of
the counter. When something has to wait, the app is the timer, and that timer rings no matter what the phone is doing.

**Experiment.** Tap the flask instead and the app changes a few amounts or times on purpose. Afterwards you say how it was. An
optimizer that treats every meal as priceless and computing time as free decides what to try next, and your own Claude reads your comments and
decides what is worth tweaking. When a run beats your recipe, it becomes your recipe (one tap takes it back).

**Workshop.** Write and edit recipes, look at past runs and their scores, see what the app has learned about every ingredient, and say
what must never change.

## Install

Download the APK from the [latest release](https://github.com/LiorAvrahami/SousChefAndroid/releases/latest) and open it on your phone (Android 8 or newer).
The first time, Android asks you to allow installing apps from your browser. Updates install over the old version and keep your recipes.

## Let Claude help

The app works on its own, but it gets smarter when Claude reads your comments. It uses your own Claude plan (Pro or Max), without a login in
the app and without an API bill: *Workshop → Settings → Sous Chef's brain* leads you through it. How that works, and why it is safe:
[brain/README.md](brain/README.md).

## Is the timer really reliable?

Every timer is registered with the phone in several independent ways, and any one of them is enough: screen off, deep sleep, battery saver,
app swiped away, phone restarted, clock changed. *Settings → Timer check* shows whether anything on your phone could still silence it, lets you try it
with a locked phone, and keeps a diary of how punctual the last alarms were. More in [docs/DESIGN.md](docs/DESIGN.md#timers).

## Develop

```bash
./gradlew :core:test                # recipes, units, optimizer, Claude's part: plain Kotlin, no Android needed
./gradlew :app:testDebugUnitTest    # the app; draws every screen to app/build/shots
./gradlew :app:assembleRelease      # signed APK
```

- `core/` is everything that is not Android, `app/` is the app, `brain/` is what Claude runs to hand back its answers.
- [docs/DESIGN.md](docs/DESIGN.md) explains the words, the hybrid loop and the timers.
- Every push to `main` is tested, built, signed and published as a release. The signing key is in `keystore/` on purpose, so that every build
  installs over the previous one.
- The idea goes back to the [first SousChef](https://github.com/LiorAvrahami/SousChef), a web app; its `recipes.json` can still be imported
  (*Settings → Backup → Restore*).
