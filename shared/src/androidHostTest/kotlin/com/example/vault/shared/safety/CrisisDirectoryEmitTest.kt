package com.example.vault.shared.safety

import java.io.File
import kotlin.test.Test
import kotlin.test.fail

/**
 * The gate that keeps the web vault's copy of the crisis directory from drifting.
 *
 * `web/src/lib/safety/crisis-directory.generated.ts` is committed — the web app has to be
 * dev-runnable on a clone with no JDK, exactly as `tokens.generated.css` is — so something has to
 * fail when the committed file and the Kotlin disagree. This is that something, and it is the
 * whole reason the directory could be moved into `shared/` without manufacturing a fork:
 *
 *   · Edit the Kotlin, forget the web: this test fails and says how to fix it.
 *   · Hand-edit the generated TypeScript: this test fails and reverts on the next run.
 *   · Add a region, a row, a zone: the generated file follows in the same commit.
 *
 * To regenerate:  AV_CRISIS_EMIT=1 ./gradlew :shared:allTests
 *
 * It lives in the JVM host-test source set because that is the only source set in this module
 * that can read a file. `CrisisTypeScript`'s KDoc explains why the emitter is here at all rather
 * than in a Gradle task beside `generateTokens`, which is where it belongs in the end.
 */
class CrisisDirectoryEmitTest {

    @Test
    fun theWebCopyIsWhatTheKotlinEmits() {
        val root = repoRoot() ?: run {
            // A consumer outside this checkout has no `web/` to compare against. Reporting
            // nothing is the honest answer; lying green about a file that is not there is not.
            println("CrisisDirectoryEmitTest: no repository root above ${File(".").absolutePath}")
            return
        }
        val target = File(root, CrisisTypeScript.TARGET)
        val expected = normalise(CrisisTypeScript.emit())

        if (System.getenv(CrisisTypeScript.WRITE_ENV).isTruthy()) {
            val changed = !target.isFile || normalise(target.readText()) != expected
            if (changed) {
                target.parentFile?.mkdirs()
                target.writeText(expected)
            }
            println(
                if (changed) "CrisisDirectoryEmitTest: wrote ${CrisisTypeScript.TARGET}"
                else "CrisisDirectoryEmitTest: ${CrisisTypeScript.TARGET} was already current",
            )
            return
        }

        if (!target.isFile) {
            fail(
                "${CrisisTypeScript.TARGET} is missing. The web vault reads the crisis directory " +
                    "from it, and it is committed so a clone with no JDK can build. " +
                    "Run ${CrisisTypeScript.WRITE_ENV}=1 ./gradlew :shared:allTests and commit it.",
            )
        }

        val actual = normalise(target.readText())
        if (actual == expected) return

        val expectedLines = expected.lines()
        val actualLines = actual.lines()
        val at = expectedLines.zip(actualLines).indexOfFirst { (e, a) -> e != a }
            .let { if (it >= 0) it else minOf(expectedLines.size, actualLines.size) }
        fail(
            buildString {
                appendLine(
                    "${CrisisTypeScript.TARGET} is out of date with the crisis directory in " +
                        "shared/. These are phone numbers somebody may dial tonight, so the two " +
                        "sides are not allowed to disagree.",
                )
                appendLine()
                appendLine("  first difference at line ${at + 1}:")
                appendLine("    committed: ${actualLines.getOrNull(at) ?: "(end of file)"}")
                appendLine("    emitted:   ${expectedLines.getOrNull(at) ?: "(end of file)"}")
                appendLine()
                appendLine(
                    "  Fix: ${CrisisTypeScript.WRITE_ENV}=1 ./gradlew :shared:allTests, then " +
                        "commit the result. Never hand-edit the generated file.",
                )
            },
        )
    }

    private fun String?.isTruthy(): Boolean =
        this != null && trim().lowercase() !in setOf("", "0", "false", "no")

    /** Newline-normalised and single-trailing-newline, as `TokenPipeline.writeIfChanged` does. */
    private fun normalise(content: String): String =
        content.replace("\r\n", "\n").trimEnd('\n') + "\n"

    /**
     * Walk up from the test's working directory, which Gradle sets to the module. Identified by
     * the settings file *and* `web/`, so a parent directory that merely holds other repositories
     * cannot pass for this one.
     */
    private fun repoRoot(): File? {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile && File(dir, "web").isDirectory) return dir
            dir = dir.parentFile
        }
        return null
    }
}
