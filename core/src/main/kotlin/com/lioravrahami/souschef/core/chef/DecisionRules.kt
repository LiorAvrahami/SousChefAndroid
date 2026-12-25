package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.AxisLink
import com.lioravrahami.souschef.core.model.Belief
import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.model.VersionOrigin
import com.lioravrahami.souschef.core.model.WishedAmount
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.recipe.SameOven
import com.lioravrahami.souschef.core.units.AmountFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The AI is never trusted: every decision is checked against the recipe before it counts.
 *
 * Applying is a pure function on the *current* state, so decisions made while the cook was editing
 * are re-checked against what the recipe looks like now.
 */
object DecisionRules {
    private const val MAX_CUSTOM_AXES = 5
    private const val MAX_ACTIVE_VERSIONS = 5
    private const val MAX_BELIEFS = 20

    data class Applied(
        /** The new state, including new lab notes (and `readAt` set on the runs that were read). */
        val details: RecipeDetails,
        /** Decisions that were dropped and why, for logs and tests. */
        val rejected: List<String>,
        /** Ingredient weights to remember, already sanity-checked. */
        val weights: List<WeightEstimate>,
    )

    /**
     * Rules:
     * - anything the cook decided ([DecidedBy.COOK]) is never overridden;
     * - unknown ids are dropped; effects are limited to -2..2, trust and strength to 0..1;
     * - a range must be positive, ordered, contain the current value (it is widened to) and stay within a fifth to
     *   five times the current value; food-safety limits ([Safety]) cannot be loosened;
     * - decisions that change nothing leave no note; fixing a knob needs a reason;
     * - a new version has to pass the [IdeaCheck], changes at least one step, and is not a duplicate of an existing version;
     * - a wish for the next cooking is limited by the [WishRules];
     * - trust below 1 needs a reason; the cook's own axis answers are never overwritten;
     * - limits of a [PlanReview] become knob ranges under the same rules; an objection that changes nothing is at least passed on;
     * - every applied change gets one lab note in plain words with the [LabChange] needed to undo it;
     * - an idea or a wish that was refused gets a plain sentence from the app. The message is only passed on when everything was done
     *   that it may be talking about.
     *
     * The decisions are about the runs [readTrialIds] and the steps with the fingerprint [studied]; [seen] are those of the other versions.
     */
    fun apply(
        details: RecipeDetails,
        decisions: Decisions,
        readTrialIds: Set<String>,
        now: Long,
        measures: AmountFormatter = AmountFormatter(),
        studied: String = details.stepsFingerprint(),
        seen: List<String> = emptyList(),
    ): Applied {
        val work = Work(details, now, noteTrialId = details.doneTrials.lastOrNull { it.id in readTrialIds }?.id, measures)
        decisions.newAxes.forEach(work::newAxis)
        decisions.runs.forEach(work::reading)
        work.markRead(readTrialIds)
        // Objections to the draft may repeat what was just decided about a knob; that makes one decision, not two.
        val objections = decisions.planReview.filter { !it.ok }
        decisions.knobs.forEach { d -> work.knob(d.narrowedTo(objections.flatMap { it.limits }.firstOrNull { it.knobId == d.knobId })) }
        objections.map { it.copy(limits = it.limits.filter { l -> decisions.knobs.none { d -> d.knobId == l.knobId } }) }.forEach(work::limits)
        objections.filter { o -> o.limits.none { work.details.knob(it.knobId) != details.knob(it.knobId) } }.forEach(work::doubt)
        decisions.links.forEach(work::link)
        decisions.beliefs.forEach(work::belief)
        decisions.newVersion.firstOrNull()?.let(work::version)
        decisions.nextTry.firstOrNull()?.let(work::nextTry)
        work.message(decisions.message)
        work.markStudied(studied, seen)
        return Applied(work.details, work.rejected, decisions.weights.filter(::sane))
    }

