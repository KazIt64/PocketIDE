package com.pocketcode.app.data.workspace.terminal

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File
import java.util.UUID

/**
 * Manages persistent interactive shell sessions (Termux terminal-emulator)
 * for the Terminal tool window. Sessions live independently of the UI so they
 * survive panel switches and Compose view recreation.
 */
class TerminalEngine(private val appContext: Context) {

    data class TabInfo(
        val id: String,
        val title: String,
        val customTitle: Boolean = false,
        val running: Boolean = true,
        val exited: Boolean = false,
        val exitCode: Int? = null,
        val bell: Boolean = false,
        val cwd: String = "",
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<String, TerminalSession>()
    private val sessionIds = HashMap<TerminalSession, String>()
    private val infos = LinkedHashMap<String, TabInfo>()
    private val views = HashMap<String, TerminalView>()
    private val lastSigintAt = HashMap<String, Long>()
    private val lastSigintGroup = HashMap<String, Int>()

    private var activeId: String? = null
    private var textSizePx: Int = 32

    @Volatile
    private var ctrlPressed = false

    @Volatile
    private var altPressed = false

    private var activeView: TerminalView? = null

    /** Invoked whenever tabs/titles/running state/bells change (on the main thread). */
    var listener: ((List<TabInfo>, String?) -> Unit)? = null

    /** Invoked when Ctrl/Alt latches auto-clear after a key or typed character. */
    var modifierListener: ((Boolean, Boolean) -> Unit)? = null

    val currentActiveId: String? get() = activeId

    fun snapshot(): List<TabInfo> = infos.values.toList()

    fun newTab(cwd: String? = null, select: Boolean = true): String {
        val id = UUID.randomUUID().toString()
        val dir = pickCwd(cwd)
        val session = TerminalSession(
            "/system/bin/sh",
            dir,
            emptyArray(),
            buildEnvironment(dir),
            1500,
            SessionClient(id),
        )
        sessions[id] = session
        sessionIds[session] = id
        infos[id] = TabInfo(id = id, title = "Terminal", cwd = dir, running = true)
        if (select || activeId == null) activeId = id
        // Initialize the emulator and spawn the shell even before a view attaches.
        session.updateSize(80, 24)
        notifyTabs()
        return id
    }

    fun ensureTab(cwd: String? = null): String {
        val current = activeId
        if (current != null && infos.containsKey(current)) return current
        val existing = infos.keys.firstOrNull()
        if (existing != null) {
            activeId = existing
            notifyTabs()
            return existing
        }
        return newTab(cwd, select = true)
    }

    fun selectTab(id: String) {
        if (!infos.containsKey(id)) return
        activeId = id
        val info = infos[id]
        if (info != null && info.bell) {
            infos[id] = info.copy(bell = false)
        }
        notifyTabs()
    }

    fun closeTab(id: String) {
        val session = sessions.remove(id)
        sessionIds.remove(session)
        onViewDetached(id)
        infos.remove(id)
        lastSigintAt.remove(id)
        lastSigintGroup.remove(id)
        if (session != null) {
            runCatching { session.finishIfRunning() }
        }
        if (activeId == id) {
            activeId = infos.keys.lastOrNull()
        }
        notifyTabs()
    }

    fun renameTab(id: String, name: String) {
        val info = infos[id] ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        infos[id] = info.copy(title = trimmed, customTitle = true)
        notifyTabs()
    }

    fun clearTab(id: String) {
        sendBytes(id, TerminalSignals.CTRL_L.toByteArray(Charsets.UTF_8))
    }

    fun sendBytes(id: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val session = sessions[id] ?: return
        if (!session.isRunning) return
        session.write(bytes, 0, bytes.size)
    }

    fun sendText(id: String, text: String, ctrl: Boolean = false, alt: Boolean = false) {
        if (text.isEmpty()) return
        val bytes = if (text.length == 1) {
            TerminalSignals.encodeChar(text[0], ctrl, alt)
        } else {
            TerminalSignals.encodeText(text, alt)
        }
        sendBytes(id, bytes)
    }

    fun sendKey(id: String, key: TerminalKey, ctrl: Boolean = false, alt: Boolean = false) {
        sendBytes(id, TerminalSignals.encodeKey(key, ctrl, alt))
    }

    fun setModifiers(ctrl: Boolean, alt: Boolean) {
        ctrlPressed = ctrl
        altPressed = alt
    }

    /**
     * Sends SIGINT to the foreground process group; a second call shortly after
     * for the same foreground group escalates to SIGKILL.
     */
    fun stopTab(id: String) {
        val session = sessions[id] ?: return
        if (!session.isRunning) return
        val shellPid = session.getPid()
        if (shellPid <= 0) return
        val statText = runCatching { File("/proc/$shellPid/stat").readText() }.getOrNull()
        val group = TerminalSignals.foregroundGroup(statText, shellPid)
        val now = SystemClock.elapsedRealtime()
        val previousAt = lastSigintAt[id]
        val previousGroup = lastSigintGroup[id]
        val escalate = previousAt != null && previousGroup == group && now - previousAt in 0..STOP_ESCALATE_MS
        val signal = if (escalate) {
            lastSigintAt.remove(id)
            lastSigintGroup.remove(id)
            OsConstants.SIGKILL
        } else {
            lastSigintAt[id] = now
            lastSigintGroup[id] = group
            OsConstants.SIGINT
        }
        val killed = runCatching {
            Os.kill(-group, signal)
            true
        }.getOrElse { error ->
            if (error is ErrnoException) {
                runCatching { Os.kill(group, signal); true }.getOrDefault(false)
            } else {
                false
            }
        }
        if (!killed && signal == OsConstants.SIGINT) {
            // Fall back to writing Ctrl+C through the PTY line discipline.
            sendBytes(id, TerminalSignals.CTRL_C.toByteArray(Charsets.UTF_8))
        }
    }

    fun stopAll() {
        sessions.keys.toList().forEach { stopTab(it) }
    }

    fun setTextSizeSp(sp: Int) {
        val density = appContext.resources.displayMetrics.scaledDensity
        textSizePx = (sp.coerceIn(8, 32) * density).toInt().coerceAtLeast(8)
        views.values.toList().forEach { view ->
            runCatching { view.setTextSize(textSizePx) }
        }
    }

    fun session(id: String): TerminalSession? = sessions[id]

    fun tabInfo(id: String): TabInfo? = infos[id]

    /** Attaches a Compose-hosted [TerminalView] to the session for [id]. */
    fun attachView(id: String, view: TerminalView) {
        val session = sessions[id] ?: return
        views[id] = view
        activeView = view
        view.setTerminalViewClient(viewClient)
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        runCatching { view.setTextSize(textSizePx) }
        view.attachSession(session)
        view.requestFocus()
        view.post { runCatching { view.updateSize() } }
    }

    fun detachView(id: String, view: TerminalView) {
        if (views[id] === view) views.remove(id)
        if (activeView === view) activeView = null
    }

    fun focusActiveView() {
        val view = activeView ?: return
        view.requestFocus()
        val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    fun dispose() {
        sessions.values.toList().forEach { runCatching { it.finishIfRunning() } }
        sessions.clear()
        sessionIds.clear()
        infos.clear()
        views.clear()
        activeView = null
        activeId = null
    }

    private fun onViewDetached(id: String) {
        val view = views.remove(id) ?: return
        if (activeView === view) activeView = null
    }

    private fun pickCwd(cwd: String?): String {
        if (!cwd.isNullOrBlank()) {
            val dir = File(cwd)
            if (dir.isDirectory && dir.canExecute()) return dir.absolutePath
        }
        return appContext.filesDir.absolutePath
    }

    private fun buildEnvironment(dir: String): Array<String> {
        val files = appContext.filesDir.absolutePath
        val cache = appContext.cacheDir.absolutePath
        return arrayOf(
            "PATH=/system/bin:/system/xbin:/vendor/bin:/product/bin",
            "HOME=$files",
            "PWD=$dir",
            "TMPDIR=$cache",
            "TERM=xterm-256color",
            "COLORTERM=truecolor",
            "LANG=en_US.UTF-8",
            "SHELL=/system/bin/sh",
            "USER=pocket",
            "ANDROID_ROOT=/system",
            "ANDROID_DATA=/data",
            "EXTERNAL_STORAGE=/sdcard",
        )
    }

    private fun updateInfo(id: String, transform: (TabInfo) -> TabInfo) {
        val info = infos[id] ?: return
        infos[id] = transform(info)
    }

    private fun notifyTabs() {
        val snapshotTabs = infos.values.toList()
        val currentActive = activeId
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener?.invoke(snapshotTabs, currentActive)
        } else {
            mainHandler.post { listener?.invoke(snapshotTabs, currentActive) }
        }
    }

    private inner class SessionClient(private val id: String) : TerminalSessionClient {
        override fun onTextChanged(session: TerminalSession) {
            val view = views[id] ?: return
            view.post { runCatching { view.onScreenUpdated() } }
        }

        override fun onTitleChanged(session: TerminalSession) {
            val info = infos[id] ?: return
            if (info.customTitle) return
            val newTitle = runCatching { session.getTitle() }.getOrNull()?.trim().orEmpty()
            if (newTitle.isEmpty() || newTitle == info.title) return
            val targetId = sessionIds[session] ?: id
            updateInfo(targetId) { it.copy(title = newTitle) }
            notifyTabs()
        }

        override fun onSessionFinished(session: TerminalSession) {
            updateInfo(id) {
                it.copy(running = false, exited = true, exitCode = runCatching { session.getExitStatus() }.getOrNull())
            }
            notifyTabs()
        }

        override fun onCopyTextToClipboard(session: TerminalSession, text: String?) = Unit

        override fun onPasteTextFromClipboard(session: TerminalSession) = Unit

        override fun onBell(session: TerminalSession) {
            updateInfo(id) { it.copy(bell = true) }
            notifyTabs()
        }

        override fun onColorsChanged(session: TerminalSession) = Unit

        override fun onTerminalCursorStateChange(state: Boolean) = Unit

        override fun getTerminalCursorStyle(): Int = TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK

        override fun logError(tag: String?, message: String?) {
            Log.e(tag ?: "PocketTerminal", message ?: "")
        }

        override fun logWarn(tag: String?, message: String?) {
            Log.w(tag ?: "PocketTerminal", message ?: "")
        }

        override fun logInfo(tag: String?, message: String?) = Unit

        override fun logDebug(tag: String?, message: String?) = Unit

        override fun logVerbose(tag: String?, message: String?) = Unit

        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
            Log.e(tag ?: "PocketTerminal", message ?: "", e)
        }

        override fun logStackTrace(tag: String?, e: Exception?) {
            Log.e(tag ?: "PocketTerminal", "terminal error", e)
        }
    }

