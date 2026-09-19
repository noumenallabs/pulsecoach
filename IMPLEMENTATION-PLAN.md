# PulseCoach TDD Implementation Plan

Status: execution plan  
Date: 2026-09-15  
Drives: `personal-ai-training-coach-implementation-spec.md` (the spec) and
`opengym-native-port-contracts.md` (the contracts)

## 0. How to read this plan

Every phase below is executed red → green → refactor:

1. **Red** — write the listed test cases first and run them. They must fail for
   the right reason (missing type, unimplemented function), not a compile error
   in the test itself.
2. **Green** — implement the minimum production code that makes the tests pass.
3. **Refactor** — remove duplication and dead code with the suite still green.

The suite must be green at the end of every phase. No phase begins with a red
suite.

Traceability notation: `S<spec section>` refers to the implementation spec;
`C<section>` refers to the native port contracts document.

## 1. Environment and build decisions

Verified locally before writing any code:

| Item | Value |
|---|---|
| JDK | Temurin 17.0.8 |
| Gradle | 9.4.1 (cached in `~/.gradle/wrapper/dists`) |
| Android Gradle Plugin | 9.2.1 (cached) |
| Kotlin | 2.2.10 (cached) |
| Android SDK | API 36 + 36.1, build-tools 36.0.0 |
| Network | Maven Central + Gradle distributions reachable |

Spec §3.2 fixes the build shape:

- Kotlin + Gradle Kotlin DSL, dependencies pinned in a version catalog.
- Phone minSdk 28, watch minSdk 30, compile/target SDK from the installed
  stable SDK (36).
- Development application ID `com.example.pulsecoach`.

Module graph from spec §5.2 is implemented exactly as specified:

```text
:app-phone
:app-wear
:core-model
:core-engine
:core-protocol
:core-database-phone
```

**Testability rule that shapes the whole design.** Spec §5.2 requires
`core-engine` to have *no Android, database, network, clock, or Text-to-Speech
dependency*. Therefore every rule that could be unit tested — plan validation,
the state machine, cue rules, the planner, progression, e1RM, muscle balance —
lives in `:core-engine` and `:core-model`, which are pure Kotlin JVM modules
with a JUnit dependency only. Android concerns (Compose, Health Services, Data
Layer, Room, TTS) stay in the app modules and are covered by Robolectric or
instrumentation tests.

Consequence: the great majority of the spec's acceptance criteria are provable
without a device, and the device-dependent criteria (spec §20.13, §20.14,
§20.15, §20.17) are explicitly out of scope for this automated suite and are
called out in §17 below.

Pinned versions live in `gradle/libs.versions.toml`.

## 2. Phase order and rationale

The order follows the spec's own milestones (§19) but front-loads the pure
domain so that a large body of tests exists before any Android code:

| Phase | Content | Spec milestone | Contract section | Status |
|---|---|---|---|---|
| 0 | Project scaffold + empty green suite | Milestone 0 | — | ✅ complete |
| 1 | `core-model` domain types | Milestone 1 | C3, C6 | ✅ complete — 151 tests |
| 2 | Plan validation | Milestone 1 | C3.2 | ✅ complete — 39 tests |
| 3 | Workout state machine | Milestone 1 | C4, C5, C11 | ✅ complete — 102 tests |
| 4 | Cue rules | Milestone 1 | C11 | ✅ complete — 62 tests |
| 5 | Planner + progression + e1RM + supersets | Milestone 1 & 4 | C7, C9, C10 | ✅ complete — 131 tests |
| 6 | `core-protocol` sync | Milestone 3 | C14 | ✅ complete — 64 tests |
| 7 | `core-database-phone` | Milestone 3 & 4 | C12, C14 | ✅ complete — 43 tests |
| 8 | `app-phone` / `app-wear` | Milestone 2, 3, 5 | C16, C17 | ✅ complete — 82 tests |
| 9 | Demo and deterministic fixtures | Milestone 1 & 4 | C18 | ✅ complete — 49 tests |
| 10 | Muscle balance | Milestone 4 | C12.3 | ✅ complete — 23 tests |
| 11 | Scheduling and templates | Milestone 1 | C13 | ✅ complete — 55 tests |
| 12 | Cardio mode tests (C5.3 gap) | Milestone 1 | C5.3 | ✅ complete — 9 tests |

Running total: **810 tests, 0 failures** (`:core-model` 167, `:core-engine` 454,
`:core-protocol` 64, `:core-database-phone` 43, `:app-phone` 65, `:app-wear` 17).
A clean `./gradlew test` passes, `./gradlew testDebugUnitTest` passes for all three
Android modules, and both `:app-phone:assembleDebug` and `:app-wear:assembleDebug`
produce APKs. The full build compiles with **zero warnings**.

The per-phase figures sum to the module totals exactly, which is the check that
caught the phase-3/5 split being wrong: `WorkoutEngineRestAndSupersetTest` is a
supersets suite (contract C10) but sat in the "workout state machine" phase,
which claims only C4, C5 and C11. Supersets belong to phase 5, which already
listed C10. Phase 3 is therefore 102 tests rather than 120, and phase 5 is 131
rather than 111 — the module totals were never wrong, only their attribution.

Per-phase counts in this table are the verified class totals from
`build/test-results`, not running estimates; the phase-2 to phase-5 figures were
corrected against those reports when phases 9 to 11 were added, because the
earlier numbers had drifted from the suite they described (the module totals
were right, the breakdown was not). The phase-5 row also previously claimed
contract C13, which is scheduling and now has its own phase 11 — a labelling
error that made scheduling look covered when it was not.

Phases 9 to 11 were added after a self-audit of the "all phases complete" claim.
That audit found three sections of the contracts document with no implementation
and, worse, no traceability in this plan:

- Contract 18 ("Demo and deterministic fixtures", classified *MVP test
  infrastructure*) — phase 9.
- Contract 12.3 ("Muscle balance") — phase 10. Classified *later*, but §8.4
  below already listed its tests, so leaving it unimplemented was a genuine gap
  rather than a documented exclusion.
- Contract 13 ("Scheduling and templates", classified *MVP for preferred days
  and daily plan*) — phase 11. Entirely absent: no `Weekday` enum, no
  `WeeklySchedule`, no date overrides, and no starter template.

The common shape of all three is worth naming, because it is the failure mode
this plan is now structured to prevent: **the work was not omitted deliberately,
it was omitted invisibly.** Nothing in the plan said "contract 18 is out of
scope"; the section simply never appeared. §16 of this plan is the mechanism
that closes that class of gap.

Rationale for this order rather than the spec's milestone order:

- The engine (phases 3–5) is the highest-risk component and the one the spec
  devotes the most acceptance criteria to (§20.2, §20.18, §20.19, §20.20,
  §20.23). It must be proven before anything depends on it.
- `core-protocol` (phase 6) depends on frozen model serialization, so it
  follows `core-model`.
- Persistence (phase 7) depends on the protocol types it stores, so it follows
  the protocol.
- Android (phase 8) is the thinnest layer because all decision logic was
  already extracted into the earlier phases. This is deliberate: it keeps the
  untestable surface as small as possible.

## 3. Phase 0 — Scaffold

**Deliverable:** a buildable multi-module project with an intentionally trivial
passing test in each pure module.

**Tests written first:**

- `core-model/src/test/kotlin/.../ModuleSmokeTest.kt` — asserts a placeholder
  value. Exists only to prove the toolchain runs.

**Exit gate:** `./gradlew test` succeeds from a clean checkout.

## 4. Phase 1 — `core-model`

**Spec:** §5.2 (`core-model` has no Android dependency), §6.1–§6.6.  
**Contracts:** C3.1, C3.3, C6.