    private fun KnobDecision.narrowedTo(limit: KnobLimit?): KnobDecision {
        if (limit == null || !tuning) return this
        val low = max(min ?: limit.min, limit.min)
        val high = min(max ?: limit.max, limit.max)
        return if (low < high) copy(min = low, max = high) else this
    }

    private fun sane(w: WeightEstimate): Boolean =
        w.ingredient.isNotBlank() && w.ingredient.length <= 60 &&
            (w.gramsPerCup != null || w.gramsPerPiece != null) &&
            (w.gramsPerCup == null || w.gramsPerCup in 5.0..700.0) &&
            (w.gramsPerPiece == null || w.gramsPerPiece in 0.05..5000.0)

    /** The state while decisions are applied one after the other. */
    private class Work(var details: RecipeDetails, val now: Long, val noteTrialId: String?, val measures: AmountFormatter) {
        val rejected = mutableListOf<String>()

        /** What was not done although the message may say so, in sentences for the cook. */
        private val refusals = LinkedHashSet<String>()

        private val told = HashSet<String>()

        /** Steps that Sous Chef has just written itself. */
        private val ownIdeas = mutableListOf<String>()
        private var order = 0L

        private val amounts: Map<String, Amount>
            get() = RecipeText.amounts(details.current?.steps.orEmpty()).associateBy { it.knobId }

        /** For what the cook never hears of. */
        private fun reject(why: String) { rejected += why }

        /** For what the message may be about: then the cook reads [inWords] in its place. */
        private fun refuse(why: String, inWords: String = NOT_POSSIBLE) {
            reject(why)
            refusals += inWords
        }

        /** For what the cook wants to know in any case, but only once: an oven can stand in two places of a recipe. */
        private fun tell(why: String, inWords: String) {
            refuse(why, "")
            if (told.add(inWords)) note(inWords, change = null, by = DecidedBy.APP)
        }

        private fun note(text: String, change: LabChange?, trialId: String? = noteTrialId, by: DecidedBy = DecidedBy.CHEF) {
            // Notes of one round keep their order.
            val note = LabNote(recipeId = details.recipe.id, trialId = trialId, createdAt = now + order++, by = by, text = text, change = change)
            details = details.copy(labNotes = details.labNotes + note)
        }

        private fun brain(change: (Brain) -> Brain) {
            details = details.copy(recipe = details.recipe.copy(brain = change(details.brain)))
        }

        // ---- taste scales

        fun newAxis(d: AxisDecision) {
            val id = d.id.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val axis = RatingAxis(id, d.lowLabel.trim().take(24), d.highLabel.trim().take(24))
            when {
                id.isEmpty() || axis.lowLabel.isEmpty() || axis.highLabel.isEmpty() -> refuse("scale without a name")
                details.axes.any { it.id == id } -> reject("scale $id exists")
                details.recipe.customAxes.size >= MAX_CUSTOM_AXES ->
                    refuse("too many scales", "I ask enough questions after a meal already, so “${axis.lowLabel} – ${axis.highLabel}” is not one of them.")
                details.labNotes.any { n -> n.undone && (n.change as? LabChange.AxisAdded)?.axis?.id == id } ->
                    refuse("the cook removed scale $id", "You did not want to be asked “${axis.lowLabel} – ${axis.highLabel}”, so I don't.")
                else -> {
                    details = details.copy(recipe = details.recipe.copy(customAxes = details.recipe.customAxes + axis))
                    note("From now on you can also rate “${axis.lowLabel} – ${axis.highLabel}”." + d.why.asSentence(), LabChange.AxisAdded(axis))
                }
            }
        }

        // ---- runs

