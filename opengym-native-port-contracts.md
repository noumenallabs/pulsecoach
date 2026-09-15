# openGym Native Port Contracts for PulseCoach

Status: behavior-extraction reference  
Source repository: `viruhemanth/openGym`  
Source checkout: `/private/tmp/opengym-analysis`  
Source commit: `c42ba6b98e3776af5981f20c05ba392238799670`  
Source branch: `main`  
Target: fully native Kotlin Android phone app plus Wear OS app  
Date: 2026-09-15

## 1. Scope and ownership

The owner has authorized openGym's original product code as a behavior reference for
PulseCoach. This document therefore translates implemented behavior into native domain
contracts without carrying over React, Zustand, browser, Node, or Capacitor architecture.

Third-party material remains governed by its own license:

- `melihcolpan/MuscleMap`: the upstream `LICENSE` on the inspected `main` branch is MIT,
  copyright 2026 Melih Colpan. Geometry can be sourced directly from that upstream with
  its copyright and license notice. Verified directly at
  `https://raw.githubusercontent.com/melihcolpan/MuscleMap/main/LICENSE`.
- `hasaneyldrm/exercises-dataset`: the upstream `LICENSE` on the inspected `master` branch
  grants MIT rights to code, tooling, dataset structure, and instruction text/translations.
  It expressly excludes `images/` and `videos/`, which are copyright Gym visual and require
  independent permission under Gym visual terms. PulseCoach may source taxonomy and text
  directly from the upstream MIT material; bundled exercise media is blocked until separately
  licensed. Verified directly at
  `https://raw.githubusercontent.com/hasaneyldrm/exercises-dataset/master/LICENSE`.
- openGym's generated `frontend/src/lib/body-paths.js` and copied
  `frontend/src/lib/exercises-data.js` are evidence of product use, but PulseCoach should
  acquire third-party material from the permissive upstream rather than treating openGym's
  repository license as the asset license.

## 2. Porting rule

For every contract below:

- Preserve user-visible behavior, domain rules, compatibility behavior, and tested edge cases.
- Implement the behavior in native Kotlin with immutable domain objects, Room transactions,
  the watch-authoritative workout engine, Health Services, and the Wear OS Data Layer.
- Do not port browser timers, global mutable state, Web Push, Web Audio, localStorage, flat
  JSON persistence, server activity heartbeats, or screen Wake Lock code.
- The accepted `WorkoutPlanSnapshot` is immutable. Editing a reusable routine after acceptance
  must not mutate the active or completed session.
- Plan generation remains deterministic and safety-bounded. Strength progression is an input
  to the planner, not permission to bypass PulseCoach readiness, pain, HR ceiling, or recovery
  rules.

## 3. Core native domain model

### 3.1 ExerciseDefinition

**Evidence**

- `frontend/src/lib/exercises.js:4-52`: built-in index, custom merge, body-part/equipment
  derivation, bodyweight/cardio defaults, missing-exercise fallback.
- `frontend/src/lib/exercises-data.js:1`: implemented catalogue record shape.
- `frontend/src/sheets.jsx:283-307`: detail behavior and instruction presentation.

**Contract**

```text
ExerciseDefinition
  exerciseId: ExerciseId
  name: String
  bodyPart: BodyPart
  equipment: Equipment?
  targetMuscle: Muscle?
  secondaryMuscles: List<Muscle>
  instructions: LocalizedInstructionRef?
  description: String?
  source: BUILT_IN | USER_CREATED | IMPORTED
  defaultMode: REPS | TIMED | CARDIO
  defaultBodyweight: Boolean
  mediaRef: LicensedMediaRef?
  deletedAt: Instant?
```

Invariants:

- Stable IDs are used in plans and history. Names are presentation, not identity.
- `defaultMode` is `CARDIO` for catalogue cardio entries, otherwise `REPS`.
- An explicit plan-entry mode overrides the catalogue default.
- Unknown modes are rejected on protocol input and degrade to an explicit unsupported-plan
  error; they must not be guessed during an active workout.
- Missing definitions remain visible in history as `Unknown exercise` with the persisted
  historical name when available. Missing records never crash or disappear silently.
- User-created exercise names are nonblank and case-insensitively unique across built-in and
  custom definitions. Descriptions are optional and limited to 1,000 characters.

**PulseCoach destination**

- `core-model`: `ExerciseDefinition`, `ExerciseId`, `BodyPart`, `Equipment`, `LicensedMediaRef`.
- `core-database-phone`: exercise catalogue and custom exercise tables.
- `app-phone`: exercise library, detail, and custom editor.

**Classification**: MVP for identity, custom definitions, and missing-definition rendering;
catalogue browsing and detailed instructions can follow Milestone 1. Licensed media is later.

**Tests to preserve**

- Explicit mode wins over catalogue inference.
- Unknown mode does not become a valid mode.
- Bodyweight default can be overridden in both directions.
- Missing exercise renders and remains removable.
- A duplicate custom name differing only by case is rejected.
- A custom exercise without a name or body part is rejected.

### 3.2 RoutineTemplate and ExercisePrescription

**Evidence**

- `frontend/src/views/Plan.jsx:10-52`: routine creation and weekly assignment.
- `frontend/src/views/RoutineEdit.jsx:17-111`: rename, icon, order, inherited progression,
  exercise editing, superset links, routine deletion.
- `frontend/src/lib/history.js:111-133`: default prescription and display semantics.
- `frontend/src/sheets.jsx:462-617`: exercise configuration and validation.

**Contract**

```text
RoutineTemplate
  routineId: RoutineId
  name: String
  iconKey: String?
  defaultProgressionPolicy: ProgressionPolicy
  exercises: OrderedList<ExercisePrescription>
  createdAt: Instant
  updatedAt: Instant
  deletedAt: Instant?

ExercisePrescription
  prescriptionId: String
  exerciseId: ExerciseId
  mode: REPS | TIMED | CARDIO
  setCount: Int
  targetReps: Int?
  targetSeconds: Int?
  targetWeight: Mass?
  targetMinutes: Double?
  targetSpeedKph: Double?
  isBodyweight: Boolean
  isPerSide: Boolean
  supersetGroupId: String?
  progressionOverride: ProgressionPolicy?
  incrementOverride: Double?
  minimumReps: Int?
  maximumBodyweightReps: Int?
```

Invariants:

