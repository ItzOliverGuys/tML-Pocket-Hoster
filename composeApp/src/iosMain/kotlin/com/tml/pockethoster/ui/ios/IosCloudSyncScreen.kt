@file:Suppress("DEPRECATION")

package com.tml.pockethoster.ui.ios

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.sync.core.DEFAULT_SYNC_SERVER_URL
import com.tml.pockethoster.sync.core.DarwinSyncCoordinator
import com.tml.pockethoster.sync.core.ServerSyncLink
import com.tml.pockethoster.sync.core.SyncAuthConfig
import com.tml.pockethoster.sync.core.SyncGroup
import com.tml.pockethoster.ui.app.LocalIsWideLayout
import com.tml.pockethoster.ui.app.PixelSectionLabel
import com.tml.pockethoster.ui.app.WorldBannerCard
import com.tml.pockethoster.ui.app.WorldCoverId
import com.tml.pockethoster.ui.app.readableDialogContainerColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tml.pockethoster.ui.res.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString
import com.tml.pockethoster.ui.formatArgs

private val DangerRed = Color(0xFFE5484D)

/**
 * Shared Servers (Cloud Group Sync + Discord OAuth) screen for iOS.
 * Mirrors Android & Desktop sync flows so iPhone, Android, and PC friends share one world seamlessly.
 */
