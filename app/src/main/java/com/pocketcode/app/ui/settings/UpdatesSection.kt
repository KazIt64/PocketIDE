package com.pocketcode.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketcode.app.BuildConfig
import com.pocketcode.app.ads.findActivity
import com.pocketcode.app.data.update.UpdatePhase
import com.pocketcode.app.data.update.UpdateRelease
import com.pocketcode.app.data.update.UpdateText
import com.pocketcode.app.data.update.UpdateUiState
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketSectionLabel
import com.pocketcode.app.ui.theme.formatRelativeTime

/** Settings section that checks GitHub releases and drives download/install. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdatesSection(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val u = state.update
    val release = u.release
    val versionName = u.currentVersion.ifBlank { BuildConfig.VERSION_NAME }
    val versionCode = if (u.currentVersionCode > 0L) u.currentVersionCode else BuildConfig.VERSION_CODE.toLong()

    PocketSectionLabel("Updates")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "PocketIDE $versionName ($versionCode)",
                color = colors.fg,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "Checks GitHub releases once a day when you open the app. Downloads are verified and installed through Android.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bg)
                .border(1.dp, colors.ln, RoundedCornerShape(10.dp))
                .padding(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    u.phase == UpdatePhase.IDLE -> {
                        Text(
                            text = "Check GitHub for the latest PocketIDE release.",
                            color = colors.dm,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        UpdateActionRow {
                            PocketButton(
                                text = "Check for updates",
                                onClick = { vm.checkForUpdates() },
                                leadingIcon = PocketIcons.Refresh,
                                height = 44.dp,
                            )
                        }
                    }
                    u.phase == UpdatePhase.CHECKING -> {
                        ProgressLine("Checking GitHub for updates…")
                    }
                    u.phase == UpdatePhase.UP_TO_DATE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = PocketIcons.Check,
                                contentDescription = null,
                                tint = colors.ok,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "You're up to date.",
                                color = colors.fg,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        UpdateActionRow {
                            PocketButton(
                                text = "Check for updates",
                                onClick = { vm.checkForUpdates() },
                                leadingIcon = PocketIcons.Refresh,
                                height = 44.dp,
                            )
                        }
                    }
                    release == null -> {
                        // FAILED (or an inconsistent state) without a known release.
                        Text(
                            text = u.message ?: "Couldn't check for updates. Try again.",
                            color = colors.fg,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        UpdateActionRow {
                            PocketButton(
                                text = "Check for updates",
                                onClick = { vm.checkForUpdates() },
                                leadingIcon = PocketIcons.Refresh,
                                primary = true,
                                height = 44.dp,
                            )
                        }
                    }
                    else -> UpdateReleaseContent(vm, u, release)
                }

                if (u.phase != UpdatePhase.CHECKING &&
                    u.phase != UpdatePhase.DOWNLOADING &&
                    u.phase != UpdatePhase.VERIFYING &&
                    u.phase != UpdatePhase.INSTALLING &&
                    u.lastCheckedAt > 0L
                ) {
                    Text(
                        text = "Last checked ${formatRelativeTime(u.lastCheckedAt)}",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (release != null && !u.checkError.isNullOrBlank()) {
                    Text(
                        text = "Last check failed: ${u.checkError}",
                        color = colors.danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // CodeCoins wallet card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bg)
                .border(1.dp, colors.ln, RoundedCornerShape(10.dp))
                .padding(12.dp),
        ) {
            val ads = state.ads
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "CodeCoins",
                        color = colors.fg,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "${ads.codeCoinsLabel} CC",
                        color = colors.run,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "Every install starts with 10.0 CodeCoins. Open folder: 0.5 · Create template: 1.5. Watch 1 short ad to earn +2.0 CodeCoins.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                PocketButton(
                    text = "Earn +2.0 CodeCoins (Watch ad)",
                    onClick = { vm.openCodeCoinsPrompt() },
                    leadingIcon = PocketIcons.Play,
                    height = 40.dp,
                )
            }
        }

        // 24-hour Rewarded Pass status card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bg)
                .border(1.dp, colors.ln, RoundedCornerShape(10.dp))
                .padding(12.dp),
        ) {
            val ads = state.ads
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "24-hour Feature Pass",
                        color = colors.fg,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (ads.passActive) {
                        Text(
                            text = ads.passRemainingLabel.ifEmpty { "Active" },
                            color = colors.ok,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Text(
                    text = if (ads.passActive) {
                        "Swing .java export and Wi-Fi QR Live Preview sharing are unlocked."
                    } else {
                        "Watch 1 short ad to unlock Swing .java export and Wi-Fi QR sharing for 24 hours. Core coding is always ad-free."
                    },
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!ads.passActive) {
                    PocketButton(
                        text = "Unlock 24h Pass (Watch ad)",
                        onClick = { vm.openSupportPassPrompt() },
                        leadingIcon = PocketIcons.Play,
                        height = 40.dp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateReleaseContent(vm: MainViewModel, u: UpdateUiState, release: UpdateRelease) {
    val colors = LocalPocketColors.current
    val context = LocalContext.current
    val title = when (u.phase) {
        UpdatePhase.AVAILABLE -> "PocketIDE ${release.displayVersion} is available"
        UpdatePhase.DOWNLOADING -> "Downloading PocketIDE ${release.displayVersion}…"
        UpdatePhase.VERIFYING -> "Verifying PocketIDE ${release.displayVersion}…"
        UpdatePhase.READY -> "PocketIDE ${release.displayVersion} is ready to install"
        UpdatePhase.NEEDS_PERMISSION -> "Allow installs to update PocketIDE ${release.displayVersion}"
        UpdatePhase.INSTALLING -> "Finish installing PocketIDE ${release.displayVersion}"
        UpdatePhase.MANUAL_REQUIRED -> "Manual install needed for PocketIDE ${release.displayVersion}"
        else -> "Couldn't update PocketIDE ${release.displayVersion}"
    }
    Text(
        text = title,
        color = colors.fg,
        style = MaterialTheme.typography.titleSmall,
    )

    when (u.phase) {
        UpdatePhase.AVAILABLE -> {
            Text(
                text = "${UpdateText.formatBytes(release.assetSize)} · ${release.assetName}",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            if (release.notes.isNotBlank()) ReleaseNotes(release.notes)
            UpdateActionRow {
                PocketButton(
                    text = "Download update",
                    onClick = { vm.downloadUpdateWithAd(context.findActivity()) },
                    leadingIcon = PocketIcons.Download,
                    primary = true,
                    height = 44.dp,
                )
                PocketButton(
                    text = "View on GitHub",
                    onClick = { vm.openUpdateReleasePage() },
                    height = 44.dp,
                )
            }
        }
        UpdatePhase.DOWNLOADING -> {
            val total = if (u.totalBytes > 0L) u.totalBytes else release.assetSize
            val progress = u.progress
            Text(
                text = if (total > 0L) {
                    "${u.percent}% · ${UpdateText.formatBytes(u.downloadedBytes)} of ${UpdateText.formatBytes(total)}"
                } else {
                    "${UpdateText.formatBytes(u.downloadedBytes)} downloaded"
                },
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = colors.ac,
                    trackColor = colors.ln,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = colors.ac,
                    trackColor = colors.ln,
                )
            }
            UpdateActionRow {
                PocketButton(
                    text = "Cancel download",
                    onClick = { vm.cancelUpdateDownload() },
                    height = 44.dp,
                )
            }
        }
        UpdatePhase.VERIFYING -> {
            Text(
                text = "Checking the download's SHA-256 digest, package name, version and signing certificate.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = colors.ac,
                trackColor = colors.ln,
            )
        }
        UpdatePhase.READY -> {
            Text(
                text = "Verified ${UpdateText.formatBytes(release.assetSize)}. Android will ask you to confirm the installation.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            UpdateActionRow {
                PocketButton(
                    text = "Install update",
                    onClick = { vm.installUpdate() },
                    leadingIcon = PocketIcons.Download,
                    primary = true,
                    height = 44.dp,
                )
            }
        }
        UpdatePhase.NEEDS_PERMISSION -> {
            Text(
                text = "Android needs permission for PocketIDE to install updates. Open the setting below, enable \"Allow from this source\", then return here to finish installing.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            if (!u.message.isNullOrBlank()) {
                Text(
                    text = u.message,
                    color = colors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            UpdateActionRow {
                PocketButton(
                    text = "Open permission settings",
                    onClick = { vm.installUpdate() },
                    primary = true,
                    height = 44.dp,
                )
            }
        }
        UpdatePhase.INSTALLING -> {
            Text(
                text = "Confirm the update in Android's installer. If you cancel it, return here to try again.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        UpdatePhase.MANUAL_REQUIRED -> {
            Text(
                text = u.message ?: "This release can't be installed over the current app.",
                color = colors.fg,
                style = MaterialTheme.typography.bodySmall,
            )
            UpdateActionRow {
                PocketButton(
                    text = "Open release page",
                    onClick = { vm.openUpdateReleasePage() },
                    leadingIcon = PocketIcons.Export,
                    primary = true,
                    height = 44.dp,
                )
                PocketButton(
                    text = "Check again",
                    onClick = { vm.checkForUpdates() },
                    height = 44.dp,
                )
            }
        }
        else -> {
            // FAILED with a known release: download or install attempt failed.
            Text(
                text = u.message ?: "The update couldn't be downloaded or installed. Try again.",
                color = colors.fg,
                style = MaterialTheme.typography.bodySmall,
            )
            UpdateActionRow {
                PocketButton(
                    text = "Try again",
                    onClick = { vm.downloadUpdateWithAd(context.findActivity()) },
                    leadingIcon = PocketIcons.Refresh,
                    primary = true,
                    height = 44.dp,
                )
                PocketButton(
                    text = "Open release page",
                    onClick = { vm.openUpdateReleasePage() },
                    leadingIcon = PocketIcons.Export,
                    height = 44.dp,
                )
            }
        }
    }
}

@Composable
private fun ProgressLine(text: String) {
    val colors = LocalPocketColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            color = colors.ac,
            strokeWidth = 2.dp,
        )
        Text(text = text, color = colors.fg, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ReleaseNotes(notes: String) {
    val colors = LocalPocketColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "What's new",
            color = colors.fg,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = notes,
            color = colors.dm,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 160.dp)
                .verticalScroll(rememberScrollState()),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateActionRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
