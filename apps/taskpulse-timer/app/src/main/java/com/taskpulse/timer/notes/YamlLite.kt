package com.taskpulse.timer.notes

/**
 * A small, dependency-free YAML subset reader/writer for note frontmatter.
 *
 * Supports what Obsidian/Markor users realistically write in frontmatter:
 * nested maps, block lists (of scalars or maps), inline lists `[a, b]`, plain / "double" / 'single'
 * quoted scalars, `#` comment lines, and blank lines. Values come back as String, List<Any?> or
 * Map<String, Any?>; callers coerce types.
 */
object YamlLite {

    private data class Line(val indent: Int, val text: String)

    private val keyRegex = Regex("^([A-Za-z0-9_][A-Za-z0-9_\\- ]*?)\\s*:(\\s+(.*))?$")

    fun parse(text: String): Map<String, Any?> {
        val lines = text.lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
            .map { raw -> Line(raw.length - raw.trimStart().length, raw.trim()) }
            .toMutableList()
        if (lines.isEmpty()) return emptyMap()
        return parseMap(lines, 0, lines[0].indent).first
    }

    private fun parseMap(lines: MutableList<Line>, start: Int, indent: Int): Pair<Map<String, Any?>, Int> {
        val out = LinkedHashMap<String, Any?>()
        var i = start
        while (i < lines.size) {
            val line = lines[i]
            if (line.indent < indent) break
            if (line.indent > indent) { i++; continue } // stray over-indented line: skip safely
            if (line.text.startsWith("- ") || line.text == "-") break
            val m = keyRegex.matchEntire(line.text)
            if (m == null) { i++; continue }
            val key = m.groupValues[1].trim()
            val rest = m.groupValues[3]
            if (rest.isNotEmpty()) {
                out[key] = parseInline(rest)
                i++
                continue
            }
            // Block value on following lines.
            val next = lines.getOrNull(i + 1)
            when {
                next == null -> { out[key] = null; i++ }
                next.indent > indent && isListItem(next.text) -> {
                    val (list, ni) = parseList(lines, i + 1, next.indent); out[key] = list; i = ni
                }
                next.indent == indent && isListItem(next.text) -> {
                    val (list, ni) = parseList(lines, i + 1, indent); out[key] = list; i = ni
                }
                next.indent > indent -> {
                    val (map, ni) = parseMap(lines, i + 1, next.indent); out[key] = map; i = ni
                }
                else -> { out[key] = null; i++ }
            }
        }
        return out to i
    }

    private fun isListItem(text: String) = text == "-" || text.startsWith("- ")

    private fun parseList(lines: MutableList<Line>, start: Int, indent: Int): Pair<List<Any?>, Int> {
        val out = ArrayList<Any?>()
        var i = start
        while (i < lines.size) {
            val line = lines[i]
            if (line.indent != indent || !isListItem(line.text)) break
            val item = line.text.removePrefix("-").trimStart()
            if (item.isEmpty()) {
                val next = lines.getOrNull(i + 1)
                if (next != null && next.indent > indent) {
                    if (isListItem(next.text)) {
                        val (l, ni) = parseList(lines, i + 1, next.indent); out.add(l); i = ni
                    } else {
                        val (m, ni) = parseMap(lines, i + 1, next.indent); out.add(m); i = ni
                    }
                } else { out.add(null); i++ }
                continue
            }
            if (keyRegex.matches(item) && !item.startsWith("\"") && !item.startsWith("'")) {
                // "- key: value" starts a map whose keys align with "key".
                val itemIndent = indent + (line.text.length - item.length)
                lines[i] = Line(itemIndent, item)
                val (m, ni) = parseMap(lines, i, itemIndent)
                out.add(m)
                i = ni
            } else {
                out.add(parseInline(item))
                i++
            }
        }
        return out to i
    }

    private fun parseInline(raw: String): Any? {
        val v = raw.trim()
        if (v.startsWith("[") && v.endsWith("]")) {
            val inner = v.substring(1, v.length - 1).trim()
            if (inner.isEmpty()) return emptyList<Any?>()
            return splitInlineList(inner).map { scalar(it) }
        }
        if (v == "{}") return emptyMap<String, Any?>()
        return scalar(v)
    }

    private fun splitInlineList(inner: String): List<String> {
        val parts = ArrayList<String>()
        val sb = StringBuilder()
        var quote: Char? = null
        for (c in inner) {
            when {
                quote != null -> { sb.append(c); if (c == quote) quote = null }
                c == '"' || c == '\'' -> { quote = c; sb.append(c) }
                c == ',' -> { parts += sb.toString().trim(); sb.clear() }
                else -> sb.append(c)
            }
        }
        if (sb.isNotBlank()) parts += sb.toString().trim()
        return parts
    }

    /** Unquotes a scalar. Returns null for YAML null forms. */
    fun scalar(raw: String): String? {
        val v = raw.trim()
        if (v.isEmpty() || v == "~" || v == "null") return null
        if (v.length >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            val body = v.substring(1, v.length - 1)
            val sb = StringBuilder()
            var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c == '\\' && i + 1 < body.length) {
                    when (val n = body[i + 1]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> { sb.append('\\'); sb.append(n) }
                    }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }
        if (v.length >= 2 && v.startsWith("'") && v.endsWith("'")) {
            return v.substring(1, v.length - 1).replace("''", "'")
        }
        // Strip trailing " # comment" from plain scalars.
        val hash = v.indexOf(" #")
        return if (hash >= 0) v.substring(0, hash).trimEnd() else v
    }

    fun quote(s: String?): String {
        if (s == null) return "null"
        val escaped = s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "").replace("\t", "\\t")
        return "\"$escaped\""
    }

    fun asBool(v: Any?): Boolean? = when ((v as? String)?.trim()?.lowercase()) {
        "true", "yes", "on", "y" -> true
        "false", "no", "off", "n" -> false
        else -> null
    }

    fun asString(v: Any?): String? = v as? String

    @Suppress("UNCHECKED_CAST")
    fun asMap(v: Any?): Map<String, Any?>? = v as? Map<String, Any?>

    fun asList(v: Any?): List<Any?>? = v as? List<Any?>
}
