package com.tml.pockethoster.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import com.tml.pockethoster.R
import com.tml.pockethoster.ui.components.ToolHeading
import com.tml.pockethoster.ui.components.WorldBanner
import com.tml.pockethoster.ui.components.WorldCover
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.data.ImportSource
import com.tml.pockethoster.data.PrivateServerStorage
import com.tml.pockethoster.data.ServerFiles
import com.tml.pockethoster.data.ServerRepository
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.data.TreeImportSource
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerConfigValidator
import com.tml.pockethoster.domain.ServerDraft
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.linux.MemoryAllocation
import com.tml.pockethoster.sync.DEFAULT_SYNC_SERVER_URL
import com.tml.pockethoster.sync.MissingModsSummary
import com.tml.pockethoster.sync.ServerSyncCoordinator
import com.tml.pockethoster.sync.ServerSyncLink
import com.tml.pockethoster.sync.SyncApiClient
import com.tml.pockethoster.sync.SyncApiException
import com.tml.pockethoster.sync.SyncAuthConfig
import com.tml.pockethoster.sync.SyncExpiryWarning
import com.tml.pockethoster.sync.SyncGroup
import com.tml.pockethoster.sync.SyncSession
import com.tml.pockethoster.sync.SyncStore
import com.tml.pockethoster.ui.theme.UiSectionLabel
import com.tml.pockethoster.ui.theme.UiStatusPill
import com.tml.pockethoster.ui.theme.UiTokens
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource

/**
 * Aternos-style **Shared Servers (Friend Access)** hub.
 * Lets friends sign in, share a local server in one tap, join a friend's shared server via invite
 * code (automatically adding it to My Servers), see who is hosting live + copy IP, and manage
 * group access.
 */
