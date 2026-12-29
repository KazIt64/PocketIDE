package com.pocketcode.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketcode.app.data.runtimes.LinuxRuntimeUiState
import com.pocketcode.app.data.runtimes.LinuxToolchainUiState
import com.pocketcode.app.data.runtimes.RootfsCatalog
import com.pocketcode.app.data.runtimes.RuntimePhase
import com.pocketcode.app.data.workspace.run.OnlineLogic
import com.pocketcode.app.ui.MainUiState
import com.pocketcode.app.ui.MainViewModel
import com.pocketcode.app.ui.dialogs.OverlayFrame
import com.pocketcode.app.ui.theme.LocalMonoFontFamily
import com.pocketcode.app.ui.theme.LocalPocketColors
import com.pocketcode.app.ui.theme.PocketButton
import com.pocketcode.app.ui.theme.PocketIcons
import com.pocketcode.app.ui.theme.PocketSectionLabel
import com.pocketcode.app.ui.theme.PocketSwitchRow
import com.pocketcode.app.ui.theme.PocketTextField

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuntimesOverlay(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val rt = state.linuxRuntime
    val s = state.settings
    OverlayFrame(title = "Runtimes", onClose = { vm.closeOverlay() }, maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            PocketSectionLabel("Built-in engines")
            Text(
                text = "Python, JavaScript, Lua, SQLite and Java run fully on-device in isolated app processes. No download or network access is needed.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            PocketSectionLabel("Linux runtime (proot)")
            LinuxRuntimeSection(vm, rt)

            PocketSectionLabel("Linux toolchains")
            if (!rt.installed) {
                Text(
                    text = "Install the Alpine runtime above to add C/C++, Rust, Go, PHP or Kotlin toolchains.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            } else {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (item in rt.toolchains) {
                        ToolchainRow(vm, item, rt.busy, rt.installingToolchainId)
                    }
                }
            }

            PocketSectionLabel("Online fallback (opt-in)")
            OnlineSection(vm, state, s.onlineEnabled, s.onlineConsentVersion >= OnlineLogic.CONSENT_VERSION)
        }
    }
}

