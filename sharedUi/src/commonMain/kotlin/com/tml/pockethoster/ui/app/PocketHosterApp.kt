package com.tml.pockethoster.ui.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import com.tml.pockethoster.ui.AppLanguageSettings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tml.pockethoster.domain.DependencyReport
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.WorldFileChoice
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.engine.AppErrors
import com.tml.pockethoster.engine.Engine
import com.tml.pockethoster.engine.EngineConsoleLine
import com.tml.pockethoster.engine.EngineResult
import com.tml.pockethoster.engine.EngineRunState
import com.tml.pockethoster.engine.EngineState
import com.tml.pockethoster.engine.InstallProgress
import com.tml.pockethoster.engine.RuntimeComponents
import com.tml.pockethoster.engine.RuntimeInstallRequest
import com.tml.pockethoster.service.ConsoleLine
import com.tml.pockethoster.service.ServerRunState
import com.tml.pockethoster.service.ServerRunStatus
import com.tml.pockethoster.service.TunnelState
import com.tml.pockethoster.ui.components.FitText
import com.tml.pockethoster.ui.components.GridBackground
import com.tml.pockethoster.ui.components.LocalHasRootBackdrop
import com.tml.pockethoster.ui.navigation.FloatingBottomNav
import com.tml.pockethoster.ui.navigation.MainTab
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.theme.AppAppearanceConfig
import com.tml.pockethoster.ui.theme.AppThemeStyle
import com.tml.pockethoster.ui.theme.LocalAppAppearance
import com.tml.pockethoster.ui.theme.TMLPocketHosterTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.StringResource
import com.tml.pockethoster.ui.resString

/** True when the viewport is wide enough (>= 840dp) for the desktop sidebar + wide layouts. */
val LocalIsWideLayout = staticCompositionLocalOf { false }

/** Near-opaque themed surface color so dialogs & sheets stay crisp over Liquid Glass. */
@Composable
fun readableDialogContainerColor(): Color {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    return if (base.alpha < 0.96f) base.copy(alpha = 0.97f) else base
}

/**
 * The shared app shell driven by an [Engine]: automatically uses a desktop left sidebar and wide
 * responsive layouts on PC screens (>= 840dp), and keeps the compact floating bottom nav on phones.
 */
