@file:OptIn(ExperimentalTime::class)

package com.tml.pockethoster.ui.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.service.ConsoleLine
import com.tml.pockethoster.service.ServerRunState
import com.tml.pockethoster.service.ServerRunStatus
import com.tml.pockethoster.ui.components.FitText
import com.tml.pockethoster.ui.components.RunControls
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.theme.AppThemeStyle
import com.tml.pockethoster.ui.theme.LocalAppAppearance
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import com.tml.pockethoster.ui.resString
import kotlin.math.roundToInt

private val ConsoleBg = Color(0xFF060A09)
private val ConsoleBorder = Color(0xFF1F2B24)
private val ConsoleError = Color(0xFFF87171)
private val ConsoleCommand = Color(0xFFB4F04A)
private val ConsoleHoster = Color(0xFF60A5FA)
private val ConsoleText = Color(0xFFE2EAE0)
private val ConsoleDim = Color(0xFF7A8C78)
private val DangerRed = Color(0xFFE5484D)

private val QUICK_COMMANDS = listOf("playing", "save", "dawn", "dusk", "noon", "midnight", "version", "help", "exit")

@Composable
internal fun EngineConsoleScreen(
    server: ServerConfig,
    state: AppState,
    runStatus: ServerRunStatus,
    lines: List<ConsoleLine>,
    onBack: () -> Unit,
) {
    val strEconsoleStartTheServerFirstBeforeSending = stringResource(Res.string.econsole_start_the_server_first_before_sending)
    val clipboard = LocalClipboardManager.current
    val pixel = LocalAppAppearance.current.style == AppThemeStyle.PIXEL
    val isThisServerActive = runStatus.activeServerId == server.id
    val isThisServerBusy = isThisServerActive && runStatus.state in ACTIVE_RUN_STATES
    val anyOtherRunning = runStatus.activeServerId != null && !isThisServerActive && runStatus.state in ACTIVE_RUN_STATES
    val runState = if (isThisServerActive) runStatus.state else ServerRunState.STOPPED
    val controls = RunControls.of(runState, isThisServer = true)

    var commandText by remember(server.id) { mutableStateOf("") }
    var localLines by remember(server.id) { mutableStateOf<List<ConsoleLine>>(emptyList()) }
    var clearedCount by remember(server.id) { mutableIntStateOf(0) }
    var showSearch by remember(server.id) { mutableStateOf(false) }
    var filterQuery by remember(server.id) { mutableStateOf("") }
    var errorsOnly by remember(server.id) { mutableStateOf(false) }
    var showPlayersDialog by remember(server.id) { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    val commandHistory = remember(server.id) { mutableStateListOf<String>() }
    var historyIndex by remember(server.id) { mutableIntStateOf(-1) }

    val rawLines = remember(lines, localLines, clearedCount) {
        val combined = lines + localLines
        if (clearedCount in 1..combined.size) combined.drop(clearedCount) else combined
    }
    val displayLines = remember(rawLines, filterQuery, errorsOnly) {
        val q = filterQuery.trim().lowercase()
        rawLines.filter { entry ->
            val errOk = !errorsOnly || entry.isError
            val qOk = q.isEmpty() || entry.text.lowercase().contains(q)
            errOk && qOk
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(displayLines.size, displayLines.lastOrNull()?.text) {
        if (displayLines.isNotEmpty() && !showSearch) {
            runCatching { listState.scrollToItem(displayLines.lastIndex) }
        }
    }
    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(1_500L)
            copiedNotice = false
        }
    }

    var nowMs by remember(runStatus.startedAtMillis) { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(isThisServerActive, runState) {
        if (isThisServerActive && runState == ServerRunState.RUNNING) {
            while (true) {
                nowMs = Clock.System.now().toEpochMilliseconds()
                delay(15_000L)
            }
        }
    }

    fun appMessage(msg: String) {
        localLines = (localLines + ConsoleLine("--:--:--", "[Pocket Hoster] $msg", isError = false)).takeLast(120)
    }

    fun submitCommand(cmd: String = commandText) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return
        if (commandHistory.firstOrNull() != trimmed) {
            commandHistory.add(0, trimmed)
            if (commandHistory.size > 50) commandHistory.removeLast()
        }
        historyIndex = -1
        commandText = ""
        if (isThisServerActive && runState == ServerRunState.RUNNING) {
            if (!state.send(trimmed)) {
                state.lastMessage?.let(::appMessage)
            }
        } else {
            appMessage(strEconsoleStartTheServerFirstBeforeSending)
        }
    }

    if (showPlayersDialog && isThisServerActive) {
        PlayersModerationDialog(
            serverName = server.name,
            onlinePlayers = runStatus.onlinePlayers,
            maxPlayers = server.world.maxPlayers,
            playerNames = runStatus.onlinePlayerNames,
            onSendCommand = { cmd -> state.send(cmd) },
            onDismiss = { showPlayersDialog = false },
        )
    }

    val key = installKey(server)
    val installed = state.isInstalled(key)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header bar
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back), tint = MaterialTheme.colorScheme.onSurface)
            }
            if (pixel) {
                PixelToolHeading(
                    title = server.name,
                    icon = Res.drawable.pixel_terminal,
                    detail = if (isThisServerActive) (runStatus.statusDetail ?: stringResource(runState.labelRes())) else stringResource(Res.string.econsole_stopped),
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    FitText(server.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = if (isThisServerActive) (runStatus.statusDetail ?: stringResource(runState.labelRes())) else stringResource(Res.string.econsole_stopped),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { state.detailsServerId = server.id }) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(Res.string.econsole_server_settings), tint = MaterialTheme.colorScheme.onSurface)
            }
        }

        // Action Buttons Row
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { state.start(server) },
                enabled = controls.showStart && !anyOtherRunning && installed,
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(Res.string.action_start), fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { state.stop() },
                enabled = isThisServerActive && controls.stopEnabled,
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(Res.string.action_stop))
            }
            OutlinedButton(
                onClick = { state.restart(server) },
                enabled = isThisServerActive && controls.restartEnabled,
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.RestartAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(Res.string.action_restart))
            }
            if (state.platform.forceStopSupported) {
                OutlinedButton(
                    onClick = { state.forceStop() },
                    enabled = isThisServerBusy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(Res.string.force_stop))
                }
            }
        }

        // Install card when runtime isn't installed yet
        if (!installed && key != null) {
            InstallCard(state = state, version = key)
        }

        // Public IP / Telemetry Bar
        val addr = runStatus.publicAddress?.takeIf { isThisServerActive && it.isNotBlank() }
            ?: server.publicIp.takeIf { it.enabled }?.publicEndpoint(server.world.port)
        if (addr != null || (isThisServerActive && runState == ServerRunState.RUNNING)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (addr != null) {
                    Surface(
                        onClick = {
                            clipboard.setText(AnnotatedString(addr))
                            copiedNotice = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Public, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(if (copiedNotice) stringResource(Res.string.ss_public_ip_copied, addr) else stringResource(Res.string.econsole_public_ip, addr), style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (isThisServerActive && runState == ServerRunState.RUNNING) {
                    val ramText = if (runStatus.rssBytes > 0L) {
                        val cap = if (runStatus.memoryLimitMb > 0) " / ${memoryLabel(runStatus.memoryLimitMb)}" else ""
                        "${formatRamShort(runStatus.rssBytes)}$cap"
                    } else stringResource(Res.string.econsole_measuring)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Outlined.Memory, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(ramText, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    val cpuText = if (runStatus.cpuPercent >= 0f) {
                        stringResource(Res.string.cpu_usage_device, runStatus.cpuPercent.roundToInt())
                    } else stringResource(Res.string.cpu_usage_measuring)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Outlined.Speed, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(cpuText, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Surface(
                        onClick = { showPlayersDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Outlined.Groups, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(Res.string.econsole_players_count, runStatus.onlinePlayers, server.world.maxPlayers), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (runStatus.startedAtMillis > 0L) {
                        val sec = ((nowMs - runStatus.startedAtMillis) / 1000L).coerceAtLeast(0L)
                        val up = if (sec < 60) stringResource(Res.string.duration_seconds, sec) else if (sec < 3600) stringResource(Res.string.duration_minutes, sec / 60) else stringResource(Res.string.duration_hours_minutes, sec / 3600, (sec % 3600) / 60)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Outlined.Schedule, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(up, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        // Terminal toolbar (Live Terminal + Search + Errors-only + Clear + Copy All)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isThisServerBusy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant),
            )
            Text(stringResource(Res.string.econsole_live_terminal), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.weight(1f))
            FilterChip(
                selected = errorsOnly,
                onClick = { errorsOnly = !errorsOnly },
                label = { FitText(stringResource(Res.string.econsole_errors_only), fontSize = 12.sp) },
            )
            IconButton(onClick = {
                showSearch = !showSearch
                if (!showSearch) filterQuery = ""
            }) {
                Icon(if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search, contentDescription = stringResource(Res.string.econsole_filter_console), modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = { clearedCount = (lines + localLines).size }) {
                Icon(Icons.Outlined.ClearAll, contentDescription = stringResource(Res.string.econsole_clear_view), modifier = Modifier.size(19.dp))
            }
            IconButton(
                onClick = {
                    val dump = displayLines.joinToString("\n") { "[${it.timestamp}] ${it.text}" }
                    clipboard.setText(AnnotatedString(dump))
                    copiedNotice = true
                },
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(Res.string.econsole_copy_console), modifier = Modifier.size(19.dp))
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { FitText(stringResource(Res.string.econsole_filter_console_lines_e_g_error)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (filterQuery.isNotEmpty()) {
                        IconButton(onClick = { filterQuery = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(Res.string.econsole_clear_filter))
                        }
                    }
                },
            )
        }

        // Terminal output box
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = ConsoleBg,
            border = BorderStroke(1.dp, ConsoleBorder),
        ) {
            if (displayLines.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (filterQuery.isNotBlank() || errorsOnly) stringResource(Res.string.econsole_no_log_lines_match_the_active) else stringResource(Res.string.econsole_press_start_to_boot_and_stream, server.name.toString()),
                        color = ConsoleDim,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(displayLines) { line ->
                        val color = when {
                            line.isError -> ConsoleError
                            line.text.startsWith(">") -> ConsoleCommand
                            line.text.startsWith("[Pocket Hoster]") || line.text.startsWith("[Cloud Sync]") -> ConsoleHoster
                            else -> ConsoleText
                        }
                        Text(
                            text = "[${line.timestamp}] ${line.text}",
                            color = color,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        // Quick command chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QUICK_COMMANDS.forEach { cmd ->
                Surface(
                    onClick = { submitCommand(cmd) },
                    enabled = isThisServerActive && runState == ServerRunState.RUNNING,
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = cmd,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = if (isThisServerActive && runState == ServerRunState.RUNNING) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }

        // Command input with Enter-to-send & Up/Down command history
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                placeholder = { FitText(stringResource(Res.string.econsole_type_command_and_press_enter_e)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitCommand() }),
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.Enter, Key.NumPadEnter -> {
                                submitCommand()
                                true
                            }
                            Key.DirectionUp -> {
                                if (commandHistory.isNotEmpty()) {
                                    val next = (historyIndex + 1).coerceAtMost(commandHistory.lastIndex)
                                    historyIndex = next
                                    commandText = commandHistory[next]
                                }
                                true
                            }
                            Key.DirectionDown -> {
                                if (historyIndex > 0) {
                                    historyIndex--
                                    commandText = commandHistory[historyIndex]
                                } else {
                                    historyIndex = -1
                                    commandText = ""
                                }
                                true
                            }
                            else -> false
                        }
                    },
            )
            Surface(
                onClick = { submitCommand() },
                enabled = commandText.isNotBlank() && isThisServerActive && runState == ServerRunState.RUNNING,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(Res.string.econsole_send_command), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@Composable
internal fun InstallCard(state: AppState, version: String) {
    val progress = state.installing[version]
    val inProgress = version in state.installing
    val error = state.installErrors[version]
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (version == TML_KEY) stringResource(Res.string.econsole_tmodloader_runtime_required) else stringResource(Res.string.econsole_terraria_required, version.toString()),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = progress?.file?.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.awg_downloading_file, it) } ?: if (inProgress) stringResource(Res.string.econsole_downloading_2) else stringResource(Res.string.econsole_download_once_and_reuse_across_all),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = { state.install(version) }, enabled = !inProgress) {
                    Text(if (inProgress) stringResource(Res.string.linux_setup_installing) else stringResource(Res.string.recommendation_install_confirm))
                }
            }
            if (inProgress) {
                val total = progress?.bytesTotal ?: 0L
                val done = progress?.bytesDone ?: 0L
                if (total > 0L) {
                    LinearProgressIndicator(progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("${mb(done)} / ${mb(total)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            if (error != null) {
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

internal fun mb(bytes: Long): String {
    val tenths = (bytes * 10L) / (1024L * 1024L)
    return resString(Res.string.unit_mb, "${tenths / 10}.${tenths % 10}")
}
