package com.pocketcode.app.ui.editor

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.pocketcode.app.R
import com.pocketcode.app.data.settings.AppSettings
import com.pocketcode.app.data.workspace.LintDiagnostic
import com.pocketcode.app.data.workspace.LintSeverity
import com.pocketcode.app.editor.EditorTextOps
import com.pocketcode.app.editor.PocketColorScheme
import com.pocketcode.app.editor.PocketLanguage
import com.pocketcode.app.editor.TextSearch
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.SubscriptionReceipt
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticDetail
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticsContainer
import io.github.rosemoe.sora.widget.CodeEditor
import kotlin.math.max
import kotlin.math.min

/** Sora [CodeEditor] configured with Pocket Code fonts and defaults. */
class SoraEditorView(context: Context) : CodeEditor(context) {
    private val mono: Typeface = ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular)
        ?: Typeface.MONOSPACE
    private val monoMedium: Typeface = ResourcesCompat.getFont(context, R.font.jetbrains_mono_medium)
        ?: Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    init {
        setTypefaceText(mono)
        setTypefaceLineNumber(mono)
        setUndoEnabled(true)
        setHighlightCurrentLine(true)
        setHighlightBracketPair(true)
        setScrollBarEnabled(true)
        setLineSpacingMultiplier(1.15f)
        setCursorWidth(2.5f)
        setWordwrap(false)
        setTabWidth(4)
        setLineNumberEnabled(true)
    }

    fun useMediumLineNumbers(medium: Boolean) {
        setTypefaceLineNumber(if (medium) monoMedium else mono)
    }
}

/**
 * Bridge between Sora's [CodeEditor] and the ViewModel. The ViewModel owns the
 * canonical tab text and pushes loads/programmatic edits here; user edits and
 * selection changes are reported back through [Listener].
 */
class EditorController(val editor: SoraEditorView) {
    interface Listener {
        fun onEditorTextChanged(text: String, fromUser: Boolean)
        fun onEditorSelectionChanged(leftLine: Int, leftCol: Int, rightLine: Int, rightCol: Int, selected: Boolean)
    }

    var listener: Listener? = null

    /** True while applying a programmatic change; suppresses listener callbacks. */
    private var loading = false

    /** True while applying an edit we initiated (so suggestions are not recomputed). */
    private var applyingProgrammatic = false

    var currentPath: String? = null
        private set

    private val subscriptions = ArrayList<SubscriptionReceipt<*>>()

