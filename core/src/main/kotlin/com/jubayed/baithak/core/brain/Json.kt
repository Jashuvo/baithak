package com.jubayed.baithak.core.brain

/** Just enough JSON: maps, lists, strings, numbers, true, false and null. */
object Json {
    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    private fun put(o: StringBuilder, v: Any?) {
        when (v) {
            null -> o.append("null")
            is String -> quote(o, v)
            is Number, is Boolean -> o.append(v)
            is Map<*, *> -> { o.append('{'); var first = true; for ((k, x) in v) { if (!first) o.append(','); first = false; quote(o, k.toString()); o.append(':'); put(o, x) }; o.append('}') }
            is Iterable<*> -> { o.append('['); var first = true; for (x in v) { if (!first) o.append(','); first = false; put(o, x) }; o.append(']') }
            else -> quote(o, v.toString())
        }
    }

    private fun quote(o: StringBuilder, s: String) {
        o.append('"')
        for (c in s) when (c) { '"' -> o.append("\\\""); '\\' -> o.append("\\\\"); '\n' -> o.append("\\n"); '\r' -> o.append("\\r"); '\t' -> o.append("\\t"); else -> if (c < ' ') o.append("\\u%04x".format(c.code)) else o.append(c) }
        o.append('"')
    }

    fun read(s: String): Any? = Reader(s).run { val v = value(); skip(); require(i == s.length) { "more after the end, at $i" }; v }

    /** As [read], but an answer that was cut off is closed where it broke, and what was whole is kept. */
    fun readCut(s: String): Any? = runCatching { read(s) }.getOrElse {
        val open = ArrayDeque<Char>(); var inString = false; var esc = false; var lastGood = 0; val stackAtGood = ArrayList<Char>()
        for ((k, c) in s.withIndex()) {
            if (inString) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inString = false; continue }
            when (c) { '"' -> inString = true; '{', '[' -> open.addLast(c); '}', ']' -> { open.removeLastOrNull(); lastGood = k + 1; stackAtGood.clear(); stackAtGood.addAll(open) } }
        }
        if (lastGood == 0) null else runCatching { read(s.substring(0, lastGood) + stackAtGood.asReversed().joinToString("") { if (it == '{') "}" else "]" }) }.getOrNull()
    }

    private class Reader(val s: String) {
        var i = 0
        fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            skip(); require(i < s.length) { "ends too soon" }
            return when (val c = s[i]) {
                '{' -> { i++; val m = LinkedHashMap<String, Any?>(); skip(); if (s[i] == '}') { i++; return m }
                    while (true) { skip(); val k = string(); skip(); require(s[i++] == ':'); m[k] = value(); skip(); when (s[i++]) { ',' -> continue; '}' -> return m; else -> error("in an object, at $i") } }
                    @Suppress("UNREACHABLE_CODE") m }
                '[' -> { i++; val l = ArrayList<Any?>(); skip(); if (s[i] == ']') { i++; return l }
                    while (true) { l += value(); skip(); when (s[i++]) { ',' -> continue; ']' -> return l; else -> error("in a list, at $i") } }
                    @Suppress("UNREACHABLE_CODE") l }
                '"' -> string()
                't' -> word("true", true); 'f' -> word("false", false); 'n' -> word("null", null)
                else -> { val a = i; while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++; require(i > a) { "'$c' at $a" }; val n = s.substring(a, i); n.toLongOrNull() ?: n.toDouble() }
            }
        }
        private fun word(w: String, v: Any?): Any? { require(s.startsWith(w, i)); i += w.length; return v }
        private fun string(): String {
            require(s[i++] == '"') { "a string was due at $i" }
            val o = StringBuilder()
            while (true) {
                val c = s[i++]
                if (c == '"') return o.toString()
                if (c != '\\') { o.append(c); continue }
                when (val e = s[i++]) { 'n' -> o.append('\n'); 't' -> o.append('\t'); 'r' -> o.append('\r'); 'b' -> o.append('\b'); 'f' -> o.append('\u000c'); 'u' -> { o.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }; else -> o.append(e) }
            }
        }
    }
}
