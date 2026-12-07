package com.sovereign.storyweaver.ai

/**
 * Minimal JSON reader/writer (pure Kotlin stdlib, no dependency).
 *
 * Why hand-rolled instead of HuntingDog's kotlinx.serialization or the
 * framework `org.json`: this repo has no serialization plugin, and the
 * `models.json` schema (spec §4) is a small fixed shape — one versioned
 * object with a flat list of flat model entries. A ~150-line reader/writer
 * keeps the index module pure-JVM and unit-testable on this VM (no
 * `org.json` jar is available to the local kotlinc check), with the same
 * wire behavior HuntingDog gets from its serializer: unknown fields are
 * ignored on read, malformed JSON fails as a whole (the caller degrades to
 * an empty index), and encoding is deterministic.
 *
 * Limits (documented, not hidden): objects keep insertion order; duplicate
 * keys keep the last value; numbers keep their raw text and are read as
 * Long/Double on demand; nesting beyond 100 levels is rejected; input
 * beyond 16 MiB is rejected (a models.json is kilobytes).
 */
sealed interface JsonValue {
    data class Obj(val entries: LinkedHashMap<String, JsonValue>) : JsonValue
    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val raw: String) : JsonValue {
        fun asLong(): Long? = raw.toLongOrNull()
        fun asDouble(): Double? = raw.toDoubleOrNull()
    }
    data class Bool(val value: Boolean) : JsonValue
    data object Null : JsonValue
}

object ModelsJson {
    const val MAX_INPUT_BYTES = 16L * 1024 * 1024
    private const val MAX_DEPTH = 100

    /** Parses [text] into a [JsonValue]; throws [IllegalArgumentException] on malformed input. */
    fun parse(text: String): JsonValue {
        require(text.length.toLong() <= MAX_INPUT_BYTES) { "JSON input exceeds $MAX_INPUT_BYTES bytes" }
        val parser = Parser(text)
        val value = parser.parseValue(0)
        parser.skipWhitespace()
        require(parser.atEnd()) { "Trailing content after JSON value at offset ${parser.pos}" }
        return value
    }

    /** Encodes [value] as compact JSON. */
    fun encode(value: JsonValue): String {
        val out = StringBuilder()
        write(value, out)
        return out.toString()
    }

    fun objOf(vararg pairs: Pair<String, JsonValue>): JsonValue.Obj =
        JsonValue.Obj(LinkedHashMap<String, JsonValue>().apply { pairs.forEach { (k, v) -> put(k, v) } })

    fun str(value: String): JsonValue.Str = JsonValue.Str(value)
    fun num(value: Long): JsonValue.Num = JsonValue.Num(value.toString())
    fun num(value: Double): JsonValue.Num = JsonValue.Num(value.toString())
    fun arr(items: List<JsonValue>): JsonValue.Arr = JsonValue.Arr(items)

    fun JsonValue.Obj.string(key: String, default: String = ""): String =
        (entries[key] as? JsonValue.Str)?.value ?: default

    fun JsonValue.Obj.long(key: String, default: Long = 0L): Long =
        (entries[key] as? JsonValue.Num)?.asLong() ?: default

    fun JsonValue.Obj.double(key: String, default: Double = 0.0): Double =
        (entries[key] as? JsonValue.Num)?.asDouble() ?: default

    fun JsonValue.Obj.int(key: String, default: Int = 0): Int =
        (entries[key] as? JsonValue.Num)?.asLong()?.toInt() ?: default

    fun JsonValue.Obj.array(key: String): List<JsonValue> =
        (entries[key] as? JsonValue.Arr)?.items ?: emptyList()

