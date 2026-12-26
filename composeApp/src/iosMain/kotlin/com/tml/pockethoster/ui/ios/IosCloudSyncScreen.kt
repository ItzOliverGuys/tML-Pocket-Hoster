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
        busyMessage = "Completing Discord sign-in…"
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
            statusMessage = "Signed in as @${signedIn.user.username}."
            refreshTick++
            onServersChanged()
        }.onFailure { err ->
            errorMessage = err.message ?: "Discord sign-in failed."
        }
    }

    LaunchedEffect(session, refreshTick) {
        links = withContext(Dispatchers.Default) { store.loadAllLinks() }
        if (session == null) {
            groups = emptyList()
            return@LaunchedEffect
        }
        busyMessage = "Loading shared servers…"
        val res = withContext(Dispatchers.Default) { runCatching { api.listGroups() } }
        busyMessage = null
        res.onSuccess { groups = it }
            .onFailure {
                session = store.loadSession()
                errorMessage = it.message ?: "Failed to load shared servers."
            }
    }

    fun copyText(label: String, text: String) {
        clipboard.setText(AnnotatedString(text))
        statusMessage = "Copied $label."
    }

    fun openMembers(group: SyncGroup) {
        scope.launch {
            busyMessage = "Loading members of ${group.name}…"
            val res = withContext(Dispatchers.Default) { runCatching { api.getGroup(group.id) } }
            busyMessage = null
            res.onSuccess { membersGroup = it }
                .onFailure { errorMessage = it.message ?: "Failed to load group details." }
        }
    }

    fun pullGroup(group: SyncGroup, server: ServerConfig) {
        scope.launch {
            busyMessage = "Pulling world from ${group.name}…"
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
            }.onFailure { errorMessage = it.message ?: "Pull failed." }
        }
    }

    fun pushGroup(group: SyncGroup, server: ServerConfig) {
        scope.launch {
            busyMessage = "Uploading ${server.name} to ${group.name}…"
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
            }.onFailure { errorMessage = it.message ?: "Upload failed." }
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
                    title = "Shared Servers",
                    detail = session?.let { "Signed in as @${it.user.username} · Auto-sync on Start/Stop" }
                        ?: "Share one world across iPhone, Android & PC — one host at a time",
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
                                label = { Text("Sync Server URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        serverUrl = store.setServerUrl(serverUrl)
                                        authConfigVersion++
                                        statusMessage = "Saved sync server URL."
                                    },
                                    enabled = busyMessage == null,
                                ) { Text("Save URL") }
                                if (serverUrl != DEFAULT_SYNC_SERVER_URL) {
                                    TextButton(
                                        onClick = {
                                            serverUrl = store.setServerUrl(DEFAULT_SYNC_SERVER_URL)
                                            authConfigVersion++
                                            statusMessage = "Reset to default sync server."
                                        },
                                        enabled = busyMessage == null,
                                    ) { Text("Reset Default") }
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
                                            errorMessage = "Could not open Safari for Discord sign-in."
                                        }
                                    },
                                    enabled = busyMessage == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Sign in with Discord")
                                }
                                val ageNote = if (authConfig.minDiscordAccountAgeDays > 0) {
                                    "${authConfig.minDiscordAccountAgeDays}+ day Discord account"
                                } else {
                                    "1 account per Discord"
                                }
                                val guildNote = if (authConfig.requireGuild) " · TMLP server member" else ""
                                Text(
                                    "Verified via Discord ($ageNote$guildNote) to prevent spam & storage abuse.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { showManualCodeBox = !showManualCodeBox }) {
                                        Text(if (showManualCodeBox) "Hide Sign-In Code" else "Paste Sign-In Code")
                                    }
                                    if (authConfig.passwordLoginEnabled) {
                                        TextButton(onClick = {
                                            showPasswordLogin = !showPasswordLogin
                                            if (!authConfig.passwordRegisterEnabled) authRegisterMode = false
                                        }) {
                                            Text(if (showPasswordLogin) "Hide Password" else "Existing Password")
                                        }
                                    }
                                }

                                if (showManualCodeBox) {
                                    OutlinedTextField(
                                        value = manualLoginCode,
                                        onValueChange = { manualLoginCode = it },
                                        label = { Text("One-time Discord Sign-In Code") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                busyMessage = "Completing Discord sign-in…"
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
                                                    statusMessage = "Signed in as @${it.user.username}."
                                                    refreshTick++
                                                    onServersChanged()
                                                }.onFailure {
                                                    errorMessage = it.message ?: "Invalid or expired sign-in code."
                                                }
                                            }
                                        },
                                        enabled = manualLoginCode.isNotBlank() && busyMessage == null,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Complete Discord Sign-In")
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
                                        FilterChip(selected = !authRegisterMode, onClick = { authRegisterMode = false }, label = { Text("Sign In") })
                                        FilterChip(selected = authRegisterMode, onClick = { authRegisterMode = true }, label = { Text("Create Account") })
                                    }
                                }
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Username") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Password (min 8 chars)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val register = authRegisterMode && authConfig.passwordRegisterEnabled
                                            busyMessage = if (register) "Creating account…" else "Signing in…"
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
                                                statusMessage = "Signed in as @${it.user.username}."
                                                refreshTick++
                                                onServersChanged()
                                            }.onFailure {
                                                errorMessage = it.message ?: "Authentication failed."
                                            }
                                        }
                                    },
                                    enabled = username.trim().length >= 3 && password.length >= 8 && busyMessage == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (authRegisterMode && authConfig.passwordRegisterEnabled) "Create Free Account" else "Sign In")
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
                            Text("New Group")
                        }
                        OutlinedButton(onClick = { showJoinGroup = true }) {
                            Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Join Code")
                        }
                        OutlinedButton(onClick = { refreshTick++ }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.Default) { runCatching { api.logout() } }
                                    session = null
                                    groups = emptyList()
                                    statusMessage = "Signed out."
                                    onServersChanged()
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out")
                        }
                    }
                }

                item { PixelSectionLabel(title = "Your Sync Groups", trailing = groups.size.toString()) }

                if (groups.isEmpty() && busyMessage == null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                "No shared groups yet. Create a new group or join a friend's invite code, then link one of your local servers.",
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
                                    val worldLabel = group.world.name ?: "No world yet"
                                    val sizeKb = group.world.sizeBytes / 1024L
                                    Text(
                                        "$worldLabel · rev #${group.world.revision}" + if (sizeKb > 0) " (${sizeKb} KB)" else "",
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
                                            onClick = { copyText("invite code ${group.inviteCode}", group.inviteCode) },
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, "Copy invite code", Modifier.size(15.dp))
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
                                                "LIVE · Hosted by @${group.host.username ?: "member"}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            group.host.address?.let { addr ->
                                                Text(addr, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        group.host.address?.let { addr ->
                                            OutlinedButton(onClick = { copyText("server IP", addr) }) {
                                                Text("Copy IP")
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    "Offline · Any member can start their linked server to host.",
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
                                                    busyMessage = "Extending cloud backup…"
                                                    val res = withContext(Dispatchers.Default) {
                                                        runCatching { api.keepAliveWorld(group.id) }
                                                    }
                                                    busyMessage = null
                                                    res.onSuccess {
                                                        statusMessage = "Extended ${group.name} for another 30 days."
                                                        refreshTick++
                                                    }.onFailure { errorMessage = it.message }
                                                }
                                            },
                                        ) { Text("Keep Alive") }
                                    }
                                }
                            }

                            // Linked server + auto-sync interval chips
                            if (linkedServer != null && link != null) {
                                Text(
                                    "Linked server: ${linkedServer.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "Auto-sync:",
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
                                            label = { Text(if (mins == 0) "Stop only" else "${mins}m") },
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
                                    Text(if (linkedServer == null) "Link Server" else "Change Server")
                                }
                                if (linkedServer != null) {
                                    OutlinedButton(onClick = { pullGroup(group, linkedServer) }, enabled = busyMessage == null) {
                                        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Pull World")
                                    }
                                    OutlinedButton(onClick = { pushGroup(group, linkedServer) }, enabled = busyMessage == null) {
                                        Icon(Icons.Outlined.CloudUpload, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Push World")
                                    }
                                }
                                OutlinedButton(onClick = { openMembers(group) }) {
                                    Icon(Icons.Outlined.Groups, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Members")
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
                                    Text(if (isOwner) "Delete" else "Leave")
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
            title = { Text("Create Sync Group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Group Name") }, singleLine = true)
                    OutlinedTextField(value = worldName, onValueChange = { worldName = it }, label = { Text("World Name (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCreateGroup = false
                        scope.launch {
                            busyMessage = "Creating group…"
                            val res = withContext(Dispatchers.Default) {
                                runCatching { api.createGroup(name.trim(), software = "terraria", worldName = worldName.trim().ifEmpty { null }) }
                            }
                            busyMessage = null
                            res.onSuccess { grp ->
                                copyText("invite code ${grp.inviteCode}", grp.inviteCode)
                                refreshTick++
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = name.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateGroup = false }) { Text("Cancel") } },
        )
    }

    if (showJoinGroup) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJoinGroup = false },
            containerColor = readableDialogContainerColor(),
            title = { Text("Join Sync Group") },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase() },
                    label = { Text("8-Character Invite Code") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJoinGroup = false
                        scope.launch {
                            busyMessage = "Joining group…"
                            val res = withContext(Dispatchers.Default) { runCatching { api.joinGroup(code.trim()) } }
                            busyMessage = null
                            res.onSuccess { grp ->
                                statusMessage = "Joined ${grp.name}. Link a local server to start hosting!"
                                refreshTick++
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    enabled = code.trim().length >= 6,
                ) { Text("Join") }
            },
            dismissButton = { TextButton(onClick = { showJoinGroup = false }) { Text("Cancel") } },
        )
    }

    linkTargetGroup?.let { grp ->
        val currentLink = links.firstOrNull { it.groupId == grp.id }
        AlertDialog(
            onDismissRequest = { linkTargetGroup = null },
            containerColor = readableDialogContainerColor(),
            title = { Text("Link Server to ${grp.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (servers.isEmpty()) {
                        Text("Create a local server first on the Home tab, then link it here.")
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
                                    statusMessage = "Linked ${srv.name} to ${grp.name}."
                                    refreshTick++
                                    onServersChanged()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (isCurrent) "${srv.name} (Linked)" else srv.name)
                            }
                        }
                    }
                    if (currentLink != null) {
                        TextButton(
                            onClick = {
                                store.removeLinkForServer(currentLink.serverId)
                                linkTargetGroup = null
                                statusMessage = "Unlinked server from ${grp.name}."
                                refreshTick++
                                onServersChanged()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                        ) { Text("Unlink Current Server") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { linkTargetGroup = null }) { Text("Close") } },
        )
    }

    membersGroup?.let { grp ->
        val isOwner = grp.role == "owner"
        AlertDialog(
            onDismissRequest = { membersGroup = null },
            containerColor = readableDialogContainerColor(),
            title = { Text("${grp.name} Members (${grp.members.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    grp.members.forEach { m ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "@${m.username}" + if (m.role == "owner") " (Owner)" else "",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (isOwner && m.role != "owner") {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            busyMessage = "Removing @${m.username}…"
                                            val res = withContext(Dispatchers.Default) {
                                                runCatching { api.removeMember(grp.id, m.id); api.getGroup(grp.id) }
                                            }
                                            busyMessage = null
                                            res.onSuccess { membersGroup = it }
                                                .onFailure { errorMessage = it.message }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.PersonRemove, "Remove member", tint = DangerRed)
                                }
                            }
                        }
                    }
                    if (isOwner) {
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    busyMessage = "Rotating invite code…"
                                    val res = withContext(Dispatchers.Default) { runCatching { api.rotateInvite(grp.id) } }
                                    busyMessage = null
                                    res.onSuccess { newCode ->
                                        copyText("new invite code $newCode", newCode)
                                        membersGroup = grp.copy(inviteCode = newCode)
                                        refreshTick++
                                    }.onFailure { errorMessage = it.message }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.VpnKey, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Rotate Invite Code")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { membersGroup = null }) { Text("Close") } },
        )
    }

    confirmLeaveOrDelete?.let { (grp, isDelete) ->
        AlertDialog(
            onDismissRequest = { confirmLeaveOrDelete = null },
            containerColor = readableDialogContainerColor(),
            title = { Text(if (isDelete) "Delete ${grp.name}?" else "Leave ${grp.name}?") },
            text = {
                Text(
                    if (isDelete) "This permanently deletes the cloud group and its stored world for all members. Local worlds on your iPhone are kept."
                    else "You will lose access to this shared group until invited again. Local worlds on your iPhone are kept.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLeaveOrDelete = null
                        scope.launch {
                            busyMessage = if (isDelete) "Deleting group…" else "Leaving group…"
                            val res = withContext(Dispatchers.Default) {
                                runCatching {
                                    if (isDelete) api.deleteGroup(grp.id) else api.leaveGroup(grp.id)
                                    store.getLinkForGroup(grp.id)?.let { store.removeLinkForServer(it.serverId) }
                                }
                            }
                            busyMessage = null
                            res.onSuccess {
                                statusMessage = if (isDelete) "Deleted ${grp.name}." else "Left ${grp.name}."
                                refreshTick++
                                onServersChanged()
                            }.onFailure { errorMessage = it.message }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                ) { Text(if (isDelete) "Delete" else "Leave") }
            },
            dismissButton = { TextButton(onClick = { confirmLeaveOrDelete = null }) { Text("Cancel") } },
        )
    }
}
