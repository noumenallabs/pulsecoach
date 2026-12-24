---
name: verify
description: Check a change to PulseCoach with its unit, screenshot and style checks, and state what still needs a watch. Use after changing any module, and before calling work finished.
---

# Verify PulseCoach

Needs JDK 17 (the build asks for exactly that version) and the Android SDK (platform 36). `gradlew` is not marked executable, so call it through `sh`.

```sh
sh gradlew testDebugUnitTest test
sh gradlew ktlintCheck
sh gradlew :app-phone:assembleDebug :app-wear:assembleDebug
```

While working, run one module, for example `sh gradlew :core-engine:test`.

## By change

- Planner or workout rules: keep them deterministic, and cover the new rule in `core-engine`.
- Database: add a migration and its exported schema in `core-database-phone/schemas/`.
- Permissions: the manifest tests fail if the list grows. Do not relax them without approval.
- Phone screens: compare the screenshot tests. Do not re-record them just to pass.

## What this cannot show

Heart-rate sensing, haptics, phone and watch syncing, and speech over Bluetooth need a real phone and watch. Say so when a change affects them.

## Baseline

On `main`, 24 December 2026: 879 of 879 tests and the style check passed. Building the two APKs was not tried.
