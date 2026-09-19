// Root build for PulseCoach.
//
// There is no `allprojects { }` block here: module configuration lives in each
// module so that reading one module's build file tells you everything about it.
// The exception is the quality gate below, which is cross-cutting by definition
// — a rule that applies to five modules and not the sixth is not a rule.

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.roborazzi) apply false
}

/**
 * Style is not a review topic.
 *
 * `ktlintCheck` is wired into `check`, so `./gradlew check` fails on a style
 * violation exactly as it fails on a failing test. That is the whole point: a
 * warning nobody must act on is a warning nobody acts on, and a codebase where
 * every file independently chose a plausible style is the clearest signal that
 * no shared standard exists.
 *
 * Applied here rather than in each module because it must hold for all six. The
 * ruleset itself is declared once, in `.editorconfig`.
 */
// Read at root scope: the version-catalog accessor is not in scope inside
// `subprojects { }`.
val ktlintEngineVersion = libs.versions.ktlint.get()

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")

    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension>("ktlint") {
        version.set(ktlintEngineVersion)

        // The plugin cannot infer `src/main/kotlin` under an AGP module the way
        // it can under a pure Kotlin one, so it has to be told.
        android.set(true)

        // Generated code is not ours to format: KSP and the Room compiler emit
        // into `build/`, and a violation there is not actionable.
        filter {
            exclude { it.file.path.replace('\\', '/').contains("/build/") }
        }

        ignoreFailures.set(false)
    }

    /**
     * Warnings are errors, enforced by the build rather than by a habit.
     *
     * This exists because the zero-warning gate was previously a command someone
     * had to remember to run with the build cache disabled, and it silently
     * stopped being true. Four `data class` declarations with non-public primary
     * constructors were warning for long enough to be written into the plan as a
     * known future break, and a routine `compileKotlin` reported nothing, because
     * a compile task restored from the build cache replays no compiler output.
     * A gate that reports "clean" because it did not run is worse than no gate:
     * it is a claim of correctness nobody can check.
     *
     * Failing the build makes the claim unfalsifiable in the useful direction —
     * a warning cannot be merged, cached, or forgotten. Kotlin's own deprecation
     * warnings are included, which is what turned the deprecated
     * `PersistentList.addAll` in `ProgressScreen` into an error rather than a
     * line of build output nobody reads.
     */
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        compilerOptions {
            allWarningsAsErrors.set(true)
        }
    }
}
