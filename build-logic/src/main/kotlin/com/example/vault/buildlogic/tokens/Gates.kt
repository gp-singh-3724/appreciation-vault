package com.example.vault.buildlogic.tokens

import java.io.File
import java.util.Locale

/**
 * The three gates from DESIGN.md §12. A design system that degrades quietly is worse than none,
 * so each of these fails the build rather than printing a warning nobody reads.
 */
internal object Gates {

    fun runAll(tokens: DesignTokens, generatorSources: File?): List<String> =
        parity(tokens.colour) +
            noColourMaths(generatorSources) +
            contrast(tokens.colour, tokens.contrast) +
            references(tokens)

    // ---- gate 1: light/dark key parity ------------------------------------------------------
    //
    // There is no inheritance and no fallback mode. If a role exists in one mode and not the
    // other, some surface renders the wrong colour in the mode this product cares about most.

    fun parity(c: ColourTokens): List<String> {
        val dark = c.dark.swatches.keys
        val light = c.light.swatches.keys
        val out = mutableListOf<String>()

        (dark - light).sorted().forEach {
            out += "colour.json: \"$it\" is in dark{} but not light{}. " +
                "light and dark are siblings with identical key sets — there is no fallback mode."
        }
        (light - dark).sorted().forEach {
            out += "colour.json: \"$it\" is in light{} but not dark{}. " +
                "Dark is the primary mode here (DESIGN.md §5.1); a role missing from it is a hole at 3am."
        }
        c.textRoles.filterNot { it in dark }.sorted().forEach {
            out += "colour.json: \$roles declares \"$it\" but no mode defines it."
        }
        return out
    }

    // ---- gate 2: no colour maths, anywhere in the generator ---------------------------------
    //
    // DESIGN.md §5.1: dark mode is authored, not inverted. The absence of these operations IS
    // the enforcement mechanism, so the absence is verified rather than assumed. The forbidden
    // list lives in a resource file, not in this source, so that it cannot match itself.

    private const val FORBIDDEN_LIST = "/forbidden-colour-ops.txt"

    fun forbiddenOperations(): List<String> {
        val text = Gates::class.java.getResourceAsStream(FORBIDDEN_LIST)
            ?.bufferedReader()?.readText()
            ?: error("$FORBIDDEN_LIST is missing from the plugin jar — gate 2 cannot run")
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
    }

    fun noColourMaths(sourceRoot: File?): List<String> {
        if (sourceRoot == null || !sourceRoot.isDirectory) return emptyList()
        val banned = forbiddenOperations()
        val out = mutableListOf<String>()
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.invariantSeparatorsPath }
            .forEach { f ->
                f.readLines().forEachIndexed { i, line ->
                    val lower = line.lowercase(Locale.ROOT)
                    for (word in banned) {
                        if (containsIdentifier(lower, word.lowercase(Locale.ROOT))) {
                            out += "${f.name}:${i + 1}: the generator names \"$word\". " +
                                "No colour maths in the generator, at all (DESIGN.md §12 gate 2) — " +
                                "its absence is what keeps dark authored rather than computed. " +
                                "If this is an innocent coincidence, rename the symbol; the list is " +
                                "build-logic/src/main/resources/forbidden-colour-ops.txt."
                        }
                    }
                }
            }
        return out
    }

    private fun containsIdentifier(haystack: String, needle: String): Boolean {
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return false
            val before = if (at == 0) ' ' else haystack[at - 1]
            val afterIndex = at + needle.length
            val after = if (afterIndex >= haystack.length) ' ' else haystack[afterIndex]
            if (!before.isLetterOrDigit() && before != '_' && !after.isLetterOrDigit() && after != '_') {
                return true
            }
            from = at + 1
        }
    }

    // ---- gate 3: WCAG AA ---------------------------------------------------------------------

    fun contrast(c: ColourTokens, spec: ContrastTokens): List<String> {
        val out = mutableListOf<String>()
        for (mode in c.modes) {
            for (p in spec.pairs) {
                val fg = mode.swatches[p.fg]
                val bg = mode.swatches[p.bg]
                if (fg == null) {
                    out += "contrast-pairs.json: \"${p.fg}\" is not a role in colour.json.${mode.mode}{}"
                    continue
                }
                if (bg == null) {
                    out += "contrast-pairs.json: \"${p.bg}\" is not a role in colour.json.${mode.mode}{}"
                    continue
                }
                val r = Contrast.ratio(fg, bg)
                if (r < spec.minimumRatio) {
                    out += buildString {
                        append("${mode.mode}: ${p.fg} on ${p.bg} is ")
                        append(String.format(Locale.ROOT, "%.2f", r))
                        append(":1, below WCAG AA ")
                        append(String.format(Locale.ROOT, "%.1f", spec.minimumRatio))
                        append(":1 — ${fg.hex} on ${bg.hex}")
                        if (p.use.isNotEmpty()) append(" (${p.use})")
                        append(". Author a new value in colour.json.${mode.mode}; do not compute one.")
                    }
                }
            }
        }
        if (spec.pairs.isEmpty()) {
            out += "contrast-pairs.json declares no pairs. An empty gate is a gate that passes."
        }
        val unchecked = c.textRoles.filterNot { role -> spec.pairs.any { it.fg == role } }.sorted()
        unchecked.forEach {
            out += "contrast-pairs.json: \"$it\" is declared text in colour.json but appears in no pair. " +
                "Every text role has to be validated in both modes (DESIGN.md §5.2)."
        }
        return out
    }

    // ---- cross-file references ---------------------------------------------------------------

    fun references(t: DesignTokens): List<String> {
        val out = mutableListOf<String>()
        val springNames = t.motion.springs.map { it.key }.toSet()
        val intensityNames = t.ceremony.intensities.map { it.key }.toSet()
        val familyNames = t.type.families.map { it.key }.toSet()

        for (i in t.ceremony.intensities) {
            if (i.entrySpring !in springNames) {
                out += "ceremony.json.intensities.${i.key}.entrySpring = \"${i.entrySpring}\" is not in motion.json"
            }
            if (i.settleSpring !in springNames) {
                out += "ceremony.json.intensities.${i.key}.settleSpring = \"${i.settleSpring}\" is not in motion.json"
            }
        }
        for ((occasion, intensity) in t.ceremony.occasions) {
            if (intensity !in intensityNames) {
                out += "ceremony.json.occasions.$occasion = \"$intensity\" is not a declared intensity"
            }
        }
        if (t.ceremony.default !in intensityNames) {
            out += "ceremony.json.default = \"${t.ceremony.default}\" is not a declared intensity"
        }
        for (r in t.type.roles) {
            if (r.family !in familyNames) {
                out += "type.json.roles.${r.key}.family = \"${r.family}\" is not in type.json.families"
            }
        }
        for (s in t.motion.springs) {
            if (s.dampingRatio < 1.0) {
                out += "motion.json.springs.${s.key}.dampingRatio = ${s.dampingRatio} is under-damped. " +
                    "DESIGN.md §6: slightly over-damped, weighted and calm — nothing bouncy, nothing elastic."
            }
        }
        return out
    }
}
