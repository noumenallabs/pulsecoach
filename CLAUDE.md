# PulseCoach

A local-first training coach for Android phones and Wear OS watches. Kotlin and Compose, in six modules.

- `core-model` and `core-engine`: pure Kotlin with no Android code. `core-protocol`: phone and watch messages. `core-database-phone`: Room. `app-phone` and `app-wear`: the apps.
- The watch controls an active workout. The phone owns plans, profile and history.
- Plans come from fixed rules. Do not add generative AI or remote services.
- Store SI units, and convert only for display.

## Read first

- `personal-ai-training-coach-implementation-spec.md`: product decisions (section 2) and guardrails (section 22)
- `UX-ENGAGEMENT-PLAN.md`: phone interface plan
- `QUALITY-AUDIT.md`: the quality bar, and the checks that enforce it
- `docs/SECURITY.md`: what to protect, and what needs approval

Before calling work finished, use the `verify` skill in `.claude/skills/verify/`.