- Exercise order is meaningful and preserved.
- Default new prescriptions are:
  - reps: 3 sets, 10 reps, zero load;
  - timed: 3 sets, 45 seconds, zero load;
  - cardio: 1 interval, 20 minutes, 8 km/h.
- `setCount >= 1`; cardio minutes `>= 1`; timed seconds `>= 1`; weights and speeds `>= 0`.
- Per-side applies only to reps. Saving per-side rounds an odd target up to the next even
  total. The stored/logged number remains the total across both sides.
- `minimumReps <= targetReps`. A bodyweight maximum cannot be below the current target.
- Routine-level progression is inherited unless an exercise override is present. An invalid
  policy for the mode resolves to `OFF`.
- Reordering or removing exercises removes any orphaned superset group link.
- Deleting a routine removes weekly and date-specific references but does not delete history.

**PulseCoach destination**

- `core-model`: `RoutineTemplate`, `ExercisePrescription`.
- `core-engine`: prescription validation and snapshot expansion.
- `core-database-phone`: routine and routine-exercise entities.

**Classification**: MVP for ordered prescriptions and manual sets. Supersets and the full
progression policy editor are later unless strength programming is promoted into MVP scope.

**Tests to preserve**

- Defaults by mode.
- Per-side rounds to even and is removed on mode change to timed/cardio.
- Invalid policy/mode combinations become `OFF`.
- Reorder and delete remove orphaned superset links.
- Routine deletion clears schedule references but retains completed sessions.

### 3.3 Active and completed strength-set records

**Evidence**

- `frontend/src/lib/history.js:94-133,172-221`: set shapes, defaults, labels, set construction,
  volume and completion counts.
- `frontend/src/sheets.jsx:821-989`: active construction and completed-session projection.
- `frontend/src/views/Workout.jsx:155-228`: add/remove/edit/complete set behavior.

**Contract**

```text
SetTarget = RepsTarget | TimedTarget | CardioTarget
RepsTarget(weight, reps, isBodyweight, isPerSide)
TimedTarget(weight, seconds)
CardioTarget(minutes, speedKph)

SetResult = RepsResult | TimedResult | CardioResult
RepsResult(weight, reps, completed, rir?, rpe?)
TimedResult(weight, secondsHeld, completed)
CardioResult(minutes, speedKph, completed)

SessionExercise
  exerciseId
  historicalName?
  prescriptionSnapshot
  progressionDecision?
  sets: OrderedList<SetResult>
  confirmedWorkingWeight?
```

Invariants:

- RIR/RPE can be recorded only on reps sets.
- `completed=false` is distinct from a completed set with zero/short results.
- Completed sessions retain their exact prescription snapshot; later routine edits cannot
  change how historical success is evaluated.
- Reps volume is the sum of `weight * reps` for completed reps sets only. Timed, cardio, and
  unloaded bodyweight sets add zero to this legacy volume metric.
- Adding a set copies the most recent set target for the same exercise.
- Removing sets cannot reduce an exercise below one set.
- Optional fields are absent when unrecorded; zero is a valid recorded value where the scale
  permits it.
- Completing all sets of a loaded reps exercise prompts for a confirmed working weight.
  The confirmed value is stored separately from per-set results; the greatest confirmed or
  completed load becomes the default starting weight for the next session. It is not enough
  by itself to produce an e1RM because it has no associated rep count.

**PulseCoach destination**

- `core-model`: sealed `SetTarget` and `SetResult`.
- `core-engine`: manual completion events and validation.
- `core-database-phone`: session-set rows.
- `app-wear`: set entry and set-complete controls.

**Classification**: MVP.

**Tests to preserve**

- Mode-specific result fields never leak across modes.
- Unchecked sets do not contribute to completion, progression, volume, PRs, or effort.
- Unloaded bodyweight volume remains zero rather than inventing user mass.
- Per-side volume needs no multiplier because total reps are stored.
- A completed session survives later plan changes with its original target.

## 4. Session lifecycle contract

**Evidence**

- `frontend/src/sheets.jsx:821-989`: `startFlow`, `beginWorkout`, `finishWorkout`,
  `doFinishWorkout`.
- `frontend/src/views/Workout.jsx:155-323`: active editing, navigation, completion, discard.
- `frontend/src/components/ErrorBoundary.jsx:7-40`: persisted-session recovery affordance.

**Contract**

1. Starting from a routine:
   - optionally collect body weight;
   - resolve the routine and every prescription;
   - derive a progression decision for each exercise;
   - build initial set targets from history;
   - apply only the fields controlled by the progression decision;
   - persist the active session before entering the first block.
2. Starting freestyle creates an empty session and permits adding exercises while active.
3. Set edits and completions are persisted as watch-authoritative events.
4. Completing the last planned set offers `Finish` or `Continue and add exercise`.
5. Finishing with no completed sets requires confirmation.
6. Finishing with incomplete sets reports the remaining count and requires confirmation.
7. Discard requires destructive confirmation and results in `ABORTED`, not silent deletion.
8. Finalization:
   - filters out exercises with no completed set;
   - computes completion counts, reps volume, load PRs, and estimated-1RM PRs;
   - stores the immutable result;
   - clears active state only after durable finalization;
   - emits a completion summary.
9. Completed and aborted sessions cannot return to active.

**Native watch-authoritative replacement**

- openGym mutates one global phone object and derives elapsed time from `Date.now()`.
- PulseCoach must express every action as a serial `WorkoutEvent` handled on the watch:
  `Start`, `CompleteSet`, `EditSet`, `AddSet`, `RemoveSet`, `Skip`, `Pause`, `Resume`,
  `AddExercise`, `Finish`, `Abort`.
- The watch checkpoints after each accepted event and assigns a monotonic sequence number.
- The phone is a mirror/command client. It never directly mutates active state.
- Render failures must not expose a destructive "discard active" shortcut without confirmation;
  recovery must first load the watch checkpoint.

**PulseCoach destination**

- `core-engine`: workout reducer/state machine.
- `app-wear`: `WorkoutSessionService`, checkpoint store, active UI.
- `core-protocol`: commands, events, acknowledgements.
- `app-phone`: mirrored active view and completion summary.

**Classification**: MVP.

**Tests to preserve**

- Start persists before first active transition.
- No-set and partial-set finish confirmation.
- Finish-vs-pending-event ordering.
- Freestyle exercise addition creates a valid snapshot.
- Finalization excludes wholly unperformed exercises.
- Duplicate completion/finish commands are idempotent.
- Restore never silently marks an active session complete.

