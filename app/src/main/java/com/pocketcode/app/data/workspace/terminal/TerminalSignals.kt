package com.pocketcode.app.data.workspace.terminal

import java.util.Locale

/**
 * Pure helpers for terminal signals and extra-key encoding.
 *
 * [parseTpgid] reads `/proc/<pid>/stat` and returns the foreground process
 * group (`tpgid`, field 8) so Stop can send SIGINT/SIGKILL to the foreground
 * job rather than the shell itself.
 */
object TerminalSignals {
    const val ESC = "\u001b"
    const val TAB = "\t"
    const val CTRL_C = "\u0003"
    const val CTRL_D = "\u0004"
    const val CTRL_L = "\u000c"

    /**
     * Parses the foreground process group id from a `/proc/<pid>/stat` line.
     * The `comm` field (2) is parenthesised and may contain spaces or `)`;
     * we split after the last `)` so field 3 is `state`, making `tpgid` the
     * sixth whitespace-separated token after `)`.
     */
    fun parseTpgid(stat: String): Int? {
        val close = stat.lastIndexOf(')')
        if (close < 0 || close + 1 >= stat.length) return null
        val rest = stat.substring(close + 1).trim()
        if (rest.isEmpty()) return null
        val tokens = rest.split(Regex("\\s+"))
        // tokens[0]=state(3), [1]=ppid(4), [2]=pgrp(5), [3]=session(6),
        // [4]=tty_nr(7), [5]=tpgid(8)
        if (tokens.size < 6) return null
        val tpgid = tokens[5].toIntOrNull() ?: return null
        return if (tpgid > 0) tpgid else null
    }

    /** Foreground pgrp to signal, falling back to the shell pid when unknown. */
    fun foregroundGroup(stat: String?, shellPid: Int): Int = parseTpgid(stat.orEmpty()) ?: shellPid

    fun arrowUp(): String = "${ESC}[A"
    fun arrowDown(): String = "${ESC}[B"
    fun arrowRight(): String = "${ESC}[C"
    fun arrowLeft(): String = "${ESC}[D"
    fun home(): String = "${ESC}[H"
    fun end(): String = "${ESC}[F"
    fun pageUp(): String = "${ESC}[5~"
    fun pageDown(): String = "${ESC}[6~"
    fun delete(): String = "${ESC}[3~"

    /** Encodes a printable character with optional Ctrl/Alt modifiers as terminal input bytes. */
    fun encodeChar(ch: Char, ctrl: Boolean = false, alt: Boolean = false): ByteArray {
        val text = when {
            ctrl -> ctrlCharacter(ch) ?: ch.toString()
            else -> ch.toString()
        }
        val combined = if (alt) ESC + text else text
        return combined.toByteArray(Charsets.UTF_8)
    }

    /** Encodes an arbitrary text chunk with Alt prefix (used by extra keys / paste). */
    fun encodeText(text: String, alt: Boolean = false): ByteArray =
        (if (alt) ESC + text else text).toByteArray(Charsets.UTF_8)

    /** Maps a character to its control code (Ctrl+A → 0x01, Ctrl+[ → ESC, ...). */
    fun ctrlCharacter(ch: Char): String? {
        val upper = ch.uppercaseChar()
        return when {
            upper in 'A'..'Z' -> ((upper.code - '@'.code)).toChar().toString()
            ch == '[' || ch == '{' -> ESC
            ch == '\\' || ch == '|' -> "\u001c"
            ch == ']' || ch == '}' -> "\u001d"
            ch == '^' || ch == '~' -> "\u001e"
            ch == '_' -> "\u001f"
            ch == ' ' || ch == '@' -> "\u0000"
            ch == '?' -> "\u007f"
            else -> null
        }
    }

    /** Encodes a named extra key such as ESC/TAB/arrows, with optional Alt prefix. */
    fun encodeKey(key: TerminalKey, ctrl: Boolean = false, alt: Boolean = false): ByteArray {
        val raw = when (key) {
            TerminalKey.ESC -> ESC
            TerminalKey.TAB -> TAB
            TerminalKey.CTRL_C -> CTRL_C
            TerminalKey.CTRL_D -> CTRL_D
            TerminalKey.CTRL_L -> CTRL_L
            TerminalKey.UP -> arrowUp()
            TerminalKey.DOWN -> arrowDown()
            TerminalKey.LEFT -> arrowLeft()
            TerminalKey.RIGHT -> arrowRight()
            TerminalKey.HOME -> home()
            TerminalKey.END -> end()
            TerminalKey.PGUP -> pageUp()
            TerminalKey.PGDN -> pageDown()
            TerminalKey.DEL -> delete()
        }
        val withCtrl = if (ctrl && key == TerminalKey.TAB) "\u001b[Z" else raw
        val withAlt = if (alt) ESC + withCtrl else withCtrl
        return withAlt.toByteArray(Charsets.UTF_8)
    }

    /** Parses `/proc/<pid>/stat` bytes safely for tests and production. */
    fun readGroupFromStatText(text: String?): Int? = parseTpgid(text.orEmpty())

    @Suppress("unused")
    private fun lower(value: String): String = value.lowercase(Locale.US)
}

/** Named keys available on the terminal extra-key bar. */
enum class TerminalKey { ESC, TAB, CTRL_C, CTRL_D, CTRL_L, UP, DOWN, LEFT, RIGHT, HOME, END, PGUP, PGDN, DEL }
