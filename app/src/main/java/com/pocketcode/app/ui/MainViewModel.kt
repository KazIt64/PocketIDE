package com.pocketcode.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.KeyEvent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pocketcode.app.AppContainer
import com.pocketcode.app.ads.AdManager
import com.pocketcode.app.ads.AdPassFeature
import com.pocketcode.app.data.projects.CursorPos
import com.pocketcode.app.data.projects.OpenedProject
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.data.projects.ProjectRepository
import com.pocketcode.app.data.projects.ProjectSession
import com.pocketcode.app.data.projects.Templates
import com.pocketcode.app.data.settings.AppSettings
import com.pocketcode.app.data.settings.CustomThemeConfig
import com.pocketcode.app.data.settings.ThemePreset
import com.pocketcode.app.data.settings.KeyAction
import com.pocketcode.app.data.settings.KeyBarConfig
import com.pocketcode.app.data.settings.KeyDef
import com.pocketcode.app.data.settings.SettingsRepository
import com.pocketcode.app.data.settings.ThemeMode
import com.pocketcode.app.data.runtimes.LinuxEnvManager
import com.pocketcode.app.data.update.AppUpdater
import com.pocketcode.app.data.update.UpdatePhase
import com.pocketcode.app.data.workspace.CodeSymbol
import com.pocketcode.app.data.workspace.ConflictDecision
import com.pocketcode.app.data.workspace.ConflictResolution
import com.pocketcode.app.data.workspace.ConflictResolver
import com.pocketcode.app.data.workspace.FileOpsPlanner
import com.pocketcode.app.data.workspace.ImportConflictChoice
import com.pocketcode.app.data.workspace.LocalState
import com.pocketcode.app.data.workspace.Lint
import com.pocketcode.app.data.workspace.LintDiagnostic
import com.pocketcode.app.data.workspace.MarkdownLinks
import com.pocketcode.app.data.workspace.MarkdownRenderer
import com.pocketcode.app.data.workspace.RemoteState
import com.pocketcode.app.data.workspace.SaveCoordinator
import com.pocketcode.app.data.workspace.SharePlanner
import com.pocketcode.app.data.workspace.StructureExtractor
import com.pocketcode.app.data.workspace.WorkspaceSyncer
import com.pocketcode.app.data.workspace.ZipCodec
import com.pocketcode.app.data.workspace.ZipImportPlanner
import com.pocketcode.app.data.workspace.run.AnsiParser
import com.pocketcode.app.data.workspace.run.EngineId
import com.pocketcode.app.data.workspace.run.InlineStdinLogic
import com.pocketcode.app.data.workspace.run.LanguageMapping
import com.pocketcode.app.data.workspace.run.OnlineLogic
import com.pocketcode.app.data.workspace.run.ProjectInfo
import com.pocketcode.app.data.workspace.run.RunCoordinator
import com.pocketcode.app.data.workspace.run.RunEngine
import com.pocketcode.app.data.workspace.run.RunEvent
import com.pocketcode.app.data.workspace.run.RunSession
import com.pocketcode.app.data.workspace.run.RunStatus
import com.pocketcode.app.data.workspace.run.SelectionResult
import com.pocketcode.app.data.workspace.run.SourceFile
import com.pocketcode.app.data.workspace.run.SqlMode
import com.pocketcode.app.data.workspace.terminal.TerminalEngine
import com.pocketcode.app.data.workspace.terminal.TerminalKey
import com.pocketcode.app.data.workspace.run.completion.CompletionContext
import com.pocketcode.app.data.workspace.run.completion.CompletionItem
import com.pocketcode.app.data.workspace.run.completion.CompletionManager
import com.pocketcode.app.designer.FormParseResult
import com.pocketcode.app.designer.SwingConverter
import com.pocketcode.app.designer.SwingForm
import com.pocketcode.app.designer.SwingFormModel
import com.pocketcode.app.designer.SwingJavaGenerator
import com.pocketcode.app.editor.Abbreviations
import com.pocketcode.app.editor.CodeFormatter
import com.pocketcode.app.editor.EditorTextOps
import com.pocketcode.app.editor.InlineSuggestions
import com.pocketcode.app.editor.InlineSuggestions.Suggestion
import com.pocketcode.app.editor.Languages
import com.pocketcode.app.editor.PocketColorScheme
import com.pocketcode.app.editor.TextSearch
import com.pocketcode.app.preview.MimeTypes
import com.pocketcode.app.preview.PreviewController
import com.pocketcode.app.preview.PreviewDevicePreset
import com.pocketcode.app.ui.editor.EditorController
import com.pocketcode.app.ui.panels.toWideTool
import com.pocketcode.app.ui.preview.openExternalBrowser
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(
    private val appContext: Context,
    private val settingsRepo: SettingsRepository,
    private val repo: ProjectRepository,
    private val syncer: WorkspaceSyncer,
    private val runCoordinator: RunCoordinator,
    val terminalEngine: TerminalEngine,
    private val linuxEnvManager: LinuxEnvManager,
    private val updater: AppUpdater,
    private val previewController: PreviewController,
    private val adManager: AdManager,
) : ViewModel() {

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private val saveCoordinator = SaveCoordinator(viewModelScope, ::savePathNow)

    private var controller: EditorController? = null
    private var appForeground = false
    private var pollJob: Job? = null
    private var suggestionJob: Job? = null
    private var findJob: Job? = null
    private var findInFilesJob: Job? = null
    private var lintJob: Job? = null
    private var completionJob: Job? = null
    private var sessionJob: Job? = null
    private var messageJob: Job? = null
    private var structureJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var updateInstallJob: Job? = null
    private var suppressSuggestion = false
    private var loadingEditor = false
    private var lastAppliedSettings: AppSettings? = null

    private var pendingNewProjectName: String? = null
    private var pendingNewProjectTemplateId: String = "html"
    private var pendingPassAction: (() -> Unit)? = null
    private var pendingCoinAction: (() -> Unit)? = null

    private val completionManager = CompletionManager()

    private var activeRun: RunSession? = null
    private var activeRunJob: Job? = null
    private val activeRunRaw = StringBuilder()
    private var activeRunEngine: EngineId? = null
    private val sqlConsoleRaw = StringBuilder()
    private var sqlTabCounter = 0
    private var sqlRunSession: RunSession? = null
    private var sqlRunJob: Job? = null

    private data class PendingImport(
        val targetPath: String,
        val bytes: ByteArray? = null,
        val uri: Uri? = null,
    )
    data class ZipExportRequest(val sourcePath: String, val suggestedName: String)

    private var importQueue: List<PendingImport> = emptyList()
    private var importIndex = 0
    private var importActive = false
    private var importFirstPath: String? = null
    private var importAdded = 0
    private var importReplaced = 0
    private var importSkipped = 0
    private var importExisting: MutableSet<String>? = null
    private var pendingExport: ZipExportRequest? = null
    private var lastImportChoiceAt = 0L
    private var markdownJob: Job? = null

    val importFilesRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val importZipRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val zipExportRequests = MutableSharedFlow<ZipExportRequest>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val dismissedRemote = HashMap<String, RemoteFingerprint>()
    private data class RemoteFingerprint(val state: RemoteState, val size: Long, val mtime: Long)

    private var conflictFingerprint: RemoteFingerprint? = null

    private val updatePrefs = appContext.getSharedPreferences(AppUpdater.UPDATE_PREFS, Context.MODE_PRIVATE)

    init {
        viewModelScope.launch {
            updater.state.collect { update ->
                _state.update { it.copy(update = update) }
                if (update.phase == com.pocketcode.app.data.update.UpdatePhase.AVAILABLE) {
                    adManager.preloadInterstitial()
                }
            }
        }
        viewModelScope.launch {
            linuxEnvManager.state.collect { runtime ->
                _state.update { it.copy(linuxRuntime = runtime) }
            }
        }
        viewModelScope.launch {
            previewController.state.collect { preview ->
                _state.update { it.copy(preview = preview) }
            }
        }
        viewModelScope.launch {
            adManager.state.collect { ads ->
                _state.update { it.copy(ads = ads) }
            }
        }
        viewModelScope.launch {
            settingsRepo.settings.collect { settings ->
                val previous = lastAppliedSettings
                _state.update { it.copy(settings = settings, settingsLoaded = true) }
                val editorChanged = previous == null ||
                    previous.theme != settings.theme ||
                    previous.classicUi != settings.classicUi ||
                    previous.customTheme != settings.customTheme ||
                    previous.fontSize != settings.fontSize ||
                    previous.tabSize != settings.tabSize ||
                    previous.wordWrap != settings.wordWrap ||
                    previous.lineNumbers != settings.lineNumbers ||
                    previous.largeText != settings.largeText
                if (previous != null &&
                    (previous.theme != settings.theme || previous.largeText != settings.largeText)
                ) {
                    refreshOpenMarkdownPreview(settings.theme == ThemeMode.DARCULA)
                }
                lastAppliedSettings = settings
                previewController.setSpaFallback(settings.previewSpaFallback)
                terminalEngine.setTextSizeSp(settings.fontSize)
                if (editorChanged) applySettingsToActiveController()
            }
        }
        viewModelScope.launch {
            syncer.events.collect { event ->
                when (event) {
                    is WorkspaceSyncer.Event.PushFinished -> {
                        val pending = syncer.pendingPushCount()
                        _state.update { st ->
                            st.copy(
                                pendingPushes = pending,
                                pushFailure = when {
                                    !event.success -> event.message ?: "Could not save ${event.path} to the folder"
                                    pending == 0 -> null
                                    else -> st.pushFailure
                                },
                            )
                        }
                    }
                }
            }
        }
        terminalEngine.listener = { tabs, activeId ->
            _state.update { st ->
                val active = activeId?.takeIf { id -> tabs.any { it.id == id } }
                st.copy(
                    terminalTabs = tabs,
                    activeTerminalId = active,
                )
            }
        }
        terminalEngine.modifierListener = { ctrl, alt ->
            _state.update { it.copy(terminalCtrl = ctrl, terminalAlt = alt) }
        }
        terminalEngine.setTextSizeSp(_state.value.settings.fontSize)
    }

    private val editorListener = object : EditorController.Listener {
        override fun onEditorTextChanged(text: String, fromUser: Boolean) {
            val path = controller?.currentPath ?: return
            val tab = _state.value.tabs.firstOrNull { it.path == path } ?: return
            if (tab.readOnly) return
            _state.update { st ->
                st.copy(tabs = st.tabs.map { if (it.path == path) it.copy(text = text) else it })
            }
            saveCoordinator.schedule(path, text.length)
            if (_state.value.compilerProblems.any { it.path == path }) {
                _state.update { st ->
                    st.copy(compilerProblems = st.compilerProblems.filterNot { it.path == path })
                }
                refreshEditorDiagnostics()
            }
            scheduleLint(path, tab.kind, text)
            refreshStructure(path)
            scheduleCompletion(path, text)
            if (_state.value.markdownPreview?.path == path) scheduleMarkdownPreviewRefresh(path, text)
            previewController.onFileChanged(path)
            if (fromUser && !suppressSuggestion) {
                scheduleSuggestion()
            } else {
                _state.update { it.copy(suggestion = null) }
            }
        }

        override fun onEditorSelectionChanged(
            leftLine: Int,
            leftCol: Int,
            rightLine: Int,
            rightCol: Int,
            selected: Boolean,
        ) {
            val path = controller?.currentPath ?: return
            _state.update { st ->
                st.copy(
                    tabs = st.tabs.map {
                        if (it.path == path) it.copy(cursorLine = leftLine, cursorCol = leftCol) else it
                    },
                )
            }
            if (!loadingEditor) schedulePersistSession()
            if (!selected && !suppressSuggestion && !loadingEditor) {
                scheduleSuggestion()
            } else if (selected) {
                _state.update { it.copy(suggestion = null) }
            }
        }
    }

    // --- Lifecycle ---

    fun onAppForeground() {
        appForeground = true
        startPolling()
        updater.onAppForeground()
        adManager.initialize()
        maybeAutoCheckForUpdates()
    }

    fun onAppBackground() {
        appForeground = false
        pollJob?.cancel()
        pollJob = null
        viewModelScope.launch {
            runCatching {
                flushDirty()
                syncer.awaitPending()
                persistSessionNow()
            }
        }
    }

    // --- App updates ---

    private fun maybeAutoCheckForUpdates() {
        val update = updater.state.value
        val checkable = update.phase == UpdatePhase.IDLE ||
            update.phase == UpdatePhase.UP_TO_DATE ||
            update.phase == UpdatePhase.AVAILABLE ||
            update.phase == UpdatePhase.MANUAL_REQUIRED ||
            update.phase == UpdatePhase.FAILED
        if (!checkable) return
        if (updateCheckJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val last = updatePrefs.getLong(AppUpdater.KEY_LAST_CHECK, 0L)
        if (last > 0L && now >= last && now - last < AppUpdater.AUTO_CHECK_INTERVAL_MS) return
        startUpdateCheck()
    }

    fun checkForUpdates() {
        if (updateCheckJob?.isActive == true) return
        startUpdateCheck()
    }

    private fun startUpdateCheck() {
        val dismissedTag = updatePrefs.getString(AppUpdater.KEY_DISMISSED_TAG, "").orEmpty()
        updateCheckJob = viewModelScope.launch {
            updater.checkForUpdates(dismissedTag)
        }
    }

    fun downloadUpdateWithAd(activity: Activity?) {
        if (updateDownloadJob?.isActive == true) return
        val update = updater.state.value
        if (update.release == null) return
        if (update.phase != UpdatePhase.AVAILABLE && update.phase != UpdatePhase.FAILED) return
        adManager.showUpdateInterstitial(activity) { downloadUpdate() }
    }

    fun downloadUpdate() {
        if (updateDownloadJob?.isActive == true) return
        val update = updater.state.value
        if (update.release == null) return
        if (update.phase != UpdatePhase.AVAILABLE && update.phase != UpdatePhase.FAILED) return
        updateDownloadJob = viewModelScope.launch { updater.downloadUpdate() }
    }

    fun cancelUpdateDownload() {
        updater.cancelDownload()
        updateDownloadJob?.cancel()
        updateDownloadJob = null
    }

    fun installUpdate() {
        val update = updater.state.value
        if (update.release == null) return
        if (update.phase != UpdatePhase.READY && update.phase != UpdatePhase.NEEDS_PERMISSION) return
        if (updateInstallJob?.isActive == true) return
        updateInstallJob = viewModelScope.launch { updater.installUpdate() }
    }

    fun openUpdateReleasePage() {
        val url = updater.state.value.release?.htmlUrl
            ?.takeIf { it.startsWith("https://") }
            ?: AppUpdater.RELEASES_PAGE
        val opened = runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!opened) showMessage("Couldn't open the release page in a browser.")
    }

    fun dismissUpdateBanner() {
        val tag = updater.state.value.release?.tagName ?: return
        updatePrefs.edit().putString(AppUpdater.KEY_DISMISSED_TAG, tag).apply()
        updater.dismissBanner()
    }

    fun handleEscape(): Boolean {
        val s = _state.value
        if (s.ads.coinPromptOpen) {
            dismissCodeCoinsPrompt()
            return true
        }
        if (s.ads.promptFeature != null) {
            dismissAdPassPrompt()
            return true
        }
        if (s.importConflict != null) {
            cancelImport()
            return true
        }
        if (s.conflict != null) {
            _state.update { it.copy(conflict = null) }
            conflictFingerprint = null
            return true
        }
        if (s.onlineConsentPrompt) {
            _state.update { it.copy(onlineConsentPrompt = false) }
            return true
        }
        if (s.overlay != null) {
            _state.update { it.copy(overlay = null) }
            return true
        }
        if (s.preview.viewSourcePath != null) {
            previewController.closeViewSource()
            return true
        }
        if (s.preview.lanShareDialogOpen) {
            previewController.closeLanShareDialog()
            return true
        }
        if (s.preview.visible) {
            previewController.hideUiKeepServer()
            return true
        }
        if (s.markdownPreview != null) {
            closeMarkdownPreview()
            return true
        }
        if (s.selectedPaths.isNotEmpty()) {
            clearSelection()
            return true
        }
        if (s.find.visible) {
            _state.update { it.copy(find = s.find.copy(visible = false)) }
            return true
        }
        if (s.drawerOpen) {
            _state.update { it.copy(drawerOpen = false) }
            return true
        }
        if (s.activePanel != null) {
            _state.update { it.copy(activePanel = null) }
            return true
        }
        if (s.sidebarTool != null) {
            _state.update { it.copy(sidebarTool = null) }
            return true
        }
        return false
    }

    fun acceptSuggestion(): Boolean {
        val s = _state.value
        val sug = s.suggestion ?: return false
        val c = controller ?: return false
        val tab = activeTab() ?: return false
        if (tab.path != sug.path || tab.readOnly) return false
        val text = c.editor.text.toString()
        val lines = text.lines()
        val line = lines.getOrNull(sug.line) ?: return false
        val from = sug.from.coerceIn(0, line.length)
        val to = sug.to.coerceIn(from, line.length)
        val newLine = line.substring(0, from) + sug.text + line.substring(to)
        val newText = lines.toMutableList().apply { this[sug.line] = newLine }.joinToString("\n")
        val cursorCol = (from + sug.cursorOffset).coerceIn(0, newLine.length)
        c.replaceRangeAndSelect(sug.line, from, sug.line, to, sug.text, sug.line, cursorCol, clearSuggestionRefresh = true)
        _state.update { st ->
            st.copy(
                suggestion = null,
                tabs = st.tabs.map {
                    if (it.path == tab.path) it.copy(text = newText, cursorLine = sug.line, cursorCol = cursorCol) else it
                },
            )
        }
        saveCoordinator.schedule(tab.path, newText.length)
        return true
    }

    fun handleTab(): Boolean {
        val s = _state.value
        if (s.overlay != null || s.conflict != null || s.importConflict != null) return false
        if (acceptSuggestion()) return true
        val tab = activeTab() ?: return false
        if (tab.readOnly) return false
        val c = controller ?: return false
        c.insertAtCursor("  ", 2)
        return true
    }

    fun dispatchShortcut(keyCode: Int, ctrl: Boolean, shift: Boolean, alt: Boolean): Boolean {
        val s = _state.value
        if (s.overlay != null || s.conflict != null || s.importConflict != null) return false
        if (ctrl && !alt) {
            when {
                !shift && keyCode == KeyEvent.KEYCODE_S -> {
                    saveAllNow()
                    return true
                }
                !shift && keyCode == KeyEvent.KEYCODE_P -> {
                    openQuickOpen()
                    return true
                }
                shift && keyCode == KeyEvent.KEYCODE_P -> {
                    _state.update { it.copy(overlay = Overlay.SearchEverywhere) }
                    return true
                }
                !shift && keyCode == KeyEvent.KEYCODE_F -> {
                    if (activeTab() != null) openFindInFile(false)
                    return true
                }
                shift && keyCode == KeyEvent.KEYCODE_F -> {
                    openFindInFiles(false)
                    return true
                }
                shift && keyCode == KeyEvent.KEYCODE_H -> {
                    openFindInFiles(true)
                    return true
                }
                !shift && keyCode == KeyEvent.KEYCODE_G -> {
                    openGoToLine()
                    return true
                }
                !shift && keyCode == KeyEvent.KEYCODE_W -> {
                    closeActiveTab()
                    return true
                }
                !shift && keyCode == KeyEvent.KEYCODE_B -> {
                    toggleProjectPanel()
                    return true
                }
                !shift && (keyCode == KeyEvent.KEYCODE_SLASH || keyCode == KeyEvent.KEYCODE_NUMPAD_DIVIDE) -> {
                    toggleComment()
                    return true
                }
            }
        }
        if (alt && !ctrl) {
            when (keyCode) {
                KeyEvent.KEYCODE_F -> {
                    if (shift) {
                        formatDocument()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    moveActiveLines(up = true)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (shift) duplicateActiveLines() else moveActiveLines(up = false)
                    return true
                }
            }
        }
        return false
    }

    private fun toggleProjectPanel() {
        val s = _state.value
        if (s.isWide) {
            _state.update { it.copy(sidebarTool = if (it.sidebarTool == WideTool.PROJECT) null else WideTool.PROJECT) }
        } else {
            openBottomPanel(Panel.FILES)
        }
    }

    private fun moveActiveLines(up: Boolean) {
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        val lines = c.lineTexts()
        if (lines.isEmpty()) return
        val startLine = if (c.hasSelection()) minOf(c.selectionStartLine(), c.selectionEndLine()) else c.cursorLine()
        val endLine = if (c.hasSelection()) maxOf(c.selectionStartLine(), c.selectionEndLine()) else c.cursorLine()
        val edit = if (up) {
            EditorTextOps.moveLineUp(lines.size, { lines[it] }, startLine, endLine, c.cursorCol())
        } else {
            EditorTextOps.moveLineDown(lines.size, { lines[it] }, startLine, endLine, c.cursorCol())
        }
        if (edit != null) c.applyLineEdit(edit)
    }

    private fun duplicateActiveLines() {
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        val lines = c.lineTexts()
        if (lines.isEmpty()) return
        val startLine = if (c.hasSelection()) minOf(c.selectionStartLine(), c.selectionEndLine()) else c.cursorLine()
        val endLine = if (c.hasSelection()) maxOf(c.selectionStartLine(), c.selectionEndLine()) else c.cursorLine()
        val edit = EditorTextOps.duplicateLineDown(lines.size, { lines[it] }, startLine, endLine, c.cursorCol())
        if (edit != null) c.applyLineEdit(edit)
    }

    fun activeTab(): EditorTab? {
        val ap = _state.value.activePath
        return _state.value.tabs.firstOrNull { it.path == ap }
    }

    // --- Save ---

    private suspend fun savePathNow(path: String) {
        val tab = _state.value.tabs.firstOrNull { it.path == path } ?: return
        if (tab.readOnly) return
        val textToSave = tab.text
        val ok = syncer.saveMirror(path, textToSave)
        if (!ok) {
            _state.update { it.copy(pushFailure = "Could not save $path locally") }
            return
        }
        syncer.enqueuePush(viewModelScope, path)
        _state.update { st ->
            st.copy(
                tabs = st.tabs.map { t ->
                    if (t.path == path && t.text == textToSave) t.copy(savedText = textToSave) else t
                },
                pendingPushes = syncer.pendingPushCount(),
            )
        }
        previewController.onFileChanged(path)
    }

    private suspend fun flushDirty() {
        val dirty = _state.value.tabs.filter { it.dirty }
        for (tab in dirty) savePathNow(tab.path)
    }

    fun saveAllNow() {
        if (_state.value.settings.formatOnSave) {
            formatActiveDocument(announce = false)
        }
        viewModelScope.launch {
            flushDirty()
        }
    }

    // --- Format document ---

    fun formatDocument() {
        formatActiveDocument(announce = true)
    }

    private fun formatActiveDocument(announce: Boolean): Boolean {
        val tab = activeTab() ?: return false
        if (tab.readOnly) {
            if (announce) showMessage("This file is read-only")
            return false
        }
        if (!Languages.hasFormat(tab.languageId)) {
            if (announce) showMessage("No formatter available for ${Languages.get(tab.languageId).name}")
            return false
        }
        val c = controller ?: return false
        if (c.currentPath != tab.path) return false
        val original = tab.text
        val formatted = CodeFormatter.format(
            original,
            tab.languageId,
            tabWidth = _state.value.settings.tabSize,
        )
        if (formatted == null) {
            if (announce) showMessage("Couldn't format ${tab.name} safely")
            return false
        }
        if (formatted == original) {
            if (announce) showMessage("Already formatted")
            return false
        }
        val oldLines = c.lineTexts()
        val lastLine = (oldLines.size - 1).coerceAtLeast(0)
        val lastCol = oldLines.getOrNull(lastLine)?.length ?: 0
        val newLines = formatted.split('\n')
        val cursorLine = tab.cursorLine.coerceIn(0, (newLines.size - 1).coerceAtLeast(0))
        val cursorCol = tab.cursorCol.coerceIn(0, newLines[cursorLine].length)
        c.applyLineEdit(
            EditorTextOps.LineEdit(
                startLine = 0,
                startCol = 0,
                endLine = lastLine,
                endCol = lastCol,
                replacement = formatted,
                newCursorLine = cursorLine,
                newCursorCol = cursorCol,
            ),
        )
        _state.update { st ->
            st.copy(
                tabs = st.tabs.map {
                    if (it.path == tab.path) {
                        it.copy(text = formatted, cursorLine = cursorLine, cursorCol = cursorCol)
                    } else {
                        it
                    }
                },
                suggestion = null,
                completionItems = emptyList(),
                completionPrefix = "",
                completionLine = -1,
                completionCol = -1,
            )
        }
        saveCoordinator.schedule(tab.path, formatted.length)
        clearCompilerDiagnostics(tab.path)
        scheduleLint(tab.path, tab.kind, formatted)
        refreshStructure(tab.path)
        if (_state.value.markdownPreview?.path == tab.path) {
            scheduleMarkdownPreviewRefresh(tab.path, formatted)
        }
        if (announce) showMessage("Formatted ${tab.name}")
        return true
    }

    // --- Completion ---

    private fun scheduleCompletion(path: String, text: String) {
        completionJob?.cancel()
        completionJob = viewModelScope.launch {
            delay(150)
            computeCompletion(path, text)
        }
    }

    private fun computeCompletion(path: String, text: String) {
        val tab = activeTab() ?: return
        val line = tab.cursorLine
        val col = tab.cursorCol
        if (line < 0 || col < 0 || line >= text.lines().count()) return

        val docLines = text.lines()
        val currentLine = docLines.elementAtOrElse(line) { "" }
        val maxCol = col.coerceAtMost(currentLine.length)
        val beforeCursor = currentLine.take(maxCol)
        val afterCursor = currentLine.substring(maxCol)

        var lastNonWord = -1
        for (i in beforeCursor.indices) {
            val ch = beforeCursor[i]
            if (!ch.isLetterOrDigit() && ch != '_' && ch != '$' && ch != '.' && ch != '-') {
                lastNonWord = i
            }
        }
        val currentWord = beforeCursor.substring(lastNonWord + 1)

        if (currentWord.isEmpty()) {
            _state.update { it.copy(completionItems = emptyList(), completionPrefix = "", completionLine = -1, completionCol = -1) }
            return
        }

        val charBefore = if (beforeCursor.isEmpty()) '\n' else beforeCursor.last()
        val charAfter = if (afterCursor.isEmpty()) '\n' else afterCursor.first()

        val ctx = CompletionContext(
            text = text,
            line = line,
            col = col,
            languageId = tab.kind,
            prefix = beforeCursor,
            suffix = afterCursor,
            currentWord = currentWord,
            charBefore = charBefore,
            charAfter = charAfter,
        )

        val completions = completionManager.provide(tab.kind, ctx)
        if (completions.isEmpty()) {
            _state.update { it.copy(completionItems = emptyList(), completionPrefix = "", completionLine = -1, completionCol = -1) }
        } else {
            _state.update {
                it.copy(
                    completionItems = completions,
                    completionPrefix = currentWord,
                    completionLine = line,
                    completionCol = col - currentWord.length,
                )
            }
        }
    }

    fun acceptCompletion(item: CompletionItem) {
        val c = controller ?: return
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val text = c.editor.text.toString()
        val docLines = text.lines()
        val currentLine = docLines.elementAtOrElse(tab.cursorLine) { "" }
        val col = tab.cursorCol.coerceIn(0, currentLine.length)
        val beforeCursor = currentLine.take(col)
        var lastNonWord = -1
        for (i in beforeCursor.indices) {
            val ch = beforeCursor[i]
            if (!ch.isLetterOrDigit() && ch != '_' && ch != '$' && ch != '.' && ch != '-') {
                lastNonWord = i
            }
        }
        val prefixLen = lastNonWord + 1
        val suffix = currentLine.substring(col)
        val newLine = currentLine.substring(0, prefixLen) + item.insertText + suffix
        val newCol = prefixLen + item.insertText.length
        val newText = docLines.mapIndexed { i, l -> if (i == tab.cursorLine) newLine else l }.joinToString("\n")

        c.replaceRangeAndSelect(
            tab.cursorLine, prefixLen, tab.cursorLine, col,
            item.insertText, tab.cursorLine, newCol,
            clearSuggestionRefresh = true,
        )
        _state.update { st ->
            st.copy(
                tabs = st.tabs.map { t ->
                    if (t.path == tab.path) t.copy(text = newText, cursorLine = tab.cursorLine, cursorCol = newCol) else t
                },
                completionItems = emptyList(),
                completionPrefix = "",
                completionLine = -1,
                completionCol = -1,
            )
        }
    }

    fun dismissCompletion() {
        _state.update { it.copy(completionItems = emptyList(), completionPrefix = "", completionLine = -1, completionCol = -1) }
    }

    // --- Project / Folder Picker ---

    fun requestOpenFolderPicker() {
        if (!adManager.canAffordFolderOpen()) {
            pendingCoinAction = { folderPickerRequests.tryEmit(Unit) }
            adManager.openCoinPrompt(com.pocketcode.app.ads.CodeCoinPolicy.OPEN_FOLDER_COST_TENTHS)
            return
        }
        folderPickerRequests.tryEmit(Unit)
    }

    fun onFolderPicked(uri: Uri?) {
        if (uri == null) {
            pendingNewProjectName = null
            return
        }
        if (pendingNewProjectName != null) {
            createProjectFromTemplate(uri)
        } else {
            openProject(uri)
        }
    }

    fun openProject(uri: Uri) {
        if (!adManager.canAffordFolderOpen()) {
            pendingCoinAction = { openProject(uri) }
            adManager.openCoinPrompt(com.pocketcode.app.ads.CodeCoinPolicy.OPEN_FOLDER_COST_TENTHS)
            return
        }
        pendingNewProjectName = null
        viewModelScope.launch {
            _state.update { it.copy(loadingProject = true, message = null) }
            val previous = _state.value.project
            pollJob?.cancel()
            pollJob = null
            runCatching {
                flushDirty()
                syncer.awaitPending()
            }
            syncer.detach()
            val result = repo.openProject(uri)
            if (result.isSuccess) {
                adManager.spendFolderOpen()
                val opened = result.getOrThrow()
                syncer.attach(WorkspaceSyncer.ProjectRef(opened.projectId, opened.uri, opened.name))
                conflictFingerprint = null
                dismissedRemote.clear()
                clearFileTransientState()
                resetRuntimeForProjectSwitch()
                val session = _state.value.settings.projectSessions[opened.projectId]
                _state.update {
                    it.copy(
                        project = opened,
                        loadingProject = false,
                        files = emptyList(),
                        tabs = emptyList(),
                        activePath = null,
                        expandedDirs = session?.expandedDirs?.toSet() ?: emptySet(),
                        selectedDir = "",
                        overlay = null,
                        conflict = null,
                        selectedPaths = emptySet(),
                        clipboard = null,
                        importConflict = null,
                        markdownPreview = null,
                        find = FindUiState(),
                        findInFiles = FindInFilesUiState(),
                        structure = emptyList(),
                        structurePath = null,
                        problems = emptyList(),
                        compilerProblems = emptyList(),
                        runConsole = RunConsoleUi(),
                        terminalTabs = emptyList(),
                        activeTerminalId = null,
                        terminalCtrl = false,
                        terminalAlt = false,
                        sqlWorkspace = SqlWorkspaceUi(),
                        suggestion = null,
                        completionItems = emptyList(),
                        completionLine = -1,
                        completionCol = -1,
                        activePanel = null,
                        sidebarTool = null,
                        drawerOpen = false,
                        providerUnreachable = false,
                        pendingPushes = 0,
                        pushFailure = null,
                        message = null,
                    )
                }
                loadProjectFiles(opened)
                restoreSession(opened, session)
                settingsRepo.addRecent(opened.uri, opened.name)
                _state.update { it.copy(loadingProject = false) }
                startPolling()
            } else {
                if (previous != null) {
                    syncer.attach(WorkspaceSyncer.ProjectRef(previous.projectId, previous.uri, previous.name))
                    startPolling()
                }
                _state.update {
                    it.copy(
                        loadingProject = false,
                        message = "Failed to open project: ${result.exceptionOrNull()?.message}",
                    )
                }
            }
        }
    }

    private suspend fun restoreSession(opened: OpenedProject, session: ProjectSession?) {
        if (session == null) return
        val validPaths = _state.value.files.filter { it.size != -1L }.map { it.path }.toSet()
        val restored = ArrayList<String>()
        for (path in session.openTabs) {
            if (path !in validPaths) continue
            if (_state.value.tabs.any { it.path == path }) continue
            val tab = buildTabFromMirror(opened, path, session.cursorByPath[path]) ?: continue
            _state.update { st ->
                if (st.project?.projectId != opened.projectId) st
                else st.copy(tabs = st.tabs + tab)
            }
            restored += path
        }
        val active = session.activeFile?.takeIf { it in restored } ?: restored.firstOrNull()
        if (active != null) {
            _state.update { it.copy(activePath = active) }
            _state.value.tabs.firstOrNull { it.path == active }?.let { loadTabIntoEditor(it) }
            val cursor = session.cursorByPath[active]
            if (cursor != null) {
                controller?.selectRange(cursor.line, cursor.column, cursor.line, cursor.column, scroll = false)
            }
        }
    }

    private suspend fun loadProjectFiles(opened: OpenedProject) {
        val files = repo.listMirror(opened.projectId)
        _state.update { st ->
            if (st.project?.projectId == opened.projectId) st.copy(files = files, loadingProject = false) else st
        }
    }

    private fun loadProjectFilesAsync(opened: OpenedProject) {
        viewModelScope.launch { loadProjectFiles(opened) }
    }

    fun openRecent(uri: String) {
        viewModelScope.launch {
            val recent = _state.value.settings.recents.firstOrNull { it.uri == uri } ?: return@launch
            openProject(Uri.parse(recent.uri))
        }
    }

    fun removeRecent(uri: String) {
        viewModelScope.launch { settingsRepo.removeRecent(uri) }
    }

    fun togglePinnedWelcome(uri: String) {
        viewModelScope.launch {
            val item = _state.value.settings.recents.firstOrNull { it.uri == uri }
                ?.let { PinnedItem(id = it.uri, name = it.name, language = "", time = it.lastOpened, projectUri = it.uri, projectName = it.name, path = "") }
                ?: return@launch
            settingsRepo.togglePinned(item)
        }
    }

    fun removePinned(id: String) {
        viewModelScope.launch { settingsRepo.removePinned(id) }
    }

    fun togglePinnedCurrentProject() {
        val s = _state.value
        val project = s.project ?: return
        viewModelScope.launch {
            val item = PinnedItem(id = project.uri, name = project.name, language = "", time = System.currentTimeMillis(), projectUri = project.uri, projectName = project.name, path = "")
            settingsRepo.togglePinned(item)
        }
    }

    // --- New File / Folder / Project ---

    fun openNewFileDialog(parentDir: String) {
        _state.update { it.copy(overlay = Overlay.Input(action = InputAction.NewFile(parentDir), title = "New file", initial = "", hint = "File name, e.g. index.html")) }
    }

    fun openNewFolderDialog(parentDir: String) {
        _state.update { it.copy(overlay = Overlay.Input(action = InputAction.NewFolder(parentDir), title = "New folder", initial = "", hint = "Folder name, e.g. src")) }
    }

    fun openNewProjectDialog() {
        if (!adManager.canAffordCreateTemplate()) {
            pendingCoinAction = { openNewProjectDialog() }
            adManager.openCoinPrompt(com.pocketcode.app.ads.CodeCoinPolicy.CREATE_TEMPLATE_COST_TENTHS)
            return
        }
        _state.update { it.copy(overlay = Overlay.Input(action = InputAction.NewProject, title = "New project from template", initial = "", hint = "Project name, e.g. my-website")) }
    }

    fun setNewProjectTemplateId(id: String) {
        _state.update { it.copy(newProjectTemplateId = id) }
    }

    fun confirmInput(action: InputAction, result: String) {
        if (result.isBlank()) return
        when (action) {
            is InputAction.NewFile -> {
                val parent = action.parentDir
                val path = if (parent.isBlank()) result.trim() else "$parent/${result.trim()}"
                viewModelScope.launch { createFile(path) }
            }
            is InputAction.NewFolder -> {
                val parent = action.parentDir
                val path = if (parent.isBlank()) result.trim() else "$parent/${result.trim()}"
                viewModelScope.launch { createFolder(path) }
            }
            is InputAction.NewProject -> {
                pendingNewProjectName = result.trim()
                pendingNewProjectTemplateId = _state.value.newProjectTemplateId
                folderPickerRequests.tryEmit(Unit)
                showMessage("Choose where to create \"${result.trim()}\"")
            }
            is InputAction.Rename -> {
                viewModelScope.launch { renameFile(action.path, result.trim()) }
            }
            is InputAction.RenameTerminal -> {
                terminalEngine.renameTab(action.id, result.trim())
            }
        }
        closeOverlay()
    }

    fun closeOverlay() {
        _state.update { it.copy(overlay = null) }
    }

    fun createProjectFromTemplate(uri: Uri) {
        val name = pendingNewProjectName ?: run {
            openProject(uri)
            return
        }
        if (!adManager.canAffordCreateTemplate()) {
            pendingCoinAction = { createProjectFromTemplate(uri) }
            adManager.openCoinPrompt(com.pocketcode.app.ads.CodeCoinPolicy.CREATE_TEMPLATE_COST_TENTHS)
            return
        }
        pendingNewProjectName = null
        val templateId = pendingNewProjectTemplateId
        viewModelScope.launch {
            showMessage("Creating project \"$name\"…")
            val previous = _state.value.project
            pollJob?.cancel()
            pollJob = null
            runCatching {
                flushDirty()
                syncer.awaitPending()
            }
            syncer.detach()
            val opened = repo.openProject(uri)
            if (opened.isFailure) {
                if (previous != null) {
                    syncer.attach(WorkspaceSyncer.ProjectRef(previous.projectId, previous.uri, previous.name))
                    startPolling()
                }
                showMessage("Failed to create project: ${opened.exceptionOrNull()?.message}")
                return@launch
            }
            val base = opened.getOrThrow()
            val template = Templates.template(templateId) ?: Templates.ALL.first()
            val files = Templates.filesFor(template, name)
            val error = repo.createProjectInTree(base.projectId, base.uri, name, files)
            if (error != null) {
                if (previous != null) {
                    syncer.attach(WorkspaceSyncer.ProjectRef(previous.projectId, previous.uri, previous.name))
                    startPolling()
                }
                showMessage(error)
                return@launch
            }
            adManager.spendCreateTemplate()
            syncer.attach(WorkspaceSyncer.ProjectRef(base.projectId, base.uri, base.name))
            conflictFingerprint = null
            dismissedRemote.clear()
            clearFileTransientState()
            resetRuntimeForProjectSwitch()
            val folder = repo.sanitizeName(name)
            _state.update {
                it.copy(
                    project = base,
                    loadingProject = false,
                    files = emptyList(),
                    tabs = emptyList(),
                    activePath = null,
                    expandedDirs = setOf(folder),
                    selectedDir = folder,
                    overlay = null,
                    conflict = null,
                    selectedPaths = emptySet(),
                    clipboard = null,
                    importConflict = null,
                    markdownPreview = null,
                    find = FindUiState(),
                    findInFiles = FindInFilesUiState(),
                    structure = emptyList(),
                    structurePath = null,
                    problems = emptyList(),
                    compilerProblems = emptyList(),
                    runConsole = RunConsoleUi(),
                    terminalTabs = emptyList(),
                    activeTerminalId = null,
                    terminalCtrl = false,
                    terminalAlt = false,
                    sqlWorkspace = SqlWorkspaceUi(),
                    suggestion = null,
                    completionItems = emptyList(),
                    completionLine = -1,
                    completionCol = -1,
                    activePanel = null,
                    sidebarTool = null,
                    drawerOpen = false,
                    providerUnreachable = false,
                    pendingPushes = 0,
                    pushFailure = null,
                )
            }
            loadProjectFiles(base)
            settingsRepo.addRecent(base.uri, base.name)
            openFile("$folder/${template.main}")
            startPolling()
            showMessage("Created project \"$name\"")
        }
    }

    private suspend fun createFile(path: String) {
        val project = _state.value.project ?: return
        if (_state.value.files.any { it.path == path }) {
            showMessage("\"${path.substringAfterLast('/')}\" already exists")
            return
        }
        val parentDir = path.substringBeforeLast('/', "")
        if (parentDir.isNotEmpty() && parentDir != path) {
            val changed = syncer.hasRemoteChangesUnder(parentDir)
            if (changed == null) {
                _state.update { it.copy(providerUnreachable = true) }
                showMessage("Can't reach the project folder.")
                return
            }
            if (changed) {
                showMessage("That folder has changes not yet synced. Retry sync first.")
                return
            }
            if (!syncer.createRemoteDir(parentDir)) {
                _state.update { it.copy(providerUnreachable = true) }
                showMessage("Couldn't create the folder in the project folder.")
                return
            }
            repo.createLocalDir(project.projectId, parentDir)
        }
        if (!repo.writeLocalText(project.projectId, path, "")) {
            showMessage("Couldn't create the file locally.")
            return
        }
        if (!syncer.pushText(path, "")) {
            repo.deleteLocal(project.projectId, path)
            _state.update { it.copy(providerUnreachable = true) }
            showMessage("Couldn't create \"${path.substringAfterLast('/')}\" in the project folder.")
            return
        }
        loadProjectFiles(project)
        openFile(path)
    }

    private suspend fun createFolder(path: String) {
        val project = _state.value.project ?: return
        if (_state.value.files.any { it.path == path }) {
            showMessage("\"${path.substringAfterLast('/')}\" already exists")
            return
        }
        val parentDir = path.substringBeforeLast('/', "")
        if (parentDir.isNotEmpty() && parentDir != path) {
            val changed = syncer.hasRemoteChangesUnder(parentDir)
            if (changed == null) {
                _state.update { it.copy(providerUnreachable = true) }
                showMessage("Can't reach the project folder.")
                return
            }
            if (changed) {
                showMessage("That folder has changes not yet synced. Retry sync first.")
                return
            }
        }
        if (!syncer.createRemoteDir(path)) {
            _state.update { it.copy(providerUnreachable = true) }
            showMessage("Couldn't create the folder in the project folder.")
            return
        }
        if (!repo.createLocalDir(project.projectId, path)) {
            showMessage("Couldn't create the folder locally.")
            return
        }
        loadProjectFiles(project)
    }

    private suspend fun renameFile(oldPath: String, newName: String) {
        val project = _state.value.project ?: return
        val parent = oldPath.substringBeforeLast('/', "")
        val newPath = if (parent.isEmpty()) newName else "$parent/$newName"
        if (newPath == oldPath) return
        if (_state.value.files.any { it.path == newPath }) {
            showMessage("\"$newName\" already exists")
            return
        }
        val changed = syncer.hasRemoteChangesUnder(oldPath)
        if (changed == null) {
            _state.update { it.copy(providerUnreachable = true) }
            showMessage("Can't reach the project folder.")
            return
        }
        if (changed) {
            showMessage("This item has changes not yet synced. Retry sync before renaming.")
            return
        }
        val isDir = _state.value.files.firstOrNull { it.path == oldPath }?.size == -1L
        if (!syncer.renameRemote(oldPath, newName)) {
            _state.update { it.copy(providerUnreachable = true) }
            showMessage("Couldn't rename in the project folder.")
            return
        }
        if (!repo.renameLocal(project.projectId, oldPath, newPath)) {
            showMessage("Renamed in the folder but couldn't update the local copy.")
            loadProjectFiles(project)
            return
        }
        _state.value.tabs.filter { it.path == oldPath || (isDir && it.path.startsWith("$oldPath/")) }
            .forEach { saveCoordinator.cancel(it.path) }
        _state.update { st ->
            fun remap(p: String): String = when {
                p == oldPath -> newPath
                isDir && p.startsWith("$oldPath/") -> newPath + p.removePrefix(oldPath)
                else -> p
            }
            val tabs = st.tabs.map { t ->
                if (t.path == oldPath || (isDir && t.path.startsWith("$oldPath/"))) {
                    t.copy(path = remap(t.path))
                } else {
                    t
                }
            }
            st.copy(
                tabs = tabs,
                activePath = st.activePath?.let { remap(it) },
                expandedDirs = st.expandedDirs.map { remap(it) }.toSet(),
                selectedDir = remap(st.selectedDir),
                structurePath = st.structurePath?.let { remap(it) },
                compilerProblems = st.compilerProblems.map { d ->
                    d.path?.let { remap(it) }?.let { d.copy(path = it) } ?: d
                },
                selectedPaths = st.selectedPaths.map { remap(it) }.toSet(),
                clipboard = st.clipboard?.let { cb -> cb.copy(paths = cb.paths.map { remap(it) }) },
                markdownPreview = st.markdownPreview?.let { p ->
                    if (p.path == oldPath || (isDir && p.path.startsWith("$oldPath/"))) null else p
                },
            )
        }
        _state.value.activeTab?.let { loadTabIntoEditor(it) }
        runCatching { syncer.rebuildSnapshot() }
        loadProjectFiles(project)
        schedulePersistSession()
    }

    fun closeProject() {
        viewModelScope.launch {
            pollJob?.cancel()
            pollJob = null
            pendingNewProjectName = null
            runCatching {
                flushDirty()
                syncer.awaitPending()
            }
            syncer.detach()
            saveCoordinator.cancelAll()
            conflictFingerprint = null
            dismissedRemote.clear()
            clearFileTransientState()
            resetRuntimeForProjectSwitch()
            _state.update {
                it.copy(
                    project = null,
                    files = emptyList(),
                    tabs = emptyList(),
                    activePath = null,
                    expandedDirs = emptySet(),
                    selectedDir = "",
                    structure = emptyList(),
                    structurePath = null,
                    problems = emptyList(),
                    compilerProblems = emptyList(),
                    suggestion = null,
                    completionItems = emptyList(),
                    completionLine = -1,
                    completionCol = -1,
                    overlay = null,
                    conflict = null,
                    selectedPaths = emptySet(),
                    clipboard = null,
                    importConflict = null,
                    markdownPreview = null,
                    find = FindUiState(),
                    findInFiles = FindInFilesUiState(),
                    drawerOpen = false,
                    activePanel = null,
                    sidebarTool = null,
                    runConsole = RunConsoleUi(),
                    terminalTabs = emptyList(),
                    activeTerminalId = null,
                    terminalCtrl = false,
                    terminalAlt = false,
                    sqlWorkspace = SqlWorkspaceUi(),
                    providerUnreachable = false,
                    pendingPushes = 0,
                    pushFailure = null,
                    message = null,
                )
            }
        }
    }

    // --- Tabs ---

    fun selectTab(path: String) {
        val s = _state.value
        val tab = s.tabs.firstOrNull { it.path == path } ?: return
        if (s.activePath == path) {
            if (controller?.currentPath != path) loadTabIntoEditor(tab)
            return
        }
        val prev = s.activeTab
        _state.update {
            it.copy(
                activePath = path,
                markdownPreview = if (it.markdownPreview?.path == path) it.markdownPreview else null,
            )
        }
        if (prev != null && prev.dirty) {
            saveCoordinator.cancel(prev.path)
            viewModelScope.launch { savePathNow(prev.path) }
        }
        loadTabIntoEditor(tab)
        schedulePersistSession()
    }

    private fun loadTabIntoEditor(tab: EditorTab) {
        val c = controller ?: return
        val settings = _state.value.settings
        loadingEditor = true
        try {
            c.load(
                EditorController.LoadRequest(
                    path = tab.path,
                    text = tab.text,
                    highlightKind = tab.kind,
                    palette = paletteFor(settings),
                    settings = settings,
                    cursorLine = tab.cursorLine,
                    cursorCol = tab.cursorCol,
                ),
            )
        } finally {
            loadingEditor = false
        }
        if (_state.value.problems.any { it.path != tab.path }) {
            _state.update { it.copy(problems = emptyList()) }
        }
        c.applyDiagnostics(tab.path, _state.value.diagnosticsFor(tab.path))
        scheduleLint(tab.path, tab.kind, tab.text)
    }

    fun closeTab(path: String) {
        val s = _state.value
        val tab = s.tabs.firstOrNull { it.path == path } ?: return
        saveCoordinator.cancel(path)
        if (tab.dirty) {
            viewModelScope.launch {
                if (syncer.saveMirror(path, tab.text)) {
                    syncer.enqueuePush(viewModelScope, path)
                    _state.update { it.copy(pendingPushes = syncer.pendingPushCount()) }
                }
            }
        }
        _state.update { st ->
            val tabs = st.tabs.filter { it.path != path }
            val activePath = if (st.activePath == path) tabs.firstOrNull()?.path else st.activePath
            st.copy(
                tabs = tabs,
                activePath = activePath,
                markdownPreview = if (st.markdownPreview?.path == path) null else st.markdownPreview,
            )
        }
        _state.value.activeTab?.let { loadTabIntoEditor(it) }
        schedulePersistSession()
    }

    fun closeActiveTab() {
        val ap = _state.value.activePath
        if (ap != null) closeTab(ap)
    }

    fun goToLine(line: Int) {
        val c = controller ?: return
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val content = c.editor.text.toString()
        val target = line.coerceIn(1, content.lines().size) - 1
        c.selectRange(target, 0, target, 0)
    }

    fun quickOpenItems(): List<ProjectFile> {
        val s = _state.value
        return s.files.filter { it.size != -1L }.sortedBy { it.path.lowercase() }
    }

    // --- Palette commands ---

    sealed interface PaletteCommand {
        val id: String
        val title: String
        val subtitle: String
    }

    data class CommandItem(
        override val id: String,
        override val title: String,
        override val subtitle: String = "",
        val run: () -> Unit,
    ) : PaletteCommand

    fun paletteCommands(): List<CommandItem> {
        val s = _state.value
        val hasProject = s.project != null
        val hasTab = s.activeTab != null
        val list = ArrayList<CommandItem>()
        list += CommandItem("open_folder", "Open folder\u2026", "Choose a project folder", { requestOpenFolderPicker() })
        if (hasProject) {
            list += CommandItem("save_all", "Save all", "Write dirty tabs now", { saveAllNow() })
            list += CommandItem("new_file", "New file\u2026", "Create a file", { openNewFileDialog("") })
            list += CommandItem("new_folder", "New folder\u2026", "Create a folder", { openNewFolderDialog("") })
            list += CommandItem("new_project", "New project from template\u2026", "Create a project from a template", { openNewProjectDialog() })
            list += CommandItem("import_files", "Import files\u2026", "Copy files into the selected folder", { requestImportFiles() })
            list += CommandItem("import_zip", "Import ZIP\u2026", "Extract a ZIP into the selected folder", { requestImportZip() })
            list += CommandItem("export_zip", "Export project as ZIP\u2026", "Save a ZIP to the folder picker", { requestExportZip("") })
            list += CommandItem("toggle_hidden", if (s.settings.showHidden) "Hide hidden files" else "Show hidden files", "Dot files and folders", { toggleHiddenFiles() })
            list += CommandItem("find_files", "Find in files", "Search project contents", { openFindInFiles(false) })
            list += CommandItem("replace_files", "Replace in files", "Replace across project", { openFindInFiles(true) })
            list += CommandItem("quick_open", "Go to file\u2026", "Ctrl+P", { openQuickOpen() })
            list += CommandItem("live_preview", "Live Preview (Run app)", "Local HTTP server with live reload", { runAppPreview() })
            list += CommandItem("preview_browser", "Open preview in browser", "Start server and open in external browser", { openPreviewInBrowser() })
            list += CommandItem("swing_designer", "Design UI (Swing)", "Visual Java Swing form designer", { openSwingDesigner() })
            list += CommandItem("sql_workspace", "SQL workspace", "Schema tree, query editor and result grid", { openSqlWorkspace() })
            list += CommandItem("close_project", "Close project", "Return to welcome", { closeProject() })
        }
        if (hasTab) {
            list += CommandItem("save", "Save", "Ctrl+S", { saveAllNow() })
            list += CommandItem("find", "Find in file", "Ctrl+F", { openFindInFile(false) })
            list += CommandItem("replace", "Replace in file", "Find and replace", { openFindInFile(true) })
            list += CommandItem("goto_line", "Go to line\u2026", "Ctrl+G", { openGoToLine() })
            list += CommandItem("close_tab", "Close tab", "Ctrl+W", { closeActiveTab() })
            list += CommandItem("toggle_comment", "Toggle comment", "Ctrl+\u002f", { toggleComment() })
            list += CommandItem("format_document", "Format document", "Shift+Alt+F", { formatDocument() })
            if (s.activePath?.let { MarkdownLinks.hasMarkdownExtension(it) } == true) {
                list += CommandItem("preview_markdown", "Preview Markdown", "Split view on wide screens", { toggleMarkdownPreview() })
            }
            if (s.activePath?.endsWith(".java", ignoreCase = true) == true) {
                list += CommandItem("import_swing_java", "Import Swing (.java) → Designer", "Convert Swing Java file to .form.json", { importSwingJava() })
            }
            list += CommandItem("share_file", "Share current file", "Send through another app", { shareCurrentFile() })
        }
        list += CommandItem("runtimes", "Runtimes\u2026", "Offline Linux runtime and online runner", { openRuntimes() })
        list += CommandItem(
            "theme",
            "Toggle theme",
            if (s.settings.classicUi) "Darcula / IntelliJ Light" else "Studio Dark / Studio Light",
            { toggleTheme() },
        )
        list += CommandItem("customize_theme", "Customize theme colors\u2026", "Presets, accent, editor and syntax colors", { openThemeCustomizer() })
        list += CommandItem("keybar", "Key bar settings\u2026", "Customize keys per language", { openKeyBarSettings() })
        list += CommandItem("shortcuts", "Keyboard shortcuts", "Hardware and key bar reference", { openShortcuts() })
        list += CommandItem("settings", "Settings", "Editor, appearance, files", { openSettings() })
        return list
    }

    fun runCommand(id: String) {
        paletteCommands().firstOrNull { it.id == id }?.run?.invoke()
    }

    fun openGoToLine(line: Int = 0) {
        _state.update { it.copy(overlay = Overlay.GoToLine) }
        if (line > 0) {
            goToLine(line)
        }
    }

    // --- File Tree ---

    private suspend fun buildTabFromMirror(project: OpenedProject, path: String, cursor: CursorPos?): EditorTab? {
        val read = repo.readLocal(project.projectId, path)
        if (!read.exists) {
            showMessage("File not found: $path")
            return null
        }
        if (read.binary) {
            showMessage("Cannot open binary file: $path")
            return null
        }
        if (read.tooLarge) {
            showMessage("File is too large to edit: $path")
            return null
        }
        val ext = path.substringAfterLast('.', "").lowercase()
        val kind = Languages.byExtension[ext] ?: "txt"
        val text = read.text ?: ""
        return EditorTab(
            path = path,
            text = text,
            savedText = text,
            languageId = kind,
            kind = kind,
            cursorLine = cursor?.line ?: 0,
            cursorCol = cursor?.column ?: 0,
        )
    }

    fun openFile(path: String) {
        val s = _state.value
        val project = s.project ?: return
        if (s.tabs.any { it.path == path }) {
            selectTab(path)
            return
        }
        viewModelScope.launch {
            val cursor = _state.value.settings.projectSessions[project.projectId]?.cursorByPath?.get(path)
            val tab = buildTabFromMirror(project, path, cursor) ?: return@launch
            if (_state.value.project?.projectId != project.projectId) return@launch
            _state.update { st ->
                if (st.tabs.any { it.path == path }) st else st.copy(tabs = st.tabs + tab)
            }
            selectTab(path)
        }
    }

    fun toggleDir(path: String) {
        _state.update { st ->
            val expanded = st.expandedDirs
            val next = if (expanded.contains(path)) expanded - path else expanded + path
            st.copy(expandedDirs = next)
        }
        schedulePersistSession()
    }

    fun selectDirectory(path: String) {
        _state.update { it.copy(selectedDir = path) }
    }

    fun revealDirectory(path: String) {
        _state.update { st ->
            st.copy(expandedDirs = st.expandedDirs + path, selectedDir = path)
        }
        schedulePersistSession()
    }

    fun refreshTree() {
        val project = _state.value.project ?: return
        loadProjectFilesAsync(project)
    }

    fun openRenameDialog(path: String) {
        _state.update { it.copy(overlay = Overlay.Input(action = InputAction.Rename(path), title = "Rename", initial = path.substringAfterLast('/'), hint = "New name")) }
    }

    fun openDeleteConfirm(path: String) {
        openDeleteConfirm(listOf(path))
    }

    fun openDeleteConfirm(paths: List<String>) {
        val clean = FileOpsPlanner.minimalPaths(paths)
        if (clean.isEmpty()) return
        _state.update { it.copy(overlay = Overlay.ConfirmDelete(clean)) }
    }

    fun openDeleteSelectionConfirm() {
        val selected = _state.value.selectedPaths.toList()
        if (selected.isEmpty()) return
        openDeleteConfirm(selected)
    }

    fun confirmDelete(paths: List<String>) {
        val targets = FileOpsPlanner.minimalPaths(paths)
        if (targets.isEmpty()) return
        val project = _state.value.project ?: return
        closeOverlay()
        viewModelScope.launch {
            var deletedAny = false
            for (path in targets) {
                val isDir = _state.value.files.firstOrNull { it.path == path }?.size == -1L
                val changed = syncer.hasRemoteChangesUnder(path)
                if (changed == null) {
                    _state.update { it.copy(providerUnreachable = true) }
                    showMessage("Can't reach the project folder.")
                    break
                }
                if (changed) {
                    showMessage("This item has changes not yet synced. Retry sync before deleting.")
                    continue
                }
                _state.value.tabs.filter { it.path == path || (isDir && it.path.startsWith("$path/")) }
                    .forEach { saveCoordinator.cancel(it.path) }
                if (!syncer.deleteRemote(path)) {
                    _state.update { it.copy(providerUnreachable = true) }
                    showMessage("Couldn't delete from the project folder.")
                    break
                }
                repo.deleteLocal(project.projectId, path)
                syncer.forgetSnapshotPaths(listOf(path))
                removePathFromState(path, includeChildren = isDir)
                deletedAny = true
            }
            if (deletedAny) loadProjectFiles(project)
            clearSelection()
        }
    }

    private fun removePathFromState(path: String, includeChildren: Boolean) {
        _state.update { st ->
            val matches: (String) -> Boolean = { p -> p == path || (includeChildren && p.startsWith("$path/")) }
            val removedActive = st.activePath?.let(matches) == true
            val tabs = st.tabs.filterNot { matches(it.path) }
            val activePath = if (removedActive) tabs.firstOrNull()?.path else st.activePath
            st.copy(
                tabs = tabs,
                activePath = activePath,
                files = st.files.filterNot { matches(it.path) },
                expandedDirs = st.expandedDirs.filterNot { matches(it) }.toSet(),
                selectedDir = if (matches(st.selectedDir)) "" else st.selectedDir,
                selectedPaths = st.selectedPaths.filterNot { matches(it) }.toSet(),
                clipboard = st.clipboard?.let { cb -> cb.copy(paths = cb.paths.filterNot { matches(it) }) }
                    ?.takeIf { it.paths.isNotEmpty() },
                markdownPreview = st.markdownPreview?.takeIf { !matches(it.path) },
            )
        }
        _state.value.activeTab?.let { loadTabIntoEditor(it) }
        schedulePersistSession()
    }

    // --- File tree selection / clipboard ---

    fun beginSelection(path: String) {
        _state.update { it.copy(selectedPaths = it.selectedPaths + path) }
    }

    fun toggleSelection(path: String) {
        _state.update { st ->
            val next = if (path in st.selectedPaths) st.selectedPaths - path else st.selectedPaths + path
            st.copy(selectedPaths = next)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedPaths = emptySet()) }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboard = null) }
    }

    private fun actionPaths(path: String?): List<String> {
        val s = _state.value
        if (path == null) return FileOpsPlanner.minimalPaths(s.selectedPaths)
        return if (s.selectedPaths.size > 1 && path in s.selectedPaths) {
            FileOpsPlanner.minimalPaths(s.selectedPaths)
        } else {
            listOf(path)
        }
    }

    fun setClipboardFor(path: String? = null, cut: Boolean) {
        val paths = actionPaths(path)
        if (paths.isEmpty()) return
        _state.update { it.copy(clipboard = FileClipboard(paths, cut), selectedPaths = emptySet()) }
        val verb = if (cut) "Cut" else "Copied"
        showMessage("$verb ${paths.size} item${if (paths.size == 1) "" else "s"}")
    }

    fun copySelection() = setClipboardFor(null, cut = false)

    fun cutSelection() = setClipboardFor(null, cut = true)

    fun copyPathText(path: String) = copyPathsText(listOf(path))

    fun copyPathsText(paths: List<String>) {
        val clean = paths.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            showMessage("Clipboard unavailable.")
            return
        }
        cm.setPrimaryClip(ClipData.newPlainText("Path", clean.joinToString("\n")))
        showMessage(if (clean.size == 1) "Copied path: ${clean[0]}" else "Copied ${clean.size} paths")
    }

    fun pasteClipboard() {
        val s = _state.value
        val project = s.project ?: return
        val clipboard = s.clipboard ?: run {
            showMessage("Clipboard is empty.")
            return
        }
        val paths = FileOpsPlanner.minimalPaths(clipboard.paths)
        if (paths.isEmpty()) return
        val destDir = s.selectedDir
        viewModelScope.launch {
            if (_state.value.tabs.any { it.dirty }) flushDirty()
            val existing = currentPathSet().toMutableSet()
            var pasted = 0
            var failed = 0
            for (source in paths) {
                if (_state.value.project?.projectId != project.projectId) return@launch
                val sourceMeta = _state.value.files.firstOrNull { it.path == source }
                if (sourceMeta == null) {
                    failed++
                    continue
                }
                val isDir = sourceMeta.size == -1L
                val rawTarget = FileOpsPlanner.moveDestination(source, destDir, isDir)
                if (rawTarget == null) {
                    showMessage("Can't paste a folder inside itself.")
                    failed++
                    continue
                }
                val target = FileOpsPlanner.uniquePath(rawTarget, existing)
                val copied = syncer.copyTree(source, target, viewModelScope)
                if (copied < 0) {
                    failed++
                    continue
                }
                FileOpsPlanner.addWithParents(target, existing)
                pasted++
                if (clipboard.cut) {
                    val matches: (String) -> Boolean = { it == source || (isDir && it.startsWith("$source/")) }
                    if (!_state.value.files.any { it.path == source }) continue
                    val changed = syncer.hasRemoteChangesUnder(source)
                    if (changed == null) {
                        _state.update { it.copy(providerUnreachable = true) }
                        showMessage("Copied ${FileOpsPlanner.nameOf(source)}, but kept the original (folder unreachable).")
                        continue
                    }
                    if (changed) {
                        showMessage("Copied ${FileOpsPlanner.nameOf(source)}, but kept the original because it changed remotely.")
                        continue
                    }
                    _state.value.tabs.filter { matches(it.path) }.forEach { saveCoordinator.cancel(it.path) }
                    if (!syncer.deleteRemote(source)) {
                        _state.update { it.copy(providerUnreachable = true) }
                        showMessage("Copied, but couldn't remove the original ${FileOpsPlanner.nameOf(source)}.")
                        continue
                    }
                    repo.deleteLocal(project.projectId, source)
                    syncer.forgetSnapshotPaths(listOf(source))
                    removePathFromState(source, includeChildren = isDir)
                    existing.removeAll { matches(it) }
                }
            }
            if (clipboard.cut) _state.update { it.copy(clipboard = null) }
            _state.update { it.copy(pendingPushes = syncer.pendingPushCount()) }
            loadProjectFiles(project)
            when {
                pasted > 0 && failed == 0 -> showMessage("Pasted $pasted item${if (pasted == 1) "" else "s"}")
                pasted > 0 -> showMessage("Pasted $pasted item(s), $failed failed")
                failed > 0 -> showMessage("Couldn't paste ${clipboard.paths.size} item(s).")
            }
        }
    }

    fun duplicatePath(path: String) {
        val s = _state.value
        val project = s.project ?: return
        val isDir = s.files.firstOrNull { it.path == path }?.size == -1L
        val existing = currentPathSet()
        val destination = FileOpsPlanner.uniquePath(
            FileOpsPlanner.joinPath(FileOpsPlanner.parentOf(path), FileOpsPlanner.nameOf(path)),
            existing,
        )
        viewModelScope.launch {
            if (_state.value.tabs.any { it.dirty && (it.path == path || (isDir && it.path.startsWith("$path/"))) }) {
                flushDirty()
            }
            val copied = syncer.copyTree(path, destination, viewModelScope)
            if (copied < 0) {
                showMessage("Couldn't duplicate ${FileOpsPlanner.nameOf(path)}.")
                return@launch
            }
            _state.update { it.copy(pendingPushes = syncer.pendingPushCount()) }
            loadProjectFiles(project)
            showMessage("Duplicated as ${FileOpsPlanner.nameOf(destination)}")
            if (!isDir) openFile(destination)
        }
    }

    fun deleteSelection() {
        openDeleteSelectionConfirm()
    }

    fun toggleHiddenFiles() {
        viewModelScope.launch {
            settingsRepo.setShowHidden(!_state.value.settings.showHidden)
        }
    }

    // --- Import / export / share ---

    fun requestImportFiles() {
        if (_state.value.project == null) return
        importFilesRequests.tryEmit(Unit)
    }

    fun requestImportZip() {
        if (_state.value.project == null) return
        importZipRequests.tryEmit(Unit)
    }

    fun onImportFilesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val project = _state.value.project ?: return
        if (importActive) {
            showMessage("An import is already in progress.")
            return
        }
        val destDir = _state.value.selectedDir
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    val rawName = displayNameForUri(uri)
                        ?: uri.lastPathSegment?.substringAfterLast('/')
                        ?: "imported"
                    val safeName = FileOpsPlanner.safeDisplayName(rawName)
                    PendingImport(FileOpsPlanner.joinPath(destDir, safeName), uri = uri)
                }
            }
            if (_state.value.project?.projectId != project.projectId) return@launch
            if (items.isEmpty()) {
                showMessage("Nothing to import.")
                return@launch
            }
            if (items.size > MAX_IMPORT_FILES) {
                showMessage("Too many files selected (max $MAX_IMPORT_FILES).")
                return@launch
            }
            resetImportCounters()
            importActive = true
            importExisting = currentPathSet().toMutableSet()
            processImports(items, 0, firstChoice = null, autoChoice = null)
        }
    }

    fun onImportZipPicked(uri: Uri?) {
        if (uri == null) return
        val project = _state.value.project ?: return
        if (importActive) {
            showMessage("An import is already in progress.")
            return
        }
        val destDir = _state.value.selectedDir
        viewModelScope.launch {
            val bytes = readUriBytes(uri, MAX_ZIP_IMPORT_BYTES)
            if (_state.value.project?.projectId != project.projectId) return@launch
            if (bytes == null) {
                showMessage("Couldn't read the ZIP file (or it is too large).")
                return@launch
            }
            val items: List<PendingImport> = try {
                val contents = withContext(Dispatchers.Default) {
                    ZipCodec.readZip(
                        bytes,
                        maxEntries = ZipImportPlanner.MAX_ENTRIES,
                        maxEntryBytes = ZipImportPlanner.MAX_ENTRY_BYTES,
                        maxTotalBytes = ZipImportPlanner.MAX_TOTAL_BYTES,
                    )
                }
                val planned = withContext(Dispatchers.Default) {
                    ZipImportPlanner.withPrefix(destDir, ZipImportPlanner.plan(contents.entries))
                }
                planned.map { PendingImport(it.relativePath, bytes = it.bytes) }
            } catch (e: Exception) {
                showMessage("ZIP import failed: ${e.message ?: "invalid archive"}")
                return@launch
            }
            if (items.isEmpty()) {
                showMessage("ZIP archive has no files to import.")
                return@launch
            }
            resetImportCounters()
            importActive = true
            importExisting = currentPathSet().toMutableSet()
            processImports(items, 0, firstChoice = null, autoChoice = null)
        }
    }

    private suspend fun readUriBytes(uri: Uri, maxBytes: Int): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return@use null
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    private fun displayNameForUri(uri: Uri): String? {
        if (uri.scheme != "content") return null
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            }
        }.getOrNull()
    }

    private fun resetImportCounters() {
        importFirstPath = null
        importAdded = 0
        importReplaced = 0
        importSkipped = 0
        importExisting = null
    }

    private suspend fun processImports(
        items: List<PendingImport>,
        startIndex: Int,
        firstChoice: ImportConflictChoice?,
        autoChoice: ImportConflictChoice?,
    ) {
        val project = _state.value.project ?: return
        val existing = importExisting ?: currentPathSet().toMutableSet().also { importExisting = it }
        var forced = firstChoice
        var i = startIndex
        while (i < items.size) {
            if (_state.value.project?.projectId != project.projectId) return
            val item = items[i]
            val target = item.targetPath
            val targetMeta = _state.value.files.firstOrNull { it.path == target }
            val collision = target in existing
            val choice = when {
                forced != null -> forced
                collision -> autoChoice
                else -> null
            }
            forced = null
            if (collision && choice == null) {
                importQueue = items
                importIndex = i
                _state.update { st ->
                    st.copy(
                        importConflict = ImportConflictUi(
                            targetPath = target,
                            sourceName = FileOpsPlanner.nameOf(target),
                            index = i + 1,
                            total = items.size,
                            isDirectory = targetMeta?.size == -1L,
                        ),
                    )
                }
                return
            }
            val resolved = when {
                !collision -> target
                choice == null -> target
                choice == ImportConflictChoice.REPLACE && targetMeta?.size == -1L ->
                    FileOpsPlanner.uniquePath(target, existing)
                else -> FileOpsPlanner.resolveImport(target, existing, choice)
            }
            if (resolved == null) {
                importSkipped++
                i++
                continue
            }
            val bytes = item.bytes ?: item.uri?.let { readUriBytes(it, MAX_IMPORT_FILE_BYTES) }
            if (_state.value.project?.projectId != project.projectId) return
            if (bytes == null || bytes.size > MAX_IMPORT_FILE_BYTES) {
                importSkipped++
                i++
                continue
            }
            val replacedExisting = collision && resolved == target
            if (syncer.writeNewFile(resolved, bytes, viewModelScope)) {
                FileOpsPlanner.addWithParents(resolved, existing)
                if (replacedExisting) {
                    importReplaced++
                    refreshReplacedTab(resolved, bytes)
                } else {
                    importAdded++
                }
                if (importFirstPath == null && bytes.size <= 1_000_000 &&
                    ProjectRepository.decodeTextOrNull(bytes) != null
                ) {
                    importFirstPath = resolved
                }
            } else {
                importSkipped++
            }
            i++
        }
        finishImport(project)
    }

    private fun refreshReplacedTab(path: String, bytes: ByteArray) {
        val text = ProjectRepository.decodeTextOrNull(bytes) ?: return
        saveCoordinator.cancel(path)
        var updated: EditorTab? = null
        var wasActive = false
        _state.update { st ->
            val index = st.tabs.indexOfFirst { it.path == path }
            if (index < 0) return@update st
            wasActive = st.activePath == path
            val tabs = st.tabs.mapIndexed { idx, tab ->
                if (idx == index) {
                    tab.copy(text = text, savedText = text, cursorLine = 0, cursorCol = 0)
                        .also { updated = it }
                } else {
                    tab
                }
            }
            st.copy(tabs = tabs)
        }
        val fresh = updated
        if (wasActive && fresh != null) loadTabIntoEditor(fresh)
        if (_state.value.markdownPreview?.path == path) scheduleMarkdownPreviewRefresh(path, text)
    }

    fun resolveImportConflict(choice: ImportConflictChoice, applyToAll: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastImportChoiceAt < 300L) return
        val queue = importQueue
        val start = importIndex
        if (!importActive || queue.isEmpty() || start !in queue.indices) {
            _state.update { it.copy(importConflict = null) }
            return
        }
        lastImportChoiceAt = now
        importIndex = -1
        _state.update { it.copy(importConflict = null) }
        viewModelScope.launch {
            processImports(
                items = queue,
                startIndex = start,
                firstChoice = choice,
                autoChoice = if (applyToAll) choice else null,
            )
        }
    }

    fun cancelImport() {
        val project = _state.value.project
        val imported = importAdded + importReplaced
        importQueue = emptyList()
        importIndex = 0
        importExisting = null
        importActive = false
        _state.update { it.copy(importConflict = null, pendingPushes = syncer.pendingPushCount()) }
        if (project != null && imported > 0) {
            viewModelScope.launch { loadProjectFiles(project) }
        }
        showMessage(if (imported > 0) "Import cancelled after $imported file(s)" else "Import cancelled")
    }

    private suspend fun finishImport(project: OpenedProject) {
        val first = importFirstPath
        val imported = importAdded + importReplaced
        val replaced = importReplaced
        val skipped = importSkipped
        importQueue = emptyList()
        importIndex = 0
        importExisting = null
        importActive = false
        _state.update { it.copy(importConflict = null, pendingPushes = syncer.pendingPushCount()) }
        loadProjectFiles(project)
        val message = if (imported == 0) {
            "No files imported" + if (skipped > 0) " ($skipped skipped)" else ""
        } else {
            buildString {
                append("Imported $imported file${if (imported == 1) "" else "s"}")
                if (replaced > 0) append(" ($replaced replaced)")
                if (skipped > 0) append(", $skipped skipped")
            }
        }
        showMessage(message)
        if (first != null) openFile(first)
    }

    fun requestExportZip(sourcePath: String) {
        val s = _state.value
        val project = s.project ?: return
        val clean = sourcePath.trim('/')
        val base = FileOpsPlanner.zipBaseName(clean, project.name)
        val request = ZipExportRequest(sourcePath = clean, suggestedName = "$base.zip")
        pendingExport = request
        zipExportRequests.tryEmit(request)
    }

    fun onZipExportPicked(uri: Uri?) {
        val request = pendingExport
        pendingExport = null
        if (uri == null || request == null) return
        val project = _state.value.project ?: return
        viewModelScope.launch {
            val bytes = buildZipBytes(project, request.sourcePath)
            if (bytes == null) {
                showMessage("Couldn't build the ZIP archive.")
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
                }.getOrDefault(false)
            }
            if (ok) showMessage("Exported ${request.suggestedName}") else showMessage("Couldn't write the ZIP to that location.")
        }
    }

    private suspend fun buildZipBytes(project: OpenedProject, sourcePath: String): ByteArray? {
        try {
            if (_state.value.tabs.any { it.dirty }) flushDirty()
            return withContext(Dispatchers.Default) {
                val source = sourcePath.trim('/')
                val files = repo.listMirror(project.projectId).filter { file ->
                    file.size != -1L && FileOpsPlanner.isUnder(file.path, source)
                }
                val entries = LinkedHashMap<String, ByteArray>()
                for (file in files) {
                    if (_state.value.project?.projectId != project.projectId) return@withContext null
                    val bytes = repo.readMirrorBytes(project.projectId, file.path) ?: continue
                    val relative = when {
                        source.isEmpty() -> file.path
                        file.path == source -> FileOpsPlanner.nameOf(file.path)
                        else -> file.path.removePrefix("$source/")
                    }
                    if (relative.isNotEmpty()) entries[relative] = bytes
                }
                ZipCodec.writeZipBytes(entries)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
    }

    fun shareCurrentFile() {
        val path = _state.value.activePath
        if (path == null) {
            showMessage("Open a file to share.")
            return
        }
        sharePath(path)
    }

    fun sharePath(path: String) {
        val s = _state.value
        val project = s.project ?: return
        viewModelScope.launch {
            val isDir = s.files.firstOrNull { it.path == path }?.size == -1L
            val name = if (isDir) {
                SharePlanner.zipShareName(FileOpsPlanner.nameOf(path))
            } else {
                SharePlanner.safeFileName(FileOpsPlanner.nameOf(path))
            }
            val bytes: ByteArray? = if (isDir) {
                buildZipBytes(project, path)
            } else {
                val tab = s.tabs.firstOrNull { it.path == path }
                if (tab != null && tab.dirty) {
                    tab.text.toByteArray(Charsets.UTF_8)
                } else {
                    repo.readMirrorBytes(project.projectId, path)
                }
            }
            if (_state.value.project?.projectId != project.projectId) return@launch
            if (bytes == null) {
                showMessage("Couldn't read ${FileOpsPlanner.nameOf(path)} to share.")
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(appContext.cacheDir, "shared").apply { mkdirs() }
                    dir.listFiles()?.forEach { if (it.isFile) it.delete() }
                    val file = File(dir, name)
                    file.writeBytes(bytes)
                    val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = SharePlanner.mimeTypeFor(name)
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, name)
                        clipData = ClipData.newUri(appContext.contentResolver, name, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    appContext.startActivity(
                        Intent.createChooser(intent, "Share $name").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    true
                }.getOrDefault(false)
            }
            if (!ok) showMessage("Couldn't open the share sheet.")
        }
    }

    // --- Markdown preview ---

    fun toggleMarkdownPreview() {
        val path = _state.value.activePath ?: return
        if (_state.value.markdownPreview?.path == path) {
            closeMarkdownPreview()
        } else {
            openMarkdownPreview(path)
        }
    }

    fun openMarkdownPreview(path: String) {
        if (!MarkdownLinks.hasMarkdownExtension(path)) return
        val s = _state.value
        val tab = s.tabs.firstOrNull { it.path == path }
        if (tab != null) {
            if (s.activePath != path) selectTab(path)
            showMarkdownPreview(path, tab.text)
            return
        }
        val project = s.project ?: return
        viewModelScope.launch {
            val built = buildTabFromMirror(project, path, null) ?: return@launch
            if (_state.value.project?.projectId != project.projectId) return@launch
            _state.update { st ->
                if (st.tabs.any { it.path == path }) st else st.copy(tabs = st.tabs + built)
            }
            selectTab(path)
            val latest = _state.value.tabs.firstOrNull { it.path == path } ?: built
            showMarkdownPreview(latest.path, latest.text)
        }
    }

    private fun showMarkdownPreview(path: String, text: String) {
        val s = _state.value
        val project = s.project ?: return
        renderMarkdownPreview(project, path, text, darkTheme = s.settings.theme == ThemeMode.DARCULA)
    }

    private fun renderMarkdownPreview(
        project: OpenedProject,
        path: String,
        text: String,
        darkTheme: Boolean,
    ) {
        val mirrorRoot = repo.mirrorRoot(project.projectId).absolutePath
        val html = MarkdownLinks.rewriteForPreview(
            MarkdownRenderer.render(text, darkTheme = darkTheme),
            docPath = path,
            mirrorRoot = mirrorRoot,
        )
        val baseUrl = MarkdownLinks.mirrorBaseUrl(mirrorRoot, path)
        _state.update { st ->
            if (st.project?.projectId != project.projectId) return@update st
            val keepFull = st.markdownPreview?.takeIf { it.path == path }?.fullScreen
            val fullScreen = when {
                !st.isWide -> true
                keepFull != null -> keepFull
                else -> false
            }
            st.copy(
                markdownPreview = MarkdownPreviewUi(
                    path = path,
                    html = html,
                    baseUrl = baseUrl,
                    fullScreen = fullScreen,
                ),
            )
        }
    }

    private fun refreshOpenMarkdownPreview(darkTheme: Boolean? = null) {
        val s = _state.value
        val preview = s.markdownPreview ?: return
        val project = s.project ?: return
        val tab = s.tabs.firstOrNull { it.path == preview.path } ?: return
        renderMarkdownPreview(
            project = project,
            path = preview.path,
            text = tab.text,
            darkTheme = darkTheme ?: (s.settings.theme == ThemeMode.DARCULA),
        )
    }

    fun closeMarkdownPreview() {
        markdownJob?.cancel()
        markdownJob = null
        _state.update { it.copy(markdownPreview = null) }
    }

    fun setMarkdownFullScreen(full: Boolean) {
        _state.update { st ->
            val preview = st.markdownPreview ?: return@update st
            st.copy(markdownPreview = preview.copy(fullScreen = if (st.isWide) full else true))
        }
    }

    private fun scheduleMarkdownPreviewRefresh(path: String, text: String) {
        markdownJob?.cancel()
        markdownJob = viewModelScope.launch {
            delay(300)
            if (_state.value.markdownPreview?.path == path) showMarkdownPreview(path, text)
        }
    }

    fun openPreviewWorkspacePath(target: String) {
        val s = _state.value
        val clean = target.trim('/')
        if (clean.isEmpty()) return
        val exists = s.files.any { it.path == clean && it.size != -1L } ||
            s.tabs.any { it.path == clean }
        if (!exists) {
            showMessage("File not found: $clean")
            return
        }
        if (MarkdownLinks.hasMarkdownExtension(clean)) {
            openMarkdownPreview(clean)
        } else {
            openFile(clean)
            if (!s.isWide) closeMarkdownPreview()
        }
    }

    fun handleMarkdownLink(href: String) {
        val preview = _state.value.markdownPreview ?: return
        val trimmed = href.trim()
        if (MarkdownLinks.isExternal(trimmed)) {
            val external = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
            val ok = runCatching {
                appContext.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(external)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
            if (!ok) showMessage("No app can open $trimmed")
            return
        }
        if (MarkdownLinks.isAnchorOnly(trimmed)) return
        val target = MarkdownLinks.resolveWorkspacePath(preview.path, trimmed)
        if (target == null) {
            showMessage("Can't open $href")
            return
        }
        openPreviewWorkspacePath(target)
    }

    private fun currentPathSet(): Set<String> {
        return _state.value.files.mapTo(HashSet()) { it.path }
    }

    private fun clearFileTransientState() {
        importQueue = emptyList()
        importIndex = 0
        importActive = false
        resetImportCounters()
        pendingExport = null
        markdownJob?.cancel()
        markdownJob = null
    }

    // --- Panels ---

    fun openBottomPanel(panel: Panel) {
        _state.update { st ->
            if (st.isWide) {
                st.copy(sidebarTool = panel.toWideTool(), activePanel = null, drawerOpen = false)
            } else if (panel == Panel.FILES) {
                st.copy(drawerOpen = true, activePanel = null)
            } else {
                st.copy(activePanel = panel, drawerOpen = false)
            }
        }
    }

    fun closeBottomPanel() {
        _state.update { it.copy(activePanel = null) }
    }

    fun attachEditor(controller: EditorController) {
        this.controller = controller
        controller.listener = editorListener
        _state.value.activeTab?.let { loadTabIntoEditor(it) }
    }

    fun detachEditor(controller: EditorController) {
        controller.listener = null
        if (this.controller === controller) {
            this.controller = null
        }
    }

    fun openProjectPanel() {
        openBottomPanel(Panel.FILES)
    }

    // --- Shell ---

    fun setWideLayout(wide: Boolean) {
        _state.update { st ->
            val preview = st.markdownPreview
            if (preview != null && !wide && !preview.fullScreen) {
                st.copy(isWide = wide, markdownPreview = preview.copy(fullScreen = true))
            } else {
                st.copy(isWide = wide)
            }
        }
    }

    fun setDrawerOpen(open: Boolean) {
        _state.update { it.copy(drawerOpen = open) }
    }

    fun setSidebarTool(tool: WideTool?) {
        _state.update { it.copy(sidebarTool = tool, activePanel = null, drawerOpen = false) }
    }

    // --- Find / Replace in File ---

    fun openFindInFile(replace: Boolean) {
        val tab = activeTab() ?: return
        val s = _state.value
        _state.update {
            it.copy(
                find = it.find.copy(
                    visible = true,
                    showReplace = replace,
                ),
            )
        }
        if (s.find.query.isNotEmpty()) {
            onFindQueryChanged(s.find.query)
        } else {
            _state.update {
                it.copy(find = it.find.copy(matches = emptyList(), currentIndex = -1, invalidRegex = false))
            }
        }
    }

    fun onFindQueryChanged(query: String) {
        val s = _state.value
        val text = controller?.editor?.text?.toString() ?: activeTab()?.text ?: ""
        val invalidRegex = s.find.regex && query.isNotEmpty() && runCatching { Regex(query) }.isFailure
        val matches = if (invalidRegex || query.isEmpty()) {
            emptyList()
        } else {
            TextSearch.findAll(text, query, s.find.caseSensitive, s.find.regex)
        }
        val current = if (matches.isNotEmpty()) 0 else -1
        _state.update {
            it.copy(
                find = it.find.copy(
                    query = query,
                    matches = matches,
                    currentIndex = current,
                    invalidRegex = invalidRegex,
                ),
            )
        }
        if (current >= 0) selectFindMatch(current)
    }

    private fun selectFindMatch(index: Int) {
        val s = _state.value
        val match = s.find.matches.getOrNull(index) ?: return
        val c = controller ?: return
        val text = c.editor.text.toString()
        c.selectOffsets(text, match.start, match.end)
    }

    fun findNext() {
        val s = _state.value
        val matches = s.find.matches
        if (matches.isEmpty()) return
        val next = if (s.find.currentIndex < 0) 0 else (s.find.currentIndex + 1) % matches.size
        _state.update { it.copy(find = it.find.copy(currentIndex = next)) }
        selectFindMatch(next)
    }

    fun findPrevious() {
        val s = _state.value
        val matches = s.find.matches
        if (matches.isEmpty()) return
        val prev = if (s.find.currentIndex < 0) matches.size - 1 else (s.find.currentIndex - 1 + matches.size) % matches.size
        _state.update { it.copy(find = it.find.copy(currentIndex = prev)) }
        selectFindMatch(prev)
    }

    private fun lineColFor(text: String, pos: Int): Pair<Int, Int> = TextSearch.offsetToLineCol(text, pos)

    fun closeFindInFile() {
        _state.update { it.copy(find = it.find.copy(visible = false)) }
    }

    fun onReplaceQueryChanged(query: String) {
        _state.update { it.copy(find = it.find.copy(replacement = query)) }
    }

    fun replaceCurrentMatch() {
        val s = _state.value
        val idx = s.find.currentIndex
        if (idx !in s.find.matches.indices) return
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        val match = s.find.matches[idx]
        val text = c.editor.text.toString()
        val (sl, sc) = lineColFor(text, match.start)
        val (el, ec) = lineColFor(text, match.end)
        val replacement = s.find.replacement
        val newText = text.substring(0, match.start) + replacement + text.substring(match.end)
        val (nl, nc) = lineColFor(newText, match.start + replacement.length)
        c.replaceRangeAndSelect(sl, sc, el, ec, replacement, nl, nc, clearSuggestionRefresh = true)
        _state.update { st ->
            st.copy(tabs = st.tabs.map { if (it.path == tab.path) it.copy(text = newText, cursorLine = nl, cursorCol = nc) else it })
        }
        saveCoordinator.schedule(tab.path, newText.length)
        clearCompilerDiagnostics(tab.path)
        scheduleLint(tab.path, tab.kind, newText)
        refreshStructure(tab.path)
        onFindQueryChanged(s.find.query)
    }

    fun replaceAllMatches() {
        val s = _state.value
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        if (s.find.query.isEmpty()) return
        val text = c.editor.text.toString()
        val newText = TextSearch.replaceAll(text, s.find.query, s.find.replacement, s.find.caseSensitive, s.find.regex) ?: return
        if (newText == text) {
            onFindQueryChanged(s.find.query)
            return
        }
        val lastLine = text.count { it == '\n' }
        val lastCol = text.substringAfterLast('\n').length
        c.replaceRangeAndSelect(0, 0, lastLine, lastCol, newText, 0, 0, clearSuggestionRefresh = true)
        _state.update { st ->
            st.copy(tabs = st.tabs.map { if (it.path == tab.path) it.copy(text = newText, cursorLine = 0, cursorCol = 0) else it })
        }
        saveCoordinator.schedule(tab.path, newText.length)
        clearCompilerDiagnostics(tab.path)
        scheduleLint(tab.path, tab.kind, newText)
        refreshStructure(tab.path)
        onFindQueryChanged(s.find.query)
    }

    fun toggleFindCase() {
        val s = _state.value
        _state.update { it.copy(find = s.find.copy(caseSensitive = !s.find.caseSensitive)) }
        onFindQueryChanged(s.find.query)
    }

    fun toggleFindRegex() {
        val s = _state.value
        _state.update { it.copy(find = s.find.copy(regex = !s.find.regex)) }
        onFindQueryChanged(s.find.query)
    }

    fun toggleFindReplace() {
        val s = _state.value
        _state.update { it.copy(find = s.find.copy(showReplace = !s.find.showReplace)) }
    }

    // --- Toggle Comment ---

    fun toggleComment() {
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        val lines = c.lineTexts()
        if (lines.isEmpty()) return
        val selection = c.selectionContext()
        val curLine = selection.first
        val curCol = selection.second
        val startLine = if (c.hasSelection()) minOf(c.selectionStartLine(), c.selectionEndLine()) else curLine
        val endLine = if (c.hasSelection()) maxOf(c.selectionStartLine(), c.selectionEndLine()) else curLine
        val edit = EditorTextOps.toggleComment(
            lineCount = lines.size,
            lineAt = { lines[it] },
            startLine = startLine,
            endLine = endLine,
            kind = tab.kind,
            cursorLine = curLine,
            cursorCol = curCol,
        ) ?: return
        c.applyLineEdit(edit)
    }

    // --- Find in Files ---

    fun openFindInFiles(replace: Boolean) {
        val s = _state.value
        val goWide = s.isWide
        _state.update {
            it.copy(
                findInFiles = it.findInFiles.copy(replaceMode = replace),
                activePanel = if (goWide) null else Panel.SEARCH,
                sidebarTool = if (goWide) WideTool.SEARCH else null,
                drawerOpen = false,
            )
        }
        val f = _state.value.findInFiles
        if (f.query.isNotEmpty()) scheduleFindInFiles(0)
    }

    fun onFindInFilesQueryChanged(query: String) {
        _state.update { it.copy(findInFiles = it.findInFiles.copy(query = query)) }
        scheduleFindInFiles(250)
    }

    private fun scheduleFindInFiles(delayMs: Long) {
        val f = _state.value.findInFiles
        findInFilesJob?.cancel()
        val invalidRegex = f.regex && f.query.isNotEmpty() && runCatching { Regex(f.query) }.isFailure
        if (f.query.isEmpty() || invalidRegex) {
            _state.update {
                it.copy(findInFiles = it.findInFiles.copy(results = emptyList(), searching = false, searched = false, truncated = false))
            }
            return
        }
        val query = f.query
        val caseSensitive = f.caseSensitive
        val regex = f.regex
        findInFilesJob = viewModelScope.launch {
            if (delayMs > 0) delay(delayMs)
            executeFindInFiles(query, caseSensitive, regex)
        }
    }

    private suspend fun executeFindInFiles(query: String, caseSensitive: Boolean, regex: Boolean) {
        val project = _state.value.project ?: return
        _state.update {
            it.copy(findInFiles = it.findInFiles.copy(results = emptyList(), searching = true, searched = false, truncated = false))
        }
        val collected: Pair<List<FileMatch>, Boolean> = withContext(Dispatchers.IO) {
            val out = ArrayList<FileMatch>()
            var truncated = false
            val files = repo.listMirror(project.projectId).filter { it.size in 0..MAX_FIND_IN_FILES_FILE_BYTES }
            for (file in files) {
                if (!isActive) break
                if (out.size >= MAX_FIND_IN_FILES_RESULTS) {
                    truncated = true
                    break
                }
                val read = repo.readLocal(project.projectId, file.path, MAX_FIND_IN_FILES_FILE_BYTES)
                if (read.binary || read.tooLarge) continue
                val text = read.text ?: continue
                var lineNo = 0
                for (line in text.lineSequence()) {
                    lineNo++
                    for (m in TextSearch.findAll(line, query, caseSensitive, regex)) {
                        if (out.size >= MAX_FIND_IN_FILES_RESULTS) {
                            truncated = true
                            break
                        }
                        out.add(FileMatch(file.path, lineNo, line, m.start, m.end))
                    }
                    if (truncated) break
                }
            }
            out to truncated
        }
        val cur = _state.value.findInFiles
        if (cur.query != query || cur.caseSensitive != caseSensitive || cur.regex != regex) return
        if (_state.value.project?.projectId != project.projectId) return
        _state.update {
            it.copy(
                findInFiles = it.findInFiles.copy(
                    results = collected.first,
                    searching = false,
                    searched = true,
                    truncated = collected.second,
                ),
            )
        }
    }

    fun openFindInFilesMatch(match: FileMatch) {
        val existing = _state.value.tabs.any { it.path == match.path }
        if (existing) {
            selectTab(match.path)
            selectFileMatch(match)
            return
        }
        val project = _state.value.project ?: return
        viewModelScope.launch {
            val tab = buildTabFromMirror(project, match.path, null) ?: return@launch
            if (_state.value.project?.projectId != project.projectId) return@launch
            _state.update { st ->
                if (st.tabs.any { it.path == match.path }) st else st.copy(tabs = st.tabs + tab)
            }
            selectTab(match.path)
            selectFileMatch(match)
        }
    }

    private fun selectFileMatch(match: FileMatch) {
        val c = controller ?: return
        val text = c.editor.text.toString()
        val lines = text.lines()
        val lineIdx = (match.line - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        val line = lines.getOrElse(lineIdx) { "" }
        val start = match.start.coerceIn(0, line.length)
        val end = match.end.coerceIn(start, line.length)
        c.selectRange(lineIdx, start, lineIdx, end)
    }

    fun onFindInFilesReplaceChanged(query: String) {
        _state.update { it.copy(findInFiles = it.findInFiles.copy(replacement = query)) }
    }

    fun toggleFindInFilesCase() {
        val s = _state.value
        _state.update { it.copy(findInFiles = s.findInFiles.copy(caseSensitive = !s.findInFiles.caseSensitive)) }
        scheduleFindInFiles(0)
    }

    fun toggleFindInFilesRegex() {
        val s = _state.value
        _state.update { it.copy(findInFiles = s.findInFiles.copy(regex = !s.findInFiles.regex)) }
        scheduleFindInFiles(0)
    }

    fun replaceAllInProject() {
        val state0 = _state.value
        val project = state0.project ?: return
        val f = state0.findInFiles
        if (!f.replaceMode || f.query.isEmpty()) return
        if (f.regex && runCatching { Regex(f.query) }.isFailure) {
            showMessage("Invalid regular expression.")
            return
        }
        findInFilesJob?.cancel()
        findInFilesJob = viewModelScope.launch {
            _state.update {
                it.copy(findInFiles = it.findInFiles.copy(searching = true, searched = false, results = emptyList()))
            }
            var total = 0
            var filesChanged = 0
            try {
                val mirrorFiles = repo.listMirror(project.projectId)
                for (file in mirrorFiles) {
                    if (!isActive) return@launch
                    if (file.size == -1L || file.size > MAX_FIND_IN_FILES_FILE_BYTES) continue
                    val tab = _state.value.tabs.firstOrNull { it.path == file.path }
                    val original: String = if (tab != null && !tab.readOnly && tab.dirty) {
                        tab.text
                    } else {
                        val read = repo.readLocal(project.projectId, file.path, MAX_FIND_IN_FILES_FILE_BYTES)
                        if (read.binary || read.tooLarge) continue
                        read.text ?: continue
                    }
                    val count = TextSearch.findAll(original, f.query, f.caseSensitive, f.regex).size
                    if (count == 0) continue
                    val replaced = TextSearch.replaceAll(original, f.query, f.replacement, f.caseSensitive, f.regex) ?: continue
                    if (replaced == original) continue
                    if (!repo.writeLocalText(project.projectId, file.path, replaced)) {
                        showMessage("Couldn't write ${file.path} locally.")
                        continue
                    }
                    syncer.enqueuePush(viewModelScope, file.path)
                    applyReplacedText(file.path, replaced)
                    total += count
                    filesChanged++
                }
                _state.update { it.copy(pendingPushes = syncer.pendingPushCount()) }
                if (total > 0) {
                    showMessage("Replaced $total occurrence${if (total == 1) "" else "s"} in $filesChanged file${if (filesChanged == 1) "" else "s"}")
                } else {
                    showMessage("No matches to replace")
                }
                executeFindInFiles(f.query, f.caseSensitive, f.regex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(findInFiles = it.findInFiles.copy(searching = false, searched = true)) }
                showMessage("Replace failed: ${e.message}")
            }
        }
    }

    private fun applyReplacedText(path: String, newText: String) {
        val tab = _state.value.tabs.firstOrNull { it.path == path } ?: return
        if (tab.readOnly) return
        saveCoordinator.cancel(path)
        _state.update { st ->
            st.copy(tabs = st.tabs.map { if (it.path == path) it.copy(text = newText, savedText = newText) else it })
        }
        if (_state.value.activePath == path) {
            val c = controller ?: return
            val lines = newText.lines()
            val line = tab.cursorLine.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
            val col = tab.cursorCol.coerceIn(0, lines.getOrElse(line) { "" }.length)
            c.replaceWholeTextSilently(newText, line, col)
            clearCompilerDiagnostics(path)
            scheduleLint(path, tab.kind, newText)
            refreshStructure(path)
        }
    }

    // --- Problems / Structure ---

    fun openProblem(diagnostic: LintDiagnostic) {
        val p = diagnostic.path
            ?: _state.value.activePath
            ?: return
        openFileAt(p, diagnostic.line - 1, diagnostic.col - 1)
    }

    fun openSymbol(symbol: CodeSymbol) {
        val p = _state.value.structurePath ?: return
        openFileAt(p, symbol.line - 1, symbol.col - 1)
    }

    private fun openFileAt(path: String, line: Int, col: Int) {
        val s = _state.value
        val project = s.project ?: return
        val targetLine = line.coerceAtLeast(0)
        val targetCol = col.coerceAtLeast(0)
        if (s.tabs.any { it.path == path }) {
            selectTab(path)
            controller?.selectRange(targetLine, targetCol, targetLine, targetCol)
            return
        }
        viewModelScope.launch {
            val tab = buildTabFromMirror(project, path, CursorPos(targetLine, targetCol)) ?: return@launch
            if (_state.value.project?.projectId != project.projectId) return@launch
            _state.update { st ->
                if (st.tabs.any { it.path == path }) st else st.copy(tabs = st.tabs + tab)
            }
            selectTab(path)
        }
    }

    // --- Settings / Overlays ---

    fun openSettings() {
        _state.update { it.copy(overlay = Overlay.Settings) }
    }

    fun openThemeCustomizer() {
        _state.update { it.copy(overlay = Overlay.ThemeCustomizer) }
    }

    fun setCustomTheme(config: CustomThemeConfig) {
        viewModelScope.launch { settingsRepo.setCustomTheme(config) }
    }

    fun applyThemePreset(preset: ThemePreset) {
        viewModelScope.launch { settingsRepo.setThemeAndCustom(preset.recommendedBase, preset.config) }
    }

    fun resetCustomTheme() {
        viewModelScope.launch { settingsRepo.setCustomTheme(CustomThemeConfig()) }
    }

    fun openRuntimes() {
        linuxEnvManager.refresh()
        _state.update { it.copy(overlay = Overlay.Runtimes) }
    }

    fun installLinuxRuntime() = linuxEnvManager.installOrUpdate()
    fun repairLinuxRuntime() = linuxEnvManager.repairRuntime()
    fun cancelLinuxDownload() = linuxEnvManager.cancelDownload()
    fun removeLinuxRuntime() = linuxEnvManager.removeRuntime()
    fun installLinuxToolchain(id: String) = linuxEnvManager.installToolchain(id)
    fun uninstallLinuxToolchain(id: String) = linuxEnvManager.uninstallToolchain(id)

    fun openShortcuts() {
        _state.update { it.copy(overlay = Overlay.Shortcuts) }
    }

    fun openKeyBarSettings() {
        _state.update { it.copy(overlay = Overlay.KeyBarSettings) }
    }

    fun openQuickOpen() {
        _state.update { it.copy(overlay = Overlay.QuickOpen) }
    }

    // --- Snippets ---

    fun snippetsForActiveKind(): List<Pair<String, String>> {
        val kind = activeTab()?.kind ?: return emptyList()
        return Abbreviations.templatesByKind[kind].orEmpty().entries.map { it.key to it.value }
    }

    fun insertSnippet(snippet: String) {
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        c.insertAtCursor(snippet, snippet.length)
    }

    // --- Key Bar ---

    fun onKeyBarClick(key: KeyDef) {
        when (key.action) {
            KeyAction.SHORTCUTS -> openShortcuts()
            KeyAction.TAB -> handleTab()
            KeyAction.UNDO -> controller?.undo()
            KeyAction.REDO -> controller?.redo()
            KeyAction.TOGGLE_COMMENT -> toggleComment()
            KeyAction.INSERT -> {
                val tab = activeTab() ?: return
                if (tab.readOnly) return
                val c = controller ?: return
                val insert = key.insert ?: key.label
                c.insertAtCursor(insert, key.cursorOffset.coerceIn(0, insert.length))
            }
        }
    }

    fun keyBarCustomizationKind(): String {
        return activeTab()?.kind ?: ""
    }

    // --- CSS Tools ---

    fun insertCssAtCursor(css: String) {
        val tab = activeTab() ?: return
        if (tab.readOnly) return
        val c = controller ?: return
        c.insertAtCursor(css, css.length)
    }

    // --- Run / Output console ---

    val availableEngines: List<RunEngine>
        get() = runCoordinator.engines

    private fun currentProjectInfo(): ProjectInfo? {
        val p = _state.value.project ?: return null
        return ProjectInfo(
            id = p.projectId,
            name = p.name,
            root = File(p.mirrorDir),
            files = _state.value.files.map { it.path },
        )
    }

    private fun selectEngine(pathOrExt: String): SelectionResult {
        val s = _state.value
        val ext = LanguageMapping.normalizeExt(pathOrExt)
        if (ext.isEmpty()) {
            return SelectionResult.Unmapped("", "This file has no extension, so it can't be run.")
        }
        return runCoordinator.select(
            extension = ext,
            project = currentProjectInfo(),
            overrides = s.settings.runMappingOverrides,
            linuxAvailable = linuxEnvManager.state.value.installed,
            onlineEnabled = s.settings.onlineEnabled,
            onlineConsented = s.settings.onlineConsentVersion >= ONLINE_CONSENT_VERSION,
        )
    }

    /** Engine that would run [pathOrExt] right now, or null when unmapped/unavailable. */
    fun selectedEngineFor(pathOrExt: String): EngineId? =
        (selectEngine(pathOrExt) as? SelectionResult.Selected)?.engineId

    fun canRunFile(path: String): Boolean =
        selectedEngineFor(path)?.let { runCoordinator.engine(it) != null } == true

    /** Engines the user can pick in the run-mapping menu (Linux/online only when usable). */
    fun mappingEngines(): List<RunEngine> {
        val s = _state.value.settings
        val linuxReady = linuxEnvManager.state.value.installed
        val onlineReady = s.onlineEnabled && s.onlineConsentVersion >= ONLINE_CONSENT_VERSION
        return runCoordinator.engines.filter { engine ->
            when (engine.id) {
                EngineId.LINUX -> linuxReady
                EngineId.ONLINE -> onlineReady
                else -> true
            }
        }
    }

    fun setRunMappingOverride(ext: String, engineKey: String?) {
        val projectId = _state.value.project?.projectId
        viewModelScope.launch { settingsRepo.setRunMappingOverride(projectId, ext, engineKey) }
    }

    /** Enables the opt-in online fallback setting and records/revokes consent together. */
    fun setOnlineFallback(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setOnlineEnabled(enabled)
            settingsRepo.setOnlineConsent(if (enabled) ONLINE_CONSENT_VERSION else 0)
        }
    }

    /** Toggle entry point: enabling without a current consent opens the consent sheet first. */
    fun requestOnlineFallback(enabled: Boolean) {
        if (!enabled) {
            setOnlineFallback(false)
            return
        }
        val s = _state.value.settings
        if (s.onlineEnabled && s.onlineConsentVersion >= ONLINE_CONSENT_VERSION) return
        if (s.onlineConsentVersion >= ONLINE_CONSENT_VERSION) {
            setOnlineFallback(true)
        } else {
            _state.update { it.copy(onlineConsentPrompt = true) }
        }
    }

    fun confirmOnlineFallbackConsent() {
        _state.update { it.copy(onlineConsentPrompt = false) }
        setOnlineFallback(true)
    }

    fun cancelOnlineFallbackConsent() {
        _state.update { it.copy(onlineConsentPrompt = false) }
    }

    /** Validates, normalizes and stores the endpoint; changing the host revokes consent and the API key. */
    fun setOnlineEndpoint(raw: String): String? {
        val error = OnlineLogic.validateEndpoint(raw)
        if (error != null) return error
        val normalized = OnlineLogic.normalizeEndpoint(raw) ?: return "Enter a valid HTTPS URL."
        viewModelScope.launch {
            val current = _state.value.settings.onlineEndpoint
            val hostChanged = OnlineLogic.authorityOf(current) != OnlineLogic.authorityOf(normalized)
            settingsRepo.update { s ->
                if (hostChanged) {
                    s.copy(
                        onlineEndpoint = normalized,
                        onlineEnabled = false,
                        onlineConsentVersion = 0,
                        onlineApiKey = "",
                    )
                } else {
                    s.copy(onlineEndpoint = normalized)
                }
            }
            showMessage(
                if (hostChanged) "Endpoint host changed. Online fallback was disabled; consent again for the new host."
                else "Online endpoint saved.",
            )
        }
        return null
    }

    fun setOnlineApiKey(key: String) {
        viewModelScope.launch { settingsRepo.setOnlineApiKey(key) }
    }

    fun runRequested() {
        val s = _state.value
        val tab = s.activeTab
        if (tab == null) {
            showMessage("Open a file to run.")
            return
        }
        if (tab.readOnly) {
            showMessage("This file is read-only.")
            return
        }
        if (MimeTypes.isHtml(tab.path)) {
            openLivePreview(entryPath = tab.path, openExternal = s.settings.openInBrowser)
            return
        }
        if (MarkdownLinks.hasMarkdownExtension(tab.path)) {
            openMarkdownPreview(tab.path)
            return
        }
        if (SwingFormModel.isFormFile(tab.path)) {
            openSwingDesigner(tab.path)
            return
        }
        when (val selection = selectEngine(tab.path)) {
            is SelectionResult.Selected -> {
                if (_state.value.runConsole.running) {
                    showMessage("A run is already in progress. Stop it first.")
                    openBottomPanel(Panel.OUTPUT)
                    return
                }
                startRun(tab, selection.engineId)
            }
            is SelectionResult.Unsupported -> {
                _state.update {
                    it.copy(
                        runConsole = RunConsoleUi(
                            sourcePath = tab.path,
                            guidance = selection.message,
                            guidanceCanEnableOnline = selection.canEnableOnline,
                            guidanceCanOpenRuntimes = true,
                            guidanceCanOpenMapping = true,
                            wrap = it.runConsole.wrap,
                        ),
                    )
                }
                openBottomPanel(Panel.OUTPUT)
                showMessage(selection.message)
            }
            is SelectionResult.Unmapped -> {
                _state.update {
                    it.copy(
                        runConsole = RunConsoleUi(
                            sourcePath = tab.path,
                            guidance = selection.message,
                            wrap = it.runConsole.wrap,
                        ),
                    )
                }
                openBottomPanel(Panel.OUTPUT)
                showMessage(selection.message)
            }
        }
    }

    private fun startRun(tab: EditorTab, engineId: EngineId) {
        val project = currentProjectInfo()
        if (project == null) {
            showMessage("Open a project folder first.")
            return
        }
        val engine = runCoordinator.engine(engineId)
        if (engine == null) {
            showMessage("The ${engineId.displayName} engine isn't available in this build.")
            return
        }
        val code = controller?.editor?.text?.toString()
            ?.takeIf { _state.value.activePath == tab.path }
            ?: tab.text
        val file = SourceFile(path = tab.path, content = code, languageKind = tab.kind)
        val isJava = engineId == EngineId.JAVA
        if (isJava) {
            // Fresh compiler run replaces diagnostics from the previous one.
            _state.update { it.copy(compilerProblems = emptyList()) }
            refreshEditorDiagnostics()
        }
        val settings = _state.value.settings
        val options = if (engineId == EngineId.ONLINE) {
            mapOf(
                "onlineEnabled" to settings.onlineEnabled.toString(),
                "onlineConsentVersion" to settings.onlineConsentVersion.toString(),
                "onlineEndpoint" to settings.onlineEndpoint,
                "onlineApiKey" to settings.onlineApiKey,
            )
        } else {
            emptyMap()
        }
        val stdinEnabled = engineId != EngineId.ONLINE
        activeRunRaw.setLength(0)
        activeRunEngine = engineId
        _state.update {
            it.copy(
                runConsole = RunConsoleUi(
                    running = true,
                    engineId = engineId,
                    engineName = engine.displayName,
                    sourcePath = tab.path,
                    wrap = it.runConsole.wrap,
                    stdinEnabled = stdinEnabled,
                ),
            )
        }
        openBottomPanel(Panel.OUTPUT)
        activeRunJob?.cancel()
        activeRunJob = viewModelScope.launch {
            try {
                savePathNow(tab.path)
                val session = runCoordinator.start(
                    engine = engine,
                    project = project,
                    file = file,
                    options = options,
                    stdinEnabled = stdinEnabled,
                )
                activeRun = session
                session.events.collect { event -> onRunEvent(event) }
                val st = session.state.value
                if (_state.value.runConsole.running) {
                    finishRunUi(
                        exitCode = st.exitCode,
                        signal = st.signal,
                        stopped = st.status == RunStatus.STOPPED,
                        error = st.error,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appendRunText("\n${e.message ?: e.javaClass.simpleName}\n")
                finishRunUi(error = e.message ?: "Run failed")
            } finally {
                val ended = activeRun
                activeRun = null
                activeRunEngine = null
                runCatching { ended?.close() }
            }
        }
    }

    private fun onRunEvent(event: RunEvent) {
        when (event) {
            is RunEvent.Stdout -> appendRunText(String(event.bytes, Charsets.UTF_8))
            is RunEvent.Stderr -> appendRunText(String(event.bytes, Charsets.UTF_8))
            is RunEvent.Diagnostics -> {
                val mapped = event.diagnostics.map { it.toLintDiagnostic() }
                if (mapped.isNotEmpty()) {
                    _state.update { st ->
                        val keys = mapped.map { Triple(it.path, it.line, it.col) }.toSet()
                        val kept = st.compilerProblems.filterNot { Triple(it.path, it.line, it.col) in keys }
                        st.copy(compilerProblems = mapped + kept)
                    }
                    refreshEditorDiagnostics()
                }
            }
            is RunEvent.Exit -> finishRunUi(
                exitCode = event.code,
                signal = event.signal,
                stopped = event.stopped,
            )
            is RunEvent.Failure -> {
                appendRunText("\n${event.message}\n")
                finishRunUi(error = event.message)
            }
            is RunEvent.SqlResult, is RunEvent.SqlSchema -> Unit
        }
    }

    private fun appendRunText(text: String) {
        if (text.isEmpty()) return
        activeRunRaw.append(text)
        if (activeRunRaw.length > MAX_CONSOLE_RAW_CHARS) {
            activeRunRaw.delete(0, activeRunRaw.length - MAX_CONSOLE_RAW_CHARS)
        }
        val raw = activeRunRaw.toString()
        val parsed = AnsiParser.parse(raw, MAX_CONSOLE_LINES)
        val endsWithNewline = raw.isEmpty() || raw.endsWith('\n')
        _state.update {
            it.copy(
                runConsole = it.runConsole.copy(
                    lines = parsed,
                    endsWithNewline = endsWithNewline,
                ),
            )
        }
    }

    private fun finishRunUi(
        exitCode: Int? = null,
        signal: Int? = null,
        stopped: Boolean = false,
        error: String? = null,
    ) {
        _state.update { st ->
            val c = st.runConsole
            st.copy(
                runConsole = c.copy(
                    running = false,
                    exitCode = exitCode ?: c.exitCode,
                    signal = signal ?: c.signal,
                    stopped = stopped || c.stopped,
                    error = error ?: c.error,
                ),
            )
        }
    }

    fun stopRun() {
        val session = activeRun
        if (session != null) {
            viewModelScope.launch { runCatching { session.stop() } }
        } else {
            activeRunJob?.cancel()
            activeRunJob = null
            finishRunUi(stopped = true)
        }
    }

    fun clearRun() {
        activeRunRaw.setLength(0)
        _state.update { st ->
            val c = st.runConsole
            if (c.running) {
                st.copy(runConsole = c.copy(lines = emptyList(), endsWithNewline = true))
            } else {
                st.copy(runConsole = RunConsoleUi(wrap = c.wrap))
            }
        }
    }

    fun setRunWrap(enabled: Boolean) {
        _state.update { it.copy(runConsole = it.runConsole.copy(wrap = enabled)) }
    }

    fun stdinRun(text: String) {
        val session = activeRun ?: return
        if (!_state.value.runConsole.running) return
        val echo = InlineStdinLogic.formatEcho(text)
        if (echo.isNotEmpty()) appendRunText(echo)
        viewModelScope.launch {
            runCatching { session.writeStdin(text.toByteArray(Charsets.UTF_8)) }
        }
    }

    fun dismissRunGuidance() {
        _state.update {
            it.copy(
                runConsole = it.runConsole.copy(
                    guidance = null,
                    guidanceCanEnableOnline = false,
                    guidanceCanOpenRuntimes = false,
                    guidanceCanOpenMapping = false,
                ),
            )
        }
    }

    // --- Terminal ---

    fun ensureTerminalTab() {
        terminalEngine.ensureTab(_state.value.project?.mirrorDir)
    }

    fun newTerminalTab() {
        terminalEngine.newTab(_state.value.project?.mirrorDir, select = true)
    }

    fun selectTerminalTab(id: String) {
        terminalEngine.selectTab(id)
    }

    fun closeTerminalTab(id: String) {
        terminalEngine.closeTab(id)
    }

    fun clearTerminalTab(id: String) {
        terminalEngine.clearTab(id)
    }

    fun stopTerminalTab(id: String) {
        terminalEngine.stopTab(id)
    }

    fun stopAllTerminals() {
        terminalEngine.stopAll()
    }

    fun openRenameTerminal(id: String) {
        val info = terminalEngine.tabInfo(id) ?: return
        _state.update {
            it.copy(
                overlay = Overlay.Input(
                    action = InputAction.RenameTerminal(id),
                    title = "Rename terminal",
                    initial = info.title,
                    hint = "Terminal tab title",
                ),
            )
        }
    }

    fun sendTerminalText(id: String, text: String) {
        if (text.isEmpty()) return
        val ctrl = _state.value.terminalCtrl
        val alt = _state.value.terminalAlt
        if ((ctrl || alt) && text.length >= 1) {
            terminalEngine.sendText(id, text.substring(0, 1), ctrl = ctrl, alt = alt)
            if (text.length > 1) terminalEngine.sendText(id, text.substring(1))
            if (ctrl || alt) {
                terminalEngine.setModifiers(false, false)
                _state.update { it.copy(terminalCtrl = false, terminalAlt = false) }
            }
        } else {
            terminalEngine.sendText(id, text)
        }
    }

    fun sendTerminalKey(id: String, key: TerminalKey) {
        val ctrl = _state.value.terminalCtrl
        val alt = _state.value.terminalAlt
        terminalEngine.sendKey(id, key, ctrl, alt)
        if (ctrl || alt) {
            terminalEngine.setModifiers(false, false)
            _state.update { it.copy(terminalCtrl = false, terminalAlt = false) }
        }
    }

    fun toggleTerminalCtrl() {
        val next = !_state.value.terminalCtrl
        terminalEngine.setModifiers(next, _state.value.terminalAlt)
        _state.update { it.copy(terminalCtrl = next) }
    }

    fun toggleTerminalAlt() {
        val next = !_state.value.terminalAlt
        terminalEngine.setModifiers(_state.value.terminalCtrl, next)
        _state.update { it.copy(terminalAlt = next) }
    }

    // --- SQL workspace ---

    private fun nextSqlTabId(): String {
        sqlTabCounter += 1
        return "sql-$sqlTabCounter"
    }

    private fun newSqlTab(title: String, text: String = "", sourcePath: String? = null): SqlTabUi =
        SqlTabUi(
            id = nextSqlTabId(),
            title = title,
            text = text,
            sourcePath = sourcePath,
        )

    fun openSqlWorkspace() {
        if (_state.value.sqlWorkspace.tabs.isEmpty()) {
            val s = _state.value
            val active = s.activeTab
            val ext = active?.let { LanguageMapping.normalizeExt(it.path) }.orEmpty()
            val tab = if (active != null && ext in SQLITE_FILE_EXTS) {
                newSqlTab(active.path.substringAfterLast('/'), active.text, active.path)
            } else if (active != null && ext == "sql") {
                newSqlTab(active.path.substringAfterLast('/'), active.text, active.path)
            } else {
                newSqlTab("query 1")
            }
            val db = if (tab.sourcePath != null && LanguageMapping.normalizeExt(tab.sourcePath) in SQLITE_FILE_EXTS) {
                tab.sourcePath
            } else {
                ""
            }
            _state.update {
                it.copy(
                    overlay = Overlay.SqlWorkspace,
                    sqlWorkspace = it.sqlWorkspace.copy(
                        tabs = listOf(tab),
                        activeTabId = tab.id,
                        dbPath = db,
                    ),
                )
            }
        } else {
            _state.update { it.copy(overlay = Overlay.SqlWorkspace) }
        }
    }

    fun closeSqlWorkspace() {
        if (_state.value.sqlWorkspace.running) sqlStop()
        _state.update { if (it.overlay == Overlay.SqlWorkspace) it.copy(overlay = null) else it }
    }

    fun sqlNewTab() {
        val n = _state.value.sqlWorkspace.tabs.size + 1
        val tab = newSqlTab("query $n")
        _state.update { st ->
            st.copy(
                sqlWorkspace = st.sqlWorkspace.copy(
                    tabs = st.sqlWorkspace.tabs + tab,
                    activeTabId = tab.id,
                    results = emptyList(),
                    selectedResultIndex = -1,
                    error = null,
                ),
            )
        }
    }

    fun sqlSelectTab(id: String) {
        _state.update { st ->
            if (st.sqlWorkspace.tabs.none { it.id == id }) st
            else st.copy(
                sqlWorkspace = st.sqlWorkspace.copy(
                    activeTabId = id,
                    results = emptyList(),
                    selectedResultIndex = -1,
                    error = null,
                ),
            )
        }
    }

    fun sqlCloseTab(id: String) {
        if (_state.value.sqlWorkspace.running) return
        _state.update { st ->
            val ws = st.sqlWorkspace
            val remaining = ws.tabs.filterNot { it.id == id }
            val activeId = if (ws.activeTabId == id) remaining.lastOrNull()?.id else ws.activeTabId
            st.copy(
                sqlWorkspace = ws.copy(
                    tabs = remaining,
                    activeTabId = activeId,
                    results = emptyList(),
                    selectedResultIndex = -1,
                    error = null,
                ),
            )
        }
    }

    fun sqlUpdateTabText(text: String) {
        val activeId = _state.value.sqlWorkspace.activeTabId ?: return
        _state.update { st ->
            st.copy(
                sqlWorkspace = st.sqlWorkspace.copy(
                    tabs = st.sqlWorkspace.tabs.map { if (it.id == activeId) it.copy(text = text) else it },
                ),
            )
        }
    }

    fun sqlSetMode(mode: SqlMode) {
        _state.update { it.copy(sqlWorkspace = it.sqlWorkspace.copy(mode = mode)) }
    }

    fun sqlToggleHeaders() {
        _state.update { it.copy(sqlWorkspace = it.sqlWorkspace.copy(headers = !it.sqlWorkspace.headers)) }
    }

    fun sqlSetDbPath(path: String) {
        _state.update { it.copy(sqlWorkspace = it.sqlWorkspace.copy(dbPath = path.trim())) }
    }

    fun sqlSelectResult(index: Int) {
        _state.update { st ->
            if (index !in st.sqlWorkspace.results.indices) st
            else st.copy(sqlWorkspace = st.sqlWorkspace.copy(selectedResultIndex = index))
        }
    }

    fun sqlClearConsole() {
        sqlConsoleRaw.setLength(0)
        _state.update {
            it.copy(sqlWorkspace = it.sqlWorkspace.copy(consoleLines = emptyList(), error = null))
        }
    }

    fun sqlLoadHistory(sql: String) {
        val ws = _state.value.sqlWorkspace
        val activeId = ws.activeTabId
        if (activeId == null || ws.tabs.none { it.id == activeId }) {
            val tab = newSqlTab("query ${ws.tabs.size + 1}", sql)
            _state.update {
                it.copy(
                    sqlWorkspace = it.sqlWorkspace.copy(tabs = it.sqlWorkspace.tabs + tab, activeTabId = tab.id),
                )
            }
        } else {
            _state.update { st ->
                st.copy(
                    sqlWorkspace = st.sqlWorkspace.copy(
                        tabs = st.sqlWorkspace.tabs.map { if (it.id == activeId) it.copy(text = sql) else it },
                    ),
                )
            }
        }
    }

    fun clearSqlHistory() {
        viewModelScope.launch { settingsRepo.clearSqlHistory() }
    }

    /** Absolute path of the database the SQL workspace will open for [SqlWorkspaceUi]. */
    fun resolvedSqlDbPath(): String {
        val s = _state.value
        val ws = s.sqlWorkspace
        val project = s.project ?: return ws.dbPath
        if (ws.dbPath.isNotBlank()) {
            val f = File(ws.dbPath)
            return if (f.isAbsolute) f.path else File(project.mirrorDir, ws.dbPath).path
        }
        val tab = ws.activeTab ?: return ""
        val src = tab.sourcePath ?: DEFAULT_SQL_SOURCE
        val ext = LanguageMapping.normalizeExt(src)
        return if (ext in SQLITE_FILE_EXTS) {
            File(project.mirrorDir, src).path
        } else {
            val base = src.substringAfterLast('/').substringBeforeLast('.').ifBlank { "run" }
            File(File(runCoordinator.buildDir(project.projectId), "sql"), "$base.db").path
        }
    }

    fun sqlRun() {
        val s = _state.value
        val ws = s.sqlWorkspace
        val project = currentProjectInfo()
        if (project == null) {
            showMessage("Open a project folder first.")
            return
        }
        val tab = ws.activeTab
        if (tab == null) {
            showMessage("Create a SQL tab first.")
            return
        }
        if (ws.running) return
        val engine = runCoordinator.engine(EngineId.SQL)
        if (engine == null) {
            showMessage("The SQL engine isn't available in this build.")
            return
        }
        if (tab.text.isBlank()) {
            _state.update { it.copy(sqlWorkspace = it.sqlWorkspace.copy(error = "Nothing to run.")) }
            return
        }
        val script = tab.text.trim()
        if (script.isNotEmpty()) {
            viewModelScope.launch { settingsRepo.addSqlHistory(script) }
        }
        sqlConsoleRaw.setLength(0)
        _state.update {
            it.copy(
                sqlWorkspace = it.sqlWorkspace.copy(
                    running = true,
                    results = emptyList(),
                    selectedResultIndex = -1,
                    schema = emptyList(),
                    consoleLines = emptyList(),
                    error = null,
                ),
            )
        }
        val options = buildMap {
            put("headers", ws.headers.toString())
            put("mode", ws.mode.key)
            val db = ws.dbPath.trim()
            if (db.isNotEmpty()) put("databasePath", db)
        }
        val sourcePath = tab.sourcePath ?: DEFAULT_SQL_SOURCE
        sqlRunJob?.cancel()
        sqlRunJob = viewModelScope.launch {
            try {
                val file = SourceFile(path = sourcePath, content = tab.text, languageKind = "sql")
                val session = runCoordinator.start(
                    engine = engine,
                    project = project,
                    file = file,
                    options = options,
                    stdinEnabled = false,
                    runId = "sqlws-${UUID.randomUUID()}",
                )
                sqlRunSession = session
                session.events.collect { event -> onSqlEvent(event) }
                val st = session.state.value
                if (_state.value.sqlWorkspace.running) {
                    finishSqlRun(st.error)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appendSqlConsole(e.message ?: e.javaClass.simpleName)
                finishSqlRun(e.message ?: "SQL run failed")
            } finally {
                val ended = sqlRunSession
                sqlRunSession = null
                runCatching { ended?.close() }
            }
        }
    }

    private fun onSqlEvent(event: RunEvent) {
        when (event) {
            is RunEvent.Stdout -> appendSqlConsole(String(event.bytes, Charsets.UTF_8))
            is RunEvent.Stderr -> appendSqlConsole(String(event.bytes, Charsets.UTF_8))
            is RunEvent.SqlResult -> {
                _state.update { st ->
                    val ws = st.sqlWorkspace
                    val results = ws.results + event.result
                    val select = if (event.result.error == null) results.lastIndex else ws.selectedResultIndex
                    st.copy(
                        sqlWorkspace = ws.copy(
                            results = results,
                            selectedResultIndex = select,
                            error = event.result.error ?: ws.error,
                        ),
                    )
                }
            }
            is RunEvent.SqlSchema -> {
                _state.update { it.copy(sqlWorkspace = it.sqlWorkspace.copy(schema = event.tables)) }
            }
            is RunEvent.Exit -> {
                val ws = _state.value.sqlWorkspace
                val error = ws.error ?: if (!event.stopped && event.code != null && event.code != 0) {
                    "Exited with code ${event.code}"
                } else {
                    null
                }
                finishSqlRun(error)
            }
            is RunEvent.Failure -> {
                appendSqlConsole(event.message)
                finishSqlRun(event.message)
            }
            is RunEvent.Diagnostics -> Unit
        }
    }

    private fun appendSqlConsole(text: String) {
        if (text.isEmpty()) return
        sqlConsoleRaw.append(text)
        if (sqlConsoleRaw.length > MAX_CONSOLE_RAW_CHARS) {
            sqlConsoleRaw.delete(0, sqlConsoleRaw.length - MAX_CONSOLE_RAW_CHARS)
        }
        val lines = AnsiParser.parse(sqlConsoleRaw.toString(), MAX_CONSOLE_LINES)
        _state.update { it.copy(sqlWorkspace = it.sqlWorkspace.copy(consoleLines = lines)) }
    }

    private fun finishSqlRun(error: String? = null) {
        _state.update { st ->
            val ws = st.sqlWorkspace
            st.copy(sqlWorkspace = ws.copy(running = false, error = error ?: ws.error))
        }
    }

    fun sqlStop() {
        val session = sqlRunSession
        if (session != null) {
            viewModelScope.launch { runCatching { session.stop() } }
        } else {
            sqlRunJob?.cancel()
            sqlRunJob = null
            finishSqlRun()
        }
    }

    private fun resetRuntimeForProjectSwitch() {
        previewController.stopPreview()
        activeRunJob?.cancel()
        activeRunJob = null
        val run = activeRun
        activeRun = null
        activeRunEngine = null
        if (run != null) {
            CoroutineScope(Dispatchers.IO).launch { runCatching { run.close() } }
        }
        activeRunRaw.setLength(0)

        sqlRunJob?.cancel()
        sqlRunJob = null
        val sqlRun = sqlRunSession
        sqlRunSession = null
        if (sqlRun != null) {
            CoroutineScope(Dispatchers.IO).launch { runCatching { sqlRun.close() } }
        }
        sqlConsoleRaw.setLength(0)
        sqlTabCounter = 0

        terminalEngine.dispose()
    }

    // --- Sync / Provider ---

    fun resolveConflict(resolution: ConflictResolution) {
        val s = _state.value
        val conflict = s.conflict ?: return
        val project = s.project ?: return
        val path = conflict.path
        val fp = conflictFingerprint
        val copyPath = conflict.newPath ?: ConflictResolver.conflictCopyPath(path)
        viewModelScope.launch {
            when (resolution) {
                ConflictResolution.CANCEL -> {
                    if (fp != null) dismissedRemote[path] = fp
                    _state.update { it.copy(conflict = null) }
                    conflictFingerprint = null
                }
                ConflictResolution.KEEP_MINE, ConflictResolution.APPLY_MOVE -> {
                    val tab = _state.value.tabs.firstOrNull { it.path == path }
                    if (tab != null && !tab.readOnly) {
                        saveCoordinator.cancel(path)
                        if (syncer.saveMirror(path, tab.text)) {
                            syncer.enqueuePush(viewModelScope, path)
                            _state.update { st ->
                                st.copy(
                                    tabs = st.tabs.map { if (it.path == path) it.copy(savedText = tab.text) else it },
                                    conflict = null,
                                    pendingPushes = syncer.pendingPushCount(),
                                )
                            }
                        } else {
                            showMessage("Could not save local copy.")
                            _state.update { it.copy(conflict = null) }
                        }
                    } else {
                        syncer.enqueuePush(viewModelScope, path)
                        _state.update { it.copy(conflict = null, pendingPushes = syncer.pendingPushCount()) }
                    }
                    conflictFingerprint = null
                }
                ConflictResolution.USE_EXTERNAL, ConflictResolution.CANCEL_MOVE -> {
                    if (conflict.remoteDeleted) {
                        repo.deleteLocal(project.projectId, path)
                        syncer.forgetSnapshotPaths(listOf(path))
                        removePathFromState(path, includeChildren = false)
                    } else {
                        val read = syncer.pullRemote(path)
                        if (read == null) {
                            _state.update { it.copy(providerUnreachable = true) }
                            showMessage("Can't reach the project folder.")
                        } else {
                            val remoteText = ProjectRepository.decodeTextOrNull(read.bytes)
                            applyRemoteText(path, remoteText)
                        }
                    }
                    loadProjectFiles(project)
                    _state.update { it.copy(conflict = null) }
                    conflictFingerprint = null
                }
                ConflictResolution.SAVE_BOTH -> {
                    val localText = _state.value.tabs.firstOrNull { it.path == path }?.text
                        ?: repo.readLocal(project.projectId, path).text
                    if (localText != null) {
                        if (!syncer.copyToNewFile(path, copyPath, localText, viewModelScope)) {
                            showMessage("Couldn't save a copy as $copyPath.")
                        }
                    }
                    if (conflict.remoteDeleted) {
                        repo.deleteLocal(project.projectId, path)
                        syncer.forgetSnapshotPaths(listOf(path))
                        removePathFromState(path, includeChildren = false)
                    } else {
                        val read = syncer.pullRemote(path)
                        if (read == null) {
                            _state.update { it.copy(providerUnreachable = true) }
                            showMessage("Can't reach the project folder.")
                        } else {
                            applyRemoteText(path, ProjectRepository.decodeTextOrNull(read.bytes))
                        }
                    }
                    loadProjectFiles(project)
                    _state.update { it.copy(conflict = null) }
                    conflictFingerprint = null
                    showMessage("Saved local changes as $copyPath")
                }
                ConflictResolution.DELETE_ANYWAY -> {
                    if (!syncer.deleteRemote(path)) {
                        _state.update { it.copy(providerUnreachable = true) }
                        showMessage("Can't reach the project folder.")
                    } else {
                        repo.deleteLocal(project.projectId, path)
                        syncer.forgetSnapshotPaths(listOf(path))
                        removePathFromState(path, includeChildren = false)
                        loadProjectFiles(project)
                    }
                    _state.update { it.copy(conflict = null) }
                    conflictFingerprint = null
                }
            }
            _state.update { it.copy(pendingPushes = syncer.pendingPushCount()) }
        }
    }

    fun retryFailedPushes() {
        viewModelScope.launch {
            syncer.retryFailed(viewModelScope)
            _state.update { it.copy(pendingPushes = syncer.pendingPushCount()) }
        }
    }

    fun retryProvider() {
        if (_state.value.project == null) return
        pollJob?.cancel()
        pollJob = null
        startPolling()
    }

    fun reopenFolderPicker() {
        folderPickerRequests.tryEmit(Unit)
    }

    val folderPickerRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    // --- Internal ---

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setTheme(mode) }
    }

    fun setClassicUi(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setClassicUi(enabled) }
    }

    fun toggleTheme() {
        val next = if (_state.value.settings.theme == ThemeMode.DARCULA) ThemeMode.LIGHT else ThemeMode.DARCULA
        setTheme(next)
    }

    fun setFontSize(size: Int) {
        viewModelScope.launch { settingsRepo.setFontSize(size) }
    }

    fun setTabSize(size: Int) {
        viewModelScope.launch { settingsRepo.setTabSize(size) }
    }

    fun setWordWrap(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setWordWrap(enabled) }
    }

    fun setLineNumbers(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setLineNumbers(enabled) }
    }

    fun setLargeText(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setLargeText(enabled) }
    }

    fun setFormatOnSave(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFormatOnSave(enabled) }
    }

    fun setOpenInBrowser(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setOpenInBrowser(enabled) }
    }

    fun setShowHidden(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowHidden(enabled) }
    }

    fun toggleKeyBarKey(kind: String, key: String) {
        val current = _state.value.settings.keyBarByLanguage
        val next = KeyBarConfig.toggleKey(current, kind, key)[kind] ?: return
        viewModelScope.launch { settingsRepo.setKeyBar(kind, next) }
    }

    fun resetKeyBar(kind: String) {
        viewModelScope.launch { settingsRepo.resetKeyBar(kind) }
    }

    fun visibleKeyBarKeys(kind: String): List<KeyDef> {
        val overrides = _state.value.settings.keyBarByLanguage
        return KeyBarConfig.visibleKeys(overrides = overrides, kind = kind)
    }

    fun abbreviationHelp(): List<Pair<String, String>> {
        val kind = activeTab()?.kind ?: return emptyList()
        return Abbreviations.templatesByKind[kind].orEmpty().entries.take(12).map { it.key to it.value }
    }

    private fun paletteFor(settings: AppSettings): PocketColorScheme.Palette {
        val base = when {
            settings.theme == ThemeMode.LIGHT -> PocketColorScheme.Palette.LIGHT
            settings.classicUi -> PocketColorScheme.Palette.CLASSIC_DARK
            else -> PocketColorScheme.Palette.DARK
        }
        return base.withCustom(settings.customTheme)
    }

    private fun applySettingsToActiveController() {
        val s = _state.value
        val c = controller ?: return
        val tab = s.activeTab ?: return
        c.refreshPresentation(tab.kind, paletteFor(s.settings), s.settings)
        refreshEditorDiagnostics()
    }

    private fun applyRemoteText(path: String, text: String?) {
        if (text == null) return
        saveCoordinator.cancel(path)
        _state.update { st ->
            st.copy(
                tabs = st.tabs.map {
                    if (it.path == path) it.copy(text = text, savedText = text) else it
                },
            )
        }
        val tab = _state.value.tabs.firstOrNull { it.path == path } ?: return
        if (_state.value.activePath == path) {
            loadTabIntoEditor(tab)
            clearCompilerDiagnostics(path)
            scheduleLint(path, tab.kind, text)
            refreshStructure(path)
        }
        if (_state.value.markdownPreview?.path == path) {
            showMarkdownPreview(path, text)
        }
    }

    private fun schedulePersistSession() {
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            delay(400)
            persistSessionNow()
        }
    }

    private suspend fun persistSessionNow() {
        val s = _state.value
        val p = s.project ?: return
        val tab = s.activeTab
        if (tab != null) {
            settingsRepo.saveCursor(p.projectId, tab.path, CursorPos(tab.cursorLine, tab.cursorCol))
        }
        val cursors = s.tabs.associate { it.path to CursorPos(it.cursorLine, it.cursorCol) }
        settingsRepo.saveSession(
            p.projectId,
            ProjectSession(
                openTabs = s.tabs.map { it.path },
                activeFile = s.activePath,
                cursorByPath = cursors,
                expandedDirs = s.expandedDirs.toList(),
            ),
        )
    }

    private fun showMessage(text: String?) {
        messageJob?.cancel()
        _state.update { it.copy(message = text) }
        if (text != null) {
            messageJob = viewModelScope.launch {
                delay(4000)
                _state.update { if (it.message == text) it.copy(message = null) else it }
            }
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = null
        if (!appForeground) return
        pollJob = viewModelScope.launch {
            while (isActive && appForeground) {
                runPollOnce()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun runPollOnce() {
        try {
            val s = _state.value
            val project = s.project ?: return
            if (syncer.project?.id != project.projectId) return
            val localStates = HashMap<String, LocalState>()
            for (tab in s.tabs) {
                if (tab.readOnly) continue
                val local = when {
                    tab.dirty -> LocalState.DIRTY
                    tab.path in syncer.pendingPaths() -> LocalState.PENDING_PUSH
                    else -> LocalState.CLEAN
                }
                if (local != LocalState.CLEAN) localStates[tab.path] = local
            }
            for (path in syncer.pendingPaths()) {
                if (path !in localStates) localStates[path] = LocalState.PENDING_PUSH
            }
            when (val outcome = syncer.poll(localStates)) {
                WorkspaceSyncer.PollOutcome.NoProject -> Unit
                WorkspaceSyncer.PollOutcome.Unreachable -> {
                    _state.update { it.copy(providerUnreachable = true) }
                }
                is WorkspaceSyncer.PollOutcome.Ok -> {
                    _state.update { it.copy(providerUnreachable = false) }
                    for (delta in outcome.deltas) {
                        if (!currentCoroutineContext().isActive) break
                        if (syncer.project?.id != project.projectId) break
                        if (_state.value.project?.projectId != project.projectId) break
                        handleDelta(project, delta)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(providerUnreachable = true) }
        }
    }

    private fun currentLocalState(path: String): LocalState {
        val tab = _state.value.tabs.firstOrNull { it.path == path }
        return when {
            tab != null && !tab.readOnly && tab.dirty -> LocalState.DIRTY
            path in syncer.pendingPaths() -> LocalState.PENDING_PUSH
            else -> LocalState.CLEAN
        }
    }

    private suspend fun handleDelta(project: OpenedProject, delta: WorkspaceSyncer.RemoteDelta) {
        // Local state can change while the provider listing is in flight; never
        // act on the stale state captured when polling started.
        val effective = when (delta.local) {
            LocalState.CLEAN, LocalState.DIRTY, LocalState.PENDING_PUSH -> {
                val local = currentLocalState(delta.path)
                delta.copy(local = local, decision = ConflictResolver.decide(local, delta.remote))
            }
            else -> delta
        }
        val decision = effective.decision
        if (decision is ConflictDecision.Nothing) return
        when (decision) {
            ConflictDecision.Nothing -> Unit
            ConflictDecision.ProviderError -> {
                _state.update { it.copy(providerUnreachable = true) }
            }
            ConflictDecision.PullRemote -> {
                val read = syncer.pullRemote(effective.path)
                if (read == null) {
                    _state.update { it.copy(providerUnreachable = true) }
                    return
                }
                val after = currentLocalState(effective.path)
                val afterDecision = ConflictResolver.decide(after, effective.remote)
                if (after != LocalState.CLEAN && afterDecision is ConflictDecision.Conflict) {
                    // The user started typing while the remote read was in flight:
                    // do not overwrite the buffer, ask instead.
                    showConflict(effective.path, effective.remote, after, afterDecision, read.size, read.mtime)
                    loadProjectFiles(project)
                    return
                }
                val remoteText = ProjectRepository.decodeTextOrNull(read.bytes)
                applyRemoteText(effective.path, remoteText)
                loadProjectFiles(project)
            }
            ConflictDecision.DeleteLocal -> {
                repo.deleteLocal(project.projectId, effective.path)
                syncer.forgetSnapshotPaths(listOf(effective.path))
                removePathFromState(effective.path, includeChildren = false)
                loadProjectFiles(project)
            }
            is ConflictDecision.Conflict -> {
                showConflict(
                    path = effective.path,
                    remote = effective.remote,
                    local = effective.local,
                    decision = decision,
                    metaSize = effective.meta?.size ?: -1L,
                    metaMtime = effective.meta?.mtime ?: -1L,
                )
            }
        }
    }

    private fun showConflict(
        path: String,
        remote: RemoteState,
        local: LocalState,
        decision: ConflictDecision.Conflict,
        metaSize: Long,
        metaMtime: Long,
    ) {
        val fp = RemoteFingerprint(state = remote, size = metaSize, mtime = metaMtime)
        if (dismissedRemote[path] == fp) return
        if (_state.value.conflict != null) return
        if (conflictFingerprint == fp && _state.value.conflict?.path == path) return
        val remoteDeleted = remote == RemoteState.DELETED
        val kind = when (local) {
            LocalState.MOVED -> ConflictKind.MOVE
            else -> if (remoteDeleted) ConflictKind.DELETE else ConflictKind.EDIT
        }
        val title = when (kind) {
            ConflictKind.DELETE -> "Remote file deleted"
            ConflictKind.MOVE -> "Move conflict"
            ConflictKind.EDIT -> "File changed externally"
        }
        val message = when {
            remoteDeleted -> "This file was deleted from the project folder but has local changes here."
            local == LocalState.DIRTY -> "This file has unsaved edits and also changed in the project folder."
            local == LocalState.PENDING_DELETE -> "This file was deleted here but changed in the project folder."
            else -> "This file changed both locally and in the project folder."
        }
        conflictFingerprint = fp
        _state.update {
            it.copy(
                conflict = ConflictUi(
                    kind = kind,
                    path = path,
                    decision = decision,
                    remoteDeleted = remoteDeleted,
                    newPath = ConflictResolver.conflictCopyPath(path),
                    title = title,
                    message = message,
                ),
            )
        }
    }

    private fun scheduleLint(path: String, kind: String, text: String) {
        lintJob?.cancel()
        lintJob = viewModelScope.launch {
            delay(500)
            if (_state.value.activePath != null && _state.value.activePath != path) return@launch
            if (_state.value.tabs.none { it.path == path }) return@launch
            val diagnostics = Lint.lint(kind, text).map { it.copy(path = path) }
            _state.update { it.copy(problems = diagnostics) }
            refreshEditorDiagnostics()
        }
    }

    private fun clearCompilerDiagnostics(path: String) {
        if (_state.value.compilerProblems.none { it.path == path }) return
        _state.update { st ->
            st.copy(compilerProblems = st.compilerProblems.filterNot { it.path == path })
        }
        refreshEditorDiagnostics()
    }

    private fun refreshEditorDiagnostics() {
        val c = controller ?: return
        val path = c.currentPath ?: _state.value.activePath ?: return
        c.applyDiagnostics(path, _state.value.diagnosticsFor(path))
    }

    private fun refreshStructure(path: String) {
        structureJob?.cancel()
        structureJob = viewModelScope.launch {
            delay(300)
            val text = _state.value.tabs.firstOrNull { it.path == path }?.text ?: ""
            val symbols = StructureExtractor.extract(path, text)
            _state.update { it.copy(structure = symbols, structurePath = path) }
        }
    }

    private fun scheduleSuggestion() {
        suggestionJob?.cancel()
        suggestionJob = viewModelScope.launch {
            delay(800)
            val tab = activeTab() ?: return@launch
            val c = controller ?: return@launch
            val text = c.editor.text
            val lines = text.lines()
            val lineIdx = tab.cursorLine.coerceIn(0, lines.size - 1)
            val lineText = lines[lineIdx]
            val nextLine = lines.elementAtOrElse(lineIdx + 1) { null }
            val sug = InlineSuggestions.suggest(lineText, tab.cursorCol, tab.kind, nextLine)
            if (sug != null) {
                _state.update {
                    it.copy(
                        suggestion = SuggestionUi(
                            path = tab.path,
                            line = lineIdx,
                            from = sug.from,
                            to = sug.to,
                            text = sug.text,
                            cursorOffset = sug.cursorOffset,
                            preview = sug.text.take(30),
                        ),
                    )
                }
            } else {
                _state.update { it.copy(suggestion = null) }
            }
        }
    }

    override fun onCleared() {
        pollJob?.cancel()
        updateCheckJob?.cancel()
        updateCheckJob = null
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        updateInstallJob?.cancel()
        updateInstallJob = null
        updater.cancelDownload()
        suggestionJob?.cancel()
        findJob?.cancel()
        findInFilesJob?.cancel()
        sessionJob?.cancel()
        messageJob?.cancel()
        lintJob?.cancel()
        completionJob?.cancel()
        structureJob?.cancel()
        markdownJob?.cancel()
        markdownJob = null
        activeRunJob?.cancel()
        activeRunJob = null
        val run = activeRun
        activeRun = null
        if (run != null) {
            CoroutineScope(Dispatchers.IO).launch { runCatching { run.stop() } }
        }
        sqlRunJob?.cancel()
        sqlRunJob = null
        val sqlRun = sqlRunSession
        sqlRunSession = null
        if (sqlRun != null) {
            CoroutineScope(Dispatchers.IO).launch { runCatching { sqlRun.stop() } }
        }
        saveCoordinator.cancelAll()
        syncer.detach()
        terminalEngine.dispose()
        controller?.dispose()
        controller = null
        super.onCleared()
    }

    companion object {
        const val POLL_INTERVAL_MS = 3000L
        /** Consent version required before any online fallback is allowed. */
        const val ONLINE_CONSENT_VERSION = OnlineLogic.CONSENT_VERSION
        const val MAX_CONSOLE_RAW_CHARS = 400_000
        const val MAX_CONSOLE_LINES = 5000
        private val SQLITE_FILE_EXTS = setOf("db", "sqlite")
        private const val DEFAULT_SQL_SOURCE = "query.sql"
        const val MAX_FIND_IN_FILES_RESULTS = 300
        const val MAX_FIND_IN_FILES_FILE_BYTES = 600L * 1024L
        const val MAX_IMPORT_FILES = 500
        const val MAX_IMPORT_FILE_BYTES = 25 * 1024 * 1024
        const val MAX_ZIP_IMPORT_BYTES = 32 * 1024 * 1024

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MainViewModel(
                    container.appContext,
                    container.settingsRepository,
                    container.projectRepository,
                    container.workspaceSyncer,
                    container.runCoordinator,
                    container.terminalEngine,
                    container.linuxEnvManager,
                    container.appUpdater,
                    container.previewController,
                    container.adManager,
                )
            }
        }
    }

    // --- Live Preview (Phase 4) ---

    fun runAppPreview() {
        val project = _state.value.project
        if (project == null) {
            showMessage("Open a project folder first.")
            return
        }
        val files = _state.value.files
        val active = _state.value.activePath
        val entry = when {
            files.any { it.path.equals("index.html", ignoreCase = true) } ->
                files.first { it.path.equals("index.html", ignoreCase = true) }.path
            active != null && MimeTypes.isHtml(active) -> active
            else -> files.firstOrNull { MimeTypes.isHtml(it.path) }?.path ?: ""
        }
        openLivePreview(entryPath = entry, openExternal = _state.value.settings.openInBrowser)
    }

    fun runCurrentFilePreview() {
        val path = _state.value.activePath
        if (path == null) {
            runAppPreview()
            return
        }
        openLivePreview(entryPath = path, openExternal = false)
    }

    fun openPreviewInBrowser() {
        val active = _state.value.activePath
        val entry = if (active != null && MimeTypes.isHtml(active)) active else null
        if (entry != null) {
            openLivePreview(entryPath = entry, openExternal = true)
        } else {
            val files = _state.value.files
            val idx = files.firstOrNull { it.path.equals("index.html", ignoreCase = true) }?.path
                ?: files.firstOrNull { MimeTypes.isHtml(it.path) }?.path
                ?: ""
            openLivePreview(entryPath = idx, openExternal = true)
        }
    }

    private fun openLivePreview(entryPath: String, openExternal: Boolean) {
        val project = _state.value.project
        if (project == null) {
            showMessage("Open a project folder first.")
            return
        }
        val settings = _state.value.settings
        val preset = PreviewDevicePreset.byId(settings.previewDevicePreset)
        if (!openExternal) {
            _state.update { it.copy(markdownPreview = null, activePanel = null) }
        }
        val url = previewController.startPreview(
            projectId = project.projectId,
            projectName = project.name,
            rootDir = File(project.mirrorDir),
            entryPath = entryPath,
            preferredPort = settings.previewPort,
            spaFallback = settings.previewSpaFallback,
            devicePreset = preset,
            openBuffers = ::currentOpenBuffersSnapshot,
            showUi = !openExternal,
        )
        if (url != null && openExternal) {
            openExternalBrowser(appContext, url)
            showMessage("Preview server running at $url")
        }
    }

    private fun currentOpenBuffersSnapshot(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val activePath = controller?.currentPath
        val liveText = controller?.editor?.text?.toString()
        for (tab in _state.value.tabs) {
            out[tab.path] = if (tab.path == activePath && liveText != null) liveText else tab.text
        }
        return out
    }

    fun hidePreviewUi() = previewController.hideUiKeepServer()
    fun showPreviewUi() = previewController.showUiIfRunning()
    fun stopPreview() = previewController.stopPreview()
    fun reloadPreview() = previewController.requestReload()
    fun hardRefreshPreview() = previewController.requestHardRefresh()
    fun navigatePreview(raw: String) = previewController.navigateTo(raw)
    fun onPreviewBrowserNavigated(url: String) = previewController.updateCurrentUrlFromBrowser(url)
    fun togglePreviewConsole() = previewController.toggleConsole()
    fun clearPreviewConsole() = previewController.clearConsole()
    fun evalPreviewJs(code: String) = previewController.evalJs(code)
    fun togglePreviewRotate() = previewController.toggleRotate()
    fun togglePreviewFullScreen() = previewController.toggleFullScreen()
    fun openLanShareDialog() = previewController.openLanShareDialog()
    fun closeLanShareDialog() = previewController.closeLanShareDialog()
    fun setPreviewWifiShare(enabled: Boolean) = previewController.setWifiShareEnabled(enabled)
    fun openPreviewViewSource() = previewController.openViewSource()
    fun closePreviewViewSource() = previewController.closeViewSource()
    fun clearPreviewError() = previewController.clearError()
    fun showPreviewError(msg: String) = showMessage(msg)

    fun setPreviewDevicePreset(preset: PreviewDevicePreset) {
        previewController.setDevicePreset(preset)
        viewModelScope.launch { settingsRepo.setPreviewDevicePreset(preset.id) }
    }

    fun setPreviewPort(port: Int) {
        viewModelScope.launch { settingsRepo.setPreviewPort(port.coerceIn(1024, 65535)) }
    }

    fun setPreviewSpaFallback(enabled: Boolean) {
        previewController.setSpaFallback(enabled)
        viewModelScope.launch { settingsRepo.setPreviewSpaFallback(enabled) }
    }

    fun jumpToPreviewSource(path: String, line: Int) {
        if (!_state.value.isWide) previewController.hideUiKeepServer()
        openFileAt(path, line.coerceAtLeast(1), 1)
    }

    // --- Swing Designer & Converter (Phase 5) ---

    fun openSwingDesigner(explicitPath: String? = null) {
        val project = _state.value.project
        if (project == null) {
            showMessage("Open a project folder first.")
            return
        }
        val active = _state.value.activePath
        val formPath = when {
            explicitPath != null && SwingFormModel.isFormFile(explicitPath) -> explicitPath
            active != null && SwingFormModel.isFormFile(active) -> active
            else -> _state.value.files.firstOrNull { SwingFormModel.isFormFile(it.path) }?.path ?: "Main.form.json"
        }
        val openTabText = _state.value.tabs.firstOrNull { it.path == formPath }?.text
        val diskFile = File(project.mirrorDir, formPath)
        val raw = openTabText ?: if (diskFile.isFile) runCatching { diskFile.readText() }.getOrNull() else null
        val fallbackClass = SwingFormModel.classNameFromFormPath(formPath)
        val form = if (raw == null) {
            SwingFormModel.starterSwingForm().copy(className = fallbackClass)
        } else {
            when (val parsed = SwingFormModel.parseForm(raw, fallbackClass)) {
                is FormParseResult.Ok -> parsed.form
                is FormParseResult.Err -> {
                    showMessage("Could not parse $formPath: ${parsed.message}")
                    return
                }
            }
        }
        _state.update { it.copy(overlay = Overlay.SwingDesigner(formPath, form)) }
    }

    fun closeSwingDesigner() {
        if (_state.value.overlay is Overlay.SwingDesigner) {
            _state.update { it.copy(overlay = null) }
        }
    }

    fun saveSwingForm(formPath: String, form: SwingForm) {
        val project = _state.value.project ?: return
        val normalized = SwingFormModel.normalizeForm(form, SwingFormModel.classNameFromFormPath(formPath))
        val jsonText = SwingFormModel.serializeForm(normalized)
        val javaPath = SwingFormModel.javaPathFor(formPath, normalized)
        val javaText = SwingJavaGenerator.generateJava(normalized)
        viewModelScope.launch {
            val okJson = syncer.saveMirror(formPath, jsonText)
            val okJava = syncer.saveMirror(javaPath, javaText)
            if (okJson) syncer.enqueuePush(viewModelScope, formPath)
            if (okJava) syncer.enqueuePush(viewModelScope, javaPath)
            val files = repo.listMirror(project.projectId)
            _state.update { st ->
                val updatedTabs = st.tabs.map { tab ->
                    when (tab.path) {
                        formPath -> tab.copy(text = jsonText, savedText = jsonText)
                        javaPath -> tab.copy(text = javaText, savedText = javaText)
                        else -> tab
                    }
                }
                st.copy(
                    files = files,
                    tabs = updatedTabs,
                    pendingPushes = syncer.pendingPushCount(),
                )
            }
            val activePath = controller?.currentPath
            if (activePath == formPath) controller?.replaceWholeTextSilently(jsonText, 0, 0)
            else if (activePath == javaPath) controller?.replaceWholeTextSilently(javaText, 0, 0)
            showMessage("Saved $formPath and regenerated $javaPath")
        }
    }

    fun importSwingJava() {
        val project = _state.value.project
        val tab = activeTab()
        if (project == null || tab == null || !tab.path.endsWith(".java", ignoreCase = true)) {
            showMessage("Open a Swing .java file to import it into the designer.")
            return
        }
        val code = controller?.editor?.text?.toString()?.takeIf { _state.value.activePath == tab.path } ?: tab.text
        val fallbackClass = SwingFormModel.sanitizeClassName(tab.path.substringAfterLast('/'))
        val result = SwingConverter.convertJavaToForm(code, fallbackClass)
        val dir = if ('/' in tab.path) tab.path.substringBeforeLast('/') else ""
        val formPath = if (dir.isNotEmpty()) "$dir/${result.form.className}.form.json" else "${result.form.className}.form.json"
        saveSwingForm(formPath, result.form)
        _state.update { it.copy(overlay = Overlay.SwingDesigner(formPath, result.form)) }
        val r = result.report
        val skipped = if (r.actionsSkipped > 0) " (${r.actionsSkipped} actions skipped)" else ""
        showMessage("Imported ${r.componentsImported} components, ${r.actionsImported} actions$skipped")
    }

    // --- Start.io 24h Rewarded Pass ---

    fun requestWifiShareWithAd(enabled: Boolean) {
        if (!enabled || adManager.isPassActive()) {
            setPreviewWifiShare(enabled)
            return
        }
        pendingPassAction = { setPreviewWifiShare(true) }
        adManager.openPassPrompt(AdPassFeature.WIFI_SHARE)
    }

    fun requestSwingSaveWithAd(formPath: String, form: SwingForm, onSaved: () -> Unit) {
        if (adManager.isPassActive()) {
            saveSwingForm(formPath, form)
            onSaved()
            return
        }
        pendingPassAction = {
            saveSwingForm(formPath, form)
            onSaved()
        }
        adManager.openPassPrompt(AdPassFeature.SWING_EXPORT)
    }

    fun openSupportPassPrompt() {
        pendingPassAction = null
        adManager.openPassPrompt(AdPassFeature.SWING_EXPORT)
    }

    fun watchAdForPass(activity: Activity?) {
        adManager.showRewardedPass(
            activity = activity,
            onUnlocked = {
                val action = pendingPassAction
                pendingPassAction = null
                showMessage("24-hour pass unlocked — thank you!")
                action?.invoke()
            },
            onDismissedWithoutReward = {
                adManager.setPromptError("Watch the full short ad to unlock the 24-hour pass.")
            },
            onUnavailable = { msg ->
                adManager.setPromptError(msg)
            },
        )
    }

    fun continueWithoutAdOffline() {
        val action = pendingPassAction
        pendingPassAction = null
        adManager.dismissPassPrompt()
        action?.invoke()
    }

    fun dismissAdPassPrompt() {
        pendingPassAction = null
        adManager.dismissPassPrompt()
    }

    // --- CodeCoins ---

    fun openCodeCoinsPrompt() {
        pendingCoinAction = null
        adManager.openCoinPrompt(requiredTenths = 0)
    }

    fun watchAdForCodeCoins(activity: Activity?) {
        adManager.showRewardedCoins(
            activity = activity,
            onEarned = { newBalance ->
                val action = pendingCoinAction
                pendingCoinAction = null
                showMessage("+2.0 CodeCoins earned! Balance: $newBalance")
                action?.invoke()
            },
            onDismissedWithoutReward = {
                adManager.setCoinPromptError("Watch the full short ad to earn +2.0 CodeCoins.")
            },
            onUnavailable = { msg ->
                adManager.setCoinPromptError(msg)
            },
        )
    }

    fun dismissCodeCoinsPrompt() {
        pendingCoinAction = null
        adManager.dismissCoinPrompt()
    }
}
