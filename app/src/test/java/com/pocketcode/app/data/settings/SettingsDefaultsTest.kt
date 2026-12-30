package com.pocketcode.app.data.settings

import com.pocketcode.app.data.projects.CursorPos
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.ProjectSession
import com.pocketcode.app.data.projects.RecentProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDefaultsTest {

    @Test
    fun defaultsMatchWebApp() {
        val s = AppSettings()
        assertEquals(ThemeMode.DARCULA, s.theme)
        assertFalse(s.classicUi)
        assertEquals(14, s.fontSize)
        assertEquals(2, s.tabSize)
        assertFalse(s.wordWrap)
        assertTrue(s.lineNumbers)
        assertFalse(s.formatOnSave)
        assertFalse(s.largeText)
        assertFalse(s.openInBrowser)
        assertFalse(s.showHidden)
        assertTrue(s.keyBarByLanguage.isEmpty())
        assertTrue(s.recents.isEmpty())
        assertTrue(s.pinned.isEmpty())
        assertEquals(8080, s.previewPort)
        assertFalse(s.previewSpaFallback)
        assertFalse(s.previewWifiShare)
        assertEquals("responsive", s.previewDevicePreset)
        assertTrue(s.runMappingOverrides.isEmpty())
        assertFalse(s.onlineEnabled)
        assertEquals("judge0", s.onlineProvider)
        assertEquals("https://ce.judge0.com", s.onlineEndpoint)
        assertEquals(0, s.onlineConsentVersion)
        assertTrue(s.runtimesInstalled.isEmpty())
        assertTrue(s.sqlHistory.isEmpty())
        assertTrue(s.projectSessions.isEmpty())
    }

    @Test
    fun defaultConstantsAndOptionLists() {
        assertEquals(ThemeMode.DARCULA, SettingsDefaults.THEME)
        assertEquals(8, SettingsDefaults.MAX_RECENT)
        assertEquals(12, SettingsDefaults.MAX_PINNED)
        assertFalse(SettingsDefaults.FORMAT_ON_SAVE)
        assertEquals(100, SettingsDefaults.MAX_SQL_HISTORY)
        assertEquals(listOf(2, 4, 8), SettingsDefaults.TAB_SIZES)
        assertEquals(listOf(10, 12, 14, 16, 18, 20, 24), SettingsDefaults.FONT_SIZES)
        assertEquals(listOf("responsive", "phone", "tablet", "desktop"), SettingsDefaults.PREVIEW_DEVICE_PRESETS)
    }

    @Test
    fun editorBackgroundFollowsTheme() {
        assertEquals(0xFF0E1015, AppSettings(theme = ThemeMode.DARCULA).editorBackground)
        assertEquals(0xFF121318, AppSettings(theme = ThemeMode.DARCULA, classicUi = true).editorBackground)
        assertEquals(0xFFFFFFFF, AppSettings(theme = ThemeMode.LIGHT).editorBackground)
        assertEquals(0xFFFFFFFF, AppSettings(theme = ThemeMode.LIGHT, classicUi = true).editorBackground)
        assertEquals(
            0xFF1A1B26,
            AppSettings(customTheme = CustomThemeConfig(editorBgHex = "#1A1B26")).editorBackground,
        )
        assertNotEquals(AppSettings().editorBackground, AppSettings(theme = ThemeMode.LIGHT).editorBackground)
    }

    @Test
    fun recentsAreDedupedNewestFirstAndCappedAtEight() {
        var list = emptyList<RecentProject>()
        for (i in 1..10) {
            list = ProjectLists.addRecent(list, RecentProject("uri:$i", "P$i", i.toLong()))
        }
        assertEquals(8, list.size)
        assertEquals(listOf("uri:10", "uri:9", "uri:8", "uri:7", "uri:6", "uri:5", "uri:4", "uri:3"), list.map { it.uri })

        // Re-opening an existing URI moves it to the front without duplicating.
        list = ProjectLists.addRecent(list, RecentProject("uri:5", "P5 renamed", 99L))
        assertEquals(8, list.size)
        assertEquals("uri:5", list.first().uri)
        assertEquals("P5 renamed", list.first().name)
        assertEquals(1, list.count { it.uri == "uri:5" })

        list = ProjectLists.removeRecent(list, "uri:5")
        assertEquals(7, list.size)
        assertTrue(list.none { it.uri == "uri:5" })
    }

    @Test
    fun pinnedAreDedupedCappedAtTwelveAndToggleable() {
        var list = emptyList<PinnedItem>()
        for (i in 1..14) {
            list = ProjectLists.addPinned(list, PinnedItem("id:$i", "Item $i", "js", i.toLong()))
        }
        assertEquals(12, list.size)
        assertEquals("id:14", list.first().id)
        assertEquals("id:3", list.last().id)

        val item = PinnedItem("id:14", "Item 14", "js")
        val (removed, wasPinned) = ProjectLists.togglePinned(list, item)
        assertFalse(wasPinned)
        assertEquals(11, removed.size)
        assertTrue(removed.none { it.id == "id:14" })

        val (added, pinnedNow) = ProjectLists.togglePinned(removed, item)
        assertTrue(pinnedNow)
        assertEquals(item, added.first())
        assertEquals(12, added.size)

        assertEquals(11, ProjectLists.removePinned(added, "id:14").size)
    }

    @Test
    fun sessionHelpersReplaceAndKeepCursor() {
        val empty = ProjectSession()
        val updated = ProjectLists.updateSession(emptyMap(), "p1", empty)
        assertEquals(setOf("p1"), updated.keys)
        val withCursor = ProjectLists.putCursor(updated.getValue("p1"), "src/a.kt", CursorPos(3, 7, 10))
        assertEquals(CursorPos(3, 7, 10), withCursor.cursorByPath["src/a.kt"])
        val sessions = ProjectLists.updateSession(updated, "p1", withCursor)
        assertEquals(CursorPos(3, 7, 10), sessions.getValue("p1").cursorByPath["src/a.kt"])
    }
}
