# How Sous Chef works

Sous Chef has two modes, the two tabs at the bottom.

**Cook.** Tap a recipe and it starts: get everything ready, then one big page per thing to do. If something has to wait, the
app is the timer. Amounts are always shown in grams and in cups. The flask on a recipe starts an *experiment* instead: the same
recipe with a few amounts or times deliberately changed.

**Workshop.** Write and edit recipes, look at past runs with their scores and comments, see what is being tweaked and why, and decide
what must never change.

## Words

| Word | Meaning |
| --- | --- |
| Recipe | Has one or more *versions*, an owner's *wishes*, and a *brain* (everything the app has worked out about it). |
| Version | A list of steps. Another order or other ingredients make another version. Its numbers are always the best known ones; `original` keeps what was first written. |
| Amount | A number in a step: `Add 1.75[cups] of water`. Typing "1.75 cups" is enough, the brackets are added. |
| Knob | The lasting identity of an amount across versions ("water", "bake_time"). Being tweaked or fixed, with a range. Speaks the unit and the name of today's recipe, whatever other versions say. |
| Run | One cooking, with the amounts really used, a score, taste answers and a comment. Called `Trial` in code. |
| Lab note | One line in the notebook of a recipe: a decision of Sous Chef or the app, with an undo as long as it is still in place. |

## Reading recipes

Recipes are typed or pasted the way people write them, in English and Hebrew. When a text is saved, `Bracketing` marks its amounts. Runs store bare lists of
numbers in the order of these marks, so a stored text never gains or loses one by itself. `CookPlanner` turns the steps into pages:

- The amount of an ingredient leaves its sentence and becomes a card in grams and cups. The sentence is never hidden behind its cards: they are measured and get
  smaller first, and what still does not fit scrolls and says "more". What each piece gets ("shape into 40 g balls") is no total: it
  stays in the sentence and does not grow with the batch (`PerPiece`).
- A time becomes a timer, unless it only says when ("add the herbs 5 min before the end") or how else it could be done ("for 1 hour or up to 4 hours"). The
  label of a later timer begins with what to do first ("Take the lid off and bake"), because the alarm of the one before announces it (`WaitLabels`).
- The list of ingredients of a pasted recipe becomes steps as well ("Get ready: 183 g flour"), because their amounts are what experiments change. They have no
  pages: their cards are where a later step names them ("Mix in the flour"), and what no step names is on one first page (`GetReady`). In doubt an
  ingredient stays there, because a wrong amount is worse than none (`IngredientList`). Doubtful is what was partly measured before, and butter for the dough
  and butter for the filling when neither their order nor what stands next to them on the list tells which is which.

## The hybrid loop

The optimizer does the numbers, Claude does the understanding. After every rated run (`Laboratory`):

1. If the run is believed to be better than the current recipe, its amounts become the recipe (undo in the notebook). One by one (`CarryOver`): what is
   fixed stays, and limits and food safety hold against every rating. What is left of the run is what has to be better.
2. The optimizer (`Lab`) plans the next experiment, see below.
3. Claude gets one question: the recipe, all runs, the new comment, the draft of the next experiment. It answers with *decisions* only: how to read
   the comment, what to stop or start tweaking, how far a knob may go, which run to ignore, a structural idea.
4. Every decision is checked in code (`DecisionRules`). What the cook decided is never changed: amounts that are fixed, limits, ideas that were taken back.
   Food safety floors (`Safety`) cannot be loosened, in whatever unit or words. What was refused is not told as if it was done; the notebook says why in a sentence.
   Then the optimizer plans again within the new limits.

Every question is a run on the cook's own Claude plan, so `ErrandBook` is stingy with them. There is one question per meal, one about steps that are
new, and never more than three at a time. Nothing is asked twice while an answer may still come. A question that got no answer is asked again after
three hours and once more after a day; then the app stops and says so. A new rating or "Think again" starts afresh. A comment that nobody
could read stays unread and goes along with the next question.

Without a connected AI, step 3 is skipped and everything else still works. How Claude is connected: [brain/README.md](../brain/README.md).

The prepared experiment carries a fingerprint of the recipe it was made for. Where that no longer fits, a round is missing: the app was closed too early,
updated from the first version or filled from a backup. Every start and every restore makes up for it in the background, one recipe after the other. Cooking
the recipe as it is never waits for any of this, not even when no experiment can be worked out.

Whatever the cook decides by hand is the last word: no run that was known by then changes it again. Taken back means gone from today's recipe, and it only
returns by hand; where that is no longer possible, no undo is offered (`DecisionRules.undoable`).