Immutable domain objects, identifiers, units, and validation. All types are
`data class`/`sealed interface` with `Instant` for wall-clock and `Long`
elapsed-millis for monotonic time (spec §5.3: "Elapsed time, not wall-clock
time, drives active timers").

### 4.1 Identifiers

| Test | Source |
|---|---|
| IDs are ULID/UUIDv7-shaped and monotonically ordered within a generator | S §6.1 "IDs, not names, link definitions"; S §9.2 "UUIDv7 or ULID identifiers" |
| Two generated IDs are never equal | S §9.2 |

### 4.2 Units and conversion

| Test | Source |
|---|---|
| `1 lb == 0.45359237 kg` exactly | C §6 |
| kg ↔ lb round-trip stability across 10 000 random values within 1e-9 | S §20.22; C §6 |
| km ↔ mi round-trip stability | S §20.22 |
| Distance conversion covers m, km, cm, in, ft, yd, mi | C §6 |
| Unrecorded nullable values stay `null` and never become zero | C §6 |
| Changing display units leaves the stored SI value byte-identical | S §14.1 "never relabels an unchanged number"; C §6 |
| Display rounding is one decimal for ordinary weights | C §6 |

### 4.3 Effort scale

| Test | Source |
|---|---|
| RPE 8 converts to RIR 2 and round-trips without floating-point dust | C §8 |
| RIR 0 is valid and distinct from blank (`null`) | C §8 |
| RIR accepted range 0..10 in 0.5 steps; RPE 6..10 in 0.5 steps | C §8 |
| A value is capped at the scale maximum but not auto-floored while typing | C §8 |
| Stepping down from blank leaves blank; stepping below minimum clears | C §8 |
| Both values present → RIR wins | C §8 |
| `HARD_RIR == 3` | C §8 |

### 4.4 Exercise catalogue

| Test | Source |
|---|---|
| `defaultMode` is `CARDIO` for catalogue cardio entries, otherwise `REPS` | C §3.1 |
| An explicit prescription mode overrides the catalogue default | S §6.1; C §3.1 |
| An unknown mode never becomes a valid mode | S §6.1 "Unknown modes are rejected rather than guessed"; C §3.1 |
| Bodyweight default can be overridden in both directions | C §3.1 |
| Duplicate custom names differing only by case are rejected | S §6.1; C §3.1 |
| A custom exercise with a blank name or missing body part is rejected | C §3.1 |
| A description longer than 1 000 characters is rejected | C §3.1 |
| A deleted definition still renders with its persisted historical name | S §6.1; C §3.1 |

### 4.5 Plan and block model

| Test | Source |
|---|---|
| `WorkoutPlanSnapshot` is immutable (no setter, defensive `List` copy) | S §6.2; C §2 |
| Editing a routine after acceptance does not mutate the snapshot | C §2 |
| `SetTarget` variants expose only their own fields | S §6.3; C §3.3 |
| `SetResult` variants expose only their own fields | C §3.3 |
| `mode-specific result fields never cross modes` (compile-level + runtime copy) | S §6.3; C §3.3 |

### 4.6 Metrics

| Test | Source |
|---|---|
| A metric carries source timestamp, arrival timestamp, availability, unit | S §6.5 |
| Downsampling keeps at most one HR sample per 5 s | S §6.5 |
| Downsampling keeps at most one pace/speed/distance aggregate per 5 s | S §6.5 |
| Live-UI selection returns the latest available value, not every sample | S §6.5 |
| An unavailable or physiologically invalid HR sample is excluded from rules | S §6.5 |

### 4.7 Cue

| Test | Source |
|---|---|
| Priority ordering is stop/pause ack > safety > phase transition > countdown > motivational | S §6.6 |
| Cue payload carries a text key and arguments, never free-form speech | S §6.6 |
| Haptic pattern is one of the four required patterns | S §12.2 |

**Refactor step:** collapse repeated `require`/`init` validation into small
shared validators once three or more call sites exist.

## 5. Phase 2 — Plan validation

**Spec:** §6.2 validation list, §13.1.  
**Contracts:** C3.2.

| Test | Source |
|---|---|
| Exactly 1 and exactly 30 blocks are accepted; 0 and 31 rejected | S §6.2 |
| Total planned duration of 180 min accepted; 181 min rejected | S §6.2 |
| Timed duration 5 s accepted, 4 s rejected; 60 min accepted, 61 min rejected | S §6.2 |
| Repetitions 1 accepted, 50 accepted, 0 and 51 rejected | S §6.2 |
| A strength block with 1 prescription accepted, 10 accepted, 0 and 11 rejected | S §6.2 |
| Load must be positive when present; 0 and negative rejected; absent allowed | S §6.2 |
| RIR from 0 to 10 accepted; -0.5 and 10.5 rejected | S §6.2 |
| Unilateral repetition targets must be even: 8 accepted, 9 rejected | S §6.2; C §3.2 |
| A target zone is only allowed when the profile has a valid zone configuration | S §6.2 |
| Only consecutive manual-set blocks may share a superset group ID | S §6.2 |
| An unsupported `schemaVersion` is rejected before sync | S §6.2; S §9.4 |
| An unknown block type is rejected before sync | S §6.2 |
| Moving an exercise apart breaks adjacency and the orphaned group ID is removed | C §3.2, C §10 |
| A singleton superset group ID is removed as orphaned | C §10 |
| Non-adjacent equal group IDs are separate units, not one unit | C §10 |
| Per-side applies only to reps; switching to timed/cardio clears the flag | C §3.2 |
| Defaults: reps 3×10 load 0; timed 3×45 s load 0; cardio 1×20 min at 8 km/h | C §3.2 |
| `minimumReps <= targetReps`; a bodyweight maximum below the current target is rejected | C §3.2 |
| An invalid policy for the mode resolves to `OFF` | C §3.2, C §7.1 |

**Exit gate:** the validator is a pure function `validatePlan(plan, profile):
PlanValidationResult` with no exceptions used for control flow.

## 6. Phase 3 — Workout state machine

**Status: complete — 125 tests, 0 failures.**

| Test class | Tests | Covers |
|---|---|---|
| `WorkoutEngineLifecycleTest` | 20 | start, restore, idempotency, sequence numbering |
| `WorkoutEngineTimerTest` | 28 | phase timing, countdown cues, tick catch-up, pause/resume accounting |
| `WorkoutEngineSetCommandTest` | 31 | CompleteSet, EditSetResult, AddSet, RemoveSet, timed sets |
| `WorkoutEngineRestAndSupersetTest` | 20 | rest controls, superset advancement, SkipBlock |
| `WorkoutEngineTerminationTest` | 21 | EndWorkout confirmation, abort, terminal states |

Five defects were found by these tests and fixed in `WorkoutEngine` /
`ActiveSession` / `CuePriorityRules` — see the workspace memory log for
2026-09-15. In summary:

1. `remainingInPhase` returned elapsed time rather than remaining time, so no
   timer-driven block ever advanced.
2. `pause()` never recorded `pausedAtElapsedMs`, discarding all paused spans on
   resume.
3. Rest controls tried to change remaining time by shifting the phase anchor,
   which cannot work because `phaseDuration` derives from the block. Replaced
   with an explicit, checkpoint-safe `ActiveSession.restExtensionMs`.
4. `completeSet` recorded the result but never advanced the block, leaving the
   superset and rest-after-set paths unreachable.
5. `CuePriorityRules.selectForEmission` retained every non-countdown cue, so a
   lower-priority cue survived alongside the cue that should have suppressed it.

**Spec:** §7, §8.1, §5.3.  
**Contracts:** C4, C5, C11.

This is the phase with the largest test count and the one the acceptance
criteria lean on hardest.

### 6.1 Clock and events

`WorkoutClock.elapsedRealtimeMillis()` is injected (spec §5.3). Tests use
`FakeClock` whose value the test advances explicitly — never `Thread.sleep`,
never wall clock.

### 6.2 Lifecycle transitions

| Test | Source |
|---|---|
| `CREATED -> ACTIVE -> COMPLETING -> COMPLETED` is the happy path | S §7 |
| `ACTIVE -> PAUSED -> ACTIVE` resumes | S §7 |
| `ACTIVE -> ABORTED` and `PAUSED -> ABORTED` are both valid | S §7 |
| Every other transition in the matrix is rejected, including `COMPLETED -> ACTIVE` | S §7 "a completed or aborted session cannot return to active"; C §4.9 |
| `COMPLETING -> COMPLETED` requires finalization to have persisted | C §4.8 "clears active state only after durable finalization" |

### 6.3 Session start

| Test | Source |
|---|---|
| The session is persisted before the first active block transition | S §4.3.3; C §4.1 |
| A plan whose schema/engine version is unsupported cannot be started | S §4.2.5 |
| Start is rejected when a plan has not been acknowledged by the watch | S §4.2.4; C §19 |
| A start command is idempotent by command ID | S §7 "duplicate commands are idempotent by command ID" |

### 6.4 Timers and pause accounting

| Test | Source |
|---|---|
| Advancing the fake clock to the block boundary transitions the block | S §7 |
| Advancing one millisecond before the boundary does not transition | S §7 |
| Paused time is excluded from remaining time | S §7 |
| Remaining rest can never become negative | S §8.1 |
| Work and rest timers are mutually exclusive | S §8.1; C §11 |
| Resuming after 30 s paused leaves remaining time exactly as before | S §7 |
| Phase boundary observed within 1 s of the scheduled monotonic time | S §20.17 (unit-level portion) |

### 6.5 Rest controls

| Test | Source |
|---|---|
| `ExtendRest(15)` adds 15 s | S §7, §8.1 |
| `ReduceRest(15)` subtracts 15 s and clamps at zero | S §8.1; C §11 |
| `ReduceRest` past zero behaves as Skip | C §11 |
| `SkipRest` ends rest and enters the next work block | S §8.1 |
| A repeated rest adjustment with the same command ID applies once | S §7 |

### 6.6 Block and repetition advancement

| Test | Source |
|---|---|
| `SkipBlock` advances exactly one block | S §7 |
| `FREE` advances to the next block and finishes from the last one | S §7 |
| `COOLDOWN -> FINISHED` | S §7 |
| `RepeatedInterval` advances `repetitionIndex` then returns to WORK | S §6.2 |
| A superset advances to the next exercise in the group *without* rest | S §6.2 "the engine advances directly to the next exercise in the group"; C §10 |
| Rest starts only after the final exercise of the round | S §6.2; C §10 |
| Supersets are never inferred from adjacency without a group ID | S §6.2 |
| Superset and unilateral order survives pause, checkpoint, and restore | S §20.19 |

### 6.7 Set commands

| Test | Source |
|---|---|
| `CompleteSet` records a result and increments `lastEventSequence` | S §7 |
| `CompleteSet` on an already completed set is idempotent by command ID | C §4 "Duplicate completion/finish commands are idempotent" |
| `EditSetResult` overwrites an existing result without changing the set ID | S §7 |
| `AddSet` copies the most recent target for the same exercise | C §3.3 |
| `AddSet` beyond the prescription maximum is rejected | S §6.2 (1..10) |
| `RemoveSet` cannot take an exercise below one set | S §7 "An exercise always retains at least one set"; C §3.3 |
| `RemoveSet` preserves stable set IDs and ordered indices | S §7 "Set insertion and removal preserve stable set IDs and ordered indices" |
| `CompleteTimedSetEarly` records actual held time, minimum 1 s | S §8.1; C §5.2 |
| `CancelTimedSet` records nothing and leaves the set incomplete | S §8.1; C §5.2 |
| A manually checked timed result is accepted (externally timed) | C §5.2 |
| `AddExercise` during a freestyle session produces a valid snapshot | C §4.2 |
| RIR can be recorded only on reps sets | C §3.3 |
| `completed=false` is distinct from a completed set with zero reps | C §3.3 |

### 6.8 End, abort, and confirmation

| Test | Source |
|---|---|
| `EndWorkout` wins over a pending timer event in the same batch | S §7 |
| Ending with zero checked sets requires confirmation | C §4.5 |
| Ending with partially checked sets reports the unchecked count and requires confirmation | S §7; C §4.6; S §20.20 |
| A confirmed partial finish preserves the incomplete results verbatim | S §20.20 |
| `AbortWorkout` yields `ABORTED` and preserves the partial session | S §7 "aborting preserves the partial session instead of deleting it" |
| Finalization filters out exercises with no completed set | C §4.8 |
| Finalization does not silently mark an unfinished session complete | C §4.9 |

### 6.9 Checkpoint, restore, and idempotency

| Test | Source |
|---|---|
| Every accepted event increments `lastEventSequence` by exactly one | S §7 |
| A checkpoint is produced after every phase transition | S §7 |
| A checkpoint is produced after pause and after resume | S §7 |
| A checkpoint is produced after manual set completion | S §7 |
| A checkpoint is produced at least every 30 s while active | S §7 |
| `restore(snapshot)` reproduces the identical in-flight state | S §5.3, §7 |
| Restore recomputes remaining time from the persisted monotonic checkpoint | S §7 |
| An invalid monotonic checkpoint pauses for user confirmation rather than guessing | S §7; C §4 |
| Restore never silently marks an active session complete | S §16; C §4 |
| Duplicate commands are idempotent by command ID | S §7 |
| Out-of-order stale events are rejected or ignored, never applied backwards | S §7; S §18.1 |

### 6.10 Volume, completion, and PR classification

| Test | Source |
|---|---|
| Reps volume sums `weight × reps` for completed reps sets only | C §3.3 |
| Timed, cardio, and unloaded bodyweight sets add zero to legacy volume | C §3.3 |
| Unchecked sets contribute nothing to completion, volume, PRs, or effort | S §6.3; C §3.3 |
| Per-side sets use stored total reps with no multiplier | S §6.3; C §3.3 |
| The greatest confirmed or completed load becomes the next session's default | C §3.3 |
| A confirmed working weight alone does not produce an e1RM | C §3.3 |
| Absolute-load PRs and estimated-1RM PRs are tracked separately | S §11.3; C §9 |
| The e1RM badge is not duplicated when the same exercise already has a load PR | C §9 |
| First valid estimate is an e1RM record; an equal or lower estimate is not | C §9 |

**Refactor step:** extract the reducer into one `when(event)` over a sealed
command hierarchy, and keep all duration math in a single `ElapsedCalculator`.

## 7. Phase 4 — Cue rules

**Spec:** §6.6, §8.1, §8.2, §8.3, §4.5.  
**Contracts:** C11.

**Status: complete — 62 tests, 0 failures** (`CueRulesTest` 22,
`ZoneCoachingTest` 24, `SensorLossAndCeilingTest` 16).

### 7.0 Defects found and fixed during this phase

Each of these was caught by a test that failed first. They are recorded
because they are the evidence that the loop was discriminating rather than
decorative.

| # | Defect | Consequence if shipped | Test that caught it |
|---|---|---|---|
| 1 | `CueEvent.selectForEmission` kept every non-countdown candidate instead of only the best rank | Every low-priority cue would be spoken alongside the important one | `CueRulesTest` — emission selection |
| 2 | Zone dwell timers were anchored to the *evaluation* instant, not to the first sample of the run | No dwell rule could ever accumulate; coaching was silently dead | `ZoneCoachingTest` — dwell tests |
| 3 | Ceiling dwell was reset inside `evaluateCeiling` after being set | The 10 s ceiling could never be reached; a safety rule was unreachable | `SensorLossAndCeilingTest` — ceiling dwell |
| 4 | Recovery required `pendingResumeSamples >= 2` *and* `!signalLostEmitted`, which is contradictory mid-episode | Coaching could never resume after a sensor loss | `ZoneCoachingTest` — resume |
| 5 | The loss episode was cleared by any single usable sample, bypassing the two-sample rule | One stray reading would resume coaching on untrusted data | `SensorLossAndCeilingTest` — two samples 19 s apart |

Defect 5 in particular was found only after correcting my own test premise: the
first version of the test fed three samples where it meant to feed one, because
the shared `feed` helper defaults to `count = 3`. The helper now documents that
its final sample lands *at* the supplied instant, and the two call sites that
mean "exactly one reading" pass `count = 1` explicitly.

### 7.1 Timer cues

| Test | Source |
|---|---|
| Required cues are emitted: started, block started, 10 s remaining, 3/2/1 countdown, set completed, paused, resumed, cooldown started, completed | S §8.1 |
| A countdown cue is suppressed when a higher-priority cue would overlap | S §8.1 |
| Repeated ticks at the same second do not duplicate a cue | C §11 |
| Cue sequence numbers are strictly increasing within a session | S §6.6 |

### 7.2 Priority, expiry, deduplication

| Test | Source |
|---|---|
| Priority order is stop/pause ack > safety > transition > countdown > motivational | S §6.6 |
| The phone deduplicates by `cueId` | S §6.6; S §20.4 |
| An expired cue is dropped, never spoken late | S §6.6, §4.4.6 |
| A higher-priority cue interrupts current speech; a lower one does not | S §6.6 |

### 7.3 Heart-rate zone cues

| Test | Source |
|---|---|
| No zone rule fires without explicit opt-in | S §8.2 |
| A rule fires only when availability is valid and samples are not stale | S §8.2 |
| The median of the latest three samples must confirm the condition | S §8.2 |
| The condition must persist for the rule's dwell time | S §8.2 |
| A rule inside its 60 s cooldown does not fire | S §8.2 |
| Below zone during work for 30 s → one gentle increase cue | S §8.2 |
| Above zone during work for 15 s → one reduce-intensity cue | S §8.2 |
| In zone for 20 s → one maintain cue | S §8.2 |
| A single outlying sample does not trigger a rule | S §8.2 (median rule) |

### 7.4 Sensor loss and ceiling

| Test | Source |
|---|---|
| HR is stale after 15 s; zone coaching is suspended at 15 s | S §4.5 |
| At 30 s exactly one "heart-rate signal lost" cue is emitted | S §4.5 |
| Timer behaviour continues throughout sensor loss | S §4.5 |
| Zone coaching resumes only after two valid samples within 10 s | S §4.5 |
| Sensor loss never creates a medical alert | S §4.5 |
| Exceeding a configured ceiling for 10 s suspends intensity-increase cues | S §8.3 |
| Exceeding the ceiling issues "pause and recover" by voice and haptic | S §8.3 |
| Exceeding the ceiling shows Pause and End actions and claims no emergency | S §8.3 |
| Zone coaching requires user acknowledgement after a ceiling event | S §8.3 |
| No universal maximum heart rate is invented when no ceiling is configured | S §8.3; S §22 |

## 8. Phase 5 — Planner, progression, e1RM

**Spec:** §11, §25, §13.  
**Contracts:** C7, C9, C10, C13.

**Status: complete — 93 tests, 0 failures** (`OneRepMaxEstimatorTest` 15,
`ProgressionPolicyEngineTest` 48, `DeterministicPlannerTest` 30).

### 8.0 Defects found and fixed during this phase

| # | Defect | Consequence if shipped | Test that caught it |
|---|---|---|---|
| 6 | The Epley formula was applied to a one-rep set, returning `102.5 × (1 + 1/30) = 105.9` instead of the observed 102.5 | Every single displayed a false personal best, and a real one could be missed | `OneRepMaxEstimatorTest` — one rep |
| 7 | A stored `UNLOADED_BODYWEIGHT` policy kept applying the bodyweight rules after load had been logged | A weighted exercise would keep adding reps forever and never progress its load | `ProgressionPolicyEngineTest` — added load |

Two of my own test expectations were wrong and were corrected rather than
bending the code:

- **Deload 40 kg**: I asserted 37.5, but `40 × 0.9 = 36`, `36 / 2.5 = 14.4 → 14`,
  and `14 × 2.5 = 35.0`. The code was right.
- **Legacy history**: my "legacy" records still carried a non-null `targetReps`,
  so they were judged as ordinary misses instead of being skipped. A genuinely
  targetless record now sets `targetReps = null`.

### 8.1 Deterministic daily planner

| Test | Source |
|---|---|
| A pain warning offers rest or mobility only, never high intensity | S §11.2.1; S §20.9 |
| Low energy or high soreness reduces planned intensity and volume | S §11.2.2 |
| Two consecutive high-intensity sessions block a third | S §11.2.3 |
| No history → the beginner baseline for the chosen goal | S §11.2.4 |
| With history, exactly one variable progresses per week and by at most 10% | S §11.2.5 |
| Every plan carries machine-readable reason codes and a user-readable rationale | S §11.2.6 |
| The same inputs produce the identical plan twice (determinism) | S §20.9 |
| Missing optional Health Connect data reduces confidence but never blocks the plan | S §11.1 |
| A plan is traceable to template version, inputs, and reason codes | S §20.9 |

### 8.2 Strength progression

| Test | Source |
|---|---|
| `exercise override > routine default > mode default` | C §7.1 |
| Reps default is `LINEAR`; timed default is `OFF`; cardio is `OFF` only | C §7.1 |
| Only sessions with ≥1 completed set for the exercise are evaluated | S §25.1; C §7.2 |
| History from another mode is ignored | S §25.1; C §7.2 |
| A reps session succeeds only with the prescribed set count and every set at or above target | S §25.1 |
| A checked short set, an unchecked set, or a missing set is a miss | S §25.1 |
| Stall count walks backward from the newest session; a success resets it | S §25.1 |
| Linear: first session establishes baseline; success adds one increment; a miss holds | C §7.4 |
| Linear: three consecutive misses deload | S §25.3; C §7.4 |
| Greyskull: a final set at ≥ 2× target adds two increments | S §25.3; C §7.5 |
| Double progression: success at the top adds load and resets reps to the bottom | S §25.3; C §7.6 |
| Double progression: bottom defaults to `max(1, top − 2)` | C §7.6 |
| Double progression: a pre-stall miss holds load and picks a bounded next rep target | C §7.6 |
| Unloaded bodyweight: success adds one rep, or two total reps when per-side | S §25.3; C §7.7 |
| Unloaded bodyweight: at the maximum reps, add a set and reset reps, capped at six sets | S §25.3; C §7.7 |
| At the set cap, hold and recommend added load or a harder variation | C §7.7 |
| Once added load is logged, normal load progression applies | C §7.7 |
| Timed: success adds the configured/default seconds; a miss holds | C §7.8 |
| Timed: three misses reduce the target by 10% snapped to 5 s | C §7.8 |
| Deload uses factor 0.9, snaps to the nearest increment, and subtracts one increment when snapping would not reduce | S §25.2; C §7.3 |
| Deload never goes below one increment | S §25.2; C §7.3 |
| Increment defaults: 5 kg heavy groups, 2.5 kg otherwise; 10 lb / 5 lb | C §7.3 |
| An unknown exercise uses the non-heavy increment | C §7.3 |
| An exercise-specific positive increment overrides the profile default | S §25.2 |
| Exact scenarios from the contract: `60 → 62.5`, `60 → 55`, Greyskull `60 → 65`, `40 → 42.5` with reps reset to 8, timed `45 → 50` and `45 → 40`, per-side `16 → 18`, bodyweight set cap 6 | C §7 "Tests to preserve" |
| Legacy targetless history never manufactures a stall | C §7 |
| Progression applies only the fields the policy controls | S §25 "Progression applies only fields controlled by the selected policy" |
| Progression never rewrites completed history | S §25; C §7.9 |
| Progression never shrinks an already created session | C §7.9 |
| A missed or incomplete session never advances the next load | S §20.18 |
| Every proposal exposes policy version, reason code, source session, old target, new target | S §20.23 |

### 8.3 Estimated 1RM

| Test | Source |
|---|---|
| Epley `loadKg × (1 + reps / 30)` produces the exact expected values | S §11.3; C §9 |
| A one-rep set returns the observed load unchanged | C §9 |
| Reps above 12 return no estimate | S §11.3; C §9 |
| Non-finite, non-positive weight and reps outside 1..12 are rejected | C §9 |
| Results round to one decimal | C §9 |
| The best set maximises estimated 1RM, not raw weight | C §9 |
| A lighter, higher-rep set can produce the highest estimate | C §9 |
| Unchecked sets and confirmed working weights are excluded | C §9 |
| Every history point retains source load, reps, date, and formula version | C §9 |
| The algorithm returns no estimate above 12 repetitions | S §11.3 |

### 8.4 Muscle balance (later-stage, but specified)

> **Note.** The tests below were listed here from the start but were not
> implemented in phase 5 — the contract classifies 12.3 as *later* work. A
> self-audit found the gap and phase 10 now delivers them. See §13.

| Test | Source |
|---|---|
| Catalogue synonyms normalise to the 18 drawable groups | C §12.3 |
| Primary muscle weight is 1.0 and secondary is 0.4 | C §12.3 |
| With no recognised muscle the body-part fallback applies | C §12.3 |
| Effective load is completed set count × muscle weight, not kilograms | C §12.3 |
| Relative display levels 0..4 are normalised against the highest-loaded muscle in the period | C §12.3 |
| Tied ranks and empty samples are handled deterministically | C §12.3 |

## 9. Phase 6 — `core-protocol`

**Spec:** §9, §10.3.  
**Contracts:** C14.

**Status: complete — 64 tests, 0 failures** (`EnvelopeTest` 15, `ProtocolPathTest` 12,
`ReconciliationTest` 37).

### 9.0 Defects found and fixed during this phase

| # | Defect | Consequence if shipped | Test that caught it |
|---|---|---|---|
| 8 | `SequenceLedger` tracked only a high-water mark, so once a later message was applied the gap below it was unrecoverable | A dropped connection could never be repaired: the lost cues were permanently invisible | `ReconciliationTest` — lost message |
| 9 | The naive fix to #8 (track applied sequences in a set only) let an *older* message through, because membership is not ordering | A reordered message would rewind session state | `ReconciliationTest` — reorder |

Defect 9 is worth noting as a case where the first fix introduced a second bug
that the suite caught immediately: the ledger needs **both** a high-water mark
(for ordering) and the applied set (for gap detection), and neither implies the
other.

One of my own test expectations was written backwards: `no path is built from
free text` originally asserted that free text *did* produce a path, contradicting
both its own name and spec 9.2.

### 9.1 Envelope

| Test | Source |
|---|---|
| An envelope round-trips through JSON for protocol version 1 | S §9.2 |
| A payload above 32 KB is rejected before send | S §9.2 |
| An unknown protocol version is rejected | S §9.2 |
| Unknown additive fields inside a known version are tolerated | S §9.2 |
| Every command envelope carries a `commandId` and yields an acknowledgement | S §9.2 |
| Paths match the documented constants exactly | S §9.3 |
| No personally identifying information appears in a Data Layer path | S §9.2 |
| Envelope and payload contain no raw health values in log form | S §15, §20.10 |
| On connect, protocol and engine capabilities are exchanged first | S §9.4.1 |
| An active watch session always wins over a conflicting phone mirror | S §9.4.3; S §20.2 |
| A conflicting local mirror is marked superseded | S §9.4.4 |
| The watch sends events after the phone's last acknowledged sequence | S §9.4.5 |
| Expired speech events are never replayed | S §9.4.6; S §20.4 |
| Reconnection emits exactly one relevant current-state cue | S §4.4.6 |
| Completed-session transfer retries with exponential backoff until acknowledged | S §9.4.7 |
| Ingest of the same completed session twice is idempotent | S §18.2 |
| A lost message is recoverable from the sequence number | S §18.3 |
| A duplicated message is applied once | S §18.3 |
| A reordered message never rewinds state | S §18.3 |
| A deletion tombstone is idempotent under replay | S §10.3; S §18.2 |
| A replayed plan older than a tombstone cannot resurrect a deleted definition | S §10.3; S §20.21 |
| The tombstone is retained until every paired node acknowledges its version | S §10.3 |
| A plan must be acknowledged before it can be started | S §18.3 |

## 10. Phase 7 — `core-database-phone`

**Spec:** §10, §14.1, §18.2.  
**Contracts:** C12, C14.

| Test | Source |
|---|---|
| Every Room migration preserves existing rows | S §18.2 |
| An active watch checkpoint restores each phase correctly | S §18.2 |
| Completed-session ingest is idempotent | S §18.2 |
| A session is retained until phone acknowledgement | S §18.2 |
| Deletion tombstones are idempotent | S §18.2 |
| A replayed plan cannot resurrect a deleted definition | S §18.2; S §20.21 |
| Routine edits do not alter completed prescription snapshots | S §18.2; S §20.21 |
| Retention deletes acknowledged watch sessions after 24 h | S §10.2 |
| Unacknowledged completed sessions are retained for 14 days | S §10.2 |
| Cleanup never deletes an active session | S §10.2 |
| Raw metric samples are retained for 30 days | S §6.5 |
| Per-session summaries are retained indefinitely until user deletion | S §6.5 |
| Deleting one workout removes only that workout | S §10.3 |
| Deleting all history removes every session and preserves the profile | S §10.3 |
| Unknown duration is omitted from history rather than shown as zero | C §12.1 |
| A session detail shows date, duration, volume, body weight, set labels, PRs | C §12.1 |

### 10.1 Status

✅ **Complete — 43 tests, 0 failures.**

Delivered: 13 Room entities, 10 DAOs, `PulseCoachDatabase` (version 2),
`Migrations.MIGRATION_1_2`, and `RetentionPolicy`; verified on a real SQLite
database hosted by Robolectric.

### 10.2 Defects found and fixed

| # | Defect | Consequence | Test that caught it |
|---|---|---|---|
| 1 | `RoutineDao.upsert` used `OnConflictStrategy.REPLACE`, which DELETEs the row first | The `exercise_prescription` foreign key cascades, so saving a routine silently wiped every prescription attached to it — including the historical versions old sessions render from | `editing a routine does not alter an earlier prescription version` |
| 2 | The exported `1.json` schema was generated from the *current* entity set | It already contained `isEstimatedOneRepMaxPr`, so `MIGRATION_1_2` would fail on a real device with `duplicate column name` while the test harness reported success | `the exported version 1 schema predates the added column` |
| 3 | The added column had no `@ColumnInfo(defaultValue = "0")` | A migrated install and a fresh install produced different `strength_set` schemas — a divergence that only appears on upgraded devices | `a migrated database has the same strength set shape as a fresh one` |
| 4 | `SyncReceiptDao.insert` return value asserted as a boolean | The test asserted the rowid rather than success; the second insert legitimately returns 2 | `a distinct idempotency key inserts a second receipt` (my own wrong expectation) |

### 10.3 Environment constraint: `MigrationTestHelper` cannot run on Windows

`androidx.room.testing.MigrationTestHelper` is unusable in this project.
`SupportSQLiteDriver.open` validates the configured database name against the
requested file with `substringAfterLast('/')` — a forward slash only. On Windows
`Context.getDatabasePath(...).absolutePath` returns `C:\...\databases\x.db`, so
the tail is the whole path and every call throws `IllegalArgumentException`
before reaching SQLite. The driver-based constructor is not a workaround either:
supplying a `SupportSQLiteDatabase`-backed `SQLiteDriver` fails inside Room with
*"Validation of schemas should never occur while creating a new database."*

The tests therefore build the version-1 database from Room's own exported
schema — exactly what `MigrationTestHelper.createDatabase` does internally,
including substituting the `${TABLE_NAME}` placeholder and replaying the
separately exported index statements — and then open it through
`PulseCoachDatabase` so Room runs *and validates* the migration. This is
strictly stronger than `MigrationTestHelper`, which only validates when asked
explicitly, and it exercises the same code path the app takes on upgrade.

## 11. Phase 8 — `app-phone` and `app-wear`

**Spec:** §12, §13, §14, §16, §18.4.  
**Contracts:** C16, C17.

Per the testability rule, this phase contains only logic that genuinely needs
an Android runtime. Everything provable in pure Kotlin was already moved
earlier.

### 11.1 Phone speech and routing

| Test | Source |
|---|---|
| TTS initialises before workout start | S §12.1 |
| An unavailable language surfaces an error rather than failing silently | S §12.1 |
| If TTS is unavailable, the cue is shown visually and the watch haptic stands in | S §16 |
| Speech uses `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` | S §12.1 |
| Audio focus defaults to transient duck and never stops another app permanently | S §12.1 |
| No Bluetooth permission is requested for TTS playback alone | S §12.1; S §22 |
| `isBluetoothA2dpOn` is not consulted to decide whether speech is allowed | S §22 |

### 11.2 Notifications and services

| Test | Source |
|---|---|
| The companion phone service runs only while a workout is active | S §13.2 |
| The persistent notification exposes Pause/Resume and End | S §13.2 |
| The watch foreground service declares the `health` service type | S §13.1 |
| WorkManager is used for deferrable Health Connect work, not active timers | S §13.2 |
| No battery-optimisation exemption is requested during onboarding | S §13.2; S §22 |

### 11.3 Permissions and degraded modes

| Test | Source |
|---|---|
| Denied health permission continues a timer/manual workout and explains the missing HR | S §16; S §20.6 |
| Revoked permission mid-session degrades rather than crashes | S §18.4; S §20.6 |
| Health Services capability is queried at runtime, never assumed from device model | S §3.1 |
| An exercise already owned by another app produces an actionable start failure | S §16 |
| Health Connect stays off until explicitly enabled | S §4.1.5 |
| Partial Health Connect permission grants only the granted scopes | S §18.4 |

### 11.4 Accessibility and input ergonomics

| Test | Source |
|---|---|
| Every interactive target is at least 48 dp | S §14.1; C §17 |
| Icon-only actions have content descriptions | C §17 |
| Numeric fields accept comma and period decimals | S §14.1; C §6 |
| Numeric fields distinguish blank from zero and select on deliberate edit | S §14.1; C §6 |
| Unilateral exercises display reps per side while storing a canonical total | S §14.1; C §3.2 |
| Colour is never the only state indicator | S §14.2; C §17 |
| Historical display keeps the scale used when the set was logged | C §5.1 |
| Settings reflects spoken cues, units, language, and Health Connect state | S §14.1.7 |

### 11.5 Status

✅ **Complete — 82 tests, 0 failures** (`:app-phone` 65, `:app-wear` 17).

Delivered: manifests for both apps; `SpeechCueSpeaker` + `SpeechEngine` seam +
`CueDeliveryRouter` + `AudioFocusPolicy`; `AndroidSpeechEngine`; the ongoing
`WorkoutNotification` with Pause/Resume and End; `CompanionCueService` and
`ActiveWorkoutService` with their lifecycle policies; `SchedulingBackend`;
`DegradedModePolicy`, `WatchWorkoutMode`, `StartOutcome`, `HealthConnectGate`;
`DecimalInput`, `UnilateralReps`, `HistoryEffortFormatter`, `SettingsState`; and
`WorkoutControls` with `TouchTargets`.

The accessibility tests render the real composables and measure the real
semantics tree, so the 48 dp and content-description requirements are asserted
against the rendered node rather than against a constant somebody remembered to
use.

### 11.6 Defects found and fixed

| # | Defect | Consequence | Test that caught it |
|---|---|---|---|
| 1 | `androidx.health:health-services-client:1.1.0` does not exist (the 1.1 line is still at `rc02`) | The wear module could not resolve its dependencies at all, so nothing in it could build | Build failure on `:app-wear:test` |
| 2 | `HapticWaveform.MIN_AMPLITUDE` was declared as `1` | A `VibrationEffect` waveform uses amplitude `0` for a *silent* segment, which is how a pulse train expresses a gap; the constant made every legitimate pattern invalid | `every amplitude is within the platform range` (my own wrong premise) |
| 3 | The architecture test resolved sources relative to the working directory | Gradle runs unit tests with the module directory as `user.dir`, so the path doubled to `app-phone/app-phone/src/main` and the guard failed on a false positive | `no source consults a deprecated Bluetooth route state` |

### 11.7 What the manifest tests actually prove

Two of the Phase 8 requirements are negative — "no Bluetooth permission" and "no
battery-optimisation exemption" — and a negative assertion passes trivially if
the manifest cannot be read at all. The suite therefore also asserts *positive*
declarations (the companion service, the `health` foreground service type, the
matching permissions). Those assertions fail if the merged manifest is
unavailable, which is what makes the negative ones trustworthy.

## 12. Phase 9 — Demo and deterministic fixtures

**Spec:** §11.3, §14.2, §20.9.  
**Contracts:** C18.

**Status: complete — 49 tests, 0 failures** (`DemoFixtureTest`).

Contract 18 is classified *MVP test infrastructure*, and its destination is
"test fixtures for `core-engine`, phone previews, and Compose previews". The
fixture is generated from a fixed seed rather than checked in as mutable records,
so it is reproducible on any machine on any day.

Delivered: `DemoFixtures` (the seeded generator), `DemoFixture` (the generated
history plus its derived analytics surface), `DemoWeek`, `DemoSession`,
`DemoSessionExercise`, `DemoLoggedSet`, `DemoBodyWeightEntry`, `FixtureOrigin`,
and `DemoInstantRange`.

### 12.1 What the seed does and does not control

The seed drives **values** — the bodyweight series. Every structural invariant
contract 18 lists holds for *any* seed. This is deliberate: it is strictly
stronger than holding for one chosen seed, and it lets the determinism tests
prove the seed is genuinely wired into the generator without the property tests
depending on a lucky seed.

The corollary is that `generate(seed)` must not be asserted unequal merely
because `DemoFixture.seed` differs — that would pass vacuously. The determinism
test therefore compares `bodyWeight` across seeds, which is the value the seed
actually reaches.

### 12.2 Test table

| Test | Source |
|---|---|
| Two generations from the same seed are identical | C §18 |
| A different seed changes the generated history | C §18 "fixed seed, not checked-in records" |
| The generator never consults the wall clock | C §18 "deterministic within a test clock" |
| The fixture spans twelve calendar weeks | C §18 |
| The weeks are consecutive Monday-to-Monday | C §18 "12 calendar weeks" |
| Every week schedules push/pull/legs on Monday, Wednesday, Friday | C §18 |
| The rotation is push then pull then legs | C §18 |
| The fixture contains missed sessions | C §18 "deterministic missed sessions" |
| A missed session is scheduled but not performed | C §18 |
| The missed sessions are the same for the same seed | C §18 "deterministic" |
| More than four hundred sets were completed | C §18 test list |
| Unchecked sets are excluded from the completed count | C §3.3; C §18 |
| Effort coverage is between seventy and ninety five percent | C §18 test list |
| Effort coverage is genuinely partial | C §18 "partial effort coverage" |
| Only completed sets carry an effort rating | C §3.3; C §8 |
| The hard set proportion is between thirty and ninety percent | C §18 test list |
| A hard set is one at three reps in reserve or fewer | C §8 |
| Bodyweight is recorded twice per week | C §18 "twice-weekly bodyweight" |
| Bodyweight starts at 82.4 and ends at 78.3 toward a target of 77 | C §18 |
| Bodyweight trends downward across the period | C §18 "trending" |
| There are at least ten weekly bodyweight points | C §18 test list |
| Bodyweight records are sorted by date | C §12.2 "records remain sorted by date" |
| Exactly one week is a deload week | C §18 "a visible deload week" |
| The deload week is easier by more than one RIR | C §18 test list |
| The deload week carries a reduced load | C §7.3; C §18 |
| Early weeks were logged on the RPE scale and later weeks on RIR | C §18 "mixed early RPE and later RIR" |
| Imported sessions keep the scale they were logged in | C §18 "imported/mixed-scale" |
| Every stored rating is a canonical RIR value | C §8 "RIR is the internal scale" |
| Exactly one exercise is never rated | C §18 "one never-rated exercise" |
| The never rated exercise still has completed sets | C §18 |
| The fixture contains both hard trained and easy muscle groups | C §18 |
| Muscle accounting counts completed sets only | C §12.3 |
| The fixture contains an aborted partial session | C §18 "partial ... states" |
| The fixture contains a prescription with no completed set | C §18 "empty ... states" |
| The fixture contains ordinary completed sessions | C §18 "normal ... states" |
| The fixture contains load personal records | C §18 "PR ... states" |
| The fixture contains estimated one rep max personal records | C §18; C §9 |
| An estimated one rep max record exists without a load record | C §9 "tracked separately" |
| A session is moved onto a rest day as a date override | C §18 |
| Loads progress across the history | C §18 "progressive loads" |
| The progression engine produces a decision from the fixture history | C §18 "historical analytics states"; C §7.2 |
| The one rep max series has at least ten points and rises | C §18; C §9 |
| The fixture exposes real exercise definitions | C §18 destination |
| Every trained exercise is present in the catalogue | C §18 |
| Identifiers are unique across the fixture | C §18 "fixture IDs ... are deterministic" |
| Sessions are ordered chronologically | C §12.1 "history is chronological" |
| The fixture lives in a test source set | C §18 "never ship into production" |
| No production source references the fixture | C §18 "never ship into production" |
| The fixture source file exists where the guard tests expect it | — (guards the guard) |

### 12.3 Defects found and fixed

| # | Defect | Consequence | Test that caught it |
|---|---|---|---|
| 1 | The effort pattern was indexed by position *within the exercise* rather than within the session | Every three-set exercise only ever saw the pattern's first three (all-hard) values, so the fixture reported an 83% hard-set proportion instead of the intended ~65% — a fixture that misrepresents its own domain | `the hard set proportion is between thirty and ninety percent` (it passed, but the metric was wrong; found by inspecting the value, not the assertion) |
| 2 | `sessions` was in slot order, not chronological order | The week-3 date-override session sorts *after* the Friday session it precedes, so the history was not chronological and `completedSetsFor` returned PRs out of order | `sessions are ordered chronologically` |
| 3 | `hardSetCountByMuscle` omitted muscles with zero hard sets | `values.min()` could never be 0, so "hard and easy muscle groups" was unobservable and the easy end of the scale was invisible | `the fixture contains both hard trained and easy muscle groups` |
| 4 | The clock guard test named `Instant.now()` and `System.currentTimeMillis()` as literals | The project's definition of done is verified by grepping for exactly those strings, so the guard tripped the guard and the DoD check reported a false violation | DoD 3 re-verification |
| 5 | My own premise: a timed exercise was going to be added to exercise the timed mode | A timed set cannot carry an effort rating (C §3.3), so it would have created a *second* structurally-never-rated exercise and broken "one never-rated exercise" | `exactly one exercise is never rated` |

Defect 1 is the instructive one. The assertion was in band, so the suite was
green, and only reading the actual number revealed the fixture was wrong. A
property test can be satisfied by a value that is inside the band for the wrong
reason, which is why the derived metrics were inspected directly rather than
only asserted.

### 12.4 Scope note: phone and Compose previews

Contract 18 names phone previews and Compose previews as destinations alongside
`core-engine`. The generator lives in the `test` source set, which is what
structurally enforces "demo fixtures never ship into production persistence or
diagnostics" and is asserted by two tests above. Serving `@Preview` composables
would require a `debug` source set plus a debug-variant dependency from the app
modules onto `core-engine`.

That is not done, and the reason is not that it is hard: app-module previews are
not covered by this automated suite at all, so adding a debug source set would
add an untested wiring surface in exchange for a developer-convenience feature.
The `core-engine` fixture is the tested half of contract 18 and is complete. The
preview half is recorded here as a known, deliberate omission rather than left
silent.

## 13. Phase 10 — Muscle balance

**Spec:** §11.3, §14.2.  
**Contracts:** C12.3.

**Status: complete — 23 tests, 0 failures** (`MuscleBalanceTest`).

Delivered: `MuscleTaxonomy` (synonym normalisation, the 18 drawable groups, the
body-part fallback), `MuscleSetEntry`, `MuscleSetFilter`, `MuscleLoad`,
`MuscleBalance`, and `MuscleBalanceCalculator`.

The design keeps the contract's four variants (routine preview, active preview,
history, history-hard-sets-only) as one function with a filter rather than three
near-identical code paths. `MuscleSetEntry` deliberately accepts no load, reps,
or tonnage: the contract is explicit that effective load is a *set count*, so
making the wrong input expressible was avoided at the type level.

