package com.pocketcode.app.data.workspace.run

/** A styled run of console text. Colors are ARGB ints; null means the theme default. */
data class AnsiStyle(
    val fg: Int? = null,
    val bg: Int? = null,
    val bold: Boolean = false,
)

data class AnsiSpan(val text: String, val style: AnsiStyle = AnsiStyle())

data class AnsiLine(val spans: List<AnsiSpan>)

/**
 * Small ANSI/VT escape parser for the Run/Output console (SGR colors + bold,
 * CR/backspace handling, stripping cursor/erase/OSC sequences). Pure Kotlin so
 * it is unit-testable without Android.
 */
object AnsiParser {
    private val DEFAULT = AnsiStyle()

    private val STANDARD = intArrayOf(
        0xFF000000.toInt(), 0xFFCD3131.toInt(), 0xFF0DBC79.toInt(), 0xFFE5E510.toInt(),
        0xFF2472C8.toInt(), 0xFFBC3FBC.toInt(), 0xFF11A8CD.toInt(), 0xFFE5E5E5.toInt(),
    )
    private val BRIGHT = intArrayOf(
        0xFF666666.toInt(), 0xFFF14C4C.toInt(), 0xFF23D18B.toInt(), 0xFFF5F543.toInt(),
        0xFF3B8EEA.toInt(), 0xFFD670D6.toInt(), 0xFF29B8DB.toInt(), 0xFFFFFFFF.toInt(),
    )

    fun parse(raw: String, maxLines: Int = 5000): List<AnsiLine> {
        if (raw.isEmpty()) return emptyList()
        val lines = ArrayList<AnsiLine>()
        var current = ArrayList<AnsiSpan>()
        var style = DEFAULT
        val text = StringBuilder()

        fun flushText() {
            if (text.isEmpty()) return
            val s = text.toString()
            text.setLength(0)
            val last = current.lastOrNull()
            if (last != null && last.style == style) {
                current[current.size - 1] = AnsiSpan(last.text + s, style)
            } else {
                current.add(AnsiSpan(s, style))
            }
        }

        fun commitLine() {
            flushText()
            lines.add(AnsiLine(current.toList()))
            current = ArrayList()
            if (lines.size > maxLines * 2) {
                // Keep memory bounded during huge outputs; final trim below keeps the tail.
                val drop = lines.size - maxLines
                repeat(drop) { lines.removeAt(0) }
            }
        }

        var i = 0
        val n = raw.length
        while (i < n) {
            val c = raw[i]
            when (c) {
                '\u001b' -> {
                    flushText()
                    if (i + 1 >= n) {
                        i++
                        continue
                    }
                    when (raw[i + 1]) {
                        '[' -> {
                            // CSI: parameter bytes 0x30-0x3F, intermediates, final 0x40-0x7E.
                            var j = i + 2
                            while (j < n && raw[j] in '\u0030'..'\u003F') j++
                            while (j < n && raw[j] in '\u0020'..'\u002F') j++
                            if (j < n) {
                                val final = raw[j]
                                val params = raw.substring(i + 2, j).takeWhile { it in '\u0030'..'\u003F' }
                                if (final == 'm') {
                                    style = applySgr(style, params)
                                }
                                i = j + 1
                            } else {
                                i = n
                            }
                        }
                        ']' -> {
                            // OSC: terminated by BEL or ST (ESC \).
                            var j = i + 2
                            while (j < n) {
                                if (raw[j] == '\u0007') {
                                    j++
                                    break
                                }
                                if (raw[j] == '\u001b' && j + 1 < n && raw[j + 1] == '\\') {
                                    j += 2
                                    break
                                }
                                j++
                            }
                            i = j
                        }
                        else -> i += 2
                    }
                }
                '\n' -> {
                    i++
                    commitLine()
                }
                '\r' -> {
                    // CRLF behaves as newline; a lone CR rewrites the current line.
                    if (i + 1 < n && raw[i + 1] == '\n') {
                        i++
                    } else {
                        text.setLength(0)
                        current = ArrayList()
                        i++
                    }
                }
                '\b' -> {
                    if (text.isNotEmpty()) {
                        text.setLength(text.length - 1)
                    } else if (current.isNotEmpty()) {
                        flushText()
                        val last = current.removeAt(current.size - 1)
                        if (last.text.length > 1) {
                            current.add(last.copy(text = last.text.dropLast(1)))
                        }
                    }
                    i++
                }
                '\t' -> {
                    text.append("    ")
                    i++
                }
                else -> {
                    if (c.code >= 0x20 || c == '\u007f'.code.toChar() && false) {
                        text.append(c)
                    }
                    i++
                }
            }
        }
        flushText()
        if (current.isNotEmpty()) {
            lines.add(AnsiLine(current))
        }
        return if (lines.size > maxLines) lines.subList(lines.size - maxLines, lines.size) else lines
    }

    private fun applySgr(initial: AnsiStyle, params: String): AnsiStyle {
        var fg = initial.fg
        var bg = initial.bg
        var bold = initial.bold
        val codes = if (params.isEmpty()) listOf(0) else params.split(';').map { it.toIntOrNull() ?: 0 }
        var idx = 0
        while (idx < codes.size) {
            val code = codes[idx]
            when {
                code == 0 -> {
                    fg = null; bg = null; bold = false
                }
                code == 1 -> bold = true
                code == 2 -> bold = false
                code == 22 -> bold = false
                code == 39 -> fg = null
                code == 49 -> bg = null
                code in 30..37 -> fg = STANDARD[code - 30]
                code in 90..97 -> fg = BRIGHT[code - 90]
                code in 40..47 -> bg = STANDARD[code - 40]
                code in 100..107 -> bg = BRIGHT[code - 100]
                code == 38 || code == 48 -> {
                    val isFg = code == 38
                    if (idx + 1 < codes.size) {
                        when (codes[idx + 1]) {
                            5 -> {
                                val color = if (idx + 2 < codes.size) color256(codes[idx + 2]) else null
                                if (isFg) fg = color else bg = color
                                idx += 2
                            }
                            2 -> {
                                if (idx + 4 < codes.size) {
                                    val color = (0xFF shl 24) or
                                        ((codes[idx + 2].coerceIn(0, 255)) shl 16) or
                                        ((codes[idx + 3].coerceIn(0, 255)) shl 8) or
                                        (codes[idx + 4].coerceIn(0, 255))
                                    if (isFg) fg = color else bg = color
                                    idx += 4
                                } else {
                                    idx = codes.size
                                }
                            }
                            else -> { /* ignore malformed extended color */ }
                        }
                    }
                }
            }
            idx++
        }
        return AnsiStyle(fg = fg, bg = bg, bold = bold)
    }

    private fun color256(index: Int): Int {
        val i = index.coerceIn(0, 255)
        return when {
            i < 8 -> STANDARD[i]
            i < 16 -> BRIGHT[i - 8]
            i < 232 -> {
                val value = i - 16
                val r = value / 36
                val g = (value % 36) / 6
                val b = value % 6
                fun channel(c: Int) = if (c == 0) 0 else 55 + c * 40
                (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
            }
            else -> {
                val gray = 8 + (i - 232) * 10
                (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
            }
        }
    }
}
