package com.pocketcode.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val installableToolchains = rt.toolchains.filter { it.toolchain.installable }
    val manualToolchains = rt.toolchains.filter { !it.toolchain.installable }

    OverlayFrame(title = "Runtimes", onClose = { vm.closeOverlay() }, maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            PocketSectionLabel("Ready offline (built-in)")
            RuntimeCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (lang in listOf("Python", "JavaScript", "Lua", "SQL", "Java")) {
                        StatusChip(text = lang, color = colors.ok)
                    }
                }
                Text(
                    text = "These languages work right away on your device — no download or internet needed.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            PocketSectionLabel("Extra languages offline (Linux)")
            LinuxRuntimeSection(vm, rt)

            PocketSectionLabel("Step 2 · Add languages")
            if (!rt.installed) {
                RuntimeCard {
                    Text(
                        text = "Install the Linux runtime above first, then pick which languages to add (C / C++, Rust, Go, or PHP).",
                        color = colors.dm,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                RuntimeCard {
                    for (item in installableToolchains) {
                        ToolchainRow(vm, item, rt.busy, rt.installingToolchainId)
                    }
                    for (item in manualToolchains) {
                        val hint = item.toolchain.installHint
                        if (hint != null) {
                            Text(
                                text = "${item.toolchain.name}: ${if (item.installed) "Installed." else hint}",
                                color = if (item.installed) colors.ok else colors.dm,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }

            PocketSectionLabel("Run online (optional)")
            OnlineSection(vm, state, s.onlineEnabled, s.onlineConsentVersion >= OnlineLogic.CONSENT_VERSION)

            Text(
                text = "Linux runtime uses proot (GPL-2.0, github.com/termux/proot) and Alpine Linux. Nothing runs in the background unless you install it.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun RuntimeCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalPocketColors.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(shape)
            .background(colors.pn)
            .border(1.dp, colors.ln, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun StatusChip(text: String, color: Color) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinuxRuntimeSection(vm: MainViewModel, rt: LinuxRuntimeUiState) {
    val colors = LocalPocketColors.current
    var manageExpanded by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val activeToolchainName = rt.toolchains.firstOrNull { it.toolchain.id == rt.installingToolchainId }?.toolchain?.name

    RuntimeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Step 1 · ${rt.imageName}",
                color = colors.fg,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            when {
                !rt.supported -> StatusChip(text = "Unsupported", color = colors.dm)
                rt.installed -> StatusChip(text = "Ready", color = colors.ok)
                rt.resumable -> StatusChip(text = "Paused", color = colors.ac)
                else -> StatusChip(text = "Optional", color = colors.dm)
            }
        }

        if (!rt.supported) {
            Text(
                text = "This device doesn't support the offline Linux runtime (requires a 64-bit Android device). You can still use the built-in languages or the online runner below.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            return@RuntimeCard
        }

        if (rt.installed) {
            val detail = buildString {
                append("Installed")
                rt.installedVersion?.let { append(" · v$it") }
                if (rt.sizeBytes > 0L) append(" · ${RootfsCatalog.formatBytes(rt.sizeBytes)} used")
            }
            Text(text = detail, color = colors.ok, style = MaterialTheme.typography.bodySmall)
        } else if (rt.resumable) {
            Text(
                text = "Download paused at ${RootfsCatalog.formatBytes(rt.progressBytes)} of " +
                    "${RootfsCatalog.formatBytes(rt.totalBytes.takeIf { it > 0L } ?: rt.imageSize)}. Tap below to continue.",
                color = colors.ac,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(
                text = "Download a lightweight Linux environment (${RootfsCatalog.formatBytes(rt.imageSize)}) so you can compile and run C/C++, Rust, Go, and PHP offline. " +
                    "Needs ~${RootfsCatalog.formatBytes(RootfsCatalog.requiredDiskBytes(rt.imageSize))} free during setup.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (rt.busy) {
            val label = when (rt.phase) {
                RuntimePhase.CHECKING -> "Checking free storage…"
                RuntimePhase.DOWNLOADING -> "Downloading Linux…"
                RuntimePhase.VERIFYING -> "Verifying download…"
                RuntimePhase.EXTRACTING -> "Setting up Linux environment…"
                RuntimePhase.INSTALLING_TOOLCHAIN ->
                    if (activeToolchainName != null) "Installing $activeToolchainName…" else "Installing language…"
                RuntimePhase.REMOVING_TOOLCHAIN ->
                    if (activeToolchainName != null) "Removing $activeToolchainName…" else "Removing language…"
                RuntimePhase.REMOVING -> "Removing Linux runtime…"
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

        if (rt.busy) {
            if (rt.cancelable) {
                PocketButton(text = "Cancel download", onClick = { vm.cancelLinuxDownload() }, height = 42.dp)
            }
        } else if (!rt.installed) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PocketButton(
                    text = if (rt.resumable) "Resume download" else "Download Linux runtime",
                    onClick = { vm.installLinuxRuntime() },
                    primary = true,
                    height = 42.dp,
                    leadingIcon = PocketIcons.Down,
                )
                if (rt.hasArchive) {
                    PocketButton(
                        text = "Finish setup",
                        onClick = { vm.repairLinuxRuntime() },
                        height = 42.dp,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) {
                        manageExpanded = !manageExpanded
                        if (!manageExpanded) confirmRemove = false
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Manage Linux (repair or remove)",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (manageExpanded) PocketIcons.ChevronUp else PocketIcons.ChevronDown,
                    contentDescription = if (manageExpanded) "Hide manage options" else "Show manage options",
                    tint = colors.dm,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (manageExpanded) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                                manageExpanded = false
                                vm.removeLinuxRuntime()
                            },
                            destructive = true,
                            height = 42.dp,
                        )
                        PocketButton(text = "Keep", onClick = { confirmRemove = false }, height = 42.dp)
                    } else {
                        PocketButton(
                            text = "Remove Linux",
                            onClick = { confirmRemove = true },
                            destructive = true,
                            height = 42.dp,
                        )
                    }
                }
                Text(
                    text = "Repair reinstalls the base Linux files (languages will need to be added again). Remove deletes Linux and all installed languages to free space.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = tc.name,
                    color = colors.fg,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                if (item.installed) {
                    StatusChip(text = "Ready", color = colors.ok)
                }
            }
            Text(
                text = tc.description,
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.width(8.dp))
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
    var advancedExpanded by remember { mutableStateOf(false) }
    val host = OnlineLogic.hostOf(s.onlineEndpoint).ifBlank { s.onlineEndpoint }

    PocketSwitchRow(
        title = "Run extra languages online",
        checked = enabled,
        onCheckedChange = { vm.requestOnlineFallback(it) },
        subtitle = if (enabled && consented) {
            "On · sends only the file you run over HTTPS to $host."
        } else {
            "Off by default. Run C, C++, Rust, Go, PHP, Kotlin, C# and more without downloading Linux — asks your permission first."
        },
    )

    RuntimeCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { advancedExpanded = !advancedExpanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Advanced server settings",
                    color = colors.fg,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Server: $host" + if (s.onlineApiKey.isNotBlank()) " · API key saved" else "",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(
                imageVector = if (advancedExpanded) PocketIcons.ChevronUp else PocketIcons.ChevronDown,
                contentDescription = if (advancedExpanded) "Hide server settings" else "Show server settings",
                tint = colors.dm,
                modifier = Modifier.size(16.dp),
            )
        }

        if (advancedExpanded || endpointError != null) {
            Text(
                text = "Server URL (HTTPS only)",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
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
                    text = "Save server",
                    onClick = {
                        val error = vm.setOnlineEndpoint(endpointText)
                        endpointError = error
                    },
                    height = 40.dp,
                )
                Text(
                    text = "Changing the server turns online mode off and clears your API key for safety.",
                    color = colors.dm,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "API key (optional)",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PocketTextField(
                    value = apiKeyText,
                    onValueChange = { apiKeyText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "Optional server API key",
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
                text = "Stored only on your device and sent only to the server above. Save an empty box to remove it.",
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
        title = "Turn on online runner?",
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
                text = "Your code stays on your device unless you press Run on a file that uses the online runner. Nothing is uploaded automatically.",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "When you press Run, PocketIDE sends this over HTTPS to $host:",
                color = colors.fg,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            for (line in listOf(
                "• The code in the file you are running",
                "• Any run arguments you entered",
                "• The language type",
            )) {
                Text(text = line, color = colors.dm, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = "Online runs don't support interactive keyboard input. Built-in and Linux languages always run offline.",
                color = colors.dm,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "Server: ${OnlineLogic.normalizeEndpoint(endpoint) ?: endpoint}. You can turn this off anytime in Runtimes to stop future uploads.",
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
                    text = "Turn on online runner",
                    onClick = { vm.confirmOnlineFallbackConsent() },
                    primary = true,
                    height = 44.dp,
                )
            }
        }
    }
}
