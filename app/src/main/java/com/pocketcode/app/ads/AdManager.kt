package com.pocketcode.app.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pocketcode.app.BuildConfig
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAd
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAdListener
import com.unity3d.mediation.rewarded.LevelPlayReward
import com.unity3d.mediation.rewarded.LevelPlayRewardedAd
import com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener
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
 * Ad waterfall controller (Start.io primary + Unity LevelPlay fallback) for PocketIDE:
 * 1. Closeable Interstitial before downloading an app update (always falls through if unavailable).
 * 2. Optional Rewarded Video granting a 24-hour pass for Swing Java Export & Wi-Fi QR Share.
 * 3. CodeCoins wallet (10.0 starter, -0.5 per folder open, -1.5 per template, +2.0 per Rewarded Ad).
 */
class AdManager(private val appContext: Context) {

    private class ActiveLevelPlayShow(
        val isRewarded: Boolean,
        val onReward: () -> Unit,
        val onAfterEarned: () -> Unit,
        val onDismissedWithoutReward: () -> Unit,
        val onUnavailable: (String) -> Unit,
    ) {
        val earned = AtomicBoolean(false)
        val displayed = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initializing = AtomicBoolean(false)
    private val sdkReady = AtomicBoolean(false)
    private val lpInitializing = AtomicBoolean(false)
    private val lpReady = AtomicBoolean(false)

    @Volatile
    private var interstitialAd: StartAppAd? = null
    @Volatile
    private var loadingInterstitial = false

    private var rewardedAd: StartAppAd? = null
    private var rewardedAdIsVideo: Boolean = true
    private var loadingRewarded: Boolean = false
    private val rewardedWaiters = mutableListOf<(StartAppAd?, Boolean, String?) -> Unit>()
    private val initWaiters = mutableListOf<(Boolean) -> Unit>()

    private var lpRewardedAd: LevelPlayRewardedAd? = null
    private var lpInterstitialAd: LevelPlayInterstitialAd? = null
    private var loadingLevelPlay: Boolean = false
    private val lpWaiters = mutableListOf<(Boolean, Boolean, String?) -> Unit>()
    private val lpInitWaiters = mutableListOf<(Boolean) -> Unit>()
    private var activeLpShow: ActiveLevelPlayShow? = null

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

    /** Initializes Start.io and Unity LevelPlay SDKs lazily without eagerly spinning up ad WebViews while coding. */
    fun initialize() {
        refreshPassState()
        initStartIo()
        initLevelPlay()
    }

    private fun initStartIo() {
        if (sdkReady.get()) return
        val appId = BuildConfig.STARTIO_APP_ID
        if (appId.isBlank()) return
        if (!initializing.compareAndSet(false, true)) return
        val runInit = {
            runCatching {
                StartAppSDK.initParams(appContext, appId)
                    .setCallback { mainHandler.post { onSdkInitialized() } }
                    .init()
                StartAppSDK.setTestAdsEnabled(BuildConfig.STARTIO_TEST_ADS)
                // Offline/slow fallback so ad callers never hang waiting for init metadata.
                mainHandler.postDelayed({ onSdkInitialized() }, INIT_CALLBACK_FALLBACK_MS)
            }.onFailure { err ->
                Log.w(TAG, "Start.io init failed", err)
                initializing.set(false)
                flushInitWaiters(ready = false)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runInit()
        } else {
            mainHandler.post { runInit() }
        }
    }

    private fun initLevelPlay() {
        if (lpReady.get()) return
        val appKey = BuildConfig.LEVELPLAY_APP_KEY
        if (appKey.isBlank()) return
        if (!lpInitializing.compareAndSet(false, true)) return
        val runInit = {
            runCatching {
                val request = LevelPlayInitRequest.Builder(appKey).build()
                LevelPlay.init(
                    appContext,
                    request,
                    object : LevelPlayInitListener {
                        override fun onInitSuccess(configuration: LevelPlayConfiguration) {
                            Log.i(TAG, "LevelPlay initialized")
                            mainHandler.post { onLevelPlayInitialized() }
                        }

                        override fun onInitFailed(error: LevelPlayInitError) {
                            Log.w(TAG, "LevelPlay init failed (${error.errorCode}): ${error.errorMessage}")
                            mainHandler.post {
                                lpInitializing.set(false)
                                flushLpInitWaiters(ready = false)
                            }
                        }
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "LevelPlay init threw", err)
                lpInitializing.set(false)
                flushLpInitWaiters(ready = false)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runInit()
        } else {
            mainHandler.post { runInit() }
        }
    }

    private fun onSdkInitialized() {
        if (sdkReady.compareAndSet(false, true)) {
            flushInitWaiters(ready = true)
        }
    }

    private fun flushInitWaiters(ready: Boolean) {
        val waiters = initWaiters.toList()
        initWaiters.clear()
        waiters.forEach { it(ready) }
    }

    private fun onLevelPlayInitialized() {
        if (lpReady.compareAndSet(false, true)) {
            setupLevelPlayAdUnits()
            flushLpInitWaiters(ready = true)
        }
    }

    private fun flushLpInitWaiters(ready: Boolean) {
        val waiters = lpInitWaiters.toList()
        lpInitWaiters.clear()
        waiters.forEach { it(ready) }
    }

    private fun setupLevelPlayAdUnits() {
        val rewarded = LevelPlayRewardedAd(LEVELPLAY_REWARDED_AD_UNIT)
        rewarded.setListener(
            object : LevelPlayRewardedAdListener {
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) {
                    Log.i(TAG, "LevelPlay rewarded loaded (${adInfo.adNetwork})")
                    mainHandler.post {
                        loadingLevelPlay = false
                        _state.update { it.copy(rewardedReady = true, loadingAd = false) }
                        val waiters = lpWaiters.toList()
                        lpWaiters.clear()
                        waiters.forEach { it(true, true, null) }
                    }
                }

                override fun onAdLoadFailed(error: LevelPlayAdError) {
                    val reason = "${error.errorCode}: ${error.errorMessage}"
                    Log.w(TAG, "LevelPlay rewarded load failed: $reason")
                    mainHandler.post {
                        // Fall back to LevelPlay interstitial ad unit when rewarded has no fill.
                        val inter = lpInterstitialAd
                        if (inter != null) {
                            runCatching { inter.loadAd() }.onFailure { err ->
                                finishLevelPlayLoadFailed(err.message ?: reason)
                            }
                        } else {
                            finishLevelPlayLoadFailed(reason)
                        }
                    }
                }

                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) {
                    activeLpShow?.displayed?.set(true)
                }

                override fun onAdRewarded(reward: LevelPlayReward, adInfo: LevelPlayAdInfo) {
                    val show = activeLpShow ?: return
                    if (show.earned.compareAndSet(false, true)) {
                        mainHandler.post { show.onReward() }
                    }
                }

                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) {
                    Log.w(TAG, "LevelPlay rewarded display failed (${error.errorCode}): ${error.errorMessage}")
                    mainHandler.post {
                        val show = activeLpShow
                        activeLpShow = null
                        preloadRewarded()
                        if (show != null && show.finished.compareAndSet(false, true)) {
                            show.onUnavailable("Couldn't show the ad right now.")
                        }
                    }
                }

                override fun onAdClosed(adInfo: LevelPlayAdInfo) {
                    mainHandler.post {
                        val show = activeLpShow
                        activeLpShow = null
                        preloadRewarded()
                        if (show != null && show.finished.compareAndSet(false, true)) {
                            if (show.earned.get()) show.onAfterEarned() else show.onDismissedWithoutReward()
                        }
                    }
                }
            },
        )
        lpRewardedAd = rewarded

        val interstitial = LevelPlayInterstitialAd(LEVELPLAY_INTERSTITIAL_AD_UNIT)
        interstitial.setListener(
            object : LevelPlayInterstitialAdListener {
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) {
                    Log.i(TAG, "LevelPlay interstitial loaded (${adInfo.adNetwork})")
                    mainHandler.post {
                        loadingLevelPlay = false
                        _state.update { it.copy(rewardedReady = true, loadingAd = false) }
                        val waiters = lpWaiters.toList()
                        lpWaiters.clear()
                        waiters.forEach { it(false, true, null) }
                    }
                }

                override fun onAdLoadFailed(error: LevelPlayAdError) {
                    val reason = "${error.errorCode}: ${error.errorMessage}"
                    Log.w(TAG, "LevelPlay interstitial load failed: $reason")
                    mainHandler.post { finishLevelPlayLoadFailed(reason) }
                }

                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) {
                    activeLpShow?.displayed?.set(true)
                }

                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) {
                    Log.w(TAG, "LevelPlay interstitial display failed (${error.errorCode}): ${error.errorMessage}")
                    mainHandler.post {
                        val show = activeLpShow
                        activeLpShow = null
                        preloadRewarded()
                        if (show != null && show.finished.compareAndSet(false, true)) {
                            show.onUnavailable("Couldn't show the ad right now.")
                        }
                    }
                }

                override fun onAdClosed(adInfo: LevelPlayAdInfo) {
                    mainHandler.post {
                        val show = activeLpShow
                        activeLpShow = null
                        preloadRewarded()
                        if (show != null && show.finished.compareAndSet(false, true)) {
                            if (show.displayed.get() && show.earned.compareAndSet(false, true)) {
                                show.onReward()
                            }
                            if (show.earned.get()) show.onAfterEarned() else show.onDismissedWithoutReward()
                        }
                    }
                }
            },
        )
        lpInterstitialAd = interstitial
    }

    private fun finishLevelPlayLoadFailed(reason: String?) {
        loadingLevelPlay = false
        val anyReady = rewardedAd != null || isLevelPlayReady()
        _state.update { it.copy(rewardedReady = anyReady, loadingAd = false) }
        val waiters = lpWaiters.toList()
        lpWaiters.clear()
        waiters.forEach { it(false, false, reason) }
    }

    private fun isLevelPlayReady(): Boolean =
        lpRewardedAd?.isAdReady() == true || lpInterstitialAd?.isAdReady() == true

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

    fun preloadRewarded(
        adContext: Context = appContext,
        onResult: ((StartAppAd?, Boolean, String?) -> Unit)? = null,
    ) {
        val runOnMain: () -> Unit = {
            if (BuildConfig.STARTIO_APP_ID.isBlank()) {
                if (onResult != null) {
                    onResult(null, false, null)
                } else {
                    preloadLevelPlay()
                }
            } else if (!sdkReady.get()) {
                if (onResult != null) {
                    _state.update { it.copy(loadingAd = true) }
                }
                initWaiters += { ready ->
                    if (ready) {
                        preloadRewarded(adContext, onResult)
                    } else {
                        if (onResult != null) {
                            onResult(null, false, null)
                        } else {
                            preloadLevelPlay()
                        }
                    }
                }
                initStartIo()
            } else {
                val existing = rewardedAd
                if (existing != null) {
                    onResult?.invoke(existing, rewardedAdIsVideo, null)
                } else {
                    if (onResult != null) {
                        rewardedWaiters += onResult
                        _state.update { it.copy(loadingAd = true) }
                    }
                    if (!loadingRewarded) {
                        loadingRewarded = true
                        loadRewardedFromChain(adContext, modeIndex = 0)
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runOnMain()
        } else {
            mainHandler.post { runOnMain() }
        }
    }

    private fun loadRewardedFromChain(adContext: Context, modeIndex: Int) {
        val mode = REWARDED_FALLBACK_CHAIN[modeIndex]
        runCatching {
            val ad = StartAppAd(adContext)
            ad.loadAd(
                mode,
                object : AdEventListener {
                    override fun onReceiveAd(received: Ad) {
                        mainHandler.post {
                            loadingRewarded = false
                            rewardedAd = ad
                            rewardedAdIsVideo = (mode == StartAppAd.AdMode.REWARDED_VIDEO)
                            _state.update { it.copy(rewardedReady = true, loadingAd = false) }
                            val waiters = rewardedWaiters.toList()
                            rewardedWaiters.clear()
                            waiters.forEach { it(ad, rewardedAdIsVideo, null) }
                        }
                    }

                    override fun onFailedToReceiveAd(failed: Ad?) {
                        val reason = failed?.errorMessage
                        Log.w(TAG, "loadAd($mode) failed: $reason")
                        mainHandler.post {
                            val nextIndex = modeIndex + 1
                            if (nextIndex < REWARDED_FALLBACK_CHAIN.size) {
                                // Try the next Start.io demand pool (REWARDED_VIDEO -> VIDEO -> AUTOMATIC).
                                loadRewardedFromChain(adContext, nextIndex)
                                return@post
                            }
                            loadingRewarded = false
                            rewardedAd = null
                            val waiters = rewardedWaiters.toList()
                            rewardedWaiters.clear()
                            if (waiters.isEmpty()) {
                                _state.update { it.copy(rewardedReady = isLevelPlayReady(), loadingAd = false) }
                                // Pre-warm LevelPlay in the background so the next Watch Ad tap opens instantly.
                                preloadLevelPlay()
                            } else {
                                waiters.forEach { it(null, false, reason) }
                            }
                        }
                    }
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "loadAd($mode) threw", err)
            mainHandler.post {
                loadingRewarded = false
                val waiters = rewardedWaiters.toList()
                rewardedWaiters.clear()
                if (waiters.isEmpty()) {
                    _state.update { it.copy(loadingAd = false) }
                    preloadLevelPlay()
                } else {
                    waiters.forEach { it(null, false, err.message) }
                }
            }
        }
    }

    private fun preloadLevelPlay(onResult: ((Boolean, Boolean, String?) -> Unit)? = null) {
        val runOnMain: () -> Unit = {
            if (BuildConfig.LEVELPLAY_APP_KEY.isBlank()) {
                onResult?.invoke(false, false, null)
            } else if (!lpReady.get()) {
                if (onResult != null) {
                    _state.update { it.copy(loadingAd = true) }
                }
                lpInitWaiters += { ready ->
                    if (ready) {
                        preloadLevelPlay(onResult)
                    } else if (onResult != null) {
                        _state.update { it.copy(loadingAd = false) }
                        onResult(false, false, null)
                    }
                }
                initLevelPlay()
            } else if (lpRewardedAd?.isAdReady() == true) {
                onResult?.invoke(true, true, null)
            } else if (lpInterstitialAd?.isAdReady() == true) {
                onResult?.invoke(false, true, null)
            } else {
                if (onResult != null) {
                    lpWaiters += onResult
                    _state.update { it.copy(loadingAd = true) }
                }
                if (!loadingLevelPlay) {
                    loadingLevelPlay = true
                    val rewarded = lpRewardedAd
                    if (rewarded != null) {
                        runCatching { rewarded.loadAd() }.onFailure { err ->
                            Log.w(TAG, "LevelPlay rewarded load threw", err)
                            finishLevelPlayLoadFailed(err.message)
                        }
                    } else {
                        finishLevelPlayLoadFailed("LevelPlay ad unit not initialized")
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runOnMain()
        } else {
            mainHandler.post { runOnMain() }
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
        if (activity == null || activity.isFinishing) {
            onUnavailable("No active window to show an ad right now.")
            return
        }
        mainHandler.post {
            if (BuildConfig.STARTIO_APP_ID.isBlank() && BuildConfig.LEVELPLAY_APP_KEY.isBlank()) {
                onUnavailable("Ads are unavailable in this build.")
                return@post
            }
            val cachedStartIo = rewardedAd
            if (cachedStartIo != null) {
                presentRewarded(cachedStartIo, rewardedAdIsVideo, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            if (lpRewardedAd?.isAdReady() == true) {
                presentLevelPlayAd(activity, isRewarded = true, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            if (lpInterstitialAd?.isAdReady() == true) {
                presentLevelPlayAd(activity, isRewarded = false, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            val settled = AtomicBoolean(false)
            val timeout = Runnable {
                if (settled.compareAndSet(false, true)) {
                    loadingRewarded = false
                    loadingLevelPlay = false
                    rewardedWaiters.clear()
                    lpWaiters.clear()
                    _state.update { it.copy(loadingAd = false) }
                    onUnavailable("Ad timed out while loading. Check your connection or Private DNS/ad blocker and try again.")
                }
            }
            mainHandler.postDelayed(timeout, ON_DEMAND_TIMEOUT_MS)
            // Waterfall: try Start.io first, then automatically fall back to Unity LevelPlay on no-fill.
            preloadRewarded(adContext = activity) { loaded, isVideo, startIoReason ->
                if (settled.get()) return@preloadRewarded
                if (loaded != null && !activity.isFinishing) {
                    mainHandler.removeCallbacks(timeout)
                    if (settled.compareAndSet(false, true)) {
                        presentRewarded(loaded, isVideo, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                    }
                    return@preloadRewarded
                }
                if (BuildConfig.LEVELPLAY_APP_KEY.isBlank()) {
                    mainHandler.removeCallbacks(timeout)
                    if (settled.compareAndSet(false, true)) {
                        _state.update { it.copy(loadingAd = false) }
                        onUnavailable(formatLoadError(startIoReason))
                    }
                    return@preloadRewarded
                }
                preloadLevelPlay { isRewarded, lpLoaded, lpReason ->
                    mainHandler.removeCallbacks(timeout)
                    if (!settled.compareAndSet(false, true)) return@preloadLevelPlay
                    if (lpLoaded && !activity.isFinishing) {
                        presentLevelPlayAd(activity, isRewarded, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                    } else {
                        _state.update { it.copy(loadingAd = false) }
                        onUnavailable(formatLoadError(lpReason ?: startIoReason))
                    }
                }
            }
        }
    }

    private fun presentLevelPlayAd(
        activity: Activity,
        isRewarded: Boolean,
        onReward: () -> Unit,
        onAfterEarned: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        _state.update { it.copy(rewardedReady = rewardedAd != null, loadingAd = false) }
        val show = ActiveLevelPlayShow(
            isRewarded = isRewarded,
            onReward = onReward,
            onAfterEarned = onAfterEarned,
            onDismissedWithoutReward = onDismissedWithoutReward,
            onUnavailable = onUnavailable,
        )
        activeLpShow = show
        mainHandler.post {
            val result = runCatching {
                if (isRewarded) {
                    val ad = lpRewardedAd ?: error("LevelPlay rewarded ad missing")
                    if (!ad.isAdReady()) error("LevelPlay rewarded ad not ready")
                    ad.showAd(activity)
                } else {
                    val ad = lpInterstitialAd ?: error("LevelPlay interstitial ad missing")
                    if (!ad.isAdReady()) error("LevelPlay interstitial ad not ready")
                    ad.showAd(activity)
                }
            }
            result.onFailure { err ->
                Log.w(TAG, "LevelPlay show(isRewarded=$isRewarded) threw", err)
                activeLpShow = null
                preloadRewarded()
                if (show.finished.compareAndSet(false, true)) {
                    onUnavailable("Couldn't show the ad right now.")
                }
            }
        }
    }

    private fun presentRewarded(
        ad: StartAppAd,
        isRewardedVideo: Boolean,
        onReward: () -> Unit,
        onAfterEarned: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        rewardedAd = null
        _state.update { it.copy(rewardedReady = false, loadingAd = false) }
        val earned = AtomicBoolean(false)
        val displayed = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        mainHandler.post {
            if (isRewardedVideo) {
                ad.setVideoListener {
                    if (earned.compareAndSet(false, true)) {
                        onReward()
                    }
                }
            }
            val shown = runCatching {
                ad.showAd(
                    object : AdDisplayListener {
                        override fun adHidden(hidden: Ad) {
                            preloadRewarded()
                            if (!finished.compareAndSet(false, true)) return
                            if (!isRewardedVideo && displayed.get() && earned.compareAndSet(false, true)) {
                                onReward()
                            }
                            if (earned.get()) onAfterEarned() else onDismissedWithoutReward()
                        }

                        override fun adDisplayed(displayedAd: Ad) {
                            displayed.set(true)
                        }

                        override fun adClicked(clicked: Ad) = Unit

                        override fun adNotDisplayed(notDisplayed: Ad) {
                            Log.w(TAG, "adNotDisplayed: ${notDisplayed.errorMessage}")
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
        private const val TAG = "AdManager"
        private const val PREFS_NAME = "pocket_ads"
        private const val KEY_PASS_EXPIRES = "pass_expires_at"
        private const val KEY_CODE_COINS_TENTHS = "code_coins_tenths"
        private const val INIT_CALLBACK_FALLBACK_MS = 1_500L
        private const val ON_DEMAND_TIMEOUT_MS = 20_000L
        private const val LEVELPLAY_REWARDED_AD_UNIT = "jw1lk68gw93qtmmj"
        private const val LEVELPLAY_INTERSTITIAL_AD_UNIT = "pwsbi9bvqajh49dq"
        private val REWARDED_FALLBACK_CHAIN = listOf(
            StartAppAd.AdMode.REWARDED_VIDEO,
            StartAppAd.AdMode.VIDEO,
            StartAppAd.AdMode.AUTOMATIC,
        )

        /** Maps raw Start.io / LevelPlay error strings into user-friendly copy without exposing internal URLs. */
        fun formatLoadError(reason: String?): String {
            val clean = reason?.trim().orEmpty()
            return when {
                clean.contains("status 204", ignoreCase = true) ||
                    (clean.contains("204", ignoreCase = true) && clean.contains("startapp", ignoreCase = true)) ||
                    clean.contains("Empty Response", ignoreCase = true) ||
                    clean.contains("NO_FILL", ignoreCase = true) ||
                    clean.contains("No fill", ignoreCase = true) ||
                    clean.contains("509", ignoreCase = true) ->
                    "No ads available right now. Please try again in a minute."
                clean.contains("UnknownHost", ignoreCase = true) ||
                    clean.contains("ConnectException", ignoreCase = true) ||
                    clean.contains("SocketTimeout", ignoreCase = true) ||
                    clean.contains("TIMEOUT", ignoreCase = true) ||
                    clean.contains("NO_INTERNET", ignoreCase = true) ||
                    clean.contains("SSL", ignoreCase = true) ||
                    clean.contains("network", ignoreCase = true) ->
                    "Couldn't reach the ad server. Check your internet connection or Private DNS/ad blocker."
                else ->
                    "No ads available right now. Check your connection or try again in a minute."
            }
        }
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