## 5. Set mode contracts

### 5.1 Reps mode

**Evidence**: `frontend/src/lib/history.js:14-19,94-133`; `frontend/src/views/Workout.jsx:57-153`.

Inputs are weight, total reps, completion, and optional RIR/RPE. Bodyweight display omits
meaningless `0 x reps`; added load is shown as `+weight x reps`. Historical display keeps
the scale used when the set was logged.

Destination: `core-model.RepsSet`; `app-wear` set editor.  
Classification: MVP.  
Tests: loaded, unloaded, added-load, per-side total, RIR zero, and unrecorded effort.

### 5.2 Timed mode

**Evidence**

- `frontend/src/store/useUI.js:82-128`: work timer and early finish.
- `frontend/src/components/RestTimer.jsx:6-53`: mutually exclusive work/rest UI.
- `frontend/src/lib/history.js:172-205`: timed target carry-forward.

Inputs are target seconds, optional load, and completion. Starting the set cancels rest.
Natural completion records the target duration. Early `Done` records actual elapsed duration,
with a minimum recorded second of 1. Cancel records nothing. A manually checked timed result
is allowed for users who timed externally.

Native replacement: use elapsed realtime on the watch, not interval decrements or wall clock.

Destination: `core-model.TimedSet`; `core-engine.TimerEvent`; `app-wear`.  
Classification: MVP.  
Tests: full hold, short hold, cancellation, process death, pause, duplicate expiry, and
external/manual completion.

### 5.3 Cardio mode

**Evidence**: `frontend/src/lib/history.js:94-118,172-186`; `frontend/src/lib/import-csv.js:340-348`.

Inputs are interval count, duration minutes, and speed in km/h. Cardio receives no strength
progression and no RIR/RPE in openGym. Imported distance plus duration derives speed as
`distanceKm / hours`, rounded to one decimal.

PulseCoach extension: live Health Services pace/speed/distance may populate actual metrics,
but the planned target and actual sensor result remain separate.

Destination: `core-model.CardioSet/WorkoutBlock`; Health Services adapter.  
Classification: MVP for timed cardio blocks; manual speed entry and imported cardio are later.  
Tests: zero duration, distance without duration, unit conversion, sensor-unavailable fallback.

## 6. Units and numeric semantics

**Evidence**

- `frontend/src/views/Settings.jsx:111-124`: changing unit changes labels only.
- `frontend/src/lib/import-csv.js:245-292,295-435`: row-level kg/lb conversion and distance.
- `frontend/src/components/ui.jsx:21-61`: comma/period decimal input.
- `frontend/src/sheets.jsx:63-85`: bodyweight bounds and increments.

**Contract**

- Native storage uses SI base units. Unlike openGym, changing display units must convert display
  only; it must never reinterpret stored values.
- Import conversion is per row. Explicit kg/lb columns beat a generic weight+unit column.
- A row without a unit inherits the single file unit; a unitless file is treated as the user's
  declared import unit and must be confirmed before import.
- Constants: `1 lb = 0.45359237 kg`; distance conversion supports m, km, cm, in, ft, yd, mi.
- User-entered decimals accept both comma and period. Partial input is retained while editing.
- Unrecorded nullable values remain null; they must not become zero.
- Display rounds ordinary weights/estimates to one decimal. Engine arithmetic uses typed units
  and does not round until a rule explicitly snaps to an increment.
- openGym's bodyweight input range is 1..300 kg or 1..660 lb with 0.1 fine and 0.5 slider steps.
  PulseCoach should validate physiological plausibility separately rather than copy the UI
  ceiling as a medical boundary.

**PulseCoach destination**

- `core-model`: `MassKg`, `DistanceMeters`, `Duration`, typed conversion helpers.
- `app-phone` and `app-wear`: locale-resilient numeric fields.

**Classification**: MVP.

**Tests to preserve**

- Mixed kg/lb import converts each row independently.
- Unitless import requires explicit interpretation.
- Comma decimal, repeated decimal separator, empty nullable field, and `0` RIR.
- Display-unit change leaves stored SI values unchanged.

## 7. Deterministic progression contract

**Evidence**

- `frontend/src/lib/progression.js:22-267`: all policy rules.
- `frontend/src/lib/progression.test.js:26-454`: intended edge cases.

### 7.1 Policy selection

`exercise override > routine default > mode default`.

- Reps default: `LINEAR`.
- Timed default: `OFF`; allowed: `OFF`, `TIME`.
- Cardio: `OFF` only.
- Invalid policy for mode: `OFF`.

Decision output:

```text
ProgressionDecision
  policy
  kind: FIRST | UP | HOLD | DELOAD | OFF
  targetWeight?
  targetReps?
  targetSeconds?
  targetSetCount?
  reasonCode
  reasonArguments
```

Reasons are stable codes plus arguments, not pre-rendered prose.

### 7.2 Session evaluation

- Evaluate only sessions containing at least one completed set for the exercise.
- Use the historical prescription snapshot. For legacy entries without one, use the current
  prescription as fallback.
- A reps session is successful only when target reps are positive, at least the prescribed
  set count exists, and every set is completed at or above target.
- A timed session is successful only when target seconds are positive, enough sets exist, and
  every completed hold meets target.
- A checked short set, unchecked set, or too few sets is a miss.
- Stall count is consecutive misses walking backward from the newest session; a success resets
  it.
- History from another mode is ignored.

### 7.3 Increment and deload

- Default kg increment: 5 kg for upper legs, lower legs, back, hips, glutes; 2.5 kg otherwise.
- Default lb increment: 10 lb for those heavy groups; 5 lb otherwise.
- Exercise-specific positive increment overrides the default.
- Timed increment defaults to 5 seconds.
- Deload factor is 0.9, snapped to the nearest loadable increment.
- If snapping would not reduce load, subtract one increment.
- Never deload below one increment.

### 7.4 Linear

- First session: no target override; establish baseline.
- Success: add one increment.
- Miss: hold current working weight.
- Three consecutive misses: deload.

### 7.5 Greyskull

- Success: add one increment.
- If final set reps are at least twice the target, add two increments.
- First miss: 10% deload using the snap rule.
- Repeated failures deload from the newly reduced load, not an old plan value.

### 7.6 Double progression

