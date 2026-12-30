package com.pocketcode.app.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import com.pocketcode.app.BuildConfig
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Pure JVM-testable timing rules for the 24-hour Rewarded Pass. */
object AdPassPolicy {
    const val PASS_DURATION_MS: Long = 24L * 60L * 60L * 1000L

    fun isActive(expiresAtMs: Long, nowMs: Long): Boolean = expiresAtMs > nowMs

    fun grantExpiry(nowMs: Long): Long = nowMs + PASS_DURATION_MS

    fun remainingLabel(expiresAtMs: Long, nowMs: Long): String {
        val remMs = (expiresAtMs - nowMs).coerceAtLeast(0L)
        if (remMs == 0L) return ""
        val totalMinutes = (remMs / 60_000L).coerceAtLeast(1L)
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours >= 1L && mins > 0L -> "${hours}h ${mins}m left"
            hours >= 1L -> "${hours}h left"
            else -> "${mins}m left"
        }
    }
}

/**
 * Pure JVM-testable CodeCoins ledger math stored in exact tenths (10 = 1.0 CodeCoin)
 * so balances like 10.0 -> 9.5 -> 9.0 never suffer floating-point drift.
 */
object CodeCoinPolicy {
    const val INITIAL_TENTHS: Int = 100            // 10.0 CodeCoins on first install
    const val OPEN_FOLDER_COST_TENTHS: Int = 5     // 0.5 CodeCoins per folder open
    const val CREATE_TEMPLATE_COST_TENTHS: Int = 15 // 1.5 CodeCoins per template project
    const val REWARD_AD_GRANT_TENTHS: Int = 20     // +2.0 CodeCoins per Rewarded Ad
    const val MAX_TENTHS: Int = 999_990            // 99999.0 ceiling to avoid overflow

    fun canAfford(tenths: Int, costTenths: Int): Boolean = tenths >= costTenths

    fun spend(tenths: Int, costTenths: Int): Int? =
        if (tenths >= costTenths) tenths - costTenths else null

    fun canAffordFolderOpen(tenths: Int): Boolean = canAfford(tenths, OPEN_FOLDER_COST_TENTHS)

    fun spendForFolderOpen(tenths: Int): Int? = spend(tenths, OPEN_FOLDER_COST_TENTHS)

    fun canAffordCreateTemplate(tenths: Int): Boolean = canAfford(tenths, CREATE_TEMPLATE_COST_TENTHS)

    fun spendForCreateTemplate(tenths: Int): Int? = spend(tenths, CREATE_TEMPLATE_COST_TENTHS)

    fun addReward(tenths: Int): Int =
        (tenths.coerceAtLeast(0) + REWARD_AD_GRANT_TENTHS).coerceAtMost(MAX_TENTHS)

    fun format(tenths: Int): String {
        val safe = tenths.coerceAtLeast(0)
        return "${safe / 10}.${safe % 10}"
    }
}

enum class AdPassFeature(val title: String, val description: String) {
    SWING_EXPORT(
        title = "Export Swing Java code",
        description = "Watch 1 short ad to unlock Swing .java export and Wi-Fi QR sharing for 24 hours.",
    ),
    WIFI_SHARE(
        title = "Share Live Preview on Wi-Fi",
        description = "Watch 1 short ad to unlock Wi-Fi QR sharing and Swing .java export for 24 hours.",
    ),
}

data class AdUiState(
    val passExpiresAtMs: Long = 0L,
    val passActive: Boolean = false,
    val passRemainingLabel: String = "",
    val codeCoinsTenths: Int = CodeCoinPolicy.INITIAL_TENTHS,
    val coinPromptOpen: Boolean = false,
    val coinPromptRequiredTenths: Int = 0,
    val coinPromptError: String? = null,
    val interstitialReady: Boolean = false,
    val rewardedReady: Boolean = false,
    val loadingAd: Boolean = false,
    val promptFeature: AdPassFeature? = null,
    val promptError: String? = null,
) {
    val codeCoinsLabel: String get() = CodeCoinPolicy.format(codeCoinsTenths)
}

