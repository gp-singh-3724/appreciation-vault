package com.example.vault.buildlogic.tokens

import java.io.File

// The in-memory shape of shared/design/*.json. Everything downstream — both emitters and all
// three gates — reads this and nothing else, so a token file can only be misread in one place.

internal data class Swatch(val role: String, val hex: String) {
    /** 0xAARRGGBB. Parsed, never computed: `#RRGGBB` gets a literal 0xFF, nothing else. */
    val argb: Long = run {
        val body = hex.removePrefix("#")
        require(hex.startsWith("#") && (body.length == 6 || body.length == 8)) {
            "$role: expected #RRGGBB or #AARRGGBB, got \"$hex\""
        }
        val n = body.toLongOrNull(16)
            ?: throw TokenFileException("$role: \"$hex\" is not hexadecimal")
        if (body.length == 6) 0xFF000000L or n else n
    }

    val r: Int get() = ((argb shr 16) and 0xFF).toInt()
    val g: Int get() = ((argb shr 8) and 0xFF).toInt()
    val b: Int get() = (argb and 0xFF).toInt()
}

internal data class Palette(val mode: String, val swatches: LinkedHashMap<String, Swatch>)

internal data class ColourTokens(
    val dark: Palette,
    val light: Palette,
    val textRoles: Set<String>,
) {
    val modes: List<Palette> get() = listOf(dark, light)
}

internal data class ContrastPair(val fg: String, val bg: String, val use: String)

internal data class ContrastTokens(val minimumRatio: Double, val pairs: List<ContrastPair>)

internal data class FontStack(
    val key: String,
    val name: String,
    val stack: List<String>,
    val weights: List<Int>,
    val scripts: List<String>,
)

internal data class TextRole(
    val key: String,
    val family: String,
    val sizeSp: Double,
    /** Unitless. See TypeGate — a unit here is a build failure, not a rounding problem. */
    val lineHeight: Double,
    val weight: Int,
    val trackingEm: Double,
)

internal data class TypeTokens(
    val families: List<FontStack>,
    val roles: List<TextRole>,
    val measureCh: List<Pair<String, Int>>,
)

internal data class ScaleGroup(val key: String, val values: List<Pair<String, Double>>)

internal data class SpacingTokens(val groups: List<ScaleGroup>)

internal data class RadiusTokens(val values: List<Pair<String, Double>>)

internal data class ShadowLayer(
    val kind: String,
    val x: Double,
    val y: Double,
    val blur: Double,
    val spread: Double,
    val swatch: Swatch,
)

internal data class ElevationLevel(val key: String, val layers: List<ShadowLayer>)

internal data class ElevationTokens(val levels: List<ElevationLevel>)

internal data class SpringToken(
    val key: String,
    val mass: Double,
    val stiffness: Double,
    val dampingRatio: Double,
    val ceremony: Boolean,
)

internal data class ReducedMotion(
    val substitute: String,
    val crossFadeMs: Int,
    val holdMs: Int,
    val keepHeldPause: Boolean,
)

internal data class MotionTokens(val springs: List<SpringToken>, val reduced: ReducedMotion)

internal data class CeremonyIntensity(
    val key: String,
    val heldPauseMs: Int,
    val perCardPauseMs: Int,
    val entrySpring: String,
    val settleSpring: String,
    val haptic: String,
    val soundOptIn: Boolean,
    val stackVisible: Boolean,
)

internal data class CeremonyTokens(
    val default: String,
    val intensities: List<CeremonyIntensity>,
    val occasions: List<Pair<String, String>>,
)

internal data class DesignTokens(
    val colour: ColourTokens,
    val contrast: ContrastTokens,
    val type: TypeTokens,
    val spacing: SpacingTokens,
    val radius: RadiusTokens,
    val elevation: ElevationTokens,
    val motion: MotionTokens,
    val ceremony: CeremonyTokens,
)

internal object TokenLoader {

    val FILES: List<String> = listOf(
        "colour.json", "contrast-pairs.json", "type.json", "spacing.json",
        "radius.json", "elevation.json", "motion.json", "ceremony.json",
    )