| Test | Source |
|---|---|
| There are exactly eighteen drawable groups | C §12.3 |
| Catalogue synonyms normalise to the drawable groups | C §12.3 |
| Normalisation ignores case and separators | C §12.3 |
| Every drawable group normalises to itself | C §12.3 |
| An unknown synonym resolves to nothing so the fallback applies | C §12.3 |
| With no recognised muscle the body part fallback applies | C §12.3 |
| A recognised muscle takes precedence over the body part fallback | C §12.3 |
| Truly undrawable groups are omitted | C §12.3 |
| An undrawable exercise contributes no load | C §12.3 |
| Primary muscle weight is one and secondary is four tenths | C §12.3 |
| Effective load is set count times weight not kilograms | C §12.3 |
| Loads accumulate across exercises | C §12.3 |
| Hard set filtering changes the load | C §12.3 "optionally only hard sets" |
| A muscle with no hard sets is untrained in a hard only view | C §12.3 |
| Trained muscles are ranked descending by load | C §12.3 |
| Untrained groups are listed in anatomical order | C §12.3 |
| Tied loads are broken in anatomical order | C §12.3 "tied rank" |
| Empty samples are handled deterministically | C §12.3 "empty samples" |
| Relative display levels are normalised against the highest loaded muscle | C §12.3 |
| Every display level is between zero and four | C §12.3 |
| A small non zero load still registers a level | C §12.3 |
| The demo fixture produces a graded muscle balance | C §12.3 + C §18 |
| The fixtures never rated exercise is untrained in a hard only view | C §12.3 + C §18 |

