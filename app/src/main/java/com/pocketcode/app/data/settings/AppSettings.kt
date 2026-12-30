package com.pocketcode.app.data.settings

import com.pocketcode.app.data.projects.CursorPos
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.ProjectSession
import com.pocketcode.app.data.projects.RecentProject

enum class ThemeMode { DARCULA, LIGHT }

object SettingsDefaults {
    val THEME = ThemeMode.DARCULA
    const val CLASSIC_UI = false
    const val FONT_SIZE = 14
    const val TAB_SIZE = 2
    const val WORD_WRAP = false
    const val LINE_NUMBERS = true
    const val FORMAT_ON_SAVE = false
    const val LARGE_TEXT = false
    const val OPEN_IN_BROWSER = false
    const val SHOW_HIDDEN = false
    const val PREVIEW_PORT = 8080
    const val PREVIEW_SPA_FALLBACK = false
    const val PREVIEW_WIFI_SHARE = false
    const val PREVIEW_DEVICE_PRESET = "responsive"
    const val ONLINE_ENABLED = false
    const val ONLINE_PROVIDER = "judge0"
    const val ONLINE_ENDPOINT = "https://ce.judge0.com"
    const val MAX_RECENT = 8
    const val MAX_PINNED = 12
    const val MAX_SQL_HISTORY = 100
    val TAB_SIZES = listOf(2, 4, 8)
    val FONT_SIZES = listOf(10, 12, 14, 16, 18, 20, 24)
    val PREVIEW_DEVICE_PRESETS = listOf("responsive", "phone", "tablet", "desktop")
}

/** All DataStore-backed settings with the same defaults as the web app. */
data class AppSettings(
    val theme: ThemeMode = SettingsDefaults.THEME,
    val classicUi: Boolean = SettingsDefaults.CLASSIC_UI,
    val customTheme: CustomThemeConfig = CustomThemeConfig(),
    val fontSize: Int = SettingsDefaults.FONT_SIZE,
    val tabSize: Int = SettingsDefaults.TAB_SIZE,
    val wordWrap: Boolean = SettingsDefaults.WORD_WRAP,
    val lineNumbers: Boolean = SettingsDefaults.LINE_NUMBERS,
    val formatOnSave: Boolean = SettingsDefaults.FORMAT_ON_SAVE,
    val largeText: Boolean = SettingsDefaults.LARGE_TEXT,
    val openInBrowser: Boolean = SettingsDefaults.OPEN_IN_BROWSER,
    val showHidden: Boolean = SettingsDefaults.SHOW_HIDDEN,
    val keyBarByLanguage: Map<String, List<String>> = emptyMap(),
    val recents: List<RecentProject> = emptyList(),
    val pinned: List<PinnedItem> = emptyList(),
    val previewPort: Int = SettingsDefaults.PREVIEW_PORT,
    val previewSpaFallback: Boolean = SettingsDefaults.PREVIEW_SPA_FALLBACK,
    val previewWifiShare: Boolean = SettingsDefaults.PREVIEW_WIFI_SHARE,
    val previewDevicePreset: String = SettingsDefaults.PREVIEW_DEVICE_PRESET,
    val runMappingOverrides: Map<String, String> = emptyMap(),
    val onlineEnabled: Boolean = SettingsDefaults.ONLINE_ENABLED,
    val onlineProvider: String = SettingsDefaults.ONLINE_PROVIDER,
    val onlineEndpoint: String = SettingsDefaults.ONLINE_ENDPOINT,
    val onlineApiKey: String = "",
    val onlineConsentVersion: Int = 0,
    val runtimesInstalled: Map<String, String> = emptyMap(),
    val sqlHistory: List<String> = emptyList(),
    val projectSessions: Map<String, ProjectSession> = emptyMap(),
) {
    val editorBackground: Long
        get() = CustomThemeLogic.parseHexArgb(customTheme.editorBgHex)?.toLong()?.and(0xFFFFFFFFL)
            ?: when {
                theme == ThemeMode.LIGHT -> 0xFFFFFFFF
                classicUi -> 0xFF121318
                else -> 0xFF0E1015
            }
}

/** Pure list operations for recents (max 8) and pinned items (max 12). */
object ProjectLists {
    fun addRecent(list: List<RecentProject>, item: RecentProject, max: Int = SettingsDefaults.MAX_RECENT): List<RecentProject> {
        val filtered = list.filter { it.uri != item.uri }
        return (listOf(item) + filtered).take(max)
    }

    fun removeRecent(list: List<RecentProject>, uri: String): List<RecentProject> =
        list.filter { it.uri != uri }

    fun addPinned(list: List<PinnedItem>, item: PinnedItem, max: Int = SettingsDefaults.MAX_PINNED): List<PinnedItem> {
        val filtered = list.filter { it.id != item.id }
        return (listOf(item) + filtered).take(max)
    }

    fun removePinned(list: List<PinnedItem>, id: String): List<PinnedItem> =
        list.filter { it.id != id }

    fun togglePinned(list: List<PinnedItem>, item: PinnedItem, max: Int = SettingsDefaults.MAX_PINNED): Pair<List<PinnedItem>, Boolean> {
        return if (list.any { it.id == item.id }) {
            removePinned(list, item.id) to false
        } else {
            addPinned(list, item, max) to true
        }
    }

    fun updateSession(
        sessions: Map<String, ProjectSession>,
        projectId: String,
        session: ProjectSession,
    ): Map<String, ProjectSession> = sessions + (projectId to session)

    fun putCursor(session: ProjectSession, path: String, pos: CursorPos): ProjectSession =
        session.copy(cursorByPath = session.cursorByPath + (path to pos))
}