        fun reading(r: RunReading) {
            val trial = details.trial(r.trialId)?.takeIf { it.status == TrialStatus.DONE } ?: return reject("unknown run ${r.trialId}")
            val known = details.axes.mapTo(HashSet()) { it.id }
            val axes = r.axes.filterKeys { it in known && it !in trial.axes }.mapValues { (_, v) -> v.roundToInt().coerceIn(-2, 2).toDouble() }
            var extra = trial.extra.copy(readAxes = trial.extra.readAxes + axes)
            val trust = r.trust.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 1.0
            if (abs(trust - trial.extra.trust) > 0.05) {
                val date = day(trial.finishedAt ?: trial.createdAt)
                when {
                    trial.extra.trustBy == DecidedBy.COOK ->
                        refuse("the cook decided how much run ${trial.id} counts", "How much the run of $date counts was your decision, so that stays.")
                    // A slight doubt is not worth a word.
                    trust < 1 && r.why.isBlank() -> if (trust < 0.5) refuse("distrust without a reason") else reject("doubt without a reason")
                    else -> {
                        val text = when {
                            trust <= 0.05 -> "The run of $date does not count."
                            trust < 1 -> "The run of $date counts less."
                            else -> "The run of $date counts again."
                        }
                        note(text + r.why.asSentence(), LabChange.TrustChanged(trial.id, trial.extra.trust, trust), trial.id)
                        extra = extra.copy(trust = trust, trustReason = if (trust < 1) r.why.trim() else "", trustBy = DecidedBy.CHEF)
                    }
                }
            }
            replace(trial.copy(extra = extra))
        }

        fun markRead(ids: Set<String>) =
            details.trials.filter { it.id in ids }.forEach { replace(it.copy(extra = it.extra.copy(readAt = now))) }

        private fun replace(trial: Trial) {
            details = details.copy(trials = details.trials.map { if (it.id == trial.id) trial else it })
        }

        // ---- knobs

        fun knob(d: KnobDecision) {
            val knob = details.knob(d.knobId) ?: return refuse("unknown knob ${d.knobId}")
            if (knob.decidedBy == DecidedBy.COOK) {
                // To say the same as the cook does no harm.
                return if (d.tuning == knob.tuning && d.min == null) reject("the cook has decided so about ${knob.id}") else refuseTheCooks(knob)
            }
            if (!d.tuning && d.why.isBlank()) return refuse("fixing ${knob.id} without a reason")
            val amount = amounts[knob.id]
            val range = if (d.min != null && d.max != null && amount != null) checkedRange(amount, d.min, d.max) else null
            if (d.min != null && amount != null && range == null) refuse("impossible range for ${knob.id}", "The new limits for ${knob.called} made no sense.")
            val new = knob.within(range, amount).copy(tuning = d.tuning, decidedBy = DecidedBy.CHEF, reason = d.why.trim())
            if (new.tuning == knob.tuning && sameRange(new, knob, amount)) return
            store(knob, new, amount, d.why)
        }

        fun limits(review: PlanReview) = review.limits.forEach { l ->
            val knob = details.knob(l.knobId) ?: return@forEach refuse("unknown knob ${l.knobId}")
            if (knob.decidedBy == DecidedBy.COOK) return@forEach refuseTheCooks(knob)
            val amount = amounts[knob.id] ?: return@forEach refuse("${knob.id} is not in the current recipe")
            val old = Knobs.range(knob.measuredLike(amount, measures), amount.value)
            val range = checkedRange(amount, max(l.min, old.start), min(l.max, old.endInclusive)) ?: return@forEach refuse("impossible limit for ${knob.id}")
            val new = knob.within(range, amount).copy(decidedBy = DecidedBy.CHEF, reason = review.why.trim())
            if (!sameRange(new, knob, amount)) store(knob, new, amount, review.why)
        }

        private fun refuseTheCooks(knob: Knob) =
            refuse("the cook decided about ${knob.id}", "You have decided about ${knob.called} yourself, so that stays as it is.")

        private val Knob.called: String get() = "“${name.ifBlank { id }}”"

        /** Limits are always stored together with their unit, which is the one of [amount]. */
        private fun Knob.within(range: ClosedFloatingPointRange<Double>?, amount: Amount?): Knob =
            if (range == null || amount == null) this else copy(unit = amount.unit, min = range.start, max = range.endInclusive)

