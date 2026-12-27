package com.tml.pockethoster.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.data.ServerModMemoryState
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaTextCleaner
import com.tml.pockethoster.runtime.WorkshopBridgeClient
import com.tml.pockethoster.runtime.WorkshopContentInstaller
import com.tml.pockethoster.runtime.WorkshopDownloads
import com.tml.pockethoster.runtime.WorkshopImageLoader
import com.tml.pockethoster.runtime.WorkshopItemSummary
import com.tml.pockethoster.runtime.WorkshopQueryCache
import com.tml.pockethoster.runtime.WorkshopCollectionEntry
import com.tml.pockethoster.runtime.WorkshopCollectionImporter
import com.tml.pockethoster.runtime.WorkshopCollectionPreview
import com.tml.pockethoster.runtime.WorkshopQueryResult
import com.tml.pockethoster.ui.theme.UiTokens
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.tml.pockethoster.R
import androidx.annotation.StringRes

enum class WorkshopBrowseMode {
    MODS,
    PLUGINS,
}

enum class PluginSubCategory(
    @StringRes val label: Int,
    val appId: Int,
    val categoryTag: String,
) {
    SERVER_PLUGINS(R.string.workshop_cat_server_plugins, WorkshopBridgeClient.APP_TMODLOADER, "Utilities"),
    SERVER_SIDE(R.string.workshop_cat_server_side, WorkshopBridgeClient.APP_TMODLOADER, "Server"),
    LIBRARIES(R.string.workshop_cat_libraries, WorkshopBridgeClient.APP_TMODLOADER, "Library"),
    WORLDS(R.string.workshop_cat_worlds, WorkshopBridgeClient.APP_TERRARIA, "@terraria-worlds"),
    RESOURCE_PACKS(R.string.workshop_cat_resource_packs, WorkshopBridgeClient.APP_TERRARIA, "@terraria-packs"),
}

private val SteamBlueAccent = Color(0xFF66C0F4)
private val SteamBadgeBg = Color(0xFF17283A)

private val SortOptions = listOf(
    "popular" to R.string.workshop_sort_popular,
    "subscriptions" to R.string.workshop_sort_most_subscribed,
    "updated" to R.string.workshop_sort_updated,
    "highestRated" to R.string.workshop_sort_top_rated,
    "newest" to R.string.files_sort_newest,
)

