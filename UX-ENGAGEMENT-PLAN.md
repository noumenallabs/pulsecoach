# PulseCoach Engagement UX Plan

Status: **design plan — no implementation**  
Date: 2026-09-16  
Drives: `personal-ai-training-coach-implementation-spec.md` (the spec, §14, §3.2, §22),
`IMPLEMENTATION-PLAN.md` (Phase 8), `opengym-native-port-contracts.md` (C17)

Traceability notation matches the existing docs: `S §n` = spec section,
`C §n` = native port contract section, `AD-n` = architecture decision in this
document, `IP-n` = interaction pattern in this document.

---

## 0. How to read this plan

This plan adds a **presentation layer** to a system whose domain layer is
already complete and tested. It does not change the engine, the protocol, the
database, or the planner's decision rules. Where a UX idea would require a
domain change, that is called out explicitly as a **domain ask** and is not
assumed.

Every phase ends with a gate in the same red → green → refactor shape the rest
of the project uses. The gate is stated per phase in §10.

---

## 1. Audit: what actually exists today

This matters because the plan's first phase is a prerequisite, not a
refinement.

| Layer | State |
|---|---|
| `:core-model`, `:core-engine` | Complete — 481 tests. Pure Kotlin JVM. |
| `:core-protocol`, `:core-database-phone` | Complete — 107 tests. Room v2, 13 entities, 10 DAOs. |
| `:app-wear` | Service, state machine, haptics, persistence — 17 tests. |
| `:app-phone` non-UI | TTS, notification, services, gates, `DecimalInput`, `SettingsState` — 65 tests. |
| `:app-phone` **UI** | **Three files.** `WorkoutControls.kt` (one composable + `TouchTargets.MINIMUM` = 48 dp + `WorkoutPhaseUi`), `DecimalInput.kt`, `HistoryEffortFormatter.kt`. |
| Navigation | **None.** No `navigation-compose` in `gradle/libs.versions.toml`. |
| Activity / theme | **None.** `AndroidManifest.xml` declares no `<activity>`. |
| Paging | **None.** No Paging dependency. |
| Baseline profile / Macrobenchmark | **None.** |

**Consequence.** "Apply Instagram-grade interaction craft" is not an
incremental polish task on an existing shell. There is no shell. Phase 0 of
this plan builds one, and phases 1–8 add the craft on top. Any estimate that
assumes screens exist is wrong.

Two existing assets to reuse rather than reinvent:

- `TouchTargets.MINIMUM` (48 dp) and the `testTag` + `contentDescription`-on-one-node
  convention from `WorkoutControls.kt`. The 65 `:app-phone` tests assert against
  **rendered semantics nodes**, so new UI must preserve that property.
- `HapticWaveform` on the watch. The phone's haptic layer should mirror its
  vocabulary so the two devices feel like one product.

---

## 2. Design stance: what we adopt, and what we refuse

The brief asks for "addictive scroll-and-discover patterns" and feeds that
"maximize retention". Applied literally, that is a category error for this
product, and the plan says so up front.

PulseCoach's stated purpose (S §1) is to give the user a daily workout and guide
it. The user's goal is to **train and stop looking at the phone**. Instagram's
infinite scroll is optimised for the opposite objective: prolonging session
length. Published work on infinite scrolling finds it is designed to capture and
sustain attention, with documented wellbeing costs and deliberate intervention
difficulty.

So the plan separates the *craft* from the *objective*:

### Adopt — the craft transfers cleanly

| Technique | Why it helps PulseCoach |
|---|---|
| Lazy, paged rendering of long lists | The exercise catalogue and history are long; rendering them eagerly is the main jank risk. |
| Direction- and velocity-aware preloading | Makes browsing feel instant without burning frames during a fling. |
| Bottom-anchored, thumb-zone navigation | 49 % of phone users navigate one-handed; the primary actions here happen mid-workout. |
| One-hero-per-viewport hierarchy | A user between sets needs to find "start" or "log this set" in under a second. |
| Shared-element and predictive-back transitions | Orientation. "Where did I come from" must be answerable without reading. |
| Micro-animations that confirm state changes | A completed set must feel completed. This is feedback, not reward theatre. |
| Deterministic on-device content ranking | Surfaces the right exercise or the right next step without a backend. |

### Refuse — and why, explicitly

| Refused | Reason |
|---|---|
| A home feed that never ends | The catalogue is finite. An endless feed would have to manufacture content. Instead: a deliberate **end-of-feed** state ("You've seen the whole catalogue"). |
| Variable-ratio reward mechanics (pull-to-refresh lottery, random drops) | S §2.9 and S §22 keep planning deterministic and explainable. A slot machine contradicts the product's own contract. |
| Streak-loss anxiety, streak freezes, guilt copy | Adherence tools that punish a missed day reduce adherence. See §3.7. |
| Autoplay / time-on-app optimisation | The success metric is workouts completed, not minutes scrolled. |
| Server-side or opaque personalisation | S §2.11: no account, no backend, no analytics SDK. S §2.9: no opaque ML. |
| Photographic content grids | S §6.1 and S §24 forbid using exercise media whose licence does not grant redistribution. Visual richness must come from type, colour, data and motion. |

The one-line version, which the rest of the document is built on:

