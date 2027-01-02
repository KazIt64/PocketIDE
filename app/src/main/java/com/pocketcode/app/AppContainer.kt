package com.pocketcode.app

import android.content.Context
import com.pocketcode.app.ads.RewardedAdManager
import com.pocketcode.app.data.projects.ProjectRepository
import com.pocketcode.app.data.runtimes.LinuxEnvManager
import com.pocketcode.app.data.settings.SettingsRepository
import com.pocketcode.app.data.update.AppUpdater
import com.pocketcode.app.data.workspace.WorkspaceSyncer
import com.pocketcode.app.data.workspace.run.RunCoordinator
import com.pocketcode.app.data.workspace.terminal.TerminalEngine
import com.pocketcode.app.preview.PreviewController

/** Manual dependency container (see docs/NATIVE_MIGRATION.md §3.5). */
class AppContainer(val appContext: Context) {
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val projectRepository: ProjectRepository by lazy { ProjectRepository(appContext) }
    val workspaceSyncer: WorkspaceSyncer by lazy { WorkspaceSyncer(projectRepository) }
    val runCoordinator: RunCoordinator by lazy { RunCoordinator(appContext) }
    val terminalEngine: TerminalEngine by lazy { TerminalEngine(appContext) }
    val linuxEnvManager: LinuxEnvManager by lazy { LinuxEnvManager(appContext) }
    val appUpdater: AppUpdater by lazy { AppUpdater(appContext) }
    val previewController: PreviewController by lazy { PreviewController(appContext) }
    val adManager: RewardedAdManager by lazy { RewardedAdManager(appContext) }
}