    private fun write(value: JsonValue, out: StringBuilder) {
        when (value) {
            is JsonValue.Obj -> {
                out.append('{')
                value.entries.entries.forEachIndexed { index, (key, v) ->
                    if (index > 0) out.append(',')
                    writeString(key, out)
                    out.append(':')
                    write(v, out)
                }
                out.append('}')
            }
            is JsonValue.Arr -> {
                out.append('[')
                value.items.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    write(item, out)
                }
                out.append(']')
            }
            is JsonValue.Str -> writeString(value.value, out)
            is JsonValue.Num -> out.append(value.raw)
            is JsonValue.Bool -> out.append(if (value.value) "true" else "false")
            JsonValue.Null -> out.append("null")
        }
    }

    private fun writeString(value: String, out: StringBuilder) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> {
                    if (ch.code < 0x20) out.append("\\u%04x".format(ch.code)) else out.append(ch)
                }
            }
        }
        out.append('"')
    }

    private class Parser(private val text: String) {
        var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos] in " \t\n\r") pos++
        }

        fun parseValue(depth: Int): JsonValue {
            require(depth <= MAX_DEPTH) { "JSON nesting exceeds $MAX_DEPTH" }
            skipWhitespace()
            require(pos < text.length) { "Unexpected end of JSON input" }
            return when (val ch = text[pos]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> JsonValue.Str(parseString())
                't' -> { expect("true"); JsonValue.Bool(true) }
                'f' -> { expect("false"); JsonValue.Bool(false) }
                'n' -> { expect("null"); JsonValue.Null }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at offset $pos")
            }
        }

        private fun parseObject(depth: Int): JsonValue.Obj {
            pos++ // {
            val entries = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return JsonValue.Obj(entries)
            }
            while (true) {
                skipWhitespace()
                require(pos < text.length && text[pos] == '"') { "Expected object key at offset $pos" }
                val key = parseString()
                skipWhitespace()
                require(pos < text.length && text[pos] == ':') { "Expected ':' after key at offset $pos" }
                pos++
                entries[key] = parseValue(depth + 1)
                skipWhitespace()
                require(pos < text.length) { "Unterminated object" }
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonValue.Obj(entries)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at offset $pos")
                }
            }
        }

        private fun parseArray(depth: Int): JsonValue.Arr {
            pos++ // [
            val items = mutableListOf<JsonValue>()
            skipWhitespace()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return JsonValue.Arr(items)
            }
            while (true) {
                items += parseValue(depth + 1)
                skipWhitespace()
                require(pos < text.length) { "Unterminated array" }
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonValue.Arr(items)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at offset $pos")
                }
            }
        }

        private fun parseString(): String {
            require(pos < text.length && text[pos] == '"') { "Expected string at offset $pos" }
            pos++
            val out = StringBuilder()
            while (true) {
                require(pos < text.length) { "Unterminated string" }
                val ch = text[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(pos < text.length) { "Unterminated escape" }
                        when (val esc = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                val code = parseHex4()
                                if (code in 0xD800..0xDBFF && pos + 1 < text.length &&
                                    text[pos] == '\\' && text[pos + 1] == 'u'
                                ) {
                                    pos += 2
                                    val low = parseHex4()
                                    if (low in 0xDC00..0xDFFF) {
                                        out.append(String(Character.toChars(0x10000 + ((code - 0xD800) shl 10) + (low - 0xDC00))))
                                    } else {
                                        out.append(code.toChar())
                                        out.append(low.toChar())
                                    }
                                } else {
                                    out.append(code.toChar())
                                }
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc' at offset $pos")
                        }
                    }
                    else -> {
                        require(ch.code >= 0x20) { "Unescaped control character in string at offset $pos" }
                        out.append(ch)
                    }
                }
            }
        }

        private fun parseHex4(): Int {
            require(pos + 4 <= text.length) { "Truncated \\u escape" }
            var value = 0
            repeat(4) {
                val digit = text[pos++].digitToIntOrNull(16)
                    ?: throw IllegalArgumentException("Invalid hex digit in \\u escape at offset $pos")
                value = (value shl 4) or digit
            }
            return value
        }

        private fun parseNumber(): JsonValue.Num {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            require(pos < text.length && text[pos] in '0'..'9') { "Invalid number at offset $start" }
            if (text[pos] == '0') {
                pos++
            } else {
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (pos < text.length && text[pos] == '.') {
                pos++
                require(pos < text.length && text[pos] in '0'..'9') { "Invalid number fraction at offset $start" }
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                require(pos < text.length && text[pos] in '0'..'9') { "Invalid number exponent at offset $start" }
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            return JsonValue.Num(text.substring(start, pos))
        }

        private fun expect(literal: String) {
            require(text.startsWith(literal, pos)) { "Expected '$literal' at offset $pos" }
            pos += literal.length
        }
    }
}