> **Move the reward loop from scrolling to training.** Every micro-interaction
> budget that Instagram spends on keeping the thumb moving, PulseCoach spends on
> making a completed set, a met target, and a personal record feel unmistakable.

---

## 3. The seven focus areas — findings and decisions

### 3.1 Seamless infinite scrolling with intelligent preloading

**Finding.** "Infinite scroll" in PulseCoach means *unbounded-length, lazily
paged, local* lists. There is no network, so paging here is about **render and
composition cost**, not request latency. That reframes the whole problem: the
expensive part is not fetching, it is composing new item trees and letting the
frame budget absorb them.

Two lists qualify as genuinely unbounded:

- the exercise catalogue (hundreds to thousands of rows, searchable, filtered);
- workout history (grows without limit; S §10.1 retains summaries indefinitely).

Everything else is bounded and must **not** be paged: the day's plan (≤ 30
blocks, S §6.2), the active session, the summary. Paging a 6-item list adds
invalidation bugs for no gain.

**Decisions.**

- **AD-1 — Paging 3 over a Room `PagingSource`.** Local-only; no `RemoteMediator`.
  The single source of truth stays Room, which keeps the existing
  `core-database-phone` invariants intact.
- **AD-2 — Preloading is a four-tier pipeline, not a prefetch window.**

  | Tier | Trigger | Work |
  |---|---|---|
  | 0 — warm | App process start | First 60 catalogue rows + today's plan, loaded off the main thread, so Today's first frame is never a skeleton. |
  | 1 — scroll-ahead | Paging `prefetchDistance` | 10 items ahead in the direction of travel. |
  | 2 — intent | Finger down on a card > 120 ms, or card ≥ 60 % visible > 200 ms | Pre-warm the **detail screen's state** (ViewModel + query), not its composables. Cancelled on scroll-away. |
  | 3 — asset | Only if media lands later | Bounded to 6 items, **suppressed while \|velocity\| > 2000 dp/s**. |

  Tier 3's velocity gate is the "intelligent" part that most implementations
  skip: prefetching during a fling spends frames on content the user will not
  see, and the frames it steals are exactly the ones the fling needs.
- **AD-3 — Ranking is frozen per session.** The personalised order is computed
  once and held until pull-to-refresh or app resume. Re-ranking mid-scroll
  makes content jump under the user's thumb and breaks Paging 3 key stability.
  This is the single most important rule in this section.
- **AD-4 — `enablePlaceholders = false`.** Room reads are sub-millisecond; a
  skeleton that resolves in 8 ms is worse than nothing. Shimmer is reserved for
  genuinely cold paths (first launch, post-migration).
- **AD-5 — Every list terminates.** The catalogue and the filtered catalogue both
  end with an explicit terminal item. This is a deliberate, testable
  anti-pattern-break, not an oversight.

**Configuration to verify in Phase 2** (values are starting points, to be
justified by measurement, not asserted): `pageSize = 20`,
`prefetchDistance = 10`, `initialLoadSize = 60`, `maxSize = UNBOUNDED`.

### 3.2 Frictionless touch interactions

**Finding.** The friction in this app is not scrolling — it is **mid-set data
entry**. A user with a barbell in their hands must not fight the system IME,
and `DecimalInput` already carries the semantics for this (comma or period,
blank distinct from zero, select-on-edit) without yet having a surface that
exploits it.

**Decisions.**

- **AD-6 — In-app numeric keypad for set entry.** No system IME during an active
  workout. Rationale: IME show/hide latency, unpredictable IME heights breaking
  `imePadding()`, and the system keyboard's layout being irrelevant here.
  `DecimalInput` becomes the model behind a `SetEntryPad` composable.
- **AD-7 — Gesture budget is capped at two per surface.** Tap and one of
  {long-press, swipe, drag}. No double-tap-to-act anywhere: hidden gestures are
  undiscoverable, and the target users are tired. (Instagram's double-tap-to-like
  is explicitly not ported.)
- **AD-8 — Destructive actions use undo, not modal confirmation.** A `Snackbar`
  with an undo action on a 5-second window, for row-level edits (delete one
  workout, remove a set). Modal confirmation is reserved for genuinely
  unrecoverable, whole-scope actions (delete all history, S §10.3).
- **AD-9 — Spacing, not just size.** 48 dp minimum targets (existing
  `TouchTargets.MINIMUM`, C §17) **plus** ≥ 8 dp between adjacent targets. The
  existing tests assert size; the plan adds spacing assertions.
- **AD-10 — Insets are part of the interaction model.** Edge-to-edge everywhere;
  `imePadding()` on every text-entry surface; no interactive target fully inside
  the system gesture inset regions, per the predictive-back guidance. This is
  why AD-6 exists — it removes the IME from the hottest path.

### 3.3 Thumb-friendly, mobile-first navigation

**Finding.** One-handed use dominates, and PulseCoach has an unusually strict
version of the problem: the highest-value actions happen while the user is
holding something else.

**Decisions.**

- **AD-11 — Four top-level destinations, bottom-anchored:** Today · Library ·
  Progress · Settings. Four fits the thumb arc without overflow menus and maps
  to the four distinct jobs in S §14.1 without inventing screens.
