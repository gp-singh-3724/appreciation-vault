package com.example.vault.buildlogic.tokens

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.Locale

internal object TokenPipeline {

    fun build(tokensDir: File, generatorSources: File?): Triple<DesignTokens, String, String> {
        val tokens = TokenLoader.load(tokensDir)

        val failures = Gates.runAll(tokens, generatorSources)
        if (failures.isNotEmpty()) throw GradleException(report(failures))

        val springs = tokens.motion.springs.map { Springs.emit(it) }
        return Triple(tokens, KotlinEmitter.emit(tokens, springs), CssEmitter.emit(tokens, springs))
    }

    fun report(failures: List<String>): String = buildString {
        appendLine()
        appendLine("Design tokens rejected — ${failures.size} problem${if (failures.size == 1) "" else "s"}:")
        appendLine()
        failures.forEach { appendLine("  • $it") }
        appendLine()
        appendLine("  These gates exist because a design system that degrades quietly is worse than")
        appendLine("  none (DESIGN.md §12). Fix shared/design/*.json — do not weaken the gate.")
    }

    /** Newline-normalised, so a checkout on another platform does not read as a stale file. */
    fun writeIfChanged(target: File, content: String): Boolean {
        val normalised = content.replace("\r\n", "\n").trimEnd('\n') + "\n"
        val existing = if (target.isFile) target.readText().replace("\r\n", "\n") else null
        if (existing == normalised) return false
        target.parentFile?.mkdirs()
        target.writeText(normalised)
        return true
    }

    fun normalise(content: String): String = content.replace("\r\n", "\n").trimEnd('\n') + "\n"
}

/**
 * Writes the two committed outputs. Runs before every Kotlin compilation in the module that
 * applies the plugin, so the checked-in file and the JSON cannot disagree for long.
 */
@CacheableTask
abstract class GenerateTokensTask : DefaultTask() {

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val tokensDir: DirectoryProperty

    @get:InputDirectory
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val generatorSources: DirectoryProperty

    @get:OutputFile
    abstract val kotlinOutput: RegularFileProperty

    @get:OutputFile
    abstract val cssOutput: RegularFileProperty

    @TaskAction
    fun run() {
        val sources = generatorSources.orNull?.asFile?.takeIf { it.isDirectory }
        val (_, kotlin, css) = TokenPipeline.build(tokensDir.get().asFile, sources)

        val kotlinFile = kotlinOutput.get().asFile
        val cssFile = cssOutput.get().asFile
        val changed = listOfNotNull(
            kotlinFile.takeIf { TokenPipeline.writeIfChanged(it, kotlin) },
            cssFile.takeIf { TokenPipeline.writeIfChanged(it, css) },
        )
        if (changed.isEmpty()) {
            logger.lifecycle("Design tokens are current.")
        } else {
            changed.forEach { logger.lifecycle("Design tokens written: ${it.name}") }
        }
    }
}

/**
 * Runs the three gates, then checks that the committed outputs are what the JSON currently
 * produces. Wired into `check`, so a stale commit fails CI rather than shipping.
 *
 * The two generated files are deliberately NOT declared as task inputs: they are outputs of
 * generateTokens, and declaring them here would either force a dependency on it — which would
 * make the staleness check tautological — or trip Gradle's implicit-dependency validation.
 * Instead the task simply always runs. It reads eight small JSON files; it costs milliseconds.
 */
abstract class CheckTokensTask : DefaultTask() {

    init {
        outputs.upToDateWhen { false }
    }

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val tokensDir: DirectoryProperty

    @get:InputDirectory
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val generatorSources: DirectoryProperty

    @get:Internal
    abstract val kotlinOutput: RegularFileProperty

    @get:Internal
    abstract val cssOutput: RegularFileProperty

    @get:OutputFile
    abstract val stamp: RegularFileProperty

    @TaskAction
    fun run() {
        val sources = generatorSources.orNull?.asFile?.takeIf { it.isDirectory }
        val (tokens, kotlin, css) = TokenPipeline.build(tokensDir.get().asFile, sources)

        val stale = mutableListOf<String>()
        checkCommitted(kotlinOutput.get().asFile, kotlin)?.let { stale += it }
        checkCommitted(cssOutput.get().asFile, css)?.let { stale += it }
        if (stale.isNotEmpty()) throw GradleException(TokenPipeline.report(stale))

        // Loud on success too: these are the numbers DESIGN.md §5.2 says fail silently.
        val worst = tokens.colour.modes.flatMap { mode ->
            tokens.contrast.pairs.mapNotNull { p ->
                val fg = mode.swatches[p.fg] ?: return@mapNotNull null
                val bg = mode.swatches[p.bg] ?: return@mapNotNull null
                "${mode.mode} ${p.fg}-on-${p.bg}" to Contrast.ratio(fg, bg)
            }
        }.minByOrNull { it.second }

        val summary = buildString {
            append("Design tokens pass: ")
            append("${tokens.colour.dark.swatches.size} colour roles, identical in both modes; ")
            append("${tokens.contrast.pairs.size * 2} contrast checks at ")
            append(String.format(Locale.ROOT, "%.1f", tokens.contrast.minimumRatio))
            append(":1; no colour maths in the generator.")
            if (worst != null) {
                append(" Tightest pair: ${worst.first} = ")
                append(String.format(Locale.ROOT, "%.2f", worst.second))
                append(":1.")
            }
        }
        logger.lifecycle(summary)
        stamp.get().asFile.also { it.parentFile?.mkdirs() }.writeText("ok\n")
    }

    private fun checkCommitted(file: File, expected: String): String? {
        if (!file.isFile) {
            return "${file.name} is missing. Run ./gradlew generateTokens and commit it — " +
                "the generated files are committed so a clone can build without regenerating."
        }
        val actual = file.readText().replace("\r\n", "\n")
        return if (actual == TokenPipeline.normalise(expected)) null else
            "${file.name} is out of date with shared/design/*.json. " +
                "Run ./gradlew generateTokens and commit the result."
    }
}