        private fun store(old: Knob, new: Knob, amount: Amount?, why: String) {
            // One oven, though it may stand in two places of the text. What the cook has decided about the other one stays.
            val places = SameOven.places(details, old.id).filter { details.knob(it)?.decidedBy != DecidedBy.COOK }
            brain { b -> b.copy(knobs = SameOven.decided(b.knobs, new, places)) }
            val name = old.name.ifBlank { old.id }
            val text = when {
                old.tuning && !new.tuning -> "No more changes to: $name."
                !old.tuning && new.tuning -> "Experimenting again with: $name."
                amount != null && new.min != null && new.max != null ->
                    "${name.replaceFirstChar { it.uppercase() }} may now go from ${show(new.min, amount)} to ${show(new.max, amount)}."
                else -> "New limits for: $name."
            }
            note(text + why.asSentence(), LabChange.KnobChanged(old, new))
        }

        private fun sameRange(a: Knob, b: Knob, amount: Amount?): Boolean {
            if (amount == null) return a.min == b.min && a.max == b.max
            val x = Knobs.range(a.measuredLike(amount, measures), amount.value)
            val y = Knobs.range(b.measuredLike(amount, measures), amount.value)
            val tolerance = max(Knobs.resolution(amount.value, amount.unit, amount.kind) / 2, abs(amount.value) * 0.02)
            return abs(x.start - y.start) <= tolerance && abs(x.endInclusive - y.endInclusive) <= tolerance
        }

        /** The range the rules allow, or null when it makes no sense at all. */
        private fun checkedRange(amount: Amount, min: Double, max: Double): ClosedFloatingPointRange<Double>? {
            if (!min.isFinite() || !max.isFinite() || min >= max) return null
            val value = amount.value
            val floor = details.current?.let { Safety.floors(it)[amount.index] }
            val believable = believable(amount)
            // A range that has nothing to do with the amount was written in another unit or for something else.
            if (max < believable.start || min > believable.endInclusive) return null
            var low = min.coerceAtLeast(believable.start)
            if (floor != null) low = max(low, floor)
            return min(low, value)..max(max.coerceAtMost(believable.endInclusive), value)
        }

        /** A number for [amount] outside of this is in another unit, or a slip. */
        private fun believable(amount: Amount): ClosedFloatingPointRange<Double> = when {
            amount.kind == AmountKind.TEMPERATURE -> amount.value - 100.0..amount.value + 100.0
            amount.value > 0 -> amount.value / 5..amount.value * 5
            else -> 0.0..Double.MAX_VALUE
        }

        private fun show(value: Double, amount: Amount): String = AmountFormatter.valueText(value, amount.unit)

        /** Something about the next experiment is wrong, but no limit says what. Then the cook should at least know. */
        fun doubt(review: PlanReview) {
            if (review.why.isNotBlank()) note("I have my doubts about the next experiment." + review.why.asSentence(), change = null)
        }

        // ---- prior knowledge for the optimizer

        fun link(d: LinkDecision) {
            if (details.axes.none { it.id == d.axisId } || details.knob(d.knobId) == null || !d.effect.isFinite()) return reject("unknown link ${d.axisId}–${d.knobId}")
            val old = details.brain.links.firstOrNull { it.axisId == d.axisId && it.knobId == d.knobId }
            if (old?.by == DecidedBy.COOK) return reject("the cook decided about link ${d.axisId}–${d.knobId}")
            brain { b ->
                b.copy(links = b.links.filterNot { it === old } + AxisLink(d.axisId, d.knobId, d.effect.coerceIn(-2.0, 2.0), DecidedBy.CHEF))
            }
        }

        fun belief(d: BeliefDecision) {
            if (details.knob(d.knobId) == null) return reject("unknown knob ${d.knobId}")
            val trialId = d.trialId?.takeIf { details.trial(it) != null }
            brain { b ->
                val others = b.beliefs.filterNot { it.knobId == d.knobId && it.trialId == trialId }
                val new = Belief(d.knobId, d.direction.coerceIn(-1.0, 1.0), d.strength.coerceIn(0.0, 1.0), d.why.trim(), trialId)
                b.copy(beliefs = (others + new).takeLast(MAX_BELIEFS))
            }
        }

