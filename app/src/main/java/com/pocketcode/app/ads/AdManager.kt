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
import com.unity3d.ads.IUnityAdsInitializationListener
import com.unity3d.ads.IUnityAdsLoadListener
import com.unity3d.ads.IUnityAdsShowListener
import com.unity3d.ads.UnityAds
import com.unity3d.ads.UnityAdsShowOptions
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
 * Ad waterfall controller (Start.io primary + Unity Ads fallback) for PocketIDE:
 * 1. Closeable Interstitial before downloading an app update (always falls through if unavailable).
 * 2. Optional Rewarded Video granting a 24-hour pass for Swing Java Export & Wi-Fi QR Share.
 * 3. CodeCoins wallet (10.0 starter, -0.5 per folder open, -1.5 per template, +2.0 per Rewarded Ad).
 */
class AdManager(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initializing = AtomicBoolean(false)
    private val sdkReady = AtomicBoolean(false)
    private val unityInitializing = AtomicBoolean(false)
    private val unityReady = AtomicBoolean(false)

    @Volatile
    private var interstitialAd: StartAppAd? = null
    @Volatile
    private var loadingInterstitial = false

    private var rewardedAd: StartAppAd? = null
    private var rewardedAdIsVideo: Boolean = true
    private var loadingRewarded: Boolean = false
    private val rewardedWaiters = mutableListOf<(StartAppAd?, Boolean, String?) -> Unit>()
    private val initWaiters = mutableListOf<(Boolean) -> Unit>()

    private var unityLoadedPlacement: String? = null
    private var loadingUnity: Boolean = false
    private val unityWaiters = mutableListOf<(String?, String?) -> Unit>()
    private val unityInitWaiters = mutableListOf<(Boolean) -> Unit>()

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

    /** Initializes Start.io and Unity Ads SDKs lazily without eagerly spinning up ad WebViews while coding. */
    fun initialize() {
        refreshPassState()
        initStartIo()
        initUnity()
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

    private fun initUnity() {
        if (unityReady.get()) return
        val gameId = BuildConfig.UNITY_GAME_ID
        if (gameId.isBlank()) return
        if (runCatching { UnityAds.isInitialized }.getOrDefault(false)) {
            onUnityInitialized()
            return
        }
        if (!unityInitializing.compareAndSet(false, true)) return
        val runInit = {
            runCatching {
                UnityAds.initialize(
                    appContext,
                    gameId,
                    BuildConfig.UNITY_TEST_MODE,
                    object : IUnityAdsInitializationListener {
                        override fun onInitializationComplete() {
                            mainHandler.post { onUnityInitialized() }
                        }

                        override fun onInitializationFailed(
                            error: UnityAds.UnityAdsInitializationError?,
                            message: String?,
                        ) {
                            Log.w(TAG, "Unity Ads init failed ($error): $message")
                            mainHandler.post {
                                unityInitializing.set(false)
                                flushUnityInitWaiters(ready = false)
                            }
                        }
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "Unity Ads init threw", err)
                unityInitializing.set(false)
                flushUnityInitWaiters(ready = false)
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

    private fun onUnityInitialized() {
        if (unityReady.compareAndSet(false, true)) {
            flushUnityInitWaiters(ready = true)
        }
    }

    private fun flushUnityInitWaiters(ready: Boolean) {
        val waiters = unityInitWaiters.toList()
        unityInitWaiters.clear()
        waiters.forEach { it(ready) }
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

    fun preloadRewarded(
        adContext: Context = appContext,
        onResult: ((StartAppAd?, Boolean, String?) -> Unit)? = null,
    ) {
        val runOnMain: () -> Unit = {
            if (BuildConfig.STARTIO_APP_ID.isBlank()) {
                if (onResult != null) {
                    onResult(null, false, null)
                } else {
                    preloadUnityRewarded()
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
                            preloadUnityRewarded()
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
                                _state.update { it.copy(rewardedReady = unityLoadedPlacement != null, loadingAd = false) }
                                // Pre-warm Unity Ads in the background so the next Watch Ad tap opens instantly.
                                preloadUnityRewarded()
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
                    preloadUnityRewarded()
                } else {
                    waiters.forEach { it(null, false, err.message) }
                }
            }
        }
    }

    private fun preloadUnityRewarded(onResult: ((String?, String?) -> Unit)? = null) {
        val runOnMain: () -> Unit = {
            if (BuildConfig.UNITY_GAME_ID.isBlank()) {
                onResult?.invoke(null, null)
            } else if (!unityReady.get()) {
                if (onResult != null) {
                    _state.update { it.copy(loadingAd = true) }
                }
                unityInitWaiters += { ready ->
                    if (ready) {
                        preloadUnityRewarded(onResult)
                    } else {
                        if (onResult != null) {
                            _state.update { it.copy(loadingAd = false) }
                            onResult(null, null)
                        }
                    }
                }
                initUnity()
            } else {
                val cached = unityLoadedPlacement
                if (cached != null) {
                    onResult?.invoke(cached, null)
                } else {
                    if (onResult != null) {
                        unityWaiters += onResult
                        _state.update { it.copy(loadingAd = true) }
                    }
                    if (!loadingUnity) {
                        loadingUnity = true
                        loadUnityFromChain(placementIndex = 0)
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

    private fun loadUnityFromChain(placementIndex: Int) {
        val placementId = UNITY_FALLBACK_CHAIN[placementIndex]
        runCatching {
            UnityAds.load(
                placementId,
                object : IUnityAdsLoadListener {
                    override fun onUnityAdsAdLoaded(loadedId: String?) {
                        val id = loadedId ?: placementId
                        mainHandler.post {
                            loadingUnity = false
                            unityLoadedPlacement = id
                            _state.update { it.copy(rewardedReady = true, loadingAd = false) }
                            val waiters = unityWaiters.toList()
                            unityWaiters.clear()
                            waiters.forEach { it(id, null) }
                        }
                    }

                    override fun onUnityAdsFailedToLoad(
                        failedId: String?,
                        error: UnityAds.UnityAdsLoadError?,
                        message: String?,
                    ) {
                        val reason = "$error: ${message.orEmpty()}".trim()
                        Log.w(TAG, "Unity load($placementId) failed: $reason")
                        mainHandler.post {
                            val nextIndex = placementIndex + 1
                            if (nextIndex < UNITY_FALLBACK_CHAIN.size) {
                                loadUnityFromChain(nextIndex)
                                return@post
                            }
                            loadingUnity = false
                            unityLoadedPlacement = null
                            _state.update { it.copy(rewardedReady = rewardedAd != null, loadingAd = false) }
                            val waiters = unityWaiters.toList()
                            unityWaiters.clear()
                            waiters.forEach { it(null, reason) }
                        }
                    }
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "Unity load($placementId) threw", err)
            mainHandler.post {
                loadingUnity = false
                _state.update { it.copy(loadingAd = false) }
                val waiters = unityWaiters.toList()
                unityWaiters.clear()
                waiters.forEach { it(null, err.message) }
            }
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
            if (BuildConfig.STARTIO_APP_ID.isBlank() && BuildConfig.UNITY_GAME_ID.isBlank()) {
                onUnavailable("Ads are unavailable in this build.")
                return@post
            }
            val cachedStartIo = rewardedAd
            if (cachedStartIo != null) {
                presentRewarded(cachedStartIo, rewardedAdIsVideo, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            val cachedUnity = unityLoadedPlacement
            if (cachedUnity != null) {
                presentUnityRewarded(activity, cachedUnity, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                return@post
            }
            val settled = AtomicBoolean(false)
            val timeout = Runnable {
                if (settled.compareAndSet(false, true)) {
                    loadingRewarded = false
                    loadingUnity = false
                    rewardedWaiters.clear()
                    unityWaiters.clear()
                    _state.update { it.copy(loadingAd = false) }
                    onUnavailable("Ad timed out while loading. Check your connection or Private DNS/ad blocker and try again.")
                }
            }
            mainHandler.postDelayed(timeout, ON_DEMAND_TIMEOUT_MS)
            // Waterfall: try Start.io first, then automatically fall back to Unity Ads on no-fill.
            preloadRewarded(adContext = activity) { loaded, isVideo, startIoReason ->
                if (settled.get()) return@preloadRewarded
                if (loaded != null && !activity.isFinishing) {
                    mainHandler.removeCallbacks(timeout)
                    if (settled.compareAndSet(false, true)) {
                        presentRewarded(loaded, isVideo, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                    }
                    return@preloadRewarded
                }
                if (BuildConfig.UNITY_GAME_ID.isBlank()) {
                    mainHandler.removeCallbacks(timeout)
                    if (settled.compareAndSet(false, true)) {
                        _state.update { it.copy(loadingAd = false) }
                        onUnavailable(formatLoadError(startIoReason))
                    }
                    return@preloadRewarded
                }
                preloadUnityRewarded { placementId, unityReason ->
                    mainHandler.removeCallbacks(timeout)
                    if (!settled.compareAndSet(false, true)) return@preloadUnityRewarded
                    if (placementId != null && !activity.isFinishing) {
                        presentUnityRewarded(activity, placementId, onReward, onAfterEarned, onDismissedWithoutReward, onUnavailable)
                    } else {
                        _state.update { it.copy(loadingAd = false) }
                        onUnavailable(formatLoadError(unityReason ?: startIoReason))
                    }
                }
            }
        }
    }

    private fun presentUnityRewarded(
        activity: Activity,
        placementId: String,
        onReward: () -> Unit,
        onAfterEarned: () -> Unit,
        onDismissedWithoutReward: () -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        unityLoadedPlacement = null
        _state.update { it.copy(rewardedReady = rewardedAd != null, loadingAd = false) }
        val isRewardedPlacement = (placementId == UNITY_REWARDED_PLACEMENT)
        val finished = AtomicBoolean(false)
        mainHandler.post {
            runCatching {
                UnityAds.show(
                    activity,
                    placementId,
                    UnityAdsShowOptions(),
                    object : IUnityAdsShowListener {
                        override fun onUnityAdsShowFailure(
                            id: String?,
                            error: UnityAds.UnityAdsShowError?,
                            message: String?,
                        ) {
                            Log.w(TAG, "Unity show($placementId) failed ($error): $message")
                            mainHandler.post {
                                preloadRewarded()
                                if (finished.compareAndSet(false, true)) {
                                    onUnavailable("Couldn't show the ad right now.")
                                }
                            }
                        }

                        override fun onUnityAdsShowStart(id: String?) = Unit
                        override fun onUnityAdsShowClick(id: String?) = Unit

                        override fun onUnityAdsShowComplete(
                            id: String?,
                            state: UnityAds.UnityAdsShowCompletionState?,
                        ) {
                            mainHandler.post {
                                preloadRewarded()
                                if (!finished.compareAndSet(false, true)) return@post
                                val earned = !isRewardedPlacement ||
                                    state == UnityAds.UnityAdsShowCompletionState.COMPLETED
                                if (earned) {
                                    onReward()
                                    onAfterEarned()
                                } else {
                                    onDismissedWithoutReward()
                                }
                            }
                        }
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "Unity show($placementId) threw", err)
                preloadRewarded()
                if (finished.compareAndSet(false, true)) {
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
        private const val UNITY_REWARDED_PLACEMENT = "BP_Rewarded_Android"
        private const val UNITY_INTERSTITIAL_PLACEMENT = "BP_Interstitial_Android"
        private val REWARDED_FALLBACK_CHAIN = listOf(
            StartAppAd.AdMode.REWARDED_VIDEO,
            StartAppAd.AdMode.VIDEO,
            StartAppAd.AdMode.AUTOMATIC,
        )
        private val UNITY_FALLBACK_CHAIN = listOf(
            UNITY_REWARDED_PLACEMENT,
            UNITY_INTERSTITIAL_PLACEMENT,
        )

        /** Maps raw Start.io / Unity Ads error strings into user-friendly copy without exposing internal URLs. */
        fun formatLoadError(reason: String?): String {
            val clean = reason?.trim().orEmpty()
            return when {
                clean.contains("status 204", ignoreCase = true) ||
                    (clean.contains("204", ignoreCase = true) && clean.contains("startapp", ignoreCase = true)) ||
                    clean.contains("Empty Response", ignoreCase = true) ||
                    clean.contains("NO_FILL", ignoreCase = true) ||
                    clean.contains("No fill", ignoreCase = true) ->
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
