package com.pocketcode.app.preview

/** Result of parsing an HTTP `Range` request header against a known [totalLength]. */
sealed interface RangeResult {
    data object None : RangeResult
    data class Single(val start: Long, val endInclusive: Long) : RangeResult {
        val length: Long get() = endInclusive - start + 1L
        fun contentRangeHeader(totalLength: Long): String = "bytes $start-$endInclusive/$totalLength"
    }
    /** Multi-range requests fall back to serving the full 200 OK body. */
    data object MultiRange : RangeResult
    data object Unsatisfiable : RangeResult
}

/** Pure RFC 9110 byte-range parser for the Live Preview server. */
object RangeParser {
    fun parse(header: String?, totalLength: Long): RangeResult {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return RangeResult.None
        if (!raw.startsWith("bytes=", ignoreCase = true)) return RangeResult.None
        val spec = raw.substring(6).trim()
        if (spec.isEmpty()) return RangeResult.Unsatisfiable
        if (',' in spec) return RangeResult.MultiRange
        if (totalLength <= 0L) return RangeResult.Unsatisfiable

        val dash = spec.indexOf('-')
        if (dash < 0) return RangeResult.Unsatisfiable
        val startPart = spec.substring(0, dash).trim()
        val endPart = spec.substring(dash + 1).trim()

        if (startPart.isEmpty()) {
            // Suffix range: bytes=-N
            val suffix = endPart.toLongOrNull() ?: return RangeResult.Unsatisfiable
            if (suffix <= 0L) return RangeResult.Unsatisfiable
            val start = (totalLength - suffix).coerceAtLeast(0L)
            return RangeResult.Single(start, totalLength - 1L)
        }

        val start = startPart.toLongOrNull() ?: return RangeResult.Unsatisfiable
        if (start < 0L || start >= totalLength) return RangeResult.Unsatisfiable

        val end = if (endPart.isEmpty()) {
            totalLength - 1L
        } else {
            val parsed = endPart.toLongOrNull() ?: return RangeResult.Unsatisfiable
            if (parsed < start) return RangeResult.Unsatisfiable
            parsed.coerceAtMost(totalLength - 1L)
        }
        return RangeResult.Single(start, end)
    }
}
