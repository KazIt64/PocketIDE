package com.pocketcode.app.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.pocketcode.app.BuildConfig
import com.unity3d.ads.IUnityAdsInitializationListener
import com.unity3d.ads.IUnityAdsLoadListener
import com.unity3d.ads.IUnityAdsShowListener
import com.unity3d.ads.UnityAds
import com.unity3d.ads.UnityAdsShowOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.ref.WeakReference

/**
 * Single-provider Unity Ads rewarded manager + persisted CodeCoins ledger (tenths).
 * Grants +2.0 CodeCoins strictly inside Unity's COMPLETED callback, with no daily cap.
 */
class RewardedAdManager(
    private val appContext: Context,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val gameId: String = BuildConfig.UNITY_GAME_ID.trim()
    private val placementId: String = BuildConfig.UNITY_REWARDED_PLACEMENT.trim()
        .ifEmpty { DEFAULT_PLACEMENT }
    private val adsConfigured: Boolean = gameId.isNotEmpty()
    private val testMode: Boolean = BuildConfig.UNITY_TEST_MODE

    private var initializing = false
    private var loadingPlacement = false
    private var adLoaded = false
    private var showingAd = false
    private var consecutiveLoadFailures = 0
    private var nextAllowedLoadAtMs = 0L

    private var pendingActivityRef: WeakReference<Activity>? = null
    private var pendingGoal: RewardGoal = RewardGoal.COINS
    private var pendingOnRewarded: (() -> Unit)? = null
    private var foregroundTimeoutRunnable: Runnable? = null

    private val _state = MutableStateFlow(buildUiState())
    val state: StateFlow<CodeCoinsUiState> = _state.asStateFlow()

    init {
        if (!prefs.contains(KEY_BALANCE_TENTHS)) {
            prefs.edit().putInt(KEY_BALANCE_TENTHS, CodeCoinPolicy.INITIAL_TENTHS).apply()
            _state.value = buildUiState()
        }
    }

    fun balanceTenths(): Int =
        prefs.getInt(KEY_BALANCE_TENTHS, CodeCoinPolicy.INITIAL_TENTHS).coerceAtLeast(0)

    fun isFreePassActive(): Boolean =
        CodeCoinPolicy.isFreePassActive(prefs.getLong(KEY_FREE_PASS_EXPIRES_MS, 0L), nowMs())

    fun canAfford(action: GatedAction): Boolean =
        isFreePassActive() || CodeCoinPolicy.canAfford(balanceTenths(), action.costTenths)

    fun spend(action: GatedAction): Boolean {
        if (isFreePassActive()) {
            refreshState(clearStatus = false)
            return true
        }
        val next = CodeCoinPolicy.spend(balanceTenths(), action.costTenths) ?: return false
        prefs.edit().putInt(KEY_BALANCE_TENTHS, next).apply()
        refreshState(clearStatus = false)
        return true
    }

    fun refreshTimers() {
        refreshState(clearStatus = false)
    }

    fun preloadIfReady() {
        if (!adsConfigured) return
        mainHandler.post {
            if (showingAd || adLoaded || loadingPlacement) return@post
            if (nowMs() < nextAllowedLoadAtMs) return@post
            if (UnityAds.isInitialized) {
                loadPlacement(foreground = false)
            } else {
                initUnitySdk(autoShowAfterInit = false)
            }
        }
    }

    fun watchAd(
        activity: Activity,
        goal: RewardGoal = RewardGoal.COINS,
        onRewarded: () -> Unit = {},
    ) {
        mainHandler.post {
            if (!adsConfigured) {
                refreshState(statusMessage = "Rewarded ads aren't configured in this build.")
                return@post
            }
            if (showingAd || pendingActivityRef != null) return@post
            if (goal == RewardGoal.FREE_PASS_12H) {
                if (isFreePassActive()) {
                    refreshState(statusMessage = "12h Free Pass is already active!")
                    return@post
                }
                val cooldownLabel = CodeCoinPolicy.freePassCooldownRemainingLabel(
                    prefs.getLong(KEY_FREE_PASS_EXPIRES_MS, 0L),
                    nowMs(),
                )
                if (cooldownLabel.isNotEmpty()) {
                    refreshState(statusMessage = "12h Free Pass available again in $cooldownLabel.")
                    return@post
                }
            }

            if (goal == RewardGoal.COINS) {
                val cooldown = CodeCoinPolicy.adCooldownRemainingSec(
                    prefs.getLong(KEY_LAST_AD_COMPLETED_MS, 0L),
                    nowMs(),
                )
                if (cooldown > 0L) {
                    refreshState(statusMessage = "Please wait ${cooldown}s before watching another ad.")
                    return@post
                }
            }

            if (adLoaded) {
                showLoadedAd(activity, goal, onRewarded)
                return@post
            }

            pendingActivityRef = WeakReference(activity)
            pendingGoal = goal
            pendingOnRewarded = onRewarded
            scheduleForegroundTimeout(
                if (UnityAds.isInitialized) FOREGROUND_TIMEOUT_MS else COLD_INIT_TIMEOUT_MS,
            )
            refreshState(statusMessage = "Loading rewarded ad…")

            if (UnityAds.isInitialized) {
                if (!loadingPlacement) {
                    nextAllowedLoadAtMs = 0L
                    loadPlacement(foreground = true)
                }
            } else {
                initUnitySdk(autoShowAfterInit = true)
            }
        }
    }

    private fun initUnitySdk(autoShowAfterInit: Boolean) {
        if (initializing) return
        initializing = true
        runCatching {
            UnityAds.initialize(
                appContext,
                gameId,
                testMode,
                object : IUnityAdsInitializationListener {
                    override fun onInitializationComplete() {
                        mainHandler.post {
                            initializing = false
                            Log.d(TAG, "network=unity init=ok testMode=$testMode")
                            if (pendingActivityRef != null || autoShowAfterInit) {
                                loadPlacement(foreground = pendingActivityRef != null)
                            } else {
                                preloadIfReady()
                            }
                        }
                    }

                    override fun onInitializationFailed(
                        error: UnityAds.UnityAdsInitializationError?,
                        message: String?,
                    ) {
                        mainHandler.post {
                            initializing = false
                            logFailure("init", error?.name, message)
                            failForegroundRequest("No ads available right now. Try again shortly.")
                        }
                    }
                },
            )
        }.onFailure { err ->
            initializing = false
            logFailure("init_exception", err.javaClass.simpleName, err.message)
            failForegroundRequest("Could not start Unity Ads.")
        }
    }

    private fun loadPlacement(foreground: Boolean) {
        if (loadingPlacement || adLoaded) return
        loadingPlacement = true
        refreshState(clearStatus = !foreground)
        runCatching {
            UnityAds.load(
                placementId,
                object : IUnityAdsLoadListener {
                    override fun onUnityAdsAdLoaded(loadedPlacementId: String?) {
                        mainHandler.post {
                            loadingPlacement = false
                            adLoaded = true
                            consecutiveLoadFailures = 0
                            nextAllowedLoadAtMs = 0L
                            Log.d(TAG, "network=unity loaded=$loadedPlacementId")

                            val activity = pendingActivityRef?.get()
                            val goal = pendingGoal
                            val onRewarded = pendingOnRewarded
                            clearForegroundRequest()
                            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                                showLoadedAd(activity, goal, onRewarded ?: {})
                            } else {
                                refreshState(clearStatus = true)
                            }
                        }
                    }

                    override fun onUnityAdsFailedToLoad(
                        failedPlacementId: String?,
                        error: UnityAds.UnityAdsLoadError?,
                        message: String?,
                    ) {
                        mainHandler.post {
                            loadingPlacement = false
                            adLoaded = false
                            consecutiveLoadFailures += 1
                            nextAllowedLoadAtMs = nowMs() + CodeCoinPolicy.noFillBackoffMs(consecutiveLoadFailures)
                            logFailure("load", error?.name, message)
                            if (pendingActivityRef != null) {
                                failForegroundRequest("No ads available right now. Try again in a moment.")
                            } else {
                                refreshState(clearStatus = false)
                            }
                        }
                    }
                },
            )
        }.onFailure { err ->
            loadingPlacement = false
            adLoaded = false
            logFailure("load_exception", err.javaClass.simpleName, err.message)
            failForegroundRequest("Could not load ad right now.")
        }
    }

    private fun showLoadedAd(activity: Activity, goal: RewardGoal, onRewarded: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) {
            refreshState(statusMessage = "Unable to show ad right now.")
            return
        }
        adLoaded = false
        showingAd = true
        clearForegroundRequest()
        refreshState(clearStatus = true)

        val rewardLabel = CodeCoinPolicy.format(CodeCoinPolicy.REWARD_AD_TENTHS)
        runCatching {
            UnityAds.show(
                activity,
                placementId,
                UnityAdsShowOptions(),
                object : IUnityAdsShowListener {
                    override fun onUnityAdsShowStart(startedPlacementId: String?) {
                        Log.d(TAG, "network=unity show=start placement=$startedPlacementId")
                    }

                    override fun onUnityAdsShowClick(clickedPlacementId: String?) = Unit

                    override fun onUnityAdsShowFailure(
                        failedPlacementId: String?,
                        error: UnityAds.UnityAdsShowError?,
                        message: String?,
                    ) {
                        mainHandler.post {
                            showingAd = false
                            logFailure("show", error?.name, message)
                            refreshState(statusMessage = "Ad couldn't play. Please try again.")
                            preloadIfReady()
                        }
                    }

                    override fun onUnityAdsShowComplete(
                        completedPlacementId: String?,
                        state: UnityAds.UnityAdsShowCompletionState?,
                    ) {
                        mainHandler.post {
                            showingAd = false
                            if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                                val now = nowMs()
                                when (goal) {
                                    RewardGoal.COINS -> {
                                        val next = CodeCoinPolicy.addReward(balanceTenths())
                                        prefs.edit()
                                            .putInt(KEY_BALANCE_TENTHS, next)
                                            .putLong(KEY_LAST_AD_COMPLETED_MS, now)
                                            .apply()
                                        refreshState(statusMessage = "+$rewardLabel CodeCoins earned!")
                                    }
                                    RewardGoal.FREE_PASS_12H -> {
                                        val nextProgress = prefs.getInt(KEY_FREE_PASS_AD_PROGRESS, 0).coerceAtLeast(0) + 1
                                        if (nextProgress >= CodeCoinPolicy.FREE_PASS_ADS_REQUIRED) {
                                            val expiresAt = CodeCoinPolicy.grantFreePassExpiry(now)
                                            prefs.edit()
                                                .putInt(KEY_FREE_PASS_AD_PROGRESS, 0)
                                                .putLong(KEY_FREE_PASS_EXPIRES_MS, expiresAt)
                                                .apply()
                                            refreshState(statusMessage = "12h Free Pass unlocked! No CodeCoins cost for 12h.")
                                        } else {
                                            prefs.edit()
                                                .putInt(KEY_FREE_PASS_AD_PROGRESS, nextProgress)
                                                .apply()
                                            val remaining = CodeCoinPolicy.FREE_PASS_ADS_REQUIRED - nextProgress
                                            refreshState(statusMessage = "$nextProgress/${CodeCoinPolicy.FREE_PASS_ADS_REQUIRED} ads done — watch $remaining more for 12h free!")
                                        }
                                    }
                                }
                                onRewarded()
                            } else {
                                val msg = if (goal == RewardGoal.FREE_PASS_12H) {
                                    "Watch the full ad to count toward the 12h Free Pass."
                                } else {
                                    "Watch the full ad to earn +$rewardLabel CodeCoins."
                                }
                                refreshState(statusMessage = msg)
                            }
                            preloadIfReady()
                        }
                    }
                },
            )
        }.onFailure { err ->
            showingAd = false
            logFailure("show_exception", err.javaClass.simpleName, err.message)
            refreshState(statusMessage = "Could not open ad.")
        }
    }

    private fun scheduleForegroundTimeout(timeoutMs: Long) {
        cancelForegroundTimeout()
        val runnable = Runnable {
            if (pendingActivityRef != null) {
                Log.w(TAG, "network=unity code=TIMEOUT msg=foreground load timed out after ${timeoutMs}ms")
                failForegroundRequest("Ad took too long to load. Try again shortly.")
            }
        }
        foregroundTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, timeoutMs)
    }

    private fun cancelForegroundTimeout() {
        foregroundTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        foregroundTimeoutRunnable = null
    }

    private fun clearForegroundRequest() {
        cancelForegroundTimeout()
        pendingActivityRef = null
        pendingOnRewarded = null
    }

    private fun failForegroundRequest(userMessage: String) {
        clearForegroundRequest()
        refreshState(statusMessage = userMessage)
    }

    private fun logFailure(stage: String, code: String?, message: String?) {
        val text = "network=unity stage=$stage code=${code ?: "UNKNOWN"} msg=${message.orEmpty()}"
        Log.w(TAG, text)
        if (BuildConfig.DEBUG) {
            Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshState(
        statusMessage: String? = null,
        clearStatus: Boolean = false,
    ) {
        _state.update { prev ->
            val msg = when {
                statusMessage != null -> statusMessage
                clearStatus -> null
                else -> prev.statusMessage
            }
            buildUiState(statusMessage = msg)
        }
    }

    private fun buildUiState(statusMessage: String? = null): CodeCoinsUiState {
        val now = nowMs()
        val lastAd = prefs.getLong(KEY_LAST_AD_COMPLETED_MS, 0L)
        val freePassExpires = prefs.getLong(KEY_FREE_PASS_EXPIRES_MS, 0L)
        val freeActive = CodeCoinPolicy.isFreePassActive(freePassExpires, now)
        val freeCooldownLabel = CodeCoinPolicy.freePassCooldownRemainingLabel(freePassExpires, now)
        val progress = if (freeActive || freeCooldownLabel.isNotEmpty()) 0 else prefs.getInt(KEY_FREE_PASS_AD_PROGRESS, 0)
            .coerceIn(0, CodeCoinPolicy.FREE_PASS_ADS_REQUIRED - 1)
        return CodeCoinsUiState(
            balanceTenths = balanceTenths(),
            freePassActive = freeActive,
            freePassRemainingLabel = CodeCoinPolicy.freePassRemainingLabel(freePassExpires, now),
            freePassCooldownLabel = freeCooldownLabel,
            freePassAdProgress = progress,
            adsConfigured = adsConfigured,
            adReady = adLoaded,
            loadingAd = pendingActivityRef != null,
            showingAd = showingAd,
            cooldownRemainingSec = CodeCoinPolicy.adCooldownRemainingSec(lastAd, now),
            statusMessage = statusMessage,
        )
    }

    companion object {
        private const val TAG = "RewardedAdManager"
        private const val PREFS_NAME = "pocket_code_coins"
        private const val KEY_BALANCE_TENTHS = "balance_tenths"
        private const val KEY_LAST_AD_COMPLETED_MS = "last_ad_completed_ms"
        private const val KEY_FREE_PASS_EXPIRES_MS = "free_pass_expires_ms"
        private const val KEY_FREE_PASS_AD_PROGRESS = "free_pass_ad_progress"
        private const val DEFAULT_PLACEMENT = "Rewarded_Android"
        private const val FOREGROUND_TIMEOUT_MS = 12_000L
        private const val COLD_INIT_TIMEOUT_MS = 20_000L
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
