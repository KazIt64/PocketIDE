package com.pocketcode.app.ui.shell

import kotlin.math.abs

/**
 * Distinguishes an intentional left-edge swipe to open the Project files drawer
 * from vertical, diagonal, or mid-screen scrolling inside the code editor.
 */
object DrawerEdgeSwipe {
    const val EDGE_WIDTH_DP = 36f
    const val TRIGGER_DISTANCE_DP = 56f
    const val MIN_HORIZONTAL_RATIO = 2.0f

    enum class Decision { IGNORE, TRACKING, OPEN }

    fun evaluate(
        startX: Float,
        dx: Float,
        dy: Float,
        edgeWidthPx: Float,
        triggerDistancePx: Float,
        touchSlopPx: Float,
    ): Decision {
        if (startX > edgeWidthPx) return Decision.IGNORE
        if (dx < -touchSlopPx) return Decision.IGNORE
        val absDy = abs(dy)
        if (absDy > touchSlopPx && absDy * MIN_HORIZONTAL_RATIO > dx.coerceAtLeast(0f)) {
            return Decision.IGNORE
        }
        if (dx >= triggerDistancePx && dx >= absDy * MIN_HORIZONTAL_RATIO) {
            return Decision.OPEN
        }
        return Decision.TRACKING
    }
}