- **AD-12 — The active workout is an overlay surface, not a tab.** It takes the
  whole viewport, hides the navigation bar, and owns its own motion budget
  (§3.6, AD-19). Starting a workout must not feel like browsing to a page.
- **AD-13 — Navigation never blocks a running session.** If a session is active,
  a persistent, thumb-reachable "Return to workout" affordance sits above the
  nav bar on every tab. The user cannot lose a workout by wandering.
- **AD-14 — Re-tapping the active tab scrolls to top and pops the tab's stack.**
  With a haptic tick. This is the cheapest, most-reached-for navigation gesture
  on the platform and it costs nothing to support.
- **AD-15 — Hardware back is honoured, and predictive.** Detail surfaces preview
  their dismissal (§3.5). Back from the active workout must never silently
  abandon a session; it minimises to the overlay chip of AD-13 and requires an
  explicit End (S §7, C §4.5).

### 3.4 Compelling visual hierarchy and attention-driven layout

**Finding.** "Attention-driven" is not decoration. Attention is directed by four
levers, in increasing cost and decreasing reliability: **position, size,
contrast, motion**. The plan spends them in that order.

**Decisions.**

- **AD-16 — One hero, one primary action, per viewport.** A viewport contains
  exactly one element that is both largest and most contrasted, and exactly one
  filled primary button. Everything else is secondary or tonal. This is what
  makes the screen answerable in under a second between sets.
- **AD-17 — Tonal surfaces instead of borders; three elevation levels maximum.**
  A border costs contrast budget that should go to the hero. Levels: `surface`,
  `surfaceContainer`, `surfaceContainerHighest`.
- **AD-18 — Hierarchy is carried by type, and type by a scale.** A 1.25 modular
  ratio across display / headline / title / body / label, with weight and
  tracking — not size alone — doing the work at the top of the scale. This is
  the substitute for photography (see §2), so it is load-bearing, not styling.
- **AD-19 — Data visualisation is a first-class visual asset.** Where the
  refusals in §2 remove imagery, the app earns its visual identity from charts it
  can compute honestly: per-session volume bars, the e1RM trend line (S §11.3),
  the HR zone ribbon (S §6.5), and a consistency heat strip (§3.7). Each is a
  pure function of already-tested domain data.
- **AD-20 — One animated element per viewport.** Motion is the most expensive
  attention lever and the one that most easily becomes noise. A viewport gets at
  most one moving thing, and it is the thing that changed.
- **AD-21 — Colour is never the only state indicator** (S §14.2, C §17). Every
  new visual state must ship with a shape, label, or icon difference alongside
  the colour difference. The existing `WorkoutPhaseUi.label` is the precedent.

### 3.5 Smooth view transitions

**Finding.** Compose's `SharedTransitionLayout` works with `NavHost` and is the
right tool, but it has two limitations that constrain the design now, not later:
there is **no View ↔ Compose interop** — which excludes anything wrapping
`AndroidView`, including `Dialog` and `ModalBottomSheet` — and `ContentScale` and
shape clipping do **not** animate automatically.

**Decisions.**

- **AD-22 — Shared-element transitions on exactly three relationships.**
  1. Library card → exercise detail (container transform via `sharedBounds`, since
     the content differs).
  2. Progress row → session detail.
  3. Today's plan hero → plan detail.
  No other screen pair gets one. Scarcity is what keeps them meaningful.
- **AD-23 — Modals are Compose-native, not `AndroidView`-backed.** Because of the
  interop limitation above, the rationale sheet, the set-entry pad, and all
  confirmations are built from Compose surfaces. A `ModalBottomSheet` that wraps
  a View cannot participate in a transition and cannot be screenshot-tested the
  same way.
- **AD-24 — Shared-content keys are data classes, not strings.** Per the official
  guidance, and in a paged list the key must include the stable item id (the
  existing ULID/UUIDv7 ids from `core-model`) so a recycled row cannot match the
  wrong detail screen.
- **AD-25 — Predictive back on every dismissible surface.** The documented motion
  specs are adopted verbatim rather than invented: exit scale 100 % → 90 %,
  enter scale 110 % → 100 %, fade-through at 35 % gesture progress, 8 dp
  preserved screen margin, and a decelerate interpolator rather than raw linear
  progress.
- **AD-26 — `AnimatedContent` for in-place state changes** (phase change,
  summary totals resolving, empty → populated). Transitions are **directional**:
  forward and back never share an animation, so back always reads as undoing.

### 3.6 Micro-animations that reward engagement

**Finding.** "Reward" is the part of the brief that must be redirected, not
copied. In PulseCoach the rewarded behaviour is **finishing a set**, not
scrolling. A scroll-linked reward would be actively harmful.

**Decisions.**

- **AD-27 — Motion is tokenised, never ad hoc.** A single `PulseMotion` object
  exposes the M3 Expressive spring composites — `fastSpatial`, `defaultSpatial`,
  `slowSpatial`, and the corresponding `effects` variants — plus the predictive-back
  specs of AD-25. Every animation in the app references a token. Rationale: it
  makes motion reviewable in one file, screenshot-testable, and it prevents the
  classic outcome where twelve screens have twelve durations.
- **AD-28 — Spring tokens, not duration/easing, for anything interruptible.**
  Anything a gesture can interrupt (drag, dismiss, reorder, expand) uses a spring
  so it inherits gesture velocity. Fixed durations are reserved for
  non-interruptible, self-terminating sequences.
