package com.pocketcode.app.data.workspace.run

/**
 * Pure helpers for inline stdin inside the Run / Output console:
 * splits pasted/typed text containing newlines into committed lines,
 * formats local echo with subtle cyan ANSI styling, and decides when
 * an input cursor fits beside a prompt on the same line.
 */
object InlineStdinLogic {

    data class SplitResult(
        val committedLines: List<String>,
        val remainingDraft: String,
    )

    /**
     * Splits [input] on `\n` (normalizing `\r\n` and `\r`). Every segment
     * terminated by a newline becomes a committed line (without trailing `\n`);
     * any trailing text stays as [SplitResult.remainingDraft].
     */
    fun splitInput(input: String): SplitResult {
        if ('\n' !in input && '\r' !in input) {
            return SplitResult(emptyList(), input)
        }
        val normalized = input.replace("\r\n", "\n").replace('\r', '\n')
        val parts = normalized.split('\n')
        val committed = parts.dropLast(1)
        val remaining = parts.last()
        return SplitResult(committed, remaining)
    }

    /** Formats a submitted stdin chunk for local echo in the pipe-backed console. */
    fun formatEcho(submitted: String): String {
        if (submitted.isEmpty()) return ""
        val sanitized = submitted.replace("\u001B", "")
        val hasTrailingNewline = sanitized.endsWith('\n')
        val body = if (hasTrailingNewline) sanitized.dropLast(1) else sanitized
        return buildString {
            if (body.isNotEmpty()) {
                append("\u001B[36m")
                append(body)
                append("\u001B[0m")
            }
            if (hasTrailingNewline) append('\n')
        }
    }

    /** Plain character length of an [AnsiLine] (excluding escape codes). */
    fun plainLength(line: AnsiLine): Int = line.spans.sumOf { it.text.length }

    /** True when the last line is an inline prompt that leaves room for typing on the same line. */
    fun canTypeInlineBesidePrompt(
        lines: List<AnsiLine>,
        endsWithNewline: Boolean,
        isWide: Boolean,
    ): Boolean {
        if (endsWithNewline || lines.isEmpty()) return false
        val maxPromptChars = if (isWide) 72 else 38
        return plainLength(lines.last()) <= maxPromptChars
    }
}
