package com.pocketcode.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomThemeConfigTest {

    @Test
    fun parseAndNormalizeHexHandlesValidAndInvalidInputs() {
        assertEquals(0xFF60A5FA.toInt(), CustomThemeLogic.parseHexArgb("#60a5fa"))
        assertEquals(0xFF60A5FA.toInt(), CustomThemeLogic.parseHexArgb("60A5FA"))
        assertEquals("#60A5FA", CustomThemeLogic.normalizeHex(" 60a5fa "))
        assertNull(CustomThemeLogic.parseHexArgb("#123"))
        assertNull(CustomThemeLogic.parseHexArgb("not-hex"))
        assertEquals("", CustomThemeLogic.normalizeHex("zzzzzz"))
    }

    @Test
    fun contrastingInkEnsuresReadableForegroundOnLightAndDarkColors() {
        // Bright amber / cyan / white -> dark ink
        assertEquals(0xFF0F172A.toInt(), CustomThemeLogic.contrastingInk(0xFFF59E0B.toInt()))
        assertEquals(0xFF0F172A.toInt(), CustomThemeLogic.contrastingInk(0xFF60A5FA.toInt()))
        assertEquals(0xFF0F172A.toInt(), CustomThemeLogic.contrastingInk(0xFFFFFFFF.toInt()))
        // Deep cobalt / dark violet / black -> white ink
        assertEquals(0xFFFFFFFF.toInt(), CustomThemeLogic.contrastingInk(0xFF2563EB.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), CustomThemeLogic.contrastingInk(0xFF14161B.toInt()))
    }

    @Test
    fun allPresetsContainValidHexValuesAndRoundTripSlots() {
        for (preset in CustomThemeLogic.PRESETS) {
            for (slot in ThemeColorSlot.entries) {
                val hex = CustomThemeLogic.slotValue(preset.config, slot)
                if (hex.isNotEmpty()) {
                    assertEquals(hex.uppercase(), CustomThemeLogic.normalizeHex(hex))
                }
            }
        }
        val base = CustomThemeConfig()
        assertFalse(base.hasOverrides)
        val edited = CustomThemeLogic.withSlot(base, ThemeColorSlot.ACCENT, "ff00aa")
        assertTrue(edited.hasOverrides)
        assertEquals("custom", edited.presetId)
        assertEquals("#FF00AA", edited.accentHex)
    }
}
