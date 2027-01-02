package com.pocketcode.app.ui

import com.pocketcode.app.ads.CodeCoinsUiState
import com.pocketcode.app.ads.GatedAction
import com.pocketcode.app.data.projects.OpenedProject
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.data.runtimes.LinuxRuntimeUiState
import com.pocketcode.app.data.settings.AppSettings
import com.pocketcode.app.data.update.UpdateUiState
import com.pocketcode.app.data.workspace.CodeSymbol
import com.pocketcode.app.data.workspace.ConflictDecision
import com.pocketcode.app.data.workspace.LintDiagnostic
import com.pocketcode.app.data.workspace.run.AnsiLine
import com.pocketcode.app.data.workspace.run.EngineId
import com.pocketcode.app.data.workspace.run.SqlMode
import com.pocketcode.app.data.workspace.run.SqlStatementResult
import com.pocketcode.app.data.workspace.run.SqlTableInfo
import com.pocketcode.app.data.workspace.run.completion.CompletionItem
import com.pocketcode.app.data.workspace.terminal.TerminalEngine
import com.pocketcode.app.designer.SwingForm
import com.pocketcode.app.editor.Languages
import com.pocketcode.app.editor.TextSearch
import com.pocketcode.app.preview.PreviewState

/** An open editor tab. Text/savedText live in the ViewModel so rotation is lossless. */
data class EditorTab(
    val path: String,
    val text: String,
    val savedText: String,
    val languageId: String,
    val kind: String,
    val cursorLine: Int = 0,
    val cursorCol: Int = 0,
    val readOnly: Boolean = false,
) {
    val name: String get() = path.substringAfterLast('/')
    val dirty: Boolean get() = !readOnly && text != savedText
    val languageName: String get() = Languages.get(languageId).name
}

/** Bottom bar panels (compact uses bottom sheets; wide docks them in the sidebar). */
enum class Panel(val label: String) {
    FILES("Files"),
    RECENT("Recent"),
    SEARCH("Search"),
    STRUCTURE("Structure"),
    OUTPUT("Output"),
    TERMINAL("Terminal"),
    PROBLEMS("Problems"),
}

/** Docked sidebar tools on wide layouts (>= 600 dp). */
enum class WideTool(val title: String) {
    PROJECT("Project"),
    RECENT("Recent"),
    SEARCH("Find in Files"),
    STRUCTURE("Structure"),
    OUTPUT("Output"),
    TERMINAL("Terminal"),
    PROBLEMS("Problems"),
}

data class FindUiState(
    val visible: Boolean = false,
    val query: String = "",
    val replacement: String = "",
    val showReplace: Boolean = false,
    val caseSensitive: Boolean = false,
    val regex: Boolean = false,
    val matches: List<TextSearch.Match> = emptyList(),
    val currentIndex: Int = -1,
    val invalidRegex: Boolean = false,
)

data class FileMatch(
    val path: String,
    val line: Int,
    val lineText: String,
    val start: Int,
    val end: Int,
)

data class FindInFilesUiState(
    val query: String = "",
    val replacement: String = "",
    val replaceMode: Boolean = false,
    val caseSensitive: Boolean = false,
    val regex: Boolean = false,
    val results: List<FileMatch> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val truncated: Boolean = false,
)

data class SuggestionUi(
    val path: String,
    val line: Int,
    val from: Int,
    val to: Int,
    val text: String,
    val cursorOffset: Int,
    val preview: String,
)

enum class ConflictKind { EDIT, DELETE, MOVE }

data class ConflictUi(
    val kind: ConflictKind,
    val path: String,
    val decision: ConflictDecision.Conflict,
    val remoteDeleted: Boolean = false,
    val newPath: String? = null,
    val title: String,
    val message: String,
)

/** File-tree clipboard (copy or cut) for paste operations. */
data class FileClipboard(
    val paths: List<String>,
    val cut: Boolean,
)

/** Batch import prompt shown when an imported entry collides with an existing path. */
data class ImportConflictUi(
    val targetPath: String,
    val sourceName: String,
    val index: Int,
    val total: Int,
    val isDirectory: Boolean = false,
)

/** Rendered Markdown preview. [baseUrl] lets WebView resolve relative images. */
data class MarkdownPreviewUi(
    val path: String,
    val html: String,
    val baseUrl: String,
    val fullScreen: Boolean,
)

/** State for the engine Run/Output console. Lines are ANSI-parsed for rendering. */
data class RunConsoleUi(
    val lines: List<AnsiLine> = emptyList(),
    val running: Boolean = false,
    val engineId: EngineId? = null,
    val engineName: String = "",
    val sourcePath: String? = null,
    val exitCode: Int? = null,
    val signal: Int? = null,
    val stopped: Boolean = false,
    val error: String? = null,
    val guidance: String? = null,
    val guidanceCanEnableOnline: Boolean = false,
    val guidanceCanOpenRuntimes: Boolean = false,
    val guidanceCanOpenMapping: Boolean = false,
    val stdinEnabled: Boolean = false,
    val endsWithNewline: Boolean = true,
    val wrap: Boolean = true,
)

/** One SQL workspace script tab. */
data class SqlTabUi(
    val id: String,
    val title: String,
    val text: String = "",
    val databasePath: String = "",
    val sourcePath: String? = null,
)

