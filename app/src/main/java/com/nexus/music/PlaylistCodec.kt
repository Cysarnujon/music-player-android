package com.nexus.music

/**
 * Pure codec for the ordered-playlist store format.
 *
 * v2: `v2|<JSON object name -> [ids]>` preserving order and duplicates.
 * v1 (legacy, no prefix): the same JSON object as written by org.json with
 * sets; decoding migrates it by dropping ids <= 0 and de-duplicating by
 * first occurrence. Corrupt/empty input decodes to null so the caller can
 * decide the fallback. Hand-written minimal JSON writer/parser: no org.json.
 */
internal object PlaylistCodec {

    fun encode(playlists: Map<String, List<Long>>): String {
        val out = StringBuilder("v2|{")
        playlists.entries.forEachIndexed { entryIndex, (name, ids) ->
            if (entryIndex > 0) out.append(',')
            out.append(escapeString(name)).append(":[")
            ids.forEachIndexed { idIndex, id ->
                if (idIndex > 0) out.append(',')
                out.append(id)
            }
            out.append(']')
        }
        return out.append('}').toString()
    }

    fun decode(raw: String?): Map<String, List<Long>>? {
        if (raw.isNullOrEmpty()) return null
        val isV2 = raw.startsWith("v2|")
        val json = if (isV2) raw.substring(3) else raw
        if (json.isBlank()) return null
        val parsed = runCatching { Parser(json).parseObject() }.getOrNull() ?: return null
        return if (isV2) {
            parsed
        } else {
            parsed.mapValues { (_, ids) -> ids.filter { it > 0L }.distinct() }
        }
    }

    private fun escapeString(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (char in value) {
            when (char) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (char.code < 0x20) {
                    out.append("\\u")
                    out.append(char.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(char)
                }
            }
        }
        return out.append('"').toString()
    }

    private class Parser(private val input: String) {
        private var pos = 0

        fun parseObject(): Map<String, List<Long>> {
            val result = linkedMapOf<String, List<Long>>()
            skipWhitespace()
            expectChar('{')
            skipWhitespace()
            if (peek() == '}') {
                pos++
                skipWhitespace()
                requireAtEnd()
                return result
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expectChar(':')
                skipWhitespace()
                expectChar('[')
                val ids = mutableListOf<Long>()
                skipWhitespace()
                if (peek() == ']') {
                    pos++
                } else {
                    while (true) {
                        skipWhitespace()
                        ids.add(parseId())
                        skipWhitespace()
                        when (nextChar()) {
                            ',' -> continue
                            ']' -> break
                            else -> error("unexpected character in id array")
                        }
                    }
                }
                result[key] = ids
                skipWhitespace()
                when (nextChar()) {
                    ',' -> continue
                    '}' -> break
                    else -> error("unexpected character in object")
                }
            }
            skipWhitespace()
            requireAtEnd()
            return result
        }

        private fun parseString(): String {
            expectChar('"')
            val out = StringBuilder()
            while (true) {
                require(pos < input.length) { "unterminated string" }
                val char = input[pos++]
                when (char) {
                    '"' -> return out.toString()
                    '\\' -> out.append(parseEscape())
                    else -> {
                        require(char.code >= 0x20) { "control character in string" }
                        out.append(char)
                    }
                }
            }
        }

        private fun parseEscape(): Char {
            require(pos < input.length) { "unterminated escape" }
            return when (val escaped = input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    require(pos + 4 <= input.length) { "short unicode escape" }
                    val hex = input.substring(pos, pos + 4)
                    pos += 4
                    val code = hex.toIntOrNull(16) ?: error("invalid unicode escape")
                    code.toChar()
                }
                else -> error("invalid escape: $escaped")
            }
        }

        private fun parseId(): Long {
            val start = pos
            if (peek() == '-') pos++
            val digitsStart = pos
            while (pos < input.length && input[pos].isDigit()) pos++
            require(pos > digitsStart) { "expected an integer id" }
            return input.substring(start, pos).toLong()
        }

        private fun peek(): Char? = if (pos < input.length) input[pos] else null

        private fun nextChar(): Char {
            require(pos < input.length) { "unexpected end of input" }
            return input[pos++]
        }

        private fun expectChar(expected: Char) {
            require(peek() == expected) { "expected '$expected'" }
            pos++
        }

        private fun requireAtEnd() {
            require(pos == input.length) { "trailing content" }
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos] in " \t\n\r") pos++
        }
    }
}

/** Appends [id] only when absent (current anti-duplicate tap behavior). */
internal fun appendIfAbsent(ids: List<Long>, id: Long): List<Long> =
    if (id in ids) ids else ids + id

/** Removes every occurrence of [id]. */
internal fun removeAllOccurrences(ids: List<Long>, id: Long): List<Long> =
    ids.filter { it != id }

/** First free "Fila atual" / "Fila atual (2)" / ... name for a saved queue. */
internal fun suggestedQueuePlaylistName(existingNames: Set<String>): String {
    val base = "Fila atual"
    if (base !in existingNames) return base
    var suffix = 2
    while ("$base ($suffix)" in existingNames) suffix++
    return "$base ($suffix)"
}

/** First free copy name for an imported playlist whose file name already exists. */
internal fun suggestedImportedPlaylistName(baseName: String, existingNames: Set<String>): String {
    val base = baseName.trim().ifBlank { "Playlist importada" }
    if (base !in existingNames) return base
    var suffix = 2
    while ("$base ($suffix)" in existingNames) suffix++
    return "$base ($suffix)"
}

/** Names that would collide with the built-in Favorites/smart playlists. */
internal fun isReservedPlaylistName(name: String): Boolean =
    name == "♥ Favoritas" || name.startsWith("smart:")
