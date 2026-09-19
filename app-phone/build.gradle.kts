// :app-phone - Compose UI, planner host, Health Connect, TTS, and phone-side
// Data Layer client. Spec 5.2.
//
// AGP 9 supplies built-in Kotlin support, so the standalone
// `org.jetbrains.kotlin.android` plugin must NOT be applied here: AGP registers
// the `kotlin` extension itself and applying both fails with
// "Cannot add extension with name 'kotlin'".
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.example.pulsecoach.phone"
    compileSdk = 36

    defaultConfig {
        // Spec 3.2: development builds use com.example.pulsecoach.
        applicationId = "com.example.pulsecoach"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-alpha"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

// The screenshot baselines, committed.
//
// Phase 1 of the UX plan makes "screenshot baseline committed" a gate, and a
// baseline that lives under `build/` is not committed — it is regenerated from
// whatever the code currently does, which makes it a description rather than a
// check. So the output directory is a source directory.
//
// The strategy matters as much as the directory. Roborazzi's default is
// `relativePathFromCurrentDirectory`, which resolves a capture's `filePath`
// against the test task's working directory; the harness would then write to
// wherever Gradle happened to run from, and the baselines would land in a
// different place under a different invocation. Naming the context-output
// strategy makes `filePath` resolve against `outputDir` above, so a baseline's
// location is a property of the build rather than of the shell that started it.
roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
}

tasks.withType<Test>().configureEach {
    systemProperty(
        "roborazzi.record.filePathStrategy",
        "relativePathFromRoborazziContextOutputDirectory",
    )
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-engine"))
    implementation(project(":core-protocol"))
    implementation(project(":core-database-phone"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.collections.immutable)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.play.services.wearable)
    implementation(libs.health.connect.client)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    // Phase 1's screenshot harness. Test-only: nothing in the app depends on it,
    // and it must not reach the APK.
    //
    // Only the base artifact. The `roborazzi-compose` sibling exists to capture a
    // composable on its own via `captureRoboImage { }`, and this harness does not
    // do that — it drives the real shell through the Compose test rule and
    // captures the semantics root, which is `roborazzi` itself. Adding the
    // sibling back would be a dependency nothing calls.
    testImplementation(libs.roborazzi)
}
