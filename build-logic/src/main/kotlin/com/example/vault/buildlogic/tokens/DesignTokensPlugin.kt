package com.example.vault.buildlogic.tokens

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.kotlin.dsl.register
import java.io.File

/**
 * `com.example.vault.design-tokens`.
 *
 * Applied to the shared module, which owns the generated Kotlin. Both tasks are reachable
 * unqualified from the root (`./gradlew generateTokens`) because Gradle matches task names
 * across the whole hierarchy.
 *
 * There is no Node anywhere in this path, deliberately: the Android build must never require
 * npm, and `web/src/lib/styles/tokens.generated.css` is committed so the web app can be dev-run
 * on a clone with no JDK. Neither side can regenerate the other's output out from under it.
 */
class DesignTokensPlugin : Plugin<Project> {

    override fun apply(project: Project): Unit = with(project) {
        val root = rootDir

        val authoredDir = File(root, "shared/design")
        val kotlinOut = File(
            root,
            "shared/src/commonMain/kotlin/" +
                KotlinEmitter.PACKAGE.replace('.', '/') + "/Tokens.kt",
        )
        val cssOut = File(root, "web/src/lib/styles/tokens.generated.css")

        // Gate 2 is a check on the generator itself, so it needs the generator's own sources.
        // Absent (a consumer outside this repo), the gate reports nothing rather than lying.
        val generatorDir = File(root, "build-logic/src/main/kotlin").takeIf { it.isDirectory }

        val stampFile = layout.buildDirectory.file("design-tokens/checked.txt")

        val generate = tasks.register<GenerateTokensTask>("generateTokens") {
            group = "design"
            description = "Generates Tokens.kt and tokens.generated.css from shared/design/*.json."
            tokensDir.set(authoredDir)
            generatorDir?.let { generatorSources.set(it) }
            kotlinOutput.set(kotlinOut)
            cssOutput.set(cssOut)
        }

        val verify = tasks.register<CheckTokensTask>("checkTokens") {
            group = "verification"
            description =
                "Fails the build on light/dark key parity, colour maths in the generator, " +
                    "WCAG AA below 4.5:1, or a stale committed output."
            tokensDir.set(authoredDir)
            generatorDir?.let { generatorSources.set(it) }
            kotlinOutput.set(kotlinOut)
            cssOutput.set(cssOut)
            stamp.set(stampFile)
            // Ordering only, never a dependency: if it depended on generateTokens the staleness
            // half of the check would be tautological.
            mustRunAfter(generate)
        }

        // The generated Kotlin sits inside commonMain, so it compiles without a source-set edit.
        // What it needs is ordering: written before anything reads it. Matching on the task TYPE
        // as well as its name matters — the KMP Android compilation is called `compileAndroidMain`,
        // with no "Kotlin" in the name, and missing it makes Gradle reject the build for an
        // undeclared implicit dependency rather than just running things in the wrong order.
        tasks.matching { t: Task ->
            t.name.startsWith("compile") &&
                (t.name.contains("Kotlin") || t.javaClass.name.contains("Kotlin"))
        }.configureEach { dependsOn(generate) }

        // `check` is what `build` runs, which is what makes these three gates fail the build
        // rather than print a warning nobody reads.
        tasks.matching { t: Task -> t.name == "check" }
            .configureEach { dependsOn(verify) }
    }
}