- `targetReps` is top of range.
- Bottom defaults to `max(1, top - 2)` unless `minimumReps` is supplied, capped at top.
- Success at top: add load and reset reps to bottom.
- Miss before stall threshold: hold load and target
  `min(top, max(bottom, lowestCompletedReps + perSideStep))`.
- Three consecutive misses: deload and reset reps to bottom.

### 7.7 Unloaded bodyweight override

This behavior applies before named strength policies and is triggered by the last logged
working weight being zero, not only by a bodyweight flag:

- Miss: hold zero load and same reps.
- Success without maximum: add one rep, or two total reps when per-side.
- Success at `maximumBodyweightReps`: add one set and reset reps to the prescription bottom.
- Maximum six sets. At the cap, hold and recommend added load or a harder variation.
- Once added load is logged, normal load progression applies.

### 7.8 Timed progression

- All sets meet target: add configured/default seconds.
- Miss: hold target.
- Three consecutive misses: deload target by 10%, snapped to 5 seconds.

### 7.9 Application

- Apply only fields the decision controls.
- Never rewrite completed sets.
- `OFF` and `FIRST` return base targets unchanged.
- A set-count increase may grow the list by cloning the last uncompleted target.
- Progression never shrinks an already created session.

**PulseCoach destination**

- `core-engine`: pure `ProgressionPolicyEngine`.
- `app-phone`: rationale and policy editor.
- `core-model`: reason codes and typed decisions.

**Classification**: Later for the full policy set. The MVP deterministic planner may include
only conservative template progression; these contracts should still define the post-MVP
strength engine now to avoid incompatible persisted data.

**Tests to preserve**

- Every scenario named in `progression.test.js`, including exact 60->62.5, 60->55,
  Greyskull 60->65 double jump, double-progression 40->42.5 with reps reset to 8,
  timed 45->50 and 45->40, per-side 16->18, and bodyweight set cap 6.
- Legacy targetless history never manufactures a stall.
- Unknown exercise uses the non-heavy increment.

## 8. Effort, RIR, and RPE contract

**Evidence**

- `frontend/src/lib/history.js:49-90`: scale definition and input behavior.
- `frontend/src/lib/effort.js:13-139`: normalization and analytics.
- `frontend/src/views/Settings.jsx:207-237`: user explanation.
- `frontend/src/lib/effort.test.js:17-174` and
  `frontend/src/lib/import-effort.test.js:14-143`: intended behavior.

**Contract**

- Profile preference: `OFF | RIR | RPE`.
- A completed reps set stores exactly one of `rir` or `rpe`; prior records are never rewritten
  when preference changes.
- RIR range: 0..10 in 0.5 steps. RPE range: 6..10 in 0.5 steps.
- RIR 0 is a valid "failure" rating. Blank is null, not zero.
- Conversion for analytics: `rir = 10 - rpe`; `rpe = 10 - rir`, rounded to one decimal.
- If malformed input contains both, RIR wins.
- Display scale follows explicit profile preference. If effort logging is off and imported
  history exists, use whichever scale has more stored records.
- A typed value is capped at the maximum but not auto-floored while typing.
- Step-down on blank leaves blank. Stepping below the scale minimum clears the value.
- Effort does not influence progression or e1RM.
- `HARD_RIR = 3`.
- Headline effort average and hard-set percentage require at least 5 rated completed sets.
- Coverage reports `rated / all completed reps sets`; unrated sets are excluded from averages,
  not treated as failure.
- Weekly trends require at least two rated sets per calendar week and sort oldest first.
- Histogram buckets are RIR 0, 1, 2, 3, and 4+.

**PulseCoach destination**

- `core-model`: `EffortRating`.
- `core-engine`: normalization and aggregations.
- `app-wear`: optional set effort input.
- `app-phone`: settings and analytics.

**Classification**: Later. Keep fields nullable in MVP schemas for forward compatibility.

**Tests to preserve**

- RPE 8 equals RIR 2; round-trip has no floating-point dust.
- RIR 0 persists; blank and junk do not.
- Mixed RIR/RPE history aggregates correctly without rewriting.
- Fewer than five ratings produces no average.
- One rated set does not create a weekly trend point.
- Cardio/timed sets cannot acquire effort on import or entry.

## 9. Estimated 1RM and personal records

**Evidence**

- `frontend/src/lib/onerm.js:14-81`: formulas, cap, best set, series, record.
- `frontend/src/lib/onerm.test.js:4-148`: boundaries.
- `frontend/src/sheets.jsx:257-282,939-952`: calculator and finalization behavior.

**Contract**

- Default formula: Epley `weight * (1 + reps / 30)`.
- Supported later alternatives: Brzycki `weight * 36 / (37 - reps)` and Lombardi
  `weight * reps^0.10`.
- Input must be finite, weight > 0, and reps 1..12.
- One rep returns the actual load unchanged.
- Result rounds to one decimal.
- Unknown formula name falls back to Epley.
- Best set maximizes estimated 1RM, not raw weight.
- Only completed reps sets participate. `confirmedWorkingWeight`, timed, cardio, zero/negative,
  and >12-rep sets are excluded.
- Every historical point retains source load, reps, date, and formula version.
- First valid estimate is an e1RM record.
- A load PR and e1RM PR are independent; do not duplicate the e1RM badge when the same exercise
  already has a new absolute-load PR in the completion summary.

**PulseCoach destination**

- `core-engine`: `OneRepMaxEstimator`.
- `core-database-phone`: derived record or query with formula version.
- `app-phone`: history/detail/summary.

**Classification**: Later.

**Tests to preserve**

- Exact formula values, one-decimal rounding, 12-rep cap, invalid input.
- Highest estimate can come from a lighter higher-rep set.
- Unchecked and `confirmedWorkingWeight` values are ignored.
- First estimate is a record; equal/lower estimate is not.

## 10. Supersets and unilateral work

**Evidence**

- `frontend/src/lib/history.js:34-41,135-139,227-245`.
- `frontend/src/views/RoutineEdit.jsx:25-39,61-98`.
- `frontend/src/views/Workout.jsx:155-228,258-287`.

**Contract**

- Superset membership is represented by a group ID on consecutive prescriptions.
- Only adjacent equal IDs form a unit. Nonadjacent matching IDs are separate units.
- A singleton group ID is removed as orphaned.
- Moving/removing an exercise revalidates adjacency.
- During a superset, the current navigation unit contains all member exercises.
- Rest is not started after the last exercise if the unit is complete; openGym starts rest
  only while a unit remains incomplete. PulseCoach should replace this with an explicit
  template-defined `restAfterRoundSeconds`, because inferred rest behavior is ambiguous.
