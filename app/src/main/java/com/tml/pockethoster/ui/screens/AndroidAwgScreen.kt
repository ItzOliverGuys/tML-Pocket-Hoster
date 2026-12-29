package com.tml.pockethoster.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tml.pockethoster.R
import com.tml.pockethoster.awg.AndroidAwgAetherStyle
import com.tml.pockethoster.awg.AndroidAwgBiomeLayout
import com.tml.pockethoster.awg.AndroidAwgConfig
import com.tml.pockethoster.awg.AndroidAwgDifficulty
import com.tml.pockethoster.awg.AndroidAwgEquipment
import com.tml.pockethoster.awg.AndroidAwgEvil
import com.tml.pockethoster.awg.AndroidAwgModCatalogItem
import com.tml.pockethoster.awg.AndroidAwgModInjector
import com.tml.pockethoster.awg.AndroidAwgPreset
import com.tml.pockethoster.awg.AndroidAwgResult
import com.tml.pockethoster.awg.AndroidAwgRunner
import com.tml.pockethoster.awg.AndroidAwgSpawn
import com.tml.pockethoster.awg.AndroidAwgTrack
import com.tml.pockethoster.awg.AndroidAwgWorldMarker
import com.tml.pockethoster.awg.AndroidAwgWorldSize
import com.tml.pockethoster.awg.labelRes
import com.tml.pockethoster.domain.AwgHardmodeOres
import com.tml.pockethoster.domain.AwgHardmodePattern
import com.tml.pockethoster.domain.AwgHellShapingConfig
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import com.tml.pockethoster.ui.components.FitText
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AndroidAwgScreen(
    servers: List<ServerConfig>,
    activeRunningServerId: String?,
    onWorldImported: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val runner = remember(context) { AndroidAwgRunner(context) }
    val modInjector = remember(context, runner) { AndroidAwgModInjector(context, runner) }
    val scope = rememberCoroutineScope()

    var selectedServerId by remember(servers) { mutableStateOf(servers.firstOrNull()?.id) }
    LaunchedEffect(servers) {
        if (selectedServerId == null || servers.none { it.id == selectedServerId }) {
            selectedServerId = servers.firstOrNull()?.id
        }
    }
    val selectedServer = servers.firstOrNull { it.id == selectedServerId }
    val isTmlServer = selectedServer?.software == ServerSoftware.TMODLOADER
    val recommendedTrack = selectedServer?.let { AndroidAwgTrack.recommendedFor(it) } ?: AndroidAwgTrack.V1_6_1

    var selectedTrack by remember(selectedServerId) { mutableStateOf(recommendedTrack) }
    var config by remember(selectedServerId) {
        mutableStateOf(selectedServer?.let { AndroidAwgConfig.fromServer(it) } ?: AndroidAwgConfig())
    }
    var customWidthText by remember(selectedServerId) { mutableStateOf(config.customWidth.toString()) }
    var customHeightText by remember(selectedServerId) { mutableStateOf(config.customHeight.toString()) }
    var activePreset by remember(selectedServerId) { mutableStateOf<AndroidAwgPreset?>(AndroidAwgPreset.BALANCED) }
    var autoBackup by remember { mutableStateOf(true) }
    var showBiomeSizes by remember { mutableStateOf(false) }
    var showHellShaping by remember { mutableStateOf(false) }
    var showHardmodeGen by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showIniPreview by remember { mutableStateOf(false) }

    // Mod Picker + Hybrid WorldGen Injection state (mirrors DesktopAwgTab)
    var modCatalog by remember(selectedServerId) { mutableStateOf<List<AndroidAwgModCatalogItem>>(emptyList()) }
    var selectedModIds by remember(selectedServerId) { mutableStateOf<Set<String>>(emptySet()) }
    var modSearch by remember { mutableStateOf("") }
    var injectModWorldGen by remember(selectedServerId) { mutableStateOf(false) }
    var injectToggleCustomized by remember(selectedServerId) { mutableStateOf(false) }
    var skipPassesText by remember { mutableStateOf("") }
    var catalogRefreshTick by remember { mutableIntStateOf(0) }

    val bridgeBundled = remember(modInjector) { modInjector.isBridgeBundled() }
    var tmlReady by remember(selectedServerId) { mutableStateOf(false) }

    LaunchedEffect(selectedServerId, catalogRefreshTick) {
        val srv = selectedServer
        if (srv == null || srv.software != ServerSoftware.TMODLOADER) {
            modCatalog = emptyList()
            selectedModIds = emptySet()
            injectModWorldGen = false
            tmlReady = false
            return@LaunchedEffect
        }
        val (catalog, enabled, ready) = withContext(Dispatchers.IO) {
            Triple(
                modInjector.loadModCatalog(srv),
                modInjector.loadEnabledModIds(srv),
                modInjector.isTmlReady(srv),
            )
        }
        modCatalog = catalog
        selectedModIds = enabled
        tmlReady = ready
        if (!injectToggleCustomized) {
            val autoInject = bridgeBundled && ready && enabled.isNotEmpty()
            injectModWorldGen = autoInject
            if (autoInject) selectedTrack = AndroidAwgTrack.V1_6_1
        }
    }

    val depCheck = remember(selectedModIds, modCatalog) {
        AndroidAwgModInjector.checkModDependencies(selectedModIds, modCatalog)
    }

    val effectiveTrack = if (isTmlServer && (injectModWorldGen || config.needsBridgePass)) AndroidAwgTrack.V1_6_1 else selectedTrack
    val binaryReady = remember(effectiveTrack) { runner.isBinaryAvailable(effectiveTrack) }
    var isGenerating by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var progressFraction by remember { mutableStateOf<Float?>(null) }
    var progressStage by remember { mutableStateOf<String?>(null) }
    val logLines = remember { mutableStateListOf<String>() }
    val fullLogLines = remember { mutableListOf<String>() }

    val saveLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = synchronized(fullLogLines) { fullLogLines.joinToString("\n") }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                context.getString(if (saved) R.string.files_export_done else R.string.files_export_error),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    var previewFile by remember(selectedServerId) {
        mutableStateOf(selectedServerId?.let { runner.previewFileFor(it) })
    }
    var basePreviewFile by remember(selectedServerId) {
        mutableStateOf(selectedServerId?.let { runner.basePreviewFileFor(it) })
    }
    var showModdedPreview by remember(selectedServerId) { mutableStateOf(true) }
    var previewRevision by remember { mutableIntStateOf(0) }
    var selectedHasAwgWorld by remember(selectedServerId) { mutableStateOf(false) }
    LaunchedEffect(selectedServer, previewRevision) {
        val srv = selectedServer
        selectedHasAwgWorld = srv != null && withContext(Dispatchers.IO) { AndroidAwgWorldMarker.isAwgWorld(context, srv) }
    }
    var revealSpoilers by remember { mutableStateOf(false) }
    var showZoomMapDialog by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var basePreviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    val hasBaseComparison = basePreviewFile != null && basePreviewFile!!.isFile
    val activePreviewFile = if (!showModdedPreview && hasBaseComparison) basePreviewFile else previewFile
    val activePreviewBitmap = if (!showModdedPreview && hasBaseComparison) basePreviewBitmap else previewBitmap

    val saveMapLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val src = activePreviewFile
        if (uri == null || src == null || !src.isFile) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        src.inputStream().use { input -> input.copyTo(out) }
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                context.getString(if (saved) R.string.files_export_done else R.string.files_export_error),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun launchDownloadMapPng() {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safeWorld = config.worldName.ifBlank { selectedServer?.name ?: "world" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val tag = if (hasBaseComparison && !showModdedPreview) "base" else if (hasBaseComparison) "modded" else "awg"
        saveMapLauncher.launch("$safeWorld-$tag-map-$stamp.png")
    }

    LaunchedEffect(previewFile, basePreviewFile, previewRevision, revealSpoilers) {
        if (!revealSpoilers) {
            previewBitmap = null
            basePreviewBitmap = null
            return@LaunchedEffect
        }
        val mainFile = previewFile
        val baseFile = basePreviewFile
        val (mainBmp, baseBmp) = withContext(Dispatchers.IO) {
            val m = mainFile?.takeIf { it.isFile }?.let {
                runCatching { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }.getOrNull()
            }
            val b = baseFile?.takeIf { it.isFile }?.let {
                runCatching { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }.getOrNull()
            }
            m to b
        }
        previewBitmap = mainBmp
        basePreviewBitmap = baseBmp
    }

    // Step-by-step wizard (same pattern as Create Server): every choice stays in the state above,
    // so moving between steps never loses anything. tModLoader servers include the MODS step.
    val steps = remember(isTmlServer) {
        if (isTmlServer) {
            listOf(
                AwgWizardStep.TARGET,
                AwgWizardStep.PRESET,
                AwgWizardStep.WORLD,
                AwgWizardStep.VARIATIONS,
                AwgWizardStep.MODS,
                AwgWizardStep.REVIEW,
            )
        } else {
            listOf(
                AwgWizardStep.TARGET,
                AwgWizardStep.PRESET,
                AwgWizardStep.WORLD,
                AwgWizardStep.VARIATIONS,
                AwgWizardStep.REVIEW,
            )
        }
    }
    var currentStep by remember { mutableStateOf(AwgWizardStep.TARGET) }
    LaunchedEffect(steps) {
        if (currentStep !in steps) {
            currentStep = AwgWizardStep.TARGET
        }
    }
    val stepIndex = steps.indexOf(currentStep).coerceAtLeast(0)
    val customSizeValid = config.size != AndroidAwgWorldSize.CUSTOM || (
        customWidthText.toIntOrNull() in AndroidAwgWorldSize.MIN_CUSTOM_WIDTH..AndroidAwgWorldSize.MAX_CUSTOM_WIDTH &&
            customHeightText.toIntOrNull() in AndroidAwgWorldSize.MIN_CUSTOM_HEIGHT..AndroidAwgWorldSize.MAX_CUSTOM_HEIGHT
        )

    fun stepIsValid(step: AwgWizardStep): Boolean = when (step) {
        AwgWizardStep.TARGET -> selectedServer != null
        AwgWizardStep.WORLD -> config.worldName.isNotBlank() && customSizeValid
        else -> true
    }

    fun goToStep(index: Int) {
        currentStep = steps[index.coerceIn(0, steps.lastIndex)]
    }

    BackHandler(enabled = stepIndex > 0 && !isGenerating) { goToStep(stepIndex - 1) }

    fun triggerGenerate(overrideSeed: String? = null) {
        val srv = selectedServer ?: return
        if (isGenerating) return
        if (activeRunningServerId == srv.id) {
            errorText = context.getString(R.string.awg_stop_before_replacing, srv.name)
            return
        }
        val runCfg = if (overrideSeed != null) {
            config = config.copy(seed = overrideSeed)
            config
        } else {
            config
        }
        val wantModInjection = srv.software == ServerSoftware.TMODLOADER && injectModWorldGen && selectedModIds.isNotEmpty()
        val wantBridgeShaping = srv.software == ServerSoftware.TMODLOADER && bridgeBundled && tmlReady && runCfg.needsBridgePass
        val runInjection = wantModInjection || wantBridgeShaping
        isGenerating = true
        errorText = null
        progressFraction = null
        progressStage = null
        statusText = if (runInjection) {
            context.getString(R.string.awg_stage1_generating)
        } else {
            context.getString(R.string.aawg_running_track, effectiveTrack.tag)
        }
        logLines.clear()
        synchronized(fullLogLines) { fullLogLines.clear() }

        fun appendAwgLog(line: String) {
            synchronized(fullLogLines) {
                if (fullLogLines.size >= 5_000) fullLogLines.removeAt(0)
                fullLogLines.add(line)
            }
            scope.launch {
                logLines.add(line)
                if (logLines.size > 250) logLines.removeAt(0)
            }
        }

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                if (runInjection) {
                    modInjector.generateAndInjectModWorld(
                        server = srv,
                        config = runCfg,
                        selectedModIds = if (wantModInjection) selectedModIds else emptySet(),
                        catalog = modCatalog,
                        skipPassesCsv = skipPassesText,
                        autoBackupExisting = autoBackup,
                        onStatus = { msg -> scope.launch { statusText = msg } },
                        onProgress = { frac, stage ->
                            scope.launch {
                                progressFraction = frac
                                progressStage = stage
                            }
                        },
                        onLogLine = ::appendAwgLog,
                    )
                } else {
                    if (srv.software == ServerSoftware.TMODLOADER) {
                        if (modCatalog.isNotEmpty()) {
                            modInjector.applySelectedModsToServer(srv, selectedModIds, modCatalog)
                        }
                        modInjector.syncHardmodeCompanion(srv, selectedModIds, runCfg)
                    }
                    runner.generateAndImport(
                        server = srv,
                        track = effectiveTrack,
                        config = runCfg,
                        autoBackupExisting = autoBackup,
                        onStatus = { msg -> scope.launch { statusText = msg } },
                        onLogLine = ::appendAwgLog,
                    )
                }
            }
            isGenerating = false
            progressFraction = null
            progressStage = null
            when (result) {
                is AndroidAwgResult.Success -> {
                    val backupNote = if (result.backupCreated) " " + context.getString(R.string.awg_note_old_world_backed_up) else ""
                    val modNote = if (result.injectedModCount > 0) " " + context.getString(R.string.awg_note_mods_injected, result.injectedModCount) else ""
                    statusText = context.getString(
                        R.string.awg_ready,
                        result.worldFile.name,
                        AndroidAwgRunner.formatMb(result.worldSizeBytes),
                        String.format(Locale.US, "%.1f", result.elapsedMs / 1000.0),
                        modNote,
                        backupNote,
                    )
                    previewFile = result.previewPngFile
                    basePreviewFile = runner.basePreviewFileFor(srv.id)
                    showModdedPreview = true
                    previewRevision++
                    onWorldImported()
                }
                is AndroidAwgResult.Failed -> {
                    errorText = result.reason
                    statusText = null
                }
            }
        }
    }

    val stepTitle = when (currentStep) {
        AwgWizardStep.TARGET -> stringResource(R.string.aawg_card_target_title)
        AwgWizardStep.PRESET -> stringResource(R.string.aawg_card_presets_title)
        AwgWizardStep.WORLD -> stringResource(R.string.aawg_card_world_title)
        AwgWizardStep.VARIATIONS -> stringResource(R.string.aawg_card_variations_title)
        AwgWizardStep.MODS -> stringResource(R.string.awg_card_mods_title, selectedModIds.size)
        AwgWizardStep.REVIEW -> stringResource(R.string.awg_step_review_title)
    }
    val stepSubtitle = when (currentStep) {
        AwgWizardStep.TARGET -> stringResource(R.string.aawg_card_target_subtitle)
        AwgWizardStep.PRESET -> stringResource(R.string.aawg_card_presets_subtitle)
        AwgWizardStep.WORLD -> stringResource(R.string.aawg_card_world_subtitle)
        AwgWizardStep.VARIATIONS -> stringResource(R.string.aawg_card_variations_subtitle)
        AwgWizardStep.MODS -> stringResource(R.string.awg_card_mods_subtitle)
        AwgWizardStep.REVIEW -> stringResource(R.string.awg_step_review_subtitle)
    }

    val activeZoomBmp = activePreviewBitmap
    if (showZoomMapDialog && activeZoomBmp != null) {
        ZoomableMapPreviewDialog(
            bitmap = activeZoomBmp,
            hasComparison = hasBaseComparison && basePreviewBitmap != null,
            showingModded = showModdedPreview,
            onToggleModded = { showModdedPreview = it },
            onDownloadPng = ::launchDownloadMapPng,
            onDismiss = { showZoomMapDialog = false },
        )
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        FitText(stringResource(R.string.aawg_title), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.aawg_subtitle), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (stepIndex > 0 && !isGenerating) {
                            goToStep(stepIndex - 1)
                        } else {
                            if (isGenerating) {
                                modInjector.cancelActiveInjection()
                                runner.cancelActive()
                            }
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (stepIndex > 0) {
                        OutlinedButton(
                            onClick = { goToStep(stepIndex - 1) },
                            enabled = !isGenerating,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.back))
                        }
                    }
                    if (stepIndex < steps.lastIndex) {
                        Button(
                            onClick = { if (stepIsValid(currentStep)) goToStep(stepIndex + 1) },
                            enabled = stepIsValid(currentStep) && !isGenerating,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.continue_label))
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            MobileAwgStepIndicator(
                stepIndex = stepIndex,
                stepCount = steps.size,
                title = stepTitle,
                subtitle = stepSubtitle,
            )
            val listState = key(currentStep) { rememberLazyListState() }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (currentStep) {
                    AwgWizardStep.TARGET -> {
                        item {
                            MobileAwgCard(null, null) {
                                if (servers.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.aawg_no_servers),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        servers.forEach { srv ->
                                            val hasWld = remember(srv.id, previewRevision) {
                                                val base = TerrariaServerConfigGenerator.worldFileName(srv)
                                                File(ServerRuntimePaths.worldsDir(context.filesDir, srv.id), "$base.wld").isFile
                                            }
                                            val hasWldSuffix = if (hasWld) " " + stringResource(R.string.awg_has_wld_suffix) else ""
                                            val label = "${srv.name} · ${if (srv.software == ServerSoftware.TMODLOADER) "tML" else (srv.version ?: "Terraria")}$hasWldSuffix"
                                            FilterChip(
                                                selected = srv.id == selectedServerId,
                                                onClick = { selectedServerId = srv.id },
                                                enabled = !isGenerating,
                                                label = { FitText(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            )
                                        }
                                    }
                                    if (selectedServer != null) {
                                        if (effectiveTrack != recommendedTrack) {
                                            MobileAwgNotice(
                                                isWarning = true,
                                                text = stringResource(R.string.aawg_version_mismatch, selectedServer.name, recommendedTrack.shortLabel),
                                            )
                                        }
                                        if (selectedServer.software == ServerSoftware.TMODLOADER && !(injectModWorldGen && selectedModIds.isNotEmpty())) {
                                            MobileAwgNotice(
                                                isWarning = true,
                                                text = stringResource(
                                                    if (selectedHasAwgWorld) R.string.awg_tml_vanilla_world_notice
                                                    else R.string.awg_tml_vanilla_world_notice_upcoming,
                                                ),
                                            )
                                        }
                                        if (activeRunningServerId == selectedServer.id) {
                                            MobileAwgNotice(
                                                isWarning = true,
                                                text = stringResource(R.string.aawg_server_running, selectedServer.name),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (!stepIsValid(AwgWizardStep.TARGET) && servers.isNotEmpty()) {
                            item { MobileAwgNotice(isWarning = true, text = stringResource(R.string.awg_step_hint_server)) }
                        }
                        item {
                            MobileAwgCard(stringResource(R.string.aawg_card_engine_title), stringResource(R.string.aawg_card_engine_subtitle)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AndroidAwgTrack.entries.forEach { track ->
                                        val lockedOut = isTmlServer && injectModWorldGen && track != AndroidAwgTrack.V1_6_1
                                        FilterChip(
                                            selected = effectiveTrack == track,
                                            onClick = { selectedTrack = track },
                                            enabled = !isGenerating && !lockedOut,
                                            label = { FitText(track.shortLabel) },
                                        )
                                    }
                                }
                                if (binaryReady) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(stringResource(R.string.aawg_binary_bundled, effectiveTrack.libName), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                } else {
                                    MobileAwgNotice(
                                        isWarning = true,
                                        text = stringResource(R.string.aawg_binary_missing, effectiveTrack.libName),
                                    )
                                }
                            }
                        }
                    }

                    AwgWizardStep.PRESET -> {
                        item {
                            MobileAwgCard(null, null) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AndroidAwgPreset.entries.forEach { preset ->
                                        FilterChip(
                                            selected = activePreset == preset,
                                            onClick = {
                                                activePreset = preset
                                                val next = config.withPreset(preset, effectiveTrack)
                                                config = next
                                                customWidthText = next.customWidth.toString()
                                                customHeightText = next.customHeight.toString()
                                            },
                                            enabled = !isGenerating,
                                            leadingIcon = if (preset.v2Highlight) {
                                                { Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(14.dp)) }
                                            } else null,
                                            label = { FitText(stringResource(preset.label)) },
                                        )
                                    }
                                }
                                activePreset?.let {
                                    Text(stringResource(it.summary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    AwgWizardStep.WORLD -> {
                        item {
                            MobileAwgCard(null, null) {
                                OutlinedTextField(
                                    value = config.worldName,
                                    onValueChange = { config = config.copy(worldName = it) },
                                    label = { FitText(stringResource(R.string.aawg_world_name)) },
                                    singleLine = true,
                                    enabled = !isGenerating,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = config.seed,
                                    onValueChange = { config = config.copy(seed = it) },
                                    label = { FitText(stringResource(R.string.awg_seed_label)) },
                                    singleLine = true,
                                    enabled = !isGenerating,
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { config = config.copy(seed = Random.nextInt(100_000, 999_999_999).toString()) },
                                            enabled = !isGenerating,
                                        ) {
                                            Icon(Icons.Outlined.Casino, contentDescription = stringResource(R.string.awg_random_seed))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                Text(stringResource(R.string.aawg_world_size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AndroidAwgWorldSize.entries.forEach { sz ->
                                        FilterChip(
                                            selected = config.size == sz,
                                            onClick = { activePreset = null; config = config.copy(size = sz) },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(sz.label)) },
                                        )
                                    }
                                }
                                if (config.size == AndroidAwgWorldSize.CUSTOM) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = customWidthText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(5)
                                                customWidthText = digits
                                                digits.toIntOrNull()?.let { config = config.copy(customWidth = it) }
                                            },
                                            label = { FitText(stringResource(R.string.aawg_width)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedTextField(
                                            value = customHeightText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(4)
                                                customHeightText = digits
                                                digits.toIntOrNull()?.let { config = config.copy(customHeight = it) }
                                            },
                                            label = { FitText(stringResource(R.string.aawg_height)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }

                                Text(stringResource(R.string.difficulty_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AndroidAwgDifficulty.entries.forEach { d ->
                                        FilterChip(selected = config.difficulty == d, onClick = { config = config.copy(difficulty = d) }, enabled = !isGenerating, label = { FitText(stringResource(d.label)) })
                                    }
                                }

                                Text(stringResource(R.string.awg_world_evil), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AndroidAwgEvil.entries.forEach { ev ->
                                        FilterChip(selected = config.evil == ev, onClick = { config = config.copy(evil = ev) }, enabled = !isGenerating, label = { FitText(stringResource(ev.label)) })
                                    }
                                }

                                MobileAwgToggle(stringResource(R.string.awg_starter_home), stringResource(R.string.aawg_starter_home_subtitle), config.home, !isGenerating) {
                                    config = config.copy(home = it)
                                }
                            }
                        }
                        if (!stepIsValid(AwgWizardStep.WORLD)) {
                            item {
                                MobileAwgNotice(
                                    isWarning = true,
                                    text = if (config.worldName.isBlank()) {
                                        stringResource(R.string.awg_step_hint_name)
                                    } else {
                                        stringResource(
                                            R.string.awg_step_hint_size,
                                            AndroidAwgWorldSize.MIN_CUSTOM_WIDTH,
                                            AndroidAwgWorldSize.MAX_CUSTOM_WIDTH,
                                            AndroidAwgWorldSize.MIN_CUSTOM_HEIGHT,
                                            AndroidAwgWorldSize.MAX_CUSTOM_HEIGHT,
                                        )
                                    },
                                )
                            }
                        }
                    }

                    AwgWizardStep.VARIATIONS -> {
                        item {
                            MobileAwgCard(null, null) {
                                Text(stringResource(R.string.awg_biome_layout), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AndroidAwgBiomeLayout.entries.forEach { b ->
                                        FilterChip(selected = config.biomes == b, onClick = { activePreset = null; config = config.copy(biomes = b) }, enabled = !isGenerating, label = { FitText(stringResource(b.label)) })
                                    }
                                }
                                Text(stringResource(R.string.awg_spawn_location), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AndroidAwgSpawn.entries.forEach { sp ->
                                        FilterChip(selected = config.spawn == sp, onClick = { activePreset = null; config = config.copy(spawn = sp) }, enabled = !isGenerating, label = { FitText(stringResource(sp.label)) })
                                    }
                                }
                                Text(stringResource(R.string.aawg_starter_equipment), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AndroidAwgEquipment.entries.forEach { eq ->
                                        FilterChip(selected = config.equipment == eq, onClick = { activePreset = null; config = config.copy(equipment = eq) }, enabled = !isGenerating, label = { FitText(stringResource(eq.label)) })
                                    }
                                }
                                Text(stringResource(R.string.aawg_modifiers), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    MobileAwgChip(stringResource(R.string.aawg_chip_shattered), config.shattered, !isGenerating) { activePreset = null; config = config.copy(shattered = it) }
                                    MobileAwgChip(stringResource(R.string.aawg_chip_sunken), config.sunken, !isGenerating) { activePreset = null; config = config.copy(sunken = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_purity), config.purity, !isGenerating) { activePreset = null; config = config.copy(purity = it) }
                                    MobileAwgChip(stringResource(R.string.aawg_chip_hardmode), config.hardmode, !isGenerating) { activePreset = null; config = config.copy(hardmode = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_hardmode_loot), config.hardmodeLoot, !isGenerating) { activePreset = null; config = config.copy(hardmodeLoot = it) }
                                    MobileAwgChip(stringResource(R.string.awg_preset_double_trouble), config.doubleTrouble, !isGenerating) { activePreset = null; config = config.copy(doubleTrouble = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_avoidant_evil), config.avoidantEvil, !isGenerating) { activePreset = null; config = config.copy(avoidantEvil = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_trim_evil_tendrils), config.trimEvilTendrils, !isGenerating) { activePreset = null; config = config.copy(trimEvilTendrils = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_celebration), config.celebration, !isGenerating) { activePreset = null; config = config.copy(celebration = it) }
                                    MobileAwgChip(stringResource(R.string.aawg_chip_hive_queen), config.hiveQueen, !isGenerating) { activePreset = null; config = config.copy(hiveQueen = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_for_the_worthy), config.forTheWorthy, !isGenerating) { activePreset = null; config = config.copy(forTheWorthy = it) }
                                    MobileAwgChip(stringResource(R.string.awg_preset_ascent_underworld), config.ascent, !isGenerating) { activePreset = null; config = config.copy(ascent = it) }
                                    MobileAwgChip(stringResource(R.string.awg_chip_dont_dig_up), config.dontDigUp, !isGenerating) { activePreset = null; config = config.copy(dontDigUp = it) }
                                }
                                if (effectiveTrack.supports145Options) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                    Text(stringResource(R.string.awg_145_options), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MobileAwgChip(stringResource(R.string.awg_chip_both_evils), config.bothEvils, !isGenerating) { activePreset = null; config = config.copy(bothEvils = it) }
                                        MobileAwgChip(stringResource(R.string.awg_chip_all_ores), config.allOres, !isGenerating) { activePreset = null; config = config.copy(allOres = it) }
                                        MobileAwgChip(stringResource(R.string.awg_chip_jagged_rocks), config.jaggedRocks, !isGenerating) { activePreset = null; config = config.copy(jaggedRocks = it) }
                                        MobileAwgChip(stringResource(R.string.awg_preset_frozen_tundra), config.tundra, !isGenerating) { activePreset = null; config = config.copy(tundra = it) }
                                        MobileAwgChip(stringResource(R.string.aawg_chip_glitched), config.glitched, !isGenerating) { activePreset = null; config = config.copy(glitched = it) }
                                        MobileAwgChip(stringResource(R.string.awg_chip_sonar), config.sonar, !isGenerating) { activePreset = null; config = config.copy(sonar = it) }
                                        MobileAwgChip(stringResource(R.string.awg_chip_the_constant), config.theConstant, !isGenerating) { activePreset = null; config = config.copy(theConstant = it) }
                                        MobileAwgChip(stringResource(R.string.aawg_chip_skyblock), config.skyblock, !isGenerating) { activePreset = null; config = config.copy(skyblock = it) }
                                        MobileAwgChip(stringResource(R.string.awg_chip_vampirism), config.vampirism, !isGenerating) { activePreset = null; config = config.copy(vampirism = it) }
                                    }
                                    Text(stringResource(R.string.awg_aether_layout), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AndroidAwgAetherStyle.entries.forEach { ae ->
                                            FilterChip(selected = config.aether == ae, onClick = { config = config.copy(aether = ae) }, enabled = !isGenerating, label = { FitText(stringResource(ae.label)) })
                                        }
                                    }
                                    MobileAwgSlider(stringResource(R.string.awg_loot_randomizer), config.lootRandomizer, 0f..4f, String.format(Locale.US, "%.1f", config.lootRandomizer), !isGenerating) {
                                        config = config.copy(lootRandomizer = (it * 2f).toInt() / 2f)
                                    }
                                    MobileAwgSlider(stringResource(R.string.aawg_teleporters), config.teleporters.toFloat(), 0f..40f, "${config.teleporters}", !isGenerating) {
                                        config = config.copy(teleporters = it.toInt())
                                    }
                                }
                            }
                        }

                        // Collapsible Biome & Structure Sizes card
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showBiomeSizes = !showBiomeSizes },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.awg_biome_sizes_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(R.string.awg_biome_sizes_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showBiomeSizes) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showBiomeSizes) {
                                        MobileAwgSlider(stringResource(R.string.awg_size_snow), config.snowSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.snowSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(snowSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_desert), config.desertSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.desertSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(desertSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_jungle), config.jungleSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.jungleSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(jungleSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_evil), config.evilSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.evilSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(evilSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_ocean), config.oceanSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.oceanSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(oceanSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_ocean_caves), config.oceanCaveSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.oceanCaveSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(oceanCaveSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_dungeon), config.dungeonSize, 0.4f..2.5f, "${String.format(Locale.US, "%.2f", config.dungeonSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(dungeonSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_temple), config.templeSize, 0.4f..2.5f, "${String.format(Locale.US, "%.2f", config.templeSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(templeSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_aether), config.aetherSize, 0.4f..2.5f, "${String.format(Locale.US, "%.2f", config.aetherSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(aetherSize = (it * 20f).toInt() / 20f)
                                        }
                                        if (config.biomes == AndroidAwgBiomeLayout.PATCHES) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                            MobileAwgSlider(stringResource(R.string.awg_size_patches), config.patchesSize, 0.3f..3.0f, "${String.format(Locale.US, "%.2f", config.patchesSize)}x", !isGenerating) {
                                                activePreset = null; config = config.copy(patchesSize = (it * 10f).toInt() / 10f)
                                            }
                                            MobileAwgSlider(stringResource(R.string.awg_patches_humidity), config.patchesHumidity, -0.6f..0.6f, String.format(Locale.US, "%+.2f", config.patchesHumidity), !isGenerating) {
                                                activePreset = null; config = config.copy(patchesHumidity = (it * 20f).toInt() / 20f)
                                            }
                                            MobileAwgSlider(stringResource(R.string.awg_patches_temp), config.patchesTemperature, -0.6f..0.6f, String.format(Locale.US, "%+.2f", config.patchesTemperature), !isGenerating) {
                                                activePreset = null; config = config.copy(patchesTemperature = (it * 20f).toInt() / 20f)
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        Text(stringResource(R.string.awg_mini_biomes_header), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        MobileAwgSlider(stringResource(R.string.awg_size_marble), config.marbleSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.marbleSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(marbleSize = (it * 20f).toInt() / 20f, marbleFreq = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_granite), config.graniteSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.graniteSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(graniteSize = (it * 20f).toInt() / 20f, graniteFreq = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_mushroom), config.glowingMushroomSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.glowingMushroomSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(glowingMushroomSize = (it * 20f).toInt() / 20f, glowingMushroomFreq = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_hives), config.hiveSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.hiveSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(hiveSize = (it * 20f).toInt() / 20f, hiveFreq = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_spiders), config.spiderNestSize, 0.3f..3.0f, "${String.format(Locale.US, "%.2f", config.spiderNestSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(spiderNestSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_size_moss), config.glowingMossSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.glowingMossSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(glowingMossSize = (it * 20f).toInt() / 20f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_living_trees), config.livingTrees, 0f..3.0f, "${String.format(Locale.US, "%.2f", config.livingTrees)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(livingTrees = (it * 10f).toInt() / 10f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_gems), config.gems, 0.25f..3.0f, "${String.format(Locale.US, "%.2f", config.gems)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(gems = (it * 4f).toInt() / 4f)
                                        }
                                    }
                                }
                            }
                        }

                        // Collapsible Underworld / Hell Shaping card
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    1.dp,
                                    if (config.hell.isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showHellShaping = !showHellShaping },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.awg_hell_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(R.string.awg_hell_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showHellShaping) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showHellShaping) {
                                        if (!isTmlServer) {
                                            MobileAwgNotice(isWarning = false, text = stringResource(R.string.awg_hell_tml_only_note))
                                        }
                                        val startY = config.hell.effectiveStartY(config.effectiveHeight)
                                        MobileAwgSlider(
                                            label = stringResource(R.string.awg_hell_height),
                                            value = config.hell.height.toFloat(),
                                            range = AwgHellShapingConfig.MIN_HEIGHT.toFloat()..AwgHellShapingConfig.MAX_HEIGHT.toFloat(),
                                            display = stringResource(R.string.awg_hell_height_value, config.hell.height, startY),
                                            enabled = !isGenerating && isTmlServer,
                                        ) {
                                            activePreset = null
                                            val snapped = ((it / 10f).toInt() * 10).coerceIn(AwgHellShapingConfig.MIN_HEIGHT, AwgHellShapingConfig.MAX_HEIGHT)
                                            config = config.copy(hell = config.hell.copy(height = snapped))
                                        }
                                        val lavaDisplay = if (config.hell.lavaLevel <= 0.04f) {
                                            stringResource(R.string.awg_hell_lava_dry)
                                        } else {
                                            "${String.format(Locale.US, "%.2f", config.hell.lavaLevel)}x"
                                        }
                                        MobileAwgSlider(
                                            label = stringResource(R.string.awg_hell_lava),
                                            value = config.hell.lavaLevel,
                                            range = 0f..1.5f,
                                            display = lavaDisplay,
                                            enabled = !isGenerating && isTmlServer,
                                        ) {
                                            activePreset = null
                                            config = config.copy(hell = config.hell.copy(lavaLevel = (it * 20f).toInt() / 20f))
                                        }
                                        MobileAwgToggle(
                                            title = stringResource(R.string.awg_hell_bridge),
                                            subtitle = stringResource(R.string.awg_hell_bridge_sub),
                                            checked = config.hell.hellbridge,
                                            enabled = !isGenerating && isTmlServer,
                                        ) {
                                            activePreset = null
                                            config = config.copy(hell = config.hell.copy(hellbridge = it))
                                        }
                                        if (config.hell.height != AwgHellShapingConfig.VANILLA_HEIGHT) {
                                            MobileAwgNotice(
                                                isWarning = false,
                                                text = stringResource(
                                                    R.string.awg_hell_vanilla_zone_note,
                                                    startY,
                                                    (config.effectiveHeight - AwgHellShapingConfig.VANILLA_HEIGHT).coerceAtLeast(100),
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Collapsible Hardmode Biome Generation card
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    1.dp,
                                    if (config.hardmodeConfig.isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showHardmodeGen = !showHardmodeGen },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.awg_hardmode_gen_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(R.string.awg_hardmode_gen_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showHardmodeGen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showHardmodeGen) {
                                        if (!isTmlServer) {
                                            MobileAwgNotice(isWarning = false, text = stringResource(R.string.awg_hell_tml_only_note))
                                        }
                                        val hm = config.hardmodeConfig
                                        Text(stringResource(R.string.awg_hm_pattern_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            AwgHardmodePattern.entries.forEach { pat ->
                                                FilterChip(
                                                    selected = hm.pattern == pat,
                                                    onClick = { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(pattern = pat)) },
                                                    enabled = !isGenerating && isTmlServer,
                                                    label = { FitText(stringResource(pat.labelRes())) },
                                                )
                                            }
                                        }
                                        if (hm.pattern != AwgHardmodePattern.DISABLED) {
                                            MobileAwgSlider(
                                                label = stringResource(R.string.awg_hm_width),
                                                value = hm.widthScale,
                                                range = 0.3f..2.0f,
                                                display = "${String.format(Locale.US, "%.2f", hm.widthScale)}x",
                                                enabled = !isGenerating && isTmlServer,
                                            ) {
                                                activePreset = null
                                                config = config.copy(hardmodeConfig = hm.copy(widthScale = (it * 20f).toInt() / 20f))
                                            }
                                            Text(stringResource(R.string.awg_hm_protections_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                MobileAwgChip(stringResource(R.string.awg_hm_protect_spawn), hm.protectSpawn, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectSpawn = it)) }
                                                MobileAwgChip(stringResource(R.string.awg_hm_protect_jungle), hm.protectJungle, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectJungle = it)) }
                                                MobileAwgChip(stringResource(R.string.awg_hm_protect_snow), hm.protectSnow, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectSnow = it)) }
                                                MobileAwgChip(stringResource(R.string.awg_hm_protect_desert), hm.protectDesert, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectDesert = it)) }
                                                MobileAwgChip(stringResource(R.string.awg_hm_protect_dungeon), hm.protectDungeonTemple, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectDungeonTemple = it)) }
                                                MobileAwgChip(stringResource(R.string.awg_hm_protect_modded), hm.protectModded, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectModded = it)) }
                                            }
                                        }
                                        Text(stringResource(R.string.awg_hm_ores_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            AwgHardmodeOres.entries.forEach { oreMode ->
                                                FilterChip(
                                                    selected = hm.ores == oreMode,
                                                    onClick = { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(ores = oreMode)) },
                                                    enabled = !isGenerating && isTmlServer,
                                                    label = { FitText(stringResource(oreMode.labelRes())) },
                                                )
                                            }
                                        }
                                        MobileAwgNotice(isWarning = false, text = stringResource(R.string.awg_hm_server_only_note))
                                    }
                                }
                            }
                        }
                    }

                    AwgWizardStep.MODS -> {
                        val srv = selectedServer
                        if (srv != null && isTmlServer) {
                            item {
                                MobileAwgCard(
                                    title = null,
                                    subtitle = null,
                                    highlightBorder = injectModWorldGen && selectedModIds.isNotEmpty(),
                                ) {
                                    MobileAwgToggle(
                                        title = stringResource(R.string.awg_inject_title),
                                        subtitle = stringResource(R.string.awg_inject_subtitle),
                                        checked = injectModWorldGen,
                                        enabled = !isGenerating && bridgeBundled && tmlReady,
                                    ) { enabled ->
                                        injectToggleCustomized = true
                                        injectModWorldGen = enabled
                                        if (enabled) selectedTrack = AndroidAwgTrack.V1_6_1
                                    }

                                    if (!bridgeBundled) {
                                        MobileAwgNotice(
                                            isWarning = true,
                                            text = stringResource(R.string.awg_bridge_not_bundled_local),
                                        )
                                    } else if (!tmlReady) {
                                        MobileAwgNotice(
                                            isWarning = true,
                                            text = stringResource(R.string.awg_install_tml_for_injection),
                                        )
                                    }

                                    if (injectModWorldGen && (config.size == AndroidAwgWorldSize.CUSTOM || config.shattered || config.biomes == AndroidAwgBiomeLayout.PATCHES)) {
                                        MobileAwgNotice(
                                            isWarning = true,
                                            text = stringResource(R.string.awg_compat_tip),
                                        )
                                    }

                                    if (injectModWorldGen) {
                                        OutlinedTextField(
                                            value = skipPassesText,
                                            onValueChange = { skipPassesText = it },
                                            label = { FitText(stringResource(R.string.awg_skip_passes_label)) },
                                            placeholder = { FitText(stringResource(R.string.awg_skip_passes_placeholder)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }

                                    if (depCheck.hasIssues) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color(0xFFEAB308).copy(alpha = 0.12f),
                                            border = BorderStroke(1.dp, Color(0xFFEAB308).copy(alpha = 0.4f)),
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (depCheck.missingInstalled.isNotEmpty()) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Text(
                                                            text = stringResource(R.string.awg_missing_deps_local, depCheck.missingInstalled.joinToString(", ")),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        OutlinedButton(
                                                            onClick = { selectedModIds = selectedModIds + depCheck.missingInstalled },
                                                            enabled = !isGenerating,
                                                            shape = RoundedCornerShape(10.dp),
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        ) {
                                                            Text(stringResource(R.string.awg_enable_all), style = MaterialTheme.typography.labelSmall)
                                                        }
                                                    }
                                                }
                                                if (depCheck.missingUnavailable.isNotEmpty()) {
                                                    Text(
                                                        text = stringResource(R.string.awg_missing_deps_unavailable, depCheck.missingUnavailable.joinToString(", ")),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedTextField(
                                            value = modSearch,
                                            onValueChange = { modSearch = it },
                                            label = { FitText(stringResource(R.string.awg_filter_mods)) },
                                            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedButton(
                                            onClick = { catalogRefreshTick++ },
                                            enabled = !isGenerating,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                                        ) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.ios_refresh), modifier = Modifier.size(18.dp))
                                        }
                                    }

                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    selectedModIds = withContext(Dispatchers.IO) { modInjector.loadEnabledModIds(srv) }
                                                }
                                            },
                                            enabled = !isGenerating,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) { Text(stringResource(R.string.awg_server_current_mods), style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { selectedModIds = modCatalog.map { it.modName }.toSet() },
                                            enabled = !isGenerating && modCatalog.isNotEmpty(),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) { Text(stringResource(R.string.awg_select_all_count, modCatalog.size), style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { selectedModIds = emptySet() },
                                            enabled = !isGenerating && selectedModIds.isNotEmpty(),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) { Text(stringResource(R.string.console_clear), style = MaterialTheme.typography.labelSmall) }
                                    }

                                    if (modCatalog.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.awg_no_tmod_files),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        val query = modSearch.trim().lowercase(Locale.ROOT)
                                        val filtered = if (query.isEmpty()) modCatalog else modCatalog.filter {
                                            query in it.displayName.lowercase(Locale.ROOT) || query in it.modName.lowercase(Locale.ROOT)
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 280.dp)
                                                    .verticalScroll(rememberScrollState())
                                                    .padding(vertical = 2.dp),
                                            ) {
                                                filtered.forEachIndexed { idx, item ->
                                                    val isChecked = selectedModIds.any { it.equals(item.modName, ignoreCase = true) }
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable(enabled = !isGenerating) {
                                                                selectedModIds = if (isChecked) {
                                                                    selectedModIds.filterNot { it.equals(item.modName, ignoreCase = true) }.toSet()
                                                                } else {
                                                                    selectedModIds + item.modName
                                                                }
                                                            }
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Checkbox(
                                                            checked = isChecked,
                                                            enabled = !isGenerating,
                                                            onCheckedChange = { checked ->
                                                                selectedModIds = if (checked) {
                                                                    selectedModIds + item.modName
                                                                } else {
                                                                    selectedModIds.filterNot { it.equals(item.modName, ignoreCase = true) }.toSet()
                                                                }
                                                            },
                                                        )
                                                        Icon(
                                                            Icons.Outlined.Extension,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(16.dp),
                                                            tint = if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                        Spacer(Modifier.width(8.dp))
                                                        Column(Modifier.weight(1f)) {
                                                            FitText(
                                                                text = item.displayName,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            val metaLine = buildList {
                                                                add(item.modName)
                                                                if (item.version.isNotBlank()) add("v${item.version}")
                                                                add(if (item.inServerDir) stringResource(R.string.awg_mod_source_server) else stringResource(R.string.awg_mod_source_library))
                                                            }.joinToString(" · ")
                                                            FitText(
                                                                text = metaLine,
                                                                fontSize = 10.sp,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                    if (idx < filtered.lastIndex) {
                                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AwgWizardStep.REVIEW -> {
                        item {
                            val modifierLabels = listOfNotNull(
                                stringResource(R.string.aawg_chip_shattered).takeIf { config.shattered },
                                stringResource(R.string.aawg_chip_sunken).takeIf { config.sunken },
                                stringResource(R.string.awg_chip_purity).takeIf { config.purity },
                                stringResource(R.string.aawg_chip_hardmode).takeIf { config.hardmode },
                                stringResource(R.string.awg_chip_hardmode_loot).takeIf { config.hardmodeLoot },
                                stringResource(R.string.awg_preset_double_trouble).takeIf { config.doubleTrouble },
                                stringResource(R.string.awg_chip_avoidant_evil).takeIf { config.avoidantEvil },
                                stringResource(R.string.awg_chip_trim_evil_tendrils).takeIf { config.trimEvilTendrils },
                                stringResource(R.string.awg_chip_celebration).takeIf { config.celebration },
                                stringResource(R.string.aawg_chip_hive_queen).takeIf { config.hiveQueen },
                                stringResource(R.string.awg_chip_for_the_worthy).takeIf { config.forTheWorthy },
                                stringResource(R.string.awg_preset_ascent_underworld).takeIf { config.ascent },
                                stringResource(R.string.awg_chip_dont_dig_up).takeIf { config.dontDigUp },
                            ) + if (effectiveTrack.supports145Options) {
                                listOfNotNull(
                                    stringResource(R.string.awg_chip_both_evils).takeIf { config.bothEvils },
                                    stringResource(R.string.awg_chip_all_ores).takeIf { config.allOres },
                                    stringResource(R.string.awg_chip_jagged_rocks).takeIf { config.jaggedRocks },
                                    stringResource(R.string.awg_preset_frozen_tundra).takeIf { config.tundra },
                                    stringResource(R.string.aawg_chip_glitched).takeIf { config.glitched },
                                    stringResource(R.string.awg_chip_sonar).takeIf { config.sonar },
                                    stringResource(R.string.awg_chip_the_constant).takeIf { config.theConstant },
                                    stringResource(R.string.aawg_chip_skyblock).takeIf { config.skyblock },
                                    stringResource(R.string.awg_chip_vampirism).takeIf { config.vampirism },
                                )
                            } else {
                                emptyList()
                            }
                            val yes = stringResource(R.string.awg_review_yes)
                            val no = stringResource(R.string.awg_review_no)
                            MobileAwgCard(stringResource(R.string.awg_review_summary_title), stringResource(R.string.awg_step_review_subtitle)) {
                                MobileAwgReviewSection(stringResource(R.string.aawg_card_target_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.TARGET }) {
                                    MobileAwgReviewRow(stringResource(R.string.awg_review_server), selectedServer?.name ?: stringResource(R.string.awg_review_none))
                                    MobileAwgReviewRow(stringResource(R.string.awg_review_engine), effectiveTrack.shortLabel)
                                }
                                MobileAwgReviewSection(stringResource(R.string.aawg_card_presets_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.PRESET }) {
                                    MobileAwgReviewRow(stringResource(R.string.awg_review_preset), activePreset?.let { stringResource(it.label) } ?: stringResource(R.string.awg_review_preset_custom))
                                }
                                MobileAwgReviewSection(stringResource(R.string.aawg_card_world_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.WORLD }) {
                                    MobileAwgReviewRow(stringResource(R.string.aawg_world_name), config.worldName)
                                    MobileAwgReviewRow(stringResource(R.string.awg_seed_label), config.seed.ifBlank { stringResource(R.string.awg_review_seed_random) })
                                    MobileAwgReviewRow(
                                        stringResource(R.string.aawg_world_size),
                                        if (config.size == AndroidAwgWorldSize.CUSTOM) stringResource(R.string.awg_size_custom_dims, config.effectiveWidth, config.effectiveHeight) else stringResource(config.size.label),
                                    )
                                    MobileAwgReviewRow(stringResource(R.string.difficulty_label), stringResource(config.difficulty.label))
                                    MobileAwgReviewRow(stringResource(R.string.awg_world_evil), stringResource(config.evil.label))
                                    MobileAwgReviewRow(stringResource(R.string.awg_starter_home), if (config.home) yes else no)
                                }
                                MobileAwgReviewSection(stringResource(R.string.aawg_card_variations_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.VARIATIONS }) {
                                    MobileAwgReviewRow(stringResource(R.string.awg_biome_layout), stringResource(config.biomes.label))
                                    MobileAwgReviewRow(stringResource(R.string.awg_spawn_location), stringResource(config.spawn.label))
                                    MobileAwgReviewRow(stringResource(R.string.aawg_starter_equipment), stringResource(config.equipment.label))
                                    MobileAwgReviewRow(stringResource(R.string.aawg_modifiers), modifierLabels.joinToString(", ").ifEmpty { stringResource(R.string.awg_review_none) })
                                    if (config.hell.isCustom) {
                                        val hellDesc = "${config.hell.height}t (Y=${config.hell.effectiveStartY(config.effectiveHeight)}) · Lava ${String.format(Locale.US, "%.1f", config.hell.lavaLevel)}x" +
                                            if (config.hell.hellbridge) " · Hellbridge" else ""
                                        MobileAwgReviewRow(stringResource(R.string.awg_review_hell), hellDesc)
                                    }
                                    if (config.hardmodeConfig.isCustom) {
                                        val hmDesc = "${stringResource(config.hardmodeConfig.pattern.labelRes())} · ${String.format(Locale.US, "%.2f", config.hardmodeConfig.widthScale)}x · ${stringResource(config.hardmodeConfig.ores.labelRes())}"
                                        MobileAwgReviewRow(stringResource(R.string.awg_review_hardmode_gen), hmDesc)
                                    }
                                }
                                if (isTmlServer) {
                                    MobileAwgReviewSection(stringResource(R.string.awg_card_mods_title, selectedModIds.size), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.MODS }) {
                                        MobileAwgReviewRow(stringResource(R.string.awg_inject_title), if (injectModWorldGen && selectedModIds.isNotEmpty()) yes else no)
                                        if (skipPassesText.isNotBlank()) {
                                            MobileAwgReviewRow(stringResource(R.string.awg_skip_passes_label), skipPassesText.trim())
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showAdvanced = !showAdvanced },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.aawg_multipliers_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(R.string.aawg_multipliers_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showAdvanced) {
                                        MobileAwgSlider(stringResource(R.string.aawg_ore), config.ore, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.ore)}x", !isGenerating) {
                                            config = config.copy(ore = (it * 4f).toInt() / 4f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_life_crystals), config.lifeCrystals, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.lifeCrystals)}x", !isGenerating) {
                                            config = config.copy(lifeCrystals = (it * 4f).toInt() / 4f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.awg_chests), config.chests, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.chests)}x", !isGenerating) {
                                            config = config.copy(chests = (it * 4f).toInt() / 4f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.aawg_traps), config.traps, 0f..20f, "${String.format(Locale.US, "%.1f", config.traps)}x", !isGenerating) {
                                            config = config.copy(traps = (it * 2f).toInt() / 2f)
                                        }
                                        MobileAwgSlider(stringResource(R.string.aawg_surface_hills), config.surfaceAmplitude, 0.2f..3f, "${String.format(Locale.US, "%.2f", config.surfaceAmplitude)}x", !isGenerating) {
                                            config = config.copy(surfaceAmplitude = (it * 10f).toInt() / 10f)
                                        }
                                        OutlinedTextField(
                                            value = config.extraIniOverrides,
                                            onValueChange = { config = config.copy(extraIniOverrides = it) },
                                            label = { FitText(stringResource(R.string.aawg_extra_lines)) },
                                            enabled = !isGenerating,
                                            minLines = 2,
                                            maxLines = 5,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        OutlinedButton(onClick = { showIniPreview = !showIniPreview }, shape = RoundedCornerShape(10.dp)) {
                                            Icon(Icons.Outlined.Code, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(if (showIniPreview) R.string.aawg_hide_ini_preview else R.string.aawg_inspect_ini))
                                        }
                                        if (showIniPreview) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            ) {
                                                Text(
                                                    text = config.renderIni(effectiveTrack),
                                                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    lineHeight = 15.sp,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            val willInject = isTmlServer && injectModWorldGen && selectedModIds.isNotEmpty()
                            MobileAwgCard(
                                title = if (willInject) stringResource(R.string.awg_generate_inject_title, selectedModIds.size) else stringResource(R.string.aawg_card_generate_title),
                                subtitle = if (willInject) stringResource(R.string.awg_generate_inject_subtitle) else stringResource(R.string.aawg_card_generate_subtitle),
                                highlightBorder = willInject,
                            ) {
                                MobileAwgToggle(stringResource(R.string.aawg_auto_backup), stringResource(R.string.aawg_auto_backup_subtitle), autoBackup, !isGenerating) { autoBackup = it }
                                MobileAwgToggle(stringResource(R.string.awg_map_preview_toggle), stringResource(R.string.aawg_map_preview_subtitle), config.generateMapPreview, !isGenerating) {
                                    config = config.copy(generateMapPreview = it)
                                }

                                if (isGenerating) {
                                    val frac = progressFraction
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (frac != null) {
                                            LinearProgressIndicator(
                                                progress = { frac.coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                            )
                                        } else {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                            )
                                        }
                                        progressStage?.let { stage ->
                                            Text(
                                                text = stage,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                statusText?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
                                errorText?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error) }

                                val canRun = binaryReady && selectedServer != null && activeRunningServerId != selectedServer.id
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { triggerGenerate() },
                                        enabled = canRun && !isGenerating,
                                        modifier = Modifier.weight(1f).height(48.dp),
                                        shape = RoundedCornerShape(13.dp),
                                    ) {
                                        if (isGenerating) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(if (willInject) R.string.awg_generating_injecting else R.string.awg_generating), fontWeight = FontWeight.Bold)
                                        } else {
                                            Icon(Icons.Outlined.Terrain, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(if (willInject) R.string.awg_generate_inject_button else R.string.aawg_generate_world), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (isGenerating) {
                                        OutlinedButton(
                                            onClick = {
                                                modInjector.cancelActiveInjection()
                                                runner.cancelActive()
                                            },
                                            modifier = Modifier.height(48.dp),
                                            shape = RoundedCornerShape(13.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        ) {
                                            Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(18.dp))
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { triggerGenerate(overrideSeed = Random.nextInt(100_000, 999_999_999).toString()) },
                                            enabled = canRun,
                                            modifier = Modifier.height(48.dp),
                                            shape = RoundedCornerShape(13.dp),
                                        ) {
                                            Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.aawg_reroll))
                                        }
                                    }
                                }

                                if (logLines.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.aawg_log_title, fullLogLines.size),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val fullText = synchronized(fullLogLines) { fullLogLines.joinToString("\n") }
                                                val cm = context.getSystemService(ClipboardManager::class.java)
                                                cm?.setPrimaryClip(ClipData.newPlainText("AWG Log", fullText))
                                                Toast.makeText(context, context.getString(R.string.console_console_log_copied), Toast.LENGTH_SHORT).show()
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.files_copy), style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                                                val safeSrv = (selectedServer?.name ?: "awg").replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                saveLogLauncher.launch("awg-log-$safeSrv-$stamp.txt")
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Icon(Icons.Outlined.Save, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.files_export_title), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Text(
                                            text = logLines.joinToString("\n"),
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp, max = 180.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp,
                                        )
                                    }
                                }
                            }
                        }

                        if (previewFile != null && previewFile!!.isFile) {
                            item {
                                MobileAwgCard(
                                    title = stringResource(R.string.aawg_card_map_title),
                                    subtitle = if (hasBaseComparison) {
                                        stringResource(R.string.aawg_card_map_subtitle_modded)
                                    } else {
                                        stringResource(R.string.aawg_card_map_subtitle)
                                    },
                                    trailingBadge = if (hasBaseComparison) {
                                        if (showModdedPreview) stringResource(R.string.aawg_map_badge_modded) else stringResource(R.string.aawg_map_badge_base)
                                    } else null,
                                ) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = { revealSpoilers = !revealSpoilers }, shape = RoundedCornerShape(12.dp)) {
                                            Icon(if (revealSpoilers) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(if (revealSpoilers) R.string.awg_hide_map_preview else R.string.awg_reveal_map_preview))
                                        }
                                        if (revealSpoilers && activePreviewBitmap != null) {
                                            OutlinedButton(onClick = { showZoomMapDialog = true }, shape = RoundedCornerShape(12.dp)) {
                                                Icon(Icons.Outlined.ZoomIn, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.aawg_map_zoom))
                                            }
                                        }
                                        OutlinedButton(onClick = ::launchDownloadMapPng, shape = RoundedCornerShape(12.dp)) {
                                            Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.aawg_map_save_png))
                                        }
                                    }
                                    if (revealSpoilers && hasBaseComparison) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(
                                                selected = showModdedPreview,
                                                onClick = { showModdedPreview = true },
                                                label = { FitText(stringResource(R.string.aawg_map_chip_modded)) },
                                            )
                                            FilterChip(
                                                selected = !showModdedPreview,
                                                onClick = { showModdedPreview = false },
                                                label = { FitText(stringResource(R.string.aawg_map_chip_base)) },
                                            )
                                        }
                                    }
                                    if (revealSpoilers) {
                                        val bmp = activePreviewBitmap
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = stringResource(R.string.awg_map_preview_cd),
                                                contentScale = ContentScale.Fit,
                                                filterQuality = FilterQuality.None,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio((bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(1.5f, 4.0f))
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color.Black)
                                                    .clickable { showZoomMapDialog = true },
                                            )
                                            Text(
                                                text = stringResource(R.string.aawg_map_tap_to_zoom, bmp.width, bmp.height),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(modifier = Modifier.size(22.dp))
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
    }
}