        // ---- a new way of doing it

        fun version(idea: VersionIdea) {
            val base = details.version(idea.basedOnVersionId)?.takeIf { !it.archived || it.id == details.current?.id }
                ?: return leaveOut("unknown version ${idea.basedOnVersionId}", "it was about steps you no longer use.")
            if (details.activeVersions.size >= MAX_ACTIVE_VERSIONS) return leaveOut("enough versions to try already", "there are enough versions to try already.")
            val assigned = Knobs.assign(idea.steps, details.brain.knobs, base.steps, measures.pantry)
            details.versions.firstOrNull { sameSteps(it.steps, assigned.steps) }?.let {
                return leaveOut("the idea is an existing version", if (it.archived) "you have put the same one away before." else "it is one you have already.")
            }
            val version = RecipeVersion(
                recipeId = details.recipe.id,
                name = idea.name.trim().take(40).ifBlank { "Sous Chef's idea" },
                steps = assigned.steps,
                parentVersionId = base.id,
                createdAt = now,
                origin = VersionOrigin.AI,
                note = idea.why.trim(),
            )
            if (isTakenBack(idea.name)) return leaveOut("the cook took “${idea.name}” back", "you have taken it back before.")
            IdeaCheck(details, base, version, measures).objection()?.let { return leaveOut("not allowed: $it", it) }
            details = details.copy(versions = details.versions + version)
            ownIdeas += version.steps.fingerprint()
            // What is known about the amounts of today's recipe stays in its own words and units.
            brain { b -> b.copy(knobs = b.knobs + assigned.knobs.filter { new -> b.knobs.none { it.id == new.id } }) }
            note("A new way to try: “${version.name}”." + idea.why.asSentence(), LabChange.VersionAdded(version.id))
        }

        /** Without the name of the idea: nobody should look for a version that does not exist. */
        private fun leaveOut(why: String, because: String) =
            tell(why, "Sous Chef had an idea for another way to cook this, but $because")

        private fun isTakenBack(name: String) = details.labNotes.any { note ->
            val version = (note.change as? LabChange.VersionAdded)?.takeIf { note.undone }?.let { details.version(it.versionId) }
            version != null && version.name.equals(name.trim().take(40), ignoreCase = true)
        }

        private fun sameSteps(a: List<Step>, b: List<Step>) = a.size == b.size && a.zip(b).all { (x, y) ->
            when {
                x is Step.Text && y is Step.Text -> x.text.squeezed() == y.text.squeezed()
                x is Step.Wait && y is Step.Wait -> x.seconds == y.seconds && x.label.squeezed() == y.label.squeezed()
                else -> false
            }
        }

        // ---- "next time, try exactly this"

        fun nextTry(wish: NextTry) {
            val recipe = details.current ?: return reject("nothing to cook")
            val rules = WishRules(details, measures)
            val refusedBefore = rejected.size
            val amounts = this.amounts
            val unknown = wish.values.keys.filter { it !in amounts }
            if (unknown.isNotEmpty()) {
                val names = unknown.take(3).joinToString { "“${it.replace('_', ' ').take(40)}”" }
                tell("unknown knobs $unknown", "This recipe has no $names, so I could not plan that.")
            }
            val wished = amounts.values.mapNotNull { amount -> rules.wishFor(amount, wish.values)?.let { wished(amount, it, rules) } }
            if (wished.isEmpty()) return
            val why = if (rejected.size == refusedBefore) wish.why.trim() else WishRules.IN_PART
            val plan = ExperimentPlan(recipe.id, RecipeText.values(recipe.steps), why, PlanKind.REQUESTED, madeAt = now, checked = true, wish = wished)
            brain { it.copy(next = rules.today(plan)) }
        }

