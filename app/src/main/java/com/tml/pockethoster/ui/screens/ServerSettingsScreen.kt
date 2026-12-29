package com.tml.pockethoster.ui.screens

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.material3.RadioButton
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.domain.WorldFileChoice
import com.tml.pockethoster.domain.WorldFileInfo
import java.io.File
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.tml.pockethoster.ui.components.FitText
import com.tml.pockethoster.ui.components.ToolHeading
import com.tml.pockethoster.ui.components.ToolBadge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.sp
import com.tml.pockethoster.data.ModRepository
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.data.WorldSnapshotMeta
import com.tml.pockethoster.data.UriImportSource
import com.tml.pockethoster.data.WorldSnapshotStore
import com.tml.pockethoster.data.WorldTransfer
import com.tml.pockethoster.provider.ServerDocumentsProvider
import com.tml.pockethoster.domain.ServerAutomationConfig
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import com.tml.pockethoster.linux.FrpRelayProbe
import com.tml.pockethoster.linux.MemoryAllocation
import com.tml.pockethoster.domain.FreeFrpRelay
import com.tml.pockethoster.linux.RelayProbeResult
import com.tml.pockethoster.ui.theme.UiSectionLabel
import com.tml.pockethoster.ui.theme.UiTokens
import com.tml.pockethoster.domain.PublicIpConfig
import com.tml.pockethoster.domain.PublicIpPorts
import com.tml.pockethoster.domain.PortInput
import com.tml.pockethoster.domain.UnifiedPort
import com.tml.pockethoster.install.ComponentId
import com.tml.pockethoster.install.LinuxSetup
import com.tml.pockethoster.service.InstallationsController
import com.tml.pockethoster.sync.ServerSyncLink
import com.tml.pockethoster.sync.SyncStore
import com.tml.pockethoster.ui.components.RamAllocationSetting
import com.tml.pockethoster.ui.components.rememberInstallStarter
import com.tml.pockethoster.ui.components.readPhoneRam
import com.tml.pockethoster.ui.model.shortLabelRes
import com.tml.pockethoster.ui.model.ServerSettingsLayout
import com.tml.pockethoster.ui.model.SettingsGroup
import com.tml.pockethoster.ui.model.SettingsRow
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.R
import com.tml.pockethoster.ui.components.CoverSetting
import com.tml.pockethoster.ui.components.WorldCover
import com.tml.pockethoster.ui.components.rememberCover
import com.tml.pockethoster.data.ServerRepository
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerConfigValidator
import com.tml.pockethoster.domain.ServerDraft
import com.tml.pockethoster.domain.ValidationIssue
import com.tml.pockethoster.domain.WorldDifficulty
import com.tml.pockethoster.domain.WorldSize
import com.tml.pockethoster.ui.components.GridBackground
import com.tml.pockethoster.ui.components.ServerConfigEditor
import com.tml.pockethoster.domain.ServerConfigParameters
import com.tml.pockethoster.ui.model.icon
import com.tml.pockethoster.ui.model.labelRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ServerSettingsScreen(
    serverId: String,
    repository: ServerRepository,
    onServerUpdated: (ServerConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the Mods screen for this server (the Mods row's page). */
    onOpenMods: (ServerConfig) -> Unit = {},
    /** Opens Profile → Installations if user wants to inspect or install frpc there. */
    onOpenInstallations: () -> Unit = {},
    /** Opens Shared Servers (Friend Access) for account and group management. */
    onOpenCloudSync: () -> Unit = {},
    /** Opens directly on the Friend Access & Cloud Sync sub-page when true. */
    initialOpenCloudSync: Boolean = false,
    /** True when this specific server is currently starting, running, or stopping locally. */
    isServerRunningLocally: Boolean = false,
    /** Live resident memory of this server's process tree in bytes, 0 when it is not running. */
    liveRamBytes: Long = 0L,
    /** Increments whenever sync account/group state changes externally. */
    syncRefreshTick: Int = 0,
    onSyncStateChanged: () -> Unit = {},
) {
    var server by remember(serverId) { mutableStateOf<ServerConfig?>(null) }
    var loading by remember(serverId) { mutableStateOf(true) }
    var loadFailed by remember(serverId) { mutableStateOf(false) }

    LaunchedEffect(serverId, repository) {
        loading = true
        loadFailed = false
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.loadServer(serverId) }
        }
        result.onSuccess { loaded ->
            if (loaded == null) loadFailed = true else server = loaded
        }.onFailure {
            loadFailed = true
        }
        loading = false
    }

    BackHandler { onBack() }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        GridBackground(modifier = Modifier.matchParentSize())
        val loadedServer = server
        when {
            loading -> SettingsLoading(
                onBack = onBack,
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
            )

            loadedServer != null -> ServerSettingsPages(
                initial = loadedServer,
                repository = repository,
                onServerUpdated = onServerUpdated,
                onOpenMods = onOpenMods,
                onOpenInstallations = onOpenInstallations,
                onOpenCloudSync = onOpenCloudSync,
                initialOpenCloudSync = initialOpenCloudSync,
                isServerRunningLocally = isServerRunningLocally,
                liveRamBytes = liveRamBytes,
                syncRefreshTick = syncRefreshTick,
                onSyncStateChanged = onSyncStateChanged,
                onBack = onBack,
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
            )

            loadFailed -> SettingsLoadFailed(
                onBack = onBack,
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SettingsLoading(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        SettingsTopBar(
            title = stringResource(R.string.server_settings_title),
            onBack = onBack,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                )
                Text(
                    text = stringResource(R.string.settings_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsLoadFailed(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        SettingsTopBar(
            title = stringResource(R.string.server_settings_title),
            onBack = onBack,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = stringResource(R.string.settings_load_failed_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.settings_load_failed_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Button(onClick = onBack) {
                        Text(stringResource(R.string.back))
                    }
                }
            }
        }
    }
}

/** Which page of Server settings is open: the overview (null) or one row's page. */
private enum class SettingsPage { SERVER, GAMEPLAY, WORLD, MODS, SOFTWARE, PERFORMANCE, NETWORK, SERVER_CONFIG, CLOUD_SYNC }

private fun SettingsRow.page(): SettingsPage = when (this) {
    SettingsRow.GAMEPLAY -> SettingsPage.GAMEPLAY
    SettingsRow.WORLD -> SettingsPage.WORLD
    SettingsRow.MODS -> SettingsPage.MODS
    SettingsRow.SOFTWARE -> SettingsPage.SOFTWARE
    SettingsRow.PERFORMANCE -> SettingsPage.PERFORMANCE
    SettingsRow.NETWORK -> SettingsPage.NETWORK
}

private fun SettingsRow.titleRes(): Int = when (this) {
    SettingsRow.GAMEPLAY -> R.string.ss_row_gameplay
    SettingsRow.WORLD -> R.string.dashboard_world
    SettingsRow.MODS -> R.string.nav_mods
    SettingsRow.SOFTWARE -> R.string.review_software
    SettingsRow.PERFORMANCE -> R.string.ss_row_performance
    SettingsRow.NETWORK -> R.string.settings_section_network
}

private fun SettingsRow.sprite(): Int = when (this) {
    SettingsRow.GAMEPLAY -> R.drawable.pixel_craft
    SettingsRow.WORLD -> R.drawable.pixel_isle
    SettingsRow.MODS -> R.drawable.pixel_mods
    SettingsRow.SOFTWARE -> R.drawable.pixel_chest
    SettingsRow.PERFORMANCE -> R.drawable.pixel_ram
    SettingsRow.NETWORK -> R.drawable.pixel_players
}

private fun SettingsGroup.labelRes(): Int = when (this) {
    SettingsGroup.GAME -> R.string.ss_group_game
    SettingsGroup.SERVER -> R.string.ss_group_server
}

/** The draft [ServerRepository.updateServer] takes, from the saved server with some fields changed. */
private fun ServerConfig.toDraft(
    name: String = this.name,
    worldName: String = world.worldName,
    worldSize: WorldSize = world.worldSize,
    difficulty: WorldDifficulty = world.difficulty,
    seed: String = world.seed,
    maxPlayers: Int = world.maxPlayers,
    port: Int = world.port,
) = ServerDraft(
    name = name,
    software = software,
    version = version,
    worldName = worldName,
    worldSize = worldSize,
    difficulty = difficulty,
    seed = seed,
    maxPlayers = maxPlayers,
    port = port,
)

private fun readPhoneFreeBytes(context: Context): Long? = readPhoneRam(context)?.availableBytes

@Composable
private fun memoryLabel(server: ServerConfig, phoneFree: Long?, liveBytes: Long = 0L): String {
    // While the server runs, the stat shows what it is actually using right now.
    if (liveBytes > 0L) return MemoryAllocation.formatBytes(liveBytes)
    val limit = server.memoryLimitMb
    return if (limit == null) {
        stringResource(R.string.ss_memory_auto, MemoryAllocation.label(MemoryAllocation.automaticMb(phoneFree)))
    } else {
        MemoryAllocation.label(limit)
    }
}

@Composable
private fun ServerSettingsPages(
    initial: ServerConfig,
    repository: ServerRepository,
    onServerUpdated: (ServerConfig) -> Unit,
    onOpenMods: (ServerConfig) -> Unit,
    onOpenInstallations: () -> Unit,
    onOpenCloudSync: () -> Unit,
    initialOpenCloudSync: Boolean = false,
    isServerRunningLocally: Boolean = false,
    liveRamBytes: Long = 0L,
    syncRefreshTick: Int = 0,
    onSyncStateChanged: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var server by remember(initial.id) { mutableStateOf(initial) }
    var page by rememberSaveable(initial.id, initialOpenCloudSync) {
        mutableStateOf<SettingsPage?>(if (initialOpenCloudSync) SettingsPage.CLOUD_SYNC else null)
    }
    var phoneFree by remember { mutableStateOf<Long?>(null) }
    var modCounts by remember(initial.id) { mutableStateOf(0 to 0) }
    var syncLink by remember(initial.id) { mutableStateOf<ServerSyncLink?>(null) }
    LaunchedEffect(Unit) { phoneFree = withContext(Dispatchers.IO) { readPhoneFreeBytes(context) } }
    LaunchedEffect(initial.id, page, syncRefreshTick) {
        syncLink = withContext(Dispatchers.IO) { SyncStore(context.filesDir).getLinkForServer(initial.id) }
        if (server.software.supportsMods) {
            modCounts = withContext(Dispatchers.IO) {
                runCatching {
                    val mods = ModRepository(ServerRuntimePaths.modsDir(context.filesDir, server.id), ServerRuntimePaths.sharedModsLibraryDir(context.filesDir))
                    mods.listMods().size to mods.readEnabledIds().size
                }.getOrDefault(0 to 0)
            }
        }
    }

    fun saved(updated: ServerConfig) {
        server = updated
        onServerUpdated(updated)
        page = null
    }

    when (page) {
        null -> SettingsOverview(
            server = server,
            phoneFree = phoneFree,
            modCounts = modCounts,
            syncLink = syncLink,
            liveRamBytes = liveRamBytes,
            onOpen = { page = it },
            onBack = onBack,
            modifier = modifier,
        )
        SettingsPage.SERVER -> NamePage(server, repository, ::saved, onBack = { page = null }, modifier = modifier)
        SettingsPage.GAMEPLAY -> GameplayPage(server, repository, ::saved, onBack = { page = null }, modifier = modifier)
        SettingsPage.WORLD -> WorldPage(server, repository, ::saved, onBack = { page = null }, modifier = modifier)
        SettingsPage.MODS -> ModsPage(
            installed = modCounts.first,
            enabled = modCounts.second,
            onOpenMods = { onOpenMods(server) },
            onBack = { page = null },
            modifier = modifier,
        )
        SettingsPage.SOFTWARE -> SoftwarePage(server, onBack = { page = null }, modifier = modifier)
        SettingsPage.PERFORMANCE -> PerformancePage(server, repository, ::saved, onBack = { page = null }, modifier = modifier)
        SettingsPage.NETWORK -> NetworkPage(server, repository, ::saved, onOpenInstallations = onOpenInstallations, onBack = { page = null }, modifier = modifier)
        SettingsPage.SERVER_CONFIG -> ServerConfigPage(
            server = server,
            repository = repository,
            onSaved = ::saved,
            isServerRunning = isServerRunningLocally,
            onBack = { page = null },
            modifier = modifier,
        )
        SettingsPage.CLOUD_SYNC -> ServerCloudSyncPage(
            server = server,
            isServerRunningLocally = isServerRunningLocally,
            syncRefreshTick = syncRefreshTick,
            onOpenCloudSyncAccount = onOpenCloudSync,
            onSyncStateChanged = onSyncStateChanged,
            onBack = { if (initialOpenCloudSync) onBack() else page = null },
            modifier = modifier,
        )
    }
}

@Composable
private fun SettingsOverview(
    server: ServerConfig,
    phoneFree: Long?,
    modCounts: Pair<Int, Int>,
    syncLink: ServerSyncLink?,
    liveRamBytes: Long,
    onOpen: (SettingsPage) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        SettingsTopBar(title = stringResource(R.string.server_settings_title), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ServerHeaderCard(
                server = server,
                memory = memoryLabel(server, phoneFree, liveRamBytes),
                memoryIsLive = liveRamBytes > 0L,
                onClick = { onOpen(SettingsPage.SERVER) },
            )
            val context = LocalContext.current
            CoverSetting(rememberCover(server.id)) { WorldCover.save(context, server.id, it) }
            ServerSettingsLayout.sections(server.software).forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UiSectionLabel(title = stringResource(section.group.labelRes()))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column {
                            section.rows.forEachIndexed { index, row ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 64.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                    )
                                }
                                SettingsNavRow(
                                    icon = row.sprite(),
                                    title = stringResource(row.titleRes()),
                                    summary = rowSummary(row, server, phoneFree, modCounts),
                                    onClick = { onOpen(row.page()) },
                                )
                            }
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UiSectionLabel(title = stringResource(R.string.ss_advanced))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    val customCount = server.customConfig.size
                    SettingsNavRow(
                        icon = R.drawable.pixel_book,
                        title = stringResource(R.string.ss_server_config),
                        summary = when (customCount) {
                            0 -> stringResource(R.string.ss_language_journey_powers_priority_and_more)
                            1 -> stringResource(R.string.ss_t_1_custom_parameter)
                            else -> stringResource(R.string.ss_custom_parameters, customCount)
                        },
                        onClick = { onOpen(SettingsPage.SERVER_CONFIG) },
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UiSectionLabel(title = stringResource(R.string.ss_friend_access_cloud_sync))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    SettingsNavRow(
                        icon = R.drawable.pixel_cloud,
                        title = stringResource(R.string.ss_shared_hosting_sync),
                        summary = syncLink?.let {
                            val interval = if (it.syncIntervalMinutes == 0) stringResource(R.string.ss_backup_on_stop) else stringResource(R.string.ss_auto_backup_m, it.syncIntervalMinutes)
                            stringResource(R.string.ss_shared_as_v, it.groupName, it.localWorldRevision, interval)
                        } ?: stringResource(R.string.ss_share_this_server_with_friends),
                        onClick = { onOpen(SettingsPage.CLOUD_SYNC) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun rowSummary(row: SettingsRow, server: ServerConfig, phoneFree: Long?, modCounts: Pair<Int, Int>): String =
    when (row) {
        SettingsRow.GAMEPLAY -> stringResource(server.world.difficulty.labelRes())
        SettingsRow.WORLD -> server.world.selectedWorldFile?.let { stringResource(R.string.world_pick_summary, it) } ?: stringResource(
            R.string.ss_world_summary,
            stringResource(server.world.worldSize.labelRes()),
            if (server.world.seed.isBlank()) {
                stringResource(R.string.ss_seed_random)
            } else {
                stringResource(R.string.ss_seed_value, server.world.seed)
            },
        )
        SettingsRow.MODS -> stringResource(R.string.ss_mods_summary, modCounts.first, modCounts.second)
        SettingsRow.SOFTWARE -> stringResource(
            R.string.ss_software_summary,
            listOfNotNull(stringResource(server.software.shortLabelRes()), server.version).joinToString(" "),
            ServerSettingsLayout.dotnetMajor(server.dotnetRuntime),
            server.linuxEnvironment?.let { stringResource(it.labelRes()) } ?: stringResource(R.string.ss_linux_unknown),
        )
        SettingsRow.PERFORMANCE -> server.memoryLimitMb?.let {
            stringResource(R.string.ss_performance_fixed, MemoryAllocation.label(it))
        } ?: stringResource(
            R.string.ss_performance_auto,
            MemoryAllocation.label(MemoryAllocation.automaticMb(phoneFree)),
        )
        SettingsRow.NETWORK -> {
            val endpoint = server.publicIp.takeIf { it.enabled }?.publicEndpoint(server.world.port)
            val passwordLabel = stringResource(if (server.password.isEmpty()) R.string.ss_password_off else R.string.ss_password_on)
            if (endpoint != null) {
                stringResource(R.string.ss_network_summary_public, server.world.port, endpoint, passwordLabel)
            } else {
                stringResource(R.string.ss_network_summary, server.world.port, server.world.maxPlayers, passwordLabel)
            }
        }
    }

@Composable
private fun ServerHeaderCard(server: ServerConfig, memory: String, memoryIsLive: Boolean = false, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(UiTokens.CardRadius),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolBadge(R.drawable.pixel_servers)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    FitText(
                        text = server.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FitText(
                        text = listOfNotNull(stringResource(server.software.shortLabelRes()), server.version).joinToString(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.ss_open_page, stringResource(R.string.ss_page_server)),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                HeaderStat(stringResource(R.string.ss_stat_version), server.version ?: stringResource(R.string.version_not_selected), Modifier.weight(1f))
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                HeaderStat(stringResource(if (memoryIsLive) R.string.ss_stat_memory_live else R.string.ss_stat_memory), memory, Modifier.weight(1f))
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                HeaderStat(stringResource(R.string.ss_stat_max_players), server.world.maxPlayers.toString(), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HeaderStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        FitText(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        FitText(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsNavRow(icon: Int, title: String, summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolBadge(icon)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FitText(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A row's page: back arrow + title, its settings in one card, and Save at the bottom when the
 * page edits something ([onSave] null for a read-only page).
 */
@Composable
private fun SettingsSubPage(
    title: String,
    onBack: () -> Unit,
    saving: Boolean,
    saveFailed: Boolean,
    onSave: (() -> Unit)?,
    modifier: Modifier = Modifier,
    dirty: Boolean = false,
    content: @Composable () -> Unit,
) {
    val leave = guardedServerExit(dirty, saving, onBack)
    Column(
        modifier = modifier
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        SettingsTopBar(title = title, onBack = leave, backEnabled = !saving)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(UiTokens.CardRadius),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) { content() }
            }
            if (saveFailed) SaveFailedNotice()
        }
        if (onSave != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = UiTokens.ScreenPadding, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = leave,
                    enabled = !saving,
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = onSave,
                    enabled = !saving,
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    modifier = Modifier.weight(1f),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.saving_changes))
                    } else {
                        Text(stringResource(R.string.save_changes))
                    }
                }
            }
        }
    }
}

@Composable
private fun SaveFailedNotice() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = stringResource(R.string.edit_failed_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = stringResource(R.string.edit_failed_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

/** Saving state shared by the editable pages: runs [block] off the main thread. */
private class PageSaver(private val scope: CoroutineScope, private val onSaved: (ServerConfig) -> Unit) {
    var saving by mutableStateOf(false)
    var failed by mutableStateOf(false)

    fun save(block: () -> ServerConfig) {
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            saving = false
            result.onSuccess(onSaved).onFailure { failed = true }
        }
    }
}

@Composable
private fun rememberPageSaver(onSaved: (ServerConfig) -> Unit): PageSaver {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onSaved)
    return remember(scope) { PageSaver(scope) { latest(it) } }
}

@Composable
private fun NextStartHint() {
    Text(
        text = stringResource(R.string.ss_applies_next_start),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun NamePage(
    server: ServerConfig,
    repository: ServerRepository,
    onSaved: (ServerConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saver = rememberPageSaver(onSaved)
    var name by rememberSaveable(server.id) { mutableStateOf(server.name) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    val nameIssue = ServerConfigValidator.validateName(name)
    SettingsSubPage(
        title = stringResource(R.string.ss_page_server),
        onBack = onBack,
        saving = saver.saving,
        dirty = name != server.name,
        saveFailed = saver.failed,
        onSave = {
            if (nameIssue != null) {
                showErrors = true
            } else {
                saver.save { repository.updateServer(server.id, server.toDraft(name = name)) }
            }
        },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                showErrors = false
            },
            label = { FitText(stringResource(R.string.field_server_name)) },
            singleLine = true,
            enabled = !saver.saving,
            isError = showErrors && nameIssue != null,
            supportingText = if (showErrors && nameIssue != null) {
                { ValidationMessage(issueMessage(nameIssue)) }
            } else {
                { Text(stringResource(R.string.name_length_hint, ServerConfigValidator.MAX_NAME_LENGTH)) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun GameplayPage(
    server: ServerConfig,
    repository: ServerRepository,
    onSaved: (ServerConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saver = rememberPageSaver(onSaved)
    var difficulty by rememberSaveable(server.id) { mutableStateOf(server.world.difficulty) }
    SettingsSubPage(
        title = stringResource(R.string.ss_row_gameplay),
        onBack = onBack,
        saving = saver.saving,
        dirty = difficulty != server.world.difficulty,
        saveFailed = saver.failed,
        onSave = { saver.save { repository.updateServer(server.id, server.toDraft(difficulty = difficulty)) } },
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.difficulty_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        SettingsChoiceGroup(
            options = WorldDifficulty.entries,
            selected = difficulty,
            labelRes = { it.labelRes() },
            onSelected = { difficulty = it },
            enabled = !saver.saving,
        )
        NextStartHint()
        WorldSnapshotsSection(server = server)
    }
}

@Composable
private fun WorldSnapshotsSection(server: ServerConfig) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(server.id) {
        WorldSnapshotStore(ServerRuntimePaths.worldSnapshotsDir(context.filesDir, server.id))
    }
    val worldsDir = remember(server.id) { ServerRuntimePaths.worldsDir(context.filesDir, server.id) }
    val worldFileName = remember(server.world.worldName, server.world.selectedWorldFile) { TerrariaServerConfigGenerator.worldFileName(server) }

    var snapshots by remember(server.id) { mutableStateOf<List<WorldSnapshotMeta>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var restoreTarget by remember { mutableStateOf<WorldSnapshotMeta?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    LaunchedEffect(server.id, refreshTick) {
        snapshots = withContext(Dispatchers.IO) { store.listSnapshots() }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(UiTokens.CardRadius),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Backup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ss_world_snapshots, snapshots.size, WorldSnapshotStore.MAX_SNAPSHOTS_PER_SERVER),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.ss_rolling_wld_twld_backups_stored_safely),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = {
                    busy = true
                    statusMessage = null
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching { store.takeSnapshot(worldsDir, worldFileName, reason = context.getString(R.string.sset_backup_manual)) }
                        }
                        busy = false
                        statusMessage = res.fold(
                            onSuccess = { snap ->
                                if (snap != null) {
                                    context.getString(R.string.ss_saved_snapshot, MemoryAllocation.formatBytes(snap.sizeBytes))
                                } else {
                                    context.getString(R.string.ss_no_world_file_found_yet_for, worldFileName)
                                }
                            },
                            onFailure = { err -> context.getString(R.string.console_snapshot_failed, err.message) },
                        )
                        refreshTick++
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (busy) stringResource(R.string.files_progress) else stringResource(R.string.ss_take_snapshot_now))
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (snapshots.isEmpty()) {
                Text(
                    text = stringResource(R.string.ss_no_snapshots_yet_pre_start_snapshots),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                snapshots.forEach { snap ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${snap.formatTimestamp()} · ${snap.reason}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val extNote = if (snap.includesTwld) stringResource(R.string.ss_wld_twld) else ".wld"
                                Text(
                                    text = "${snap.worldFileName} · $extNote · ${MemoryAllocation.formatBytes(snap.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { restoreTarget = snap },
                                enabled = !busy,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Restore,
                                    contentDescription = stringResource(R.string.ss_restore_snapshot),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        withContext(Dispatchers.IO) { store.deleteSnapshot(snap.id) }
                                        busy = false
                                        statusMessage = context.getString(R.string.ss_deleted_snapshot, snap.formatTimestamp())
                                        refreshTick++
                                    }
                                },
                                enabled = !busy,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.ss_delete_snapshot),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    restoreTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text(stringResource(R.string.ss_restore_world_snapshot)) },
            text = {
                Text(
                    stringResource(R.string.ss_replace_with_the_snapshot_from, target.worldFileName, target.formatTimestamp(), target.reason),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        restoreTarget = null
                        busy = true
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                runCatching { store.restoreSnapshot(target.id, worldsDir) }
                            }
                            busy = false
                            statusMessage = res.fold(
                                onSuccess = { files -> context.getString(R.string.ss_restored_files, files.joinToString(", ")) },
                                onFailure = { err -> context.getString(R.string.ss_restore_failed, err.message) },
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.mods_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = { restoreTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun WorldPage(
    server: ServerConfig,
    repository: ServerRepository,
    onSaved: (ServerConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saver = rememberPageSaver(onSaved)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val worldsDir = remember(server.id) { ServerRuntimePaths.worldsDir(context.filesDir, server.id) }
    var worldsRefreshTick by remember(server.id) { mutableIntStateOf(0) }
    val worldFiles = remember(server.id, worldsRefreshTick) { listWorldFiles(worldsDir) }
    val savedChoice = server.world.selectedWorldFile
    val savedChoiceExists = savedChoice == null || worldFiles.any { it.baseName == savedChoice }
    val initialChoice = savedChoice?.takeIf { savedChoiceExists }
    var selectedWorld by rememberSaveable(server.id) { mutableStateOf(initialChoice) }
    var worldName by rememberSaveable(server.id) { mutableStateOf(server.world.worldName) }
    var worldSize by rememberSaveable(server.id) { mutableStateOf(server.world.worldSize) }
    var seed by rememberSaveable(server.id) { mutableStateOf(server.world.seed) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var transferBusy by remember { mutableStateOf(false) }
    var transferStatus by remember { mutableStateOf<String?>(null) }
    var transferIsError by remember { mutableStateOf(false) }
    var pendingExportBase by remember { mutableStateOf<String?>(null) }
    var pendingExportAsZip by remember { mutableStateOf(true) }

    val draftServer = server.copy(
        world = server.world.copy(
            worldName = worldName.trim().ifEmpty { server.world.worldName },
            selectedWorldFile = selectedWorld,
        ),
    )
    val activeWorldBase = TerrariaServerConfigText.worldFileName(draftServer)
    val activeWorldFile = File(worldsDir, "$activeWorldBase.wld")
    val canExportActive = activeWorldFile.isFile && activeWorldFile.length() > 0L

    val importWorldLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        transferBusy = true
        transferStatus = null
        transferIsError = false
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val sources = uris.map { UriImportSource(context.contentResolver, it) }
                    val outcome = WorldTransfer.importWorldSources(worldsDir, sources)
                    val updatedServer = outcome.primaryWorldBaseName?.let { base ->
                        repository.setSelectedWorld(server.id, base)
                    }
                    runCatching { ServerDocumentsProvider.notifyAll(context) }
                    outcome to updatedServer
                }
            }
            transferBusy = false
            worldsRefreshTick++
            result.onSuccess { (outcome, updated) ->
                val primary = outcome.primaryWorldBaseName
                if (primary != null) {
                    selectedWorld = primary
                    updated?.let(onSaved)
                    transferIsError = false
                    transferStatus = if (outcome.includesTwld) {
                        context.getString(R.string.world_transfer_imported_modded, primary)
                    } else {
                        context.getString(R.string.world_transfer_imported_ready, primary)
                    }
                } else if (outcome.missingMatchingWld) {
                    transferIsError = true
                    transferStatus = context.getString(R.string.world_transfer_twld_only_warning)
                } else {
                    transferIsError = false
                    transferStatus = context.getString(R.string.world_transfer_imported_files, outcome.importedFiles.size)
                }
            }.onFailure { err ->
                transferIsError = true
                transferStatus = err.message ?: context.getString(R.string.files_import_error)
            }
        }
    }

    val exportWorldLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val base = pendingExportBase
        val asZip = pendingExportAsZip
        pendingExportBase = null
        if (uri == null || base == null) return@rememberLauncherForActivityResult
        transferBusy = true
        transferStatus = null
        transferIsError = false
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw java.io.IOException(context.getString(R.string.files_export_error))
                    out.use { WorldTransfer.exportWorldToStream(worldsDir, base, it, asZip = asZip) }
                }
            }
            transferBusy = false
            result.onSuccess { exported ->
                transferIsError = false
                transferStatus = context.getString(R.string.world_transfer_exported, exported.joinToString(" + "))
            }.onFailure { err ->
                transferIsError = true
                transferStatus = err.message ?: context.getString(R.string.files_export_error)
            }
        }
    }

    fun startExportWorld(baseName: String) {
        val asZip = WorldTransfer.hasCompanionTwld(worldsDir, baseName)
        pendingExportBase = baseName
        pendingExportAsZip = asZip
        val suggested = WorldTransfer.suggestedExportFileName(worldsDir, baseName)
        runCatching { exportWorldLauncher.launch(suggested) }.onFailure { err ->
            pendingExportBase = null
            transferIsError = true
            transferStatus = err.message ?: context.getString(R.string.files_export_error)
        }
    }

    val worldNameIssue = ServerConfigValidator.validateWorldName(worldName)
    val seedIssue = ServerConfigValidator.validateSeed(seed)
    SettingsSubPage(
        title = stringResource(R.string.dashboard_world),
        onBack = onBack,
        saving = saver.saving,
        dirty = worldName != server.world.worldName || worldSize != server.world.worldSize || seed != server.world.seed ||
            selectedWorld != savedChoice,
        saveFailed = saver.failed,
        onSave = {
            if (worldNameIssue != null || seedIssue != null) {
                showErrors = true
            } else {
                saver.save {
                    repository.updateServer(
                        server.id,
                        server.toDraft(worldName = worldName, worldSize = worldSize, seed = seed),
                    )
                    repository.setSelectedWorld(server.id, selectedWorld)
                }
            }
        },
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(UiTokens.InnerRadius),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.world_transfer_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.world_transfer_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            runCatching { importWorldLauncher.launch(arrayOf("*/*")) }.onFailure { err ->
                                transferIsError = true
                                transferStatus = err.message ?: context.getString(R.string.files_import_error)
                            }
                        },
                        enabled = !saver.saving && !transferBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        FitText(stringResource(R.string.world_transfer_import))
                    }
                    OutlinedButton(
                        onClick = { startExportWorld(activeWorldBase) },
                        enabled = !saver.saving && !transferBusy && canExportActive,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        FitText(stringResource(R.string.world_transfer_export))
                    }
                }
                if (transferBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.files_progress),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                transferStatus?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (transferIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (WorldFileChoice.shouldOfferChoice(worldFiles, draftServer)) {
            WorldFilePicker(
                worlds = WorldFileChoice.selectable(worldFiles),
                defaultBaseName = TerrariaServerConfigText.defaultWorldFileName(draftServer),
                selected = selectedWorld,
                missingChoice = savedChoice?.takeIf { !savedChoiceExists },
                enabled = !saver.saving && !transferBusy,
                onSelected = { selectedWorld = it },
                onExportWorld = { startExportWorld(it.baseName) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        OutlinedTextField(
            value = worldName,
            onValueChange = {
                worldName = it
                showErrors = false
            },
            label = { FitText(stringResource(R.string.field_world_name)) },
            singleLine = true,
            enabled = !saver.saving,
            isError = showErrors && worldNameIssue != null,
            supportingText = if (showErrors && worldNameIssue != null) {
                { ValidationMessage(issueMessage(worldNameIssue)) }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.world_size_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        SettingsChoiceGroup(
            options = WorldSize.entries,
            selected = worldSize,
            labelRes = { it.labelRes() },
            onSelected = { worldSize = it },
            enabled = !saver.saving,
        )
        OutlinedTextField(
            value = seed,
            onValueChange = {
                seed = it
                showErrors = false
            },
            label = { FitText(stringResource(R.string.field_seed)) },
            singleLine = true,
            enabled = !saver.saving,
            isError = showErrors && seedIssue != null,
            supportingText = if (showErrors && seedIssue != null) {
                { ValidationMessage(issueMessage(seedIssue)) }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        NextStartHint()
    }
}

/** The `.wld` files in [worldsDir] that can be chosen to load, with size, date and `.twld` flag. */
private fun listWorldFiles(worldsDir: File): List<WorldFileInfo> =
    WorldFileChoice.selectable(
        worldsDir.listFiles().orEmpty()
            .filter { it.isFile && WorldFileChoice.isSelectableFileName(it.name) }
            .map {
                val base = it.name.removeSuffix(WorldFileChoice.WORLD_EXTENSION)
                WorldFileInfo(
                    baseName = base,
                    sizeBytes = it.length(),
                    lastModifiedMs = it.lastModified(),
                    hasTwld = File(worldsDir, "$base.twld").let { twld -> twld.isFile && twld.length() > 0L },
                )
            },
    )

/**
 * "World to load": shown when the world folder holds two or more `.wld` files. The first option
 * keeps the world named after the world name (as before); each other option is one world file.
 */
@Composable
private fun WorldFilePicker(
    worlds: List<WorldFileInfo>,
    defaultBaseName: String,
    selected: String?,
    missingChoice: String?,
    enabled: Boolean,
    onSelected: (String?) -> Unit,
    onExportWorld: (WorldFileInfo) -> Unit,
) {
    val context = LocalContext.current
    Text(
        text = stringResource(R.string.world_pick_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        text = stringResource(R.string.world_pick_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (missingChoice != null) {
        Text(
            text = stringResource(R.string.world_pick_missing, missingChoice, defaultBaseName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WorldFileOption(
            title = stringResource(R.string.world_pick_default, defaultBaseName),
            details = null,
            selected = selected == null,
            enabled = enabled,
            onClick = { onSelected(null) },
            onExport = null,
        )
        worlds.forEach { world ->
            val size = Formatter.formatShortFileSize(context, world.sizeBytes)
            val changed = DateUtils.getRelativeTimeSpanString(
                world.lastModifiedMs,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            ).toString()
            val twldSuffix = if (world.hasTwld) " · + .twld" else ""
            WorldFileOption(
                title = world.fileName,
                details = stringResource(R.string.world_pick_details, size, changed) + twldSuffix,
                selected = selected == world.baseName,
                enabled = enabled,
                onClick = { onSelected(world.baseName) },
                onExport = { onExportWorld(world) },
            )
        }
    }
}

@Composable
private fun WorldFileOption(
    title: String,
    details: String?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onExport: (() -> Unit)?,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(UiTokens.InnerRadius),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick, enabled = enabled)
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (details != null) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onExport != null) {
                IconButton(onClick = onExport, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = stringResource(R.string.world_transfer_export),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModsPage(
    installed: Int,
    enabled: Int,
    onOpenMods: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsSubPage(
        title = stringResource(R.string.nav_mods),
        onBack = onBack,
        saving = false,
        saveFailed = false,
        onSave = null,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.ss_mods_summary, installed, enabled),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(R.string.ss_mods_page_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onOpenMods, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Extension, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.ss_mods_open))
        }
    }
}

@Composable
private fun SoftwarePage(server: ServerConfig, onBack: () -> Unit, modifier: Modifier = Modifier) {
    SettingsSubPage(
        title = stringResource(R.string.review_software),
        onBack = onBack,
        saving = false,
        saveFailed = false,
        onSave = null,
        modifier = modifier,
    ) {
        ReadOnlySettingRow(
            icon = server.software.icon(),
            label = stringResource(R.string.software_section),
            value = stringResource(server.software.labelRes()),
            hint = stringResource(R.string.software_read_only_hint),
        )
        ReadOnlySettingRow(
            icon = Icons.Outlined.Info,
            label = stringResource(R.string.version_setting_label),
            value = server.version ?: stringResource(R.string.version_not_selected),
            hint = stringResource(R.string.version_read_only_hint),
        )
        ReadOnlySettingRow(
            icon = Icons.Outlined.Memory,
            label = stringResource(R.string.review_dotnet_runtime),
            value = stringResource(
                R.string.ss_software_dotnet_value,
                server.dotnetRuntime ?: ServerSettingsLayout.dotnetMajor(null),
            ),
            hint = "",
        )
        ReadOnlySettingRow(
            icon = server.linuxEnvironment?.icon() ?: Icons.Outlined.Terminal,
            label = stringResource(R.string.recommendation_linux),
            value = server.linuxEnvironment?.let { stringResource(it.labelRes()) } ?: stringResource(R.string.ss_linux_unknown),
            hint = "",
        )
        Text(
            text = stringResource(R.string.ss_software_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PerformancePage(
    server: ServerConfig,
    repository: ServerRepository,
    onSaved: (ServerConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saver = rememberPageSaver(onSaved)
    var memoryAutomatic by rememberSaveable(server.id) { mutableStateOf(server.memoryLimitMb == null) }
    var memoryChosenMb by rememberSaveable(server.id) { mutableStateOf(server.memoryLimitMb) }
    var autoRestartOnCrash by rememberSaveable(server.id) { mutableStateOf(server.automation.autoRestartOnCrash) }
    var autoSaveMinutes by rememberSaveable(server.id) { mutableStateOf(server.automation.autoSaveIntervalMinutes) }
    var autoSnapshotOnStart by rememberSaveable(server.id) { mutableStateOf(server.automation.autoSnapshotOnStart) }
    var restartAfterWorldGen by rememberSaveable(server.id) { mutableStateOf(server.automation.restartAfterFirstWorldGen) }
    var antiCheat by rememberSaveable(server.id) { mutableStateOf(server.automation.antiCheat) }

    SettingsSubPage(
        title = stringResource(R.string.ss_row_performance),
        onBack = onBack,
        saving = saver.saving,
        dirty = (if (memoryAutomatic) null else memoryChosenMb) != server.memoryLimitMb ||
            autoRestartOnCrash != server.automation.autoRestartOnCrash || autoSaveMinutes != server.automation.autoSaveIntervalMinutes ||
            autoSnapshotOnStart != server.automation.autoSnapshotOnStart || restartAfterWorldGen != server.automation.restartAfterFirstWorldGen ||
            antiCheat != server.automation.antiCheat,
        saveFailed = saver.failed,
        onSave = {
            saver.save {
                repository.setMemoryLimit(server.id, if (memoryAutomatic) null else memoryChosenMb)
                repository.setAutomation(
                    server.id,
                    ServerAutomationConfig(
                        autoRestartOnCrash = autoRestartOnCrash,
                        autoSaveIntervalMinutes = autoSaveMinutes,
                        autoSnapshotOnStart = autoSnapshotOnStart,
                        restartAfterFirstWorldGen = restartAfterWorldGen,
                        antiCheat = antiCheat,
                    ),
                )
            }
        },
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.ram_allocation_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        RamAllocationSetting(
            automatic = memoryAutomatic,
            chosenMb = memoryChosenMb,
            enabled = !saver.saving,
            onAutomaticChange = { memoryAutomatic = it },
            onChosenChange = { memoryChosenMb = it },
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = stringResource(R.string.ss_reliability_automation),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(UiTokens.CardRadius),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AutomationToggleRow(
                    title = stringResource(R.string.ss_auto_restart_on_crash_watchdog),
                    subtitle = stringResource(R.string.ss_restarts_after_unexpected_crashes_max_3),
                    checked = autoRestartOnCrash,
                    enabled = !saver.saving,
                    onCheckedChange = { autoRestartOnCrash = it },
                )
                AutomationToggleRow(
                    title = stringResource(R.string.ss_pre_start_world_snapshot),
                    subtitle = stringResource(R.string.ss_saves_a_rolling_wld_twld_backup),
                    checked = autoSnapshotOnStart,
                    enabled = !saver.saving,
                    onCheckedChange = { autoSnapshotOnStart = it },
                )
                AutomationToggleRow(
                    title = stringResource(R.string.ss_clean_restart_after_first_worldgen),
                    subtitle = stringResource(R.string.ss_when_generating_a_brand_new_world),
                    checked = restartAfterWorldGen,
                    enabled = !saver.saving,
                    onCheckedChange = { restartAfterWorldGen = it },
                )
                AutomationToggleRow(
                    title = stringResource(R.string.ss_anti_cheat),
                    subtitle = stringResource(R.string.ss_terraria_s_built_in_cheat_checks),
                    checked = antiCheat,
                    enabled = !saver.saving,
                    onCheckedChange = { antiCheat = it },
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.ss_periodic_auto_save),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.ss_sends_save_to_the_console_automatically),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ServerAutomationConfig.AUTO_SAVE_OPTIONS.forEach { mins ->
                            FilterChip(
                                selected = autoSaveMinutes == mins,
                                onClick = { autoSaveMinutes = mins },
                                enabled = !saver.saving,
                                label = { FitText(if (mins == 0) stringResource(R.string.ss_off) else "${mins}m") },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Server settings → Server config: the shared serverconfig.txt editor (sharedUi), with its own
 * header and Save. `secure` there is the Anti-cheat switch of the Performance page.
 */
@Composable
private fun ServerConfigPage(
    server: ServerConfig,
    repository: ServerRepository,
    onSaved: (ServerConfig) -> Unit,
    isServerRunning: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saver = rememberPageSaver(onSaved)
    BackHandler { if (!saver.saving) onBack() }
    Column(
        modifier = modifier
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        SettingsTopBar(title = stringResource(R.string.ss_server_config), onBack = onBack, backEnabled = !saver.saving)
        ServerConfigEditor(
            server = server,
            serverRunning = isServerRunning,
            saving = saver.saving,
            saveError = if (saver.failed) stringResource(R.string.ss_could_not_save_your_changes_are) else null,
            onSave = { updated ->
                saver.save {
                    repository.setServerConfigParameters(server.id, ServerConfigParameters.editorValues(updated))
                }
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AutomationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun NetworkPage(
    server: ServerConfig,
    repository: ServerRepository,
    onSaved: (ServerConfig) -> Unit,
    onOpenInstallations: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val installs by InstallationsController.state.collectAsState()
    val catalog by InstallationsController.catalog.collectAsState()
    val installStarter = rememberInstallStarter()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { InstallationsController.manager(appContext) }
        InstallationsController.refresh(appContext)
        InstallationsController.loadCatalog()
    }

    val scope = rememberCoroutineScope()
    val saver = rememberPageSaver(onSaved)
    var maxPlayersText by rememberSaveable(server.id) { mutableStateOf(server.world.maxPlayers.toString()) }
    var portText by rememberSaveable(server.id) { mutableStateOf(server.world.port.toString()) }
    var password by rememberSaveable(server.id) { mutableStateOf(server.password) }
    var motd by rememberSaveable(server.id) { mutableStateOf(server.motd) }
    var passwordVisible by remember(server.id) { mutableStateOf(false) }

    var publicIpEnabled by rememberSaveable(server.id) { mutableStateOf(server.publicIp.enabled) }
    var showErrors by rememberSaveable { mutableStateOf(false) }

    val maxPlayers = PortInput.parse(maxPlayersText)
    val maxPlayersIssue = if (maxPlayers == null) {
        ValidationIssue.MAX_PLAYERS_OUT_OF_RANGE
    } else {
        ServerConfigValidator.validateMaxPlayers(maxPlayers)
    }
    val passwordIssue = ServerConfigValidator.validatePassword(password)
    val motdIssue = ServerConfigValidator.validateMotd(motd.trim())

    // What Save writes: Public IP always uses freefrp.com, so only the toggle is the user's.
    val draftPublicIp = PublicIpConfig(enabled = publicIpEnabled)

    // One port: the game listens on it and, with Public IP on, the relay opens the same number.
    val port = PortInput.parse(portText)
    val portIssue = UnifiedPort.issue(portText, draftPublicIp)
    val portRange = UnifiedPort.allowedRange(draftPublicIp)

    val frpInstalled = installs.installed.firstOrNull { it.component == ComponentId.FRP_CLIENT }
    val frpJob = installs.jobs.firstOrNull { it.isArchive && it.component == ComponentId.FRP_CLIENT && it.phase.active }
    val frpArtifact = remember(catalog.entries) { LinuxSetup.frpArtifact(catalog.entries) }

    var testingRelay by remember { mutableStateOf(false) }
    var relayProbeResult by remember { mutableStateOf<RelayProbeResult?>(null) }

    val previewEndpoint = if (publicIpEnabled && port != null && portIssue == null) {
        draftPublicIp.publicEndpoint(port)
    } else {
        null
    }

    /** Moves the single port into [next]'s open range when it does not fit there. */
    fun fitPortTo(next: PublicIpConfig) {
        val current = PortInput.parse(portText)
        val fitted = UnifiedPort.fit(current, next)
        if (fitted != current) portText = fitted.toString()
    }

    SettingsSubPage(
        title = stringResource(R.string.settings_section_network),
        onBack = onBack,
        saving = saver.saving,
        dirty = maxPlayersText != server.world.maxPlayers.toString() || portText != server.world.port.toString() ||
            password != server.password || motd != server.motd || publicIpEnabled != server.publicIp.enabled,
        saveFailed = saver.failed,
        onSave = {
            if (maxPlayers == null ||
                port == null ||
                maxPlayersIssue != null ||
                portIssue != null ||
                passwordIssue != null ||
                motdIssue != null
            ) {
                showErrors = true
            } else {
                val nextPublicIp = draftPublicIp.withPort(port)
                saver.save {
                    repository.updateServer(server.id, server.toDraft(maxPlayers = maxPlayers, port = port))
                    repository.setPassword(server.id, password)
                    repository.setMotd(server.id, motd)
                    repository.setPublicIp(server.id, nextPublicIp)
                }
            }
        },
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Public,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ss_public_ip_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.ss_public_ip_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = publicIpEnabled,
                onCheckedChange = { checked ->
                    publicIpEnabled = checked
                    showErrors = false
                    if (checked) fitPortTo(draftPublicIp.copy(enabled = true))
                },
                enabled = !saver.saving,
            )
        }

        if (publicIpEnabled) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (frpInstalled != null) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (frpInstalled != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            frpInstalled != null -> stringResource(R.string.ss_public_ip_frpc_installed, frpInstalled.version)
                            frpJob != null -> stringResource(R.string.ss_public_ip_frpc_installing)
                            else -> stringResource(R.string.ss_public_ip_frpc_missing)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    if (frpInstalled == null && frpJob == null) {
                        TextButton(
                            onClick = {
                                if (frpArtifact != null) {
                                    installStarter.start {
                                        InstallationsController.install(appContext, frpArtifact) { }
                                    }
                                } else {
                                    onOpenInstallations()
                                }
                            },
                        ) {
                            Text(stringResource(R.string.ss_public_ip_frpc_install))
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.ss_public_ip_relay_fixed, FreeFrpRelay.LABEL, FreeFrpRelay.HOST, FreeFrpRelay.CONTROL_PORT),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SinglePortField(
                portText = portText,
                onPortTextChange = {
                    portText = it
                    showErrors = false
                },
                issue = if (showErrors) portIssue else null,
                range = portRange,
                publicIp = draftPublicIp,
                enabled = !saver.saving,
            )

            // Test Relay Connection: a 3-second TCP connect to freefrp.com's control port, so an
            // offline relay or a network that blocks it shows up before the server starts.
            OutlinedButton(
                onClick = {
                    testingRelay = true
                    relayProbeResult = null
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            FrpRelayProbe.probe(FreeFrpRelay.HOST, FreeFrpRelay.CONTROL_PORT, timeoutMs = 3_000)
                        }
                        testingRelay = false
                        relayProbeResult = res
                    }
                },
                enabled = !saver.saving && !testingRelay,
                shape = RoundedCornerShape(UiTokens.InnerRadius),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (testingRelay) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.ss_testing, FreeFrpRelay.LABEL, FreeFrpRelay.HOST, FreeFrpRelay.CONTROL_PORT))
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Lan,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.ss_test_relay_connection))
                }
            }

            relayProbeResult?.let { probe ->
                val isOk = probe is RelayProbeResult.Reachable
                val probeColor = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    color = if (isOk) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(1.dp, probeColor.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isOk) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = probeColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (probe) {
                                is RelayProbeResult.Reachable ->
                                    stringResource(R.string.ss_relay_reachable_ms, probe.host, probe.port.toString(), probe.latencyMs)
                                is RelayProbeResult.Unreachable ->
                                    stringResource(R.string.ss_relay_unreachable, probe.host, probe.port.toString(), probe.reason)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOk) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (previewEndpoint != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ss_public_ip_join_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = previewEndpoint,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.dashboard_public), previewEndpoint))
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.ss_public_ip_copied, previewEndpoint),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = stringResource(R.string.ss_public_ip_copy),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            if (password.isEmpty() && previewEndpoint != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.ss_public_ip_password_tip, previewEndpoint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.ss_public_ip_plaintext_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.ss_public_ip_lan_test_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }

        if (!publicIpEnabled) {
            SinglePortField(
                portText = portText,
                onPortTextChange = {
                    portText = it
                    showErrors = false
                },
                issue = if (showErrors) portIssue else null,
                range = portRange,
                publicIp = draftPublicIp,
                enabled = !saver.saving,
            )
        }
        OutlinedTextField(
            value = maxPlayersText,
            onValueChange = {
                maxPlayersText = it
                showErrors = false
            },
            label = { FitText(stringResource(R.string.max_players_label)) },
            singleLine = true,
            enabled = !saver.saving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = showErrors && maxPlayersIssue != null,
            supportingText = if (showErrors && maxPlayersIssue != null) {
                { ValidationMessage(issueMessage(maxPlayersIssue)) }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                showErrors = false
            },
            label = { FitText(stringResource(R.string.ss_password_label)) },
            singleLine = true,
            enabled = !saver.saving,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(
                            if (passwordVisible) R.string.ss_password_hide else R.string.ss_password_show,
                        ),
                    )
                }
            },
            isError = showErrors && passwordIssue != null,
            supportingText = if (showErrors && passwordIssue != null) {
                { ValidationMessage(issueMessage(passwordIssue)) }
            } else {
                { Text(stringResource(R.string.ss_password_hint)) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = motd,
            onValueChange = {
                motd = it
                showErrors = false
            },
            label = { FitText(stringResource(R.string.ss_motd_label)) },
            singleLine = true,
            enabled = !saver.saving,
            isError = showErrors && motdIssue != null,
            supportingText = if (showErrors && motdIssue != null) {
                { ValidationMessage(issueMessage(motdIssue)) }
            } else {
                { Text(stringResource(R.string.ss_motd_hint)) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        NextStartHint()
    }
}

/**
 * The server's one port: the game listens on it and, with Public IP on, the relay opens the same
 * number publicly. The dice picks a free-looking port the relay accepts.
 */
@Composable
private fun SinglePortField(
    portText: String,
    onPortTextChange: (String) -> Unit,
    issue: ValidationIssue?,
    range: IntRange,
    publicIp: PublicIpConfig,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = portText,
        onValueChange = onPortTextChange,
        label = { FitText(stringResource(R.string.port_label)) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        trailingIcon = if (publicIp.enabled) {
            {
                IconButton(
                    onClick = {
                        onPortTextChange(PublicIpPorts.pickNonRoundPort(FreeFrpRelay.PORT_RANGE).toString())
                    },
                    enabled = enabled,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Casino,
                        contentDescription = stringResource(R.string.ss_public_ip_randomize_port),
                    )
                }
            }
        } else {
            null
        },
        isError = issue != null,
        supportingText = when {
            issue == ValidationIssue.FRP_PORT_OUTSIDE_RELAY_RANGE -> {
                { ValidationMessage(stringResource(R.string.error_port_relay_range, range.first, range.last)) }
            }
            issue != null -> {
                { ValidationMessage(issueMessage(issue)) }
            }
            publicIp.enabled -> {
                { Text(stringResource(R.string.ss_port_hint_shared_relay, range.first, range.last)) }
            }
            else -> null
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ReadOnlySettingRow(
    icon: ImageVector,
    label: String,
    value: String,
    hint: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun <T> SettingsChoiceGroup(
    options: List<T>,
    selected: T,
    labelRes: (T) -> Int,
    onSelected: (T) -> Unit,
    enabled: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(2).forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowOptions.forEach { option ->
                    FilterChip(
                        selected = option == selected,
                        onClick = { onSelected(option) },
                        enabled = enabled,
                        label = { FitText(stringResource(labelRes(option))) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowOptions.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SettingsTopBar(
    title: String,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            enabled = backEnabled,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        ToolHeading(title, R.drawable.pixel_settings, Modifier.weight(1f))
    }
}