@Composable
fun SteamWorkshopPanel(
    mode: WorkshopBrowseMode,
    server: ServerConfig?,
    serverMemory: ServerModMemoryState,
    libraryMemory: ServerModMemoryState = ServerModMemoryState(),
    installedModIdsLower: Set<String>,
    linuxReady: Boolean,
    onImportLocalPlugin: (() -> Unit)? = null,
    onItemInstalled: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Search text to open with, e.g. a missing dependency's name from the start check. */
    initialSearch: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pluginCategory by rememberSaveable { mutableStateOf(PluginSubCategory.SERVER_PLUGINS) }
    var searchInput by rememberSaveable(mode, initialSearch) { mutableStateOf(initialSearch.orEmpty()) }
    var submittedSearch by rememberSaveable(mode, initialSearch) { mutableStateOf(initialSearch.orEmpty().trim()) }
    var selectedSort by rememberSaveable(mode) { mutableStateOf("popular") }
    var page by rememberSaveable(mode) { mutableIntStateOf(1) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    val activeAppId = if (mode == WorkshopBrowseMode.MODS) {
        WorkshopBridgeClient.APP_TMODLOADER
    } else {
        pluginCategory.appId
    }
    val activeCategory = if (mode == WorkshopBrowseMode.MODS) null else pluginCategory.categoryTag
    val isPluginInstall = mode == WorkshopBrowseMode.PLUGINS && activeAppId == WorkshopBridgeClient.APP_TMODLOADER

    val queryKey = remember(activeAppId, activeCategory, selectedSort, submittedSearch, page) {
        WorkshopQueryCache.queryKey(activeAppId, activeCategory, selectedSort, submittedSearch, page)
    }
    val initialCached = remember(queryKey) { WorkshopQueryCache.peekMemory(queryKey) }

    var isLoading by remember { mutableStateOf(false) }
    var isRefreshingInBackground by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var items by remember(queryKey) { mutableStateOf(initialCached?.result?.items.orEmpty()) }
    var totalResults by remember(queryKey) { mutableStateOf(initialCached?.result?.total ?: 0L) }
    var lastLoadedReloadNonce by remember { mutableIntStateOf(reloadNonce) }

    // Downloads run in WorkshopDownloads (inside a foreground service), several at once; this
    // screen only shows them and the last outcome.
    val activeDownloads by WorkshopDownloads.active.collectAsState()
    var downloadStatus by remember { mutableStateOf<String?>(null) }
    val currentOnItemInstalled by rememberUpdatedState(onItemInstalled)
    LaunchedEffect(Unit) {
        WorkshopDownloads.results.collect { result ->
            val r = result.request
            downloadStatus = when {
                !result.success -> result.message
                r.appId == WorkshopBridgeClient.APP_TMODLOADER -> result.message
                else -> "${result.message} → ${r.serverName.orEmpty()}"
            }
            if (result.success) currentOnItemInstalled(result.message)
        }
    }
    fun isDownloading(item: WorkshopItemSummary): Boolean =
        activeDownloads.containsKey(WorkshopDownloads.key(item.appId, item.id))

    var inspectingItem by remember { mutableStateOf<WorkshopItemSummary?>(null) }
    var inspectingDetailsLoading by remember { mutableStateOf(false) }
    var showCollectionImport by remember { mutableStateOf(false) }

    val bridgeBundled = remember(context) { WorkshopBridgeClient.isBridgeBundled(context) }

    LaunchedEffect(queryKey, reloadNonce, linuxReady) {
        WorkshopImageLoader.init(context.cacheDir)
        val forceRefresh = reloadNonce != lastLoadedReloadNonce
        lastLoadedReloadNonce = reloadNonce

        // 1. Check memory + disk cache first for instant display even before Steam answers
        val cached = withContext(Dispatchers.IO) {
            WorkshopQueryCache.get(context.cacheDir, queryKey)
        }
        if (cached != null) {
            items = cached.result.items
            totalResults = cached.result.total
            errorMessage = null
            if (cached.isFresh && !forceRefresh) {
                isLoading = false
                isRefreshingInBackground = false
                return@LaunchedEffect
            }
        }

        if (!linuxReady || !bridgeBundled) {
            isLoading = false
            isRefreshingInBackground = false
            return@LaunchedEffect
        }

        if (cached != null) {
            isRefreshingInBackground = true
            isLoading = false
        } else {
            isLoading = true
            isRefreshingInBackground = false
        }
        errorMessage = null
        val trimmed = submittedSearch.trim()
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (trimmed.matches(Regex("^[0-9]{6,20}$"))) {
                    val single = WorkshopQueryCache.getDetails(activeAppId, trimmed)
                        .takeIf { !forceRefresh }
                        ?: WorkshopBridgeClient.getDetails(context, activeAppId, trimmed).also {
                            WorkshopQueryCache.putDetails(it)
                        }
                    WorkshopQueryResult(appId = activeAppId, total = 1L, items = listOf(single))
                } else {
                    WorkshopBridgeClient.query(
                        context = context,
                        appId = activeAppId,
                        sort = selectedSort,
                        page = page,
                        pageSize = 20,
                        search = trimmed.ifBlank { null },
                        category = activeCategory,
                        version = if (activeAppId == WorkshopBridgeClient.APP_TMODLOADER) "1.4.4" else null,
                    )
                }
            }
        }
        isLoading = false
        isRefreshingInBackground = false
        result.onSuccess { res ->
            items = res.items
            totalResults = res.total
            withContext(Dispatchers.IO) {
                WorkshopQueryCache.put(context.cacheDir, queryKey, res)
            }
        }.onFailure { err ->
            if (items.isEmpty()) {
                errorMessage = err.message ?: context.getString(R.string.workshop_failed_to_query_steam_workshop)
            }
        }
    }

    fun startDownload(item: WorkshopItemSummary, includeDependencies: Boolean) {
        val requiresServer = item.appId == WorkshopBridgeClient.APP_TERRARIA
        if (requiresServer && server == null) {
            downloadStatus = context.getString(R.string.workshop_create_a_server_first_to_install)
            return
        }
        val depIds = if (includeDependencies && item.appId == WorkshopBridgeClient.APP_TMODLOADER) {
            item.dependencyIds.distinct().filterNot { depId ->
                libraryMemory.isWorkshopItemInstalled(WorkshopBridgeClient.APP_TMODLOADER, depId) ||
                    serverMemory.isWorkshopItemInstalled(WorkshopBridgeClient.APP_TMODLOADER, depId)
            }
        } else {
            emptyList()
        }
        val started = WorkshopDownloads.enqueue(
            context,
            WorkshopDownloads.Request(
                appId = item.appId,
                itemId = item.id,
                title = item.title,
                serverId = server?.id,
                serverName = server?.name,
                isPlugin = isPluginInstall,
                dependencyIds = depIds,
            ),
        )
        if (!started) downloadStatus = context.getString(R.string.workshop_is_already_downloading, item.title.ifBlank { item.id })
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Target server memory indicator + Plugin sub-category switcher
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = SteamBadgeBg.copy(alpha = 0.82f),
            border = BorderStroke(1.dp, SteamBlueAccent.copy(alpha = 0.4f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudDownload,
                    contentDescription = null,
                    tint = SteamBlueAccent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (mode == WorkshopBrowseMode.MODS) {
                            stringResource(R.string.workshop_steam_workshop_tmodloader_1_4_4)
                        } else {
                            stringResource(R.string.workshop_steam_plugin_server_content_store)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFEAF4FF),
                    )
                    FitText(
                        text = when {
                            activeAppId == WorkshopBridgeClient.APP_TMODLOADER -> stringResource(R.string.workshop_saves_to_shared_mod_library_toggle)
                            server != null -> stringResource(R.string.workshop_installs_directly_into_anonymous_steam_session, server.name.toString())
                            else -> stringResource(R.string.workshop_browse_only_create_a_server_to)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SteamBlueAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onImportLocalPlugin != null && mode == WorkshopBrowseMode.PLUGINS) {
                    IconButton(onClick = onImportLocalPlugin) {
                        Icon(
                            imageVector = Icons.Outlined.UploadFile,
                            contentDescription = stringResource(R.string.workshop_import_local_plugin),
                            tint = SteamBlueAccent,
                        )
                    }
                }
            }
        }

        if (mode == WorkshopBrowseMode.PLUGINS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginSubCategory.entries.forEach { sub ->
                    FilterChip(
                        selected = pluginCategory == sub,
                        onClick = {
                            pluginCategory = sub
                            page = 1
                        },
                        label = { FitText(stringResource(sub.label)) },
                    )
                }
            }
        }

        if (!linuxReady || !bridgeBundled) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (!linuxReady) {
                            stringResource(R.string.workshop_steam_workshop_unavailable)
                        } else {
                            stringResource(R.string.workshop_workshop_bridge_not_bundled)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (!linuxReady) {
                            stringResource(R.string.workshop_steam_workshop_runs_in_the_linux)
                        } else {
                            stringResource(R.string.workshop_this_apk_was_built_without_pockethoster)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Column
        }

        // Search input (supports keywords OR Workshop numeric ID)
        OutlinedTextField(
            value = searchInput,
            onValueChange = { searchInput = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (searchInput.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                searchInput = ""
                                submittedSearch = ""
                                page = 1
                            },
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.console_clear))
                        }
                    }
                    IconButton(
                        onClick = {
                            submittedSearch = searchInput.trim()
                            page = 1
                            reloadNonce++
                        },
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.moddeps_search))
                    }
                }
            },
            placeholder = {
                FitText(
                    text = if (mode == WorkshopBrowseMode.MODS) {
                        stringResource(R.string.workshop_search_steam_mods_or_paste_workshop)
                    } else {
                        stringResource(R.string.workshop_search_plugins_utilities_worlds_or_id)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    submittedSearch = searchInput.trim()
                    page = 1
                },
            ),
        )

        // Sort strip (+ Import Collection pill for Steam Mods)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (mode == WorkshopBrowseMode.MODS) {
                FilterChip(
                    selected = false,
                    onClick = { showCollectionImport = true },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.CollectionsBookmark,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { FitText(stringResource(R.string.workshop_collection)) },
                )
            }
            SortOptions.forEach { (key, label) ->
                FilterChip(
                    selected = selectedSort == key,
                    onClick = {
                        selectedSort = key
                        page = 1
                    },
                    label = { FitText(stringResource(label)) },
                )
            }
        }

        // One row per running download (name, percent, bar), then the last outcome.
        if (activeDownloads.isNotEmpty() || downloadStatus != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeDownloads.values.forEach { d ->
                        key(d.key) {
                            DownloadProgressRow(
                                title = d.title,
                                status = d.status,
                                progress = if (d.progressKnown && d.phase != WorkshopDownloads.Phase.INSTALLING) d.progress else null,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    downloadStatus?.let {
                        FitText(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (isRefreshingInBackground) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Results area
        when {
            isLoading && items.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.workshop_connecting_anonymously_to_steam_workshop),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            errorMessage != null && items.isEmpty() -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.workshop_steam_workshop_error),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(onClick = { reloadNonce++ }) {
                            Text(stringResource(R.string.installations_retry))
                        }
                    }
                }
            }
            items.isEmpty() -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = stringResource(R.string.workshop_no_steam_workshop_items_found_for),
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(items, key = { "${it.appId}:${it.id}" }) { item ->
                        val isInstalledInLibrary = libraryMemory.isWorkshopItemInstalled(item.appId, item.id) ||
                            serverMemory.isWorkshopItemInstalled(item.appId, item.id) ||
                            (item.internalName.isNotBlank() &&
                                item.internalName.lowercase(Locale.US) in installedModIdsLower)
                        val itemCanInstall = item.appId == WorkshopBridgeClient.APP_TMODLOADER || server != null
                        WorkshopItemCard(
                            item = item,
                            isInstalledOnServer = isInstalledInLibrary,
                            canInstall = itemCanInstall,
                            isDownloading = isDownloading(item),
                            anyDownloading = false,
                            onDownload = { startDownload(item, includeDependencies = true) },
                            onClick = {
                                val cachedFull = WorkshopQueryCache.getDetails(item.appId, item.id)
                                if (cachedFull != null) {
                                    inspectingItem = cachedFull
                                    inspectingDetailsLoading = false
                                } else {
                                    inspectingItem = item
                                    inspectingDetailsLoading = true
                                    scope.launch {
                                        val full = withContext(Dispatchers.IO) {
                                            runCatching { WorkshopBridgeClient.getDetails(context, item.appId, item.id) }.getOrNull()
                                        }
                                        inspectingDetailsLoading = false
                                        if (full != null) {
                                            WorkshopQueryCache.putDetails(full)
                                            if (inspectingItem?.id == item.id) {
                                                inspectingItem = full
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }

                    // Pagination footer
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { if (page > 1) page -= 1 },
                                enabled = page > 1 && !isLoading,
                            ) {
                                Text(stringResource(R.string.workshop_previous))
                            }
                            Text(
                                text = stringResource(R.string.workshop_page_total, page, formatCompactCount(totalResults)),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { page += 1 },
                                enabled = items.size >= 15 && !isLoading,
                            ) {
                                Text(stringResource(R.string.workshop_next))
                            }
                        }
                    }
                }
            }
        }
    }

    val activeDetail = inspectingItem
    if (activeDetail != null) {
        val installed = libraryMemory.isWorkshopItemInstalled(activeDetail.appId, activeDetail.id) ||
            serverMemory.isWorkshopItemInstalled(activeDetail.appId, activeDetail.id) ||
            (activeDetail.internalName.isNotBlank() &&
                activeDetail.internalName.lowercase(Locale.US) in installedModIdsLower)
        val detailTargetLabel = if (activeDetail.appId == WorkshopBridgeClient.APP_TMODLOADER) {
            stringResource(R.string.workshop_shared_library)
        } else {
            server?.name
        }
        WorkshopDetailSheet(
            item = activeDetail,
            targetLabel = detailTargetLabel,
            isInstalled = installed,
            isLoadingDetails = inspectingDetailsLoading,
            isDownloading = isDownloading(activeDetail),
            anyDownloading = false,
            onDownload = { includeDeps ->
                inspectingItem = null
                startDownload(activeDetail, includeDependencies = includeDeps)
            },
            onDismiss = { inspectingItem = null },
        )
    }

    if (showCollectionImport && mode == WorkshopBrowseMode.MODS) {
        val installedWorkshopIds = remember(libraryMemory, serverMemory) {
            (libraryMemory.workshopRecords.values.map { it.workshopId } +
                serverMemory.workshopRecords.values.map { it.workshopId })
                .filter { it.isNotBlank() }
                .toSet()
        }
        WorkshopCollectionImportSheet(
            targetServer = server,
            installedWorkshopIds = installedWorkshopIds,
            installedModIdsLower = installedModIdsLower,
            onImported = { summaryMsg ->
                showCollectionImport = false
                onItemInstalled(summaryMsg)
            },
            onDismiss = { showCollectionImport = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkshopItemCard(
    item: WorkshopItemSummary,
    isInstalledOnServer: Boolean,
    canInstall: Boolean,
    isDownloading: Boolean,
    anyDownloading: Boolean,
    onDownload: () -> Unit,
    onClick: () -> Unit,
) {
    val cleanTitle = remember(item.title) { TerrariaTextCleaner.stripTags(item.title).ifBlank { item.id } }
    val cleanDesc = remember(item.description) { TerrariaTextCleaner.stripTags(item.description) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (isInstalledOnServer) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                WorkshopThumbnail(
                    url = item.previewUrl,
                    size = 56.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    FitText(
                        text = cleanTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaLine = buildList {
                        if (item.author.isNotBlank()) add(item.author)
                        if (item.subscriptions > 0) add(stringResource(R.string.workshop_subs, formatCompactCount(item.subscriptions)))
                        if (item.fileSizeBytes > 0) add(formatModBytes(item.fileSizeBytes))
                    }.joinToString(" · ")
                    if (metaLine.isNotEmpty()) {
                        FitText(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (cleanDesc.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        FitText(
                            text = cleanDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (item.appId == WorkshopBridgeClient.APP_TMODLOADER && item.modSide.isNotBlank()) {
                        StatusBadgePill(
                            text = item.modSide,
                            container = if (item.modSide.equals("Client", true)) {
                                Color(0xFF3A2B0A)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            content = if (item.modSide.equals("Client", true)) {
                                Color(0xFFFACC15)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (item.votesUp > 0) {
                        StatusBadgePill(
                            text = "▲ ${formatCompactCount(item.votesUp)}",
                            container = SteamBadgeBg,
                            content = SteamBlueAccent,
                        )
                    }
                    if (item.dependencyIds.isNotEmpty()) {
                        StatusBadgePill(
                            text = stringResource(R.string.workshop_dep_s, item.dependencyIds.size),
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isDownloading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else if (isInstalledOnServer) {
                    OutlinedButton(
                        onClick = onDownload,
                        enabled = !anyDownloading,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(stringResource(R.string.installations_detail_installed_at))
                    }
                } else {
                    Button(
                        onClick = onDownload,
                        enabled = canInstall && !anyDownloading,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(if (canInstall) stringResource(R.string.recommendation_install_confirm) else stringResource(R.string.workshop_need_server))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WorkshopDetailSheet(
    item: WorkshopItemSummary,
    targetLabel: String?,
    isInstalled: Boolean,
    isLoadingDetails: Boolean,
    isDownloading: Boolean,
    anyDownloading: Boolean,
    onDownload: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cleanTitle = remember(item.title) { TerrariaTextCleaner.stripTags(item.title).ifBlank { item.id } }
    val cleanFull = remember(item.fullDescription, item.description) {
        TerrariaTextCleaner.stripTags(item.fullDescription.ifBlank { item.description })
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = UiTokens.sheetContainerColor(),
        scrimColor = UiTokens.sheetScrimColor(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (item.bannerUrl.isNotBlank() || item.previewUrl.isNotBlank()) {
                    WorkshopBanner(url = item.bannerUrl.ifBlank { item.previewUrl })
                }

                Text(
                    text = cleanTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusBadgePill(
                        text = stringResource(R.string.workshop_id, item.id.toString()),
                        container = SteamBadgeBg,
                        content = SteamBlueAccent,
                    )
                    if (item.author.isNotBlank()) {
                        StatusBadgePill(
                            text = stringResource(R.string.workshop_by, item.author),
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (item.subscriptions > 0) {
                        StatusBadgePill(
                            text = stringResource(R.string.workshop_subscribers, formatCompactCount(item.subscriptions)),
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (item.votesUp > 0) {
                        StatusBadgePill(
                            text = stringResource(R.string.workshop_likes, formatCompactCount(item.votesUp)),
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isLoadingDetails) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (item.dependencyIds.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(UiTokens.InnerRadius),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = stringResource(R.string.workshop_required_workshop_dependencies, item.dependencyIds.size),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = item.dependencyIds.joinToString(", ") { "#$it" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (cleanFull.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.modlist_description),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = cleanFull.take(2500),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Sticky bottom action footer so Install is always 1 tap away
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.dependencyIds.isNotEmpty()) {
                    Button(
                        onClick = { onDownload(true) },
                        enabled = targetLabel != null && !anyDownloading && !isDownloading,
                        shape = RoundedCornerShape(UiTokens.InnerRadius),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        FitText(
                            if (targetLabel != null) {
                                stringResource(R.string.workshop_install_dependency_s, item.dependencyIds.size)
                            } else {
                                stringResource(R.string.workshop_create_a_server_to_install)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { onDownload(false) },
                        enabled = targetLabel != null && !anyDownloading && !isDownloading,
                        shape = RoundedCornerShape(UiTokens.InnerRadius),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isInstalled) stringResource(R.string.workshop_reinstall_mod_only) else stringResource(R.string.workshop_install_mod_only))
                    }
                } else {
                    Button(
                        onClick = { onDownload(false) },
                        enabled = targetLabel != null && !anyDownloading && !isDownloading,
                        shape = RoundedCornerShape(UiTokens.InnerRadius),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        FitText(
                            when {
                                targetLabel == null -> stringResource(R.string.workshop_create_a_server_to_install)
                                isInstalled -> stringResource(R.string.workshop_reinstall_to, targetLabel.toString())
                                else -> stringResource(R.string.workshop_install_to, targetLabel.toString())
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkshopCollectionImportSheet(
    targetServer: ServerConfig?,
    installedWorkshopIds: Set<String>,
    installedModIdsLower: Set<String>,
    onImported: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var inputText by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<WorkshopCollectionPreview?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun loadCollection() {
        if (loading || installing) return
        loading = true
        errorText = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    WorkshopCollectionImporter.previewCollection(
                        context = context,
                        rawInput = inputText,
                        installedWorkshopIds = installedWorkshopIds,
                        installedModIdsLower = installedModIdsLower,
                    )
                }
            }
            loading = false
            result.onSuccess { loaded ->
                preview = loaded
                selectedIds = loaded.entries.filter { it.selectedByDefault }.map { it.summary.id }.toSet()
            }.onFailure { err ->
                errorText = err.message ?: context.getString(R.string.workshop_failed_to_load_steam_workshop_collection)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!installing) onDismiss() },
        sheetState = sheetState,
        containerColor = UiTokens.sheetContainerColor(),
        scrimColor = UiTokens.sheetScrimColor(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.workshop_import_steam_collection),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.workshop_paste_a_steam_workshop_collection_link),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it
                        errorText = null
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !loading && !installing,
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    placeholder = {
                        FitText(stringResource(R.string.workshop_collection_url_or_id), style = MaterialTheme.typography.bodySmall)
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { loadCollection() }),
                )
                Button(
                    onClick = { loadCollection() },
                    enabled = inputText.isNotBlank() && !loading && !installing,
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                ) {
                    Text(if (loading) "…" else stringResource(R.string.workshop_load))
                }
            }

            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (installing && progressText != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = progressText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            errorText?.let { err ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = err,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            preview?.let { col ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.workshop_mod_s_found_selected, col.entries.size, selectedIds.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = {
                            val serverSafe = col.entries.filter { !it.isClientOnly }.map { it.summary.id }.toSet()
                            selectedIds = if (selectedIds == serverSafe) emptySet() else serverSafe
                        },
                        enabled = !installing,
                    ) {
                        Text(stringResource(R.string.workshop_server_safe_only), style = MaterialTheme.typography.labelSmall)
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(col.entries, key = { it.summary.id }) { entry: WorkshopCollectionEntry ->
                        val checked = entry.summary.id in selectedIds
                        val cleanTitle = remember(entry.summary.title) {
                            TerrariaTextCleaner.stripTags(entry.summary.title).ifBlank { "#${entry.summary.id}" }
                        }
                        Surface(
                            onClick = {
                                if (!installing) {
                                    selectedIds = if (checked) selectedIds - entry.summary.id else selectedIds + entry.summary.id
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(UiTokens.InnerRadius),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { next ->
                                        if (!installing) {
                                            selectedIds = if (next) selectedIds + entry.summary.id else selectedIds - entry.summary.id
                                        }
                                    },
                                    enabled = !installing,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    FitText(
                                        text = cleanTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val metaBits = buildList {
                                        if (entry.summary.modSide.isNotBlank()) add(entry.summary.modSide)
                                        if (entry.alreadyInstalled) add(stringResource(R.string.installations_detail_installed_at))
                                        if (entry.isClientOnly) add(stringResource(R.string.workshop_client_only))
                                        if (entry.summary.fileSizeBytes > 0L) add(formatModBytes(entry.summary.fileSizeBytes))
                                    }.joinToString(" · ")
                                    if (metaBits.isNotEmpty()) {
                                        FitText(
                                            text = metaBits,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val selectedItems = col.entries.filter { it.summary.id in selectedIds }.map { it.summary }
                Button(
                    onClick = {
                        if (installing || selectedItems.isEmpty()) return@Button
                        installing = true
                        errorText = null
                        progressText = context.getString(R.string.workshop_preparing_mod_s, selectedItems.size)
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                WorkshopCollectionImporter.installSelectedItems(
                                    context = context,
                                    items = selectedItems,
                                    serverId = targetServer?.id,
                                    installedWorkshopIds = installedWorkshopIds,
                                    onProgress = { msg -> progressText = msg },
                                )
                            }
                            installing = false
                            progressText = null
                            val depNote = if (res.dependenciesInstalled > 0) context.getString(R.string.workshop_dependency_s, res.dependenciesInstalled) else ""
                            val summary = if (res.failed.isEmpty()) {
                                context.getString(R.string.workshop_installed_collection_mod_s, res.installedCount, depNote)
                            } else {
                                context.getString(R.string.workshop_installed_failed, res.installedCount, depNote, res.failed.size)
                            }
                            onImported(summary)
                        }
                    },
                    enabled = selectedItems.isNotEmpty() && !installing,
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.workshop_install_selected, selectedItems.size))
                }
            }
        }
    }
}

@Composable
private fun WorkshopThumbnail(url: String, size: Dp) {
    val context = LocalContext.current
    val initial = remember(url) { WorkshopImageLoader.peekBitmap(url, maxDimensionPx = 192) }
    val bmp by produceState<Bitmap?>(initialValue = initial, key1 = url) {
        if (initial != null) {
            value = initial
            return@produceState
        }
        value = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            WorkshopImageLoader.loadBitmap(url, maxDimensionPx = 192, cacheDir = context.cacheDir)
        }
    }
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier.size(size),
        shape = shape,
        color = SteamBadgeBg,
        border = BorderStroke(1.dp, SteamBlueAccent.copy(alpha = 0.28f)),
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape),
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Extension,
                    contentDescription = null,
                    tint = SteamBlueAccent.copy(alpha = 0.7f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun WorkshopBanner(url: String) {
    val context = LocalContext.current
    val initial = remember(url) { WorkshopImageLoader.peekBitmap(url, maxDimensionPx = 640) }
    val bmp by produceState<Bitmap?>(initialValue = initial, key1 = url) {
        if (initial != null) {
            value = initial
            return@produceState
        }
        value = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            WorkshopImageLoader.loadBitmap(url, maxDimensionPx = 640, cacheDir = context.cacheDir)
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(16.dp)),
        )
    }
}

private fun formatCompactCount(count: Long): String = when {
    count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
    else -> count.toString()
}
