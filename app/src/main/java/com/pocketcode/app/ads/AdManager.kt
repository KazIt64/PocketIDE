package com.pocketcode.app.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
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

/**
 * Per-device rewarded ad rate limiter: 60s cooldown between rewarded ads and
 * at most 10 rewarded ads per rolling 24-hour window, persisted in SharedPreferences.
 */
object RewardedGate {
    const val COOLDOWN_MS: Long = 60_000L
    const val WINDOW_MS: Long = 24L * 60L * 60L * 1000L
    const val MAX_PER_24H: Int = 10
    internal const val PREFS_KEY_TIMESTAMPS = "rewarded_gate_timestamps"

    sealed class CheckResult {
        data object Allowed : CheckResult()

        data class Cooldown(val remainingSeconds: Long) : CheckResult() {
            val message: String get() = "Please wait $remainingSeconds seconds"
        }

        data object DailyLimit : CheckResult() {
            val message: String get() = "Daily limit reached"
        }
    }

    fun prune(timestamps: List<Long>, nowMs: Long): List<Long> =
        timestamps.filter { ts -> ts <= nowMs && (nowMs - ts) < WINDOW_MS }.sorted()

    fun check(timestamps: List<Long>, nowMs: Long): CheckResult {
        val recent = prune(timestamps, nowMs)
        if (recent.size >= MAX_PER_24H) return CheckResult.DailyLimit
        val last = recent.lastOrNull()
        if (last != null) {
            val elapsed = nowMs - last
            if (elapsed < COOLDOWN_MS) {
                val remainingSec = ((COOLDOWN_MS - elapsed) + 999L) / 1000L
                return CheckResult.Cooldown(remainingSec.coerceAtLeast(1L))
            }
        }
        return CheckResult.Allowed
    }

    fun record(timestamps: List<Long>, nowMs: Long): List<Long> = prune(timestamps, nowMs) + nowMs

    fun parseTimestamps(raw: String?): List<Long> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',').mapNotNull { it.trim().toLongOrNull() }
    }

    fun formatTimestamps(timestamps: List<Long>): String = timestamps.joinToString(",")

    fun check(prefs: SharedPreferences, nowMs: Long = System.currentTimeMillis()): CheckResult =
        check(parseTimestamps(prefs.getString(PREFS_KEY_TIMESTAMPS, null)), nowMs)

    fun record(prefs: SharedPreferences, nowMs: Long = System.currentTimeMillis()) {
        val current = parseTimestamps(prefs.getString(PREFS_KEY_TIMESTAMPS, null))
        val updated = record(current, nowMs)
        prefs.edit().putString(PREFS_KEY_TIMESTAMPS, formatTimestamps(updated)).apply()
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
    val showingAd: Boolean = false,
    val promptFeature: AdPassFeature? = null,
    val promptError: String? = null,
) {
    val codeCoinsLabel: String get() = CodeCoinPolicy.format(codeCoinsTenths)
    val adBusy: Boolean get() = loadingAd || showingAd
}

/**
 * Ad waterfall controller (Start.io primary + Unity LevelPlay fallback) for PocketIDE:
 * 1. Closeable Interstitial before downloading an app update (always falls through if unavailable).
 * 2. Optional Rewarded Video granting a 24-hour pass for Swing Java Export & Wi-Fi QR Share.
 * 3. CodeCoins wallet (10.0 starter, -0.5 per folder open, -1.5 per template, +2.0 per Rewarded Ad).
 */
class AdManager(private val appContext: Context) {

    private class ActiveLevelPlayShow(
        val onReward: () -> Unit,
        val onAfterEarned: () -> Unit,
        val onDismissedWithoutReward: () -> Unit,
        val onUnavailable: (String) -> Unit,
    ) {
        val earned = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
    }

