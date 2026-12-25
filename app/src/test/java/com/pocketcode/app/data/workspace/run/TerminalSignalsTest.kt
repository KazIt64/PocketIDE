package com.pocketcode.app.data.workspace.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalSignalsTest {

    @Test
    fun parseTpgidReadsForegroundProcessGroup() {
        val stat = "1234 (sh) S 1200 1230 1230 0 1230 4194560 100 0 0 0 0 0 0 0 20 0 1 0 42 1000 100 0"
        assertEquals(1230, TerminalSignals.parseTpgid(stat))
    }

    @Test
    fun parseTpgidHandlesCommWithSpacesAndParentheses() {
        val stat = "1234 (my (odd) proc) S 1200 1230 1230 0 1230 4194560 0 0 0 0 0 0 0 0 20 0 1 0 42 0 0"
        assertEquals(1230, TerminalSignals.parseTpgid(stat))
    }

    @Test
    fun parseTpgidRejectsMissingOrNegativeGroup() {
        assertNull(TerminalSignals.parseTpgid(""))
        assertNull(TerminalSignals.parseTpgid("1234 (sh) S 1200"))
        assertNull(TerminalSignals.parseTpgid("1234 (sh) S 1200 1230 1230 0 -1 0"))
        assertNull(TerminalSignals.parseTpgid("garbage without parens"))
    }

    @Test
    fun foregroundGroupFallsBackToShellPid() {
        val stat = "1234 (sh) S 1200 1230 1230 0 1230 4194560 0 0 0 0 0 0 0 0 20 0 1 0 42 0 0"
        assertEquals(1230, TerminalSignals.foregroundGroup(stat, 1234))
        assertEquals(99, TerminalSignals.foregroundGroup(null, 99))
        assertEquals(99, TerminalSignals.foregroundGroup("-1", 99))
    }

    @Test
    fun arrowAndEditingKeysUseStandardSequences() {
        fun decode(key: TerminalKey, ctrl: Boolean = false, alt: Boolean = false) =
            String(TerminalSignals.encodeKey(key, ctrl, alt), Charsets.UTF_8)

        assertEquals("\u001b", decode(TerminalKey.ESC))
        assertEquals("\t", decode(TerminalKey.TAB))
        assertEquals("\u0003", decode(TerminalKey.CTRL_C))
        assertEquals("\u0004", decode(TerminalKey.CTRL_D))
        assertEquals("\u000c", decode(TerminalKey.CTRL_L))
        assertEquals("\u001b[A", decode(TerminalKey.UP))
        assertEquals("\u001b[B", decode(TerminalKey.DOWN))
        assertEquals("\u001b[C", decode(TerminalKey.RIGHT))
        assertEquals("\u001b[D", decode(TerminalKey.LEFT))
        assertEquals("\u001b[H", decode(TerminalKey.HOME))
        assertEquals("\u001b[F", decode(TerminalKey.END))
        assertEquals("\u001b[5~", decode(TerminalKey.PGUP))
        assertEquals("\u001b[6~", decode(TerminalKey.PGDN))
        assertEquals("\u001b[3~", decode(TerminalKey.DEL))
    }

    @Test
    fun ctrlAndAltModifiersCombineWithKeys() {
        fun decode(key: TerminalKey, ctrl: Boolean = false, alt: Boolean = false) =
            String(TerminalSignals.encodeKey(key, ctrl, alt), Charsets.UTF_8)

        assertEquals("\u001b[Z", decode(TerminalKey.TAB, ctrl = true))
        assertEquals("\u001b\u001b[A", decode(TerminalKey.UP, alt = true))
        assertEquals("\u001b\t", decode(TerminalKey.TAB, alt = true))
    }

    @Test
    fun encodeCharAppliesCtrlAndAlt() {
        assertEquals("\u0003", String(TerminalSignals.encodeChar('c', ctrl = true), Charsets.UTF_8))
        assertEquals("\u0001", String(TerminalSignals.encodeChar('A', ctrl = true), Charsets.UTF_8))
        assertEquals("\u001b", String(TerminalSignals.encodeChar('[', ctrl = true), Charsets.UTF_8))
        assertEquals("\u001bx", String(TerminalSignals.encodeChar('x', alt = true), Charsets.UTF_8))
        assertEquals("\u001b\u0003", String(TerminalSignals.encodeChar('c', ctrl = true, alt = true), Charsets.UTF_8))
        assertEquals("é", String(TerminalSignals.encodeChar('é'), Charsets.UTF_8))
    }

    @Test
    fun encodeTextPrefixesEscapeWhenAltHeld() {
        assertEquals("ls\n", String(TerminalSignals.encodeText("ls\n"), Charsets.UTF_8))
        assertEquals("\u001bls", String(TerminalSignals.encodeText("ls", alt = true), Charsets.UTF_8))
    }

    @Test
    fun ctrlCharacterMapsLettersAndSymbols() {
        assertEquals("\u001c", TerminalSignals.ctrlCharacter('\\'))
        assertEquals("\u001d", TerminalSignals.ctrlCharacter(']'))
        assertEquals("\u001e", TerminalSignals.ctrlCharacter('^'))
        assertEquals("\u001f", TerminalSignals.ctrlCharacter('_'))
        assertEquals("\u007f", TerminalSignals.ctrlCharacter('?'))
        assertNull(TerminalSignals.ctrlCharacter('1'))
    }
}
