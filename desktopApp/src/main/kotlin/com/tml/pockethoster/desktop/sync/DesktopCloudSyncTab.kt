package com.tml.pockethoster.desktop.sync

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExitToApp
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VpnKey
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.desktop.DesktopPaths
import com.tml.pockethoster.desktop.mods.DesktopWorkshopBridge
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.ui.app.LocalIsWideLayout
import com.tml.pockethoster.ui.app.PixelSectionLabel
import com.tml.pockethoster.ui.app.WorldBannerCard
import com.tml.pockethoster.ui.app.WorldCoverId
import com.tml.pockethoster.ui.app.readableDialogContainerColor
import java.awt.Desktop
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tml.pockethoster.ui.res.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString
import com.tml.pockethoster.ui.formatArgs

private val DangerRed = Color(0xFFE5484D)

@Composable
fun DesktopCloudSyncTab(
    paths: DesktopPaths,
    workshop: DesktopWorkshopBridge,
    servers: List<ServerConfig>,
    onServersChanged: () -> Unit,
    coordinator: DesktopSyncCoordinator? = null,
) {
    val strDsyncCopiedInviteCode = stringResource(Res.string.dsync_copied_invite_code)
    val strDsyncUnlinked = stringResource(Res.string.dsync_unlinked)
    val strIosLinkedTo = stringResource(Res.string.ios_linked_to)
    val wide = LocalIsWideLayout.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val syncCoordinator = remember(paths, workshop, coordinator) {
        coordinator ?: DesktopSyncCoordinator(paths = paths, workshop = workshop)
    }
    val store = syncCoordinator.store
    val api = syncCoordinator.api

    var session by remember { mutableStateOf(store.loadSession()) }
    var serverUrl by remember { mutableStateOf(store.getServerUrl()) }
    var groups by remember { mutableStateOf<List<SyncGroup>>(emptyList()) }
    var links by remember { mutableStateOf<List<ServerSyncLink>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var busyMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var authRegisterMode by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var authConfig by remember { mutableStateOf(SyncAuthConfig()) }
    var showPasswordLogin by remember { mutableStateOf(false) }
    var showManualCodeBox by remember { mutableStateOf(false) }
    var manualLoginCode by remember { mutableStateOf("") }
    var discordLoginJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { discordLoginJob?.cancel() }
    }

    LaunchedEffect(session, serverUrl) {
        if (session == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    store.setServerUrl(serverUrl)
                    api.getAuthConfig()
                }.getOrNull()
            }
            if (loaded != null) {
                authConfig = loaded
                if (!loaded.passwordRegisterEnabled) authRegisterMode = false
            }
        }
    }

    var showCreateGroup by remember { mutableStateOf(false) }
    var showJoinGroup by remember { mutableStateOf(false) }
    var linkTargetGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var membersGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var confirmLeaveOrDelete by remember { mutableStateOf<Pair<SyncGroup, Boolean>?>(null) }

    LaunchedEffect(session, refreshTick) {
        links = withContext(Dispatchers.IO) { store.loadAllLinks() }
        if (session == null) {
            groups = emptyList()
            return@LaunchedEffect
        }
        busyMessage = getString(Res.string.dsync_loading_shared_server_groups)
        val res = withContext(Dispatchers.IO) { runCatching { api.listGroups() } }
        busyMessage = null
        res.onSuccess { groups = it }
            .onFailure { errorMessage = it.message ?: getString(Res.string.dsync_failed_to_load_sync_groups) }
    }

    fun openMembers(group: SyncGroup) {
        scope.launch {
            busyMessage = getString(Res.string.ios_loading_members_of, group.name.toString())
            val res = withContext(Dispatchers.IO) { runCatching { api.getGroup(group.id) } }
            busyMessage = null
            res.onSuccess { membersGroup = it }
                .onFailure { errorMessage = it.message ?: getString(Res.string.ios_failed_to_load_group_details) }
        }
    }

    fun pullGroupIntoServer(group: SyncGroup, server: ServerConfig) {
        scope.launch {
            busyMessage = getString(Res.string.dsync_downloading_world_mods_from, group.name.toString())
            errorMessage = null
            statusMessage = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val existingLink = store.getLinkForServer(server.id)
                    val tmpZip = File(paths.runDir.apply { mkdirs() }, "sync-pull-${UUID.randomUUID()}.zip")
                    try {
                        val dl = api.downloadWorld(group.id, tmpZip, ifNoneMatchSha256 = existingLink?.localWorldSha256)
                        if (!dl.notModified && tmpZip.isFile) {
                            WorldSyncPacker.extractWorldBundle(
                                zipFile = tmpZip,
                                worldsDir = paths.worldsDir(server.id).apply { mkdirs() },
                                modConfigsDir = paths.modConfigsDir(server.id).apply { mkdirs() },
                            )
                        }
                        var modRev = existingLink?.localModManifestRevision ?: 0
                        if (server.software == ServerSoftware.TMODLOADER) {
                            modRev = syncCoordinator.pullModsIntoServer(group.id, server) { m, _ ->
                                busyMessage = m
                            }
                        }
                        store.saveLink(
                            ServerSyncLink(
                                serverId = server.id,
                                groupId = group.id,
                                groupName = group.name,
                                localWorldRevision = dl.revision,
                                localWorldSha256 = dl.sha256,
                                localModManifestRevision = modRev,
                                syncIntervalMinutes = existingLink?.syncIntervalMinutes ?: ServerSyncLink.DEFAULT_SYNC_INTERVAL_MINUTES,
                                lastSyncedAtMillis = System.currentTimeMillis(),
                            ),
                        )
                        if (dl.notModified) getString(Res.string.dsync_already_up_to_date_with_rev, group.name.toString(), dl.revision.toString())
                        else getString(Res.string.dsync_pulled_rev_world_mods_from_into, dl.revision.toString(), group.name.toString(), server.name.toString())
                    } finally {
                        tmpZip.delete()
                    }
                }
            }
            busyMessage = null
            res.onSuccess {
                statusMessage = it
                refreshTick++
                onServersChanged()
            }.onFailure {
                errorMessage = it.message ?: getString(Res.string.ios_pull_failed)
            }
        }
    }

    fun pushServerToGroup(group: SyncGroup, server: ServerConfig) {
        scope.launch {
            busyMessage = getString(Res.string.dsync_uploading_world_mods_to, server.name.toString(), group.name.toString())
            errorMessage = null
            statusMessage = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val existingLink = store.getLinkForServer(server.id)
                    val tmpZip = File(paths.runDir.apply { mkdirs() }, "sync-push-${UUID.randomUUID()}.zip")
                    try {
                        val packed = WorldSyncPacker.packWorldBundle(
                            worldsDir = paths.worldsDir(server.id),
                            modConfigsDir = paths.modConfigsDir(server.id),
                            worldFileName = TerrariaServerConfigText.worldFileName(server),
                            outputZip = tmpZip,
                        ) ?: throw IllegalStateException(getString(Res.string.dsync_no_world_file_found_yet_for, server.name.toString()))
                        val claim = api.claimHost(group.id, address = null)
                        try {
                            val upload = api.uploadWorld(
                                groupId = group.id,
                                leaseToken = claim.leaseToken,
                                bundle = packed,
                                baseRevision = claim.worldRevision,
                                worldName = server.world.worldName,
                            )
                            var modRev = claim.modManifestRevision
                            if (server.software == ServerSoftware.TMODLOADER) {
                                modRev = syncCoordinator.pushModsFromServer(group.id, server, claim.leaseToken) { m, _ ->
                                    busyMessage = m
                                }
                            }
                            store.saveLink(
                                ServerSyncLink(
                                    serverId = server.id,
                                    groupId = group.id,
                                    groupName = group.name,
                                    localWorldRevision = upload.revision,
                                    localWorldSha256 = upload.sha256,
                                    localModManifestRevision = modRev,
                                    syncIntervalMinutes = existingLink?.syncIntervalMinutes ?: ServerSyncLink.DEFAULT_SYNC_INTERVAL_MINUTES,
                                    lastSyncedAtMillis = System.currentTimeMillis(),
                                ),
                            )
                            getString(Res.string.dsync_uploaded_to_rev, server.name.toString(), group.name.toString(), upload.revision.toString())
                        } finally {
                            runCatching { api.releaseHost(group.id, claim.leaseToken) }
                        }
                    } finally {
                        tmpZip.delete()
                    }
                }
            }
            busyMessage = null
            res.onSuccess {
                statusMessage = it
                refreshTick++
                onServersChanged()
            }.onFailure {
                errorMessage = it.message ?: getString(Res.string.dsync_push_failed)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = if (wide) 1040.dp else 680.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                WorldBannerCard(
                    title = stringResource(Res.string.ios_shared_servers),
                    detail = session?.let { stringResource(Res.string.dsync_signed_in_as_auto_sync_enabled, it.user.username.toString()) }
                        ?: stringResource(Res.string.dsync_sync_worlds_modconfigs_workshop_custom_tmod),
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
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(statusMessage!!, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            if (errorMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(errorMessage!!, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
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
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text(stringResource(Res.string.ios_sync_server_url)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (authConfig.discordEnabled) {
                                Button(
                                    onClick = {
                                        discordLoginJob?.cancel()
                                        discordLoginJob = scope.launch {
                                            busyMessage = getString(Res.string.dsync_waiting_for_discord_sign_in_in)
                                            errorMessage = null
                                            statusMessage = null
                                            val res = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    store.setServerUrl(serverUrl)
                                                    val code = awaitDesktopDiscordCallback { port ->
                                                        val url = api.discordStartUrl(client = "desktop", desktopPort = port)
                                                        openExternalBrowser(url)
                                                    }
                                                    api.exchangeDiscordCode(code)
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
                                            }.onFailure { err ->
                                                if (err !is kotlinx.coroutines.CancellationException) {
                                                    errorMessage = err.message ?: getString(Res.string.ios_discord_sign_in_failed)
                                                    showManualCodeBox = true
                                                }
                                            }
                                        }
                                    },
                                    enabled = busyMessage == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(Res.string.ios_sign_in_with_discord))
                                }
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
                                    if (discordLoginJob?.isActive == true) {
                                        TextButton(onClick = {
                                            discordLoginJob?.cancel()
                                            busyMessage = null
                                        }) { Text(stringResource(Res.string.cancel)) }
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
                                                val res = withContext(Dispatchers.IO) {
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
                                if (authConfig.discordEnabled) {
                                    HorizontalDivider()
                                }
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
                                    label = { Text(stringResource(Res.string.dsync_password)) },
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
                                            val res = withContext(Dispatchers.IO) {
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
                                    enabled = username.isNotBlank() && password.length >= 6 && busyMessage == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (authRegisterMode && authConfig.passwordRegisterEnabled) stringResource(Res.string.dsync_register_sign_in) else stringResource(Res.string.ios_sign_in))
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
                            Text(stringResource(Res.string.dsync_join_via_invite_code))
                        }
                        OutlinedButton(onClick = { refreshTick++ }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.ios_refresh))
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { api.logout() } }
                                    session = null
                                    groups = emptyList()
                                    statusMessage = getString(Res.string.ios_signed_out)
                                    onServersChanged()
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.Logout, null, Modifier.size(18.dp))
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
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = stringResource(Res.string.dsync_no_sync_groups_yet_create_a),
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(groups, key = { it.id }) { group ->
                        val activeLink = links.firstOrNull { it.groupId == group.id }
                        val linkedServer = activeLink?.let { l -> servers.firstOrNull { it.id == l.serverId } }
                        val isOwner = session?.user?.id == group.ownerId || group.role.equals("owner", ignoreCase = true)

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(group.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = stringResource(Res.string.dsync_world_rev_role, group.software.uppercase(), group.world.revision.toString(), group.role) +
                                                if (group.host.active) stringResource(Res.string.dsync_hosted_by_suffix, group.host.username ?: stringResource(Res.string.dsync_member)) else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (group.host.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(group.inviteCode, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                                            IconButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(group.inviteCode))
                                                    statusMessage = strDsyncCopiedInviteCode.formatArgs(group.inviteCode)
                                                },
                                                modifier = Modifier.size(26.dp),
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(Res.string.ios_copy_invite_code), modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }

                                group.world.expiryWarning?.let { warn ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = Color(0xFFEAB308).copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, Color(0xFFEAB308).copy(alpha = 0.4f)),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(warn.message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        val res = withContext(Dispatchers.IO) { runCatching { api.keepAliveWorld(group.id) } }
                                                        res.onSuccess {
                                                            statusMessage = getString(Res.string.dsync_extended_cloud_world_retention_for, group.name.toString())
                                                            refreshTick++
                                                        }.onFailure { errorMessage = it.message }
                                                    }
                                                },
                                            ) { Text(stringResource(Res.string.ios_keep_alive)) }
                                        }
                                    }
                                }

                                if (linkedServer != null && activeLink != null) {
                                    Text(
                                        text = stringResource(Res.string.dsync_linked_to_local_server_local_rev, linkedServer.name.toString(), activeLink.localWorldRevision),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(stringResource(Res.string.dsync_auto_upload), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        ServerSyncLink.INTERVAL_OPTIONS.forEach { mins ->
                                            FilterChip(
                                                selected = activeLink.syncIntervalMinutes == mins,
                                                onClick = {
                                                    store.saveLink(activeLink.copy(syncIntervalMinutes = mins))
                                                    refreshTick++
                                                    onServersChanged()
                                                },
                                                label = { Text(if (mins == 0) stringResource(Res.string.sset_sync_on_stop_only) else stringResource(Res.string.duration_minutes, mins)) },
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(onClick = { pullGroupIntoServer(group, linkedServer) }, enabled = busyMessage == null) {
                                            Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(stringResource(Res.string.dsync_pull_world_mods))
                                        }
                                        OutlinedButton(onClick = { pushServerToGroup(group, linkedServer) }, enabled = busyMessage == null) {
                                            Icon(Icons.Outlined.CloudUpload, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(stringResource(Res.string.dsync_push_world_mods))
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                store.removeLinkForServer(linkedServer.id)
                                                statusMessage = strDsyncUnlinked.formatArgs(linkedServer.name.toString())
                                                refreshTick++
                                                onServersChanged()
                                            },
                                        ) { Text(stringResource(Res.string.dsync_unlink)) }
                                    }
                                } else {
                                    OutlinedButton(onClick = { linkTargetGroup = group }, enabled = servers.isNotEmpty()) {
                                        Icon(Icons.Outlined.Link, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (servers.isEmpty()) stringResource(Res.string.dsync_create_a_local_server_first) else stringResource(Res.string.dsync_link_to_a_local_server))
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                                // Group Management Actions (Members, Rotate Invite, Leave / Delete)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(onClick = { openMembers(group) }) {
                                        Icon(Icons.Outlined.Groups, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(stringResource(Res.string.ios_members))
                                    }
                                    if (isOwner) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    busyMessage = getString(Res.string.ios_rotating_invite_code)
                                                    val res = withContext(Dispatchers.IO) { runCatching { api.rotateInvite(group.id) } }
                                                    busyMessage = null
                                                    res.onSuccess { code ->
                                                        statusMessage = getString(Res.string.dsync_new_invite_code_for, group.name.toString(), code)
                                                        refreshTick++
                                                    }.onFailure { errorMessage = it.message }
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Outlined.VpnKey, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(stringResource(Res.string.dsync_rotate_invite))
                                        }
                                        OutlinedButton(
                                            onClick = { confirmLeaveOrDelete = group to true },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
                                        ) {
                                            Icon(Icons.Outlined.Delete, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(stringResource(Res.string.dsync_delete_group))
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { confirmLeaveOrDelete = group to false },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
                                        ) {
                                            Icon(Icons.Outlined.ExitToApp, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(stringResource(Res.string.dsync_leave_group))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroup) {
        var groupName by remember { mutableStateOf("") }
        var isTml by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.ios_create_sync_group)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = groupName, onValueChange = { groupName = it }, label = { Text(stringResource(Res.string.ios_group_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isTml, onClick = { isTml = true }, label = { Text("tModLoader") })
                        FilterChip(selected = !isTml, onClick = { isTml = false }, label = { Text(stringResource(Res.string.card_software_terraria)) })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCreateGroup = false
                        scope.launch {
                            busyMessage = getString(Res.string.ios_creating_group)
                            val res = withContext(Dispatchers.IO) {
                                runCatching { api.createGroup(groupName.trim(), if (isTml) "tmodloader" else "terraria", null) }
                            }
                            busyMessage = null
                            res.onSuccess {
                                statusMessage = getString(Res.string.dsync_created_group_invite, it.name.toString(), it.inviteCode)
                                refreshTick++
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = groupName.isNotBlank(),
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
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text(stringResource(Res.string.dsync_invite_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJoinGroup = false
                        scope.launch {
                            busyMessage = getString(Res.string.ios_joining_group)
                            val res = withContext(Dispatchers.IO) { runCatching { api.joinGroup(code.trim()) } }
                            busyMessage = null
                            res.onSuccess {
                                statusMessage = getString(Res.string.dsync_joined, it.name.toString())
                                refreshTick++
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = code.isNotBlank(),
                ) { Text(stringResource(Res.string.ios_join)) }
            },
            dismissButton = { TextButton(onClick = { showJoinGroup = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    linkTargetGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { linkTargetGroup = null },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.dsync_link_to_a_server, group.name.toString())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    servers.forEach { srv ->
                        Surface(
                            onClick = {
                                store.saveLink(ServerSyncLink(serverId = srv.id, groupId = group.id, groupName = group.name))
                                linkTargetGroup = null
                                statusMessage = strIosLinkedTo.formatArgs(srv.name.toString(), group.name.toString())
                                refreshTick++
                                onServersChanged()
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(srv.name, fontWeight = FontWeight.SemiBold)
                                Text(srv.software.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { linkTargetGroup = null }) { Text(stringResource(Res.string.files_close)) } },
        )
    }

    membersGroup?.let { grp ->
        val isOwner = session?.user?.id == grp.ownerId || grp.role.equals("owner", ignoreCase = true)
        AlertDialog(
            onDismissRequest = { membersGroup = null },
            containerColor = readableDialogContainerColor(),
            title = { Text(stringResource(Res.string.dsync_members, grp.name.toString())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (grp.members.isEmpty()) {
                        Text(stringResource(Res.string.dsync_no_member_details_returned), style = MaterialTheme.typography.bodySmall)
                    } else {
                        grp.members.forEach { member ->
                            val canRemove = isOwner && member.id != session?.user?.id
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("@${member.username}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(member.role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (canRemove) {
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                val res = withContext(Dispatchers.IO) { runCatching { api.removeMember(grp.id, member.id) } }
                                                res.onSuccess {
                                                    statusMessage = getString(Res.string.dsync_removed, member.username.toString())
                                                    openMembers(grp)
                                                }.onFailure { errorMessage = it.message }
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Outlined.PersonRemove, contentDescription = stringResource(Res.string.ios_remove_member), tint = DangerRed)
                                    }
                                }
                            }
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
            title = { Text(if (isDelete) stringResource(Res.string.dsync_delete, grp.name.toString()) else stringResource(Res.string.dsync_leave, grp.name.toString())) },
            text = {
                Text(
                    if (isDelete) stringResource(Res.string.dsync_this_permanently_deletes_the_cloud_group)
                    else stringResource(Res.string.dsync_you_will_lose_access_to_this),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLeaveOrDelete = null
                        scope.launch {
                            busyMessage = if (isDelete) getString(Res.string.ios_deleting_group) else getString(Res.string.ios_leaving_group)
                            val res = withContext(Dispatchers.IO) {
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

private fun openExternalBrowser(url: String) {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url))
        return
    }
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val cmd = when {
        os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
        os.contains("mac") -> listOf("open", url)
        else -> listOf("xdg-open", url)
    }
    ProcessBuilder(cmd).start()
}

private suspend fun awaitDesktopDiscordCallback(onOpenBrowser: (Int) -> Unit): String {
    val timeoutMessage = getString(Res.string.dsync_discord_timeout)
    val successTitle = getString(Res.string.dsync_browser_signed_in_title)
    val successBody = getString(Res.string.dsync_browser_signed_in_body)
    return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = 180_000
        }
        cont.invokeOnCancellation { runCatching { server.close() } }
        val worker = Thread({
            try {
                server.use { srv ->
                    onOpenBrowser(srv.localPort)
                    while (!srv.isClosed) {
                        val client = srv.accept()
                        client.use { sock ->
                            sock.soTimeout = 5_000
                            val reqLine = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine().orEmpty()
                            val path = reqLine.split(' ').getOrNull(1).orEmpty()
                            val query = path.substringAfter('?', "")
                            val code = query.split('&')
                                .mapNotNull { kv ->
                                    val idx = kv.indexOf('=')
                                    if (idx <= 0) null else kv.substring(0, idx) to kv.substring(idx + 1)
                                }
                                .firstOrNull { it.first == "code" }
                                ?.second
                                ?.let { URLDecoder.decode(it, "UTF-8").trim() }
                                ?.takeIf { it.isNotEmpty() }

                            val ok = path.startsWith("/callback") && code != null
                            val html = if (ok) {
                                "<!doctype html><html><body style='font-family:sans-serif;background:#0d1016;color:#eef2f7;padding:40px;text-align:center'><h2>$successTitle</h2><p>$successBody</p></body></html>"
                            } else {
                                "<!doctype html><html><body>Not found</body></html>"
                            }
                            val bodyBytes = html.toByteArray(Charsets.UTF_8)
                            val status = if (ok) "200 OK" else "404 Not Found"
                            val resp = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                            sock.getOutputStream().apply {
                                write(resp.toByteArray(Charsets.US_ASCII))
                                write(bodyBytes)
                                flush()
                            }
                            if (ok && code != null) {
                                if (cont.isActive) cont.resumeWith(Result.success(code))
                                return@use
                            }
                        }
                        if (!cont.isActive) break
                    }
                }
            } catch (err: Throwable) {
                if (cont.isActive) {
                    cont.resumeWith(Result.failure(IllegalStateException(timeoutMessage.formatArgs(err.message))))
                }
            }
        }, "discord-oauth-loopback").apply { isDaemon = true }
        worker.start()
    }
}
