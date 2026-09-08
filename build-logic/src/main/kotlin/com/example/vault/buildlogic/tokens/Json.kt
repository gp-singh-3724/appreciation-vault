package com.example.vault.buildlogic.tokens

/**
 * A JSON reader small enough to own.
 *
 * The Android build must never require npm (DESIGN.md §12), and adding Gson or
 * kotlinx-serialization here would put a second dependency graph on the plugin classpath for
 * the sake of ~150 lines. Insertion order is preserved because the emitted files are
 * committed: a reader that reordered keys would produce a diff on every unrelated build.
 */
internal sealed interface Json {
    data class Obj(val entries: LinkedHashMap<String, Json>) : Json
    data class Arr(val items: List<Json>) : Json
    data class Str(val value: String) : Json
    data class Num(val value: Double) : Json
    data class Bool(val value: Boolean) : Json
    data object Nul : Json
}

internal class JsonSyntaxException(message: String) : RuntimeException(message)

internal object JsonReader {

    fun read(source: String, origin: String): Json {
        val p = Parser(source, origin)
        p.skipSpace()
        val v = p.value()
        p.skipSpace()
        if (!p.atEnd()) p.fail("trailing content after the top-level value")
        return v
    }

    private class Parser(private val s: String, private val origin: String) {
        private var i = 0

        fun atEnd(): Boolean = i >= s.length

        fun fail(what: String): Nothing {
            var line = 1
            var col = 1
            for (k in 0 until minOf(i, s.length)) {
                if (s[k] == '\n') { line++; col = 1 } else col++
            }
            throw JsonSyntaxException("$origin:$line:$col: $what")
        }

        fun skipSpace() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\t' || s[i] == '\n' || s[i] == '\r')) i++
        }

        fun value(): Json {
            if (atEnd()) fail("unexpected end of input")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> Json.Str(string())
                't' -> literal("true", Json.Bool(true))
                'f' -> literal("false", Json.Bool(false))
                'n' -> literal("null", Json.Nul)
                else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected character '$c'")
            }
        }

        private fun literal(word: String, v: Json): Json {
            if (!s.startsWith(word, i)) fail("expected $word")
            i += word.length
            return v
        }

        private fun obj(): Json.Obj {
            i++ // {
            val out = LinkedHashMap<String, Json>()
            skipSpace()
            if (i < s.length && s[i] == '}') { i++; return Json.Obj(out) }
            while (true) {
                skipSpace()
                if (i >= s.length || s[i] != '"') fail("expected a key")
                val k = string()
                if (out.containsKey(k)) fail("duplicate key \"$k\"")
                skipSpace()
                if (i >= s.length || s[i] != ':') fail("expected ':' after key \"$k\"")
                i++
                skipSpace()
                out[k] = value()
                skipSpace()
                if (i >= s.length) fail("unterminated object")
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return Json.Obj(out) }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun arr(): Json.Arr {
            i++ // [
            val out = ArrayList<Json>()
            skipSpace()
            if (i < s.length && s[i] == ']') { i++; return Json.Arr(out) }
            while (true) {
                skipSpace()
                out += value()
                skipSpace()
                if (i >= s.length) fail("unterminated array")
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return Json.Arr(out) }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                when (val c = s[i]) {
                    '"' -> { i++; return sb.toString() }
                    '\\' -> {
                        i++
                        if (i >= s.length) fail("unterminated escape")
                        when (val e = s[i]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 >= s.length) fail("truncated unicode escape")
                                val hex = s.substring(i + 1, i + 5)
                                val code = hex.toIntOrNull(16) ?: fail("bad unicode escape '$hex'")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> fail("unknown escape '\\$e'")
                        }
                        i++
                    }
                    else -> { sb.append(c); i++ }
                }
            }
        }

        private fun number(): Json.Num {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && s[i] in '0'..'9') i++
            if (i < s.length && s[i] == '.') {
                i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            val text = s.substring(start, i)
            return Json.Num(text.toDoubleOrNull() ?: fail("bad number '$text'"))
        }
    }
}

// ---- typed accessors. Every one names the file and key it failed on, because a token file
// with a typo in it should say so, not produce a null somewhere three layers down. ----

internal class TokenFileException(message: String) : RuntimeException(message)

internal fun Json.obj(where: String): Json.Obj =
    this as? Json.Obj ?: throw TokenFileException("$where: expected an object")

internal fun Json.arr(where: String): Json.Arr =
    this as? Json.Arr ?: throw TokenFileException("$where: expected an array")

internal fun Json.Obj.child(key: String, where: String): Json =
    entries[key] ?: throw TokenFileException("$where: missing \"$key\"")

internal fun Json.Obj.objAt(key: String, where: String): Json.Obj =
    child(key, where).obj("$where.$key")

internal fun Json.Obj.arrAt(key: String, where: String): Json.Arr =
    child(key, where).arr("$where.$key")

internal fun Json.Obj.str(key: String, where: String): String =
    (child(key, where) as? Json.Str)?.value
        ?: throw TokenFileException("$where.$key: expected a string")

internal fun Json.Obj.num(key: String, where: String): Double =
    (child(key, where) as? Json.Num)?.value
        ?: throw TokenFileException("$where.$key: expected a number")

internal fun Json.Obj.bool(key: String, where: String): Boolean =
    (child(key, where) as? Json.Bool)?.value
        ?: throw TokenFileException("$where.$key: expected true or false")

internal fun Json.Obj.strList(key: String, where: String): List<String> =
    arrAt(key, where).items.map {
        (it as? Json.Str)?.value ?: throw TokenFileException("$where.$key: expected strings")
    }

internal fun Json.Obj.intList(key: String, where: String): List<Int> =
    arrAt(key, where).items.map {
        (it as? Json.Num)?.value?.toInt() ?: throw TokenFileException("$where.$key: expected numbers")
    }

/** Keys beginning with `$` are prose for whoever edits the file next; they are never emitted. */
internal fun Json.Obj.realKeys(): List<String> = entries.keys.filterNot { it.startsWith("$") }