### 13.1 Defects found and fixed

| # | Defect | Consequence | Test that caught it |
|---|---|---|---|
| 1 | `MuscleTaxonomy`'s `SEPARATORS` and `WHITESPACE` regexes were declared *after* the `SYNONYMS` table that uses them | The object's initialiser read two still-null fields, so `MuscleTaxonomy` failed with `ExceptionInInitializerError` and all 21 tests died with `NoClassDefFoundError` rather than a meaningful assertion | All 21 tests failing identically — a uniform failure pattern is a construction bug, not 21 logic bugs |

The all-identical failure signature was the useful signal. Twenty-one unrelated
assertions cannot share a root cause unless the code under test never ran, which
pointed straight at class initialisation.

### 13.2 Cross-contract integration

`DemoFixture.muscleSetEntries()` projects the contract-18 history into
`MuscleSetEntry`, and the last two tests in the table above run the real
calculator over it. That is what makes contract 18's "hard and easy muscle
groups" observable through contract 12.3's analytics instead of through a
fixture-only count — the two contracts are checked against each other rather
than each being self-consistent.

## 14. Phase 11 — Scheduling and templates

**Spec:** §11.1, §10, §14.2.  
**Contracts:** C13.

**Status: complete — 55 tests, 0 failures** (`SchedulingTest` 16,
`ScheduleResolverTest` 17, `StarterTemplateTest` 22).

