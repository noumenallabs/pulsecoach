// :core-database-phone - Room entities, DAOs, and migrations for phone-owned
// data. Spec 5.2. Room's generated implementation runs on the Android runtime,
// so persistence behaviour is verified with Robolectric against a real
// in-memory SQLite database rather than a hand-rolled fake.
//
// AGP 9 supplies built-in Kotlin support; see the note in :app-phone.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.pulsecoach.database"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
    }

    sourceSets {
        // MigrationTestHelper reads the exported schema from the test assets.
        getByName("test").assets.srcDir("$projectDir/schemas")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core-model"))
    implementation(project(":core-protocol"))

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Spec 18.2: migrations are verified against the exported schema, so the schema
// is written to disk as part of the build rather than kept in memory.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
