package com.pocketcode.app.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPassPolicyTest {

    @Test
    fun activeAndExpiryRulesFollow24HourWindow() {
        val now = 1_700_000_000_000L
        assertFalse(AdPassPolicy.isActive(0L, now))
        assertFalse(AdPassPolicy.isActive(now, now))
        assertFalse(AdPassPolicy.isActive(now - 1L, now))

        val expiry = AdPassPolicy.grantExpiry(now)
        assertEquals(now + 24L * 60L * 60L * 1000L, expiry)
        assertTrue(AdPassPolicy.isActive(expiry, now))
        assertTrue(AdPassPolicy.isActive(expiry, expiry - 1L))
        assertFalse(AdPassPolicy.isActive(expiry, expiry))
    }

    @Test
    fun remainingLabelFormatsHoursAndMinutesCleanly() {
        val now = 1_000_000_000L
        assertEquals("", AdPassPolicy.remainingLabel(now, now))
        assertEquals("", AdPassPolicy.remainingLabel(now - 5_000L, now))
        assertEquals("1m left", AdPassPolicy.remainingLabel(now + 10_000L, now))
        assertEquals("45m left", AdPassPolicy.remainingLabel(now + 45L * 60_000L, now))
        assertEquals("24h left", AdPassPolicy.remainingLabel(now + AdPassPolicy.PASS_DURATION_MS, now))
        assertEquals("2h 15m left", AdPassPolicy.remainingLabel(now + (2L * 60L + 15L) * 60_000L, now))
    }

    @Test
    fun codeCoinsStartAtTenDeductHalfPerFolderAndGrantTwoPerAd() {
        assertEquals("10.0", CodeCoinPolicy.format(CodeCoinPolicy.INITIAL_TENTHS))
        assertTrue(CodeCoinPolicy.canAffordFolderOpen(CodeCoinPolicy.INITIAL_TENTHS))

        var balance = CodeCoinPolicy.INITIAL_TENTHS
        balance = CodeCoinPolicy.spendForFolderOpen(balance)!!
        assertEquals(95, balance)
        assertEquals("9.5", CodeCoinPolicy.format(balance))

        // Drain the remaining 19 opens to 0.0
        repeat(19) {
            balance = CodeCoinPolicy.spendForFolderOpen(balance)!!
        }
        assertEquals(0, balance)
        assertEquals("0.0", CodeCoinPolicy.format(balance))
        assertFalse(CodeCoinPolicy.canAffordFolderOpen(balance))
        assertEquals(null, CodeCoinPolicy.spendForFolderOpen(balance))

        // Rewarded ad grants +2.0 CodeCoins
        balance = CodeCoinPolicy.addReward(balance)
        assertEquals(20, balance)
        assertEquals("2.0", CodeCoinPolicy.format(balance))
        assertTrue(CodeCoinPolicy.canAffordFolderOpen(balance))
        assertTrue(CodeCoinPolicy.canAffordCreateTemplate(balance))

        // Creating a template costs 1.5 CodeCoins (2.0 -> 0.5)
        balance = CodeCoinPolicy.spendForCreateTemplate(balance)!!
        assertEquals(5, balance)
        assertEquals("0.5", CodeCoinPolicy.format(balance))
        assertTrue(CodeCoinPolicy.canAffordFolderOpen(balance))
        assertFalse(CodeCoinPolicy.canAffordCreateTemplate(balance))
        assertEquals(null, CodeCoinPolicy.spendForCreateTemplate(balance))
    }

    @Test
    fun formatLoadErrorHidesInternalUrlsAndMaps204NoFill() {
        val noFill = AdManager.formatLoadError(
            "GET https://sdk-exchange.startappservice.com/1.5/gethtmlad, status 204, retry",
        )
        assertFalse(noFill.contains("http"))
        assertFalse(noFill.contains("204"))
        assertTrue(noFill.contains("No ads available"))

        val netErr = AdManager.formatLoadError("java.net.UnknownHostException: sdk-exchange.startappservice.com")
        assertFalse(netErr.contains("startappservice"))
        assertTrue(netErr.contains("Private DNS"))

        val unityNoFill = AdManager.formatLoadError("NO_FILL: Unity Ads failed to load for BP_Rewarded_Android")
        assertTrue(unityNoFill.contains("No ads available"))

        val unityTimeout = AdManager.formatLoadError("TIMEOUT: request timed out")
        assertTrue(unityTimeout.contains("Private DNS"))

        val fallback = AdManager.formatLoadError(null)
        assertTrue(fallback.contains("No ads available"))
    }
}
