package com.pocketcode.app.ads

/** Only opening a folder and creating a project from a template spend CodeCoins. */
enum class GatedAction(val costTenths: Int, val label: String) {
    OPEN_FOLDER(5, "Open folder"),
    CREATE_TEMPLATE(15, "Create project from template"),
}

/** What a completed rewarded ad unlocks. */
enum class RewardGoal {
    COINS,
    FREE_PASS_12H,
}

/**
 * Pure JVM-testable CodeCoins ledger stored in exact tenths (10 = 1.0 CodeCoin)
 * so balances like 10.0 -> 9.5 -> 8.0 never suffer floating-point drift.
 */
object CodeCoinPolicy {
    const val INITIAL_TENTHS: Int = 100         // 10.0 CodeCoins on first install
    const val REWARD_AD_TENTHS: Int = 20        // +2.0 CodeCoins per completed rewarded ad
    const val FREE_PASS_ADS_REQUIRED: Int = 2   // 2 completed ads unlock 12h no-cost CodeCoins
    const val FREE_PASS_DURATION_MS: Long = 12L * 60L * 60L * 1000L
    const val FREE_PASS_REUSE_COOLDOWN_MS: Long = 5L * 60L * 60L * 1000L
    const val AD_COOLDOWN_MS: Long = 60_000L    // 60s cooldown between rewarded ads, no daily cap
    const val MAX_TENTHS: Int = 999_990         // 99999.0 ceiling

    private val NO_FILL_BACKOFF_MS = longArrayOf(10_000L, 20_000L, 40_000L)

    fun canAfford(tenths: Int, costTenths: Int): Boolean = tenths >= costTenths && costTenths >= 0

    fun spend(tenths: Int, costTenths: Int): Int? =
        if (canAfford(tenths, costTenths)) tenths - costTenths else null

    fun addReward(tenths: Int): Int =
        (tenths.coerceAtLeast(0).toLong() + REWARD_AD_TENTHS.toLong())
            .coerceAtMost(MAX_TENTHS.toLong())
            .toInt()

    fun format(tenths: Int): String {
        val safe = tenths.coerceAtLeast(0)
        return "${safe / 10}.${safe % 10}"
    }

    fun isFreePassActive(expiresAtMs: Long, nowMs: Long): Boolean = expiresAtMs > nowMs

    fun grantFreePassExpiry(nowMs: Long): Long = nowMs + FREE_PASS_DURATION_MS

    fun isFreePassOnCooldown(expiresAtMs: Long, nowMs: Long): Boolean =
        expiresAtMs > 0L && nowMs >= expiresAtMs && nowMs < expiresAtMs + FREE_PASS_REUSE_COOLDOWN_MS

    fun freePassRemainingLabel(expiresAtMs: Long, nowMs: Long): String =
        formatDurationLabel((expiresAtMs - nowMs).coerceAtLeast(0L))

    fun freePassCooldownRemainingLabel(expiresAtMs: Long, nowMs: Long): String {
        if (!isFreePassOnCooldown(expiresAtMs, nowMs)) return ""
        return formatDurationLabel((expiresAtMs + FREE_PASS_REUSE_COOLDOWN_MS - nowMs).coerceAtLeast(0L))
    }

    private fun formatDurationLabel(remMs: Long): String {
        if (remMs <= 0L) return ""
        val totalMinutes = (remMs / 60_000L).coerceAtLeast(1L)
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours >= 1L && mins > 0L -> "${hours}h ${mins}m"
            hours >= 1L -> "${hours}h"
            else -> "${mins}m"
        }
    }

    fun adCooldownRemainingSec(lastAdCompletedAtMs: Long, nowMs: Long): Long {
        if (lastAdCompletedAtMs <= 0L) return 0L
        val elapsed = nowMs - lastAdCompletedAtMs
        if (elapsed < 0L || elapsed >= AD_COOLDOWN_MS) return 0L
        return ((AD_COOLDOWN_MS - elapsed) + 999L) / 1000L
    }

    fun noFillBackoffMs(consecutiveFailures: Int): Long {
        if (consecutiveFailures <= 0) return 0L
        val idx = (consecutiveFailures - 1).coerceIn(0, NO_FILL_BACKOFF_MS.lastIndex)
        return NO_FILL_BACKOFF_MS[idx]
    }
}

data class CodeCoinsUiState(
    val balanceTenths: Int = CodeCoinPolicy.INITIAL_TENTHS,
    val freePassActive: Boolean = false,
    val freePassRemainingLabel: String = "",
    val freePassCooldownLabel: String = "",
    val freePassAdProgress: Int = 0,
    val adsConfigured: Boolean = false,
    val adReady: Boolean = false,
    val loadingAd: Boolean = false,
    val showingAd: Boolean = false,
    val cooldownRemainingSec: Long = 0L,
    val statusMessage: String? = null,
) {
    val balanceLabel: String get() = CodeCoinPolicy.format(balanceTenths)
    val freePassOnCooldown: Boolean get() = freePassCooldownLabel.isNotEmpty()
}
