# PulseCoach — quality audit

**Date:** 2026-09-16
**Scope:** all six modules (`:core-model`, `:core-engine`, `:core-protocol`,
`:core-database-phone`, `:app-phone`, `:app-wear`)
**Trigger:** bring the codebase to a standard that does not read as generated.
**Result:** 879 tests, 0 failures; 0 compiler warnings; ktlint clean; both APKs
assemble; 12 screenshot baselines committed and verified.

---

## 1. What "slop" means here

The research position is that AI-generated code is not identified by any single
bad line. It is identified by *properties of the whole*: the same thing written
twice with a small difference, an abstraction that exists for one caller,
conventions that drift by file, tests that assert nothing, and comments that
restate code or — worse — describe behaviour the code does not have.

The consequence that shaped this audit: **slop is not fixed by trying harder.**
It is fixed by a mechanical baseline that a build enforces, because the
properties are global and a reviewer reads one file at a time. So the audit
produced two kinds of output: corrections, and gates.

| Signal | How it was searched |
|---|---|
| Near-duplicate implementations | Normalised 5- and 6-line windows, import lines excluded, matched across all main sources |
| Unnecessary abstraction | Every `interface` / `sealed interface` declaration, classified by implementation count and consumer |
| Pattern drift | Same construct compared across sibling files (spacing, scrolling, test conventions, import layout) |
| Hollow tests | Parsed every `@Test` body and flagged those with no assertion call; plus `assertTrue(true)`, `@Ignore` |
| Ceremonial comments | `TODO`/`FIXME`/`HACK`/`XXX`; comment patterns that restate the following line; banner distribution |

---

## 2. Findings