private enum class AwgWizardStep { TARGET, PRESET, WORLD, VARIATIONS, MODS, REVIEW }

@Composable
private fun MobileAwgStepIndicator(stepIndex: Int, stepCount: Int, title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Surface(shape = RoundedCornerShape(9.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    stringResource(R.string.step_of, stepIndex + 1, stepCount),
                    Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(stepCount) { index ->
                Surface(
                    modifier = Modifier.weight(1f).height(if (index == stepIndex) 8.dp else 5.dp),
                    shape = RoundedCornerShape(2.dp),
                    color = if (index <= stepIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    content = {},
                )
            }
        }
    }
}

@Composable
private fun MobileAwgReviewSection(title: String, enabled: Boolean, onEdit: () -> Unit, content: @Composable () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onEdit, enabled = enabled) {
                Text(stringResource(R.string.edit))
            }
        }
        content()
    }
}

@Composable
private fun MobileAwgReviewRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.4f),
        )
    }
}

@Composable
private fun MobileAwgCard(
    title: String?,
    subtitle: String?,
    trailingBadge: String? = null,
    highlightBorder: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (highlightBorder) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null || subtitle != null || !trailingBadge.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        title?.let { Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
                        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (!trailingBadge.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = trailingBadge,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            content()
        }
    }
}

