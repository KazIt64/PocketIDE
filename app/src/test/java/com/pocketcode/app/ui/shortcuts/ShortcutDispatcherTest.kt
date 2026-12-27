package com.pocketcode.app.ui.shortcuts

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutDispatcherTest {

    private fun match(
        keyCode: Int,
        meta: Int = 0,
        action: Int = KeyEvent.ACTION_DOWN,
        repeatCount: Int = 0,
    ): ShortcutDispatcher.Combo? = ShortcutDispatcher.match(keyCode, meta, action, repeatCount)

    private val ctrl = KeyEvent.META_CTRL_ON
    private val shift = KeyEvent.META_SHIFT_ON
    private val alt = KeyEvent.META_ALT_ON

    @Test
    fun ctrlShortcuts() {
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_S, true, false, false), match(KeyEvent.KEYCODE_S, ctrl))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_P, true, false, false), match(KeyEvent.KEYCODE_P, ctrl))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_P, true, true, false), match(KeyEvent.KEYCODE_P, ctrl or shift))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_F, true, false, false), match(KeyEvent.KEYCODE_F, ctrl))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_F, true, true, false), match(KeyEvent.KEYCODE_F, ctrl or shift))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_H, true, true, false), match(KeyEvent.KEYCODE_H, ctrl or shift))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_G, true, false, false), match(KeyEvent.KEYCODE_G, ctrl))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_W, true, false, false), match(KeyEvent.KEYCODE_W, ctrl))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_B, true, false, false), match(KeyEvent.KEYCODE_B, ctrl))
        assertEquals(ShortcutDispatcher.Combo(KeyEvent.KEYCODE_SLASH, true, false, false), match(KeyEvent.KEYCODE_SLASH, ctrl))
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_NUMPAD_DIVIDE, true, false, false),
            match(KeyEvent.KEYCODE_NUMPAD_DIVIDE, ctrl),
        )
    }

    @Test
    fun rejectedCtrlCombinations() {
        assertNull("Ctrl+Shift+S is not save", match(KeyEvent.KEYCODE_S, ctrl or shift))
        assertNull("Ctrl+H alone isn't bound", match(KeyEvent.KEYCODE_H, ctrl))
        assertNull(match(KeyEvent.KEYCODE_G, ctrl or shift))
        assertNull(match(KeyEvent.KEYCODE_W, ctrl or shift))
        assertNull(match(KeyEvent.KEYCODE_B, ctrl or shift))
        assertNull(match(KeyEvent.KEYCODE_SLASH, ctrl or shift))
        assertNull(match(KeyEvent.KEYCODE_A, ctrl))
        assertNull(match(KeyEvent.KEYCODE_Z, ctrl))
        assertNull(match(KeyEvent.KEYCODE_S, ctrl or alt))
        assertNull(match(KeyEvent.KEYCODE_TAB, ctrl))
    }

    @Test
    fun ctrlShortcutsDoNotRepeat() {
        assertNull(match(KeyEvent.KEYCODE_S, ctrl, repeatCount = 1))
        assertNull(match(KeyEvent.KEYCODE_P, ctrl, repeatCount = 2))
        assertNull(match(KeyEvent.KEYCODE_SLASH, ctrl, repeatCount = 1))
    }

    @Test
    fun altArrowShortcuts() {
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_DPAD_UP, false, false, true),
            match(KeyEvent.KEYCODE_DPAD_UP, alt),
        )
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_DPAD_UP, false, false, true),
            match(KeyEvent.KEYCODE_DPAD_UP, alt, repeatCount = 5),
        )
        assertNull("Shift+Alt+Up is not bound", match(KeyEvent.KEYCODE_DPAD_UP, alt or shift))

        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_DPAD_DOWN, false, false, true),
            match(KeyEvent.KEYCODE_DPAD_DOWN, alt),
        )
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_DPAD_DOWN, false, true, true),
            match(KeyEvent.KEYCODE_DPAD_DOWN, alt or shift),
        )
        // Duplicate-line shortcut is single-shot.
        assertNull(match(KeyEvent.KEYCODE_DPAD_DOWN, alt or shift, repeatCount = 1))
        assertNull(match(KeyEvent.KEYCODE_DPAD_DOWN, alt or shift, repeatCount = 3))
        assertNull(match(KeyEvent.KEYCODE_DPAD_LEFT, alt))
        assertNull(match(KeyEvent.KEYCODE_DPAD_RIGHT, alt))
        assertNull(match(KeyEvent.KEYCODE_DPAD_UP, alt or ctrl))
    }

    @Test
    fun formatShortcutIsShiftAltFAndSingleShot() {
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_F, ctrl = false, shift = true, alt = true),
            match(KeyEvent.KEYCODE_F, alt or shift),
        )
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_F, true, true, false),
            match(KeyEvent.KEYCODE_F, ctrl or shift),
        )
        assertNull("Alt+F alone isn't bound", match(KeyEvent.KEYCODE_F, alt))
        assertNull(match(KeyEvent.KEYCODE_F, shift))
        assertNull(match(KeyEvent.KEYCODE_F, ctrl or alt))
        assertNull(match(KeyEvent.KEYCODE_F, ctrl or alt or shift))
        assertNull("Format shortcut does not auto-repeat", match(KeyEvent.KEYCODE_F, alt or shift, repeatCount = 1))
        assertNull(match(KeyEvent.KEYCODE_F, alt or shift, action = KeyEvent.ACTION_UP))
    }

    @Test
    fun keyUpAndMetaCombinationsAreIgnored() {
        assertNull(match(KeyEvent.KEYCODE_S, ctrl, action = KeyEvent.ACTION_UP))
        assertNull(match(KeyEvent.KEYCODE_DPAD_DOWN, alt, action = KeyEvent.ACTION_UP))
        assertNull(match(KeyEvent.KEYCODE_S, ctrl or KeyEvent.META_META_ON))
        assertNull(match(KeyEvent.KEYCODE_S, KeyEvent.META_META_ON))
        assertNull("Plain keys stay with the editor", match(KeyEvent.KEYCODE_S, 0))
        assertNull(match(KeyEvent.KEYCODE_DPAD_DOWN, shift))
    }

    @Test
    fun leftAndRightModifierBitsAreRecognised() {
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_S, true, false, false),
            match(KeyEvent.KEYCODE_S, KeyEvent.META_CTRL_LEFT_ON),
        )
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_S, true, false, false),
            match(KeyEvent.KEYCODE_S, KeyEvent.META_CTRL_RIGHT_ON),
        )
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_F, true, true, false),
            match(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_RIGHT_ON or KeyEvent.META_SHIFT_LEFT_ON),
        )
        assertEquals(
            ShortcutDispatcher.Combo(KeyEvent.KEYCODE_DPAD_DOWN, false, true, true),
            match(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON),
        )
    }
}