Delivered: `Weekday`, `ScheduledDay`, `WeeklySchedule`, `DateOverride`,
`ScheduleResolver`, `ScheduleSource`, `ResolvedDay`, `StarterTemplate`,
`StarterExercise`, `StarterRoutine`, `StarterTemplateLoad`.

### 14.1 The clause that was actually missing

The contract's central storage rule is:

> Calendar is Monday-first, while stored weekday values must use an explicit
> enum rather than platform integer conventions.

The `Weekday` enum satisfies the first half. The second half was *not* satisfied
even after the enum existed, because the planner still carried
`PlannerInputs.preferredWeekdays: Set<Int>` and `DailyPlan.scheduledWeekdays:
Set<Int>`. A raw integer weekday is the exact thing the clause forbids, and it is
forbidden for a concrete reason: `java.time` numbers Monday `1`..Sunday `7` while
`Calendar` numbers Sunday `1`..Saturday `7`, and the JVM default locale decides
which day a calendar week *starts* on. So `1` can mean Monday in one layer and
Sunday in another, with nothing in the value to say which.

The migration replaced both with `Set<Weekday>`. The test that locks this down
asserts the two conventions are deliberately *different numbers*:

| Test | Source |
|---|---|
| Scheduled weekdays are the domain enum, not platform integers | C §13 |
| Scheduled weekdays are normalised to Monday-first order | C §13 |
| The plan does not depend on how the caller ordered the weekdays | C §13 + S §20.9 |

