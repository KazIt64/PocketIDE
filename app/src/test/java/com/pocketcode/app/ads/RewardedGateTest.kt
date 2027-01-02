package com.pocketcode.app.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardedGateTest {

    @Test
    fun cooldownBlocksWithinSixtySecondsAndAllowsAfter() {
        val base = 1_700_000_000_000L
        assertEquals(RewardedGate.CheckResult.Allowed, RewardedGate.check(emptyList(), base))

        val history = RewardedGate.record(emptyList(), base)

        val immediate = RewardedGate.check(history, base)
        assertTrue(immediate is RewardedGate.CheckResult.Cooldown)
        assertEquals(60L, (immediate as RewardedGate.CheckResult.Cooldown).remainingSeconds)
        assertEquals("Please wait 60 seconds", immediate.message)

        val mid = RewardedGate.check(history, base + 15_000L)
        assertTrue(mid is RewardedGate.CheckResult.Cooldown)
        assertEquals(45L, (mid as RewardedGate.CheckResult.Cooldown).remainingSeconds)
        assertEquals("Please wait 45 seconds", mid.message)

        val nearEnd = RewardedGate.check(history, base + 59_500L)
        assertTrue(nearEnd is RewardedGate.CheckResult.Cooldown)
        assertEquals(1L, (nearEnd as RewardedGate.CheckResult.Cooldown).remainingSeconds)
        assertEquals("Please wait 1 seconds", nearEnd.message)

        assertEquals(
            RewardedGate.CheckResult.Allowed,
            RewardedGate.check(history, base + RewardedGate.COOLDOWN_MS),
        )
    }

    @Test
    fun dailyLimitBlocksAfterTenRewardedAdsWithin24Hours() {
        val base = 1_700_000_000_000L
        var history = emptyList<Long>()
        val spacing = 120_000L // 2 minutes apart so cooldown is never active

        repeat(RewardedGate.MAX_PER_24H) { index ->
            val now = base + index * spacing
            assertEquals(RewardedGate.CheckResult.Allowed, RewardedGate.check(history, now))
            history = RewardedGate.record(history, now)
        }

        val afterCooldown = base + RewardedGate.MAX_PER_24H * spacing
        val blocked = RewardedGate.check(history, afterCooldown)
        assertEquals(RewardedGate.CheckResult.DailyLimit, blocked)
        assertEquals("Daily limit reached", (blocked as RewardedGate.CheckResult.DailyLimit).message)
    }

    @Test
    fun dailyLimitResetsAfterRolling24Hours() {
        val base = 1_700_000_000_000L
        var history = emptyList<Long>()
        val spacing = 120_000L

        repeat(RewardedGate.MAX_PER_24H) { index ->
            history = RewardedGate.record(history, base + index * spacing)
        }

        // 1 ms before the oldest timestamp ages out of the 24-hour window -> still blocked.
        val justBeforeReset = base + RewardedGate.WINDOW_MS - 1L
        assertEquals(RewardedGate.CheckResult.DailyLimit, RewardedGate.check(history, justBeforeReset))

        // At exactly oldest + 24h -> oldest entry drops out, allowing a new rewarded ad.
        val atReset = base + RewardedGate.WINDOW_MS
        assertEquals(RewardedGate.CheckResult.Allowed, RewardedGate.check(history, atReset))

        val nextHistory = RewardedGate.record(history, atReset)
        assertEquals(RewardedGate.MAX_PER_24H, nextHistory.size)
    }

    @Test
    fun timestampSerializationRoundTripsAndIgnoresBadTokens() {
        val input = listOf(1_700_000_000_000L, 1_700_000_120_000L)
        val encoded = RewardedGate.formatTimestamps(input)
        assertEquals(input, RewardedGate.parseTimestamps(encoded))
        assertEquals(emptyList<Long>(), RewardedGate.parseTimestamps(null))
        assertEquals(emptyList<Long>(), RewardedGate.parseTimestamps("   "))
        assertEquals(listOf(42L, 99L), RewardedGate.parseTimestamps("42, bad, , 99"))
    }
}