- Per-side reps are stored as total reps. Display may show `total / 2`; odd historical totals
  display `.5` rather than hiding imbalance.
- New per-side targets are always even and progress in increments of two.

**PulseCoach destination**

- `core-model`: `supersetGroupId`, `isPerSide`, optional `restAfterRound`.
- `core-engine`: grouped transition rules.
- `app-wear`: compact grouped UI.

**Classification**: Later unless supersets are part of the private-alpha template catalogue.

**Tests to preserve**

- Adjacent grouping, orphan cleanup, reorder behavior, nonadjacent IDs.
- Per-side odd historical display, even new target, +2 progression.
- Superset completion and rest transition under partial/complete rounds.

## 11. Rest timers and cue behavior

**Evidence**

- `frontend/src/store/useUI.js:1-129`: timer state and callbacks.
- `frontend/src/components/RestTimer.jsx:6-55`: controls.
- `frontend/src/lib/sound.js:1-27`: beep/haptic patterns.

**Contract extracted from openGym**

- One rest timer and one timed-work timer are mutually exclusive.
- Starting work cancels rest. Starting rest cancels previous rest.
- Rest defaults to profile setting and offers -15 seconds, +15 seconds, and Skip.
- Reducing below or equal to zero behaves as Skip; negative duration is never stored.
- Countdown cue occurs at 3, 2, 1 seconds.
- Completion uses three ascending sounds and vibration.
- Timed-work early completion records actual elapsed time; cancel records nothing.
- Timer UI shows `m:ss` and progress `remaining / total`.

**Native replacement**

- Watch owns timers using elapsed realtime and persisted start/checkpoint data.
- Cue scheduling is an engine result, not a UI interval callback.
- The watch renders haptics. The phone renders allowlisted TTS cue keys.
- Rest changes are idempotent watch commands and checkpoint immediately.
- Phone disconnection cannot alter expiry or completion.
- On restore, recompute from monotonic time where valid; otherwise pause for confirmation.

**PulseCoach destination**

- `core-engine`: timer reducer and cue rules.
- `app-wear`: service, haptics, UI.
- `app-phone`: TTS cue renderer.

**Classification**: MVP.

**Tests to preserve**

- Work/rest mutual exclusion.
- +/-15 and skip-to-zero.
- 3/2/1 cue boundaries and duplicate-tick suppression.
- Early finish records actual time; cancel records none.
- Process death, reboot, pause, disconnect, and stale cue expiry.

## 12. History, streaks, body weight, and muscle balance

### 12.1 History and calendar

**Evidence**

- `frontend/src/sheets.jsx:752-820`: detail, deletion, calendar, monthly totals.
- `frontend/src/components/Heatmap.jsx:6-57`: 52-week activity view.
- `frontend/src/lib/history.js:206-258`: volume, completion counts, week streak.

**Contract**

- History is chronological and session detail shows date, known duration, volume, body weight,
  completed set labels, and PRs.
- Unknown duration is omitted rather than displayed as zero.
- Calendar days distinguish completed, planned, and date-overridden routines.
- Monthly aggregate: session count, duration, and reps volume.
- 52-week heatmap intensity uses quartiles of nonzero daily training minutes, not global fixed
  thresholds.
- Weekly streak counts consecutive ISO calendar weeks containing at least one workout; a
  missing current week does not break a streak until evaluating an earlier week.

Destination: `core-database-phone` queries and `app-phone` history.  
Classification: MVP for list/detail; calendar, heatmap, and streak are later.  
Tests: unknown duration, multiple sessions/day, ISO year boundary, current-week gap, quartiles
with identical/empty samples.

### 12.2 Body weight

**Evidence**: `frontend/src/sheets.jsx:87-128,228-252`; `frontend/src/views/Home.jsx:14-143`.

**Contract**

- At most one manual bodyweight record per local calendar date; a new entry that day updates
  value and timestamp.
- Records remain sorted by date.
- Workout start may ask for bodyweight but permits `Start without weighing in`.
- Recent manual entries can be deleted individually.
- Target weight is optional and affects presentation only: direction coloring and a chart line.
- Target proximity never changes workout or safety behavior.

Destination: `core-database-phone` wellness samples and `app-phone`.  
Classification: Later, or sourced through optional Health Connect in Milestone 4.  
Tests: same-day replacement, skip weigh-in, deletion, timezone/date boundary, target direction.

### 12.3 Muscle balance

**Evidence**

- `frontend/src/lib/muscles.js:14-143`: taxonomy mapping and load.
- `frontend/src/views/Stats.jsx:23-78`: windowing and hard-set filter.

**Contract**

- Normalize catalogue synonyms to 18 drawable groups.
- Primary muscle weight = 1.0; secondary = 0.4.
- If no recognized muscle exists, use body-part fallback; truly undrawable groups are omitted.
- Effective load is completed set count times muscle weight, not kilograms moved.
- Routine preview uses planned sets; active preview uses completed sets; history uses completed
  sets, optionally only hard sets.
- Relative display levels 0..4 are normalized against the highest-loaded muscle in the same
  period.
- Rank trained muscles descending and list untrained groups in anatomical order.

Destination: `core-engine` analytics and `app-phone` body map.  
Classification: Later.  
Tests: synonym mapping, fallback, secondary 0.4, no-data, tied rank, hard-set filter.

## 13. Scheduling and templates

**Evidence**

- `frontend/src/lib/history.js:161-171`: effective routine.
- `frontend/src/sheets.jsx:46-55,700-747`: starter, weekly assignment, date override.
- `frontend/src/lib/starter.js:5-13`: PPL template.
- `frontend/src/lib/mobile.js:37-59`: reminder schedule.

**Contract**

- Weekly schedule maps weekday to routine or rest.
- A date override may select a different routine, explicit rest, or return to weekly default.
- Date override wins; invalid/missing routine references fall back to weekly default only when
  no explicit rest override exists.
- Calendar is Monday-first, while stored weekday values must use an explicit enum rather than
  platform integer conventions.
- Loading the starter template creates fresh routine IDs and assigns Push Monday, Pull
  Wednesday, Legs Friday.