| # | Signal | Finding | Disposition | Evidence |
|---|---|---|---|---|
| A1 | Near-duplicate + drift | The screen frame — `Column` + `fillMaxSize` + scroll + `screenInset` padding + `spacedBy` — was copied into all four screens. Three used `xl`, the library used `lg`; two scrolled, two did not. None of the differences was decided. | Extracted `PulseScreen` and `PulseSection`; all four screens rebased | `PulseScreenTest` (3), `PulseCoachAppTest.every destination's screen sits on the shared frame` |
| A2 | Ceremonial documentation | `PulseMeter`'s KDoc claimed `clearAndSetSemantics` made a screen reader announce each fact once. The call was scoped to the progress indicator, leaving both `Text` siblings in the tree — so the label and value were each announced **twice**. The comment described behaviour the code did not implement, and nothing tested it. | Moved the call to the whole meter; description now carries label, value, and proportion | `PulseMeterTest` (4), incl. the negative half |
| A3 | Unverified plan-mandated surface | `PredictiveBack` (AD-25's specs, which the plan's §4.1 places in the motion module) and `PulseMeter` (the plan's component list) had no consumer and no test. | **Kept** — the plan names them, so the gap was verification, not existence. Both pinned by tests | `the predictive-back specs are the published ones`, `PulseMeterTest` |
| A4 | Unused surface | `PulseTheme.text`, `PulseTextStyles.metricLarge` / `.timer` / `.setLine`, `PulseElevation.NO_SHADOW` were referenced only by their own declarations. | Removed | zero references project-wide |
| A5 | Deprecated API | `PersistentList.addAll` in `ProgressScreen` and `ConsistencyStripTest`. | Replaced with `toPersistentList()` | gate now rejects it (see B3) |
| A6 | Hollow tests | **0.** Two candidates, both false: one asserts by not throwing (its stated purpose), one was a parser artefact of a `let { }` lambda. No `assertTrue(true)`, no `@Ignore`. | No action | full-suite scan |
| A7 | Unnecessary abstraction | **0.** All 24 interface declarations are sealed domain unions, Room DAOs, or genuine seams with two implementations (`HapticTokens`/`NoOp`, `SpeechEngine`, and the `WorkoutClock`/`IdGenerator`/`InstantSource` determinism seams). | No action | declaration-by-declaration review |
| A8 | Ceremonial comments | **0** `TODO`/`FIXME`/`HACK`/`XXX`. 391 banner comments: 333 in test files and 58 in main, of which 23 are section dividers in the 1250-line `WorkoutEngine`. These label groups in long files rather than restating code. | No action | marker grep, banner distribution |
| A9 | Layout defect, invisible to assertions | `ConsistencyStrip` sized its cells with a fixed `20.dp`. The strip is a fixed *count* of days — four weeks, 28 — so its natural width was a constant: 668 dp. Progress gives it 339 dp. The last eight days were drawn past the edge of the card and clipped. Three tests covered the component and all passed, because none of them measured a width. | Cells now divide the width they are given (`weight` + `aspectRatio`); gate added | `the strip fits the width it is given`, and the `progress-*` baselines |

### The finding that mattered most

A4–A6 are clean. A1 is ordinary duplication. **A2 is the one worth remembering**:
a component whose comment documented a property its code did not have, in a
component with no test. Every reading of the file confirmed the intent, and only
measuring the semantics tree showed the code disagreed with it. That is the same
failure mode recorded in the implementation log — *"a claim of coverage that
cannot fail"* — in a different costume.

**A9 is the one that justifies the screenshot harness**, and it was found by it
rather than by review. The arithmetic is not subtle once written down — 28 cells
of 20 dp plus 27 gaps is 668 dp, and the card offers 339 — but no assertion in the
suite asked a question whose answer could be "it does not fit". The component's
tests checked how many cells there were, what each one announced, and that an
empty week still rendered; all three are true of a strip that is half off-screen.
Semantics and layout bounds describe intent. A picture describes the result.

Both findings share a shape: **the code was confident and wrong, and the
confidence was the reason nobody looked.** The remedy in each case is a check
that cannot be satisfied by the code's own account of itself.

---

## 3. Gates that now prevent recurrence

| # | Gate | Prevents |
|---|---|---|
| B1 | `.editorconfig` as the single ruleset (max line 120, `ktlint_official`, experimental rules on) | Per-file style drift |
| B2 | `ktlintCheck` wired into `check` with `ignoreFailures = false` | Style regressing to a review topic |
| **B3** | **`allWarningsAsErrors` for every Kotlin compile task, all modules** | **A gate that reports clean without running** |
| B4 | `PulseCoachAppTest` walks `PulseDestination.entries` and asserts one `PulseScreen` per destination | A new screen hand-rolling its own frame |
| B5 | `PlanModelTest` asserts each model's `init` validation on the `copy()` path | Validation moving into factories and failing silently |
| **B6** | **`verifyRoborazziDebug` compares 12 committed baselines against a rendered frame** | **A layout defect that every semantic assertion is blind to (A9)** |

### Why B3 exists

The zero-warning gate was previously a command someone had to remember to run
with the build cache disabled, and it had quietly stopped being true. Four
`data class … internal constructor` declarations were emitting
*"Non-public primary constructor is exposed via the generated `copy()` method"*,
and a routine `compileKotlin` reported nothing — **a compile task restored from
the build cache replays no compiler output.** The first scan in this audit was
itself invalid for that reason; it reported clean and was believed.

Failing the build makes the claim unfalsifiable in the useful direction. The gate
was verified with a positive control: a deliberately deprecated call turned the
build red with `e:`, not `w:`.

The four declarations were fixed rather than suppressed. The `internal` modifier
was advertising an encapsulation that never existed — a data class gets a public
`copy()` taking every parameter, so any caller could already rebuild an instance
field by field. `init` validation is what actually rejects an invalid instance,
and it runs on the `copy()` path too. That is now asserted, not assumed.

### Why B6 exists

The UX plan's Phase 1 names a screenshot harness as content and "screenshot
baseline committed" as its gate, and §8 names it as the remedy for the fact that
Robolectric cannot verify motion. It is Roborazzi on Robolectric — not Paparazzi
and not layoutlib — so it reuses the existing `sdk=34` sandbox rather than
introducing a second rendering path.

Twelve baselines: four destinations × two colour schemes, plus the two components
with no other rendering path (`PulseMeter`, which has no consumer, and
`ConsistencyStrip`, whose fill-versus-outline distinction is a question only a
picture answers). They render the **real shell** and reach each destination by
clicking the **real navigation bar**, so the captures are statements about the
app rather than about a component.

Three things about it are worth stating, because each is a way a screenshot suite
quietly becomes worthless:

1. **It is a no-op under `./gradlew test`.** Roborazzi's capture returns
   immediately unless one of its own tasks set a `roborazzi.test.*` property, and
   a plain `test` run is not one of them. The gate is `verifyRoborazziDebug`; a CI
   configuration that runs only `test` has not run the harness at all.
2. **Robolectric's graphics mode is pinned to `NATIVE`.** Under the legacy mode
   the canvas does not rasterise, every capture comes back blank, and a blank
   baseline matches a blank baseline. Naming the mode turns that failure into a
   build error instead of a silently empty PNG.
3. **There is no reduced-motion baseline, and the reason is evidence rather than
   preference.** A reduced-motion capture of Today was recorded and came back
   *byte-identical* to the unreduced one — same MD5 — because reduced motion
   changes durations and springs, and a settled frame has no duration. A baseline
   that provably cannot differ from its neighbour can never fail for the reason
   its name claims. AD-40's collapse is asserted where it is observable instead,
   on the specs, in `PulseMotionTest`.

The gate was verified with a positive control, like B3: enlarging a component's
icon by 8 dp turned both destination tests red and left the build failing.

The harness does **not** close the motion gap, and §5 says so precisely.

---

## 4. Verification

```
./gradlew clean
./gradlew ktlintCheck test assembleDebug assembleRelease --rerun-tasks --no-build-cache
  → 322 actionable tasks: 322 executed
  → BUILD SUCCESSFUL
  → 0 `w:` lines, 0 `e:` lines

./gradlew :app-phone:verifyRoborazziDebug
  → BUILD SUCCESSFUL (12 baselines compared)
```

The screenshot gate is a **separate invocation**, and that is not a convenience.
`verifyRoborazziDebug` runs the same test task with a different property set, so
folding it into the line above would run `testDebugUnitTest` twice with
contradictory configuration. More importantly, `test` alone does not exercise the
baselines at all (see B6, item 1) — a green `test` is not evidence that the app
still looks right.

| Module | Tests |
|---|---|
| `:core-model` | 173 |
| `:core-engine` | 469 |
| `:core-protocol` | 64 |
| `:core-database-phone` | 43 |
| `:app-phone` | 113 |
| `:app-wear` | 17 |
| **Total** | **879, 0 failures** |

`--rerun-tasks --no-build-cache` is not incidental. It is the only form of this
command that means anything, for the reason in §3.

---

## 5. Noted, not addressed

Stated rather than left to be discovered. An invisible gap is worse than a known
one.

1. **`PulseRail` and `PulseSkeleton`** appear in the plan's component list (§5,
   line 450) and are not built. Neither is referenced by any screen the plan
   phases in, so both are deferred rather than missing — but the plan's list and
   the code disagree, and that should be reconciled when the surface that needs
   them arrives.