    private val viewClient = object : TerminalViewClient {
        override fun onScale(scale: Float): Float = 1f

        override fun onSingleTapUp(e: MotionEvent) {
            focusActiveView()
        }

        override fun shouldBackButtonBeMappedToEscape(): Boolean = false

        override fun shouldEnforceCharBasedInput(): Boolean = true

        override fun shouldUseCtrlSpaceWorkaround(): Boolean = false

        override fun isTerminalViewSelected(): Boolean = true

        override fun copyModeChanged(copyMode: Boolean) = Unit

        override fun onKeyDown(keyCode: Int, event: KeyEvent, session: TerminalSession): Boolean = false

        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = false

        override fun onLongPress(event: MotionEvent): Boolean = false

        override fun readControlKey(): Boolean = ctrlPressed

        override fun readAltKey(): Boolean = altPressed

        override fun readShiftKey(): Boolean = false

        override fun readFnKey(): Boolean = false

        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
            if (ctrlPressed || altPressed) {
                ctrlPressed = false
                altPressed = false
                mainHandler.post { modifierListener?.invoke(false, false) }
            }
            return false
        }

        override fun onEmulatorSet() = Unit

        override fun logError(tag: String?, message: String?) {
            Log.e(tag ?: "PocketTerminal", message ?: "")
        }

        override fun logWarn(tag: String?, message: String?) {
            Log.w(tag ?: "PocketTerminal", message ?: "")
        }

        override fun logInfo(tag: String?, message: String?) = Unit

        override fun logDebug(tag: String?, message: String?) = Unit

        override fun logVerbose(tag: String?, message: String?) = Unit

        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
            Log.e(tag ?: "PocketTerminal", message ?: "", e)
        }

        override fun logStackTrace(tag: String?, e: Exception?) {
            Log.e(tag ?: "PocketTerminal", "terminal error", e)
        }
    }

    companion object {
        private const val STOP_ESCALATE_MS = 3000L
    }
}