    fun load(dir: File): DesignTokens {
        val missing = FILES.filterNot { File(dir, it).isFile }
        if (missing.isNotEmpty()) {
            throw TokenFileException(
                "shared/design is incomplete — missing ${missing.joinToString(", ")}"
            )
        }
        fun read(name: String): Json.Obj =
            JsonReader.read(File(dir, name).readText(), "shared/design/$name").obj(name)

        return DesignTokens(
            colour = colour(read("colour.json")),
            contrast = contrast(read("contrast-pairs.json")),
            type = type(read("type.json")),
            spacing = spacing(read("spacing.json")),
            radius = radius(read("radius.json")),
            elevation = elevation(read("elevation.json")),
            motion = motion(read("motion.json")),
            ceremony = ceremony(read("ceremony.json")),
        )
    }

    private fun palette(root: Json.Obj, mode: String): Palette {
        val o = root.objAt(mode, "colour.json")
        val out = LinkedHashMap<String, Swatch>()
        for (k in o.realKeys()) {
            out[k] = Swatch("colour.json.$mode.$k", o.str(k, "colour.json.$mode"))
        }
        return Palette(mode, out)
    }

    private fun colour(root: Json.Obj): ColourTokens {
        val roles = root.entries["\$roles"]?.obj("colour.json.\$roles")
        val text = buildSet {
            roles?.realKeys()?.forEach { r ->
                if (roles.objAt(r, "colour.json.\$roles").bool("text", "colour.json.\$roles.$r")) add(r)
            }
        }
        return ColourTokens(
            dark = palette(root, "dark"),
            light = palette(root, "light"),
            textRoles = text,
        )
    }

    private fun contrast(root: Json.Obj): ContrastTokens = ContrastTokens(
        minimumRatio = root.num("minimumRatio", "contrast-pairs.json"),
        pairs = root.arrAt("pairs", "contrast-pairs.json").items.mapIndexed { i, it ->
            val o = it.obj("contrast-pairs.json.pairs[$i]")
            ContrastPair(
                fg = o.str("fg", "contrast-pairs.json.pairs[$i]"),
                bg = o.str("bg", "contrast-pairs.json.pairs[$i]"),
                use = (o.entries["\$use"] as? Json.Str)?.value.orEmpty(),
            )
        },
    )

    private fun type(root: Json.Obj): TypeTokens {
        val fams = root.objAt("families", "type.json")
        val roles = root.objAt("roles", "type.json")
        val measure = root.objAt("measureCh", "type.json")
        return TypeTokens(
            families = fams.realKeys().map { k ->
                val o = fams.objAt(k, "type.json.families")
                FontStack(
                    key = k,
                    name = o.str("name", "type.json.families.$k"),
                    stack = o.strList("stack", "type.json.families.$k"),
                    weights = o.intList("weights", "type.json.families.$k"),
                    scripts = o.strList("scripts", "type.json.families.$k"),
                )
            },
            roles = roles.realKeys().map { k ->
                val o = roles.objAt(k, "type.json.roles")
                TextRole(
                    key = k,
                    family = o.str("family", "type.json.roles.$k"),
                    sizeSp = o.num("sizeSp", "type.json.roles.$k"),
                    lineHeight = lineHeightOf(o, "type.json.roles.$k"),
                    weight = o.num("weight", "type.json.roles.$k").toInt(),
                    trackingEm = o.num("trackingEm", "type.json.roles.$k"),
                )
            },
            measureCh = measure.realKeys().map { it to measure.num(it, "type.json.measureCh").toInt() },
        )
    }

    /**
     * Gate on the way in: `lineHeight` must be a bare number.
     *
     * A string here would mean somebody wrote `"1.56em"` or, far worse, `"24dp"` — and a fixed
     * line box clips Devanagari and Gurmukhi, whose line boxes are taller than Latin's
     * (DESIGN.md §4.1, §12). The reader refuses the value rather than emitting it.
     */
    private fun lineHeightOf(o: Json.Obj, where: String): Double {
        val raw = o.child("lineHeight", where)
        if (raw !is Json.Num) {
            throw TokenFileException(
                "$where.lineHeight must be a unitless multiplier, e.g. 1.56 — got ${describe(raw)}. " +
                    "A fixed dp/px line height clips Devanagari and Gurmukhi (DESIGN.md §4.1)."
            )
        }
        if (raw.value < 1.0 || raw.value > 3.0) {
            throw TokenFileException(
                "$where.lineHeight = ${raw.value} is not a plausible multiplier. " +
                    "Values outside 1.0..3.0 are almost always a dp/px value that lost its unit."
            )
        }
        return raw.value
    }