2. **Motion is narrowed, not closed.** The screenshot harness renders a settled
   frame, and the Compose test rule advances its clock to idle before the capture,
   so an animation is always complete by the time the frame is read. That is what
   makes the baselines stable — and it is exactly why a spring mid-flight remains
   outside what any JVM test can observe. The plan's §8 named a screenshot harness
   as the remedy; it is a partial one, and the honest description is that the gap
   is now smaller and still real. Whether a spring *feels* right is still a
   question only a device answers.
3. **The consistency strip's cell size is now a consequence of the layout rather
   than a decision.** Fixing A9 by dividing the available width keeps the
   single-row design and the four-week span, but it leaves each day roughly 10 dp
   across on a 411 dp phone, which is small. The alternative — a 7-column calendar
   grid, which is what "calendar heat strip" most naturally describes — would give
   cells about 45 dp and is very likely the better design. It was **not** taken
   here, because it changes the visual identity of a surface rather than fixing a
   defect, and the plan makes that identity a first-class concern (AD-19). It is
   recorded as a design decision for the plan's owner rather than made unilaterally.
4. **`WorkoutEngine.kt` is 1250 lines.** It is a single cohesive state machine
   with 23 section dividers, so it reads as organised rather than accreted, and
   splitting it would be an architectural change rather than a quality fix. It is
   flagged here as the largest remaining concentration of complexity.