@Composable
fun IosCloudSyncScreen(
    coordinator: DarwinSyncCoordinator,
    servers: List<ServerConfig>,
    onServersChanged: () -> Unit,
    pendingAuthCode: String? = null,
    onConsumeAuthCode: () -> Unit = {},
) {
    val strIosCopied = stringResource(Res.string.ios_copied)
    val strIosSavedSyncServerUrl = stringResource(Res.string.ios_saved_sync_server_url)
    val strIosResetToDefaultSyncServer = stringResource(Res.string.ios_reset_to_default_sync_server)
    val strIosCouldNotOpenSafariForDiscord = stringResource(Res.string.ios_could_not_open_safari_for_discord)
    val strIosInviteCode = stringResource(Res.string.ios_invite_code)
    val strIosServerIp = stringResource(Res.string.ios_server_ip)
    val strIosLinkedTo = stringResource(Res.string.ios_linked_to)
    val strIosUnlinkedServerFrom = stringResource(Res.string.ios_unlinked_server_from)
    val wide = LocalIsWideLayout.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val store = coordinator.store
    val api = coordinator.api

    var session by remember { mutableStateOf(store.loadSession()) }
    var serverUrl by remember { mutableStateOf(store.getServerUrl()) }
    var authConfig by remember { mutableStateOf(SyncAuthConfig()) }
    var authConfigVersion by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf<List<SyncGroup>>(emptyList()) }
    var links by remember { mutableStateOf<List<ServerSyncLink>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var busyMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var authRegisterMode by remember { mutableStateOf(false) }
    var showPasswordLogin by remember { mutableStateOf(false) }
    var showManualCodeBox by remember { mutableStateOf(false) }
    var manualLoginCode by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    var showCreateGroup by remember { mutableStateOf(false) }
    var showJoinGroup by remember { mutableStateOf(false) }
    var linkTargetGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var membersGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var confirmLeaveOrDelete by remember { mutableStateOf<Pair<SyncGroup, Boolean>?>(null) }

    LaunchedEffect(session, authConfigVersion) {
        if (session == null) {
            val loaded = withContext(Dispatchers.Default) {
                runCatching { api.getAuthConfig() }.getOrNull()
            }
            if (loaded != null) {
                authConfig = loaded
                if (!loaded.passwordRegisterEnabled) authRegisterMode = false
            }
        }
    }

    LaunchedEffect(pendingAuthCode) {
        val code = pendingAuthCode?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        onConsumeAuthCode()
        busyMessage = getString(Res.string.ios_completing_discord_sign_in)
        errorMessage = null
        statusMessage = null
        val res = withContext(Dispatchers.Default) {
            runCatching { api.exchangeDiscordCode(code) }
        }
        busyMessage = null
        res.onSuccess { signedIn ->
            session = signedIn
            manualLoginCode = ""
            showManualCodeBox = false
            statusMessage = getString(Res.string.ios_signed_in_as, signedIn.user.username.toString())
            refreshTick++
            onServersChanged()
        }.onFailure { err ->
            errorMessage = err.message ?: getString(Res.string.ios_discord_sign_in_failed)
        }
    }

    LaunchedEffect(session, refreshTick) {
        links = withContext(Dispatchers.Default) { store.loadAllLinks() }
        if (session == null) {
            groups = emptyList()
            return@LaunchedEffect
        }
        busyMessage = getString(Res.string.ios_loading_shared_servers)
        val res = withContext(Dispatchers.Default) { runCatching { api.listGroups() } }
        busyMessage = null
        res.onSuccess { groups = it }
            .onFailure {
                session = store.loadSession()
                errorMessage = it.message ?: getString(Res.string.ios_failed_to_load_shared_servers)
            }
    }

    fun copyText(label: String, text: String) {
        clipboard.setText(AnnotatedString(text))
        statusMessage = strIosCopied.formatArgs(label)
    }

    fun openMembers(group: SyncGroup) {
        scope.launch {
            busyMessage = getString(Res.string.ios_loading_members_of, group.name.toString())
            val res = withContext(Dispatchers.Default) { runCatching { api.getGroup(group.id) } }
            busyMessage = null
            res.onSuccess { membersGroup = it }
                .onFailure { errorMessage = it.message ?: getString(Res.string.ios_failed_to_load_group_details) }
        }
    }

    fun pullGroup(group: SyncGroup, server: ServerConfig) {
        scope.launch {
            busyMessage = getString(Res.string.ios_pulling_world_from, group.name.toString())
            errorMessage = null
            statusMessage = null
            val res = withContext(Dispatchers.Default) {
                runCatching { coordinator.pullGroupIntoServer(group, server) }
            }
            busyMessage = null
            res.onSuccess {
                statusMessage = it
                refreshTick++
                onServersChanged()
            }.onFailure { errorMessage = it.message ?: getString(Res.string.ios_pull_failed) }
        }
    }

    fun pushGroup(group: SyncGroup, server: ServerConfig) {
        scope.launch {
            busyMessage = getString(Res.string.ios_uploading_to, server.name.toString(), group.name.toString())
            errorMessage = null
            statusMessage = null
            val res = withContext(Dispatchers.Default) {
                runCatching { coordinator.pushServerToGroup(group, server) }
            }
            busyMessage = null
            res.onSuccess {
                statusMessage = it
                refreshTick++
                onServersChanged()
            }.onFailure { errorMessage = it.message ?: getString(Res.string.ios_upload_failed) }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = if (wide) 960.dp else 680.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                WorldBannerCard(
                    title = stringResource(Res.string.ios_shared_servers),
                    detail = session?.let { stringResource(Res.string.ios_signed_in_as_auto_sync_on, it.user.username.toString()) }
                        ?: stringResource(Res.string.ios_share_one_world_across_iphone_android),
                    cover = WorldCoverId.SKY,
                )
            }

            if (busyMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(busyMessage!!, style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            if (statusMessage != null) {
                item {
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            statusMessage!!,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            if (errorMessage != null) {
                item {
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            errorMessage!!,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (session == null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text(stringResource(Res.string.ios_sync_server_url)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        serverUrl = store.setServerUrl(serverUrl)
                                        authConfigVersion++
                                        statusMessage = strIosSavedSyncServerUrl
                                    },
                                    enabled = busyMessage == null,
                                ) { Text(stringResource(Res.string.ios_save_url)) }
                                if (serverUrl != DEFAULT_SYNC_SERVER_URL) {
                                    TextButton(
                                        onClick = {
                                            serverUrl = store.setServerUrl(DEFAULT_SYNC_SERVER_URL)
                                            authConfigVersion++
                                            statusMessage = strIosResetToDefaultSyncServer
                                        },
                                        enabled = busyMessage == null,
                                    ) { Text(stringResource(Res.string.ios_reset_default)) }
                                }
                            }

                            if (authConfig.discordEnabled) {
                                Button(
                                    onClick = {
                                        errorMessage = null
                                        statusMessage = null
                                        serverUrl = store.setServerUrl(serverUrl)
                                        val url = api.discordStartUrl("ios")
                                        runCatching {
                                            uriHandler.openUri(url)
                                            showManualCodeBox = true
                                        }.onFailure {
                                            errorMessage = strIosCouldNotOpenSafariForDiscord
                                        }
                                    },
                                    enabled = busyMessage == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(Res.string.ios_sign_in_with_discord))
                                }
                                val ageNote = if (authConfig.minDiscordAccountAgeDays > 0) {
                                    stringResource(Res.string.ios_day_discord_account, authConfig.minDiscordAccountAgeDays)
                                } else {
                                    stringResource(Res.string.ios_t_1_account_per_discord)
                                }
                                val guildNote = if (authConfig.requireGuild) stringResource(Res.string.ios_tmlp_server_member) else ""
                                Text(
                                    stringResource(Res.string.ios_verified_via_discord_to_prevent_spam, ageNote, guildNote),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { showManualCodeBox = !showManualCodeBox }) {
                                        Text(if (showManualCodeBox) stringResource(Res.string.ios_hide_sign_in_code) else stringResource(Res.string.ios_paste_sign_in_code))
                                    }
                                    if (authConfig.passwordLoginEnabled) {
                                        TextButton(onClick = {
                                            showPasswordLogin = !showPasswordLogin
                                            if (!authConfig.passwordRegisterEnabled) authRegisterMode = false
                                        }) {
                                            Text(if (showPasswordLogin) stringResource(Res.string.ios_hide_password) else stringResource(Res.string.ios_existing_password))
                                        }
                                    }
                                }

                                if (showManualCodeBox) {
                                    OutlinedTextField(
                                        value = manualLoginCode,
                                        onValueChange = { manualLoginCode = it },
                                        label = { Text(stringResource(Res.string.ios_one_time_discord_sign_in_code)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                busyMessage = getString(Res.string.ios_completing_discord_sign_in)
                                                errorMessage = null
                                                val res = withContext(Dispatchers.Default) {
                                                    runCatching {
                                                        store.setServerUrl(serverUrl)
                                                        api.exchangeDiscordCode(manualLoginCode.trim())
                                                    }
                                                }
                                                busyMessage = null
                                                res.onSuccess {
                                                    session = it
                                                    manualLoginCode = ""
                                                    showManualCodeBox = false
                                                    statusMessage = getString(Res.string.ios_signed_in_as, it.user.username.toString())
                                                    refreshTick++
                                                    onServersChanged()
                                                }.onFailure {
                                                    errorMessage = it.message ?: getString(Res.string.ios_invalid_or_expired_sign_in_code)
                                                }
                                            }
                                        },
                                        enabled = manualLoginCode.isNotBlank() && busyMessage == null,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(stringResource(Res.string.ios_complete_discord_sign_in))
                                    }
                                }
                            }

                            val renderPasswordForm =
                                (!authConfig.discordEnabled || showPasswordLogin) &&
                                    (authConfig.passwordLoginEnabled || authConfig.passwordRegisterEnabled)

                            if (renderPasswordForm) {
                                if (authConfig.discordEnabled) HorizontalDivider()
                                if (authConfig.passwordRegisterEnabled) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(selected = !authRegisterMode, onClick = { authRegisterMode = false }, label = { Text(stringResource(Res.string.ios_sign_in)) })
                                        FilterChip(selected = authRegisterMode, onClick = { authRegisterMode = true }, label = { Text(stringResource(Res.string.ios_create_account)) })
                                    }
                                }
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text(stringResource(Res.string.ios_username)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text(stringResource(Res.string.ios_password_min_8_chars)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val register = authRegisterMode && authConfig.passwordRegisterEnabled
                                            busyMessage = if (register) getString(Res.string.ios_creating_account) else getString(Res.string.ios_signing_in)
                                            errorMessage = null
                                            val res = withContext(Dispatchers.Default) {
                                                runCatching {
                                                    store.setServerUrl(serverUrl)
                                                    if (register) api.register(username.trim(), password)
                                                    else api.login(username.trim(), password)
                                                }
                                            }
                                            busyMessage = null
                                            res.onSuccess {
                                                session = it
                                                password = ""
                                                statusMessage = getString(Res.string.ios_signed_in_as, it.user.username.toString())
                                                refreshTick++
                                                onServersChanged()
                                            }.onFailure {
                                                errorMessage = it.message ?: getString(Res.string.ios_authentication_failed)
                                            }
                                        }
                                    },
                                    enabled = username.trim().length >= 3 && password.length >= 8 && busyMessage == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (authRegisterMode && authConfig.passwordRegisterEnabled) stringResource(Res.string.ios_create_free_account) else stringResource(Res.string.ios_sign_in))
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(onClick = { showCreateGroup = true }) {
                            Icon(Icons.Outlined.GroupAdd, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.ios_new_group))
                        }
                        OutlinedButton(onClick = { showJoinGroup = true }) {
                            Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.ios_join_code))
                        }
                        OutlinedButton(onClick = { refreshTick++ }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.ios_refresh))
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.Default) { runCatching { api.logout() } }
                                    session = null
                                    groups = emptyList()
                                    statusMessage = getString(Res.string.ios_signed_out)
                                    onServersChanged()
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.ios_sign_out))
                        }
                    }
                }

                item { PixelSectionLabel(title = stringResource(Res.string.ios_your_sync_groups), trailing = groups.size.toString()) }

                if (groups.isEmpty() && busyMessage == null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                stringResource(Res.string.ios_no_shared_groups_yet_create_a),
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(groups, key = { it.id }) { group ->
                    val link = links.firstOrNull { it.groupId == group.id }
                    val linkedServer = link?.let { l -> servers.firstOrNull { it.id == l.serverId } }
                    val isOwner = group.role == "owner"

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (group.host.active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        group.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val worldLabel = group.world.name ?: stringResource(Res.string.ios_no_world_yet)
                                    val sizeKb = group.world.sizeBytes / 1024L
                                    Text(
                                        stringResource(Res.string.ios_rev, worldLabel, group.world.revision.toString()) + if (sizeKb > 0) stringResource(Res.string.ios_kb, sizeKb) else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            group.inviteCode,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        IconButton(
                                            onClick = { copyText(strIosInviteCode.formatArgs(group.inviteCode), group.inviteCode) },
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, stringResource(Res.string.ios_copy_invite_code), Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }

                            // Host status row
                            if (group.host.active) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                stringResource(Res.string.ios_live_hosted_by, group.host.username ?: stringResource(Res.string.dsync_member)),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            group.host.address?.let { addr ->
                                                Text(addr, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        group.host.address?.let { addr ->
                                            OutlinedButton(onClick = { copyText(strIosServerIp, addr) }) {
                                                Text(stringResource(Res.string.ios_copy_ip))
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    stringResource(Res.string.ios_offline_any_member_can_start_their),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // 7-day expiry warning + Keep Alive
                            group.world.expiryWarning?.let { warn ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.error)
                                        Text(
                                            warn.message,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    busyMessage = getString(Res.string.ios_extending_cloud_backup)
                                                    val res = withContext(Dispatchers.Default) {
                                                        runCatching { api.keepAliveWorld(group.id) }
                                                    }
                                                    busyMessage = null
                                                    res.onSuccess {
                                                        statusMessage = getString(Res.string.ios_extended_for_another_30_days, group.name.toString())
                                                        refreshTick++
                                                    }.onFailure { errorMessage = it.message }
                                                }
                                            },
                                        ) { Text(stringResource(Res.string.ios_keep_alive)) }
                                    }
                                }
                            }

                            // Linked server + auto-sync interval chips
                            if (linkedServer != null && link != null) {
                                Text(
                                    stringResource(Res.string.ios_linked_server, linkedServer.name.toString()),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(Res.string.ios_auto_sync_label),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    ServerSyncLink.INTERVAL_OPTIONS.forEach { mins ->
                                        FilterChip(
                                            selected = link.syncIntervalMinutes == mins,
                                            onClick = {
                                                store.saveLink(link.copy(syncIntervalMinutes = mins))
                                                links = store.loadAllLinks()
                                                onServersChanged()
                                            },
                                            label = { Text(if (mins == 0) stringResource(Res.string.ios_stop_only) else stringResource(Res.string.duration_minutes, mins)) },
                                        )
                                    }
                                }
                            }

                            // Group actions
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(onClick = { linkTargetGroup = group }) {
                                    Icon(Icons.Outlined.Link, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (linkedServer == null) stringResource(Res.string.ios_link_server) else stringResource(Res.string.ios_change_server))
                                }
                                if (linkedServer != null) {
                                    OutlinedButton(onClick = { pullGroup(group, linkedServer) }, enabled = busyMessage == null) {
                                        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(Res.string.ios_pull_world))
                                    }
                                    OutlinedButton(onClick = { pushGroup(group, linkedServer) }, enabled = busyMessage == null) {
                                        Icon(Icons.Outlined.CloudUpload, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(Res.string.ios_push_world))
                                    }
                                }
                                OutlinedButton(onClick = { openMembers(group) }) {
                                    Icon(Icons.Outlined.Groups, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(Res.string.ios_members))
                                }
                                TextButton(
                                    onClick = { confirmLeaveOrDelete = group to isOwner },
                                    colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                                ) {
                                    Icon(
                                        if (isOwner) Icons.Outlined.Delete else Icons.AutoMirrored.Outlined.ExitToApp,
                                        null,
                                        Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isOwner) stringResource(Res.string.files_action_delete) else stringResource(Res.string.ios_leave))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroup) {
        var name by remember { mutableStateOf("") }
        var worldName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.ios_create_sync_group)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(Res.string.ios_group_name)) }, singleLine = true)
                    OutlinedTextField(value = worldName, onValueChange = { worldName = it }, label = { Text(stringResource(Res.string.ios_world_name_optional)) }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCreateGroup = false
                        scope.launch {
                            busyMessage = getString(Res.string.ios_creating_group)
                            val res = withContext(Dispatchers.Default) {
                                runCatching { api.createGroup(name.trim(), software = "terraria", worldName = worldName.trim().ifEmpty { null }) }
                            }
                            busyMessage = null
                            res.onSuccess { grp ->
                                copyText(getString(Res.string.ios_invite_code, grp.inviteCode), grp.inviteCode)
                                refreshTick++
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = name.isNotBlank(),
                ) { Text(stringResource(Res.string.nav_create)) }
            },
            dismissButton = { TextButton(onClick = { showCreateGroup = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    if (showJoinGroup) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJoinGroup = false },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.ios_join_sync_group)) },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase() },
                    label = { Text(stringResource(Res.string.ios_t_8_character_invite_code)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJoinGroup = false
                        scope.launch {
                            busyMessage = getString(Res.string.ios_joining_group)
                            val res = withContext(Dispatchers.Default) { runCatching { api.joinGroup(code.trim()) } }
                            busyMessage = null
                            res.onSuccess { grp ->
                                statusMessage = getString(Res.string.ios_joined_link_a_local_server_to, grp.name.toString())
                                refreshTick++
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = code.trim().length >= 6,
                ) { Text(stringResource(Res.string.ios_join)) }
            },
            dismissButton = { TextButton(onClick = { showJoinGroup = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    linkTargetGroup?.let { grp ->
        val currentLink = links.firstOrNull { it.groupId == grp.id }
        AlertDialog(
            onDismissRequest = { linkTargetGroup = null },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.ios_link_server_to, grp.name.toString())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (servers.isEmpty()) {
                        Text(stringResource(Res.string.ios_create_a_local_server_first_on))
                    } else {
                        servers.forEach { srv ->
                            val isCurrent = currentLink?.serverId == srv.id
                            OutlinedButton(
                                onClick = {
                                    currentLink?.let { store.removeLinkForServer(it.serverId) }
                                    store.saveLink(
                                        ServerSyncLink(
                                            serverId = srv.id,
                                            groupId = grp.id,
                                            groupName = grp.name,
                                            syncIntervalMinutes = currentLink?.syncIntervalMinutes
                                                ?: ServerSyncLink.DEFAULT_SYNC_INTERVAL_MINUTES,
                                        ),
                                    )
                                    linkTargetGroup = null
                                    statusMessage = strIosLinkedTo.formatArgs(srv.name.toString(), grp.name.toString())
                                    refreshTick++
                                    onServersChanged()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (isCurrent) stringResource(Res.string.ios_linked, srv.name.toString()) else srv.name)
                            }
                        }
                    }
                    if (currentLink != null) {
                        TextButton(
                            onClick = {
                                store.removeLinkForServer(currentLink.serverId)
                                linkTargetGroup = null
                                statusMessage = strIosUnlinkedServerFrom.formatArgs(grp.name.toString())
                                refreshTick++
                                onServersChanged()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                        ) { Text(stringResource(Res.string.ios_unlink_current_server)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { linkTargetGroup = null }) { Text(stringResource(Res.string.files_close)) } },
        )
    }

    membersGroup?.let { grp ->
        val isOwner = grp.role == "owner"
        AlertDialog(
            onDismissRequest = { membersGroup = null },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.ios_members_2, grp.name.toString(), grp.members.size)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    grp.members.forEach { m ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "@${m.username}" + if (m.role == "owner") stringResource(Res.string.ios_owner) else "",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (isOwner && m.role != "owner") {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            busyMessage = getString(Res.string.ios_removing, m.username.toString())
                                            val res = withContext(Dispatchers.Default) {
                                                runCatching { api.removeMember(grp.id, m.id); api.getGroup(grp.id) }
                                            }
                                            busyMessage = null
                                            res.onSuccess { membersGroup = it }
                                                .onFailure { errorMessage = it.message }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.PersonRemove, stringResource(Res.string.ios_remove_member), tint = DangerRed)
                                }
                            }
                        }
                    }
                    if (isOwner) {
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    busyMessage = getString(Res.string.ios_rotating_invite_code)
                                    val res = withContext(Dispatchers.Default) { runCatching { api.rotateInvite(grp.id) } }
                                    busyMessage = null
                                    res.onSuccess { newCode ->
                                        copyText(getString(Res.string.ios_new_invite_code, newCode), newCode)
                                        membersGroup = grp.copy(inviteCode = newCode)
                                        refreshTick++
                                    }.onFailure { errorMessage = it.message }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.VpnKey, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.ios_rotate_invite_code))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { membersGroup = null }) { Text(stringResource(Res.string.files_close)) } },
        )
    }

    confirmLeaveOrDelete?.let { (grp, isDelete) ->
        AlertDialog(
            onDismissRequest = { confirmLeaveOrDelete = null },
            containerColor = readableDialogContainerColor(),
            title = { Text(if (isDelete) stringResource(Res.string.ftab_delete, grp.name.toString()) else stringResource(Res.string.ios_leave_2, grp.name.toString())) },
            text = {
                Text(
                    if (isDelete) stringResource(Res.string.ios_this_permanently_deletes_the_cloud_group)
                    else stringResource(Res.string.ios_you_will_lose_access_to_this),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLeaveOrDelete = null
                        scope.launch {
                            busyMessage = if (isDelete) getString(Res.string.ios_deleting_group) else getString(Res.string.ios_leaving_group)
                            val res = withContext(Dispatchers.Default) {
                                runCatching {
                                    if (isDelete) api.deleteGroup(grp.id) else api.leaveGroup(grp.id)
                                    store.getLinkForGroup(grp.id)?.let { store.removeLinkForServer(it.serverId) }
                                }
                            }
                            busyMessage = null
                            res.onSuccess {
                                statusMessage = if (isDelete) getString(Res.string.ios_deleted, grp.name.toString()) else getString(Res.string.ios_left, grp.name.toString())
                                refreshTick++
                                onServersChanged()
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                ) { Text(if (isDelete) stringResource(Res.string.files_action_delete) else stringResource(Res.string.ios_leave)) }
            },
            dismissButton = { TextButton(onClick = { confirmLeaveOrDelete = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