- The exact openGym starter content is:
  - Push: barbell bench press `0025` 4x8; barbell incline bench press `0047` 3x10;
    dumbbell standing overhead press `0426` 3x10; dumbbell lateral raise `0334` 3x12;
    cable triceps pushdown `0241` 3x12; chest dip `0251` 3x10.
  - Pull: cable lat pulldown `2330` 4x10; barbell bent-over row `0027` 4x8;
    cable rope seated row `1323` 3x10; barbell curl `0031` 3x10;
    dumbbell hammer curl `0313` 3x12.
  - Legs: barbell full squat `0043` 4x8; barbell Romanian deadlift `0085` 3x10;
    sled 45-degree leg press `0739` 3x12; lever leg extension `0585` 3x12;
    lever lying leg curl `0586` 3x12; lever standing calf raise `0605` 4x15.
- These are product defaults, not individualized safety recommendations. PulseCoach must run
  them through template review, experience-level constraints, readiness rules, and the user's
  available equipment before offering them.
- Importing/loading a template adds routines; it does not overwrite existing routines unless
  the user explicitly chooses schedule replacement.
- Reminder is sent only on scheduled workout days. The stored timezone updates on travel.

PulseCoach safety overlay:

- The deterministic daily planner may replace a scheduled routine with a lower-intensity or
  rest recommendation based on readiness/pain rules.
- User confirmation produces the immutable daily snapshot.
- Schedule is preference, not authority over an accepted active watch session.

**PulseCoach destination**

- `core-model`: `Weekday`, `WeeklySchedule`, `DateOverride`.
- `app-phone`: plan/calendar/settings.
- `core-engine`: daily-plan resolver.

**Classification**: MVP for preferred days and daily plan; manual arbitrary routine scheduling
and plan sharing are later.

**Tests to preserve**

- Date routine override, explicit rest, clear override, dangling routine.
- Monday-first locale-independent display.
- Starter load uses fresh IDs and does not mutate an existing routine.
- Timezone change reschedules future reminders.

## 14. Custom exercise lifecycle and tombstones

**Evidence**

- `frontend/src/sheets.jsx:345-456`: create, edit, delete, usage filtering.
- `frontend/src/lib/exercises.js:18-28,46-52`: dynamic index and missing fallback.

**Contract**

- Custom exercise supports name, body part, and optional 1,000-character description.
- It participates in planning, logging, PRs, analytics, and search without requiring media.
- Search covers name, target, equipment, and custom description.
- Filter options are derived from the current result set; an equipment filter that becomes
  impossible is cleared.
- "Chosen" ranking sorts by use count, then name.
- Deletion is blocked while the exercise exists in the active session.
- Deletion removes the definition from routines, cleans orphaned supersets, removes weight
  suggestion state, and preserves completed history by stamping the historical display name.

**Native tombstone replacement**

openGym performs destructive in-place deletes and has no cross-device tombstone. PulseCoach
must use a versioned tombstone:

```text
DeletionTombstone
  entityType
  entityId
  deletedAt
  originDeviceId
  sequence
  schemaVersion
```

- Phone-owned custom exercise deletion is transferred to the watch.
- Watch acknowledges durable application.
- Historical snapshots remain readable.
- Replayed old plans cannot resurrect deleted definitions.

**PulseCoach destination**

- `core-model`, `core-protocol`, `core-database-phone`, watch session store.

**Classification**: Later for arbitrary custom exercises; tombstone infrastructure is MVP
because the PulseCoach spec already requires deletion propagation.

**Tests to preserve**

- Active-session deletion blocked.
- Routine references removed, history retained, name readable.
- Tombstone replay idempotent; old plan cannot resurrect entity.

## 15. Imports, backups, and plan sharing

### 15.1 Workout and bodyweight import

**Evidence**

- `frontend/src/lib/import-csv.js:31-540`.
- `frontend/src/sheets.jsx:138-225`: preview-before-write UX.
- `frontend/src/lib/import-effort.test.js:14-143`.

**Contract**

- Parse quoted CSV fields, embedded commas/newlines, doubled quotes, BOM, and CRLF.
- Detect FitNotes Android/iOS, Strong, and Hevy by headers; otherwise use loose aliases.
- Date formats: ISO date/time, day-month-name-year, month-name-day-year, and numeric
  day-first unless one component makes month/day unambiguous.
- Exercise matching order: curated aliases, exact normalized word bag, then unique candidate
  containing all query words with at most two extra words. Ties remain unmatched.
- Never guess among ambiguous exercises. Create a custom imported definition instead.
- Bad rows are counted and skipped; one bad row does not fail the file.
- Warm-up rows are counted for the preview but currently remain imported as ordinary sets.
- Group all rows on the same date into one imported session. This is a known limitation for
  users with multiple same-day workouts and must be corrected natively by grouping on source
  workout ID/name/start when available.
- Missing imported start time defaults to 18:00; missing duration remains unknown.
- RIR wins when both effort columns exist. RPE 0 is absent; RIR 0 is valid. Ratings cap at 10.
- Preview before commit shows range, sessions/sets, matched/custom counts, skipped rows,
  unit conversion, effort, duplicates, and unmatched names.
- Import is idempotent. openGym treats an existing date as duplicate; PulseCoach must use a
  content/source fingerprint so valid multiple sessions on one date are preserved.
- Imported weight suggestions are seeded from the newest imported load.
- Apple Health bodyweight import keeps the last record per date and scans without building a
  full DOM.

Destination: `app-phone` import service and Room transaction.  
Classification: Later.  
Tests: all parsers and edge cases above, plus same-day multi-session and import fingerprint.

### 15.2 Full backup

**Evidence**: `frontend/src/views/Settings.jsx:25-48,171-184`.

**Contract**

- Export all locally owned state to a versioned user-initiated backup.
- Import is destructive replacement only after schema validation, migration, preview, and
  confirmation.
- openGym only checks for `workouts` and `routines`; native PulseCoach must require envelope,
  schema version, checksum, app version, exported timestamp, and record counts.
- Import uses a single Room transaction and preserves the prior database until commit succeeds.
- Health Connect data is not assumed to be restored from app backup.

Destination: `app-phone` backup service.  
Classification: Later/private-alpha hardening.  
Tests: unknown schema, corrupt checksum, rollback on failure, empty backup, older migration.

### 15.3 Plan bundle

**Evidence**: `frontend/src/lib/plan-share.js:16-270`.

**Contract**

- Plan bundle contains routines, optional weekly schedule, and only referenced custom exercises.
  It excludes workout history, bodyweight, profile, and settings.
