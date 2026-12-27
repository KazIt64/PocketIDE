package com.pocketcode.app.ui.shortcuts

import android.view.KeyEvent

/**
 * Pure hardware-keyboard shortcut matcher (docs/NATIVE_MIGRATION.md §3.4).
 *
 * Kept free of Android framework calls (only compile-time KeyEvent constants)
 * so it can be covered by plain JVM unit tests. MainActivity calls [match] from
 * `dispatchKeyEvent` because Sora's AndroidView editor consumes key events before
 * Compose's root `onPreviewKeyEvent` would see them.
 */
object ShortcutDispatcher {
    private const val CTRL_MASK =
        KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON
    private const val SHIFT_MASK =
        KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON
    private const val ALT_MASK =
        KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_RIGHT_ON
    private const val META_MASK =
        KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or KeyEvent.META_META_RIGHT_ON

    data class Combo(
        val keyCode: Int,
        val ctrl: Boolean,
        val shift: Boolean,
        val alt: Boolean,
    )

    /**
     * Returns the shortcut combo for a key event, or null when the event should
     * be left to the focused view / system.
     *
     * - Only `ACTION_DOWN` is handled (never `ACTION_UP`).
     * - Ctrl+S/P/F/G/W/B, Ctrl+/, Alt+Up/Down, Shift+Alt+Down and Shift+Alt+F do
     *   not auto-repeat. Ctrl+Shift+P, Ctrl+Shift+F, Ctrl+Shift+H, Ctrl+P and
     *   Alt+Shift+Down are likewise single-shot; only line moving (Alt+Up/Down)
     *   repeats while held.
     * - Windows/Meta combinations are never intercepted.
     */
    fun match(keyCode: Int, metaState: Int, action: Int, repeatCount: Int): Combo? {
        if (action != KeyEvent.ACTION_DOWN) return null
        if (metaState and META_MASK != 0) return null
        val ctrl = metaState and CTRL_MASK != 0
        val shift = metaState and SHIFT_MASK != 0
        val alt = metaState and ALT_MASK != 0

        if (ctrl && !alt) {
            if (repeatCount > 0) return null
            val allowed = when (keyCode) {
                KeyEvent.KEYCODE_S -> !shift
                KeyEvent.KEYCODE_P -> true // Ctrl+P / Ctrl+Shift+P
                KeyEvent.KEYCODE_F -> true // Ctrl+F / Ctrl+Shift+F
                KeyEvent.KEYCODE_H -> shift // Ctrl+Shift+H only
                KeyEvent.KEYCODE_G -> !shift
                KeyEvent.KEYCODE_W -> !shift
                KeyEvent.KEYCODE_B -> !shift
                KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_NUMPAD_DIVIDE -> !shift
                else -> false
            }
            return if (allowed) Combo(keyCode, ctrl = true, shift = shift, alt = false) else null
        }

        if (alt && !ctrl) {
            return when (keyCode) {
                KeyEvent.KEYCODE_F -> if (shift && repeatCount == 0) {
                    Combo(keyCode, ctrl = false, shift = true, alt = true)
                } else {
                    null
                }
                KeyEvent.KEYCODE_DPAD_UP -> if (!shift && repeatCount >= 0) {
                    Combo(keyCode, ctrl = false, shift = false, alt = true)
                } else {
                    null
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (!shift || repeatCount == 0) {
                    Combo(keyCode, ctrl = false, shift = shift, alt = true)
                } else {
                    null
                }
                else -> null
            }
        }
        return null
    }
}
