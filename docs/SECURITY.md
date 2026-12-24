# Security principles

Points marked (assumed) were inferred from the code and need the owner to confirm them.

Based on sections 13 and 15 of `personal-ai-training-coach-implementation-spec.md`.

**Protect:** heart rate, workout history and profile details.

**Boundaries**

- Everything stays on the user's phone and watch. There is no account, server, analytics or cloud sync.
- Health Connect access is limited to what a working feature needs.
- The phone accepts messages only from a connected watch that runs this app.
- Logs never contain health values, profile fields or spoken text.

**Realistic threats:** health data in logs or backups, permission creep, and a mismatched or malformed message ending a workout.

**Safety:** a workout can always be paused, skipped or ended by hand. Heart-rate advice never removes that control and is not medical advice.

**Out of scope:** a person with the unlocked phone or watch. (assumed)

**Needs the owner's approval:** new permissions, any network use, health data export, changes to heart-rate limits, and releases.