    init {
        subscriptions += editor.subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
            if (loading) return@subscribeEvent
            listener?.onEditorTextChanged(editor.text.toString(), !applyingProgrammatic)
        }
        subscriptions += editor.subscribeEvent(SelectionChangeEvent::class.java) { _, _ ->
            if (loading) return@subscribeEvent
            val c = editor.cursor
            listener?.onEditorSelectionChanged(
                c.leftLine, c.leftColumn, c.rightLine, c.rightColumn, c.isSelected,
            )
        }
    }

    fun dispose() {
        listener = null
        subscriptions.forEach { it.unsubscribe() }
        subscriptions.clear()
    }

    fun applySettings(settings: AppSettings) {
        editor.setWordwrap(settings.wordWrap)
        editor.setLineNumberEnabled(settings.lineNumbers)
        editor.setTabWidth(settings.tabSize)
        (editor.editorLanguage as? PocketLanguage)?.tabSize = settings.tabSize
        editor.setTextSize(settings.fontSize.toFloat())
        editor.useMediumLineNumbers(settings.largeText)
    }

    data class LoadRequest(
        val path: String,
        val text: String,
        val highlightKind: String,
        val palette: PocketColorScheme.Palette,
        val settings: AppSettings,
        val cursorLine: Int = 0,
        val cursorCol: Int = 0,
        val selection: EditorSelection? = null,
    )

    data class EditorSelection(
        val startLine: Int,
        val startCol: Int,
        val endLine: Int,
        val endCol: Int,
    )

    /** Loads a tab into the editor, replacing text/language/theme and restoring selection. */
    fun load(request: LoadRequest) {
        loading = true
        try {
            currentPath = request.path
            editor.setColorScheme(PocketColorScheme.create(request.palette))
            editor.setEditorLanguage(PocketLanguage(request.highlightKind, request.settings.tabSize))
            applySettings(request.settings)
            editor.setText(request.text)
            val lineCount = max(editor.text.lineCount, 1)
            val line = request.cursorLine.coerceIn(0, lineCount - 1)
            val maxCol = editor.text.getLine(line).length
            val col = request.cursorCol.coerceIn(0, maxCol)
            val sel = request.selection
            if (sel != null) {
                val sl = sel.startLine.coerceIn(0, lineCount - 1)
                val el = sel.endLine.coerceIn(0, lineCount - 1)
                val sc = sel.startCol.coerceIn(0, editor.text.getLine(sl).length)
                val ec = sel.endCol.coerceIn(0, editor.text.getLine(el).length)
                editor.setSelectionRegion(sl, sc, el, ec)
                notifySelection()
            } else {
                editor.setSelection(line, col)
                listener?.onEditorSelectionChanged(line, col, line, col, false)
            }
        } finally {
            loading = false
        }
        scrollToCursor()
    }

    /** Re-applies language/theme after settings changed without replacing text or undo history. */
    fun refreshPresentation(highlightKind: String, palette: PocketColorScheme.Palette, settings: AppSettings) {
        editor.setColorScheme(PocketColorScheme.create(palette))
        editor.setEditorLanguage(PocketLanguage(highlightKind, settings.tabSize))
        applySettings(settings)
    }

    private fun notifySelection() {
        val c = editor.cursor
        listener?.onEditorSelectionChanged(
            c.leftLine, c.leftColumn, c.rightLine, c.rightColumn, c.isSelected,
        )
    }

    private fun scrollToCursor() {
        val line = editor.cursor.leftLine
        val col = editor.cursor.leftColumn
        if (editor.isAttachedToWindow) {
            editor.ensurePositionVisible(line, col)
        } else {
            editor.post { editor.ensurePositionVisible(line, col) }
        }
    }

    /**
     * Inserts [text] at the cursor (replacing a selection) and places the
     * cursor [cursorFromStart] characters into the inserted text (default end).
     */
    fun insertAtCursor(text: String, cursorFromStart: Int = text.length) {
        applyingProgrammatic = true
        try {
            val selectionOffset = cursorFromStart.coerceIn(0, text.length)
            editor.insertText(text, selectionOffset)
        } finally {
            applyingProgrammatic = false
        }
    }

    /** Applies a pure line edit (toggle comment / move / duplicate) through Sora's undoable content. */
    fun applyLineEdit(edit: EditorTextOps.LineEdit) {
        applyingProgrammatic = true
        try {
            val content = editor.text
            val endLine = edit.endLine.coerceIn(0, max(content.lineCount - 1, 0))
            val endLen = content.getLine(endLine).length
            content.replace(
                edit.startLine.coerceIn(0, max(content.lineCount - 1, 0)),
                edit.startCol.coerceIn(0, content.getLine(edit.startLine.coerceIn(0, max(content.lineCount - 1, 0))).length),
                endLine,
                edit.endCol.coerceIn(0, endLen),
                edit.replacement,
            )
            val newLine = edit.newCursorLine.coerceIn(0, max(content.lineCount - 1, 0))
            val newCol = edit.newCursorCol.coerceIn(0, content.getLine(newLine).length)
            editor.setSelection(newLine, newCol)
            editor.ensurePositionVisible(newLine, newCol)
        } finally {
            applyingProgrammatic = false
        }
    }

    /**
     * Replaces text in the editor without firing callbacks (caller updates its
     * own state) but preserving undo history via Content.replace.
     */
    fun replaceWholeTextSilently(newText: String, cursorLine: Int, cursorCol: Int) {
        loading = true
        try {
            val content = editor.text
            val lastLine = max(content.lineCount - 1, 0)
            val lastCol = content.getLine(lastLine).length
            content.replace(0, 0, lastLine, lastCol, newText)
            val line = cursorLine.coerceIn(0, max(content.lineCount - 1, 0))
            val col = cursorCol.coerceIn(0, content.getLine(line).length)
            editor.setSelection(line, col)
            listener?.onEditorSelectionChanged(line, col, line, col, false)
        } finally {
            loading = false
        }
        scrollToCursor()
    }

    /** Replaces a range and places the cursor at the given position inside the replacement. */
    fun replaceRangeAndSelect(
        startLine: Int,
        startCol: Int,
        endLine: Int,
        endCol: Int,
        text: String,
        resultingCursorLine: Int,
        resultingCursorCol: Int,
        clearSuggestionRefresh: Boolean = false,
    ) {
        applyingProgrammatic = true
        try {
            val content = editor.text
            content.replace(startLine, startCol, endLine, endCol, text)
            val line = resultingCursorLine.coerceIn(0, max(content.lineCount - 1, 0))
            val col = resultingCursorCol.coerceIn(0, content.getLine(line).length)
            editor.setSelection(line, col)
            editor.ensurePositionVisible(line, col)
        } finally {
            applyingProgrammatic = false
        }
        if (clearSuggestionRefresh) {
            listener?.onEditorSelectionChanged(editor.cursor.leftLine, editor.cursor.leftColumn, editor.cursor.rightLine, editor.cursor.rightColumn, editor.cursor.isSelected)
        }
    }

    fun selectRange(startLine: Int, startCol: Int, endLine: Int, endCol: Int, scroll: Boolean = true) {
        loading = true
        try {
            editor.setSelectionRegion(startLine, startCol, endLine, endCol)
        } finally {
            loading = false
        }
        if (scroll) {
            if (editor.isAttachedToWindow) {
                editor.ensurePositionVisible(endLine, endCol)
            } else {
                editor.post { editor.ensurePositionVisible(endLine, endCol) }
            }
        }
        notifySelection()
    }

    fun selectOffsets(text: String, startOffset: Int, endOffset: Int) {
        val (sl, sc) = TextSearch.offsetToLineCol(text, startOffset)
        val (el, ec) = TextSearch.offsetToLineCol(text, endOffset)
        selectRange(sl, sc, el, ec)
    }

    fun undo() {
        editor.undo()
    }

    fun redo() {
        editor.redo()
    }

    fun cursorLine(): Int = editor.cursor.leftLine
    fun cursorCol(): Int = editor.cursor.leftColumn

    /**
     * Publishes lint/compiler diagnostics to Sora's problem indicator and
     * tooltip. Only diagnostics for [path] (or without a path) are applied.
     */
    fun applyDiagnostics(path: String, diagnostics: List<LintDiagnostic>) {
        if (currentPath != path) return
        val content = editor.text
        val container = DiagnosticsContainer()
        val textLength = content.length
        if (textLength > 0) {
            diagnostics.forEachIndexed { index, d ->
                if (d.path != null && d.path != path) return@forEachIndexed
                if (d.line < 1) return@forEachIndexed
                val line = (d.line - 1).coerceIn(0, max(content.lineCount - 1, 0))
                val lineText = content.getLine(line)
                val lineLength = lineText.length
                val startCol = (d.col - 1).coerceIn(0, lineLength)
                val endCol = when {
                    d.endCol <= 0 -> lineLength
                    else -> d.endCol.coerceIn(startCol, lineLength)
                }
                var start = lineColToOffset(content, line, startCol)
                var end = lineColToOffset(content, line, endCol)
                if (end <= start) end = (start + 1).coerceAtMost(textLength)
                if (start >= textLength) start = (textLength - 1).coerceAtLeast(0)
                if (end <= start) start = (end - 1).coerceAtLeast(0)
                if (end <= start) return@forEachIndexed
                val severity = when (d.severity) {
                    LintSeverity.ERROR -> DiagnosticRegion.SEVERITY_ERROR
                    LintSeverity.WARNING -> DiagnosticRegion.SEVERITY_WARNING
                    LintSeverity.INFO -> DiagnosticRegion.SEVERITY_TYPO
                }
                val detail = DiagnosticDetail(
                    briefMessage = d.message,
                    detailedMessage = d.message,
                    quickfixes = emptyList(),
                    extraData = null,
                )
                container.addDiagnostic(
                    DiagnosticRegion(start, end, severity, index.toLong() + 1L, detail),
                )
            }
        }
        editor.setDiagnostics(container)
    }

    private fun lineColToOffset(content: io.github.rosemoe.sora.text.Content, line: Int, col: Int): Int {
        var offset = 0
        for (l in 0 until line.coerceAtMost(max(content.lineCount, 0))) {
            offset += content.getLine(l).length + 1
        }
        return (offset + col).coerceIn(0, content.length)
    }
    fun focus() {
        if (!editor.hasFocus()) editor.requestFocus()
    }
    fun selectionStartLine(): Int = editor.cursor.leftLine
    fun selectionStartCol(): Int = editor.cursor.leftColumn
    fun selectionEndLine(): Int = editor.cursor.rightLine
    fun selectionEndCol(): Int = editor.cursor.rightColumn
    fun hasSelection(): Boolean = editor.cursor.isSelected

    fun lineTexts(): List<String> {
        val content = editor.text
        return List(content.lineCount) { i -> content.getLine(i).toString() }
    }

    fun currentText(): String = editor.text.toString()

    /** Reads the current line text and next line text for inline suggestions. */
    fun selectionContext(): Triple<Int, Int, Boolean> {
        val c = editor.cursor
        return Triple(c.leftLine, c.leftColumn, c.isSelected)
    }

    fun clampCursorPosition(line: Int, col: Int): Pair<Int, Int> {
        val content = editor.text
        val l = line.coerceIn(0, max(content.lineCount - 1, 0))
        val c = min(col, content.getLine(l).length)
        return l to c
    }
}