        /** What can be done about a wish for [value] of [amount]; null when it stays as it is. */
        private fun wished(amount: Amount, value: Double, rules: WishRules): WishedAmount? {
            // Not even rounded: nobody has asked for that.
            if (abs(value - amount.value) <= 1e-6 * max(1.0, abs(amount.value))) return null
            val name = details.knob(amount.knobId)?.name.orEmpty().ifBlank { amount.knobId }
            if (value !in believable(amount)) {
                tell("impossible value for ${amount.knobId}", "${show(value, amount)} cannot be right for the $name, so I have left that wish out.")
                return null
            }
            val asked = Knobs.snap(value, amount.unit, amount.kind)
            val possible = rules.possible(amount, asked)
            if (possible != asked) {
                tell(
                    "only $possible instead of $asked for ${amount.knobId}",
                    "${name.replaceFirstChar { it.uppercase() }}: ${show(possible, amount)} and not ${show(asked, amount)}, because ${rules.whyNot(amount, asked)}.",
                )
            }
            return if (possible == amount.value) null else WishedAmount(amount.knobId, possible, amount.unit)
        }

        // ---- the rest

        /** What Sous Chef says about its decisions was written before they were checked. */
        fun message(text: String) {
            if (text.isBlank()) return
            if (refusals.isEmpty()) return note(text.trim().take(600), change = null)
            val inWords = refusals.filter { it.isNotEmpty() }.joinToString(" ")
            if (inWords.isNotEmpty()) note(inWords, change = null, by = DecidedBy.APP)
        }

        fun markStudied(steps: String, seen: List<String>) = brain { it.withStudied(steps, seen + ownIdeas) }
    }

    private const val NOT_POSSIBLE = "Not everything Sous Chef had in mind was possible."

    /**
     * The notes whose change can be taken back: it is still in place, so that nothing that came later is thrown away with it, and
     * without it today's recipe is what it was before.
     */
    fun undoable(details: RecipeDetails): Set<String> {
        val now = details.current?.steps?.let(RecipeText::values).orEmpty()
        val lastSwitch = details.labNotes.lastOrNull { !it.undone && (it.change as? LabChange.RecipeImproved)?.previousVersionId != null }
        fun isInPlace(note: LabNote): Boolean = when (val change = note.change) {
            null -> false
            is LabChange.KnobChanged -> details.knob(change.after.id)?.let { isSame(it, change.after) } == true
            is LabChange.RecipeImproved -> details.current?.id == change.versionId && change.isIn(now) &&
                (change.previousVersionId == null || note == lastSwitch && details.versionBefore(change.versionId) != null)
            is LabChange.TrustChanged -> details.trial(change.trialId)?.extra?.trust == change.after
            is LabChange.VersionAdded -> details.version(change.versionId)?.archived == false
            is LabChange.AxisAdded -> change.axis in details.recipe.customAxes
            is LabChange.WeightLearned -> true
        }
        return details.labNotes.filter { !it.undone && isInPlace(it) }.mapTo(HashSet()) { it.id }
    }

    private fun isSame(now: Knob, then: Knob): Boolean {
        val hasLimits = now.min != null || now.max != null
        return now.tuning == then.tuning && isSame(now.min, then.min) && isSame(now.max, then.max) && (now.unit == then.unit || !hasLimits)
    }

    /** Limits that were converted may differ by a rounding error. */
    private fun isSame(a: Double?, b: Double?): Boolean = if (a == null || b == null) a == b else abs(a - b) <= 1e-3 * max(1.0, abs(b))

