# openGym Adaptation Review

Date: 2026-09-15  
Target: PulseCoach Android + Wear OS specification  
Source: https://github.com/viruhemanth/openGym  
Inspected branch: `main`  
Inspected commit: `c42ba6b98e3776af5981f20c05ba392238799670`

## Executive Finding

openGym is useful as a strength-training product reference, not as a technical
foundation for PulseCoach. It is a React/Vite application packaged for Android
with Capacitor. It contains no Wear OS app, Health Services integration, live
watch sensors, Data Layer protocol, Android workout foreground service, or
native Text-to-Speech implementation.

PulseCoach must retain its native Kotlin, Compose, watch-authoritative
architecture. The reusable material is limited to independently reimplemented
domain behavior and assets/data obtained from their permissively licensed
original sources.

## License Boundary

openGym's public repository is AGPL-3.0. The user has identified themselves as
the repository owner and authorized its original product behavior as a
PulseCoach reference. PulseCoach will use that authorization to extract native
Kotlin behavior contracts, not to carry over the React/Capacitor architecture.
Third-party contributions and assets remain subject to their own ownership and
license terms.

Two upstream inputs are separable:

1. MuscleMap by Melih Colpan is MIT-licensed. Geometry may be sourced directly
   from that repository with its copyright and permission notice.
2. `hasaneyldrm/exercises-dataset` uses MIT for code, schema, exercise metadata,
   instructions, and translations. Its exercise images and videos are excluded
   from the MIT grant and require a separate Gym visual license.

Do not copy either input from openGym. Pin and document the upstream revision.

## Repository Reality

### Stack

- React 19, Vite, Zustand, and React Router.
- Capacitor Android phone wrapper.
- Browser `localStorage` plus a mirrored JSON file.
- Optional Node.js backend using WebAuthn and Web Push.
- Vitest coverage for selected JavaScript helper functions.

### Missing PulseCoach foundations

- no Wear OS module or watch UI;
- no Pixel Watch integration;
- no Health Services or `ExerciseClient`;
- no Health Connect;
- no live sensors;
- no Wearable Data Layer;
- no Android foreground workout service;
- no process-death-safe workout engine;
- no native TTS or Android media routing;
- no biometric safety or stale-sensor policy;
- no mobile hardware or lifecycle verification.

## Adopt as Native Behavior Contracts

These behaviors are now incorporated into the PulseCoach specification as
native Kotlin contracts and tests.

| Capability | openGym evidence | PulseCoach destination |
|---|---|---|
| Auditable progression policies | `frontend/src/lib/progression.js`, `nextPrescription`, `applyPrescription`, `POLICIES` | `:core-engine` |
| Honest misses and immutable history | `frontend/src/lib/progression.js:3-17` | progression history contract |
| Unilateral/per-side exercises | `frontend/src/lib/history.js`, `isPerSide`, `sideReps`, `repStep` | `WorkoutBlock.ManualSet` |
| Superset execution units | `frontend/src/lib/history.js`, `cleanupSg`, `supersetUnits`, `unitOf`; `frontend/src/views/Workout.jsx` | workout state machine |
| Previous-session target seeding | `frontend/src/lib/history.js`, `buildSets`, `prevAt` | `SessionInitializer` |
| RIR/RPE normalization | `frontend/src/lib/effort.js`, `rirOf`, `toScale`, `displayScale` | strength-set domain model |
| Separate load and estimated-1RM PRs | `frontend/src/sheets.jsx`, `doFinishWorkout` | session summary |
| Deleted-exercise tombstones | `frontend/src/lib/exercises.js`, `exOr` | catalog/history rendering |
| Incomplete-session finish guard | `frontend/src/sheets.jsx`, `finishWorkout` | watch and phone end flow |
| Locale-resilient numeric entry | `frontend/src/components/ui.jsx`, `NumberField` | Compose input controls |

## Backlog Concepts

These ideas are useful but do not belong in the first private-alpha release:

| Capability | openGym evidence | Required adaptation |
|---|---|---|
| Muscle-load balance | `frontend/src/lib/muscles.js`, `loadOf`, `levelsOf`, `rankOf` | define reviewed muscle weights and avoid false precision |
| 52-week consistency heatmap | `frontend/src/components/Heatmap.jsx`, `Heatmap` | native Compose implementation and accessible non-color summary |
| Metric line charts | `frontend/src/components/LineChart.jsx` | native Compose charts with screen-reader summaries |
| Weekly streaks | `frontend/src/lib/history.js`, `streakWeeks` | define locale/time-zone boundary behavior |
| CSV imports | `frontend/src/lib/import-csv.js`, `parseCSV`, `detectSource` | independent RFC 4180 parser, preview, conflict rules, deletion |
| Apple Health XML import | `frontend/src/lib/import-csv.js`, `parseBodyweightXml` | structured streaming XML parser; do not copy the regex scanner |
| Portable plan bundles | `frontend/src/lib/plan-share.js`, `buildPlanBundle`, `parsePlan`, `mergePlan` | versioned schema, validation, size limits, ID remapping |
| Printable routines | `frontend/src/lib/plan-share.js` | Android PDF/export design with privacy review |
| Deterministic demo history | `frontend/src/lib/demoSeed.js`, `rng` | Kotlin fixture factory; no production packaging |

## Explicit Rejections

Do not adapt:

- Capacitor or WebView as the application architecture;
- JavaScript `setInterval` as workout authority;
- server Web Push as timer recovery;
- a single mutable Zustand state tree;
- whole-state JSON persistence;
- browser Wake Lock as lifecycle management;
- WebAudio oscillator cues;
- remote per-tick workout heartbeat;
- exact-alarm permission for ordinary rest timers;
- the openGym Node backend or account model;
- exercise images or animations without an independent commercial license.

## Source Pointers

- openGym license:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/LICENSE
- openGym notices:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/NOTICE.md
- Progression:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/frontend/src/lib/progression.js
- History and unilateral/superset behavior:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/frontend/src/lib/history.js
- RIR/RPE:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/frontend/src/lib/effort.js
- Estimated 1RM:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/frontend/src/lib/onerm.js
- Import behavior:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/frontend/src/lib/import-csv.js
- Plan sharing:
  https://github.com/viruhemanth/openGym/blob/c42ba6b98e3776af5981f20c05ba392238799670/frontend/src/lib/plan-share.js
- MuscleMap upstream:
  https://github.com/melihcolpan/MuscleMap
- Exercise dataset upstream:
  https://github.com/hasaneyldrm/exercises-dataset

## Result

The PulseCoach specification now adopts openGym's strongest domain behavior
while preserving third-party licensing boundaries and the native Android/Wear
OS architecture. There is no implementation repository to receive Kotlin code
yet.