@Composable
fun PocketHosterApp(
    engine: Engine,
    platform: AppPlatform,
    modifier: Modifier = Modifier,
    initialAppearance: AppAppearanceConfig = AppAppearanceConfig(),
    onAppearanceSaved: ((AppAppearanceConfig) -> Unit)? = null,
    worldCoverStore: WorldCoverStore? = null,
    worldCoverRenderer: (@Composable (coverKey: String, play: Boolean, modifier: Modifier) -> Unit)? = null,
    modsTabContent: (@Composable (
        servers: List<ServerConfig>,
        openEditor: (serverId: String, relativePath: List<String>) -> Unit,
        openFiles: (serverId: String) -> Unit,
    ) -> Unit)? = null,
    cloudSyncTabContent: (@Composable (
        servers: List<ServerConfig>,
        reloadServers: () -> Unit,
    ) -> Unit)? = null,
    pendingSyncAuthCode: String? = null,
    worldGenTabContent: (@Composable (
        servers: List<ServerConfig>,
        reloadServers: () -> Unit,
        activeRunningServerId: String?,
    ) -> Unit)? = null,
) {
    var appearance by remember { mutableStateOf(initialAppearance) }
    val updateAppearance: (AppAppearanceConfig) -> Unit = { next ->
        appearance = next
        onAppearanceSaved?.invoke(next)
    }

    TMLPocketHosterTheme(appearance = appearance) {
        val state = remember(engine, platform) { AppState(engine, platform) }
        val engineState by engine.state.collectAsState(engine.currentState)
        val engineLines by engine.console.collectAsState(emptyList())
        val runStatus = engineState.toRunStatus()

        LaunchedEffect(state.servers.size, state.showCloudSync, engineState.runState) {
            state.refreshSyncBadges()
        }

        LaunchedEffect(pendingSyncAuthCode) {
            if (!pendingSyncAuthCode.isNullOrBlank() && cloudSyncTabContent != null) {
                state.editorFile = null
                state.showInstallations = false
                state.consoleServerId = null
                state.showCreate = false
                state.showCloudSync = true
            }
        }

        LaunchedEffect(platform) {
            if (platform.appUpdaterSupported) {
                state.checkForAppUpdate(silent = true)
            }
        }

        LaunchedEffect(engineState.runState, state.pendingRestartId) {
            val id = state.pendingRestartId ?: return@LaunchedEffect
            if (engineState.runState == EngineRunState.STOPPED || engineState.runState == EngineRunState.ERROR) {
                state.pendingRestartId = null
                AppErrors.guard("Restart") { state.servers.firstOrNull { it.id == id }?.let { state.start(it) } }
            }
        }

        val runningServer = state.servers.firstOrNull { it.id == engineState.serverId }
        val autoSaveMinutes = runningServer?.automation?.autoSaveIntervalMinutes ?: 0
        LaunchedEffect(engineState.runState, engineState.serverId, autoSaveMinutes) {
            if (engineState.runState != EngineRunState.RUNNING || autoSaveMinutes <= 0) return@LaunchedEffect
            while (true) {
                kotlinx.coroutines.delay(autoSaveMinutes * 60_000L)
                if (state.engine.currentState.runState != EngineRunState.RUNNING) break
                if (state.send("save")) state.automationNote = getString(Res.string.app_auto_save_sent_every_min, autoSaveMinutes)
            }
        }

        LaunchedEffect(engineState.runState, state.worldGenRestartId) {
            val id = state.worldGenRestartId ?: return@LaunchedEffect
            if (engineState.runState == EngineRunState.RUNNING && engineState.serverId == id) {
                state.worldGenRestartId = null
                val server = state.servers.firstOrNull { it.id == id } ?: return@LaunchedEffect
                state.send("save")
                kotlinx.coroutines.delay(5_000)
                state.automationNote = getString(Res.string.app_world_generated_restarting_once_to_free)
                AppErrors.guard("Restart") { state.restart(server) }
            }
        }

        LaunchedEffect(engineState.runState) {
            if (engineState.runState != EngineRunState.ERROR || state.pendingRestartId != null) return@LaunchedEffect
            val server = state.servers.firstOrNull { it.id == state.lastStartedId } ?: return@LaunchedEffect
            if (!server.automation.autoRestartOnCrash) return@LaunchedEffect
            state.watchdogRestarts.removeAll { it.elapsedNow() > kotlin.time.Duration.parse("10m") }
            if (state.watchdogRestarts.size >= 3) {
                state.automationNote = getString(Res.string.app_watchdog_3_crash_restarts_in_10)
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(3_000)
            if (state.engine.currentState.runState != EngineRunState.ERROR) return@LaunchedEffect
            state.watchdogRestarts.add(kotlin.time.TimeSource.Monotonic.markNow())
            state.automationNote = getString(Res.string.app_watchdog_the_server_crashed_restarting_3, state.watchdogRestarts.size)
            AppErrors.guard("Watchdog restart") { state.start(server) }
        }

        // Settings → Language: rebuild the screens when a new language applies without a restart
        // (desktop), so every string resource is read again in that language.
        key(AppLanguageSettings.applied) {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val isWide = maxWidth >= 840.dp
            GridBackground(modifier = Modifier.fillMaxSize(), isRoot = true)
            CompositionLocalProvider(
                LocalHasRootBackdrop provides true,
                LocalIsWideLayout provides isWide,
                LocalWorldCoverStore provides worldCoverStore,
                LocalWorldCoverRenderer provides worldCoverRenderer,
                LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            ) {
                val consoleServer = state.consoleServerId?.let { id -> state.servers.firstOrNull { it.id == id } }
                val editorFile = state.editorFile
                val activeOverlay: @Composable () -> Unit = {
                    when {
                        editorFile != null -> FileEditorScreen(
                            state = state,
                            file = editorFile,
                            onClose = { state.editorFile = null },
                        )
                        state.showInstallations -> InstallationsScreen(
                            state = state,
                            onBack = { state.showInstallations = false },
                        )
                        consoleServer != null -> EngineConsoleScreen(
                            server = consoleServer,
                            state = state,
                            runStatus = runStatus,
                            lines = engineLines
                                .filter { line ->
                                    when (line.scope) {
                                        null -> engineState.serverId == consoleServer.id
                                        EngineConsoleLine.ALL_SERVERS -> true
                                        else -> line.scope == consoleServer.id
                                    }
                                }
                                .map { it.toConsoleLine() },
                            onBack = { state.consoleServerId = null },
                        )
                        state.showCreate -> CreateServerWizard(
                            state = state,
                            platform = platform,
                            onCancel = { state.showCreate = false },
                            onCreated = { server ->
                                if (state.addServer(server)) {
                                    state.showCreate = false
                                    state.showCloudSync = false
                                    state.showWorldGen = false
                                    state.selectedTab = MainTab.Home
                                    state.createdNotice = server.id to server.name
                                }
                            },
                        )
                        else -> MainTabContent(
                            state = state,
                            runStatus = runStatus,
                            appearance = appearance,
                            onAppearanceChange = updateAppearance,
                            modsTabContent = modsTabContent,
                            cloudSyncTabContent = cloudSyncTabContent,
                            worldGenTabContent = worldGenTabContent,
                        )
                    }
                }

                if (isWide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        DesktopSidebar(
                            state = state,
                            runStatus = runStatus,
                            hasCloudSync = cloudSyncTabContent != null,
                            hasWorldGen = worldGenTabContent != null,
                        )
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            activeOverlay()
                        }
                    }
                } else {
                    val hasOverlay = editorFile != null || state.showInstallations || consoleServer != null || state.showCreate
                    if (hasOverlay) {
                        activeOverlay()
                    } else {
                        MainTabsMobile(
                            state = state,
                            runStatus = runStatus,
                            appearance = appearance,
                            onAppearanceChange = updateAppearance,
                            modsTabContent = modsTabContent,
                            cloudSyncTabContent = cloudSyncTabContent,
                            worldGenTabContent = worldGenTabContent,
                        )
                    }
                }

                state.missingDepsPrompt?.let { (srv, report) ->
                    MissingDependenciesDialog(
                        serverName = srv.name,
                        report = report,
                        onEnableDisabled = {
                            val err = platform.enableMods(srv, report.enableable)
                            state.missingDepsPrompt = null
                            if (err != null) {
                                state.storageError = err
                            } else {
                                state.filesRevision++
                                state.start(srv, skipDependencyCheck = true)
                            }
                        },
                        onOpenMods = {
                            state.missingDepsPrompt = null
                            state.consoleServerId = null
                            state.showCloudSync = false
                            state.showWorldGen = false
                            state.selectedTab = MainTab.Mods
                        },
                        onStartAnyway = {
                            state.missingDepsPrompt = null
                            state.start(srv, skipDependencyCheck = true)
                        },
                        onDismiss = { state.missingDepsPrompt = null },
                    )
                }
                state.deleteServerId?.let { id ->
                    state.servers.firstOrNull { it.id == id }?.let { server ->
                        DeleteServerConfirm(
                            server = server,
                            onConfirm = {
                                state.deleteServerId = null
                                worldCoverStore?.setCoverKey(id, null)
                                state.deleteServer(id)
                            },
                            onDismiss = { state.deleteServerId = null },
                        )
                    } ?: run { state.deleteServerId = null }
                }
                state.storageError?.let { error ->
                    AlertDialog(
                        onDismissRequest = { state.storageError = null },
                        containerColor = readableDialogContainerColor(),
                        title = { Text(stringResource(Res.string.files_operation_error)) },
                        text = { Text(error) },
                        confirmButton = { TextButton(onClick = { state.storageError = null }) { Text(stringResource(Res.string.create_landed_dismiss)) } },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun DesktopSidebar(
    state: AppState,
    runStatus: ServerRunStatus,
    hasCloudSync: Boolean,
    hasWorldGen: Boolean,
) {
    val focusManager = LocalFocusManager.current
    val appearance = LocalAppAppearance.current
    val pixel = appearance.style == AppThemeStyle.PIXEL
    val inPrimaryTab = state.editorFile == null && !state.showInstallations && state.consoleServerId == null && !state.showCreate
    val activeServer = runStatus.activeServerId?.let { id -> state.servers.firstOrNull { it.id == id } }
    val isHosting = activeServer != null && runStatus.state in ACTIVE_RUN_STATES

    fun navigateToTab(tab: MainTab) {
        focusManager.clearFocus()
        state.editorFile = null
        state.showInstallations = false
        state.consoleServerId = null
        state.showCreate = false
        state.showCloudSync = false
        state.showWorldGen = false
        state.selectedTab = tab
    }

    Surface(
        modifier = Modifier.width(244.dp).fillMaxHeight(),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (pixel) 0.94f else 0.88f),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                if (pixel) {
                    FloatingPixelIsland(sizeDp = 38, animate = appearance.animatedWorlds)
                } else {
                    Image(
                        painter = painterResource(Res.drawable.ic_brand_logo),
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    if (pixel) {
                        val appName = stringResource(Res.string.app_name)
                        FitText(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("tML ") }
                                append(appName.removePrefix("tML "))
                            },
                            fontFamily = pixelTitleFontFamily(),
                            fontSize = 22.sp,
                            lineHeight = 22.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        FitText(
                            text = stringResource(Res.string.app_name),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = stringResource(Res.string.app_edition, state.platform.displayName),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Button(
                onClick = {
                    focusManager.clearFocus()
                    state.editorFile = null
                    state.showInstallations = false
                    state.consoleServerId = null
                    state.showCloudSync = false
                    state.showWorldGen = false
                    state.showCreate = true
                },
                modifier = Modifier.fillMaxWidth().height(42.dp),
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.app_new_server), fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(4.dp))

            MainTab.entries.forEach { tab ->
                val selected = inPrimaryTab && !state.showCloudSync && !state.showWorldGen && state.selectedTab == tab
                val pixelIconRes = if (pixel) {
                    when (tab) {
                        MainTab.Home -> Res.drawable.pixel_servers
                        MainTab.Mods -> Res.drawable.pixel_mods
                        MainTab.Files -> Res.drawable.pixel_files
                        MainTab.Settings -> Res.drawable.pixel_settings
                    }
                } else null
                SidebarNavItem(
                    icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    pixelIcon = pixelIconRes,
                    label = when (tab) {
                        MainTab.Home -> stringResource(Res.string.nav_servers)
                        MainTab.Mods -> stringResource(Res.string.app_mods_workshop)
                        MainTab.Files -> stringResource(Res.string.nav_files)
                        MainTab.Settings -> stringResource(Res.string.nav_settings)
                    },
                    selected = selected,
                    badge = when {
                        tab == MainTab.Home && state.servers.isNotEmpty() -> state.servers.size.toString()
                        tab == MainTab.Settings && state.availableUpdate != null -> stringResource(Res.string.app_update)
                        else -> null
                    },
                    onClick = { navigateToTab(tab) },
                )
            }

            if (hasCloudSync) {
                SidebarNavItem(
                    icon = Icons.Outlined.CloudSync,
                    pixelIcon = if (pixel) Res.drawable.pixel_cloud else null,
                    label = stringResource(Res.string.app_cloud_sync),
                    selected = inPrimaryTab && state.showCloudSync,
                    onClick = {
                        focusManager.clearFocus()
                        state.editorFile = null
                        state.showInstallations = false
                        state.consoleServerId = null
                        state.showCreate = false
                        state.showWorldGen = false
                        state.showCloudSync = true
                    },
                )
            }

            if (hasWorldGen) {
                SidebarNavItem(
                    icon = Icons.Outlined.Terrain,
                    pixelIcon = if (pixel) Res.drawable.pixel_isle else null,
                    label = stringResource(Res.string.app_world_gen_awg),
                    selected = inPrimaryTab && state.showWorldGen,
                    badge = "AWG",
                    onClick = {
                        focusManager.clearFocus()
                        state.editorFile = null
                        state.showInstallations = false
                        state.consoleServerId = null
                        state.showCreate = false
                        state.showCloudSync = false
                        state.showWorldGen = true
                    },
                )
            }

            Spacer(Modifier.weight(1f))

            if (isHosting && activeServer != null) {
                val isOnline = runStatus.state == ServerRunState.RUNNING
                val accent = if (isOnline) MaterialTheme.colorScheme.primary else Color(0xFFEAB308)
                Surface(
                    onClick = {
                        state.editorFile = null
                        state.showInstallations = false
                        state.showCreate = false
                        state.consoleServerId = activeServer.id
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(accent))
                            Spacer(Modifier.width(8.dp))
                            FitText(
                                text = activeServer.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (pixel) {
                                PixelIcon(Res.drawable.pixel_terminal, Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Outlined.Terminal, contentDescription = stringResource(Res.string.open_console), modifier = Modifier.size(16.dp), tint = accent)
                            }
                        }
                        val sub = buildList {
                            if (runStatus.rssBytes > 0L) add(formatRamShort(runStatus.rssBytes))
                            if (isOnline) add(stringResource(Res.string.app_players_online, runStatus.onlinePlayers, activeServer.world.maxPlayers))
                            else add(runStatus.statusDetail ?: stringResource(Res.string.status_starting))
                        }.joinToString(" · ")
                        FitText(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            SidebarNavItem(
                icon = Icons.Outlined.Inventory2,
                pixelIcon = if (pixel) Res.drawable.pixel_chest else null,
                label = stringResource(Res.string.installations_title),
                selected = state.showInstallations,
                onClick = {
                    focusManager.clearFocus()
                    state.editorFile = null
                    state.consoleServerId = null
                    state.showCreate = false
                    state.showInstallations = true
                },
            )
        }
    }
}

@Composable
private fun SidebarNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    pixelIcon: DrawableResource? = null,
    badge: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (pixelIcon != null) {
                PixelIcon(pixelIcon, Modifier.size(21.dp))
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            FitText(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badge != null) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = badge,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MainTabsMobile(
    state: AppState,
    runStatus: ServerRunStatus,
    appearance: AppAppearanceConfig,
    onAppearanceChange: (AppAppearanceConfig) -> Unit,
    modsTabContent: (@Composable (List<ServerConfig>, (String, List<String>) -> Unit, (String) -> Unit) -> Unit)?,
    cloudSyncTabContent: (@Composable (List<ServerConfig>, () -> Unit) -> Unit)?,
    worldGenTabContent: (@Composable (List<ServerConfig>, () -> Unit, String?) -> Unit)?,
) {
    val focusManager = LocalFocusManager.current
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        bottomBar = {
            val selectTab: (MainTab) -> Unit = { tab ->
                if (tab != state.selectedTab || state.showCloudSync || state.showWorldGen) {
                    focusManager.clearFocus()
                    state.showCloudSync = false
                    state.showWorldGen = false
                    state.selectedTab = tab
                }
            }
            if (appearance.style == AppThemeStyle.PIXEL) {
                WorldBottomNav(
                    selectedTab = state.selectedTab,
                    onCreate = { state.showCreate = true },
                    onSelect = selectTab,
                )
            } else {
                FloatingBottomNav(
                    selectedTab = state.selectedTab,
                    onSelect = selectTab,
                    onCreate = { state.showCreate = true },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            MainTabContent(
                state = state,
                runStatus = runStatus,
                appearance = appearance,
                onAppearanceChange = onAppearanceChange,
                modsTabContent = modsTabContent,
                cloudSyncTabContent = cloudSyncTabContent,
                worldGenTabContent = worldGenTabContent,
            )
        }
    }
}

@Composable
private fun MainTabContent(
    state: AppState,
    runStatus: ServerRunStatus,
    appearance: AppAppearanceConfig,
    onAppearanceChange: (AppAppearanceConfig) -> Unit,
    modsTabContent: (@Composable (List<ServerConfig>, (String, List<String>) -> Unit, (String) -> Unit) -> Unit)?,
    cloudSyncTabContent: (@Composable (List<ServerConfig>, () -> Unit) -> Unit)?,
    worldGenTabContent: (@Composable (List<ServerConfig>, () -> Unit, String?) -> Unit)?,
) {
    if (state.showCloudSync && cloudSyncTabContent != null) {
        cloudSyncTabContent(state.servers.toList()) { state.reloadServers() }
        return
    }
    if (state.showWorldGen && worldGenTabContent != null) {
        val activeId = if (runStatus.state in ACTIVE_RUN_STATES) runStatus.activeServerId else null
        worldGenTabContent(state.servers.toList(), { state.reloadServers() }, activeId)
        return
    }
    when (state.selectedTab) {
        MainTab.Home -> HomeTab(
            state = state,
            runStatus = runStatus,
            onOpenCloudSync = if (cloudSyncTabContent != null) {
                { state.showCloudSync = true }
            } else null,
        )
        MainTab.Mods -> {
            if (modsTabContent != null) {
                modsTabContent(
                    state.servers.toList(),
                    { serverId, relPath -> state.editorFile = ServerFileRef(serverId, relPath) },
                    { serverId ->
                        state.filesServerId = serverId
                        state.filesPath = listOf("SaveData", "Mods")
                        state.showCloudSync = false
                        state.selectedTab = MainTab.Files
                    },
                )
            } else {
                ModsTab(platform = state.platform)
            }
        }
        MainTab.Files -> FilesTab(state = state)
        MainTab.Settings -> ProfileTab(
            state = state,
            appearance = appearance,
            onAppearanceChange = onAppearanceChange,
            onOpenCloudSync = if (cloudSyncTabContent != null) {
                { state.showWorldGen = false; state.showCloudSync = true }
            } else {
                null
            },
            onOpenWorldGen = if (worldGenTabContent != null) {
                { state.showCloudSync = false; state.showWorldGen = true }
            } else {
                null
            },
        )
    }
}

/** UI state of the shell. Server profiles are loaded from and saved through the [platform]. */
internal class AppState(val engine: Engine, val platform: AppPlatform) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + AppErrors.handler)

    fun onMain(block: () -> Unit) {
        mainScope.launch { block() }
    }

    val servers = mutableStateListOf<ServerConfig>().apply { addAll(platform.loadServers()) }

    fun reloadServers() {
        servers.clear()
        servers.addAll(platform.loadServers())
        filesRevision++
    }

    var filesPath by mutableStateOf<List<String>>(emptyList())
    var filesRevision by mutableIntStateOf(0)
    var filesMessage by mutableStateOf<String?>(null)
    var editorFile by mutableStateOf<ServerFileRef?>(null)
    var storageError by mutableStateOf<String?>(null)
    var selectedTab by mutableStateOf(MainTab.Home)
    var showCloudSync by mutableStateOf(false)
    var showWorldGen by mutableStateOf(false)
    var showCreate by mutableStateOf(false)
    var showInstallations by mutableStateOf(false)
    var consoleServerId by mutableStateOf<String?>(null)
    var filesServerId by mutableStateOf<String?>(null)
    var deleteServerId by mutableStateOf<String?>(null)
    var detailsServerId by mutableStateOf<String?>(null)
    var createdNotice by mutableStateOf<Pair<String, String>?>(null)
    var pendingRestartId by mutableStateOf<String?>(null)
    var lastMessage by mutableStateOf<String?>(null)
    var missingDepsPrompt by mutableStateOf<Pair<ServerConfig, DependencyReport>?>(null)
    var syncBadges by mutableStateOf<Map<String, HomeSyncBadge>>(platform.loadHomeSyncBadges())
    var availableUpdate by mutableStateOf<AppUpdateInfo?>(null)
    var checkingUpdate by mutableStateOf(false)
    var updateStatusMessage by mutableStateOf<String?>(null)
    var updateDownloadProgress by mutableStateOf<Pair<Long, Long>?>(null)

    /** Sets [updateStatusMessage] to a string resource read off the main thread. */
    private fun setUpdateStatus(resource: StringResource, vararg args: Any) {
        mainScope.launch { updateStatusMessage = getString(resource, *args) }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        if (!platform.appUpdaterSupported || checkingUpdate) return
        checkingUpdate = true
        if (!silent) setUpdateStatus(Res.string.app_update_checking)
        platform.checkForAppUpdate { result ->
            onMain {
                checkingUpdate = false
                when (result) {
                    is AppUpdateCheckResult.UpdateAvailable -> {
                        availableUpdate = result.update
                        setUpdateStatus(Res.string.app_update_ready, result.update.versionLabel)
                    }
                    is AppUpdateCheckResult.UpToDate -> {
                        availableUpdate = null
                        if (!silent) setUpdateStatus(Res.string.app_update_up_to_date, platform.appVersionLabel)
                    }
                    is AppUpdateCheckResult.Failed -> {
                        if (!silent) updateStatusMessage = result.reason
                    }
                }
            }
        }
    }

    fun installAvailableUpdate() {
        val update = availableUpdate ?: return
        if (updateDownloadProgress != null) return
        val active = engine.currentState.runState.toServerRunState() in ACTIVE_RUN_STATES
        if (active) {
            setUpdateStatus(Res.string.app_update_stop_server_first)
            return
        }
        updateDownloadProgress = 0L to update.sizeBytes
        setUpdateStatus(Res.string.awg_downloading_file, update.assetName)
        platform.downloadAndApplyUpdate(
            update = update,
            onProgress = { done, total ->
                onMain { updateDownloadProgress = done to total }
            },
            onDone = { msg ->
                onMain {
                    updateDownloadProgress = null
                    if (msg != null) updateStatusMessage = msg else setUpdateStatus(Res.string.app_update_launching_installer)
                }
            },
        )
    }

    fun refreshSyncBadges() {
        syncBadges = platform.loadHomeSyncBadges()
        platform.refreshHomeSyncBadges { latest ->
            onMain { syncBadges = latest }
        }
    }

    val installing = mutableStateMapOf<String, InstallProgress?>()
    val installErrors = mutableStateMapOf<String, String>()
    var installRevision by mutableIntStateOf(0)

    fun addServer(server: ServerConfig): Boolean {
        val error = platform.saveServer(server)
        if (error != null) {
            storageError = error
            return false
        }
        servers.add(0, server)
        return true
    }

    fun deleteServer(id: String) {
        val engineState = engine.currentState
        if (engineState.serverId == id && engineState.runState.toServerRunState() in ACTIVE_RUN_STATES) {
            mainScope.launch { storageError = getString(Res.string.app_stop_server_before_deleting) }
            return
        }
        val error = platform.deleteServer(id)
        if (error != null) {
            storageError = error
            return
        }
        servers.removeAll { it.id == id }
        if (filesServerId == id) {
            filesServerId = null
            filesPath = emptyList()
        }
        if (editorFile?.serverId == id) editorFile = null
        if (consoleServerId == id) consoleServerId = null
        if (detailsServerId == id) detailsServerId = null
        if (createdNotice?.first == id) createdNotice = null
    }

    fun request(version: String) =
        if (version == TML_KEY) RuntimeInstallRequest(RuntimeComponents.TMODLOADER_SERVER, "latest")
        else RuntimeInstallRequest(RuntimeComponents.TERRARIA_SERVER, version)

    fun updateServer(server: ServerConfig): Boolean {
        val error = platform.saveServer(server)
        if (error != null) {
            storageError = error
            return false
        }
        val i = servers.indexOfFirst { it.id == server.id }
        if (i >= 0) servers[i] = server
        return true
    }

    /**
     * [server] with its chosen world file checked against the world folder: a choice whose file is
     * gone is cleared and saved, so the server loads the world named after its world name.
     */
    fun validWorldSelection(server: ServerConfig): ServerConfig {
        if (server.world.selectedWorldFile == null) return server
        val names = platform.listWorldFiles(server).map { it.baseName }
        val checked = WorldFileChoice.validated(server, names)
        if (checked != server) updateServer(checked)
        return checked
    }

        fun isInstalled(version: String?): Boolean {
        @Suppress("UNUSED_VARIABLE")
        val revision = installRevision
        return version != null && engine.isRuntimeInstalled(request(version))
    }

    fun install(version: String) {
        if (version in installing) return
        installing[version] = null
        installErrors.remove(version)
        engine.installRuntime(
            request(version),
            onProgress = { progress -> onMain { if (version in installing) installing[version] = progress } },
            onResult = { result ->
                onMain {
                    installing.remove(version)
                    if (result !is EngineResult.Accepted) installErrors[version] = result.text()
                    installRevision++
                }
            },
        )
    }

    var lastStartedId by mutableStateOf<String?>(null)
    var worldGenRestartId by mutableStateOf<String?>(null)
    val watchdogRestarts = mutableListOf<kotlin.time.TimeMark>()
    var automationNote by mutableStateOf<String?>(null)

    fun ensureInstalled(version: String) {
        if (version.isEmpty() || version in installing || isInstalled(version)) return
        install(version)
    }

    fun start(requested: ServerConfig, skipDependencyCheck: Boolean = false) {
        val server = validWorldSelection(requested)
        if (createdNotice?.first == server.id) createdNotice = null
        if (!skipDependencyCheck && server.software == ServerSoftware.TMODLOADER) {
            val report = platform.checkModDependencies(server)
            if (report.hasMissing) {
                missingDepsPrompt = server to report
                return
            }
        }
        val hasWorld = platform.worldFileExists(server)
        if (hasWorld && server.automation.autoSnapshotOnStart && platform.worldSnapshotsSupported) {
            platform.createWorldSnapshot(server, automatic = true)?.let { err -> mainScope.launch { automationNote = getString(Res.string.app_prestart_backup_failed, err) } }
        }
        val result = engine.start(server)
        lastMessage = result.text()
        if (result is EngineResult.Accepted) {
            lastStartedId = server.id
            worldGenRestartId = if (!hasWorld && server.automation.restartAfterFirstWorldGen) server.id else null
        }
        consoleServerId = server.id
    }

    fun stop() {
        lastMessage = engine.stop().text()
    }

    fun forceStop() {
        pendingRestartId = null
        lastMessage = engine.forceStop().text()
    }

    fun restart(server: ServerConfig) {
        val result = engine.stop()
        lastMessage = result.text()
        if (result is EngineResult.Accepted) pendingRestartId = server.id
    }

    fun send(command: String): Boolean {
        val result = engine.sendCommand(command)
        if (result !is EngineResult.Accepted) lastMessage = result.text()
        return result is EngineResult.Accepted
    }
}

internal const val TML_KEY = "tModLoader"

internal fun installKey(server: ServerConfig): String? = if (server.software == ServerSoftware.TMODLOADER) TML_KEY else server.version

@Composable
internal fun needsInstallText(version: String): String =
    if (version == TML_KEY) stringResource(Res.string.app_install_tmodloader_first) else stringResource(Res.string.platform_needs_install, version)

internal fun EngineResult.text(): String = when (this) {
    is EngineResult.Accepted -> detail
    is EngineResult.Failed -> reason
    is EngineResult.NotAvailable -> reason
}

internal fun EngineRunState.toServerRunState(): ServerRunState = when (this) {
    EngineRunState.STOPPED -> ServerRunState.STOPPED
    EngineRunState.STARTING -> ServerRunState.STARTING
    EngineRunState.RUNNING -> ServerRunState.RUNNING
    EngineRunState.STOPPING -> ServerRunState.STOPPING
    EngineRunState.ERROR -> ServerRunState.ERROR
}

internal fun EngineState.toRunStatus(): ServerRunStatus = ServerRunStatus(
    activeServerId = serverId,
    activeServerName = serverName,
    state = runState.toServerRunState(),
    statusDetail = detail,
    startedAtMillis = startedAtMillis,
    lastExitCode = lastExitCode,
    publicAddress = publicAddress,
    tunnelState = runCatching { TunnelState.valueOf(tunnelState) }.getOrDefault(TunnelState.OFF),
    tunnelDetail = tunnelDetail,
    rssBytes = rssBytes,
    memoryLimitMb = memoryLimitMb,
    cpuPercent = cpuPercent,
    onlinePlayers = onlinePlayers,
    onlinePlayerNames = onlinePlayerNames,
)

internal fun EngineConsoleLine.toConsoleLine(): ConsoleLine = ConsoleLine(timestamp, text, isError)

internal val ACTIVE_RUN_STATES = setOf(ServerRunState.STARTING, ServerRunState.RUNNING, ServerRunState.STOPPING)

internal fun formatRamShort(bytes: Long): String {
    if (bytes <= 0L) return resString(Res.string.unit_mb, 0)
    val mb = bytes / (1024L * 1024L)
    return if (mb >= 1024L) {
        val tenths = (mb * 10L) / 1024L
        resString(Res.string.unit_gb, "${tenths / 10}.${tenths % 10}")
    } else {
        resString(Res.string.unit_mb, mb)
    }
}