- **AD-29 — The reward ladder is short, escalating, and ends.** Three rungs, and
  nothing above them:

  | Rung | Trigger | Motion | Haptic |
  |---|---|---|---|
  | Confirm | A set is logged | Ring fills, counter rolls to the new value | Single tick |
  | Target met | Every prescribed set at or above target (S §25.1) | Exercise header resolves to a met state | Double tick |
  | Record | A load PR or e1RM PR (S §11.3, C §9) | PR chip springs in; the numeric value rolls up | Distinct 3-pulse pattern |

  No confetti, no mascot, no sound beyond the existing TTS cue. Restraint is
  what makes the top rung legible; a reward that fires constantly is not a reward.
- **AD-30 — Haptics are a token set with a test double.** `HapticTokens` maps to
  `HapticFeedbackConstants` / `VibrationEffect`, with a no-op implementation for
  tests and for devices without an actuator. The vocabulary mirrors the watch's
  `HapticWaveform` (S §12.2) so the same event feels the same on both devices.
- **AD-31 — Motion is a state-communication channel, not an ornament.** Every
  animation must be removable without losing information. If removing it loses
  information, it is a bug, not an animation.
- **AD-32 — The active workout gets a reduced motion budget.** This is a
  measurement-driven constraint, not an aesthetic preference: S §20.14 caps a
  60-minute workout at 15 percentage points of watch battery and 10 of phone
  battery. Continuous animation on the workout screen competes directly with
  that gate. The active surface animates **only** on phase transitions and set
  completion.

### 3.7 Personalised feeds that maximise retention — reframed

**Finding.** The brief's objective and the product's objective are not the same
thing. Retention in a fitness product is **adherence**: did the user train this
week. Optimising session length would raise one number and lower the other.

**Decisions.**

- **AD-33 — Retention is measured as adherence, not session length.** Primary
  metric: planned sessions completed per week. Secondary: plan acceptance rate,
  and **time from app open to first rep** — which must go **down** as a result of
  this work. A UX change that increases time-on-app and decreases time-to-first-rep
  is a regression.
- **AD-34 — Personalisation is a pure Kotlin function in `:core-engine`.** A
  `ContentRanker` producing a stable order plus a reason code, from inputs
  already available offline:

  | Input | Source |
  |---|---|
  | Recent muscle-group load | S §11.3 / C §12.3 muscle balance |
  | User goal and experience | Local profile (S §4.1) |
  | Today's plan and its rationale | Deterministic planner (S §11.2) |
  | Proximity to a PR | History + e1RM (C §9) |
  | Novelty / underexposed movements | Catalogue + history |

  It lives in `core-engine` for the same reason every other rule does: S §5.2
  requires that module to be pure, so the ranking is unit-testable without a
  device. **Domain ask:** none — every input already exists. This is the single
  most important constraint on the personalisation design, and it is satisfied.
- **AD-35 — Every personalised surface is explainable.** The planner already
  carries machine-readable reason codes and user-readable rationale
  (S §11.2.6, S §20.9). The feed inherits that contract: "Recommended because
  you have not trained back this week" is shown, not hidden. Same rule, same
  reason codes, no new mechanism.
- **AD-36 — Consistency is shown as a record, never as a threat.** The Progress
  tab shows a calendar heat strip of trained days. There is no streak counter,
  no streak-loss warning, and no "don't break your streak" copy. A missed day
  produces a neutral, empty cell.
- **AD-37 — The feed is finite and says so** (see AD-5). "You've seen the whole
  catalogue" is the designed end state.

---

## 4. Architecture decisions summary

| ID | Decision | Driven by |
|---|---|---|
| AD-1 | Paging 3 + Room `PagingSource`, no `RemoteMediator` | S §2.11, S §10.1 |
| AD-2 | Four-tier preload pipeline with a velocity gate | Perf budget |
| AD-3 | Ranking frozen per session | Paging key stability, UX |
| AD-4 | `enablePlaceholders = false` | Local read latency |
| AD-5 | Every list has a terminal state | §2 refusal |
| AD-6 | In-app numeric keypad for set entry | Friction |
| AD-7 | Gesture budget capped at two per surface | Discoverability |
| AD-8 | Undo over modal confirm for row-level destruction | Recovery UX |
| AD-9 | 48 dp **and** ≥ 8 dp spacing | C §17 |
| AD-10 | Edge-to-edge, `imePadding()`, no targets under gesture insets | Predictive-back guidance |
| AD-11 | Four bottom destinations | Thumb zone |
| AD-12 | Active workout is a full-viewport overlay | Focus |
| AD-13 | Persistent return-to-workout affordance | S §7 (no accidental loss) |
| AD-14 | Re-tap tab → scroll to top + pop stack | Platform convention |
| AD-15 | Back honours predictive back; never abandons a session | S §7, C §4.5 |
| AD-16 | One hero, one primary action per viewport | Attention economy |
| AD-17 | Tonal surfaces, three elevation levels | Contrast budget |
| AD-18 | Type scale carries hierarchy (substitute for imagery) | S §6.1, S §24 |
| AD-19 | Data visualisation as the visual identity | S §11.3, §6.5, C §12.3 |
| AD-20 | One animated element per viewport | Motion budget |
| AD-21 | Colour is never the only indicator | S §14.2, C §17 |
| AD-22 | Shared elements on exactly three relationships | Focus |
| AD-23 | Compose-native modals (no `AndroidView` interop) | SharedTransitionLayout limit |
| AD-24 | Data-class shared-content keys including stable ids | Official guidance |
| AD-25 | Predictive back to the documented motion specs | Official specs |
| AD-26 | Directional `AnimatedContent`; back ≠ forward | Orientation |
| AD-27 | Tokenised motion (`PulseMotion`) | Reviewability |
| AD-28 | Springs for interruptible motion | Gesture physics |
| AD-29 | Three-rung reward ladder, then nothing | §2 refusal |
| AD-30 | `HapticTokens` with a no-op double | Testability, S §12.2 |
| AD-31 | Every animation removable without information loss | A11y |
| AD-32 | Reduced motion budget on the active workout | S §20.14 battery gate |
| AD-33 | Retention = adherence; time-to-first-rep must fall | §3.7 |
| AD-34 | `ContentRanker` is pure Kotlin in `:core-engine` | S §5.2, S §2.9 |
| AD-35 | Personalisation is explainable via reason codes | S §11.2.6 |
| AD-36 | Consistency shown as record, not threat | §2 refusal |
| AD-37 | Feed is finite and announces its end | §2 refusal |

