package com.pocketcode.app.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeCoinPolicyTest {

    @Test
    fun `initial balance and spending follow exact tenths math for folder and template`() {
        assertEquals(100, CodeCoinPolicy.INITIAL_TENTHS)
        assertEquals("10.0", CodeCoinPolicy.format(CodeCoinPolicy.INITIAL_TENTHS))
        assertEquals(5, GatedAction.OPEN_FOLDER.costTenths)
        assertEquals(15, GatedAction.CREATE_TEMPLATE.costTenths)
        assertEquals(2, GatedAction.entries.size)

        val afterFolder = CodeCoinPolicy.spend(100, GatedAction.OPEN_FOLDER.costTenths)
        assertEquals(95, afterFolder)
        assertEquals("9.5", CodeCoinPolicy.format(afterFolder!!))

        val afterTemplate = CodeCoinPolicy.spend(afterFolder, GatedAction.CREATE_TEMPLATE.costTenths)
        assertEquals(80, afterTemplate)
        assertEquals("8.0", CodeCoinPolicy.format(afterTemplate!!))

        assertEquals(0, CodeCoinPolicy.spend(5, GatedAction.OPEN_FOLDER.costTenths))
        assertNull(CodeCoinPolicy.spend(4, GatedAction.OPEN_FOLDER.costTenths))
        assertFalse(CodeCoinPolicy.canAfford(14, GatedAction.CREATE_TEMPLATE.costTenths))
        assertTrue(CodeCoinPolicy.canAfford(15, GatedAction.CREATE_TEMPLATE.costTenths))
    }

    @Test
    fun `reward grants plus 2_0 CodeCoins and clamps at max ceiling`() {
        assertEquals(120, CodeCoinPolicy.addReward(100))
        assertEquals("12.0", CodeCoinPolicy.format(CodeCoinPolicy.addReward(100)))
        assertEquals(CodeCoinPolicy.MAX_TENTHS, CodeCoinPolicy.addReward(CodeCoinPolicy.MAX_TENTHS - 5))
        assertEquals(CodeCoinPolicy.REWARD_AD_TENTHS, CodeCoinPolicy.addReward(-10))
    }

    @Test
    fun `light 10s anti-spam cooldown expires cleanly with no daily ad cap`() {
        val t0 = 1_700_000_000_000L
        assertEquals(0L, CodeCoinPolicy.adCooldownRemainingSec(0L, t0))
        assertEquals(10L, CodeCoinPolicy.adCooldownRemainingSec(t0, t0))
        assertEquals(4L, CodeCoinPolicy.adCooldownRemainingSec(t0, t0 + 6_500L))
        assertEquals(0L, CodeCoinPolicy.adCooldownRemainingSec(t0, t0 + 10_000L))
    }

    @Test
    fun `no-fill backoff escalates 10s to 20s to 40s and caps`() {
        assertEquals(0L, CodeCoinPolicy.noFillBackoffMs(0))
        assertEquals(10_000L, CodeCoinPolicy.noFillBackoffMs(1))
        assertEquals(20_000L, CodeCoinPolicy.noFillBackoffMs(2))
        assertEquals(40_000L, CodeCoinPolicy.noFillBackoffMs(3))
        assertEquals(40_000L, CodeCoinPolicy.noFillBackoffMs(10))
    }
}