    /**
     * Takes back the change of lab note [noteId] and marks it undone. What the cook takes back counts as decided
     * by the cook, and no run from before [now] brings it back. Returns the unchanged details when it cannot be undone (any more),
     * see [undoable].
     */
    fun undo(details: RecipeDetails, noteId: String, now: Long = details.lastRunAt()): RecipeDetails {
        val note = details.labNotes.firstOrNull { it.id == noteId && it.id in undoable(details) } ?: return details
        var takenBack = note.change
        val undone = when (val change = note.change) {
            null -> return details
            is LabChange.KnobChanged -> details.copy(
                recipe = details.recipe.copy(
                    brain = details.brain.copy(
                        // From now on it is the cook's own decision.
                        knobs = SameOven.decided(
                            details.brain.knobs, change.before.copy(decidedBy = DecidedBy.COOK, reason = ""), SameOven.places(details, change.before.id),
                        ),
                    ),
                ),
            )
            is LabChange.RecipeImproved -> {
                takenBack = change.copy(takenBackAt = now)
                val version = details.version(change.versionId) ?: return details
                // Only what this change has changed; later improvements of other amounts stay.
                val values = RecipeText.values(version.steps)
                    .mapIndexed { i, value -> if (change.before[i] == change.after[i]) value else change.before[i] }
                val old = version.copy(steps = RecipeText.withValues(version.steps, values), archived = change.wasPutAway)
                val without = details.copy(versions = details.versions.map { if (it.id == old.id) old else it })
                if (change.previousVersionId == null) without else without.goingBackTo(details.versionBefore(change.versionId))
            }
            is LabChange.TrustChanged -> details.copy(
                trials = details.trials.map {
                    if (it.id == change.trialId) it.copy(extra = it.extra.copy(trust = change.before, trustReason = "", trustBy = DecidedBy.COOK)) else it
                },
            )
            is LabChange.VersionAdded -> {
                val without = details.copy(versions = details.versions.map { if (it.id == change.versionId) it.copy(archived = true) else it })
                if (details.current?.id != change.versionId) without else without.goingBackTo(details.versionBefore(change.versionId) ?: without.newest())
            }
            is LabChange.AxisAdded -> details.copy(
                recipe = details.recipe.copy(customAxes = details.recipe.customAxes.filterNot { it.id == change.axis.id }),
            )
            // The weight belongs to all recipes, so the laboratory takes care of it.
            is LabChange.WeightLearned -> details
        }
        return undone.copy(labNotes = undone.labNotes.map { if (it.id == noteId) it.copy(undone = true, change = takenBack) else it })
    }

    /**
     * What today's recipe was before the version [id] became it. If the cook has rewritten that one since, the new form of it counts. An
     * idea that was itself taken back is passed over, because taken back means gone. Null when nothing is left to go back to.
     */
    private fun RecipeDetails.versionBefore(id: String): RecipeVersion? {
        val switches = labNotes.filter { !it.undone }.mapNotNull { it.change as? LabChange.RecipeImproved }.filter { it.previousVersionId != null }
        val refused = labNotes.filter { it.undone }.mapNotNullTo(HashSet()) { (it.change as? LabChange.VersionAdded)?.versionId }
        fun before(versionId: String) =
            switches.lastOrNull { it.versionId == versionId }?.previousVersionId ?: version(versionId)?.parentVersionId
        return generateSequence(before(id), ::before).takeWhile { it != id }.take(versions.size)
            .mapNotNull(::version).map(::asRewritten)
            .firstOrNull { it.id != id && !(it.archived && it.id in refused) }
    }

    private fun RecipeDetails.lastRunAt(): Long = doneTrials.lastOrNull()?.let { it.finishedAt ?: it.createdAt } ?: 0

    private fun RecipeDetails.newest(): RecipeVersion? = (activeVersions.ifEmpty { versions }).maxByOrNull { it.createdAt }

    /** As today's recipe a version is in use again, even if it was put away in the meantime. */
    private fun RecipeDetails.goingBackTo(version: RecipeVersion?): RecipeDetails = if (version == null) this else copy(
        recipe = recipe.copy(currentVersionId = version.id),
        versions = versions.map { if (it.id == version.id) it.copy(archived = false) else it },
    )

    /** "12 Oct" */
    internal fun day(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))

    private fun String.asSentence(): String = trim().let { if (it.isEmpty()) "" else " $it" }
    private fun String.squeezed(): String = replace(Regex("""\s+"""), " ").trim().lowercase()
}