## The optimizer

Every evaluation is a real dinner, so evaluations are treated as infinitely expensive and computation as cheap.

- **Numbers.** Every knob is measured in *notches*, changes a cook clearly tastes: a quarter more or less, or 10 °C (`Dial`, `Notebook`). An oven counts
  once, in however many places the steps name it (`SameOven`). One main ingredient stays fixed, because twice of everything is the same dish
  (`MainIngredient`).
- **Worlds.** Everything the ratings could mean is kept as a few hundred complete explanations of the dish (`Worlds`). Most are *stories*: how each amount
  moves each taste ("too dry", "too salty", and one taste nobody asks about) and what every fault costs (`Story`, sampled with sequential Monte Carlo and
  Hamiltonian moves in `StorySampler`). Some are smooth *landscapes* that believe in no such story (`Terrain`, a Gaussian process). The runs decide how much
  each kind counts. What every cook knows (`KitchenSense`) and what Claude says are soft evidence. A run with a much bigger or smaller batch than
  usual does not count as soon as something is heated or has to rest, because rice for eight in the time for two says nothing about rice for two (`Batches`).
- **The next experiment.** Every possible experiment is cooked in all worlds: which rating would come back, how much better would the best recipe be
  then, and how good is the meal itself (`Planner`)? The most valuable one wins. It changes at most a few amounts, enough to be tasted but not too far, and never
  below a food-safety limit. After "too dry" and "too wet" it lies in between, until a later dinner shows otherwise, and nothing is cooked a third time.
  An amount that has turned out to be steep (from "way too dry" to "way too wet" within a fifth more water) is treated as such from then on.
- **The recipe** changes only when a run that was really cooked is believed to be better, with the noise of ratings taken into account, and never against
  the cook's word or below a food-safety limit. Only the cook may go lower, by hand.

Measured on 150 simulated kitchens that were not used while building it, with ratings as noisy as real ones and through the complete loop of the app: after six
experiments it has found 51 % of the possible improvement, after ten 59 %, after twenty 66 %. One meal in a hundred was clearly worse than the original recipe. The first
version of this app had found 31 % after ten, and every third meal was a bad one.
`ManyDinnersTest` cooks some of these seasons again with every build.

## Timers

A started timer has to ring. Several independent paths lead to the alarm, any one of them is enough, and the first one wins:

1. an alarm-clock alarm (`setAlarmClock`), which even deep sleep respects;
2. a second exact alarm on the phone's monotonic clock, shortly after the first;
3. a foreground service that counts along and keeps the processor awake near the end;
4. a check whenever the app starts, the phone boots, or the clock changes.

The service also makes the noise. It asks the phone whether an alarm can really be heard, and if not, the notification rings by itself until somebody comes.
A timer that runs is only ever stopped by the cook, on a page that asks first, and its notification has no button for it. Finishing or rating the meal, throwing
its rating away, deleting the run or the recipe: all of that leaves the timer alone. Then its notification, its banner and the Cook tab lead to a page that has
nothing but the timer (`OverPage`). Only "Throw away this cooking" on the cooking pages stops all timers, and says so first.

The optimizer learns from the time that really passed. Stopped early, extended, or left ringing and then given another minute: it all counts. "Not done yet"
adds to the time of its own batch, or side of the steak; "Next batch" begins at zero. The longest batch counts. What the cook corrects on the rating page
counts more than any timer, but only that: a timer that still runs goes on measuring the rest.

Timers are stored where they can be read before the phone is unlocked. *Settings → Timer check* shows everything on the phone that
could keep an alarm from being heard, and how punctual the last alarms were.

## Code

- `core/`: plain Kotlin, no Android, fast tests. `model`, `units` (grams, cups, ingredient weights), `recipe` (text, knobs, cook plan, safety),
  `optimizer`, `chef` (questions, decisions, messengers, the loop), `timer`, `backup`.
- `app/`: Android. `data` (Room, settings), `timer`, `session`, `brain`, `ui`.
- `brain/`: what Claude runs to hand its answer back.

`./gradlew :core:test` runs the brain's tests in seconds. `./gradlew :app:testDebugUnitTest` also draws every screen to
`app/build/shots`. `.github/workflows` builds the signed app, and runs the tests of the core, a walk through the app and the timer trials (deep sleep, battery saver,
killed, rebooted ...) on emulators from Android 8 to 17. `core-on-phone/` has no code of its own; it only packs `core` and its tests for that.