    private class OnDemandRequest(
        val activity: Activity,
        val onReward: () -> Unit,
        val onAfterEarned: () -> Unit,
        val onDismissedWithoutReward: () -> Unit,
        val onUnavailable: (String) -> Unit,
    ) {
        @Volatile
        var cancelled: Boolean = false
        var retryAttempt: Int = 0
        var pendingRetry: Runnable? = null
        var attemptTimeout: Runnable? = null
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
    private var loadingRewarded: Boolean = false
    private val rewardedWaiters = mutableListOf<(StartAppAd?, String?) -> Unit>()
    private val initWaiters = mutableListOf<(Boolean) -> Unit>()

    private var lpRewardedAd: LevelPlayRewardedAd? = null
    private var loadingLevelPlay: Boolean = false
    private val lpWaiters = mutableListOf<(Boolean, String?) -> Unit>()
    private val lpInitWaiters = mutableListOf<(Boolean) -> Unit>()
    private var activeLpShow: ActiveLevelPlayShow? = null

    private var bgRetryAttempt: Int = 0
    private var bgRetryRunnable: Runnable? = null
    private var activeOnDemand: OnDemandRequest? = null

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<AdUiState> = _state.asStateFlow()

    private fun logAdFailure(network: String, code: Any?, msg: String?) {
        val line = "network=$network code=${code ?: "none"} msg=${msg.orEmpty()}"
        Log.w(TAG, line)
        if (BuildConfig.DEBUG) {
            val showToast = {
                runCatching { Toast.makeText(appContext, line, Toast.LENGTH_LONG).show() }
                Unit
            }
            if (Looper.myLooper() == Looper.getMainLooper()) showToast() else mainHandler.post { showToast() }
        }
    }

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
                            logAdFailure("levelplay", error.errorCode, error.errorMessage)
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
                        bgRetryAttempt = 0
                        cancelBgRetry()
                        _state.update { it.copy(rewardedReady = true, loadingAd = activeOnDemand != null) }
                        val waiters = lpWaiters.toList()
                        lpWaiters.clear()
                        waiters.forEach { it(true, null) }
                    }
                }

                override fun onAdLoadFailed(error: LevelPlayAdError) {
                    logAdFailure("levelplay", error.errorCode, error.errorMessage)
                    val reason = "${error.errorCode}: ${error.errorMessage}"
                    mainHandler.post { finishLevelPlayLoadFailed(reason) }
                }

                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit

                override fun onAdRewarded(reward: LevelPlayReward, adInfo: LevelPlayAdInfo) {
                    val show = activeLpShow ?: return
                    if (show.earned.compareAndSet(false, true)) {
                        mainHandler.post {
                            RewardedGate.record(prefs)
                            show.onReward()
                        }
                    }
                }

                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) {
                    logAdFailure("levelplay", error.errorCode, error.errorMessage)
                    mainHandler.post {
                        val show = activeLpShow
                        activeLpShow = null
                        _state.update { it.copy(showingAd = false, rewardedReady = isAnyRewardedReady()) }
                        preloadNextRewardedAfterFinish()
                        if (show != null && show.finished.compareAndSet(false, true)) {
                            show.onUnavailable("Couldn't show the ad right now.")
                        }
                    }
                }

                override fun onAdClosed(adInfo: LevelPlayAdInfo) {
                    mainHandler.post {
                        val show = activeLpShow
                        activeLpShow = null
                        _state.update { it.copy(showingAd = false, rewardedReady = isAnyRewardedReady()) }
                        preloadNextRewardedAfterFinish()
                        if (show != null && show.finished.compareAndSet(false, true)) {
                            // Never pay on dismiss; only grant if onAdRewarded fired.
                            if (show.earned.get()) show.onAfterEarned() else show.onDismissedWithoutReward()
                        }
                    }
                }
            },
        )
        lpRewardedAd = rewarded
    }

    private fun finishLevelPlayLoadFailed(reason: String?) {
        loadingLevelPlay = false
        val waiters = lpWaiters.toList()
        lpWaiters.clear()
        _state.update {
            it.copy(
                rewardedReady = isAnyRewardedReady(),
                loadingAd = activeOnDemand != null,
            )
        }
        if (waiters.isNotEmpty()) {
            waiters.forEach { it(false, reason) }
        } else if (activeOnDemand == null && isNoFillError(reason)) {
            scheduleBgNoFillRetry()
        }
    }

    private fun isLevelPlayReady(): Boolean = lpRewardedAd?.isAdReady() == true

    private fun isAnyRewardedReady(): Boolean = rewardedAd != null || isLevelPlayReady()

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
                        logAdFailure("startio", null, failed?.errorMessage)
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

    private fun cancelBgRetry() {
        bgRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        bgRetryRunnable = null
    }

    private fun scheduleBgNoFillRetry() {
        if (isAnyRewardedReady() || activeOnDemand != null) return
        if (bgRetryAttempt >= NO_FILL_BACKOFF_MS.size) return
        val delayMs = NO_FILL_BACKOFF_MS[bgRetryAttempt++]
        cancelBgRetry()
        val task = Runnable {
            bgRetryRunnable = null
            if (!isAnyRewardedReady() && activeOnDemand == null) {
                preloadRewarded()
            }
        }
        bgRetryRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    private fun preloadNextRewardedAfterFinish() {
        bgRetryAttempt = 0
        cancelBgRetry()
        preloadRewarded()
    }

    fun preloadRewarded(
        adContext: Context = appContext,
        onResult: ((StartAppAd?, String?) -> Unit)? = null,
    ) {
        val runOnMain: () -> Unit = {
            if (BuildConfig.STARTIO_APP_ID.isBlank()) {
                if (onResult != null) {
                    onResult(null, null)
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
                    } else if (onResult != null) {
                        onResult(null, null)
                    } else {
                        preloadLevelPlay()
                    }
                }
                initStartIo()
            } else {
                val existing = rewardedAd
                if (existing != null) {
                    onResult?.invoke(existing, null)
                } else {
                    if (onResult != null) {
                        rewardedWaiters += onResult
                        _state.update { it.copy(loadingAd = true) }
                    }
                    if (!loadingRewarded) {
                        loadingRewarded = true
                        loadStartIoRewarded(adContext)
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

    private fun loadStartIoRewarded(adContext: Context) {
        runCatching {
            val ad = StartAppAd(adContext)
            ad.loadAd(
                StartAppAd.AdMode.REWARDED_VIDEO,
                object : AdEventListener {
                    override fun onReceiveAd(received: Ad) {
                        mainHandler.post {
                            loadingRewarded = false
                            rewardedAd = ad
                            bgRetryAttempt = 0
                            cancelBgRetry()
                            _state.update {
                                it.copy(rewardedReady = true, loadingAd = activeOnDemand != null)
                            }
                            val waiters = rewardedWaiters.toList()
                            rewardedWaiters.clear()
                            waiters.forEach { it(ad, null) }
                        }
                    }

                    override fun onFailedToReceiveAd(failed: Ad?) {
                        logAdFailure("startio", null, failed?.errorMessage)
                        val reason = failed?.errorMessage
                        mainHandler.post {
                            loadingRewarded = false
                            rewardedAd = null
                            val waiters = rewardedWaiters.toList()
                            rewardedWaiters.clear()
                            if (waiters.isEmpty()) {
                                _state.update {
                                    it.copy(
                                        rewardedReady = isLevelPlayReady(),
                                        loadingAd = activeOnDemand != null,
                                    )
                                }
                                if (BuildConfig.LEVELPLAY_APP_KEY.isNotBlank()) {
                                    preloadLevelPlay()
                                } else if (isNoFillError(reason)) {
                                    scheduleBgNoFillRetry()
                                }
                            } else {
                                waiters.forEach { it(null, reason) }
                            }
                        }
                    }
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "loadAd(REWARDED_VIDEO) threw", err)
            mainHandler.post {
                loadingRewarded = false
                val waiters = rewardedWaiters.toList()
                rewardedWaiters.clear()
                if (waiters.isEmpty()) {
                    _state.update { it.copy(loadingAd = activeOnDemand != null) }
                    preloadLevelPlay()
                } else {
                    waiters.forEach { it(null, err.message) }
                }
            }
        }
    }

    private fun preloadLevelPlay(onResult: ((Boolean, String?) -> Unit)? = null) {
        val runOnMain: () -> Unit = {
            if (BuildConfig.LEVELPLAY_APP_KEY.isBlank()) {
                onResult?.invoke(false, null)
            } else if (!lpReady.get()) {
                if (onResult != null) {
                    _state.update { it.copy(loadingAd = true) }
                }
                lpInitWaiters += { ready ->
                    if (ready) {
                        preloadLevelPlay(onResult)
                    } else if (onResult != null) {
                        _state.update { it.copy(loadingAd = activeOnDemand != null) }
                        onResult(false, null)
                    }
                }
                initLevelPlay()
            } else if (lpRewardedAd?.isAdReady() == true) {
                onResult?.invoke(true, null)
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
                            logAdFailure("startio", null, notDisplayed.errorMessage)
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

    private fun cancelActiveOnDemand() {
        val req = activeOnDemand ?: return
        req.cancelled = true
        req.pendingRetry?.let { mainHandler.removeCallbacks(it) }
        req.pendingRetry = null
        req.attemptTimeout?.let { mainHandler.removeCallbacks(it) }
        req.attemptTimeout = null
        activeOnDemand = null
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
            if (_state.value.adBusy) return@post
            when (val gate = RewardedGate.check(prefs)) {
                is RewardedGate.CheckResult.Cooldown -> {
                    onUnavailable(gate.message)
                    return@post
                }
                is RewardedGate.CheckResult.DailyLimit -> {
                    onUnavailable(gate.message)
                    return@post
                }
                RewardedGate.CheckResult.Allowed -> Unit
            }
            if (BuildConfig.STARTIO_APP_ID.isBlank() && BuildConfig.LEVELPLAY_APP_KEY.isBlank()) {
                onUnavailable("Ads are unavailable in this build.")
                return@post
            }
            val cachedStartIo = rewardedAd
            if (cachedStartIo != null) {
                presentRewarded(cachedStartIo, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            if (lpRewardedAd?.isAdReady() == true) {
                presentLevelPlayAd(activity, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            cancelBgRetry()
            cancelActiveOnDemand()
            val req = OnDemandRequest(activity, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
            activeOnDemand = req
            _state.update { it.copy(loadingAd = true, promptError = null, coinPromptError = null) }
            runOnDemandAttempt(req)
        }
    }

    private fun runOnDemandAttempt(req: OnDemandRequest) {
        if (req.cancelled || activeOnDemand !== req) return
        if (req.activity.isFinishing) {
            finishOnDemandFailure(req, "No active window to show an ad right now.")
            return
        }
        val settled = AtomicBoolean(false)
        val timeout = Runnable {
            if (req.cancelled || activeOnDemand !== req) return@Runnable
            if (settled.compareAndSet(false, true)) {
                loadingRewarded = false
                loadingLevelPlay = false
                rewardedWaiters.clear()
                lpWaiters.clear()
                finishOnDemandFailure(
                    req,
                    "Ad timed out while loading. Check your connection or Private DNS/ad blocker and try again.",
                )
            }
        }
        req.attemptTimeout = timeout
        mainHandler.postDelayed(timeout, ON_DEMAND_TIMEOUT_MS)

        // Waterfall: Start.io Rewarded Video first, then Unity LevelPlay Rewarded (AdMob/Moloco/etc.).
        preloadRewarded(adContext = req.activity) { loaded, startIoReason ->
            if (req.cancelled || activeOnDemand !== req || settled.get()) return@preloadRewarded
            if (loaded != null && !req.activity.isFinishing) {
                if (settled.compareAndSet(false, true)) {
                    clearOnDemandAttempt(req)
                    presentRewarded(
                        loaded,
                        req.onReward,
                        req.onAfterEarned,
                        req.onDismissedWithoutReward,
                        req.onUnavailable,
                    )
                }
                return@preloadRewarded
            }
            if (BuildConfig.LEVELPLAY_APP_KEY.isBlank()) {
                if (settled.compareAndSet(false, true)) {
                    req.attemptTimeout?.let { mainHandler.removeCallbacks(it) }
                    req.attemptTimeout = null
                    handleOnDemandNoFillOrError(req, startIoReason)
                }
                return@preloadRewarded
            }
            preloadLevelPlay { lpLoaded, lpReason ->
                if (req.cancelled || activeOnDemand !== req || settled.get()) return@preloadLevelPlay
                if (!settled.compareAndSet(false, true)) return@preloadLevelPlay
                req.attemptTimeout?.let { mainHandler.removeCallbacks(it) }
                req.attemptTimeout = null
                if (lpLoaded && !req.activity.isFinishing) {
                    clearOnDemandAttempt(req)
                    presentLevelPlayAd(
                        req.activity,
                        req.onReward,
                        req.onAfterEarned,
                        req.onDismissedWithoutReward,
                        req.onUnavailable,
                    )
                } else {
                    val noFill = isNoFillError(lpReason) || isNoFillError(startIoReason)
                    handleOnDemandNoFillOrError(req, lpReason ?: startIoReason, forceNoFill = noFill)
                }
            }
        }
    }

    private fun handleOnDemandNoFillOrError(
        req: OnDemandRequest,
        reason: String?,
        forceNoFill: Boolean = false,
    ) {
        if (req.cancelled || activeOnDemand !== req) return
        val noFill = forceNoFill || isNoFillError(reason)
        if (noFill && req.retryAttempt < NO_FILL_BACKOFF_MS.size) {
            val delayMs = NO_FILL_BACKOFF_MS[req.retryAttempt++]
            val retryTask = Runnable {
                req.pendingRetry = null
                runOnDemandAttempt(req)
            }
            req.pendingRetry = retryTask
            mainHandler.postDelayed(retryTask, delayMs)
            return
        }
        val msg = if (noFill) NO_ADS_RETRY_EXHAUSTED_MSG else formatLoadError(reason)
        finishOnDemandFailure(req, msg)
    }

    private fun clearOnDemandAttempt(req: OnDemandRequest) {
        req.attemptTimeout?.let { mainHandler.removeCallbacks(it) }
        req.attemptTimeout = null
        req.pendingRetry?.let { mainHandler.removeCallbacks(it) }
        req.pendingRetry = null
        if (activeOnDemand === req) activeOnDemand = null
    }

    private fun finishOnDemandFailure(req: OnDemandRequest, message: String) {
        clearOnDemandAttempt(req)
        _state.update { it.copy(loadingAd = false, rewardedReady = isAnyRewardedReady()) }
        req.onUnavailable(message)
    }

    private fun presentLevelPlayAd(
        activity: Activity,
        onReward: () -> Unit,
        onAfterEarned: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        _state.update { it.copy(rewardedReady = rewardedAd != null, loadingAd = false, showingAd = true) }
        val show = ActiveLevelPlayShow(
            onReward = onReward,
            onAfterEarned = onAfterEarned,
            onDismissedWithoutReward = onDismissedWithoutReward,
            onUnavailable = onUnavailable,
        )
        activeLpShow = show
        mainHandler.post {
            val result = runCatching {
                val ad = lpRewardedAd ?: error("LevelPlay rewarded ad missing")
                if (!ad.isAdReady()) error("LevelPlay rewarded ad not ready")
                ad.showAd(activity)
            }
            result.onFailure { err ->
                Log.w(TAG, "LevelPlay rewarded show threw", err)
                activeLpShow = null
                _state.update { it.copy(showingAd = false, rewardedReady = isAnyRewardedReady()) }
                preloadNextRewardedAfterFinish()
                if (show.finished.compareAndSet(false, true)) {
                    onUnavailable("Couldn't show the ad right now.")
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
        _state.update { it.copy(rewardedReady = isLevelPlayReady(), loadingAd = false, showingAd = true) }
        val earned = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        mainHandler.post {
            ad.setVideoListener {
                if (earned.compareAndSet(false, true)) {
                    mainHandler.post {
                        RewardedGate.record(prefs)
                        onReward()
                    }
                }
            }
            val shown = runCatching {
                ad.showAd(
                    object : AdDisplayListener {
                        override fun adHidden(hidden: Ad) {
                            mainHandler.post {
                                _state.update { it.copy(showingAd = false, rewardedReady = isAnyRewardedReady()) }
                                preloadNextRewardedAfterFinish()
                                if (!finished.compareAndSet(false, true)) return@post
                                // Never pay on dismiss; only grant if setVideoListener fired.
                                if (earned.get()) onAfterEarned() else onDismissedWithoutReward()
                            }
                        }

                        override fun adDisplayed(displayedAd: Ad) = Unit
                        override fun adClicked(clicked: Ad) = Unit

                        override fun adNotDisplayed(notDisplayed: Ad) {
                            logAdFailure("startio", null, notDisplayed.errorMessage)
                            mainHandler.post {
                                _state.update { it.copy(showingAd = false, rewardedReady = isAnyRewardedReady()) }
                                preloadNextRewardedAfterFinish()
                                if (!finished.compareAndSet(false, true)) return@post
                                onUnavailable("Couldn't show the ad right now.")
                            }
                        }
                    },
                )
            }.getOrDefault(false)
            if (!shown) {
                _state.update { it.copy(showingAd = false, rewardedReady = isAnyRewardedReady()) }
                preloadNextRewardedAfterFinish()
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
        if (!isAnyRewardedReady() && bgRetryRunnable == null && bgRetryAttempt == 0) {
            preloadRewarded()
        }
        _state.update { it.copy(promptFeature = feature, promptError = null) }
    }

    fun setPromptError(message: String?) {
        _state.update { it.copy(promptError = message) }
    }

    fun dismissPassPrompt() {
        cancelActiveOnDemand()
        _state.update { it.copy(promptFeature = null, promptError = null, loadingAd = false) }
    }

    fun openCoinPrompt(requiredTenths: Int = 0) {
        if (!isAnyRewardedReady() && bgRetryRunnable == null && bgRetryAttempt == 0) {
            preloadRewarded()
        }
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
        cancelActiveOnDemand()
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
        private val NO_FILL_BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L)
        const val NO_ADS_RETRY_EXHAUSTED_MSG = "No ads available, try again in a few minutes"

        internal fun isNoFillError(reason: String?): Boolean {
            val clean = reason?.trim().orEmpty()
            return clean.contains("status 204", ignoreCase = true) ||
                (clean.contains("204", ignoreCase = true) && clean.contains("startapp", ignoreCase = true)) ||
                clean.contains("Empty Response", ignoreCase = true) ||
                clean.contains("NO_FILL", ignoreCase = true) ||
                clean.contains("No fill", ignoreCase = true) ||
                clean.contains("509", ignoreCase = true) ||
                clean.contains("1058", ignoreCase = true)
        }

        /** Maps raw Start.io / LevelPlay error strings into user-friendly copy without exposing internal URLs. */
        fun formatLoadError(reason: String?): String {
            val clean = reason?.trim().orEmpty()
            return when {
                isNoFillError(clean) -> NO_ADS_RETRY_EXHAUSTED_MSG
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
