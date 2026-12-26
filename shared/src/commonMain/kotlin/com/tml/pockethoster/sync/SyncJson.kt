package com.tml.pockethoster.sync.core

/**
 * Minimal pure-Kotlin RFC-8259 JSON parser and serializer for KMP (`commonMain`),
 * avoiding extra Gradle dependencies across Android, Desktop, and iOS.
 */
sealed class SyncJson {
    data object Null : SyncJson()
    data class Bool(val value: Boolean) : SyncJson()
    data class Num(val raw: String, val doubleValue: Double) : SyncJson() {
        val longValue: Long get() = raw.toLongOrNull() ?: doubleValue.toLong()
        val intValue: Int get() = raw.toIntOrNull() ?: doubleValue.toInt()
    }
    data class Str(val value: String) : SyncJson()
    data class Arr(val items: List<SyncJson>) : SyncJson()
    data class Obj(val fields: Map<String, SyncJson>) : SyncJson() {
        fun str(key: String): String? = (fields[key] as? Str)?.value
        fun nonBlankStr(key: String): String? = str(key)?.trim()?.takeIf { it.isNotEmpty() }
        fun bool(key: String, default: Boolean = false): Boolean = (fields[key] as? Bool)?.value ?: default
        fun int(key: String, default: Int = 0): Int = (fields[key] as? Num)?.intValue ?: default
        fun intOrNull(key: String): Int? = (fields[key] as? Num)?.intValue
        fun long(key: String, default: Long = 0L): Long = (fields[key] as? Num)?.longValue ?: default
        fun longOrNull(key: String): Long? = (fields[key] as? Num)?.longValue
        fun obj(key: String): Obj? = fields[key] as? Obj
        fun arr(key: String): List<SyncJson> = (fields[key] as? Arr)?.items.orEmpty()
    }

    fun stringify(): String = buildString { writeTo(this) }

    private fun writeTo(sb: StringBuilder) {
        when (this) {
            Null -> sb.append("null")
            is Bool -> sb.append(if (value) "true" else "false")
            is Num -> sb.append(raw)
            is Str -> appendJsonString(sb, value)
            is Arr -> {
                sb.append('[')
                items.forEachIndexed { idx, item ->
                    if (idx > 0) sb.append(',')
                    item.writeTo(sb)
                }
                sb.append(']')
            }
            is Obj -> {
                sb.append('{')
                var first = true
                for ((k, v) in fields) {
                    if (!first) sb.append(',')
                    first = false
                    appendJsonString(sb, k)
                    sb.append(':')
                    v.writeTo(sb)
                }
                sb.append('}')
            }
        }
    }

    companion object {
        fun of(value: String?): SyncJson = if (value == null) Null else Str(value)
        fun of(value: Boolean): SyncJson = Bool(value)
        fun of(value: Int): SyncJson = Num(value.toString(), value.toDouble())
        fun of(value: Long): SyncJson = Num(value.toString(), value.toDouble())
        fun obj(vararg pairs: Pair<String, SyncJson>): Obj = Obj(linkedMapOf(*pairs))
        fun arr(items: List<SyncJson>): Arr = Arr(items)

        fun parse(text: String): SyncJson {
            val parser = Parser(text)
            val value = parser.parseValue()
            parser.skipWs()
            if (!parser.eof()) throw IllegalArgumentException("Trailing JSON content at index ${parser.pos}")
            return value
        }

        fun parseObjectOrNull(text: String): Obj? = runCatching { parse(text) as? Obj }.getOrNull()
        fun parseArrayOrNull(text: String): Arr? = runCatching { parse(text) as? Arr }.getOrNull()

        private fun appendJsonString(sb: StringBuilder, s: String) {
            sb.append('"')
            for (c in s) {
                when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (c.code < 0x20) {
                        sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(c)
                    }
                }
            }
            sb.append('"')
        }
    }

    private class Parser(private val src: String) {
        var pos = 0

        fun eof(): Boolean = pos >= src.length

        fun skipWs() {
            while (pos < src.length && (src[pos] == ' ' || src[pos] == '\t' || src[pos] == '\r' || src[pos] == '\n')) {
                pos++
            }
        }

        fun parseValue(): SyncJson {
            skipWs()
            if (eof()) throw IllegalArgumentException("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> Str(parseString())
                't' -> expectLiteral("true", Bool(true))
                'f' -> expectLiteral("false", Bool(false))
                'n' -> expectLiteral("null", Null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '${src[pos]}' at index $pos")
            }
        }

        private fun parseObject(): Obj {
            pos++ // '{'
            skipWs()
            val map = LinkedHashMap<String, SyncJson>()
            if (!eof() && src[pos] == '}') {
                pos++
                return Obj(map)
            }
            while (true) {
                skipWs()
                if (eof() || src[pos] != '"') throw IllegalArgumentException("Expected string key at index $pos")
                val key = parseString()
                skipWs()
                if (eof() || src[pos] != ':') throw IllegalArgumentException("Expected ':' at index $pos")
                pos++
                map[key] = parseValue()
                skipWs()
                if (eof()) throw IllegalArgumentException("Unterminated JSON object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return Obj(map)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): Arr {
            pos++ // '['
            skipWs()
            val list = ArrayList<SyncJson>()
            if (!eof() && src[pos] == ']') {
                pos++
                return Arr(list)
            }
            while (true) {
                list += parseValue()
                skipWs()
                if (eof()) throw IllegalArgumentException("Unterminated JSON array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return Arr(list)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (!eof()) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (eof()) throw IllegalArgumentException("Unterminated escape in JSON string")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Short \\u escape")
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseNumber(): Num {
            val start = pos
            if (src[pos] == '-') pos++
            if (eof() || src[pos] !in '0'..'9') throw IllegalArgumentException("Invalid number at index $start")
            if (src[pos] == '0') {
                pos++
            } else {
                while (!eof() && src[pos] in '0'..'9') pos++
            }
            if (!eof() && src[pos] == '.') {
                pos++
                if (eof() || src[pos] !in '0'..'9') throw IllegalArgumentException("Invalid fraction at index $pos")
                while (!eof() && src[pos] in '0'..'9') pos++
            }
            if (!eof() && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (!eof() && (src[pos] == '+' || src[pos] == '-')) pos++
                if (eof() || src[pos] !in '0'..'9') throw IllegalArgumentException("Invalid exponent at index $pos")
                while (!eof() && src[pos] in '0'..'9') pos++
            }
            val raw = src.substring(start, pos)
            val d = raw.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid number '$raw'")
            return Num(raw, d)
        }

        private fun expectLiteral(literal: String, result: SyncJson): SyncJson {
            if (!src.startsWith(literal, pos)) throw IllegalArgumentException("Expected '$literal' at index $pos")
            pos += literal.length
            return result
        }
    }
}
