package com.sbf.lightspeed.search

/** Minimal pure-Kotlin JSON parser so weather payload parsing runs identically in JVM unit tests and Android. */
internal class MiniJson private constructor(private val src: String) {
    private var pos = 0

    companion object {
        fun parse(raw: String): Any? = MiniJson(raw).run {
            skipWs()
            readValue()
        }
    }

    private fun skipWs() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun readValue(): Any? {
        skipWs()
        if (pos >= src.length) error("Unexpected end")
        return when (src[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't', 'f' -> readBoolean()
            'n' -> readNull()
            else -> readNumber()
        }
    }

    private fun readObject(): Map<String, Any?> {
        pos++ // '{'
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (pos < src.length && src[pos] == '}') {
            pos++
            return map
        }
        while (pos < src.length) {
            skipWs()
            val key = readString()
            skipWs()
            if (pos >= src.length || src[pos] != ':') error("Expected ':'")
            pos++
            val value = readValue()
            map[key] = value
            skipWs()
            if (pos < src.length && src[pos] == ',') {
                pos++
            } else if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            } else {
                error("Expected ',' or '}'")
            }
        }
        error("Unterminated object")
    }

    private fun readArray(): List<Any?> {
        pos++ // '['
        val list = ArrayList<Any?>()
        skipWs()
        if (pos < src.length && src[pos] == ']') {
            pos++
            return list
        }
        while (pos < src.length) {
            list.add(readValue())
            skipWs()
            if (pos < src.length && src[pos] == ',') {
                pos++
            } else if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            } else {
                error("Expected ',' or ']'")
            }
        }
        error("Unterminated array")
    }

    private fun readString(): String {
        if (src[pos] != '"') error("Expected '\"'")
        pos++
        val sb = StringBuilder()
        while (pos < src.length) {
            val ch = src[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= src.length) error("Bad escape")
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val code = src.substring(pos, (pos + 4).coerceAtMost(src.length)).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        error("Unterminated string")
    }

    private fun readBoolean(): Boolean = if (src.startsWith("true", pos)) {
        pos += 4; true
    } else if (src.startsWith("false", pos)) {
        pos += 5; false
    } else {
        error("Invalid boolean")
    }

    private fun readNull(): Any? {
        if (src.startsWith("null", pos)) {
            pos += 4; return null
        }
        error("Invalid null")
    }

    private fun readNumber(): Number {
        val start = pos
        while (pos < src.length && src[pos] in "0123456789+-.eE") pos++
        val token = src.substring(start, pos)
        return if (token.contains('.') || token.contains('e', true)) token.toDouble() else token.toLong()
    }
}