/**
 * Thin Start.io (StartApp) controller for PocketIDE's placements:
 * 1. Closeable Interstitial before downloading an app update (always falls through if unavailable).
 * 2. Optional Rewarded Video granting a 24-hour pass for Swing Java Export & Wi-Fi QR Share.
 * 3. CodeCoins wallet (10.0 starter, -0.5 per folder open, +2.0 per Rewarded Video).
 */
class AdManager(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initialized = AtomicBoolean(false)
    private val sdkReady = AtomicBoolean(false)

    @Volatile
    private var interstitialAd: StartAppAd? = null
    @Volatile
    private var loadingInterstitial = false

    @Volatile
    private var rewardedAd: StartAppAd? = null
    @Volatile
    private var loadingRewarded = false

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<AdUiState> = _state.asStateFlow()

    private fun readCoinsTenths(): Int {
        if (!prefs.contains(KEY_CODE_COINS_TENTHS)) {
            prefs.edit().putInt(KEY_CODE_COINS_TENTHS, CodeCoinPolicy.INITIAL_TENTHS).apply()
            return CodeCoinPolicy.INITIAL_TENTHS
        }
        return prefs.getInt(KEY_CODE_COINS_TENTHS, CodeCoinPolicy.INITIAL_TENTHS).coerceAtLeast(0)
    }

    private fun buildInitialState(): AdUiState {
        val now = System.currentTimeMillis()
        val exp = prefs.getLong(KEY_PASS_EXPIRES, 0L)
        val active = AdPassPolicy.isActive(exp, now)
        val coins = readCoinsTenths()
        return AdUiState(
            passExpiresAtMs = if (active) exp else 0L,
            passActive = active,
            passRemainingLabel = if (active) AdPassPolicy.remainingLabel(exp, now) else "",
            codeCoinsTenths = coins,
        )
    }

    /** Initializes Start.io SDK lazily without eagerly spinning up background ad WebViews while coding. */
    fun initialize() {
        if (!initialized.compareAndSet(false, true)) {
            refreshPassState()
            return
        }
        val appId = BuildConfig.STARTIO_APP_ID
        if (appId.isBlank()) return
        mainHandler.post {
            runCatching {
                StartAppSDK.initParams(appContext, appId).init()
                StartAppSDK.setTestAdsEnabled(BuildConfig.STARTIO_TEST_ADS)
                sdkReady.set(true)
            }
        }
    }

    fun refreshPassState(): Boolean {
        val now = System.currentTimeMillis()
        val exp = prefs.getLong(KEY_PASS_EXPIRES, 0L)
        val active = AdPassPolicy.isActive(exp, now)
        _state.update {
            it.copy(
                passExpiresAtMs = if (active) exp else 0L,
                passActive = active,
                passRemainingLabel = if (active) AdPassPolicy.remainingLabel(exp, now) else "",
            )
        }
        return active
    }

    fun isPassActive(): Boolean = refreshPassState()

    fun canAffordFolderOpen(): Boolean = CodeCoinPolicy.canAffordFolderOpen(readCoinsTenths())

    fun canAffordCreateTemplate(): Boolean = CodeCoinPolicy.canAffordCreateTemplate(readCoinsTenths())

    @Synchronized
    fun spendFolderOpen(): Boolean = spendCoins(CodeCoinPolicy.OPEN_FOLDER_COST_TENTHS)

    @Synchronized
    fun spendCreateTemplate(): Boolean = spendCoins(CodeCoinPolicy.CREATE_TEMPLATE_COST_TENTHS)

    @Synchronized
    private fun spendCoins(costTenths: Int): Boolean {
        val next = CodeCoinPolicy.spend(readCoinsTenths(), costTenths) ?: return false
        prefs.edit().putInt(KEY_CODE_COINS_TENTHS, next).apply()
        _state.update { it.copy(codeCoinsTenths = next) }
        return true
    }

    @Synchronized
    private fun grantCodeCoinReward(): String {
        val next = CodeCoinPolicy.addReward(readCoinsTenths())
        prefs.edit().putInt(KEY_CODE_COINS_TENTHS, next).apply()
        _state.update {
            it.copy(
                codeCoinsTenths = next,
                coinPromptOpen = false,
                coinPromptRequiredTenths = 0,
                coinPromptError = null,
            )
        }
        return CodeCoinPolicy.format(next)
    }

    fun preloadInterstitial() {
        if (!sdkReady.get() || interstitialAd != null || loadingInterstitial) return
        loadingInterstitial = true
        runCatching {
            val ad = StartAppAd(appContext)
            ad.loadAd(
                StartAppAd.AdMode.AUTOMATIC,
                object : AdEventListener {
                    override fun onReceiveAd(received: Ad) {
                        loadingInterstitial = false
                        interstitialAd = ad
                        _state.update { it.copy(interstitialReady = true) }
                    }

                    override fun onFailedToReceiveAd(failed: Ad?) {
                        loadingInterstitial = false
                        interstitialAd = null
                        _state.update { it.copy(interstitialReady = false) }
                    }
                },
            )
        }.onFailure {
            loadingInterstitial = false
        }
    }

    fun preloadRewarded(onResult: ((StartAppAd?) -> Unit)? = null) {
        if (!sdkReady.get()) {
            onResult?.invoke(null)
            return
        }
        rewardedAd?.let { existing ->
            onResult?.invoke(existing)
            return
        }
        if (loadingRewarded && onResult == null) return
        loadingRewarded = true
        _state.update { it.copy(loadingAd = onResult != null) }
        runCatching {
            val ad = StartAppAd(appContext)
            ad.loadAd(
                StartAppAd.AdMode.REWARDED_VIDEO,
                object : AdEventListener {
                    override fun onReceiveAd(received: Ad) {
                        loadingRewarded = false
                        rewardedAd = ad
                        _state.update { it.copy(rewardedReady = true, loadingAd = false) }
                        onResult?.invoke(ad)
                    }

                    override fun onFailedToReceiveAd(failed: Ad?) {
                        loadingRewarded = false
                        rewardedAd = null
                        _state.update { it.copy(rewardedReady = false, loadingAd = false) }
                        onResult?.invoke(null)
                    }
                },
            )
        }.onFailure {
            loadingRewarded = false
            _state.update { it.copy(loadingAd = false) }
            onResult?.invoke(null)
        }
    }

    /**
     * Shows the Update Download interstitial if ready; otherwise proceeds immediately so users
     * can always download updates even offline or when no ad fill is available.
     */
    fun showUpdateInterstitial(activity: Activity?, onProceed: () -> Unit) {
        val done = AtomicBoolean(false)
        fun proceedOnce() {
            if (done.compareAndSet(false, true)) {
                mainHandler.post { onProceed() }
            }
        }
        val ad = interstitialAd
        if (!sdkReady.get() || activity == null || activity.isFinishing || ad == null) {
            preloadInterstitial()
            proceedOnce()
            return
        }
        interstitialAd = null
        _state.update { it.copy(interstitialReady = false) }
        mainHandler.post {
            val shown = runCatching {
                ad.showAd(
                    object : AdDisplayListener {
                        override fun adHidden(hidden: Ad) {
                            preloadInterstitial()
                            proceedOnce()
                        }

                        override fun adDisplayed(displayed: Ad) = Unit
                        override fun adClicked(clicked: Ad) = Unit

                        override fun adNotDisplayed(notDisplayed: Ad) {
                            preloadInterstitial()
                            proceedOnce()
                        }
                    },
                )
            }.getOrDefault(false)
            if (!shown) {
                preloadInterstitial()
                proceedOnce()
            }
        }
    }

    /** Shows a Rewarded Video ad to grant the 24-hour Feature Pass. */
    fun showRewardedPass(
        activity: Activity?,
        onUnlocked: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        if (isPassActive()) {
            onUnlocked()
            return
        }
        showRewardedVideo(
            activity = activity,
            onReward = { grant24hPass() },
            onAfterEarned = onUnlocked,
            onDismissedWithoutReward = onDismissedWithoutReward,
            onUnavailable = onUnavailable,
        )
    }

    /** Shows a Rewarded Video ad to grant +2.0 CodeCoins. */
    fun showRewardedCoins(
        activity: Activity?,
        onEarned: (String) -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        var newBalance = _state.value.codeCoinsLabel
        showRewardedVideo(
            activity = activity,
            onReward = { newBalance = grantCodeCoinReward() },
            onAfterEarned = { onEarned(newBalance) },
            onDismissedWithoutReward = onDismissedWithoutReward,
            onUnavailable = onUnavailable,
        )
    }

    private fun showRewardedVideo(
        activity: Activity?,
        onReward: () -> Unit,
        onAfterEarned: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        if (!sdkReady.get()) {
            onUnavailable("No ad available right now (you may be offline).")
            return
        }
        if (activity == null || activity.isFinishing) {
            onUnavailable("No active window to show an ad right now.")
            return
        }
        val cached = rewardedAd
        if (cached != null) {
            presentRewarded(cached, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
            return
        }
        val settled = AtomicBoolean(false)
        val timeout = Runnable {
            if (settled.compareAndSet(false, true)) {
                _state.update { it.copy(loadingAd = false) }
                onUnavailable("No ad available right now (you may be offline).")
            }
        }
        mainHandler.postDelayed(timeout, ON_DEMAND_TIMEOUT_MS)
        mainHandler.post {
            preloadRewarded { loaded ->
                mainHandler.removeCallbacks(timeout)
                if (!settled.compareAndSet(false, true)) return@preloadRewarded
                if (loaded != null && !activity.isFinishing) {
                    presentRewarded(loaded, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                } else {
                    onUnavailable("No ad available right now (you may be offline).")
                }
            }
        }
    }

    private fun presentRewarded(
        ad: StartAppAd,
        onReward: () -> Unit,
        onAfterEarned: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        rewardedAd = null
        _state.update { it.copy(rewardedReady = false, loadingAd = false) }
        val earned = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        mainHandler.post {
            ad.setVideoListener {
                if (earned.compareAndSet(false, true)) {
                    onReward()
                }
            }
            val shown = runCatching {
                ad.showAd(
                    object : AdDisplayListener {
                        override fun adHidden(hidden: Ad) {
                            preloadRewarded()
                            if (!finished.compareAndSet(false, true)) return
                            if (earned.get()) onAfterEarned() else onDismissedWithoutReward()
                        }

                        override fun adDisplayed(displayed: Ad) = Unit
                        override fun adClicked(clicked: Ad) = Unit

                        override fun adNotDisplayed(notDisplayed: Ad) {
                            preloadRewarded()
                            if (!finished.compareAndSet(false, true)) return
                            onUnavailable("Couldn't show the ad right now.")
                        }
                    },
                )
            }.getOrDefault(false)
            if (!shown) {
                preloadRewarded()
                if (finished.compareAndSet(false, true)) {
                    onUnavailable("Couldn't show the ad right now.")
                }
            }
        }
    }

    private fun grant24hPass() {
        val now = System.currentTimeMillis()
        val exp = AdPassPolicy.grantExpiry(now)
        prefs.edit().putLong(KEY_PASS_EXPIRES, exp).apply()
        _state.update {
            it.copy(
                passExpiresAtMs = exp,
                passActive = true,
                passRemainingLabel = AdPassPolicy.remainingLabel(exp, now),
                promptFeature = null,
                promptError = null,
            )
        }
    }

    fun openPassPrompt(feature: AdPassFeature) {
        preloadRewarded()
        _state.update { it.copy(promptFeature = feature, promptError = null) }
    }

    fun setPromptError(message: String?) {
        _state.update { it.copy(promptError = message) }
    }

    fun dismissPassPrompt() {
        _state.update { it.copy(promptFeature = null, promptError = null, loadingAd = false) }
    }

    fun openCoinPrompt(requiredTenths: Int = 0) {
        preloadRewarded()
        _state.update {
            it.copy(
                coinPromptOpen = true,
                coinPromptRequiredTenths = requiredTenths,
                coinPromptError = null,
            )
        }
    }

    fun setCoinPromptError(message: String?) {
        _state.update { it.copy(coinPromptError = message) }
    }

    fun dismissCoinPrompt() {
        _state.update {
            it.copy(
                coinPromptOpen = false,
                coinPromptRequiredTenths = 0,
                coinPromptError = null,
                loadingAd = false,
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "pocket_ads"
        private const val KEY_PASS_EXPIRES = "pass_expires_at"
        private const val KEY_CODE_COINS_TENTHS = "code_coins_tenths"
        private const val ON_DEMAND_TIMEOUT_MS = 5_000L
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
