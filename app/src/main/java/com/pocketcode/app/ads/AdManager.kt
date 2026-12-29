package com.pocketcode.app.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.pocketcode.app.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val interstitialReady: Boolean = false,
    val rewardedReady: Boolean = false,
    val loadingAd: Boolean = false,
    val promptFeature: AdPassFeature? = null,
    val promptError: String? = null,
)

/**
 * Thin Google AdMob controller for PocketIDE's two placements:
 * 1. Closeable Interstitial before downloading an app update (always falls through if unavailable).
 * 2. Optional Rewarded Video granting a 24-hour pass for Swing Java Export & Wi-Fi QR Share.
 */
class AdManager(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)

    @Volatile
    private var interstitialAd: InterstitialAd? = null
    @Volatile
    private var rewardedAd: RewardedAd? = null
    @Volatile
    private var loadingInterstitial = false
    @Volatile
    private var loadingRewarded = false

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<AdUiState> = _state.asStateFlow()

    private fun buildInitialState(): AdUiState {
        val now = System.currentTimeMillis()
        val exp = prefs.getLong(KEY_PASS_EXPIRES, 0L)
        val active = AdPassPolicy.isActive(exp, now)
        return AdUiState(
            passExpiresAtMs = if (active) exp else 0L,
            passActive = active,
            passRemainingLabel = if (active) AdPassPolicy.remainingLabel(exp, now) else "",
        )
    }

    /** Initializes AdMob SDK off the main thread, then preloads both ad units on main. */
    fun initialize() {
        if (!initialized.compareAndSet(false, true)) {
            refreshPassState()
            return
        }
        initScope.launch {
            runCatching { MobileAds.initialize(appContext) }
            mainHandler.post {
                preloadInterstitial()
                preloadRewarded()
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

    fun preloadInterstitial() {
        if (interstitialAd != null || loadingInterstitial) return
        loadingInterstitial = true
        val unitId = BuildConfig.ADMOB_INTERSTITIAL_ID
        runCatching {
            InterstitialAd.load(
                appContext,
                unitId,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        loadingInterstitial = false
                        interstitialAd = ad
                        _state.update { it.copy(interstitialReady = true) }
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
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

    fun preloadRewarded(onResult: ((RewardedAd?) -> Unit)? = null) {
        rewardedAd?.let { existing ->
            onResult?.invoke(existing)
            return
        }
        if (loadingRewarded && onResult == null) return
        loadingRewarded = true
        _state.update { it.copy(loadingAd = onResult != null) }
        val unitId = BuildConfig.ADMOB_REWARDED_ID
        runCatching {
            RewardedAd.load(
                appContext,
                unitId,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        loadingRewarded = false
                        rewardedAd = ad
                        _state.update { it.copy(rewardedReady = true, loadingAd = false) }
                        onResult?.invoke(ad)
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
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
        if (activity == null || activity.isFinishing || ad == null) {
            preloadInterstitial()
            proceedOnce()
            return
        }
        interstitialAd = null
        _state.update { it.copy(interstitialReady = false) }
        mainHandler.post {
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    preloadInterstitial()
                    proceedOnce()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    preloadInterstitial()
                    proceedOnce()
                }
            }
            runCatching { ad.show(activity) }.onFailure {
                preloadInterstitial()
                proceedOnce()
            }
        }
    }

    /**
     * Shows a Rewarded Video ad to grant the 24-hour pass. If no ad is cached yet, attempts
     * a quick 5-second load; if offline or unavailable, notifies [onUnavailable] so the UI
     * can offer a graceful offline fallback.
     */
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
        if (activity == null || activity.isFinishing) {
            onUnavailable("No active window to show an ad right now.")
            return
        }
        val cached = rewardedAd
        if (cached != null) {
            presentRewarded(activity, cached, onUnlocked, onDismissedWithoutReward, onUnavailable)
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
                    presentRewarded(activity, loaded, onUnlocked, onDismissedWithoutReward, onUnavailable)
                } else {
                    onUnavailable("No ad available right now (you may be offline).")
                }
            }
        }
    }

    private fun presentRewarded(
        activity: Activity,
        ad: RewardedAd,
        onUnlocked: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        rewardedAd = null
        _state.update { it.copy(rewardedReady = false, loadingAd = false) }
        val earned = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        mainHandler.post {
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    preloadRewarded()
                    if (!finished.compareAndSet(false, true)) return
                    if (earned.get()) onUnlocked() else onDismissedWithoutReward()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    preloadRewarded()
                    if (!finished.compareAndSet(false, true)) return
                    onUnavailable("Couldn't show the ad right now.")
                }
            }
            runCatching {
                ad.show(activity) {
                    earned.set(true)
                    grant24hPass()
                }
            }.onFailure {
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

    companion object {
        private const val PREFS_NAME = "pocket_ads"
        private const val KEY_PASS_EXPIRES = "pass_expires_at"
        private const val ON_DEMAND_TIMEOUT_MS = 5_000L
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