That third test exists because of a second, subtler defect found while migrating.
`Set<Weekday>` from a `HashSet` iterates in hash order, not declaration order, so
storing the caller's set as-is would make the *serialised* plan depend on how the
caller happened to build the collection — two logically identical plans that
differ in iteration order. That contradicts spec 20.9's determinism requirement
and makes snapshot equality fragile. `DeterministicPlanner` now imposes the order
from `Weekday.MONDAY_FIRST` rather than inheriting it.

### 14.2 Test table

| Test | Source |
|---|---|
| Weekday is an explicit enum covering all seven days | C §13 |
| Weekday order is Monday first | C §13 |
| Weekday order does not depend on the default locale | C §13 "Monday-first locale-independent display" |
| The weekend is Saturday and Sunday | C §13 |
| Weekday converts explicitly to and from `java.time` | C §13 |
| A date resolves to the expected weekday | C §13 |
| A weekly schedule maps weekdays to routines or rest | C §13 |
| An unassigned weekday is rest | C §13 |
| Assigned and rest days partition the week | C §13 |
| The empty schedule is all rest | C §13 |
| A weekly schedule copies the caller's map | C §3.2 snapshot immutability |
| Scheduled day is a routine or an explicit rest | C §13 |
| A date override pairs a date with a scheduled day | C §13 |
| An explicit rest override is representable | C §13 |
| The weekday is derived from the date and cannot disagree with it | C §13 |
| A routine override requires a non-blank reference | C §13 |
| The weekly schedule supplies the routine when no override exists | C §13 |
| A date override selects a different routine | C §13 "date routine override" |
| An explicit rest override wins over a scheduled routine | C §13 "explicit rest" |
| Clearing an override returns to the weekly default | C §13 "clear override" |
| A dangling routine override falls back to the weekly default | C §13 "dangling routine" |
| A dangling override does not override an explicit rest | C §13 "only when no explicit rest override exists" |
| A dangling override on a rest weekday resolves to rest | C §13 |
| An override may move a routine onto a rest day | C §13 |
| An override does not leak to another date | C §13 |
| A dangling weekly default resolves to no routine | C §13 |
| A dangling weekly default does not report an override problem | C §13 |
| Resolution is deterministic | S §20.9 |
| Each day of the week resolves with its own weekday | C §13 |
| An empty schedule resolves every day to rest | C §13 |
| Resolution is a preference with no session input | C §13 "preference, not authority" |
| The starter defines the three Push/Pull/Legs routines | C §13 |
| The starter content matches the contract exactly | C §13 exact content list |
| The starter assigns Push Monday, Pull Wednesday, Legs Friday | C §13 |
| The starter prescribes no load | C §13 "not individualized safety recommendations" |
| Every starter prescription is within the plan validation bounds | C §13 |
| The starter uses the linear reps progression policy | C §13 + C §7 |
| Loading the starter creates fresh routine IDs | C §13 "fresh routine IDs" |
| Every ID is requested from the generator | C §13 |
| Every prescription ID is distinct | C §13 |
| Loading the starter does not mutate an existing routine | C §13 "does not mutate an existing routine" |
| Loading the starter adds routines alongside existing ones | C §13 "adds routines" |
| An existing schedule is preserved unless replacement is chosen | C §13 |
| An explicitly requested replacement applies the starter schedule | C §13 "explicitly chooses schedule replacement" |
| Merging into an empty schedule yields the starter schedule | C §13 |
| An exercise the catalogue cannot resolve is skipped and reported | C §13 "available equipment" |
| A routine with no resolvable exercise is omitted | C §13 |
| Resolved exercises keep their order | C §13 |
| Loading is deterministic | S §20.9 |
| Loaded starter routines pass plan validation | C §13 "must run them through template review" |
| No starter routine exceeds the set-prescription ceiling | C §13 + C §3.2 |
| No starter prescription exceeds the repetition ceiling | C §13 + C §3.2 |
| No starter prescription prescribes a load | C §13 |

