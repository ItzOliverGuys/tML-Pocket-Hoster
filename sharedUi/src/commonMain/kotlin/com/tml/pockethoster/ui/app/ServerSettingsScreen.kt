@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.tml.pockethoster.ui.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tml.pockethoster.domain.FreeFrpRelay
import com.tml.pockethoster.domain.PortInput
import com.tml.pockethoster.domain.PublicIpConfig
import com.tml.pockethoster.domain.PublicIpPorts
import com.tml.pockethoster.domain.ServerAutomationConfig
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerConfigValidator
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.UnifiedPort
import com.tml.pockethoster.domain.ValidationIssue
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.domain.WorldDifficulty
import com.tml.pockethoster.domain.WorldFileChoice
import com.tml.pockethoster.domain.WorldFileInfo
import com.tml.pockethoster.domain.WorldSize
import com.tml.pockethoster.service.ServerRunState
import com.tml.pockethoster.storage.ServerStorageLayout
import com.tml.pockethoster.ui.components.FitText
import com.tml.pockethoster.ui.components.ServerConfigEditor
import com.tml.pockethoster.ui.components.ServerInitialsTile
import com.tml.pockethoster.ui.model.ServerSettingsLayout
import com.tml.pockethoster.ui.model.SettingsGroup
import com.tml.pockethoster.ui.model.SettingsRow
import com.tml.pockethoster.ui.navigation.MainTab
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString
import org.jetbrains.compose.resources.stringResource

/**
 * Server settings, page for page like Android's: an overview (header with stats, Game and Server
 * groups, Advanced) and one page per row. Each page saves through [AppState.updateServer]; what a
 * page changes applies on the server's next start. Shown full screen over Home.
 */
@Composable
internal fun ServerSettingsScreen(server: ServerConfig, state: AppState, runState: ServerRunState, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val wide = LocalIsWideLayout.current
                ServerSettingsPages(server, state, runState, onClose, Modifier.widthIn(max = if (wide) 960.dp else 680.dp).fillMaxSize())
            }
        }
    }
}

private val DangerRed = Color(0xFFE5484D)

private enum class SettingsPage { SERVER, GAMEPLAY, WORLD, MODS, SOFTWARE, PERFORMANCE, NETWORK, SERVER_CONFIG }

private fun SettingsRow.page(): SettingsPage = when (this) {
    SettingsRow.GAMEPLAY -> SettingsPage.GAMEPLAY
    SettingsRow.WORLD -> SettingsPage.WORLD
    SettingsRow.MODS -> SettingsPage.MODS
    SettingsRow.SOFTWARE -> SettingsPage.SOFTWARE
    SettingsRow.PERFORMANCE -> SettingsPage.PERFORMANCE
    SettingsRow.NETWORK -> SettingsPage.NETWORK
}

@Composable
private fun SettingsRow.title(): String = stringResource(
    when (this) {
        SettingsRow.GAMEPLAY -> Res.string.ss_row_gameplay
        SettingsRow.WORLD -> Res.string.dashboard_world
        SettingsRow.MODS -> Res.string.nav_mods
        SettingsRow.SOFTWARE -> Res.string.review_software
        SettingsRow.PERFORMANCE -> Res.string.ss_row_performance
        SettingsRow.NETWORK -> Res.string.settings_section_network
    },
)

private fun SettingsRow.icon(): ImageVector = when (this) {
    SettingsRow.GAMEPLAY -> Icons.Outlined.SportsEsports
    SettingsRow.WORLD -> Icons.Outlined.Landscape
    SettingsRow.MODS -> Icons.Outlined.Extension
    SettingsRow.SOFTWARE -> Icons.Outlined.Dns
    SettingsRow.PERFORMANCE -> Icons.Outlined.Bolt
    SettingsRow.NETWORK -> Icons.Outlined.Lan
}

@Composable
private fun SettingsGroup.title(): String = when (this) {
    SettingsGroup.GAME -> stringResource(Res.string.ss_group_game)
    SettingsGroup.SERVER -> stringResource(Res.string.ss_group_server)
}

private val ModsPath = listOf(ServerStorageLayout.SAVE_DATA_DIR_NAME, ServerStorageLayout.MODS_DIR_NAME)

/** (.tmod files in the server's Mods folder, names listed in its enabled.json). */
private fun modCounts(state: AppState, server: ServerConfig): Pair<Int, Int> {
    if (!server.software.supportsMods) return 0 to 0
    val installed = state.platform.listServerFolder(server.id, ModsPath).count { !it.isDirectory && it.name.endsWith(".tmod") }
    val enabled = when (val r = state.platform.readTextFile(server.id, ModsPath + "enabled.json")) {
        is TextFileResult.Text -> Regex("\"([^\"]+)\"").findAll(r.text).count()
        else -> 0
    }
    return installed to enabled
}

private fun ramLabel(server: ServerConfig): String = memoryLabel(server.memoryLimitMb ?: DEFAULT_MEMORY_MB)