- Format version is mandatory.
- Preserve mode where omission would reinterpret data, especially timed mode.
- Include only meaningful optional fields and all progression/superset semantics.
- Import drops unresolved exercise IDs and reports count.
- Reuse an existing custom definition only when normalized name and body part match.
- Always assign new routine IDs. Remap custom and routine foreign keys.
- Optional schedule application replaces the whole week; it never partially mixes imported
  and existing schedules.
- Print/export escapes user strings and keeps exercise/superset units together.

Destination: `core-protocol` share schema and `app-phone` import/export UI.  
Classification: Later.  
Tests: ID remapping, duplicate custom reuse, unresolved drop, schedule replace, HTML/text
escaping, mode preservation, round-trip.

## 16. Notifications and settings

**Evidence**

- `frontend/src/store/useStore.js:8-19`: defaults.
- `frontend/src/views/Settings.jsx:111-205,207-329`: preferences and reminders.
- `frontend/src/lib/mobile.js:37-59`: native reminder generation.

**Contract**

Profile preferences relevant to PulseCoach:

```text
displayUnit: KG | LB
languageTag
spokenCuesEnabled
restSeconds
effortScale: OFF | RIR | RPE
bodyDiagramVariant
theme
accent
exerciseMediaSize
reminderEnabled
reminderLocalTime
reminderZoneId
```

- Defaults inherited from openGym where relevant: kg, 90-second rest, sound on, dark theme,
  English, effort unset/off, reminder off at 08:00.
- Supported rest choices in openGym are 60, 90, 120, 150, and 180 seconds; native templates
  may carry explicit values and user overrides.
- Language switches UI strings immediately. Missing exercise instruction packs fall back to
  English while UI remains localized.
- Reminder permission is requested only when the user enables reminders.
- One reminder is scheduled per planned weekday and canceled/rescheduled after plan, time, or
  timezone changes.
- If permission is denied, the setting remains off and the UI reports failure.
- Reminder text contains the routine name but no health metrics.

Native replacement:

- Use AlarmManager/WorkManager according to exactness needs and target SDK policy. Do not request
  exact-alarm permission merely to match openGym; workout-day reminders do not require exact
  delivery.
- Active-workout cues are not reminder notifications. They come from foreground services and
  watch events.
- TTS uses Android audio focus and current media route; no Web Audio behavior is ported.

Destination: `app-phone` settings, reminder scheduler, cue service.  
Classification: MVP for language, units, spoken cues; scheduled workout reminders later.  
Tests: permission denied/revoked, timezone travel, disabled reminder cancellation, no routine,
localization fallback.

## 17. Accessibility and input ergonomics

**Evidence**

- `frontend/src/components/ui.jsx:1-280`: controlled fields, roles, state, keyboard slider.
- `frontend/src/components/Modals.jsx:4-76`: drag arbitration and locked destructive flows.
- `frontend/src/components/Media.jsx:8-42`: media controls and alt behavior.
- `frontend/src/components/TabBar.jsx:8-43`: persistent labeled navigation.
- `frontend/src/index.css`: `focus-visible`, reduced-motion, safe-area, touch-action rules.

**Contract**

- Minimum interactive touch target is 48 dp in native PulseCoach.
- Icon-only actions have content descriptions; core navigation retains visible icon+text labels.
- Switches, checkboxes, segmented choices, and sliders expose semantic role, value/state, and
  disabled state.
- Numeric fields use appropriate decimal/numeric keyboards and select all on deliberate edit.
- Sliders support keyboard/accessibility increment/decrement and expose min/max/current.
- Destructive or required sheets cannot dismiss through backdrop/swipe.
- A drag that starts on a slider belongs to the slider, not the containing sheet.
- Opening a modal traps focus semantically; dismissal restores prior focus.
- Reduced-motion preference disables nonessential animation.
- Safe-area insets are respected on phone and watch.
- Exercise animation has play/pause and persistent minimize/expand state. Decorative thumbnails
  have empty descriptions; instructional media has the exercise name.
- Color is never the only state indication.
- Fatal UI rendering failure must preserve access to recovery and active-session state.

Destination: `app-phone` and `app-wear` Compose components.  
Classification: MVP.  
Tests: TalkBack order/labels, switch/checkbox state, large font, 48 dp targets, focus restoration,
reduced motion, screen-off workout controls, watch rotary/scroll behavior.

## 18. Demo and deterministic fixtures

**Evidence**

- `frontend/src/lib/demoSeed.js:1-180`.
- `frontend/src/lib/demoSeed.test.js:16-112`.

**Contract**

- Fixtures are generated from a fixed seed, not checked-in mutable production records.
- openGym fixture shape:
  - 12 calendar weeks;
  - Mon/Wed/Fri Push/Pull/Legs;
  - twice-weekly bodyweight trending 82.4 to 78.3 kg toward target 77;
  - deterministic missed sessions;
  - progressive loads;
  - a visible deload week;
  - mixed early RPE and later RIR;
  - partial effort coverage;
  - one never-rated exercise;
  - hard and easy muscle groups;
  - a date override on a rest day when needed.
- The fixture must exercise empty, partial, normal, PR, deload, imported/mixed-scale, and
  historical analytics states.
- Fixture IDs and timestamps are deterministic within a test clock.
- Demo fixtures never ship into production persistence or diagnostics.

Destination: test fixtures for `core-engine`, phone previews, and Compose previews.  
Classification: MVP test infrastructure.  
Tests: deterministic equality, >400 completed sets, effort coverage 70%-95%, hard-set proportion
30%-90%, at least 10 weekly points, visible deload difference >1 RIR, and one unrated exercise.

## 19. Test preservation matrix

The following existing suites are behavior evidence and should be translated to Kotlin tests:

- `frontend/src/lib/history.test.js:12-399`
  - mode fallback/override, labels, effort input, bodyweight/per-side semantics, default targets,
    mode-safe set carry-forward, volume.
- `frontend/src/lib/progression.test.js:26-454`
  - session success, stall reset, policy precedence, exact increments/deloads, bodyweight ceiling,
    Greyskull, double progression, timed progression, legacy history, non-destructive application.
- `frontend/src/lib/effort.test.js:17-174`
  - scale normalization, partial coverage, minimum samples, weekly trend, histogram, hard sets.
- `frontend/src/lib/onerm.test.js:4-148`
  - formulas, cap, validity, best-set semantics, chronology, PR detection.