### 4.1 Dependencies to add

All go into `gradle/libs.versions.toml` under the existing pinning rule
(S §3.2). **Every version must be resolved against `maven-metadata.xml` before
use** — this project has already been bitten once by a non-existent
`health-services-client:1.1.0` (S §22, `IMPLEMENTATION-PLAN.md` §11.6).

| Dependency | Purpose | Phase |
|---|---|---|
| `androidx.navigation:navigation-compose` | NavHost, type-safe routes | 0 |
| `androidx.paging:paging-runtime`, `androidx.paging:paging-compose` | Paged lists | 2 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable` | Stability of list params | 1 |
| `androidx.compose.material3:material3-adaptive-navigation-suite` | `NavigationSuiteScaffold` | 0 |
| `androidx.benchmark:benchmark-macro-junit4` + a `:benchmark` module | Jank/startup gates | 7 |
| `io.github.takahirom.roborazzi` (or Paparazzi) | Screenshot/motion regression under Robolectric | 1 |

**Navigation version decision — AD-38.** Use **Navigation Compose with
type-safe (Kotlin-serialization) routes**, not Navigation 3. Rationale: Nav3 is
still alpha, and this project pins stable dependencies by policy. Nav3's
cleaner `SharedTransitionLayout` integration is recorded as a revisit trigger,
not adopted now. Revisit when Nav3 reaches stable **and** the shared-element work
in Phase 3 has measurable pain that Nav3 would remove.

**Motion-token availability — AD-39.** The M3 Expressive spring composites may
not be exposed as named tokens in the `material3` version resolved by Compose BOM
`2025.09.00`. Phase 1 therefore **starts by verifying the resolved `material3`
version**, and if the tokens are absent, `PulseMotion` defines the composite
`SpringSpec` values explicitly (the published damping/stiffness ratios and the
documented fallback curves/durations) rather than upgrading a pinned dependency
mid-phase. This is a verification task with a defined fallback, not an unknown.

---

## 5. Component hierarchy

### 5.1 Module layout

The UI lives in `:app-phone` (S §5.2). Two additions only:

```text
:core-engine
  └─ feed/ContentRanker.kt          // AD-34 — pure, testable, no Android

:app-phone/src/main/kotlin/com/example/pulsecoach/phone/
  ui/
    theme/        Color.kt  Type.kt  Shape.kt  Elevation.kt  Motion.kt  Theme.kt
    component/    PulseCard  PulseRail  PulseChip  PulseMeter  PulseSkeleton
                  PulseEmptyState  PulseErrorState  PulseSectionHeader
    motion/       PulseMotion (tokens)  HapticTokens  MotionModifiers
    scroll/       ScrollVelocityTracker  PrefetchStrategy  StickyHeader
    nav/          PulseNavHost  Destinations  PulseNavBar  PulseTopBar
    today/        TodayScreen  TodayViewModel  ReadinessCard  PlanHero  RationaleSheet
    plan/         PlanDetailScreen  BlockList  BlockRow
    library/      LibraryScreen  LibraryViewModel  ExerciseCard  ExerciseDetailScreen
    progress/     ProgressScreen  ProgressViewModel  SessionDetailScreen
                  ConsistencyStrip  VolumeChart  E1rmTrendChart
    session/      ActiveWorkoutSurface  SessionViewModel  SetEntryPad  RestRing
                  SessionSummaryScreen
    settings/     SettingsScreen  SettingsViewModel