    private fun describe(v: Json): String = when (v) {
        is Json.Str -> "the string \"${v.value}\""
        is Json.Arr -> "an array"
        is Json.Obj -> "an object"
        is Json.Bool -> "a boolean"
        is Json.Num -> "a number"
        Json.Nul -> "null"
    }

    private fun spacing(root: Json.Obj): SpacingTokens = SpacingTokens(
        groups = root.realKeys().map { g ->
            val o = root.objAt(g, "spacing.json")
            ScaleGroup(g, o.realKeys().map { it to o.num(it, "spacing.json.$g") })
        }
    )

    private fun radius(root: Json.Obj): RadiusTokens =
        RadiusTokens(root.realKeys().map { it to root.num(it, "radius.json") })

    private fun elevation(root: Json.Obj): ElevationTokens {
        val levels = root.objAt("levels", "elevation.json")
        return ElevationTokens(
            levels = levels.realKeys().map { k ->
                val lv = levels.objAt(k, "elevation.json.levels")
                ElevationLevel(
                    key = k,
                    layers = lv.arrAt("layers", "elevation.json.levels.$k").items.mapIndexed { i, it ->
                        val w = "elevation.json.levels.$k.layers[$i]"
                        val o = it.obj(w)
                        ShadowLayer(
                            kind = o.str("kind", w),
                            x = o.num("x", w),
                            y = o.num("y", w),
                            blur = o.num("blur", w),
                            spread = o.num("spread", w),
                            swatch = Swatch(w, o.str("argb", w)),
                        )
                    },
                )
            }
        )
    }

    private fun motion(root: Json.Obj): MotionTokens {
        val springs = root.objAt("springs", "motion.json")
        val red = root.objAt("reduced", "motion.json")
        return MotionTokens(
            springs = springs.realKeys().map { k ->
                val o = springs.objAt(k, "motion.json.springs")
                SpringToken(
                    key = k,
                    mass = o.num("mass", "motion.json.springs.$k"),
                    stiffness = o.num("stiffness", "motion.json.springs.$k"),
                    dampingRatio = o.num("dampingRatio", "motion.json.springs.$k"),
                    ceremony = o.bool("ceremony", "motion.json.springs.$k"),
                )
            },
            reduced = ReducedMotion(
                substitute = red.str("substitute", "motion.json.reduced"),
                crossFadeMs = red.num("crossFadeMs", "motion.json.reduced").toInt(),
                holdMs = red.num("holdMs", "motion.json.reduced").toInt(),
                keepHeldPause = red.bool("keepHeldPause", "motion.json.reduced"),
            ),
        )
    }

    private fun ceremony(root: Json.Obj): CeremonyTokens {
        val ints = root.objAt("intensities", "ceremony.json")
        val occ = root.objAt("occasions", "ceremony.json")
        return CeremonyTokens(
            default = root.str("default", "ceremony.json"),
            intensities = ints.realKeys().map { k ->
                val o = ints.objAt(k, "ceremony.json.intensities")
                val w = "ceremony.json.intensities.$k"
                CeremonyIntensity(
                    key = k,
                    heldPauseMs = o.num("heldPauseMs", w).toInt(),
                    perCardPauseMs = o.num("perCardPauseMs", w).toInt(),
                    entrySpring = o.str("entrySpring", w),
                    settleSpring = o.str("settleSpring", w),
                    haptic = o.str("haptic", w),
                    soundOptIn = o.bool("soundOptIn", w),
                    stackVisible = o.bool("stackVisible", w),
                )
            },
            occasions = occ.realKeys().map { it to occ.str(it, "ceremony.json.occasions") },
        )
    }
}
