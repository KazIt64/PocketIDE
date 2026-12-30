package com.pocketcode.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pocketcode.app.data.projects.CursorPos
import com.pocketcode.app.data.projects.PinnedItem
import com.pocketcode.app.data.projects.ProjectSession
import com.pocketcode.app.data.projects.RecentProject
import com.pocketcode.app.data.workspace.run.EngineId
import com.pocketcode.app.data.workspace.run.LanguageMapping
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pocketDataStore: DataStore<Preferences> by preferencesDataStore(name = "pocket_settings")

/**
 * DataStore-backed settings (single `pocket_settings` store per
 * docs/NATIVE_MIGRATION.md §3.5). Lists/maps are stored as JSON strings.
 */
class SettingsRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val theme = stringPreferencesKey("theme")
        val classicUi = booleanPreferencesKey("ui.classic")
        val customTheme = stringPreferencesKey("theme.custom")
        val fontSize = intPreferencesKey("editor.fontSize")
        val tabSize = intPreferencesKey("editor.tabSize")
        val wordWrap = booleanPreferencesKey("editor.wordWrap")
        val lineNumbers = booleanPreferencesKey("editor.lineNumbers")
        val formatOnSave = booleanPreferencesKey("editor.formatOnSave")
        val largeText = booleanPreferencesKey("ui.largeText")
        val openInBrowser = booleanPreferencesKey("editor.openInBrowser")
        val showHidden = booleanPreferencesKey("files.showHidden")
        val keybar = stringPreferencesKey("keybar.byLanguage")
        val recents = stringPreferencesKey("projects.recent")
        val pinned = stringPreferencesKey("projects.pinned")
        val previewPort = intPreferencesKey("preview.port")
        val previewSpaFallback = booleanPreferencesKey("preview.spaFallback")
        val previewWifiShare = booleanPreferencesKey("preview.wifiShare")
        val previewDevicePreset = stringPreferencesKey("preview.devicePreset")
        val runMappingOverrides = stringPreferencesKey("run.mappingOverrides")
        val onlineEnabled = booleanPreferencesKey("online.enabled")
        val onlineProvider = stringPreferencesKey("online.provider")
        val onlineEndpoint = stringPreferencesKey("online.endpoint")
        val onlineApiKey = stringPreferencesKey("online.apiKey")
        val onlineConsentVersion = intPreferencesKey("online.consentVersion")
        val runtimesInstalled = stringPreferencesKey("runtimes.installed")
        val sqlHistory = stringPreferencesKey("sql.history")
        val projectSessions = stringPreferencesKey("projectSessions")
    }

    val settings: Flow<AppSettings> = context.pocketDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> prefs.toAppSettings() }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.pocketDataStore.edit { prefs ->
            val next = transform(prefs.toAppSettings())
            prefs.write(next)
        }
    }

    suspend fun setTheme(mode: ThemeMode) = update { it.copy(theme = mode) }
    suspend fun setClassicUi(enabled: Boolean) = update { it.copy(classicUi = enabled) }
    suspend fun setCustomTheme(config: CustomThemeConfig) = update { it.copy(customTheme = config) }
    suspend fun setThemeAndCustom(mode: ThemeMode, config: CustomThemeConfig) =
        update { it.copy(theme = mode, customTheme = config) }
    suspend fun setFontSize(size: Int) = update { it.copy(fontSize = size.coerceIn(8, 32)) }
    suspend fun setTabSize(size: Int) = update { it.copy(tabSize = if (size in SettingsDefaults.TAB_SIZES) size else 2) }
    suspend fun setWordWrap(enabled: Boolean) = update { it.copy(wordWrap = enabled) }
    suspend fun setLineNumbers(enabled: Boolean) = update { it.copy(lineNumbers = enabled) }
    suspend fun setFormatOnSave(enabled: Boolean) = update { it.copy(formatOnSave = enabled) }
    suspend fun setLargeText(enabled: Boolean) = update { it.copy(largeText = enabled) }
    suspend fun setOpenInBrowser(enabled: Boolean) = update { it.copy(openInBrowser = enabled) }
    suspend fun setShowHidden(enabled: Boolean) = update { it.copy(showHidden = enabled) }
    suspend fun setPreviewPort(port: Int) = update { it.copy(previewPort = port.coerceIn(1024, 65535)) }
    suspend fun setPreviewSpaFallback(enabled: Boolean) = update { it.copy(previewSpaFallback = enabled) }
    suspend fun setPreviewDevicePreset(preset: String) = update { it.copy(previewDevicePreset = preset) }
    suspend fun setOnlineEnabled(enabled: Boolean) = update { it.copy(onlineEnabled = enabled) }
    suspend fun setOnlineConsent(version: Int) = update { it.copy(onlineConsentVersion = version.coerceAtLeast(0)) }
    suspend fun setOnlineProvider(provider: String) =
        update { it.copy(onlineProvider = provider.trim().ifBlank { SettingsDefaults.ONLINE_PROVIDER }) }
    suspend fun setOnlineApiKey(key: String) = update { it.copy(onlineApiKey = key.trim()) }

    suspend fun setRunMappingOverride(projectId: String?, ext: String, engineKey: String?) =
        update { settings ->
            val engine = EngineId.fromKey(engineKey)
            val next = if (engineKey == null) {
                val normalized = LanguageMapping.normalizeExt(ext)
                val key = if (projectId != null) LanguageMapping.overrideKey(projectId, normalized) else normalized
                settings.runMappingOverrides - key
            } else {
                LanguageMapping.withOverride(settings.runMappingOverrides, projectId, ext, engine)
            }
            settings.copy(runMappingOverrides = next)
        }

    suspend fun addSqlHistory(sql: String) =
        update { settings ->
            val trimmed = sql.trim()
            if (trimmed.isEmpty()) {
                settings
            } else {
                val next = (listOf(trimmed) + settings.sqlHistory.filter { it != trimmed })
                    .take(SettingsDefaults.MAX_SQL_HISTORY)
                settings.copy(sqlHistory = next)
            }
        }

    suspend fun clearSqlHistory() = update { it.copy(sqlHistory = emptyList()) }

    suspend fun setKeyBar(kind: String, labels: List<String>) =
        update { it.copy(keyBarByLanguage = it.keyBarByLanguage + (kind to labels)) }

    suspend fun resetKeyBar(kind: String) =
        update { it.copy(keyBarByLanguage = it.keyBarByLanguage - kind) }

    suspend fun addRecent(uri: String, name: String, now: Long = System.currentTimeMillis()) =
        update { settings ->
            settings.copy(
                recents = ProjectLists.addRecent(
                    settings.recents,
                    RecentProject(uri = uri, name = name, lastOpened = now),
                ),
            )
        }

    suspend fun removeRecent(uri: String) =
        update { it.copy(recents = ProjectLists.removeRecent(it.recents, uri)) }

    suspend fun togglePinned(item: PinnedItem): Boolean {
        var pinnedNow = false
        update { settings ->
            val (list, on) = ProjectLists.togglePinned(settings.pinned, item)
            pinnedNow = on
            settings.copy(pinned = list)
        }
        return pinnedNow
    }

    suspend fun removePinned(id: String) =
        update { it.copy(pinned = ProjectLists.removePinned(it.pinned, id)) }

    suspend fun saveSession(projectId: String, session: ProjectSession) =
        update { it.copy(projectSessions = ProjectLists.updateSession(it.projectSessions, projectId, session)) }

    suspend fun saveCursor(projectId: String, path: String, pos: CursorPos) =
        update { settings ->
            val current = settings.projectSessions[projectId] ?: ProjectSession()
            settings.copy(
                projectSessions = ProjectLists.updateSession(
                    settings.projectSessions,
                    projectId,
                    ProjectLists.putCursor(current, path, pos),
                ),
            )
        }

    private fun Preferences.toAppSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            theme = this[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: defaults.theme,
            classicUi = this[Keys.classicUi] ?: defaults.classicUi,
            customTheme = this[Keys.customTheme]?.let { raw ->
                runCatching { json.decodeFromString<CustomThemeConfig>(raw) }.getOrNull()
            } ?: defaults.customTheme,
            fontSize = this[Keys.fontSize] ?: defaults.fontSize,
            tabSize = this[Keys.tabSize] ?: defaults.tabSize,
            wordWrap = this[Keys.wordWrap] ?: defaults.wordWrap,
            lineNumbers = this[Keys.lineNumbers] ?: defaults.lineNumbers,
            formatOnSave = this[Keys.formatOnSave] ?: defaults.formatOnSave,
            largeText = this[Keys.largeText] ?: defaults.largeText,
            openInBrowser = this[Keys.openInBrowser] ?: defaults.openInBrowser,
            showHidden = this[Keys.showHidden] ?: defaults.showHidden,
            keyBarByLanguage = decodeMap(this[Keys.keybar]) ?: defaults.keyBarByLanguage,
            recents = decodeList(this[Keys.recents]) ?: defaults.recents,
            pinned = decodeList(this[Keys.pinned]) ?: defaults.pinned,
            previewPort = this[Keys.previewPort] ?: defaults.previewPort,
            previewSpaFallback = this[Keys.previewSpaFallback] ?: defaults.previewSpaFallback,
            previewWifiShare = this[Keys.previewWifiShare] ?: defaults.previewWifiShare,
            previewDevicePreset = this[Keys.previewDevicePreset] ?: defaults.previewDevicePreset,
            runMappingOverrides = decodeMap(this[Keys.runMappingOverrides]) ?: defaults.runMappingOverrides,
            onlineEnabled = this[Keys.onlineEnabled] ?: defaults.onlineEnabled,
            onlineProvider = this[Keys.onlineProvider] ?: defaults.onlineProvider,
            onlineEndpoint = this[Keys.onlineEndpoint] ?: defaults.onlineEndpoint,
            onlineApiKey = this[Keys.onlineApiKey] ?: defaults.onlineApiKey,
            onlineConsentVersion = this[Keys.onlineConsentVersion] ?: defaults.onlineConsentVersion,
            runtimesInstalled = decodeMap(this[Keys.runtimesInstalled]) ?: defaults.runtimesInstalled,
            sqlHistory = decodeList(this[Keys.sqlHistory]) ?: defaults.sqlHistory,
            projectSessions = decodeMap(this[Keys.projectSessions]) ?: defaults.projectSessions,
        )
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.write(s: AppSettings) {
        this[Keys.theme] = s.theme.name
        this[Keys.classicUi] = s.classicUi
        this[Keys.customTheme] = json.encodeToString(s.customTheme)
        this[Keys.fontSize] = s.fontSize
        this[Keys.tabSize] = s.tabSize
        this[Keys.wordWrap] = s.wordWrap
        this[Keys.lineNumbers] = s.lineNumbers
        this[Keys.formatOnSave] = s.formatOnSave
        this[Keys.largeText] = s.largeText
        this[Keys.openInBrowser] = s.openInBrowser
        this[Keys.showHidden] = s.showHidden
        this[Keys.keybar] = json.encodeToString(s.keyBarByLanguage)
        this[Keys.recents] = json.encodeToString(s.recents)
        this[Keys.pinned] = json.encodeToString(s.pinned)
        this[Keys.previewPort] = s.previewPort
        this[Keys.previewSpaFallback] = s.previewSpaFallback
        this[Keys.previewWifiShare] = s.previewWifiShare
        this[Keys.previewDevicePreset] = s.previewDevicePreset
        this[Keys.runMappingOverrides] = json.encodeToString(s.runMappingOverrides)
        this[Keys.onlineEnabled] = s.onlineEnabled
        this[Keys.onlineProvider] = s.onlineProvider
        this[Keys.onlineEndpoint] = s.onlineEndpoint
        this[Keys.onlineApiKey] = s.onlineApiKey
        this[Keys.onlineConsentVersion] = s.onlineConsentVersion
        this[Keys.runtimesInstalled] = json.encodeToString(s.runtimesInstalled)
        this[Keys.sqlHistory] = json.encodeToString(s.sqlHistory)
        this[Keys.projectSessions] = json.encodeToString(s.projectSessions)
    }

    private inline fun <reified T> decodeList(raw: String?): List<T>? =
        if (raw == null) null else runCatching { json.decodeFromString<List<T>>(raw) }.getOrNull()

    private inline fun <reified T> decodeMap(raw: String?): Map<String, T>? =
        if (raw == null) null else runCatching { json.decodeFromString<Map<String, T>>(raw) }.getOrNull()
}