```

### 5.2 Composition tree

```text
MainActivity
└─ PulseCoachTheme                    // dynamic colour ≥ 31, static fallback; MotionLocal
   └─ PulseCoachApp                   // edge-to-edge, insets consumed here
      └─ SharedTransitionLayout       // AD-22/23/24 — one instance, app-wide
         └─ AnimatedContent / NavHost
            ├─ Scaffold
            │  ├─ topBar     PulseTopBar            // collapsing, scroll-linked (IP-9)
            │  ├─ bottomBar  PulseNavBar            // 4 destinations (AD-11)
            │  └─ content    PulseNavHost
            │     ├─ TodayGraph
            │     │  ├─ TodayRoute      → TodayScreen
            │     │  │     ├─ ReadinessCard          // hero (AD-16)
            │     │  │     ├─ PlanHero               // ← sharedBounds target 3 (AD-22)
            │     │  │     ├─ RationaleSheet         // Compose-native (AD-23)
            │     │  │     └─ DiscoverRail           // horizontal, tier-2 preload
            │     │  └─ PlanDetailRoute → PlanDetailScreen
            │     ├─ LibraryGraph
            │     │  ├─ LibraryRoute    → LibraryScreen
            │     │  │     ├─ SearchField            // debounced, sticky
            │     │  │     ├─ FilterChips
            │     │  │     └─ ExerciseCardList       // LazyColumn + Paging (AD-1)
            │     │  │           └─ ExerciseCard     // ← sharedBounds source 1
            │     │  │           └─ FeedTerminal     // AD-5
            │     │  └─ ExerciseDetailRoute → ExerciseDetailScreen
            │     ├─ ProgressGraph
            │     │  ├─ ProgressRoute   → ProgressScreen
            │     │  │     ├─ ConsistencyStrip       // AD-36
            │     │  │     ├─ VolumeChart / E1rmTrendChart   // AD-19
            │     │  │     └─ HistoryList            // LazyColumn + Paging
            │     │  └─ SessionDetailRoute → SessionDetailScreen
            │     └─ SettingsGraph
            │        └─ SettingsRoute  → SettingsScreen
            ├─ SessionOverlay                         // AD-12, AD-32
            │  └─ ActiveWorkoutSurface → SetEntryPad  // AD-6
            └─ ReturnToWorkoutChip                    // AD-13, above nav bar