@Composable
private fun LinuxRuntimeSection(vm: MainViewModel, rt: LinuxRuntimeUiState) {
    val colors = LocalPocketColors.current
    var confirmRemove by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val archLabel = rt.arch ?: "unsupported ABI"
        Text(
            text = "${rt.imageName} · $archLabel",
            color = colors.fg,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
        )
        if (!rt.supported) {
            Text(
                text = "This device architecture isn't supported. The Linux runtime needs arm64-v8a or x86_64 with the bundled proot binaries.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            return@Column
        }
        if (rt.installed) {
            val detail = buildString {
                append("Installed")
                rt.installedVersion?.let { append(" · v$it") }
                if (rt.sizeBytes > 0L) append(" · ${RootfsCatalog.formatBytes(rt.sizeBytes)} on disk")
            }
            Text(text = detail, color = colors.ok, style = MaterialTheme.typography.bodySmall)
        } else if (rt.resumable) {
            Text(
                text = "Download paused at ${RootfsCatalog.formatBytes(rt.progressBytes)} of " +
                    "${RootfsCatalog.formatBytes(rt.totalBytes.takeIf { it > 0L } ?: rt.imageSize)}.",
                color = colors.ac,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(
                text = "Download ${RootfsCatalog.formatBytes(rt.imageSize)} over HTTPS (SHA-256 pinned). " +
                    "Needs about ${RootfsCatalog.formatBytes(RootfsCatalog.requiredDiskBytes(rt.imageSize))} free while installing.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (rt.busy) {
            val label = when (rt.phase) {
                RuntimePhase.CHECKING -> "Checking free space…"
                RuntimePhase.DOWNLOADING -> "Downloading…"
                RuntimePhase.VERIFYING -> "Verifying SHA-256…"
                RuntimePhase.EXTRACTING -> "Extracting rootfs…"
                RuntimePhase.INSTALLING_TOOLCHAIN -> "Installing toolchain…"
                RuntimePhase.REMOVING_TOOLCHAIN -> "Removing toolchain…"
                RuntimePhase.REMOVING -> "Removing runtime…"
                RuntimePhase.IDLE -> "Working…"
            }
            Text(text = label, color = colors.fg, style = MaterialTheme.typography.bodySmall)
            val fraction = rt.progressFraction
            if (rt.phase == RuntimePhase.DOWNLOADING || rt.phase == RuntimePhase.VERIFYING) {
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (rt.phase == RuntimePhase.DOWNLOADING) {
                    Text(
                        text = "${RootfsCatalog.formatBytes(rt.progressBytes)} / ${RootfsCatalog.formatBytes(rt.totalBytes)}",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = LocalMonoFontFamily.current,
                    )
                }
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        rt.message?.takeIf { !rt.busy }?.let { msg ->
            Text(text = msg, color = colors.dm, style = MaterialTheme.typography.bodySmall)
        }
        rt.error?.let { err ->
            Text(text = err, color = colors.danger, style = MaterialTheme.typography.bodySmall)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rt.busy) {
                if (rt.cancelable) {
                    PocketButton(text = "Cancel download", onClick = { vm.cancelLinuxDownload() }, height = 42.dp)
                }
            } else if (!rt.installed) {
                PocketButton(
                    text = if (rt.resumable) "Resume download" else "Install Alpine Linux",
                    onClick = { vm.installLinuxRuntime() },
                    primary = true,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Down,
                )
                if (rt.hasArchive) {
                    PocketButton(
                        text = "Extract verified archive",
                        onClick = { vm.repairLinuxRuntime() },
                        height = 42.dp,
                    )
                }
            } else {
                PocketButton(
                    text = "Repair",
                    onClick = { vm.repairLinuxRuntime() },
                    height = 42.dp,
                )
                if (confirmRemove) {
                    PocketButton(
                        text = "Confirm remove",
                        onClick = {
                            confirmRemove = false
                            vm.removeLinuxRuntime()
                        },
                        destructive = true,
                        height = 42.dp,
                    )
                    PocketButton(text = "Keep", onClick = { confirmRemove = false }, height = 42.dp)
                } else {
                    PocketButton(
                        text = "Remove",
                        onClick = { confirmRemove = true },
                        destructive = true,
                        height = 42.dp,
                    )
                }
            }
        }
        if (rt.installed) {
            Text(
                text = "Repair re-extracts the verified archive or re-downloads it; installed toolchains must be added again. " +
                    "Removing deletes the rootfs, archive and toolchains.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            text = "Bundles proot (GPL-2.0, source: https://github.com/termux/proot) and the Alpine Linux minirootfs. " +
                "No Linux files or processes run unless you install the runtime.",
            color = colors.dm,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ToolchainRow(
    vm: MainViewModel,
    item: LinuxToolchainUiState,
    runtimeBusy: Boolean,
    installingId: String?,
) {
    val colors = LocalPocketColors.current
    val tc = item.toolchain
    val active = installingId == tc.id
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = tc.name + if (item.installed) " · installed" else "",
                    color = if (item.installed) colors.ok else colors.fg,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = tc.description,
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (tc.installable) {
                if (item.installed) {
                    PocketButton(
                        text = "Remove",
                        onClick = { vm.uninstallLinuxToolchain(tc.id) },
                        enabled = !runtimeBusy,
                        destructive = true,
                        height = 40.dp,
                    )
                } else {
                    PocketButton(
                        text = if (active) "Installing…" else "Install",
                        onClick = { vm.installLinuxToolchain(tc.id) },
                        enabled = !runtimeBusy,
                        primary = true,
                        height = 40.dp,
                    )
                }
            }
        }
        if (!tc.installable) {
            tc.installHint?.let { hint ->
                Text(text = hint, color = colors.dm, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun OnlineSection(
    vm: MainViewModel,
    state: MainUiState,
    enabled: Boolean,
    consented: Boolean,
) {
    val colors = LocalPocketColors.current
    val s = state.settings
    var endpointText by remember(s.onlineEndpoint) { mutableStateOf(s.onlineEndpoint) }
    var endpointError by remember { mutableStateOf<String?>(null) }
    var apiKeyText by remember(s.onlineApiKey) { mutableStateOf(s.onlineApiKey) }
    val host = OnlineLogic.hostOf(s.onlineEndpoint).ifBlank { s.onlineEndpoint }

    PocketSwitchRow(
        title = "Online fallback (opt-in)",
        checked = enabled,
        onCheckedChange = { vm.requestOnlineFallback(it) },
        subtitle = if (enabled && consented) {
            "Enabled with consent. Source, language and arguments are sent to $host only when you run an Online-mapped file."
        } else {
            "Off by default. Runs unsupported languages on a Judge0-compatible HTTPS server after you confirm what is uploaded."
        },
    )
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Endpoint (HTTPS only)",
            color = colors.fg,
            style = MaterialTheme.typography.bodyLarge,
        )
        PocketTextField(
            value = endpointText,
            onValueChange = {
                endpointText = it
                endpointError = null
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = OnlineLogic.DEFAULT_ENDPOINT,
            isError = endpointError != null,
        )
        endpointError?.let { Text(it, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PocketButton(
                text = "Save endpoint",
                onClick = {
                    val error = vm.setOnlineEndpoint(endpointText)
                    endpointError = error
                },
                height = 40.dp,
            )
            Text(
                text = "Changing the host disables online fallback, revokes consent and clears the API key.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
        }

        Text(
            text = "API key (optional, stored in app preferences)",
            color = colors.fg,
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PocketTextField(
                value = apiKeyText,
                onValueChange = { apiKeyText = it },
                modifier = Modifier.weight(1f),
                placeholder = "X-Auth-Token",
                keyboardType = KeyboardType.Password,
                visualTransformation = PasswordVisualTransformation(),
            )
            PocketButton(
                text = "Save key",
                onClick = { vm.setOnlineApiKey(apiKeyText) },
                height = 46.dp,
            )
        }
        Text(
            text = "Only sent as the X-Auth-Token header to the endpoint above. Clear the field and save to remove it.",
            color = colors.dm,
            style = MaterialTheme.typography.bodySmall,
        )
        if (!consented) {
            Text(
                text = "Online fallback stays disabled until you confirm the consent prompt.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun OnlineConsentDialog(vm: MainViewModel, state: MainUiState) {
    val colors = LocalPocketColors.current
    val endpoint = state.settings.onlineEndpoint
    val host = OnlineLogic.hostOf(endpoint).ifBlank { endpoint }
    OverlayFrame(
        title = "Enable online fallback?",
        onClose = { vm.cancelOnlineFallbackConsent() },
        maxWidth = 520.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Online fallback (Tier 4) sends your code off this device only when you run a file mapped to it. Nothing is uploaded automatically.",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "When you press Run, the following is sent over HTTPS (TLS only) to $host:",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            for (line in listOf(
                "• The full source code of the file being run",
                "• Command-line arguments for the run",
                "• The selected language id",
                "• An empty stdin field (online runs don't accept interactive input)",
            )) {
                Text(text = line, color = colors.dm, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = "The endpoint is ${OnlineLogic.normalizeEndpoint(endpoint) ?: endpoint}. If you saved an API key it is sent as X-Auth-Token and stored locally in app preferences. Built-in engines never use the network.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "You can turn online fallback off at any time in Runtimes; this revokes consent and prevents future uploads.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketButton(
                    text = "Cancel",
                    onClick = { vm.cancelOnlineFallbackConsent() },
                    height = 44.dp,
                )
                Spacer(Modifier.weight(1f))
                PocketButton(
                    text = "Enable online fallback",
                    onClick = { vm.confirmOnlineFallbackConsent() },
                    primary = true,
                    height = 44.dp,
                )
            }
        }
    }
}