@Composable
private fun MobileAwgNotice(isWarning: Boolean, text: String) {
    val tint = if (isWarning) Color(0xFFEAB308) else MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.WarningAmber, null, modifier = Modifier.size(18.dp), tint = tint)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MobileAwgChip(label: String, selected: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    FilterChip(selected = selected, onClick = { onToggle(!selected) }, enabled = enabled, label = { FitText(label) })
}

@Composable
private fun MobileAwgToggle(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun MobileAwgSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, enabled: Boolean, onValueChange: (Float) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(display, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range, enabled = enabled)
    }
}

@Composable
private fun ZoomableMapPreviewDialog(
    bitmap: ImageBitmap,
    hasComparison: Boolean,
    showingModded: Boolean,
    onToggleModded: (Boolean) -> Unit,
    onDownloadPng: () -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 12f)
                            scale = nextScale
                            if (nextScale <= 1.01f) {
                                offset = Offset.Zero
                            } else {
                                val maxX = (size.width * (nextScale - 1f)) / 2f
                                val maxY = (size.height * (nextScale - 1f)) / 2f
                                offset = Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.5f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 3.5f
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.awg_map_preview_cd),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${(scale * 100).toInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                if (hasComparison) {
                    OutlinedButton(
                        onClick = { onToggleModded(!showingModded) },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (showingModded) stringResource(R.string.aawg_map_badge_modded) else stringResource(R.string.aawg_map_badge_base),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                IconButton(onClick = onDownloadPng) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = stringResource(R.string.aawg_map_save_png), tint = Color.White)
                }
                IconButton(
                    onClick = {
                        val next = (scale / 1.5f).coerceAtLeast(1f)
                        scale = next
                        if (next <= 1.01f) offset = Offset.Zero
                    },
                ) {
                    Icon(Icons.Outlined.ZoomOut, contentDescription = stringResource(R.string.aawg_map_zoom_out), tint = Color.White)
                }
                IconButton(
                    onClick = { scale = (scale * 1.5f).coerceAtMost(12f) },
                ) {
                    Icon(Icons.Outlined.ZoomIn, contentDescription = stringResource(R.string.aawg_map_zoom_in), tint = Color.White)
                }
                OutlinedButton(
                    onClick = {
                        scale = 1f
                        offset = Offset.Zero
                    },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("1x", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.oss_close), tint = Color.White)
                }
            }
        }
    }
}