/** SQL workspace: tabs, schema tree, results grid, timing, history and console. */
data class SqlWorkspaceUi(
    val tabs: List<SqlTabUi> = emptyList(),
    val activeTabId: String? = null,
    val running: Boolean = false,
    val results: List<SqlStatementResult> = emptyList(),
    val selectedResultIndex: Int = -1,
    val schema: List<SqlTableInfo> = emptyList(),
    val consoleLines: List<AnsiLine> = emptyList(),
    val error: String? = null,
    val headers: Boolean = true,
    val mode: SqlMode = SqlMode.TABLE,
    val dbPath: String = "",
) {
    val activeTab: SqlTabUi?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    val selectedResult: SqlStatementResult?
        get() = results.getOrNull(selectedResultIndex) ?: results.lastOrNull()
}

sealed interface InputAction {
    data class NewFile(val parentDir: String) : InputAction
    data class NewFolder(val parentDir: String) : InputAction
    object NewProject : InputAction
    data class Rename(val path: String) : InputAction
    data class RenameTerminal(val id: String) : InputAction
}

sealed interface Overlay {
    data object QuickOpen : Overlay
    data object SearchEverywhere : Overlay
    data object GoToLine : Overlay
    data object Shortcuts : Overlay
    data object KeyBarSettings : Overlay
    data object Settings : Overlay
    data object ThemeCustomizer : Overlay
    data object Runtimes : Overlay
    data object CssTools : Overlay
    data object SqlWorkspace : Overlay
    data class SwingDesigner(val path: String, val form: SwingForm) : Overlay
    data class Input(
        val action: InputAction,
        val title: String,
        val initial: String = "",
        val hint: String = "",
    ) : Overlay
    data class ConfirmDelete(val paths: List<String>) : Overlay
}

data class CodeCoinsPrompt(
    val requiredAction: GatedAction? = null,
)

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val settingsLoaded: Boolean = false,
    val isWide: Boolean = false,
    val project: OpenedProject? = null,
    val files: List<ProjectFile> = emptyList(),
    val expandedDirs: Set<String> = emptySet(),
    val selectedDir: String = "",
    val tabs: List<EditorTab> = emptyList(),
    val activePath: String? = null,
    val loadingProject: Boolean = false,
    val drawerOpen: Boolean = false,
    val activePanel: Panel? = null,
    val sidebarTool: WideTool? = null,
    val find: FindUiState = FindUiState(),
    val findInFiles: FindInFilesUiState = FindInFilesUiState(),
    val suggestion: SuggestionUi? = null,
    val overlay: Overlay? = null,
    val conflict: ConflictUi? = null,
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: FileClipboard? = null,
    val importConflict: ImportConflictUi? = null,
    val markdownPreview: MarkdownPreviewUi? = null,
    val preview: PreviewState = PreviewState(),
    /** Lint diagnostics for the active file; each entry carries its [path]. */
    val problems: List<LintDiagnostic> = emptyList(),
    val lintPath: String? = null,
    /** Compiler diagnostics from the last Java run (project-relative paths). */
    val compilerProblems: List<LintDiagnostic> = emptyList(),
    val newProjectTemplateId: String = "html",
    val structure: List<CodeSymbol> = emptyList(),
    val structurePath: String? = null,
    val runConsole: RunConsoleUi = RunConsoleUi(),
    val terminalTabs: List<TerminalEngine.TabInfo> = emptyList(),
    val activeTerminalId: String? = null,
    val terminalCtrl: Boolean = false,
    val terminalAlt: Boolean = false,
    val sqlWorkspace: SqlWorkspaceUi = SqlWorkspaceUi(),
    val completionItems: List<CompletionItem> = emptyList(),
    val completionPrefix: String = "",
    val completionLine: Int = 0,
    val completionCol: Int = 0,
    val linuxRuntime: LinuxRuntimeUiState = LinuxRuntimeUiState(),
    val onlineConsentPrompt: Boolean = false,
    val message: String? = null,
    val providerUnreachable: Boolean = false,
    val pendingPushes: Int = 0,
    val pushFailure: String? = null,
    val update: UpdateUiState = UpdateUiState(),
    val codeCoins: CodeCoinsUiState = CodeCoinsUiState(),
    val codeCoinsDialog: CodeCoinsPrompt? = null,
) {
    val activeTab: EditorTab? get() = tabs.firstOrNull { it.path == activePath }

    /** Lint + compiler diagnostics shown together in Problems and the editor gutter. */
    val allProblems: List<LintDiagnostic>
        get() = compilerProblems + problems

    /** Diagnostics relevant to a given source path (null entries apply to the active file). */
    fun diagnosticsFor(path: String): List<LintDiagnostic> =
        allProblems.filter { it.path == null || it.path == path }

    val projectPinned: Boolean
        get() = project?.let { p -> settings.pinned.any { it.id == p.uri } } == true

    val statusText: String
        get() = when {
            loadingProject -> "Opening..."
            project == null -> ""
            activeTab?.dirty == true -> "Unsaved"
            pendingPushes > 0 -> "Saving..."
            pushFailure != null -> "Save failed"
            providerUnreachable -> "Saved locally (folder offline)"
            else -> "Saved"
        }

    val activeFileMatches: List<FileMatch>
        get() = findInFiles.results
}
