package com.pocketcode.app.ui

import com.pocketcode.app.data.projects.OpenedProject
import com.pocketcode.app.data.projects.ProjectFile
import com.pocketcode.app.data.projects.Templates
import com.pocketcode.app.data.settings.AppSettings
import com.pocketcode.app.data.workspace.CodeSymbol
import com.pocketcode.app.data.workspace.ConflictDecision
import com.pocketcode.app.data.workspace.LintDiagnostic
import com.pocketcode.app.data.workspace.run.completion.CompletionItem
import com.pocketcode.app.data.workspace.run.completion.CompletionManager
import com.pocketcode.app.data.workspace.run.completion.CompletionContext
import com.pocketcode.app.data.workspace.run.EngineId
import com.pocketcode.app.data.workspace.run.RunLine
import com.pocketcode.app.data.workspace.run.RunSession
import com.pocketcode.app.data.workspace.terminal.TerminalSession
import com.pocketcode.app.editor.Languages
import com.pocketcode.app.editor.TextSearch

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
    PROBLEMS("Problems"),
}

/** Docked sidebar tools on wide layouts (>= 600 dp). */
enum class WideTool(val title: String) {
    PROJECT("Project"),
    RECENT("Recent"),
    SEARCH("Find in Files"),
    STRUCTURE("Structure"),
    OUTPUT("Output"),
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

sealed interface InputAction {
    data class NewFile(val parentDir: String) : InputAction
    data class NewFolder(val parentDir: String) : InputAction
    object NewProject : InputAction
    data class Rename(val path: String) : InputAction
}

sealed interface Overlay {
    data object QuickOpen : Overlay
    data object SearchEverywhere : Overlay
    data object GoToLine : Overlay
    data object Shortcuts : Overlay
    data object KeyBarSettings : Overlay
    data object Settings : Overlay
    data object CssTools : Overlay
    data class Input(
        val action: InputAction,
        val title: String,
        val initial: String = "",
        val hint: String = "",
    ) : Overlay
    data class ConfirmDelete(val paths: List<String>) : Overlay
}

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
    val problems: List<LintDiagnostic> = emptyList(),
    val lintPath: String? = null,
    val newProjectTemplateId: String = "html",
    val structure: List<CodeSymbol> = emptyList(),
    val structurePath: String? = null,
    val runSession: RunSession? = null,
    val runOutput: List<RunLine> = emptyList(),
    val terminalSessions: List<TerminalSession> = emptyList(),
    val activeTerminalId: String? = null,
    val terminalOutput: Map<String, List<String>> = emptyMap(),
    val terminalRunning: Map<String, Boolean> = emptyMap(),
    val completionItems: List<CompletionItem> = emptyList(),
    val completionPrefix: String = "",
    val completionLine: Int = 0,
    val completionCol: Int = 0,
    val message: String? = null,
    val providerUnreachable: Boolean = false,
    val pendingPushes: Int = 0,
    val pushFailure: String? = null,
) {
    val activeTab: EditorTab? get() = tabs.firstOrNull { it.path == activePath }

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