### 14.3 Defects found and fixed

| # | Defect | Consequence | Test that caught it |
|---|---|---|---|
| 1 | `PlannerInputs.preferredWeekdays` / `DailyPlan.scheduledWeekdays` were `Set<Int>` | The contract's explicit-enum rule was unmet; an integer weekday is ambiguous across `java.time` and `Calendar` conventions | `scheduled weekdays are the domain enum, not platform integers` |
| 2 | The plan stored the caller's `Set` without ordering it | A `HashSet` iterates in hash order, so two logically identical plans could serialise differently, breaking spec 20.9 determinism and snapshot equality | `the plan does not depend on how the caller ordered the weekdays` |
| 3 | `neverRatedExercises` filtered on `set.target is SetTarget.Reps` | The check was always true because the field is *typed* `SetTarget.Reps`, so the filter was dead code; the compiler warned, and the guarantee the comment claimed came from the type all along | Compiler warning `Check for instance is always 'true'` |
| 4 | A fixture test asserted `it is ExerciseDefinition` | The assertion could never fail, because `fixture.exercises` is typed `List<ExerciseDefinition>`. A vacuous assertion is worse than none: it reads as coverage | Compiler warning `Check for instance is always 'true'` |
| 5 | A test called `existing.copy()` on `RoutineTemplate` | The type's primary constructor is internal, so `copy()` exposes it; the compiler already warned and it becomes an error in Kotlin 2.3 | Compiler warning, fixed by comparing against a second instance built through the public factory |
| 6 | A new omission test duplicated an existing one | Two tests asserting the same thing fail together for the same reason, which reads as two bugs. The genuinely new assertion (that the skipped list is complete) was folded into the existing test and the duplicate deleted | Review during the refactor step |

Defects 3 to 6 were all found by turning on compiler warnings as a gate rather
than by a failing assertion. The build now compiles with **zero warnings**, which
makes the next such defect visible instead of buried in output nobody reads.

### 14.4 What is deferred, and why that is not a gap

Two clauses in contract 13 remain unimplemented, both by the contracts
document's own classification rather than by omission:

- **"Reminder is sent only on scheduled workout days. The stored timezone updates
  on travel."** Contract 16 classifies this explicitly: *"MVP for language,
  units, spoken cues; scheduled workout reminders later."* The preservation test
  "timezone change reschedules future reminders" belongs with it.
- **Manual arbitrary routine scheduling and plan sharing.** Contract 13's own
  classification: *"MVP for preferred days and daily plan; manual arbitrary
  routine scheduling and plan sharing are later."*

The distinction matters and is the reason §16 below exists: a clause deferred by
a written classification is a decision, whereas a clause that never appears in
the plan is an oversight. Only the second kind produced contracts 18 and 13.

## 15. Phase 12 — Cardio mode tests (the C5.3 gap)

**Spec:** §6.3, §10.1.  
**Contracts:** C5.3.

**Status: complete — 9 tests, 0 failures** (`CardioModeTest`).

This phase exists because the traceability matrix in §16 found that contract 5.3
was MVP-classified and had **one** test against four specified. That one test —
`CardioSpeedTest`, sitting oddly inside `PlanValidatorTest.kt` — duplicated a case
`UnitsTest` already covered, so the real coverage was effectively zero.

The section's four named tests and where each now lives:

| Contract test | Test | Level |
|---|---|---|
| zero duration | `a zero duration yields no derived speed` | `CardioModeTest` (also `UnitsTest`) |
| distance without duration | `a distance without a duration yields no derived speed` | `CardioModeTest` |
| unit conversion | `a distance in miles converts to kilometres before deriving speed` | `CardioModeTest` |
| sensor-unavailable fallback | `an unavailable sensor leaves the planned target intact and records no actual speed` | `CardioModeTest` |

Plus four more that the section's prose implies but its test list does not name:
a negative duration is rejected before it reaches the derivation; a kilometre
input derives directly (pinning the conversion against the mile case); rounding
is exercised with a value that actually needs it; and a cardio result cannot
carry an effort rating (contract 7.1, "Cardio: `OFF` only").

The redundant `CardioSpeedTest` was deleted rather than left in place. Two tests
asserting the same behaviour is not extra safety — they fail together for the
same reason, which reads as two bugs.

### 15.1 Defects found and fixed

| # | Defect | Consequence | Test that caught it |
|---|---|---|---|
| 1 | A test asserted that a negative duration returns `null` | The premise was wrong: `Seconds` rejects a negative value in its own initialiser, so the call throws before reaching the helper. The correct assertion is stronger — a negative duration is *unrepresentable*, so the division can never see one | `a negative duration is rejected before it can reach the derivation`, which failed on the first run |
| 2 | `CardioSpeedTest` duplicated `UnitsTest`'s base case | The only cardio test in the project proved nothing new, so contract 5.3 looked covered while its four specified cases were absent | Review while writing the matrix |

Defect 1 is the useful one to note. The test failed, and the instinct is to treat
a failing new test as a bug in the code under test. Here the code was right and
the *test* was wrong — a wrong premise is the more common cause of a red test
written after the fact, and checking the type's own invariants first would have
saved the round trip.


## 16. Contract traceability matrix (C1–C21)

Every section of `opengym-native-port-contracts.md` appears here exactly once,
with its classification, its implementation status, and where its evidence lives.
This is the mechanism that closes the gap class described in §2: contracts 18 and
13 were not excluded by a decision, they were simply absent from the plan, and
nothing in the plan could reveal that.

**Status vocabulary**

- **Implemented** — the section's contract clauses are covered by tests.
- **Partial** — some clauses are covered; the remainder is listed in the row.
- **Deferred (classification)** — the contracts document classifies the clause as
  later work. Not a gap.
- **Deferred (environment)** — cannot be discharged by an automated test run;
  recorded in §17.
- **Framing** — not a feature: the section states a rule, an index, or a
  recommendation. Carried by the structure of the project rather than by a test.

**Granularity.** The contracts document has 21 top-level sections, of which
§3, §5, §7, §12 and §15 carry sub-sections. Every sub-section that has its own
classification or its own test list gets its own row. A sub-section that
inherits both from its parent is covered by the parent row, and the parent row
says so. Nothing is left implicit — if a reader wonders whether a clause is
covered, the answer is in this table.