private fun softwareLabel(server: ServerConfig): String =
    if (server.software == ServerSoftware.TMODLOADER) "tModLoader" else "Terraria ${server.version ?: ""}".trim()

@Composable
private fun ServerSettingsPages(
    server: ServerConfig,
    state: AppState,
    runState: ServerRunState,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val strSsetCouldNotSaveYourChangesAre = stringResource(Res.string.sset_could_not_save_your_changes_are)
    var page by remember(server.id) { mutableStateOf<SettingsPage?>(null) }
    val running = runState != ServerRunState.STOPPED && runState != ServerRunState.ERROR
    val back = { page = null }

    /** Saves [updated]; true when it was saved (the page then closes). */
    fun save(updated: ServerConfig): Boolean {
        val ok = state.updateServer(updated)
        if (ok) page = null
        return ok
    }

    when (page) {
        null -> SettingsOverview(server, state, runState, onOpen = { page = it }, onClose = onClose, modifier = modifier)
        SettingsPage.SERVER -> NamePage(server, ::save, back, modifier)
        SettingsPage.GAMEPLAY -> GameplayPage(server, state, running, ::save, back, modifier)
        SettingsPage.WORLD -> WorldPage(server, state, ::save, back, modifier)
        SettingsPage.MODS -> ModsPage(server, state, onOpenFiles = {
            state.filesServerId = server.id
            state.filesPath = ModsPath
            state.selectedTab = MainTab.Files
            onClose()
        }, back, modifier)
        SettingsPage.SOFTWARE -> SoftwarePage(server, state, back, modifier)
        SettingsPage.PERFORMANCE -> PerformancePage(server, state, ::save, back, modifier)
        SettingsPage.NETWORK -> NetworkPage(server, state, ::save, back, modifier)
        SettingsPage.SERVER_CONFIG -> Column(modifier = modifier) {
            SettingsTopBar(stringResource(Res.string.sset_server_config), back)
            var saveError by remember(server.id) { mutableStateOf<String?>(null) }
            ServerConfigEditor(
                server = server,
                serverRunning = running,
                saving = false,
                saveError = saveError,
                onSave = { updated ->
                    saveError = if (state.updateServer(updated)) null else strSsetCouldNotSaveYourChangesAre
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SettingsOverview(
    server: ServerConfig,
    state: AppState,
    runState: ServerRunState,
    onOpen: (SettingsPage) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val counts = remember(server, state.filesRevision) { modCounts(state, server) }
    val stopped = runState == ServerRunState.STOPPED || runState == ServerRunState.ERROR
    Column(modifier = modifier) {
        SettingsTopBar(stringResource(Res.string.server_settings_title), onClose)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ServerHeaderCard(server, onClick = { onOpen(SettingsPage.SERVER) })
            if (server.software == ServerSoftware.TMODLOADER) {
                val awgWorld = remember(server, runState, state.filesRevision) { state.platform.isAwgWorld(server) }
                if (awgWorld) AwgVanillaWorldNotice()
            }
            val coverStore = LocalWorldCoverStore.current
            if (coverStore != null) {
                @Suppress("UNUSED_VARIABLE")
                val rev = coverStore.revision
                WorldCoverSettingRow(
                    cover = WorldCoverId.fromKey(coverStore.getCoverKey(server.id)),
                    onSelect = { coverStore.setCoverKey(server.id, it.key) },
                )
            }
            val syncBadge = state.syncBadges[server.id]
            if (syncBadge != null) {
                SettingsSectionCard(stringResource(Res.string.sset_cloud_sync)) {
                    SettingsNavRow(
                        icon = Icons.Outlined.Public,
                        title = stringResource(Res.string.htab_shared, syncBadge.groupName),
                        summary = syncBadge.hostedByOtherUsername?.let { stringResource(Res.string.sset_currently_hosted_by, it) }
                            ?: stringResource(
                                Res.string.sset_auto_sync_interval,
                                if (syncBadge.syncIntervalMinutes == 0) stringResource(Res.string.sset_sync_on_stop_only)
                                else stringResource(Res.string.sset_sync_every_min, syncBadge.syncIntervalMinutes),
                            ),
                    ) {
                        onClose()
                        state.showCloudSync = true
                    }
                }
            }
            ServerSettingsLayout.sections(server.software).forEach { section ->
                SettingsSectionCard(section.group.title()) {
                    section.rows.forEachIndexed { index, row ->
                        if (index > 0) RowDivider()
                        SettingsNavRow(row.icon(), row.title(), rowSummary(row, server, counts)) { onOpen(row.page()) }
                    }
                }
            }
            SettingsSectionCard(stringResource(Res.string.sset_advanced)) {
                val custom = server.customConfig.size
                SettingsNavRow(
                    Icons.Outlined.Description,
                    stringResource(Res.string.otab_server_config_serverconfig_txt),
                    when (custom) {
                        0 -> stringResource(Res.string.sset_language_journey_powers_priority_and_more)
                        1 -> stringResource(Res.string.sset_t_1_custom_parameter)
                        else -> stringResource(Res.string.sset_custom_parameters, custom)
                    },
                ) { onOpen(SettingsPage.SERVER_CONFIG) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        onClose()
                        state.deleteServerId = server.id
                    },
                    enabled = stopped,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(Res.string.delete_server)) }
                Button(
                    onClick = {
                        onClose()
                        state.consoleServerId = server.id
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(Res.string.nav_console)) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun rowSummary(row: SettingsRow, server: ServerConfig, counts: Pair<Int, Int>): String = when (row) {
    SettingsRow.GAMEPLAY -> stringResource(server.world.difficulty.label())
    SettingsRow.WORLD -> server.world.selectedWorldFile?.let { stringResource(Res.string.world_pick_summary, it) }
        ?: stringResource(server.world.worldSize.label()) + " · " +
        if (server.world.seed.isBlank()) stringResource(Res.string.sset_summary_random_seed) else stringResource(Res.string.sset_summary_seed, server.world.seed)
    SettingsRow.MODS -> stringResource(Res.string.sset_installed_enabled, counts.first, counts.second)
    SettingsRow.SOFTWARE -> softwareLabel(server)
    SettingsRow.PERFORMANCE -> if (server.automation.autoRestartOnCrash) {
        stringResource(Res.string.sset_summary_ram_watchdog, ramLabel(server))
    } else {
        stringResource(Res.string.sset_summary_ram, ramLabel(server))
    }
    SettingsRow.NETWORK -> {
        val pw = if (server.password.isEmpty()) stringResource(Res.string.sset_summary_no_password) else stringResource(Res.string.sset_summary_password_on)
        val endpoint = server.publicIp.takeIf { it.enabled }?.publicEndpoint(server.world.port)
        if (endpoint != null) stringResource(Res.string.sset_summary_public, endpoint, pw)
        else stringResource(Res.string.sset_summary_port, server.world.port, server.world.maxPlayers, pw)
    }
}

@Composable
private fun ServerHeaderCard(server: ServerConfig, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ServerInitialsTile(server.name, size = 48)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    FitText(server.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FitText(softwareLabel(server), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(Res.string.files_rename_title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                HeaderStat(stringResource(Res.string.ss_stat_version), if (server.software == ServerSoftware.TMODLOADER) stringResource(Res.string.platform_latest_version) else server.version ?: "—", Modifier.weight(1f))
                VerticalDivider(modifier = Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                HeaderStat(stringResource(Res.string.dashboard_memory), ramLabel(server), Modifier.weight(1f))
                VerticalDivider(modifier = Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                HeaderStat(stringResource(Res.string.ss_stat_max_players), server.world.maxPlayers.toString(), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HeaderStat(label: String, value: String, modifier: Modifier) {
    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        FitText(label, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        FitText(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SettingsSectionCard(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) { Column { content() } }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(modifier = Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
private fun SettingsNavRow(icon: ImageVector, title: String, summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(modifier = Modifier.size(38.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            FitText(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsTopBar(title: String, onBack: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
        }
        FitText(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A page: back arrow and title, its settings in one card, and Cancel / Save at the bottom when it edits. */
@Composable
private fun SettingsSubPage(
    title: String,
    onBack: () -> Unit,
    saveFailed: Boolean,
    onSave: (() -> Unit)?,
    modifier: Modifier,
    extra: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier) {
        SettingsTopBar(title, onBack)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
            }
            extra()
            if (saveFailed) {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Row(modifier = Modifier.padding(14.dp)) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(Res.string.sset_could_not_save_your_changes_are), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        if (onSave != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.cancel)) }
                Button(onClick = onSave, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.save_changes)) }
            }
        }
    }
}

@Composable
private fun NextStartHint() {
    Text(stringResource(Res.string.ss_applies_next_start), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun FieldError(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun PageHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun <T> ChoiceGroup(options: List<T>, selected: T, label: @Composable (T) -> String, onSelected: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(2).forEach { rowOptions ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowOptions.forEach { option ->
                    FilterChip(selected = option == selected, onClick = { onSelected(option) }, label = { FitText(label(option)) }, modifier = Modifier.weight(1f))
                }
                if (rowOptions.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NamePage(server: ServerConfig, save: (ServerConfig) -> Boolean, onBack: () -> Unit, modifier: Modifier) {
    var name by remember(server.id) { mutableStateOf(server.name) }
    var showErrors by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val issue = ServerConfigValidator.validateName(name)
    SettingsSubPage(stringResource(Res.string.ss_page_server), onBack, failed, onSave = {
        if (issue != null) showErrors = true else failed = !save(server.copy(name = name.trim()))
    }, modifier) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it; showErrors = false },
            label = { FitText(stringResource(Res.string.field_server_name)) },
            singleLine = true,
            isError = showErrors && issue != null,
            supportingText = {
                if (showErrors && issue != null) FieldError(issueMessage(issue))
                else Text(stringResource(Res.string.sset_up_to_characters, ServerConfigValidator.MAX_NAME_LENGTH))
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun GameplayPage(server: ServerConfig, state: AppState, running: Boolean, save: (ServerConfig) -> Boolean, onBack: () -> Unit, modifier: Modifier) {
    var difficulty by remember(server.id) { mutableStateOf(server.world.difficulty) }
    var failed by remember { mutableStateOf(false) }
    SettingsSubPage(
        stringResource(Res.string.ss_row_gameplay),
        onBack,
        failed,
        onSave = { failed = !save(server.copy(world = server.world.copy(difficulty = difficulty))) },
        modifier,
        extra = { if (state.platform.worldSnapshotsSupported) WorldSnapshotsSection(server, state, running) },
    ) {
        PageHeading(stringResource(Res.string.difficulty_label))
        ChoiceGroup(WorldDifficulty.entries, difficulty, { stringResource(it.label()) }) { difficulty = it }
        Text(
            stringResource(Res.string.sset_difficulty_is_set_when_the_world),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        NextStartHint()
    }
}

/** World backups: back up now, restore (server stopped) and delete; pre-start backups are listed too. */
@Composable
private fun WorldSnapshotsSection(server: ServerConfig, state: AppState, running: Boolean) {
    val strSsetBackupSaved = stringResource(Res.string.sset_backup_saved)
    val strSsetBackupDeleted = stringResource(Res.string.sset_backup_deleted)
    val strSsetWorldRestored = stringResource(Res.string.sset_world_restored)
    var tick by remember { mutableIntStateOf(0) }
    val snapshots = remember(server, tick, state.filesRevision) { state.platform.listWorldSnapshots(server) }
    var message by remember { mutableStateOf<String?>(null) }
    var restoreTarget by remember { mutableStateOf<WorldSnapshotInfo?>(null) }
    var now by remember { mutableStateOf(nowMs()) }
    LaunchedEffect(tick) { now = nowMs() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Backup, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    PageHeading(stringResource(Res.string.sset_world_backups))
                    Text(
                        stringResource(Res.string.sset_copies_of_this_world_s_files, AUTO_SNAPSHOTS_KEPT),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    if (running) state.send("save")
                    message = state.platform.createWorldSnapshot(server, automatic = false) ?: strSsetBackupSaved
                    tick++
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Backup, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.sset_back_up_world_now))
            }
            if (running) {
                Text(
                    stringResource(Res.string.sset_the_server_is_running_it_saves),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            if (snapshots.isEmpty()) {
                Text(stringResource(Res.string.sset_no_backups_yet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            snapshots.forEach { snap ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ago(now - snap.createdAtMs), fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(
                                Res.string.sset_backup_line,
                                if (snap.automatic) stringResource(Res.string.sset_backup_pre_start) else stringResource(Res.string.sset_backup_manual),
                                sizeLabel(snap.sizeBytes),
                                snap.fileCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { restoreTarget = snap }, enabled = !running) {
                        Icon(Icons.Outlined.Restore, contentDescription = stringResource(Res.string.sset_restore))
                    }
                    IconButton(onClick = {
                        message = state.platform.deleteWorldSnapshot(server, snap.id) ?: strSsetBackupDeleted
                        tick++
                    }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(Res.string.files_action_delete), tint = DangerRed)
                    }
                }
            }
        }
    }

    restoreTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text(stringResource(Res.string.sset_restore_this_backup)) },
            text = { Text(stringResource(Res.string.sset_the_world_from_replaces_the_current, ago(now - target.createdAtMs))) },
            confirmButton = {
                Button(onClick = {
                    message = state.platform.restoreWorldSnapshot(server, target.id) ?: strSsetWorldRestored
                    restoreTarget = null
                    tick++
                }) { Text(stringResource(Res.string.sset_restore)) }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

private fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

@Composable
private fun ago(ms: Long): String {
    val min = (ms / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> stringResource(Res.string.sset_ago_just_now)
        min < 60 -> stringResource(Res.string.sset_ago_min, min)
        min < 24 * 60 -> stringResource(Res.string.sset_ago_hours_min, min / 60, min % 60)
        else -> stringResource(Res.string.sset_ago_days, min / (24 * 60))
    }
}

@Composable
private fun WorldPage(server: ServerConfig, state: AppState, save: (ServerConfig) -> Boolean, onBack: () -> Unit, modifier: Modifier) {
    val worldFiles = remember(server.id, state.filesRevision) { state.platform.listWorldFiles(server) }
    val savedChoice = server.world.selectedWorldFile
    val savedChoiceExists = savedChoice == null || worldFiles.any { it.baseName == savedChoice }
    var selectedWorld by remember(server.id) { mutableStateOf(savedChoice?.takeIf { savedChoiceExists }) }
    var worldName by remember(server.id) { mutableStateOf(server.world.worldName) }
    var worldSize by remember(server.id) { mutableStateOf(server.world.worldSize) }
    var seed by remember(server.id) { mutableStateOf(server.world.seed) }
    var showErrors by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var transferBusy by remember { mutableStateOf(false) }
    var transferStatus by remember { mutableStateOf<String?>(null) }
    var transferIsError by remember { mutableStateOf(false) }

    val draftServer = server.copy(
        world = server.world.copy(
            worldName = worldName.trim().ifEmpty { server.world.worldName },
            selectedWorldFile = selectedWorld,
        ),
    )
    val activeWorldBase = TerrariaServerConfigText.worldFileName(draftServer)
    val canExportActive = worldFiles.any { it.baseName == activeWorldBase }

    val nameIssue = ServerConfigValidator.validateWorldName(worldName)
    val seedIssue = ServerConfigValidator.validateSeed(seed)
    SettingsSubPage(stringResource(Res.string.dashboard_world), onBack, failed, onSave = {
        if (nameIssue != null || seedIssue != null) {
            showErrors = true
        } else {
            failed = !save(
                server.copy(
                    world = server.world.copy(
                        worldName = worldName.trim(),
                        worldSize = worldSize,
                        seed = seed.trim(),
                        selectedWorldFile = selectedWorld,
                    ),
                ),
            )
        }
    }, modifier) {
        if (state.platform.worldTransferSupported) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.world_transfer_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(Res.string.world_transfer_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                transferBusy = true
                                transferStatus = null
                                transferIsError = false
                                state.platform.importWorld(server) { baseName, err ->
                                    transferBusy = false
                                    state.filesRevision++
                                    if (err != null) {
                                        transferIsError = true
                                        transferStatus = err
                                    } else if (baseName != null) {
                                        selectedWorld = baseName
                                        save(server.copy(world = server.world.copy(selectedWorldFile = baseName)))
                                        transferIsError = false
                                        transferStatus = resString(Res.string.world_transfer_imported_ready, baseName)
                                    }
                                }
                            },
                            enabled = !transferBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.UploadFile, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            FitText(stringResource(Res.string.world_transfer_import))
                        }
                        OutlinedButton(
                            onClick = {
                                transferBusy = true
                                transferStatus = null
                                transferIsError = false
                                state.platform.exportWorld(server, activeWorldBase) { err ->
                                    transferBusy = false
                                    if (err != null) {
                                        transferIsError = true
                                        transferStatus = err
                                    } else {
                                        transferIsError = false
                                        transferStatus = resString(Res.string.files_export_done)
                                    }
                                }
                            },
                            enabled = !transferBusy && canExportActive,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            FitText(stringResource(Res.string.world_transfer_export))
                        }
                    }
                    transferStatus?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (transferIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        if (WorldFileChoice.shouldOfferChoice(worldFiles, draftServer)) {
            WorldFilePicker(
                worlds = WorldFileChoice.selectable(worldFiles),
                defaultBaseName = TerrariaServerConfigText.defaultWorldFileName(draftServer),
                selected = selectedWorld,
                missingChoice = savedChoice?.takeIf { !savedChoiceExists },
                onSelected = { selectedWorld = it },
                onExportWorld = if (state.platform.worldTransferSupported) {
                    { world ->
                        transferBusy = true
                        transferStatus = null
                        transferIsError = false
                        state.platform.exportWorld(server, world.baseName) { err ->
                            transferBusy = false
                            if (err != null) {
                                transferIsError = true
                                transferStatus = err
                            } else {
                                transferIsError = false
                                transferStatus = resString(Res.string.files_export_done)
                            }
                        }
                    }
                } else null,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        OutlinedTextField(
            value = worldName,
            onValueChange = { worldName = it; showErrors = false },
            label = { FitText(stringResource(Res.string.field_world_name)) },
            singleLine = true,
            isError = showErrors && nameIssue != null,
            supportingText = {
                if (showErrors && nameIssue != null) FieldError(issueMessage(nameIssue))
                else Text(stringResource(Res.string.sset_a_new_name_starts_a_new))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        PageHeading(stringResource(Res.string.world_size_label))
        ChoiceGroup(WorldSize.entries, worldSize, { stringResource(it.label()) }) { worldSize = it }
        OutlinedTextField(
            value = seed,
            onValueChange = { seed = it; showErrors = false },
            label = { FitText(stringResource(Res.string.field_seed)) },
            singleLine = true,
            isError = showErrors && seedIssue != null,
            supportingText = {
                if (showErrors && seedIssue != null) FieldError(issueMessage(seedIssue))
                else Text(stringResource(Res.string.sset_empty_for_a_random_seed_size))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        NextStartHint()
    }
}

/**
 * "World to load": shown when 2+ worlds exist, a world choice is saved, or an imported `.wld`
 * has a different file name than the default world name.
 */
@Composable
private fun WorldFilePicker(
    worlds: List<WorldFileInfo>,
    defaultBaseName: String,
    selected: String?,
    missingChoice: String?,
    onSelected: (String?) -> Unit,
    onExportWorld: ((WorldFileInfo) -> Unit)? = null,
) {
    val now = remember { nowMs() }
    PageHeading(stringResource(Res.string.world_pick_title))
    Text(stringResource(Res.string.world_pick_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (missingChoice != null) {
        Text(
            stringResource(Res.string.world_pick_missing, missingChoice, defaultBaseName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WorldFileOption(
            title = stringResource(Res.string.world_pick_default, defaultBaseName),
            details = null,
            selected = selected == null,
            onClick = { onSelected(null) },
            onExport = null,
        )
        worlds.forEach { world ->
            val twldSuffix = if (world.hasTwld) " · + .twld" else ""
            WorldFileOption(
                title = world.fileName,
                details = stringResource(Res.string.world_pick_details, sizeLabel(world.sizeBytes), ago(now - world.lastModifiedMs)) + twldSuffix,
                selected = selected == world.baseName,
                onClick = { onSelected(world.baseName) },
                onExport = onExportWorld?.let { cb -> { cb(world) } },
            )
        }
    }
}

@Composable
private fun WorldFileOption(title: String, details: String?, selected: Boolean, onClick: () -> Unit, onExport: (() -> Unit)? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                details?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onExport != null) {
                IconButton(onClick = onExport) {
                    Icon(Icons.Outlined.Download, contentDescription = stringResource(Res.string.world_transfer_export), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ModsPage(server: ServerConfig, state: AppState, onOpenFiles: () -> Unit, onBack: () -> Unit, modifier: Modifier) {
    val counts = remember(server, state.filesRevision) { modCounts(state, server) }
    SettingsSubPage(stringResource(Res.string.nav_mods), onBack, saveFailed = false, onSave = null, modifier = modifier) {
        Text(
            stringResource(Res.string.sset_installed_enabled, counts.first, counts.second),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(Res.string.sset_mods_are_tmod_files_in_this),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onOpenFiles, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Folder, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.sset_open_the_mods_folder))
        }
    }
}

@Composable
private fun SoftwarePage(server: ServerConfig, state: AppState, onBack: () -> Unit, modifier: Modifier) {
    val isTml = server.software == ServerSoftware.TMODLOADER
    SettingsSubPage(stringResource(Res.string.review_software), onBack, saveFailed = false, onSave = null, modifier = modifier) {
        ReadOnlyRow(Icons.Outlined.Extension, stringResource(Res.string.software_section), if (isTml) "tModLoader" else stringResource(Res.string.sset_terraria_vanilla), stringResource(Res.string.software_read_only_hint))
        ReadOnlyRow(
            Icons.Outlined.Info,
            stringResource(Res.string.version_setting_label),
            if (isTml) stringResource(Res.string.sset_latest_installed_tmodloader) else server.version ?: stringResource(Res.string.version_not_selected),
            stringResource(Res.string.version_read_only_hint),
        )
        val installed = state.isInstalled(installKey(server))
        ReadOnlyRow(
            if (installed) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            stringResource(Res.string.installations_detail_installed_at),
            if (installed) stringResource(Res.string.sset_yes) else stringResource(Res.string.sset_not_yet),
            if (installed) stringResource(Res.string.sset_reinstall_from_settings_installations) else stringResource(Res.string.sset_install_it_from_settings_installations_before),
        )
        ReadOnlyRow(
            Icons.Outlined.Memory,
            stringResource(Res.string.recommendation_runtime),
            if (isTml) (if (state.platform.singleSessionTml) stringResource(Res.string.sset_net_on_mono_no_jit, ServerSettingsLayout.dotnetMajor(server.dotnetRuntime)) else stringResource(Res.string.sset_native_net_8_adaptive_gc)) else (if (state.platform.singleSessionTml) stringResource(Res.string.sset_mono_inside_the_app) else stringResource(Res.string.sset_native_dedicated_binary)),
            stringResource(Res.string.sset_runs_inside_the_app_on_nothing, state.platform.displayName),
        )
        val singleSession = isTml && state.platform.singleSessionTml
        ReadOnlyRow(Icons.Outlined.Terminal, stringResource(Res.string.sset_started), if (singleSession) stringResource(Res.string.sset_once_per_app_session) else stringResource(Res.string.sset_any_number_of_times), if (singleSession) stringResource(Res.string.sset_to_start_tmodloader_again_close_the) else stringResource(Res.string.sset_runs_in_its_own_native_os))
        if (!installed) {
            OutlinedButton(onClick = { installKey(server)?.let { state.install(it) } }, enabled = installKey(server) !in state.installing, modifier = Modifier.fillMaxWidth()) {
                Text(if (installKey(server) in state.installing) stringResource(Res.string.linux_setup_installing) else stringResource(Res.string.sset_install_now))
            }
        }
    }
}

@Composable
private fun ReadOnlyRow(icon: ImageVector, label: String, value: String, hint: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(modifier = Modifier.size(40.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PerformancePage(server: ServerConfig, state: AppState, save: (ServerConfig) -> Boolean, onBack: () -> Unit, modifier: Modifier) {
    val isTml = server.software == ServerSoftware.TMODLOADER
    val singleSession = isTml && state.platform.singleSessionTml
    var memory by remember(server.id) { mutableStateOf((server.memoryLimitMb ?: DEFAULT_MEMORY_MB).toFloat()) }
    var autoRestart by remember(server.id) { mutableStateOf(server.automation.autoRestartOnCrash) }
    var autoSnapshot by remember(server.id) { mutableStateOf(server.automation.autoSnapshotOnStart) }
    var worldGenRestart by remember(server.id) { mutableStateOf(server.automation.restartAfterFirstWorldGen) }
    var antiCheat by remember(server.id) { mutableStateOf(server.automation.antiCheat) }
    var autoSave by remember(server.id) { mutableStateOf(ServerAutomationConfig.normalizeAutoSaveMinutes(server.automation.autoSaveIntervalMinutes)) }
    var failed by remember { mutableStateOf(false) }
    SettingsSubPage(stringResource(Res.string.ss_row_performance), onBack, failed, onSave = {
        failed = !save(
            server.copy(
                memoryLimitMb = if (state.platform.memoryAllocationSupported) snapMemory(memory, state.platform.maxMemoryMb) else server.memoryLimitMb,
                automation = server.automation.copy(
                    autoRestartOnCrash = autoRestart,
                    autoSaveIntervalMinutes = autoSave,
                    autoSnapshotOnStart = autoSnapshot,
                    restartAfterFirstWorldGen = worldGenRestart,
                    antiCheat = antiCheat,
                ),
            ),
        )
    }, modifier) {
        if (state.platform.memoryAllocationSupported) {
            PageHeading(stringResource(Res.string.ram_allocation_title))
            MemorySlider(value = memory, onChange = { memory = it }, maxMemoryMb = state.platform.maxMemoryMb, singleSessionTml = state.platform.singleSessionTml)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
        PageHeading(stringResource(Res.string.sset_reliability_automation))
        ToggleRow(
            stringResource(Res.string.sset_auto_restart_on_crash_watchdog),
            if (singleSession) stringResource(Res.string.sset_restarts_after_unexpected_crashes_max_3) else stringResource(Res.string.sset_restarts_after_unexpected_crashes_max_3_2),
            autoRestart,
        ) { autoRestart = it }
        if (state.platform.worldSnapshotsSupported) {
            ToggleRow(stringResource(Res.string.sset_pre_start_world_backup), stringResource(Res.string.sset_backs_up_the_world_files_before, AUTO_SNAPSHOTS_KEPT), autoSnapshot) { autoSnapshot = it }
        }
        ToggleRow(
            stringResource(Res.string.sset_clean_restart_after_first_worldgen),
            if (singleSession) stringResource(Res.string.sset_not_available_for_tmodloader_on_iphone) else stringResource(Res.string.sset_when_a_brand_new_world_is),
            worldGenRestart && !singleSession,
            enabled = !singleSession,
        ) { worldGenRestart = it }
        ToggleRow(
            stringResource(Res.string.otab_anti_cheat),
            stringResource(Res.string.sset_terraria_s_built_in_cheat_checks),
            antiCheat,
        ) { antiCheat = it }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(Res.string.sset_periodic_auto_save), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(Res.string.sset_sends_save_to_the_console_automatically), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ServerAutomationConfig.AUTO_SAVE_OPTIONS.forEach { mins ->
                    FilterChip(selected = autoSave == mins, onClick = { autoSave = mins }, label = { FitText(if (mins == 0) stringResource(Res.string.sset_off) else "${mins}m") })
                }
            }
        }
        NextStartHint()
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun NetworkPage(server: ServerConfig, state: AppState, save: (ServerConfig) -> Boolean, onBack: () -> Unit, modifier: Modifier) {
    val publicIpAvailable = state.platform.publicIpSupported
    var maxPlayersText by remember(server.id) { mutableStateOf(server.world.maxPlayers.toString()) }
    var portText by remember(server.id) { mutableStateOf(server.world.port.toString()) }
    var password by remember(server.id) { mutableStateOf(server.password) }
    var motd by remember(server.id) { mutableStateOf(server.motd) }
    var passwordVisible by remember { mutableStateOf(false) }
    var publicIpEnabled by remember(server.id) { mutableStateOf(server.publicIp.enabled && publicIpAvailable) }
    var showErrors by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    val maxPlayers = PortInput.parse(maxPlayersText)
    val maxPlayersIssue = if (maxPlayers == null) ValidationIssue.MAX_PLAYERS_OUT_OF_RANGE else ServerConfigValidator.validateMaxPlayers(maxPlayers)
    val passwordIssue = ServerConfigValidator.validatePassword(password)
    val motdIssue = ServerConfigValidator.validateMotd(motd.trim())
    val draftPublicIp = PublicIpConfig(enabled = publicIpEnabled)
    val port = PortInput.parse(portText)
    val portIssue = UnifiedPort.issue(portText, draftPublicIp)
    val range = UnifiedPort.allowedRange(draftPublicIp)
    val endpoint = if (publicIpEnabled && port != null && portIssue == null) draftPublicIp.publicEndpoint(port) else null

    SettingsSubPage(stringResource(Res.string.settings_section_network), onBack, failed, onSave = {
        if (maxPlayers == null || port == null || maxPlayersIssue != null || portIssue != null || passwordIssue != null || motdIssue != null) {
            showErrors = true
        } else {
            failed = !save(
                server.copy(
                    world = server.world.copy(maxPlayers = maxPlayers, port = port),
                    password = password,
                    motd = motd.trim(),
                    publicIp = publicIpConfig(publicIpEnabled, port),
                ),
            )
        }
    }, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Public, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                PageHeading(stringResource(Res.string.dashboard_public))
                Text(
                    if (publicIpAvailable) stringResource(Res.string.sset_friends_on_other_networks_join_through, FreeFrpRelay.LABEL)
                    else stringResource(Res.string.sset_not_available_in_this_build_the),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = publicIpEnabled,
                enabled = publicIpAvailable,
                onCheckedChange = { on ->
                    publicIpEnabled = on
                    showErrors = false
                    if (on) {
                        val fitted = UnifiedPort.fit(PortInput.parse(portText), PublicIpConfig(enabled = true))
                        portText = fitted.toString()
                    }
                },
            )
        }
        if (publicIpEnabled) {
            Text(
                stringResource(Res.string.sset_relay_the_relay_client_runs_inside, FreeFrpRelay.LABEL, FreeFrpRelay.HOST, FreeFrpRelay.CONTROL_PORT),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = portText,
            onValueChange = { portText = it; showErrors = false },
            label = { FitText(stringResource(Res.string.port_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            trailingIcon = if (publicIpEnabled) {
                {
                    IconButton(onClick = { portText = PublicIpPorts.pickNonRoundPort(FreeFrpRelay.PORT_RANGE).toString(); showErrors = false }) {
                        Icon(Icons.Outlined.Casino, contentDescription = stringResource(Res.string.sset_random_port))
                    }
                }
            } else null,
            isError = showErrors && portIssue != null,
            supportingText = {
                when {
                    showErrors && portIssue == ValidationIssue.FRP_PORT_OUTSIDE_RELAY_RANGE ->
                        FieldError(stringResource(Res.string.sset_with_public_ip_on_use_a, range.first, range.last.toString()))
                    showErrors && portIssue != null -> FieldError(issueMessage(portIssue))
                    publicIpEnabled -> Text(stringResource(Res.string.sset_players_and_the_relay_use_this, range.first, range.last.toString()))
                    else -> Text(stringResource(Res.string.sset_players_on_the_same_wi_fi))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (publicIpEnabled) {
            OutlinedButton(
                onClick = {
                    testing = true
                    probe = null
                    state.platform.testRelay { ok, msg ->
                        testing = false
                        probe = ok to msg
                    }
                },
                enabled = !testing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.sset_testing, FreeFrpRelay.LABEL))
                } else {
                    Icon(Icons.Outlined.Lan, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.wizard_test_relay_connection))
                }
            }
            probe?.let { (ok, msg) ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (ok) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (endpoint != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (copied) stringResource(Res.string.files_copied) else stringResource(Res.string.sset_friends_join_at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(endpoint, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(endpoint))
                            copied = true
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(Res.string.files_copy), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
                if (password.isEmpty()) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.WarningAmber, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(Res.string.sset_anyone_with_can_join_set_a, endpoint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                stringResource(Res.string.sset_terraria_traffic_through_the_relay_is),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
        OutlinedTextField(
            value = maxPlayersText,
            onValueChange = { maxPlayersText = it; showErrors = false },
            label = { FitText(stringResource(Res.string.max_players_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = showErrors && maxPlayersIssue != null,
            supportingText = if (showErrors && maxPlayersIssue != null) { { FieldError(issueMessage(maxPlayersIssue)) } } else null,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; showErrors = false },
            label = { FitText(stringResource(Res.string.sset_server_password)) },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (passwordVisible) stringResource(Res.string.ss_password_hide) else stringResource(Res.string.ss_password_show),
                    )
                }
            },
            isError = showErrors && passwordIssue != null,
            supportingText = {
                if (showErrors && passwordIssue != null) FieldError(issueMessage(passwordIssue))
                else Text(stringResource(Res.string.sset_empty_means_anyone_can_join))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = motd,
            onValueChange = { motd = it; showErrors = false },
            label = { FitText(stringResource(Res.string.sset_message_of_the_day)) },
            singleLine = true,
            isError = showErrors && motdIssue != null,
            supportingText = {
                if (showErrors && motdIssue != null) FieldError(issueMessage(motdIssue))
                else Text(stringResource(Res.string.sset_shown_to_players_when_they_join))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        NextStartHint()
    }
}