- `frontend/src/lib/import-effort.test.js:14-143`
  - Hevy/Strong RPE, RIR, blank/zero/junk/cap, precedence, cardio exclusion, backup round-trip.
- `frontend/src/lib/demoSeed.test.js:16-112`
  - representative deterministic fixture properties.
- `frontend/src/lib/wakelock.test.js:50-115`
  - do not port Wake Lock code; translate intent into foreground-service/screen-policy tests.

Additional native-only suites required:

- Watch-authoritative state and phone-mirror non-authority.
- Data Layer duplication, reordering, reconnect, stale cue suppression, and acknowledgement.
- Room migration, transaction rollback, active-session checkpoint, reboot recovery, tombstones.
- Foreground service, notification controls, Health Services capability/permission degradation.
- TTS initialization, audio focus, route change, unavailable language, expired cues.
- Real-device battery, latency, disconnect, screen-off, process-death, and route-change matrix.

No openGym browser test proves these native guarantees.

## 20. Explicit conflicts and native replacements

| openGym implemented behavior | Why it conflicts | PulseCoach replacement |
|---|---|---|
| `Date.now()` plus JavaScript `setInterval` for work/rest/elapsed timers (`useUI.js:38-128`, `Workout.jsx:47-54`) | Wall clock can change; background execution is not reliable | Watch foreground service, elapsed realtime, persisted checkpoints |
| Phone/global state is the active-session authority (`useStore.js:32-193`) | Violates watch authority and offline watch continuation | Serial watch engine; phone sends commands and mirrors snapshots |
| Debounced localStorage and flat JSON file (`useStore.js:32-71`, `mobile.js:16-31`) | No transactional checkpoint or migration safety | Room/transactional watch store; normalized phone Room schema |
| Web Audio beeps and browser vibration (`sound.js`) | No native audio focus, TTS, route handling, or screen-off guarantee | Phone TTS service plus watch haptics |
| Web Push fallback for rest completion (`useUI.js:7-10`) | Introduces backend dependency and stale delayed cues | Local foreground execution; cue expiry and reconnect reconciliation |
| `navigator.wakeLock` (`wakelock.js`) | Browser lifecycle workaround, not a workout service | Ongoing activity and foreground services; screen policy is optional UI |
| Remote activity heartbeat (`Workout.jsx:230-258`) | Violates private-alpha local-only design | Local diagnostic counters without health payloads |
| Destructive in-place deletes | Cannot reconcile phone/watch replay | Versioned tombstones with durable acknowledgement |
| Unit setting relabels values without conversion (`Settings.jsx:111-124`) | Can reinterpret health/training data | SI storage plus display conversion |
| Date-only import deduplication (`import-csv.js:507-528`) | Drops legitimate same-day sessions | Source/content fingerprint and stable imported-session IDs |
| Full-state backup accepted by shape only (`Settings.jsx:34-48`) | Unsafe migration and corruption behavior | Versioned, checksummed envelope and atomic restore |
| Exercise media from openGym build pipeline | Third-party media is not MIT | Use independently licensed media or no media |
| Passkey account, whole-state server sync, and admin dashboard (`useStore.js:83-151`, `Settings.jsx:54-105`, `Admin.jsx`) | Conflicts with the private alpha's no-account/no-backend boundary and sends user state off-device | Reject for MVP; design separately only if cloud accounts enter scope |

## 21. Exact changes recommended for the PulseCoach implementation spec

The parent should update `personal-ai-training-coach-implementation-spec.md` as follows:

1. In section 3.3, explicitly add reps-mode strength prescriptions, unloaded/added-weight
   bodyweight semantics, per-side totals, and optional superset groups. Keep automatic rep
   counting out of scope.
2. In section 6.1, replace the single `ManualSet(sets, restSeconds)` shape with a native
   `StrengthExercise`/`SetTarget` model containing exercise ID, set count, target reps, optional
   load, per-side flag, superset group, progression policy/version, and rest-after-round.
3. In section 6.2, add `prescriptionSnapshot`, ordered set results, completed-set state,
   optional RIR/RPE, confirmed working weight, and historical exercise name to session data.
4. In section 6, add stable exercise catalogue/custom-exercise models and missing-definition
   rendering requirements. State that exercise media requires separate licensing.
5. In section 7, add watch events for complete/edit/add/remove set and add exercise, and specify
   partial/no-set finish confirmation and aborted-session preservation.
6. In section 8, add rest timer +/-15/skip behavior, timed-set early finish/cancel behavior,
   work/rest mutual exclusion, and explicit superset transition rules.
7. In section 11, distinguish the readiness-based daily planner from the optional strength
   progression engine. Add versioned, explainable progression decisions and keep all readiness,
   pain, ceiling, and recovery gates authoritative.
8. Add a post-MVP progression appendix with the exact Linear, Greyskull, Double, Timed,
   unloaded-bodyweight, increment, stall, and deload contracts from section 7 of this document.
9. In section 10, add normalized exercise, routine, prescription, set-result, custom-exercise,
   import-receipt, PR, and deletion-tombstone tables. Preserve historical snapshots after
   definition deletion.
10. In sections 10.3 and 15, specify versioned tombstones with watch acknowledgement and
    protection against resurrection by replayed plans.
11. In section 14, add exercise library/search, custom exercise lifecycle, locale-resilient
    numeric fields, effort preference, partial-workout finish confirmation, and accessibility
    semantics. Mark advanced analytics as later.
12. In section 18, add Kotlin ports of all seven openGym behavior suites and deterministic
    multi-week fixture requirements. Explicitly state that browser Wake Lock tests translate
    to native foreground-service and screen-off tests rather than code reuse.
13. Add a later interoperability milestone covering preview-before-import, Strong/Hevy/FitNotes
    CSV, Apple Health bodyweight export, stable import fingerprints, versioned backup, and plan
    bundle ID remapping.
14. Correct any future asset plan to state: MuscleMap geometry is MIT from its upstream;
    exercises-dataset code/schema/text/translations are MIT; Gym visual images/videos are
    excluded and blocked without independent permission.
15. In section 12, keep openGym's countdown and timer-control behavior, but implement cues through
    watch haptics and phone TTS with expiry/deduplication rather than beeps or Web Push.
16. In section 20, add acceptance criteria for partial-finish confirmation, historical plan
    snapshot integrity, custom-definition deletion without history loss, SI/display-unit
    correctness, and deterministic progression rationale.