```

### 5.3 State ownership

| State | Owner | Lifetime |
|---|---|---|
| Active session phase/timers | **Watch** (S §5.1) | Session |
| Phone mirror of active session | `SessionViewModel` | Session |
| Paged catalogue, history | Room `PagingSource` → `PagingData` | Process |
| Ranking order | `ContentRanker` output, **frozen** (AD-3) | Until refresh/resume |
| UI-only state (scroll, expanded, selection) | `rememberSaveable` in composable | Composition |
| Motion tokens, haptics | `CompositionLocal` | Process |

**Non-negotiable:** the phone must not introduce a second advancing engine.
`SessionViewModel` is a *mirror* of watch state (S §5.1). Any animation that
implies progress must be driven by state that arrived from the watch, never by a
local timer.

---

## 6. Interaction pattern catalogue

Each pattern names its trigger, motion token, haptic, and accessibility
obligation. This table is the review artefact for Phase 5 — a pattern that is
not in this table does not ship.

| ID | Pattern | Trigger | Motion (AD-27) | Haptic (AD-30) | A11y obligation |
|---|---|---|---|---|---|
| IP-1 | Card press | Touch down / up | Scale 0.97 in, `fastSpatial` out | — | ≥ 48 dp; role = Button |
| IP-2 | Card long-press | 500 ms hold | Tonal lift, `defaultSpatial` | Single tick | Alternative path to every long-press action |
| IP-3 | Container transform | Card → detail | `sharedBounds`, `defaultSpatial` | — | Focus moves to detail heading |
| IP-4 | Predictive back | Edge swipe | AD-25 specs verbatim | — | Must not be shadowed by edge drag targets |
| IP-5 | Overscroll | Scroll past end | Stretch, then spring return | — | Never hides content at rest |
| IP-6 | Tab re-tap | Re-tap active tab | Scroll-to-top, `slowSpatial` | Single tick | Announces "scrolled to top" |
| IP-7 | Pull-to-refresh | Drag down at top | Indicator + `defaultSpatial` | Single tick | Refresh result announced |
| IP-8 | Swipe row action | Horizontal drag | `SwipeToDismissBox`, spring | Single tick | Action also exposed as a button |
| IP-9 | Collapsing header | Scroll | `TopAppBarScrollBehavior`, scroll-linked | — | Title remains available to AT when collapsed |
| IP-10 | Set logged (rung 1) | Complete set | Ring fill + counter roll | Single tick | New value announced |
| IP-11 | Target met (rung 2) | All sets at/above target | Header resolves | Double tick | State text, not colour alone |
| IP-12 | Record (rung 3) | Load or e1RM PR | PR chip springs in + value roll-up | 3-pulse | "Personal record" announced |
| IP-13 | Phase transition | Watch state change | `AnimatedContent`, directional | Per S §12.2 pattern | Phase label always present |
| IP-14 | Rest ring | Watch state change | Continuous ring, 1 Hz max | — | Numeric remaining time always shown |
| IP-15 | Undo | Destructive row action | Snackbar slide, `fastSpatial` | — | 5 s window; focus moves to snackbar |
| IP-16 | End-of-feed | Scroll to terminal item | Fade in, no motion | — | Announced as list end |
| IP-17 | Degraded state | Permission/sensor loss | `AnimatedContent` swap | — | Must state what is unavailable (S §16) |

**Anti-patterns explicitly banned, and the test that enforces them:** see §8.

---

## 7. Performance optimisation strategy

### 7.1 Frame budget

| Target | Value |
|---|---|
| Frame budget | 16.6 ms @ 60 Hz, 8.3 ms @ 120 Hz |
| Jank target | < 1 % of frames over 16 ms during catalogue scroll (Pixel 6 class) |
| Startup | Time-to-first-frame of Today ≤ 400 ms warm |
| Prefetch waste | 0 items composed while \|velocity\| > 2000 dp/s |

### 7.2 Compose-level rules

Derived from the official Compose performance guidance and applied as review
criteria:

1. **Stability.** Map every domain type to an `@Immutable` UI model in the
   ViewModel. Compose must never see a Room entity directly. Domain `data class`es
   containing `List` are unstable, which silently disables skipping.
2. **Immutable collections.** Use `kotlinx-collections-immutable` for list
   parameters so skipping survives.
3. **Stable keys and content types.** `items(key = { it.id }, contentType = { … })`
   in every lazy list. Keys come from the existing ULID/UUIDv7 ids.
4. **Defer state reads.** `Modifier.offset { }`, `graphicsLayer { }`,
   `alpha = { }` lambdas for all scroll-driven effects. Never read scroll state
   in a composable body.
5. **`derivedStateOf`** for derived booleans such as "is scrolled past header",
   so the header recomposes on threshold crossings rather than per frame.
6. **No backwards writes.** Never write to state already read in the same
   composition.
7. **No `SubcomposeLayout` in hot paths.** It is the standard cause of lazy-list
   jank; avoid it in `ExerciseCard`, `ExerciseCardList`, and history rows.
8. **`animateItem()` only on the top N items**, and keyed — index-keyed item
   animation breaks on paging insertion.
9. **Compose compiler metrics task** enabled in CI to catch newly unstable
   parameters at the point they are introduced.
10. **Strong skipping** is on by default in the pinned Kotlin 2.2.x compiler;
    verify rather than assume.

### 7.3 Startup and build

- **Baseline profile** covering cold start → Today → Library scroll. Compose's
  default profile covers only library code; an app-specific profile is required
  to get the benefit.
- **Macrobenchmark** (`:benchmark` module) with `StartupTimingMetric` and
  `FrameTimingMetric`. Benchmarks run on **release + R8** builds only; debug
  numbers are meaningless.
- R8 enabled for release benchmarks (currently `isMinifyEnabled = false` in
  `app-phone/build.gradle.kts` — the benchmark variant needs it on).

### 7.4 Data layer

- Room queries for paged surfaces must be indexed on the sort key. The catalogue
  and history DAOs already exist; Phase 2 audits the generated SQL for the
  ranking `ORDER BY`, since a non-indexed sort on a large table will dominate the
  frame budget regardless of Compose tuning.
- `enablePlaceholders = false` (AD-4).
- Ranking (`ContentRanker`) runs off the main thread and its result is cached
  (AD-3). It is O(n log n) over the catalogue and must not run per scroll frame.

### 7.5 Battery — the constraint that limits motion

S §20.14 is an acceptance gate: a 60-minute workout consumes ≤ 15 pp of watch
battery and ≤ 10 pp of phone battery. Continuous animation on the active workout
screen competes with that gate directly. AD-32 is therefore a **performance**
decision, not a taste decision, and Phase 4 must measure it rather than assume
it. On the active surface: animate on phase transitions and set completion, and
nothing else.

---

## 8. Accessibility and motion safety

Non-negotiable, and the regression suite already exists to prove it.

| Requirement | Source | How it is enforced |
|---|---|---|
| 48 dp minimum targets | S §14.1, C §17 | Existing `TouchTargets.MINIMUM`; rendered-semantics assertions extended to every new control |
| ≥ 8 dp between adjacent targets | AD-9 (new) | New spacing assertion |
| Icon-only actions have descriptions | C §17 | Existing convention: description on the **same** semantics node as the click action |
| Colour never the only state indicator | S §14.2, C §17 | Every new state ships a label/icon/shape difference (AD-21) |
| Reduced motion honoured | AD-40 (new) | When `ANIMATOR_DURATION_SCALE == 0`, motion tokens collapse to instant/opacity-only. Tested. |
| Every animation removable without information loss | AD-31 | Design review criterion |
| Edge-to-edge insets respected | AD-10 | Predictive-back guidance; no targets under gesture regions |

**Motion-accessibility testing gap — flagged honestly.** Robolectric renders
composables and asserts semantics, but it does not render *motion*. The existing
`:app-phone` suite therefore cannot prove IP-3, IP-4, IP-12, or IP-13. Phase 1
must establish a screenshot/visual-regression harness (Roborazzi or Paparazzi)
or accept that these patterns are verified by instrumented test plus manual
review. Leaving this unaddressed would repeat the `IMPLEMENTATION-PLAN.md` §12
mistake of an unstated gap.

---

## 9. How we will know it worked

| Metric | Direction | Source |
|---|---|---|
| Planned sessions completed per week | **up** (primary) | `workout_session` |
| Time from app open to first rep | **down** (hard requirement) | Local diagnostics (S §17) |
| Plan acceptance rate | up | `daily_plan` vs `plan_snapshot` |
| Jank % during catalogue scroll | < 1 % | Macrobenchmark |
| Cold-start time-to-first-frame | ≤ 400 ms | Macrobenchmark |
| Time-on-app | **not optimised; reported only** | S §17 |

If time-on-app rises while time-to-first-rep also rises, the work has failed
regardless of how good it looks.

---

## 10. Phasing

Each phase follows the project's existing red → green → refactor discipline.

| Phase | Content | Gate |
|---|---|---|
| **0** | UI shell: `<activity>`, `PulseCoachTheme`, `PulseNavHost`, 4 destinations, edge-to-edge insets, dependency pins verified (AD-39) | App launches to Today; nav round-trip works; Robolectric `sdk=34` constraint respected |
| **1** | Design system: type scale, colour roles, elevation, `PulseMotion` tokens, `HapticTokens`, screenshot harness | Tokens reviewed; reduced-motion collapse tested (AD-40); screenshot baseline committed |
| **2** | Paged surfaces: Library + Progress, `PagingSource`, filters, search, terminal state, four-tier preload | Paging invalidation tests green; DAO sort indexes audited; no jank in Robolectric-scrollable smoke test |
| **3** | Today + Plan detail; three shared-element relationships; predictive back | Shared-content keys are data classes including ids (AD-24); back-preview verified on device |
| **4** | Active workout overlay, `SetEntryPad` (AD-6), rest ring, session summary | Existing 48 dp / description tests still green; battery measurement of AD-32 begun |
| **5** | Micro-interaction and reward layer: IP-1…IP-17, reward ladder (AD-29) | Every shipped pattern is in the §6 table; banned-pattern tests present |
| **6** | `ContentRanker` in `:core-engine` + explainability surface | Pure-module unit tests (no Android, no clock); deterministic for identical inputs; reason codes exposed |
| **7** | Performance hardening: baseline profile, `:benchmark` module, R8 release benchmarks | Jank and startup gates met on release builds |
| **8** | Accessibility + motion safety pass, screenshot regression suite | Every row of §8 asserted; AD-31 review complete |

Dependencies: 1 → 2 → 3 → 4 → 5. Phase 6 depends only on 1 (it is pure
Kotlin) and can run in parallel with 2–5. Phase 7 requires 2–5. Phase 8 closes
the loop.

---

## 11. Risks

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| 1 | M3 Expressive spring tokens absent from the resolved `material3` | Phase 1 blocked | AD-39: verify first, hand-author `SpringSpec` fallback, do not upgrade a pinned dep mid-phase |
| 2 | Navigation 3 churn | Rework of Phase 0/3 | AD-38: pin stable Navigation Compose; record Nav3 as a revisit trigger |
| 3 | `SharedTransitionLayout` cannot transition View-backed surfaces | Modals would need rebuilding | AD-23: build modals Compose-native from the start |
| 4 | Motion vs S §20.14 battery gate | Acceptance failure | AD-32: reduced budget on the active surface; Phase 4 measures |
| 5 | Robolectric cannot verify motion | Silent quality gap | §8: screenshot harness or explicit instrumented coverage; gap stated, not hidden |
| 6 | Paging + frozen ranking interaction | Content jumps, wrong detail opens | AD-3 + AD-24: frozen order per session, keys include stable ids |
| 7 | Domain `List` fields make UI models unstable | Jank with no obvious cause | §7.2 rule 1: map to `@Immutable` UI models in the ViewModel; compiler metrics in CI |
| 8 | "Addictive" framing drifts into dark patterns over time | Product-integrity failure | §2 refusals are written down and testable; Phase 5 gate checks banned patterns |
| 9 | The UI layer is built on a domain layer with 670 tests | Regressions in tested behaviour | UI must not change domain contracts; `:core-engine` additions (Phase 6) follow the same purity rule |
| 10 | Non-indexed paged `ORDER BY` | Jank that no Compose tuning fixes | Phase 2 DAO index audit |

---

## 12. Out of scope

- Any change to `:core-model`, `:core-engine`, `:core-protocol`,
  `:core-database-phone`, or `:app-wear` **except** the additive
  `ContentRanker` in `:core-engine` (AD-34).
- Social, sharing, or feed-content features (S §21 defers these).
- Server-side or ML personalisation (S §2.9, §2.11).
- Exercise photography or video (S §6.1, §24 — licensing).
- A generative or conversational coach (S §21).
- Wear-side engagement work. The watch keeps `ScalingLazyColumn` +
  `PositionIndicator` and gets no infinite scroll; the plan touches the watch
  only to keep the haptic vocabulary consistent (AD-30).
- Public release readiness.

---

## 13. Summary of the position

The interaction craft in the brief is worth having, and most of it transfers.
The objective is not. PulseCoach's own specification already commits to a
deterministic, local, explainable, private system, and its acceptance criteria
already cap battery, cue latency, and phase-transition timing. An engagement
layer that fights those constraints would lose.

So this plan takes the seven techniques, applies them to surfaces that are
genuinely worth browsing (catalogue, history, plan), and moves the reward loop
off the scroll gesture and onto the set. It keeps infinite scrolling where the
data is genuinely unbounded and gives every list an ending. It keeps
personalisation, but as a pure, testable, on-device function with a visible
reason — the same contract the planner already honours.

The result should feel fast, deliberate, and finished. Not endless.
