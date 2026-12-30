package com.pocketcode.app.ui.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerEdgeSwipeTest {

    private val edge = 100f
    private val trigger = 160f
    private val slop = 24f

    @Test
    fun midScreenSwipeNeverOpensDrawer() {
        assertEquals(
            DrawerEdgeSwipe.Decision.IGNORE,
            DrawerEdgeSwipe.evaluate(startX = 250f, dx = 300f, dy = 0f, edge, trigger, slop),
        )
    }

    @Test
    fun diagonalVerticalScrollFromEdgeIsIgnored() {
        assertEquals(
            DrawerEdgeSwipe.Decision.IGNORE,
            DrawerEdgeSwipe.evaluate(startX = 40f, dx = 60f, dy = -120f, edge, trigger, slop),
        )
        assertEquals(
            DrawerEdgeSwipe.Decision.IGNORE,
            DrawerEdgeSwipe.evaluate(startX = 40f, dx = 30f, dy = 40f, edge, trigger, slop),
        )
    }

    @Test
    fun leftwardSwipeFromEdgeIsIgnored() {
        assertEquals(
            DrawerEdgeSwipe.Decision.IGNORE,
            DrawerEdgeSwipe.evaluate(startX = 40f, dx = -30f, dy = 0f, edge, trigger, slop),
        )
    }

    @Test
    fun smallRightwardMoveStillTracks() {
        assertEquals(
            DrawerEdgeSwipe.Decision.TRACKING,
            DrawerEdgeSwipe.evaluate(startX = 30f, dx = 80f, dy = 10f, edge, trigger, slop),
        )
    }

    @Test
    fun deliberateHorizontalEdgeSwipeOpensDrawer() {
        assertEquals(
            DrawerEdgeSwipe.Decision.OPEN,
            DrawerEdgeSwipe.evaluate(startX = 30f, dx = 180f, dy = 20f, edge, trigger, slop),
        )
    }
}