@Composable
fun CloudSyncScreen(
    servers: List<ServerConfig>,
    repository: ServerRepository,
    onServersChanged: () -> Unit,
    onSyncStateChanged: () -> Unit,
    onOpenServerSync: (ServerConfig) -> Unit,
    onStartServer: (ServerConfig) -> Unit,
    onBack: () -> Unit,
    pendingAuthCode: String? = null,
    onConsumeAuthCode: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { SyncStore(context.filesDir) }
    val coordinator = remember(context, store) { ServerSyncCoordinator(context.filesDir, store) }
    val api = coordinator.api

    var serverUrl by remember { mutableStateOf(store.getServerUrl()) }
    var showAdvancedServer by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<SyncSession?>(store.loadSession()) }
    var groups by remember { mutableStateOf<List<SyncGroup>>(emptyList()) }
    var links by remember { mutableStateOf<List<ServerSyncLink>>(store.loadAllLinks()) }

    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var bannerMessage by remember { mutableStateOf<String?>(null) }
    var bannerIsError by remember { mutableStateOf(false) }

    var isRegisterMode by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var authConfig by remember { mutableStateOf(SyncAuthConfig()) }
    var authConfigVersion by remember { mutableStateOf(0) }
    var showPasswordLogin by remember { mutableStateOf(false) }
    var showManualCodeBox by remember { mutableStateOf(false) }
    var manualLoginCode by remember { mutableStateOf("") }

    var showShareDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var linkExistingForGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var manageFriendsGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var manageFriendsDetail by remember { mutableStateOf<SyncGroup?>(null) }
    var confirmRemoveGroup by remember { mutableStateOf<SyncGroup?>(null) }

    val linkedServerIds = remember(links) { links.map { it.serverId }.toSet() }
    val unlinkedServers = remember(servers, linkedServerIds) { servers.filter { it.id !in linkedServerIds } }

    fun setBanner(msg: String?, isError: Boolean = false) {
        bannerMessage = msg
        bannerIsError = isError
    }

    // Keep the refresh in the action that requested it. Otherwise that action can re-enable
    // sign-out while an older group list is still in flight.
    suspend fun refreshAll() {
        busy = true
        busyLabel = context.getString(R.string.cloud_refreshing_shared_servers)
        try {
            links = withContext(Dispatchers.IO) { store.loadAllLinks() }
            val account = withContext(Dispatchers.IO) { store.loadSession() }
            session = account
            if (account == null) {
                groups = emptyList()
                return
            }
            runCatching { withContext(Dispatchers.IO) { api.listGroups() } }
                .onSuccess {
                    session = withContext(Dispatchers.IO) { store.loadSession() }
                    groups = if (session?.user?.id == account.user.id) it else emptyList()
                    onSyncStateChanged()
                }
                .onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    session = store.loadSession()
                    if (session?.user?.id != account.user.id) groups = emptyList()
                    setBanner(err.message ?: context.getString(R.string.cloud_could_not_load_shared_servers), isError = true)
                }
        } finally {
            busy = false
            busyLabel = null
        }
    }

    LaunchedEffect(Unit) {
        if (session != null) refreshAll()
    }

    LaunchedEffect(session, authConfigVersion) {
        if (session == null) {
            val loaded = withContext(Dispatchers.IO) { runCatching { api.getAuthConfig() }.getOrNull() }
            if (loaded != null) {
                authConfig = loaded
                if (!loaded.passwordRegisterEnabled) isRegisterMode = false
            }
        }
    }

    LaunchedEffect(pendingAuthCode) {
        val code = pendingAuthCode?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        onConsumeAuthCode()
        busy = true
        busyLabel = context.getString(R.string.cloud_completing_discord_sign_in)
        setBanner(null)
        runCatching {
            withContext(Dispatchers.IO) { api.exchangeDiscordCode(code) }
        }.onSuccess { signedIn ->
            session = signedIn
            manualLoginCode = ""
            showManualCodeBox = false
            setBanner(context.getString(R.string.cloud_signed_in_as, signedIn.user.username))
            onSyncStateChanged()
            refreshAll()
        }.onFailure { err ->
            setBanner(err.message ?: context.getString(R.string.cloud_discord_sign_in_failed), isError = true)
            busy = false
            busyLabel = null
        }
    }

    BackHandler { onBack() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = UiTokens.MaxContentWidth)
                .fillMaxSize(),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                ToolHeading(stringResource(R.string.cloud_shared_servers), R.drawable.pixel_cloud, Modifier.weight(1f),
                    session?.let { stringResource(R.string.cloud_shared, it.user.username.toString(), groups.size) })
                if (session != null) {
                    IconButton(onClick = { scope.launch { refreshAll() } }, enabled = !busy) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.cloud_refresh),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = UiTokens.ScreenPadding, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(UiTokens.SectionGap),
            ) {
                if (session == null) item(key = "shared-cover") {
                    WorldBanner(stringResource(R.string.cloud_host_together), stringResource(R.string.cloud_share_worlds_and_mods_with_friends), WorldCover.HARBOR)
                }
                val loadingMessage = busyLabel
                if (busy && loadingMessage != null) {
                    item(key = "busy-banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    text = loadingMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }

                val notice = bannerMessage
                if (notice != null) {
                    item(key = "status-banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = if (bannerIsError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            },
                        ) {
                            Text(
                                text = notice,
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (bannerIsError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                            )
                        }
                    }
                }

                val activeSession = session
                if (activeSession == null) {
                    item(key = "how-it-works") {
                        SyncCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Groups,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp),
                                )
                                Text(
                                    text = stringResource(R.string.cloud_how_friend_hosting_works),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            BulletLine("1.", stringResource(R.string.cloud_share_a_server_to_get_an))
                            Spacer(modifier = Modifier.height(4.dp))
                            BulletLine("2.", stringResource(R.string.cloud_anyone_in_the_group_can_tap))
                            Spacer(modifier = Modifier.height(4.dp))
                            BulletLine("3.", stringResource(R.string.cloud_only_one_phone_hosts_at_a))
                        }
                    }

                    item(key = "auth-card") {
                        SyncCard {
                            if (authConfig.discordEnabled) {
                                Button(
                                    onClick = {
                                        setBanner(null)
                                        val url = api.discordStartUrl(client = "android")
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            showManualCodeBox = true
                                        }.onFailure {
                                            setBanner(context.getString(R.string.cloud_could_not_open_browser_for_discord), isError = true)
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.cloud_sign_in_with_discord))
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val ageNote = if (authConfig.minDiscordAccountAgeDays > 0) {
                                    stringResource(R.string.cloud_day_discord_account, authConfig.minDiscordAccountAgeDays)
                                } else {
                                    stringResource(R.string.cloud_t_1_account_per_discord)
                                }
                                val guildNote = if (authConfig.requireGuild) stringResource(R.string.cloud_tmlp_server_member) else ""
                                Text(
                                    text = stringResource(R.string.cloud_verified_via_discord_to_prevent_spam, ageNote, guildNote),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    TextButton(
                                        onClick = { showManualCodeBox = !showManualCodeBox },
                                        enabled = !busy,
                                    ) {
                                        Text(if (showManualCodeBox) stringResource(R.string.cloud_hide_sign_in_code) else stringResource(R.string.cloud_paste_sign_in_code))
                                    }
                                    if (authConfig.passwordLoginEnabled) {
                                        TextButton(
                                            onClick = {
                                                showPasswordLogin = !showPasswordLogin
                                                if (!authConfig.passwordRegisterEnabled) isRegisterMode = false
                                            },
                                            enabled = !busy,
                                        ) {
                                            Text(if (showPasswordLogin) stringResource(R.string.cloud_hide_password) else stringResource(R.string.cloud_existing_password))
                                        }
                                    }
                                }

                                if (showManualCodeBox) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = manualLoginCode,
                                        onValueChange = { manualLoginCode = it },
                                        label = { Text(stringResource(R.string.cloud_one_time_discord_sign_in_code)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val code = manualLoginCode.trim()
                                            busy = true
                                            scope.launch {
                                                busyLabel = context.getString(R.string.cloud_completing_discord_sign_in)
                                                setBanner(null)
                                                runCatching {
                                                    withContext(Dispatchers.IO) { api.exchangeDiscordCode(code) }
                                                }.onSuccess { signedIn ->
                                                    session = signedIn
                                                    manualLoginCode = ""
                                                    showManualCodeBox = false
                                                    onSyncStateChanged()
                                                    refreshAll()
                                                }.onFailure { err ->
                                                    setBanner(err.message ?: context.getString(R.string.cloud_invalid_or_expired_sign_in_code), isError = true)
                                                    busy = false
                                                    busyLabel = null
                                                }
                                            }
                                        },
                                        enabled = !busy && manualLoginCode.trim().isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(stringResource(R.string.cloud_complete_discord_sign_in))
                                    }
                                }
                            }

                            val renderPasswordForm =
                                (!authConfig.discordEnabled || showPasswordLogin) &&
                                    (authConfig.passwordLoginEnabled || authConfig.passwordRegisterEnabled)

                            if (renderPasswordForm) {
                                if (authConfig.discordEnabled) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                                if (authConfig.passwordRegisterEnabled) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = !isRegisterMode,
                                            onClick = { if (!busy) { isRegisterMode = false; setBanner(null) } },
                                            label = { Text(stringResource(R.string.cloud_sign_in)) },
                                        )
                                        FilterChip(
                                            selected = isRegisterMode,
                                            onClick = { if (!busy) { isRegisterMode = true; setBanner(null) } },
                                            label = { Text(stringResource(R.string.cloud_create_account)) },
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text(stringResource(R.string.cloud_username_3_chars)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text(stringResource(R.string.cloud_password_min_8_chars)) },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showPassword = !showPassword }) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = if (showPassword) stringResource(R.string.ss_password_hide) else stringResource(R.string.ss_password_show),
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = {
                                        val register = isRegisterMode && authConfig.passwordRegisterEnabled
                                        val user = username.trim()
                                        val secret = password
                                        busy = true
                                        scope.launch {
                                            busyLabel = if (register) context.getString(R.string.cloud_creating_account) else context.getString(R.string.cloud_signing_in)
                                            setBanner(null)
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    if (register) api.register(user, secret) else api.login(user, secret)
                                                }
                                            }.onSuccess { signedIn ->
                                                session = signedIn
                                                password = ""
                                                showPassword = false
                                                onSyncStateChanged()
                                                refreshAll()
                                            }.onFailure { err ->
                                                setBanner(err.message ?: context.getString(R.string.cloud_authentication_failed), isError = true)
                                                busy = false
                                                busyLabel = null
                                            }
                                        }
                                    },
                                    enabled = !busy && username.trim().length >= 3 && password.length >= 8,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (isRegisterMode && authConfig.passwordRegisterEnabled) stringResource(R.string.cloud_create_free_account) else stringResource(R.string.cloud_sign_in))
                                }
                            }
                        }
                    }
                } else {
                    // Compact Account Header
                    item(key = "account-header") {
                        SyncCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = activeSession.user.username.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "@${activeSession.user.username}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = context.resources.getQuantityString(R.plurals.cloud_shared_server_count, groups.size, groups.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            busyLabel = context.getString(R.string.cloud_signing_out)
                                            withContext(Dispatchers.IO) { api.logout() }
                                            session = null
                                            groups = emptyList()
                                            setBanner(null)
                                            onSyncStateChanged()
                                            busy = false
                                            busyLabel = null
                                        }
                                    },
                                    enabled = !busy,
                                ) {
                                    Text(stringResource(R.string.cloud_sign_out))
                                }
                            }
                        }
                    }

                    // Primary Aternos-style Actions
                    item(key = "primary-actions") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { showShareDialog = true },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.cloud_share_a_server), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { showJoinDialog = true },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.cloud_join_with_code), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    item(key = "groups-label") {
                        UiSectionLabel(
                            title = stringResource(R.string.cloud_your_shared_servers),
                            trailing = "${groups.size}",
                        )
                    }

                    if (groups.isEmpty() && !busy) {
                        item(key = "empty-groups") {
                            SyncCard {
                                Text(
                                    text = stringResource(R.string.cloud_no_shared_servers_yet),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.cloud_tap_share_a_server_to_turn),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    items(groups, key = { it.id }) { group ->
                        val link = links.firstOrNull { it.groupId == group.id }
                        val localServer = link?.let { l -> servers.firstOrNull { it.id == l.serverId } }
                        SharedServerCard(
                            group = group,
                            localServer = localServer,
                            canLinkExisting = localServer == null && unlinkedServers.isNotEmpty(),
                            busy = busy,
                            onCopy = { label, value -> copyText(context, label, value) },
                            onShareInvite = { shareInviteCode(context, group.name, group.inviteCode) },
                            onStartLocal = {
                                if (localServer != null) {
                                    onBack()
                                    onStartServer(localServer)
                                }
                            },
                            onManageLocal = {
                                if (localServer != null) {
                                    onBack()
                                    onOpenServerSync(localServer)
                                }
                            },
                            onAddToMyServers = {
                                scope.launch {
                                    busy = true
                                    busyLabel = context.getString(R.string.cloud_adding_to_my_servers, group.name)
                                    setBanner(null)
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val created = coordinator.createLinkedLocalServer(repository, group)
                                            val pullNote = if (group.world.revision > 0 || group.modManifestRevision > 0) {
                                                runCatching { coordinator.pullLatestToServer(created) }
                                                    .getOrElse { err -> context.getString(R.string.cloud_sync_warning, err.message ?: err.javaClass.simpleName) }
                                            } else {
                                                context.getString(R.string.cloud_no_cloud_world_uploaded_yet_start)
                                            }
                                            created to pullNote
                                        }
                                    }.onSuccess { (created, pullNote) ->
                                        onServersChanged()
                                        links = store.loadAllLinks()
                                        onSyncStateChanged()
                                        val suffix = pullNote?.let { " · $it" }.orEmpty()
                                        setBanner(context.getString(R.string.cloud_added_to_your_servers_list, created.name, suffix))
                                    }.onFailure { err ->
                                        setBanner(err.message ?: context.getString(R.string.cloud_failed_to_create_local_server), isError = true)
                                    }
                                    busy = false
                                    busyLabel = null
                                }
                            },
                            onLinkExisting = { linkExistingForGroup = group },
                            onOpenFriends = {
                                manageFriendsGroup = group
                                manageFriendsDetail = null
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { api.getGroup(group.id) } }
                                        .onSuccess { manageFriendsDetail = it }
                                }
                            },
                            onKeepAlive = {
                                scope.launch {
                                    busy = true
                                    busyLabel = context.getString(R.string.cloud_extending_cloud_backup)
                                    runCatching { withContext(Dispatchers.IO) { api.keepAliveWorld(group.id) } }
                                        .onSuccess {
                                            Toast.makeText(context, context.getString(R.string.cloud_backup_timer_reset_for_30_days), Toast.LENGTH_SHORT).show()
                                            refreshAll()
                                        }
                                        .onFailure { setBanner(it.message ?: context.getString(R.string.cloud_keep_alive_failed), isError = true) }
                                    busy = false
                                    busyLabel = null
                                }
                            },
                        )
                    }
                }

                // Collapsed Advanced Backend section at the bottom
                item(key = "advanced-backend") {
                    SyncCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAdvancedServer = !showAdvancedServer },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.cloud_advanced_sync_server_url),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (serverUrl == DEFAULT_SYNC_SERVER_URL) {
                                        stringResource(R.string.cloud_using_default_free_sync_backend)
                                    } else {
                                        serverUrl
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = if (showAdvancedServer) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (showAdvancedServer) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text(stringResource(R.string.cloud_custom_sync_server_url)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        serverUrl = store.setServerUrl(serverUrl)
                                        authConfigVersion += 1
                                        Toast.makeText(context, context.getString(R.string.cloud_saved_sync_url), Toast.LENGTH_SHORT).show()
                                    },
                                    enabled = !busy,
                                ) { Text(stringResource(R.string.editor_save)) }
                                TextButton(
                                    onClick = {
                                        serverUrl = store.setServerUrl(DEFAULT_SYNC_SERVER_URL)
                                        authConfigVersion += 1
                                        Toast.makeText(context, context.getString(R.string.cloud_reset_to_default), Toast.LENGTH_SHORT).show()
                                    },
                                    enabled = !busy && serverUrl != DEFAULT_SYNC_SERVER_URL,
                                ) { Text(stringResource(R.string.cloud_reset_default)) }
                            }
                        }
                    }
                }
            }
        }
    }

    // Folder import: pick an existing server folder, copy it in, and share it as-is.
    val importFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            busyLabel = context.getString(R.string.cloud_importing_server_folder)
            setBanner(null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val source = TreeImportSource.fromTree(context.contentResolver, uri)
                    val fileNames = source.allFileNames()
                    // The kind of server comes from what the folder holds.
                    val software = when {
                        fileNames.any { it.endsWith(".tmod", ignoreCase = true) || it.equals("tModLoader.dll", ignoreCase = true) } ->
                            ServerSoftware.TMODLOADER
                        fileNames.any { it.equals("TerrariaServer.exe", ignoreCase = true) } -> ServerSoftware.TERRARIA
                        else -> ServerSoftware.TMODLOADER
                    }
                    val worldName = fileNames.firstOrNull { it.endsWith(".wld", ignoreCase = true) }
                        ?.dropLast(4)
                        ?.takeIf { ServerConfigValidator.validateWorldName(it) == null }
                    val created = repository.createServer(
                        ServerDraft(
                            name = source.name.take(ServerConfigValidator.MAX_NAME_LENGTH),
                            software = software,
                            worldName = (worldName ?: source.name).take(ServerConfigValidator.MAX_WORLD_NAME_LENGTH),
                        ),
                    )
                    try {
                        val serverFiles = ServerFiles(PrivateServerStorage.repository(context.filesDir), created.id)
                        serverFiles.ensureExists()
                        serverFiles.importItems(listOf(source), emptyList())
                        if (software.supportsMods) {
                            ServerRuntimePaths.ensureSubdirectories(context.filesDir, created.id)
                        } else {
                            ServerRuntimePaths.worldsDir(context.filesDir, created.id).mkdirs()
                            ServerRuntimePaths.logsDir(context.filesDir, created.id).mkdirs()
                        }
                    } catch (err: Exception) {
                        runCatching { repository.deleteServer(created.id) }
                        throw err
                    }
                    coordinator.shareLocalServer(created, groupName = created.name)
                }
            }.onSuccess { result ->
                onServersChanged()
                copyText(context, context.getString(R.string.cloud_invite_code), result.group.inviteCode)
                setBanner(context.getString(R.string.cloud_invite_code_copied, result.summary, result.group.inviteCode))
                refreshAll()
            }.onFailure { err ->
                setBanner(err.message ?: context.getString(R.string.cloud_could_not_import_the_folder), isError = true)
            }
            busy = false
            busyLabel = null
        }
    }

    // Dialog 1: Share a Server (1-tap Aternos-style creation + link + upload)
    if (showShareDialog) {
        var selectedServerId by remember(unlinkedServers) { mutableStateOf(unlinkedServers.firstOrNull()?.id) }
        var groupName by remember(unlinkedServers) { mutableStateOf(unlinkedServers.firstOrNull()?.name.orEmpty()) }
        var uploadWorld by remember { mutableStateOf(true) }
        var uploadMods by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text(stringResource(R.string.cloud_share_a_server)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (unlinkedServers.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.cloud_pick_which_server_to_share_with),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        unlinkedServers.forEach { srv ->
                            val picked = selectedServerId == srv.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedServerId = srv.id
                                        if (groupName.isBlank() || unlinkedServers.any { it.name == groupName }) {
                                            groupName = srv.name
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = picked, onClick = {
                                    selectedServerId = srv.id
                                    groupName = srv.name
                                })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(srv.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = stringResource(R.string.cloud_software_world, if (srv.software == ServerSoftware.TERRARIA) stringResource(R.string.cloud_vanilla) else "tModLoader", srv.world.worldName),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedServerId = null }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selectedServerId == null, onClick = { selectedServerId = null })
                            Text(stringResource(R.string.cloud_create_empty_shared_group_link_later), style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.cloud_all_your_local_servers_are_already),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text(stringResource(R.string.cloud_shared_server_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    OutlinedButton(
                        onClick = {
                            showShareDialog = false
                            importFolderLauncher.launch(null)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.cloud_choose_a_server_folder)) }
                    Text(
                        text = stringResource(R.string.cloud_terraria_or_tmodloader_is_detected_from),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (selectedServerId != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { uploadWorld = !uploadWorld },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = uploadWorld, onCheckedChange = { uploadWorld = it })
                            Text(
                                text = stringResource(R.string.cloud_upload_world_files),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { uploadMods = !uploadMods },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = uploadMods, onCheckedChange = { uploadMods = it })
                            Text(
                                text = stringResource(R.string.cloud_upload_mods_configs_friends_don_t),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosenServer = selectedServerId?.let { id -> servers.firstOrNull { it.id == id } }
                        val finalName = groupName.trim()
                        showShareDialog = false
                        scope.launch {
                            busy = true
                            busyLabel = if (chosenServer != null) context.getString(R.string.cloud_sharing, chosenServer.name) else context.getString(R.string.cloud_creating_shared_group)
                            setBanner(null)
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    if (chosenServer != null) {
                                        coordinator.shareLocalServer(
                                            server = chosenServer,
                                            groupName = finalName,
                                            uploadWorld = uploadWorld,
                                            uploadMods = uploadMods,
                                        )
                                    } else {
                                        val g = api.createGroup(finalName)
                                        com.tml.pockethoster.sync.ShareServerResult(
                                            group = g,
                                            link = ServerSyncLink("", g.id, g.name),
                                            summary = context.getString(R.string.cloud_created, g.name),
                                        )
                                    }
                                }
                            }.onSuccess { result ->
                                copyText(context, context.getString(R.string.cloud_invite_code), result.group.inviteCode)
                                setBanner(context.getString(R.string.cloud_invite_code_copied, result.summary, result.group.inviteCode))
                                refreshAll()
                            }.onFailure { err ->
                                setBanner(err.message ?: context.getString(R.string.cloud_failed_to_share_server), isError = true)
                            }
                            busy = false
                            busyLabel = null
                        }
                    },
                    enabled = groupName.trim().isNotEmpty(),
                ) { Text(stringResource(R.string.cloud_share_copy_code)) }
            },
            dismissButton = {
                TextButton(onClick = { showShareDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Dialog 2: Join with Code (+ auto-create matching local server!)
    if (showJoinDialog) {
        var code by remember { mutableStateOf("") }
        var autoAddLocal by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            title = { Text(stringResource(R.string.cloud_join_a_friend_s_server)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.cloud_enter_the_8_character_invite_code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.uppercase(Locale.US).filter { ch -> ch.isLetterOrDigit() }.take(12) },
                        label = { Text(stringResource(R.string.cloud_invite_code_2)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { autoAddLocal = !autoAddLocal },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = autoAddLocal, onCheckedChange = { autoAddLocal = it })
                        Text(
                            text = stringResource(R.string.cloud_add_to_my_servers_list_automatically),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = code.trim()
                        showJoinDialog = false
                        scope.launch {
                            busy = true
                            busyLabel = context.getString(R.string.cloud_joining_shared_server)
                            setBanner(null)
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    val joined = api.joinGroup(trimmed)
                                    var extra = ""
                                    val existingLink = store.getLinkForGroup(joined.id)
                                    val existingValid = existingLink != null && repository.loadServer(existingLink.serverId) != null
                                    if (existingLink != null && !existingValid) {
                                        store.removeLinkForServer(existingLink.serverId)
                                    }
                                    if (autoAddLocal && !existingValid) {
                                        val created = coordinator.createLinkedLocalServer(repository, joined)
                                        val pullMsg = if (joined.world.revision > 0 || joined.modManifestRevision > 0) {
                                            // World only: mods are synced when the server is actually hosted.
                                            runCatching { coordinator.pullLatestToServer(created, includeMods = false) }
                                                .getOrElse { err -> context.getString(R.string.cloud_sync_warning, err.message ?: err.javaClass.simpleName) }
                                        } else {
                                            context.getString(R.string.cloud_no_cloud_world_uploaded_yet_start_2)
                                        }
                                        extra = context.getString(R.string.cloud_added_to_your_servers_list_2, created.name, pullMsg)
                                    }
                                    joined to extra
                                }
                            }.onSuccess { (joined, extra) ->
                                onServersChanged()
                                setBanner(context.getString(R.string.cloud_joined, joined.name, extra))
                                refreshAll()
                            }.onFailure { err ->
                                setBanner(err.message ?: context.getString(R.string.cloud_failed_to_join_group), isError = true)
                            }
                            busy = false
                            busyLabel = null
                        }
                    },
                    enabled = code.trim().length >= 4,
                ) { Text(stringResource(R.string.cloud_join)) }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Dialog 3: Link an existing local server to a joined group
    linkExistingForGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { linkExistingForGroup = null },
            title = { Text(stringResource(R.string.cloud_link_local_server_to, group.name.toString())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.cloud_pick_an_existing_server_on_this, group.name.toString()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    unlinkedServers.forEach { srv ->
                        OutlinedButton(
                            onClick = {
                                store.saveLink(ServerSyncLink(serverId = srv.id, groupId = group.id, groupName = group.name))
                                links = store.loadAllLinks()
                                onSyncStateChanged()
                                setBanner(context.getString(R.string.cloud_linked_to, srv.name, group.name))
                                linkExistingForGroup = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${srv.name} (${srv.world.worldName})")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { linkExistingForGroup = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Dialog 4: Friends & Access Manager
    manageFriendsGroup?.let { group ->
        val detail = manageFriendsDetail ?: group
        val isOwner = detail.role == "owner"
        val currentUserId = session?.user?.id
        FriendsAccessDialog(
            group = detail,
            isOwner = isOwner,
            currentUserId = currentUserId,
            busy = busy,
            onCopyInvite = { copyText(context, context.getString(R.string.cloud_invite_code), detail.inviteCode) },
            onShareInvite = { shareInviteCode(context, detail.name, detail.inviteCode) },
            onRotateInvite = {
                scope.launch {
                    busy = true
                    runCatching { withContext(Dispatchers.IO) { api.rotateInvite(detail.id) } }
                        .onSuccess { newCode ->
                            copyText(context, context.getString(R.string.cloud_new_invite_code), newCode)
                            manageFriendsDetail = runCatching { withContext(Dispatchers.IO) { api.getGroup(detail.id) } }.getOrNull()
                            refreshAll()
                        }
                        .onFailure { setBanner(it.message ?: context.getString(R.string.cloud_failed_to_rotate_invite), isError = true) }
                    busy = false
                }
            },
            onRemoveMember = { memberId, memberName ->
                scope.launch {
                    busy = true
                    runCatching { withContext(Dispatchers.IO) { api.removeMember(detail.id, memberId) } }
                        .onSuccess {
                            Toast.makeText(context, context.getString(R.string.cloud_removed, memberName), Toast.LENGTH_SHORT).show()
                            manageFriendsDetail = runCatching { withContext(Dispatchers.IO) { api.getGroup(detail.id) } }.getOrNull()
                            refreshAll()
                        }
                        .onFailure { setBanner(it.message ?: context.getString(R.string.cloud_failed_to_remove_member), isError = true) }
                    busy = false
                }
            },
            onRequestLeaveOrDelete = {
                manageFriendsGroup = null
                confirmRemoveGroup = detail
            },
            onDismiss = { manageFriendsGroup = null },
        )
    }

    // Dialog 5: Confirm Leave / Delete
    confirmRemoveGroup?.let { target ->
        val isOwner = target.role == "owner"
        AlertDialog(
            onDismissRequest = { confirmRemoveGroup = null },
            title = { Text(if (isOwner) stringResource(R.string.cloud_delete, target.name.toString()) else stringResource(R.string.cloud_leave, target.name.toString())) },
            text = {
                Text(
                    if (isOwner) {
                        stringResource(R.string.cloud_deleting_removes_this_shared_group_and)
                    } else {
                        stringResource(R.string.cloud_you_will_lose_access_to_this)
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRemoveGroup = null
                        scope.launch {
                            busy = true
                            busyLabel = if (isOwner) context.getString(R.string.cloud_deleting_shared_group) else context.getString(R.string.cloud_leaving_group)
                            setBanner(null)
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    if (isOwner) api.deleteGroup(target.id) else api.leaveGroup(target.id)
                                    store.getLinkForGroup(target.id)?.let { store.removeLinkForServer(it.serverId) }
                                }
                            }.onSuccess {
                                setBanner(if (isOwner) context.getString(R.string.cloud_deleted, target.name) else context.getString(R.string.cloud_left, target.name))
                                refreshAll()
                            }.onFailure { setBanner(it.message ?: context.getString(R.string.cloud_action_failed), isError = true) }
                            busy = false
                            busyLabel = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(if (isOwner) stringResource(R.string.files_action_delete) else stringResource(R.string.cloud_leave_2)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveGroup = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/**
 * Per-server **Friend Access & Cloud Sync** page (opened from Server Settings OR directly by
 * tapping a server's Shared badge on the Home screen).
 */
@Composable
fun ServerCloudSyncPage(
    server: ServerConfig,
    isServerRunningLocally: Boolean = false,
    syncRefreshTick: Int = 0,
    onOpenCloudSyncAccount: () -> Unit,
    onSyncStateChanged: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { SyncStore(context.filesDir) }
    val coordinator = remember(context, store) { ServerSyncCoordinator(context.filesDir, store) }

    var session by remember { mutableStateOf(store.loadSession()) }
    var link by remember(server.id) { mutableStateOf(store.getLinkForServer(server.id)) }
    var groups by remember { mutableStateOf<List<SyncGroup>>(emptyList()) }
    var remoteGroup by remember { mutableStateOf<SyncGroup?>(null) }
    var missingMods by remember { mutableStateOf<MissingModsSummary?>(null) }
    var hasLocalWorld by remember(server.id) { mutableStateOf(coordinator.findLocalWorldFile(server) != null) }

    var busy by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    var showJoinDialog by remember { mutableStateOf(false) }
    var showFriendsDialog by remember { mutableStateOf(false) }
    var confirmOverwriteRev by remember { mutableStateOf<Int?>(null) }
    var confirmUnlink by remember { mutableStateOf(false) }

    fun reload() {
        session = store.loadSession()
        link = store.getLinkForServer(server.id)
        hasLocalWorld = coordinator.findLocalWorldFile(server) != null
        if (session == null) {
            groups = emptyList()
            remoteGroup = null
            missingMods = null
            return
        }
        scope.launch {
            busy = true
            runCatching {
                withContext(Dispatchers.IO) {
                    val all = coordinator.api.listGroups()
                    val currentLink = store.getLinkForServer(server.id)
                    val detail = currentLink?.let { l ->
                        runCatching { coordinator.api.getGroup(l.groupId) }.getOrNull()
                            ?: all.firstOrNull { it.id == l.groupId }
                    }
                    val missing = if (server.software.supportsMods && detail?.modManifest != null) {
                        coordinator.inspectMissingMods(server, detail.modManifest)
                    } else {
                        null
                    }
                    Triple(all, detail, missing)
                }
            }.onSuccess { (all, detail, missing) ->
                groups = all
                remoteGroup = detail
                missingMods = missing
                hasLocalWorld = coordinator.findLocalWorldFile(server) != null
            }.onFailure { err ->
                isError = true
                statusMessage = err.message ?: context.getString(R.string.cloud_could_not_reach_sync_server)
            }
            busy = false
        }
    }

    LaunchedEffect(server.id, syncRefreshTick) { reload() }
    BackHandler { onBack() }

    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            ToolHeading(stringResource(R.string.cloud_friend_access_sync), R.drawable.pixel_cloud, Modifier.weight(1f), server.name)
            IconButton(onClick = { reload() }, enabled = !busy) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.cloud_refresh),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val progress = progressText
            if (busy && progress != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = progress,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            val status = statusMessage
            if (status != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Text(
                        text = status,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            if (session == null) {
                SyncCard {
                    Text(
                        text = stringResource(R.string.cloud_sign_in_to_share, server.name.toString()),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.cloud_create_a_free_account_so_your),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onOpenCloudSyncAccount, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.cloud_sign_in_create_account))
                    }
                }
            } else {
                val activeLink = link
                if (activeLink == null) {
                    // 1-tap Share right from this server!
                    SyncCard {
                        Text(
                            text = stringResource(R.string.cloud_share_this_server_with_friends),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.cloud_creates_a_shared_group_for_uploads, server.name.toString()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        progressText = context.getString(R.string.cloud_sharing, server.name)
                                        statusMessage = null
                                        runCatching {
                                            withContext(Dispatchers.IO) {
                                                coordinator.shareLocalServer(server, server.name)
                                            }
                                        }.onSuccess { res ->
                                            link = res.link
                                            remoteGroup = res.group
                                            isError = false
                                            copyText(context, context.getString(R.string.cloud_invite_code), res.group.inviteCode)
                                            statusMessage = context.getString(R.string.cloud_invite_code_copied, res.summary, res.group.inviteCode)
                                            onSyncStateChanged()
                                            reload()
                                        }.onFailure { err ->
                                            isError = true
                                            statusMessage = err.message ?: context.getString(R.string.cloud_failed_to_share_server)
                                        }
                                        busy = false
                                        progressText = null
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.cloud_share_now))
                            }
                            OutlinedButton(
                                onClick = { showJoinDialog = true },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.cloud_join_code))
                            }
                        }
                    }

                    if (groups.isNotEmpty()) {
                        UiSectionLabel(title = stringResource(R.string.cloud_or_link_to_an_existing_group))
                        groups.forEach { g ->
                            SyncCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = g.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = if (g.world.revision > 0) {
                                                stringResource(R.string.cloud_code_cloud_world_v, g.inviteCode, g.world.revision.toString())
                                            } else {
                                                stringResource(R.string.cloud_code_no_world_yet, g.inviteCode)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val newLink = ServerSyncLink(
                                                serverId = server.id,
                                                groupId = g.id,
                                                groupName = g.name,
                                            )
                                            store.saveLink(newLink)
                                            link = newLink
                                            remoteGroup = g
                                            isError = false
                                            statusMessage = context.getString(R.string.cloud_linked_to, server.name, g.name)
                                            onSyncStateChanged()
                                            reload()
                                        },
                                        enabled = !busy,
                                    ) { Text(stringResource(R.string.cloud_link)) }
                                }
                            }
                        }
                    }
                } else {
                    // LINKED STATE — Aternos-style dashboard
                    val group = remoteGroup
                    val host = group?.host
                    val isHosted = host?.active == true

                    // 1. Live Status & Invite Card
                    SyncCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = group?.name ?: activeLink.groupName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (group != null && group.members.isNotEmpty()) {
                                        context.resources.getQuantityString(R.plurals.cloud_friends_have_access, group.members.size, group.members.size)
                                    } else {
                                        stringResource(R.string.cloud_shared_group_active)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            UiStatusPill(
                                text = if (isHosted) stringResource(R.string.cloud_hosted) else stringResource(R.string.card_menu_status_offline),
                                accentColor = if (isHosted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (host != null && host.active) {
                            Spacer(modifier = Modifier.height(10.dp))
                            LiveHostBanner(
                                username = host.username ?: "member",
                                address = host.address,
                                onCopyAddress = { addr -> copyText(context, context.getString(R.string.cloud_server_ip), addr) },
                            )
                        }

                        if (isServerRunningLocally) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = stringResource(R.string.cloud_this_server_is_running_right_now),
                                    modifier = Modifier.padding(10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }

                        group?.world?.expiryWarning?.let { warn ->
                            Spacer(modifier = Modifier.height(10.dp))
                            ExpiryWarningBanner(
                                warning = warn,
                                busy = busy,
                                onKeepAlive = {
                                    scope.launch {
                                        busy = true
                                        progressText = context.getString(R.string.cloud_resetting_backup_timer)
                                        runCatching { withContext(Dispatchers.IO) { coordinator.api.keepAliveWorld(activeLink.groupId) } }
                                            .onSuccess {
                                                isError = false
                                                statusMessage = context.getString(R.string.cloud_cloud_backup_timer_reset_for_30)
                                                reload()
                                            }
                                            .onFailure {
                                                isError = true
                                                statusMessage = it.message ?: context.getString(R.string.cloud_keep_alive_failed)
                                            }
                                        busy = false
                                        progressText = null
                                    }
                                },
                            )
                        }

                        if (group != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { copyText(context, context.getString(R.string.cloud_invite_code), group.inviteCode) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(group.inviteCode, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { showFriendsDialog = true },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.People, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.cloud_friends, group.members.size.coerceAtLeast(1)), maxLines = 1)
                                }
                            }
                        }
                    }

                    // 2. World Sync Card
                    SyncCard {
                        Text(
                            text = stringResource(R.string.cloud_world_sync),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val remoteRev = group?.world?.revision ?: 0
                        val worldStatusLine = when {
                            remoteRev == 0 && !hasLocalWorld ->
                                stringResource(R.string.cloud_no_world_yet_tap_start_on)
                            remoteRev == 0 && hasLocalWorld ->
                                stringResource(R.string.cloud_local_world_ready_tap_upload_world)
                            activeLink.localWorldRevision == remoteRev && hasLocalWorld ->
                                stringResource(R.string.cloud_up_to_date, remoteRev, MemoryAllocation.formatBytes(group?.world?.sizeBytes ?: 0L), group?.world?.updatedAtMillis?.let { stringResource(R.string.cloud_time_suffix, formatRelativeTime(it)) }.orEmpty())
                            else ->
                                stringResource(R.string.cloud_cloud_has_v_this_phone_has, remoteRev, MemoryAllocation.formatBytes(group?.world?.sizeBytes ?: 0L), activeLink.localWorldRevision)
                        }
                        Text(
                            text = worldStatusLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        progressText = context.getString(R.string.cloud_downloading_latest_cloud_world)
                                        runCatching { withContext(Dispatchers.IO) { coordinator.pullLatestToServer(server) } }
                                            .onSuccess { summary ->
                                                isError = false
                                                statusMessage = summary
                                                onSyncStateChanged()
                                                reload()
                                            }
                                            .onFailure { err ->
                                                isError = true
                                                statusMessage = err.message ?: context.getString(R.string.cloud_download_failed)
                                            }
                                        busy = false
                                        progressText = null
                                    }
                                },
                                enabled = !busy && !isServerRunningLocally,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.cloud_download), maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        progressText = context.getString(R.string.cloud_uploading_local_world_to_cloud)
                                        runCatching { withContext(Dispatchers.IO) { coordinator.pushWorldNow(server, forceOverwrite = false) } }
                                            .onSuccess { summary ->
                                                isError = false
                                                statusMessage = summary
                                                onSyncStateChanged()
                                                reload()
                                            }
                                            .onFailure { err ->
                                                val apiErr = err as? SyncApiException
                                                if (apiErr?.statusCode == 409 && apiErr.currentRevision != null) {
                                                    confirmOverwriteRev = apiErr.currentRevision
                                                } else {
                                                    isError = true
                                                    statusMessage = err.message ?: context.getString(R.string.cloud_upload_failed)
                                                }
                                            }
                                        busy = false
                                        progressText = null
                                    }
                                },
                                enabled = !busy && !isServerRunningLocally && hasLocalWorld && (!isHosted || host?.userId == session?.user?.id),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.cloud_upload_world), maxLines = 1)
                            }
                        }
                    }

                    // 3. Modpack Sync Card (tModLoader only)
                    if (server.software.supportsMods) {
                        SyncCard {
                            Text(
                                text = stringResource(R.string.cloud_modpack_sync),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val modSummary = missingMods
                            val modDesc = when {
                                group == null || group.modManifestRevision == 0 ->
                                    stringResource(R.string.cloud_no_shared_modpack_yet_enable_your)
                                modSummary == null ->
                                    stringResource(R.string.cloud_group_modpack_rev, group.modManifestRevision)
                                modSummary.hasMissing -> {
                                    val count = modSummary.missingModIds.size.coerceAtLeast(modSummary.missingWorkshopIds.size + modSummary.missingCustomMods.size)
                                    stringResource(R.string.cloud_group_uses_mod_s_missing_on, modSummary.totalEnabled, count)
                                }
                                else ->
                                    stringResource(R.string.cloud_all_group_mod_s_are_installed, modSummary.totalEnabled)
                            }
                            Text(
                                text = modDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (modSummary?.hasMissing == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val installLabel = if (modSummary?.hasMissing == true) {
                                    stringResource(R.string.cloud_install_missing)
                                } else {
                                    stringResource(R.string.cloud_sync_mods)
                                }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            progressText = context.getString(R.string.cloud_syncing_installing_group_mods)
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    coordinator.syncAndInstallMods(
                                                        context = context,
                                                        server = server,
                                                        groupId = activeLink.groupId,
                                                        onProgress = { msg -> progressText = msg },
                                                    )
                                                }
                                            }.onSuccess { summary ->
                                                isError = false
                                                statusMessage = summary
                                                onSyncStateChanged()
                                                reload()
                                            }.onFailure { err ->
                                                isError = true
                                                statusMessage = err.message ?: context.getString(R.string.cloud_mod_sync_failed)
                                            }
                                            busy = false
                                            progressText = null
                                        }
                                    },
                                    enabled = !busy && !isServerRunningLocally && (group?.modManifestRevision ?: 0) > 0,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(installLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            progressText = context.getString(R.string.cloud_uploading_modpack_to_group)
                                            runCatching { withContext(Dispatchers.IO) { coordinator.pushModManifestFromServer(server) } }
                                                .onSuccess { summary ->
                                                    isError = false
                                                    statusMessage = summary
                                                    onSyncStateChanged()
                                                    reload()
                                                }
                                                .onFailure { err ->
                                                    isError = true
                                                    statusMessage = err.message ?: context.getString(R.string.cloud_push_mods_failed)
                                                }
                                            busy = false
                                            progressText = null
                                        }
                                    },
                                    enabled = !busy && !isServerRunningLocally,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.cloud_upload_mods), maxLines = 1)
                                }
                            }
                        }
                    }

                    // 4. Auto-Backup Interval Card
                    SyncCard {
                        Text(
                            text = stringResource(R.string.cloud_auto_backup_while_hosting),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.cloud_periodically_saves_and_uploads_your_world),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ServerSyncLink.INTERVAL_OPTIONS.forEach { mins ->
                                FilterChip(
                                    selected = activeLink.syncIntervalMinutes == mins,
                                    onClick = {
                                        val updated = activeLink.copy(syncIntervalMinutes = mins)
                                        store.saveLink(updated)
                                        link = updated
                                        onSyncStateChanged()
                                    },
                                    label = { Text(if (mins == 0) stringResource(R.string.cloud_stop_only) else "${mins}m") },
                                )
                            }
                        }
                    }

                    // 5. Unlink Server
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(
                            onClick = { confirmUnlink = true },
                            enabled = !busy && !isServerRunningLocally,
                        ) {
                            Icon(
                                Icons.Outlined.LinkOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.cloud_unlink_from, activeLink.groupName), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    // Join code dialog inside Server Settings
    if (showJoinDialog) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            title = { Text(stringResource(R.string.cloud_join_link_with_code)) },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase(Locale.US).filter { ch -> ch.isLetterOrDigit() }.take(12) },
                    label = { Text(stringResource(R.string.cloud_t_8_char_invite_code)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = code.trim()
                        showJoinDialog = false
                        scope.launch {
                            busy = true
                            progressText = context.getString(R.string.cloud_joining_group)
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    val joined = coordinator.api.joinGroup(trimmed)
                                    val newLink = ServerSyncLink(serverId = server.id, groupId = joined.id, groupName = joined.name)
                                    store.saveLink(newLink)
                                    joined to newLink
                                }
                            }.onSuccess { (joined, newLink) ->
                                link = newLink
                                remoteGroup = joined
                                isError = false
                                statusMessage = context.getString(R.string.cloud_joined_linked_to_tap_download_to, joined.name)
                                onSyncStateChanged()
                                reload()
                            }.onFailure { err ->
                                isError = true
                                statusMessage = err.message ?: context.getString(R.string.cloud_failed_to_join_group)
                            }
                            busy = false
                            progressText = null
                        }
                    },
                    enabled = code.trim().length >= 4,
                ) { Text(stringResource(R.string.cloud_join_link)) }
            },
            dismissButton = { TextButton(onClick = { showJoinDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    // Friends & Access dialog inside Server Settings
    val currentGroup = remoteGroup
    if (showFriendsDialog && currentGroup != null) {
        FriendsAccessDialog(
            group = currentGroup,
            isOwner = currentGroup.role == "owner",
            currentUserId = session?.user?.id,
            busy = busy,
            onCopyInvite = { copyText(context, context.getString(R.string.cloud_invite_code), currentGroup.inviteCode) },
            onShareInvite = { shareInviteCode(context, currentGroup.name, currentGroup.inviteCode) },
            onRotateInvite = {
                scope.launch {
                    busy = true
                    runCatching { withContext(Dispatchers.IO) { coordinator.api.rotateInvite(currentGroup.id) } }
                        .onSuccess { newCode ->
                            copyText(context, context.getString(R.string.cloud_new_invite_code), newCode)
                            reload()
                        }
                        .onFailure {
                            isError = true
                            statusMessage = it.message ?: context.getString(R.string.cloud_failed_to_generate_new_code)
                        }
                    busy = false
                }
            },
            onRemoveMember = { memberId, memberName ->
                scope.launch {
                    busy = true
                    runCatching { withContext(Dispatchers.IO) { coordinator.api.removeMember(currentGroup.id, memberId) } }
                        .onSuccess {
                            Toast.makeText(context, context.getString(R.string.cloud_removed, memberName), Toast.LENGTH_SHORT).show()
                            reload()
                        }
                        .onFailure {
                            isError = true
                            statusMessage = it.message ?: context.getString(R.string.cloud_failed_to_remove_member)
                        }
                    busy = false
                }
            },
            onRequestLeaveOrDelete = {
                showFriendsDialog = false
                onOpenCloudSyncAccount()
            },
            onDismiss = { showFriendsDialog = false },
        )
    }

    // Overwrite confirmation dialog when cloud has a newer world revision
    confirmOverwriteRev?.let { cloudRev ->
        AlertDialog(
            onDismissRequest = { confirmOverwriteRev = null },
            title = { Text(stringResource(R.string.cloud_overwrite_cloud_world)) },
            text = {
                Text(
                    stringResource(R.string.cloud_the_cloud_currently_has_a_newer, cloudRev, cloudRev),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmOverwriteRev = null
                        scope.launch {
                            busy = true
                            progressText = context.getString(R.string.cloud_uploading_local_world)
                            runCatching { withContext(Dispatchers.IO) { coordinator.pushWorldNow(server, forceOverwrite = true) } }
                                .onSuccess { summary ->
                                    isError = false
                                    statusMessage = summary
                                    onSyncStateChanged()
                                    reload()
                                }
                                .onFailure { err ->
                                    isError = true
                                    statusMessage = err.message ?: context.getString(R.string.cloud_upload_failed)
                                }
                            busy = false
                            progressText = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(R.string.cloud_overwrite_cloud)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmOverwriteRev = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmUnlink) {
        val groupName = link?.groupName ?: stringResource(R.string.cloud_this_group)
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            title = { Text(stringResource(R.string.cloud_unlink_server)) },
            text = {
                Text(stringResource(R.string.cloud_stops_syncing_with_your_local_world, server.name.toString(), groupName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmUnlink = false
                        store.removeLinkForServer(server.id)
                        link = null
                        remoteGroup = null
                        missingMods = null
                        isError = false
                        statusMessage = context.getString(R.string.cloud_unlinked_from, server.name, groupName)
                        onSyncStateChanged()
                    },
                ) { Text(stringResource(R.string.cloud_unlink)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnlink = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SharedServerCard(
    group: SyncGroup,
    localServer: ServerConfig?,
    canLinkExisting: Boolean,
    busy: Boolean,
    onCopy: (String, String) -> Unit,
    onShareInvite: () -> Unit,
    onStartLocal: () -> Unit,
    onManageLocal: () -> Unit,
    onAddToMyServers: () -> Unit,
    onLinkExisting: () -> Unit,
    onOpenFriends: () -> Unit,
    onKeepAlive: () -> Unit,
) {
    val strCloudServerIp = stringResource(R.string.cloud_server_ip)
    val strCloudInviteCode = stringResource(R.string.cloud_invite_code)
    val isHosted = group.host.active
    SyncCard {
        // Header row: Server name + software + Online/Offline pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val swLabel = if (group.software.equals("terraria", ignoreCase = true)) stringResource(R.string.cloud_vanilla) else "tModLoader"
                val worldInfo = if (group.world.revision > 0) {
                    stringResource(R.string.cloud_world_v, group.world.revision.toString(), MemoryAllocation.formatBytes(group.world.sizeBytes)) +
                        (group.world.updatedAtMillis?.let { stringResource(R.string.cloud_time_suffix, formatRelativeTime(it)) }.orEmpty())
                } else {
                    stringResource(R.string.cloud_no_world_uploaded_yet)
                }
                Text(
                    text = "$swLabel · $worldInfo",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            UiStatusPill(
                text = if (isHosted) stringResource(R.string.card_menu_status_online) else stringResource(R.string.card_menu_status_offline),
                accentColor = if (isHosted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Live Host Banner (if someone is hosting right now)
        if (isHosted) {
            Spacer(modifier = Modifier.height(10.dp))
            LiveHostBanner(
                username = group.host.username ?: "member",
                address = group.host.address,
                onCopyAddress = { addr -> onCopy(strCloudServerIp, addr) },
            )
        }

        // 30-day inactivity warning if present
        group.world.expiryWarning?.let { warn ->
            Spacer(modifier = Modifier.height(10.dp))
            ExpiryWarningBanner(warning = warn, busy = busy, onKeepAlive = onKeepAlive)
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Local server actions (Aternos-style!)
        if (localServer != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = stringResource(R.string.cloud_on_this_phone, localServer.name.toString()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isHosted) {
                    Button(
                        onClick = onStartLocal,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_start))
                    }
                }
                OutlinedButton(
                    onClick = onManageLocal,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.cloud_sync_mods_2))
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onAddToMyServers,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.cloud_add_to_my_servers), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (canLinkExisting) {
                    OutlinedButton(
                        onClick = onLinkExisting,
                        enabled = !busy,
                    ) {
                        Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.cloud_link))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        Spacer(modifier = Modifier.height(8.dp))

        // Footer: Invite code copy + share + Friends & Access
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(
                    onClick = { onCopy(strCloudInviteCode, group.inviteCode) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(group.inviteCode, style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = onShareInvite, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.cloud_share_invite_code),
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onOpenFriends, enabled = !busy) {
                Icon(Icons.Outlined.People, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(stringResource(R.string.cloud_friends_access))
            }
        }
    }
}

@Composable
private fun FriendsAccessDialog(
    group: SyncGroup,
    isOwner: Boolean,
    currentUserId: String?,
    busy: Boolean,
    onCopyInvite: () -> Unit,
    onShareInvite: () -> Unit,
    onRotateInvite: () -> Unit,
    onRemoveMember: (String, String) -> Unit,
    onRequestLeaveOrDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cloud_friends_2, group.name.toString())) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.cloud_invite_code_2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(group.inviteCode, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onCopyInvite) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.files_action_copy))
                        }
                        IconButton(onClick = onShareInvite) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.editor_share))
                        }
                    }
                }

                if (isOwner) {
                    TextButton(onClick = onRotateInvite, enabled = !busy) {
                        Text(stringResource(R.string.cloud_generate_new_invite_code))
                    }
                }

                Text(
                    text = stringResource(R.string.cloud_members, group.members.size.coerceAtLeast(1)),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                if (group.members.isEmpty()) {
                    Text(
                        text = stringResource(R.string.cloud_loading_member_list),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    group.members.forEach { member ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "@${member.username}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (member.role == "owner") {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.cloud_owner),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            if (isOwner && member.id != currentUserId) {
                                TextButton(
                                    onClick = { onRemoveMember(member.id, member.username) },
                                    enabled = !busy,
                                ) {
                                    Text(stringResource(R.string.installations_remove), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                TextButton(
                    onClick = onRequestLeaveOrDelete,
                    enabled = !busy,
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isOwner) stringResource(R.string.cloud_delete_shared_group) else stringResource(R.string.cloud_leave_shared_group),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.files_operation_success)) }
        },
    )
}

@Composable
private fun LiveHostBanner(
    username: String,
    address: String?,
    onCopyAddress: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.dashboard_hosted_by, username.toString()),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = address ?: stringResource(R.string.cloud_starting_server_lan_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!address.isNullOrBlank()) {
                Button(
                    onClick = { onCopyAddress(address) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.cloud_copy_ip), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ExpiryWarningBanner(
    warning: SyncExpiryWarning,
    busy: Boolean,
    onKeepAlive: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = warning.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onKeepAlive, enabled = !busy) {
                Text(stringResource(R.string.cloud_keep_alive), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BulletLine(num: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = num,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SyncCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(UiTokens.CardRadius),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun formatRelativeTime(timestampMillis: Long): String {
    val diffSec = ((System.currentTimeMillis() - timestampMillis) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> stringResource(R.string.cloud_just_now)
        diffSec < 3600L -> stringResource(R.string.cloud_minutes_ago, diffSec / 60L)
        diffSec < 86_400L -> stringResource(R.string.cloud_hours_ago, diffSec / 3600L)
        else -> stringResource(R.string.cloud_days_ago, diffSec / 86_400L)
    }
}

private fun copyText(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, context.getString(R.string.cloud_label_copied, label), Toast.LENGTH_SHORT).show()
}

private fun shareInviteCode(context: Context, groupName: String, code: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_TEXT,
            context.getString(R.string.cloud_join_my_shared_terraria_server_in, groupName, code),
        )
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.cloud_share_invite_code_2)))
    }.onFailure {
        copyText(context, context.getString(R.string.cloud_invite_code), code)
    }
}

/** Every file name in an import source tree, folders not included. */
private fun ImportSource.allFileNames(): List<String> =
    if (isDirectory) children().flatMap { it.allFileNames() } else listOf(name)