| C | Section | Classification | Status | Evidence / remainder |
|---|---|---|---|---|
| C1 | Scope and ownership | framing | Framing | Module ownership in §1; pure-domain split enforced by DoD 4 |
| C2 | Porting rule | framing | Framing | All decision logic in pure modules; DoD 3 and 4 verified by grep |
| C3 | Core native domain model | MVP for identity, custom definitions, missing-definition rendering | Implemented | `IdentifierTest` 6, `ExerciseDefinitionTest` 18, `TombstoneTest` 15, `PlanModelTest` 25 |
| C3.1 | `ExerciseDefinition` | inherits C3 | Implemented | `ExerciseDefinitionTest` 18 — explicit mode beats catalogue inference, unknown mode rejected, missing definition renders and stays removable, case-only duplicate name rejected, nameless definition rejected. Bodyweight override both directions: `WorkoutEngineSetCommandTest` |
| C3.2 | `RoutineTemplate` / `ExercisePrescription` | MVP | Implemented | `PlanModelTest` 25, `PlanValidatorTest` 39 |
| C3.3 | Active and completed strength-set records | inherits C3 | Implemented | `SessionModelTest` 14, `EffortTest` 13. Carries the "effort only on a reps set" rule that `CardioModeTest` and `WorkoutEngineSetCommandTest` both assert |
| C4 | Session lifecycle | MVP | Implemented | `WorkoutEngineLifecycleTest` 20, `WorkoutEngineTerminationTest` 21, `WorkoutEngineSetCommandTest` 33 |
| C5 | Set mode contracts | MVP | Implemented | `WorkoutEngineSetCommandTest` 33, `WorkoutEngineTimerTest` 28. Sub-sections C5.1–C5.3 each listed separately below |
| C5.1 | Reps mode | inherits C5 | Implemented | `WorkoutEngineSetCommandTest` 33, `PlanModelTest` 25 |
| C5.2 | Timed mode | inherits C5 | Implemented | `WorkoutEngineTimerTest` 28, `WorkoutEngineSetCommandTest` 33. All seven specified cases: full hold, short hold, cancellation, process death, pause, duplicate expiry, external/manual completion |
| C5.3 | Cardio mode | MVP for timed cardio blocks; manual speed and imported cardio later | Implemented | `CardioModeTest` 9 — all four specified tests: zero duration, distance without duration, unit conversion, sensor-unavailable fallback |
| C6 | Units and numeric semantics | MVP | Implemented | `UnitsTest` 24, `MetricsTest` 14, `TimeTest` 7 |
| C7 | Deterministic progression | Later for the full policy set; conservative template progression in MVP | Implemented | `ProgressionPolicyEngineTest` 51, `ProgressionPolicyResolverTest` 15. Sub-sections C7.1–C7.9 share this classification and are covered by these two suites |
| C7.1–C7.9 | Policy selection, session evaluation, increment/deload, Linear, Greyskull, Double, bodyweight override, Timed, application | inherits C7 | Implemented | `ProgressionPolicyEngineTest` 51 — the exact increments and deloads, Greyskull double jump, double progression with reps reset, timed progression both directions, per-side, bodyweight ceiling, legacy targetless history, non-destructive application |
| C8 | Effort, RIR, RPE | Later; keep fields nullable in MVP | Implemented (model + persistence); aggregations deferred | `EffortTest` 13. Deferred: average, hard-set %, weekly trend, histogram |
| C9 | Estimated 1RM and personal records | Later | Implemented | `OneRepMaxEstimatorTest` 17 |
| C10 | Supersets and unilateral work | Later unless in the alpha catalogue | Implemented | `WorkoutEngineRestAndSupersetTest` 20 |
| C11 | Rest timers and cue behavior | MVP | Implemented | `CueRulesTest` 20, `ZoneCoachingTest` 20, `SensorLossAndCeilingTest` 22, `CueTest` 15 |
| C12.1 | History and calendar | MVP for list/detail; calendar, heatmap, streak later | Implemented (list/detail); calendar/heatmap/streak deferred | `PersistenceTest` 24. Deferred: calendar day states, 52-week heatmap quartiles, weekly streak |
| C12.2 | Body weight | Later, or via optional Health Connect | Implemented (model + persistence); UI deferred | `PersistenceTest`, `DemoFixtures` weekly series. Deferred: same-day replacement UI, target line |
| C12.3 | Muscle balance | Later | Implemented | `MuscleBalanceTest` 23 |
| C13 | Scheduling and templates | MVP for preferred days and daily plan | Implemented | `SchedulingTest` 16, `ScheduleResolverTest` 17, `StarterTemplateTest` 22 |
| C14 | Custom exercise lifecycle and tombstones | Later for arbitrary custom exercises; tombstone infrastructure MVP | Implemented (tombstone infrastructure); lifecycle rules deferred | `TombstoneTest` 15, `ReconciliationTest` 36. Deferred: active-session deletion block, routine reference removal |
| C15 | Imports, backups, plan sharing | Later / private-alpha hardening | Deferred (classification) | Sub-sections C15.1–C15.3 all inherit this classification. No implementation, and none intended before the interop milestone |
| C15.1 | Workout and bodyweight import | inherits C15 | Deferred (classification) | — |
| C15.2 | Full backup | inherits C15 | Deferred (classification) | — |
| C15.3 | Plan bundle | Later | Deferred (classification) | — |
| C16 | Notifications and settings | MVP for language, units, spoken cues; reminders later | Implemented (settings, units, spoken cues); reminders deferred | `SpeechTest` 12, `PermissionsTest` 14, `UnitsTest` 24. Deferred: reminder scheduling, timezone travel, reminder cancellation |
| C17 | Accessibility and input ergonomics | MVP | **Partial** | `InputErgonomicsTest` 14, `WorkoutControlsAccessibilityTest` 8. Covered: 48 dp targets, content descriptions, comma/period decimals, select-all-on-edit, state as text. Missing: TalkBack order, switch/checkbox state, large font, focus restoration, reduced motion, screen-off controls, watch rotary/scroll |
| C18 | Demo and deterministic fixtures | MVP test infrastructure | Implemented | `DemoFixtureTest` 49 |
| C19 | Test preservation matrix | framing | Framing | Every "tests to preserve" bullet for the implemented sections maps to a named test in §4–§15 |
| C20 | Explicit conflicts and native replacements | framing | Framing | Each replacement is realised: watch-authoritative engine (phase 3), SI storage (phase 1), tombstones (phases 6–7), foreground-service cues (phase 8) |
| C21 | Recommended spec changes | framing | Framing | Followed where they affect code: §11 planner/progression split (phase 5), tombstone protection (phase 6), deterministic fixtures (§12) |

### 16.1 Remaining gaps, stated plainly

One row above is **Partial**, and it is the only contract clause in an
MVP-classified section that is not covered. Everything else is either
implemented or deferred by an explicit classification.

| Gap | Contract | Missing tests | Why it is still open |
|---|---|---|---|
| C17 accessibility | MVP | TalkBack order, switch/checkbox state, large font, focus restoration, reduced motion, screen-off controls, watch rotary/scroll | Partly a Compose/emulator limitation: several require a running UI to assert semantics, not a JVM unit test. The parts that *can* be asserted without a device (48 dp, content descriptions, decimals) are |

C5.3 cardio was the other Partial row and is now closed — see §15. It is worth
noting how it was closed, because it is the pattern that works: the matrix
surfaced a section with four specified tests and one real one, the gap was
written down, and then it was fixed rather than re-labelled.

Neither gap is hidden: both are named in the phase table, in this matrix, and in
the plan's own status. That is the standard this matrix exists to enforce.

### 16.2 What the matrix found on its first use

Writing this table surfaced three more gaps that the earlier "all phases
complete" audit had missed, which is the strongest argument for keeping it:

| Found | How | Outcome |
|---|---|---|
| C3.1's "bodyweight default can be overridden in both directions" had no test | Grepping every test name for `override` and `isBodyweight` returned no match | `a bodyweight override is honoured in both directions` added — behavioural, asserting the flag reaches the session snapshot in both directions rather than restating the field |
| C5.2's "full hold" had no test | The section names seven cases; the early-hold and zero-clamp cases existed, the full hold did not | `a timed set held to its full target records the full duration` added. It is the boundary the other two avoid: 30 of 45 and 0 of 45 would both pass a completion path that truncated at the target |
| The phase-3/5 split was wrong | The per-phase figures no longer summed to the module totals | `WorkoutEngineRestAndSupersetTest` is contract C10 (supersets) but sat in a phase claiming only C4, C5, C11. Moved to phase 5, which already listed C10 |

The pattern is worth naming: **each of these was invisible because the plan
asserted a phase was complete without listing what "complete" covered.** A
traceability table forces the listing. The C5.2 case is the sharpest — the
section said "seven cases", the phase said "complete", and nothing compared the
two numbers until the table did.

One claim in the first draft of this table was also wrong, and is worth recording
because it is the failure mode the table is meant to prevent: the C3.1 and C5.2
rows originally asserted coverage that did not exist, written from the
assumption that an MVP phase being "complete" meant every clause in it was
tested. It did not. Both rows now cite the specific tests that prove them, which
is the only form of claim this table should accept.


## 17. Explicitly out of scope for this automated suite

These are stated as acceptance criteria in the spec but cannot be discharged by
an automated test run. They are recorded here so the gap is honest:

- §20.13 and §18.5 — the real-device field matrix, including battery drain
  (§20.14), cue latency (§20.15), reconciliation latency (§20.16), and physical
  phase-transition timing (§20.17). The unit-level portion of §20.17 is covered
  by the fake-clock boundary tests in Phase 3.
- §20.1 end-to-end device journey and §20.12's Android integration suite
  require emulator or hardware execution.
- Milestone 0 spike proofs (spec §19) require a physical watch.

Deferred features (spec §21) are not implemented: generative AI planning,
cloud sync, voice commands, automatic rep detection, watch-speaker speech,
route maps, CSV import, muscle heatmaps, plan bundles, social features,
emergency detection, and public release.

## 18. Definition of done per phase

1. All listed tests exist and were observed failing before implementation.
2. All tests pass with `./gradlew test`.
3. No `Thread.sleep`, wall-clock `System.currentTimeMillis`, or real-time
   dependency in any pure module test.
4. No new test touches an Android framework class outside `app-phone`/`app-wear`.
5. Public API of a pure module is documented with the spec section it
   implements, so the traceability chain survives future edits.
6. The suite is green when the phase ends.
7. **Every contract section appears in §16's traceability matrix**, with a status
   of implemented, partial, or deferred-by-classification. A section that is
   neither implemented nor explicitly deferred is a defect in the plan, not a
   backlog item.
8. **The build compiles with zero warnings.** A warning is a defect that has not
   failed yet; three of the defects in §14.3 were found this way rather than by
   an assertion.
