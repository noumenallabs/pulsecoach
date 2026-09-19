package com.example.pulsecoach.phone

import org.junit.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * Spec 12.1 and spec 22: the phone must let Android route media.
 *
 * A2DP state queries are deprecated, are unreliable (they report route state,
 * not whether audio would actually be audible), and have historically been used
 * to gate speech on a Bluetooth connection. Asserting their absence is an
 * architecture guard rather than a behavioural test: no unit test can prove a
 * negative about code that does not exist yet.
 */
class DeprecatedBluetoothApiTest {
    /** S 12.1: "do not use deprecated A2DP state APIs to force Bluetooth". */
    @Test
    fun `no source consults a deprecated Bluetooth route state`() {
        val banned =
            listOf(
                "isBluetoothA2dpOn",
                "isBluetoothScoOn",
                "startBluetoothSco",
                "stopBluetoothSco",
                "setBluetoothScoOn",
            )

        val offenders =
            mainSourceFiles().flatMap { file ->
                val text = file.readText()
                banned.filter { it in text }.map { "$it in ${file.name}" }
            }

        assertTrue(
            offenders.isEmpty(),
            "Deprecated Bluetooth route APIs are consulted: $offenders",
        )
    }

    private fun mainSourceFiles(): List<File> {
        val module = File(repoRoot(), "app-phone/src/main")
        assertTrue(module.isDirectory, "Could not find the phone main sources at ${module.absolutePath}")
        return module.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    /**
     * Walks up from the working directory to the repository root. Gradle runs
     * unit tests with the module directory as the working directory, but pinning
     * that assumption would break the moment the task is invoked differently.
     */
    private fun repoRoot(): File {
        var candidate: File? = File("").absoluteFile
        while (candidate != null) {
            if (File(candidate, "settings.gradle.kts").isFile) return candidate
            candidate = candidate.parentFile
        }
        error("Could not locate the repository root from ${File("").absolutePath}")
    }
}
