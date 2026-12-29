package com.tml.pockethoster.desktop.awg

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terrain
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tml.pockethoster.desktop.DesktopAppPlatform
import com.tml.pockethoster.desktop.DesktopPaths
import com.tml.pockethoster.domain.AwgHardmodeOres
import com.tml.pockethoster.domain.AwgHardmodePattern
import com.tml.pockethoster.domain.AwgHellShapingConfig
import com.tml.pockethoster.domain.PublicIpConfig
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.WorldDifficulty
import com.tml.pockethoster.domain.WorldSettings
import com.tml.pockethoster.domain.WorldSize
import com.tml.pockethoster.ui.app.LocalIsWideLayout
import com.tml.pockethoster.ui.app.PixelIcon
import com.tml.pockethoster.ui.app.pixelTitleFontFamily
import com.tml.pockethoster.ui.app.readableDialogContainerColor
import com.tml.pockethoster.ui.components.FitText
import com.tml.pockethoster.ui.res.Res
import com.tml.pockethoster.ui.res.pixel_isle
import com.tml.pockethoster.ui.theme.AppThemeStyle
import com.tml.pockethoster.ui.theme.LocalAppAppearance
import java.awt.Desktop
import java.util.Locale
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.formatArgs
import org.jetbrains.compose.resources.stringResource

/**
 * Native Terra AWG + Mod World Studio for PC, as a step-by-step wizard:
 * Target server → World preset → Base world → Variations & secret seeds → Mods (tModLoader only)
 * → Review & Generate (multipliers/raw INI, auto-backup, map preview, generate or inject mod
 * WorldGen passes via PocketHosterAwgBridge, spoiler-guarded PNG preview & re-roll).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopAwgTab(
    paths: DesktopPaths,
    platform: DesktopAppPlatform,
    awgService: DesktopAwgService,
    modInjector: DesktopAwgModInjector,
    servers: List<ServerConfig>,
    activeRunningServerId: String?,
    onServersChanged: () -> Unit,
) {
    val wide = LocalIsWideLayout.current
    val pixel = LocalAppAppearance.current.style == AppThemeStyle.PIXEL
    val scope = rememberCoroutineScope()

    var selectedServerId by remember(servers) { mutableStateOf(servers.firstOrNull()?.id) }
    LaunchedEffect(servers) {
        if (selectedServerId == null || servers.none { it.id == selectedServerId }) {
            selectedServerId = servers.firstOrNull()?.id
        }
    }
    val selectedServer = servers.firstOrNull { it.id == selectedServerId }
    val isTmlServer = selectedServer?.software == ServerSoftware.TMODLOADER
    val recommendedTrack = selectedServer?.let { AwgReleaseTrack.recommendedFor(it) } ?: AwgReleaseTrack.V1_6_1

    var selectedTrack by remember(selectedServerId) { mutableStateOf(recommendedTrack) }
    val defaultAwgWorldName = stringResource(Res.string.aawg_default_world_name)
    var config by remember(selectedServerId) {
        mutableStateOf(selectedServer?.let { AwgGenerationConfig.fromServer(it) } ?: AwgGenerationConfig(worldName = defaultAwgWorldName))
    }
    var customWidthText by remember(selectedServerId) { mutableStateOf(config.customWidth.toString()) }
    var customHeightText by remember(selectedServerId) { mutableStateOf(config.customHeight.toString()) }
    var activePreset by remember(selectedServerId) { mutableStateOf<AwgPreset?>(AwgPreset.BALANCED) }
    var autoBackup by remember { mutableStateOf(true) }
    var showBiomeSizes by remember { mutableStateOf(false) }
    var showHellShaping by remember { mutableStateOf(false) }
    var showHardmodeGen by remember { mutableStateOf(false) }
    var showAdvancedMultipliers by remember { mutableStateOf(false) }
    var showIniPreview by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }

    // Mod Picker + Hybrid WorldGen Injection state
    var modCatalog by remember(selectedServerId) { mutableStateOf<List<AwgModCatalogItem>>(emptyList()) }
    var selectedModIds by remember(selectedServerId) { mutableStateOf<Set<String>>(emptySet()) }
    var modSearch by remember { mutableStateOf("") }
    var injectModWorldGen by remember(selectedServerId) { mutableStateOf(false) }
    var injectToggleCustomized by remember(selectedServerId) { mutableStateOf(false) }
    var skipPassesText by remember { mutableStateOf("") }
    var catalogRefreshTick by remember { mutableIntStateOf(0) }

    val bridgeBundled = remember { modInjector.isBridgeBundled() }
    val tmlInstalled = remember(catalogRefreshTick) { modInjector.isTmlInstalled() }

    LaunchedEffect(selectedServerId, catalogRefreshTick) {
        val srv = selectedServer ?: return@LaunchedEffect
        if (srv.software != ServerSoftware.TMODLOADER) {
            modCatalog = emptyList()
            selectedModIds = emptySet()
            injectModWorldGen = false
            return@LaunchedEffect
        }
        val (catalog, enabled) = withContext(Dispatchers.IO) {
            modInjector.loadModCatalog(srv) to modInjector.loadEnabledModIds(srv)
        }
        modCatalog = catalog
        selectedModIds = enabled
        if (!injectToggleCustomized) {
            val autoInject = bridgeBundled && tmlInstalled && enabled.isNotEmpty()
            injectModWorldGen = autoInject
            if (autoInject) selectedTrack = AwgReleaseTrack.V1_6_1
        }
    }

    val depCheck = remember(selectedModIds, modCatalog) {
        DesktopAwgModInjector.checkModDependencies(selectedModIds, modCatalog)
    }

    // Install & generation state
    var installRevision by remember { mutableIntStateOf(0) }
    val effectiveTrack = if (isTmlServer && (injectModWorldGen || config.needsBridgePass)) AwgReleaseTrack.V1_6_1 else selectedTrack
    val trackInstalled = remember(effectiveTrack, installRevision) { awgService.isInstalled(effectiveTrack) }
    var isInstalling by remember { mutableStateOf(false) }
    var isGenerating by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    val logLines = remember { mutableStateListOf<String>() }

    val strStopBeforeReplacing = stringResource(Res.string.awg_stop_before_replacing)
    val strStage1Generating = stringResource(Res.string.awg_stage1_generating)
    val strGeneratingWorld = stringResource(Res.string.awg_generating_world)
    val strOldWorldBackedUp = stringResource(Res.string.awg_note_old_world_backed_up)
    val strModsInjected = stringResource(Res.string.awg_note_mods_injected)
    val strReady = stringResource(Res.string.awg_ready)
    val strDownloadingTrack = stringResource(Res.string.awg_downloading_track)
    val strInstalledTrack = stringResource(Res.string.awg_installed_track)

    // Spoiler-guarded map preview
    var previewFile by remember(selectedServerId) {
        mutableStateOf(selectedServerId?.let { awgService.previewFileFor(it) })
    }
    var previewRevision by remember { mutableIntStateOf(0) }
    var revealSpoilers by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(previewFile, previewRevision, revealSpoilers) {
        val file = previewFile
        if (!revealSpoilers || file == null || !file.isFile) {
            previewBitmap = null
            return@LaunchedEffect
        }
        previewBitmap = withContext(Dispatchers.IO) {
            runCatching { ImageIO.read(file)?.toComposeImageBitmap() }.getOrNull()
        }
    }

    // Step-by-step wizard (same pattern as Create Server): every choice stays in the state above,
    // so moving between steps never loses anything. The Mods step only exists for tModLoader targets.
    val steps = listOfNotNull(
        AwgWizardStep.TARGET,
        AwgWizardStep.PRESET,
        AwgWizardStep.WORLD,
        AwgWizardStep.VARIATIONS,
        AwgWizardStep.MODS.takeIf { isTmlServer && selectedServer != null },
        AwgWizardStep.REVIEW,
    )
    var currentStep by remember { mutableStateOf(AwgWizardStep.TARGET) }
    val activeStep = if (currentStep in steps) currentStep else AwgWizardStep.REVIEW
    val stepIndex = steps.indexOf(activeStep)
    val customSizeValid = config.size != AwgWorldSize.CUSTOM || (
        customWidthText.toIntOrNull() in AwgWorldSize.MIN_CUSTOM_WIDTH..AwgWorldSize.MAX_CUSTOM_WIDTH &&
            customHeightText.toIntOrNull() in AwgWorldSize.MIN_CUSTOM_HEIGHT..AwgWorldSize.MAX_CUSTOM_HEIGHT
        )

    fun stepIsValid(step: AwgWizardStep): Boolean = when (step) {
        AwgWizardStep.TARGET -> selectedServer != null
        AwgWizardStep.WORLD -> config.worldName.isNotBlank() && customSizeValid
        else -> true
    }

    fun goToStep(index: Int) {
        currentStep = steps[index.coerceIn(0, steps.lastIndex)]
    }

    fun triggerGenerate(overrideSeed: String? = null) {
        val srv = selectedServer ?: return
        if (isGenerating || isInstalling) return
        if (activeRunningServerId == srv.id) {
            errorText = strStopBeforeReplacing.formatArgs(srv.name)
            return
        }
        val runCfg = if (overrideSeed != null) {
            config = config.copy(seed = overrideSeed)
            config
        } else {
            config
        }
        val wantModInjection = srv.software == ServerSoftware.TMODLOADER && injectModWorldGen && selectedModIds.isNotEmpty()
        val wantBridgeShaping = srv.software == ServerSoftware.TMODLOADER && bridgeBundled && tmlInstalled && runCfg.needsBridgePass
        val runInjection = wantModInjection || wantBridgeShaping
        isGenerating = true
        errorText = null
        statusText = if (runInjection) {
            strStage1Generating
        } else {
            strGeneratingWorld.formatArgs(effectiveTrack.tag)
        }
        downloadProgress = null
        logLines.clear()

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
                        onDownloadProgress = { done, total -> scope.launch { downloadProgress = done to total } },
                        onLogLine = { line ->
                            scope.launch {
                                logLines.add(line)
                                if (logLines.size > 220) logLines.removeAt(0)
                            }
                        },
                    )
                } else {
                    if (srv.software == ServerSoftware.TMODLOADER) {
                        if (modCatalog.isNotEmpty()) {
                            modInjector.applySelectedModsToServer(srv, selectedModIds, modCatalog)
                        }
                        modInjector.syncHardmodeCompanion(srv, selectedModIds, runCfg)
                    }
                    awgService.generateAndImportWorld(
                        server = srv,
                        track = effectiveTrack,
                        config = runCfg,
                        autoBackupExisting = autoBackup,
                        onStatus = { msg -> scope.launch { statusText = msg } },
                        onDownloadProgress = { done, total -> scope.launch { downloadProgress = done to total } },
                        onLogLine = { line ->
                            scope.launch {
                                logLines.add(line)
                                if (logLines.size > 220) logLines.removeAt(0)
                            }
                        },
                    )
                }
            }
            isGenerating = false
            downloadProgress = null
            installRevision++
            when (result) {
                is AwgRunResult.Success -> {
                    val backupNote = if (result.backupCreated) " $strOldWorldBackedUp" else ""
                    val modNote = if (result.injectedModCount > 0) " " + strModsInjected.formatArgs(result.injectedModCount) else ""
                    statusText = strReady.formatArgs(result.worldFile.name, DesktopAwgService.formatMb(result.worldSizeBytes), String.format(Locale.US, "%.1f", result.elapsedMs / 1000.0), modNote, backupNote)
                    previewFile = result.previewPngFile
                    previewRevision++
                    onServersChanged()
                }
                is AwgRunResult.Failed -> {
                    errorText = result.reason
                    statusText = null
                }
            }
        }
    }

    if (showCreateDialog) {
        QuickCreateAwgServerDialog(
            platform = platform,
            onDismiss = { showCreateDialog = false },
            onCreated = { newSrv ->
                showCreateDialog = false
                onServersChanged()
                selectedServerId = newSrv.id
            },
        )
    }

    val stepTitle = when (activeStep) {
        AwgWizardStep.TARGET -> stringResource(Res.string.awg_card_target_title)
        AwgWizardStep.PRESET -> stringResource(Res.string.awg_card_presets_title)
        AwgWizardStep.WORLD -> stringResource(Res.string.awg_card_world_title)
        AwgWizardStep.VARIATIONS -> stringResource(Res.string.awg_card_variations_title)
        AwgWizardStep.MODS -> stringResource(Res.string.awg_card_mods_title, selectedModIds.size)
        AwgWizardStep.REVIEW -> stringResource(Res.string.awg_step_review_title)
    }
    val stepSubtitle = when (activeStep) {
        AwgWizardStep.TARGET -> stringResource(Res.string.awg_card_target_subtitle)
        AwgWizardStep.PRESET -> stringResource(Res.string.awg_card_presets_subtitle)
        AwgWizardStep.WORLD -> stringResource(Res.string.awg_card_world_subtitle)
        AwgWizardStep.VARIATIONS -> stringResource(Res.string.awg_card_variations_subtitle)
        AwgWizardStep.MODS -> stringResource(Res.string.awg_card_mods_subtitle)
        AwgWizardStep.REVIEW -> stringResource(Res.string.awg_step_review_subtitle)
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.widthIn(max = if (wide) 1040.dp else 720.dp).fillMaxSize()) {
            AwgStepIndicator(
                stepIndex = stepIndex,
                stepCount = steps.size,
                title = stepTitle,
                subtitle = stepSubtitle,
            )
            val listState = key(activeStep) { rememberLazyListState() }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (activeStep) {
                    AwgWizardStep.TARGET -> {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        if (pixel) {
                                            PixelIcon(Res.drawable.pixel_isle, Modifier.size(34.dp))
                                        } else {
                                            Icon(
                                                Icons.Outlined.Terrain,
                                                contentDescription = null,
                                                modifier = Modifier.size(30.dp),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(Res.string.awg_studio_title),
                                                fontFamily = if (pixel) pixelTitleFontFamily() else null,
                                                fontSize = if (pixel) 24.sp else 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(Res.string.awg_studio_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { showCreateDialog = true },
                                            enabled = !isGenerating,
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(Res.string.app_new_server))
                                        }
                                    }

                                    // Engine Track Picker & Binary Status
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        AwgReleaseTrack.entries.forEach { track ->
                                            val lockedOut = isTmlServer && injectModWorldGen && track != AwgReleaseTrack.V1_6_1
                                            FilterChip(
                                                selected = effectiveTrack == track,
                                                onClick = { selectedTrack = track },
                                                enabled = !isGenerating && !isInstalling && !lockedOut,
                                                label = { FitText(track.shortLabel) },
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        if (trackInstalled) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                                Text(stringResource(Res.string.installations_detail_installed_at), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    isInstalling = true
                                                    errorText = null
                                                    statusText = strDownloadingTrack.formatArgs(effectiveTrack.tag)
                                                    scope.launch {
                                                        val err = withContext(Dispatchers.IO) {
                                                            awgService.installTrack(effectiveTrack) { msg, done, total ->
                                                                scope.launch {
                                                                    statusText = msg
                                                                    downloadProgress = done to total
                                                                }
                                                            }
                                                        }
                                                        isInstalling = false
                                                        downloadProgress = null
                                                        installRevision++
                                                        if (err != null) {
                                                            errorText = err
                                                            statusText = null
                                                        } else {
                                                            statusText = strInstalledTrack.formatArgs(effectiveTrack.tag)
                                                        }
                                                    }
                                                },
                                                enabled = !isInstalling && !isGenerating,
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                Icon(Icons.Outlined.Download, null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(stringResource(Res.string.recommendation_install, effectiveTrack.tag), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            AwgCard(title = null, subtitle = null) {
                                if (servers.isEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Text(
                                            text = stringResource(Res.string.awg_no_servers),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Button(onClick = { showCreateDialog = true }, shape = RoundedCornerShape(12.dp)) {
                                            Text(stringResource(Res.string.wizard_create_server))
                                        }
                                    }
                                } else {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        servers.forEach { srv ->
                                            val hasWld = remember(srv.id, previewRevision) { platform.worldFileExists(srv) }
                                            val label = "${srv.name} · ${if (srv.software == ServerSoftware.TMODLOADER) "tML" else (srv.version ?: "Terraria")}${if (hasWld) " " + stringResource(Res.string.awg_has_wld_suffix) else ""}"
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
                                            AwgNoticeBanner(
                                                isWarning = true,
                                                text = stringResource(Res.string.awg_version_mismatch, selectedServer.name, if (isTmlServer) "tModLoader (1.4.4.9)" else "Terraria ${selectedServer.version ?: ""}".trim(), recommendedTrack.shortLabel),
                                            )
                                        }
                                        // Terra AWG only runs vanilla worldgen: warn tModLoader servers unless mod WorldGen injection will run.
                                        if (isTmlServer && !(injectModWorldGen && selectedModIds.isNotEmpty())) {
                                            val hasAwgWorld = remember(selectedServer, previewRevision) {
                                                DesktopAwgWorldMarker.isAwgWorld(paths, selectedServer)
                                            }
                                            AwgNoticeBanner(
                                                isWarning = true,
                                                text = stringResource(
                                                    if (hasAwgWorld) Res.string.awg_tml_vanilla_world_notice
                                                    else Res.string.awg_tml_vanilla_world_notice_upcoming,
                                                ),
                                            )
                                        }
                                        if (activeRunningServerId == selectedServer.id) {
                                            AwgNoticeBanner(
                                                isWarning = true,
                                                text = stringResource(Res.string.awg_server_running_warning, selectedServer.name),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (!stepIsValid(AwgWizardStep.TARGET) && servers.isNotEmpty()) {
                            item { AwgNoticeBanner(isWarning = true, text = stringResource(Res.string.awg_step_hint_server)) }
                        }
                    }
                    AwgWizardStep.PRESET -> {
                        item {
                            AwgCard(title = null, subtitle = null) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AwgPreset.entries.forEach { preset ->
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
                            AwgCard(title = null, subtitle = null) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = config.worldName,
                                        onValueChange = { config = config.copy(worldName = it) },
                                        label = { FitText(stringResource(Res.string.awg_world_name_label)) },
                                        singleLine = true,
                                        enabled = !isGenerating,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = config.seed,
                                        onValueChange = { config = config.copy(seed = it) },
                                        label = { FitText(stringResource(Res.string.awg_seed_label)) },
                                        singleLine = true,
                                        enabled = !isGenerating,
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { config = config.copy(seed = Random.nextInt(100_000, 999_999_999).toString()) },
                                                enabled = !isGenerating,
                                            ) {
                                                Icon(Icons.Outlined.Casino, contentDescription = stringResource(Res.string.awg_random_seed))
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                Text(stringResource(Res.string.awg_world_dimensions), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AwgWorldSize.entries.forEach { sz ->
                                        FilterChip(
                                            selected = config.size == sz,
                                            onClick = {
                                                activePreset = null
                                                config = config.copy(size = sz)
                                            },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(sz.label)) },
                                        )
                                    }
                                }

                                if (config.size == AwgWorldSize.CUSTOM) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = customWidthText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(5)
                                                customWidthText = digits
                                                digits.toIntOrNull()?.let { w ->
                                                    config = config.copy(customWidth = w)
                                                }
                                            },
                                            label = { FitText(stringResource(Res.string.awg_width_range, AwgWorldSize.MIN_CUSTOM_WIDTH, AwgWorldSize.MAX_CUSTOM_WIDTH)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedTextField(
                                            value = customHeightText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(4)
                                                customHeightText = digits
                                                digits.toIntOrNull()?.let { h ->
                                                    config = config.copy(customHeight = h)
                                                }
                                            },
                                            label = { FitText(stringResource(Res.string.awg_height_range, AwgWorldSize.MIN_CUSTOM_HEIGHT, AwgWorldSize.MAX_CUSTOM_HEIGHT)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    Text(
                                        text = stringResource(Res.string.awg_clamped_output, config.effectiveWidth, config.effectiveHeight),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                Text(stringResource(Res.string.difficulty_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AwgDifficulty.entries.forEach { diff ->
                                        FilterChip(
                                            selected = config.difficulty == diff,
                                            onClick = { config = config.copy(difficulty = diff) },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(diff.label)) },
                                        )
                                    }
                                }

                                Text(stringResource(Res.string.awg_world_evil), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AwgEvil.entries.forEach { ev ->
                                        FilterChip(
                                            selected = config.evil == ev,
                                            onClick = { config = config.copy(evil = ev) },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(ev.label)) },
                                        )
                                    }
                                }

                                AwgToggleRow(
                                    title = stringResource(Res.string.awg_starter_home),
                                    subtitle = stringResource(Res.string.awg_starter_home_subtitle),
                                    checked = config.home,
                                    enabled = !isGenerating,
                                    onCheckedChange = { config = config.copy(home = it) },
                                )
                            }
                        }
                        if (!stepIsValid(AwgWizardStep.WORLD)) {
                            item {
                                AwgNoticeBanner(
                                    isWarning = true,
                                    text = if (config.worldName.isBlank()) {
                                        stringResource(Res.string.awg_step_hint_name)
                                    } else {
                                        stringResource(
                                            Res.string.awg_step_hint_size,
                                            AwgWorldSize.MIN_CUSTOM_WIDTH,
                                            AwgWorldSize.MAX_CUSTOM_WIDTH,
                                            AwgWorldSize.MIN_CUSTOM_HEIGHT,
                                            AwgWorldSize.MAX_CUSTOM_HEIGHT,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    AwgWizardStep.VARIATIONS -> {
                        item {
                            AwgCard(title = null, subtitle = null) {
                                Text(stringResource(Res.string.awg_biome_layout), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AwgBiomeLayout.entries.forEach { b ->
                                        FilterChip(
                                            selected = config.biomes == b,
                                            onClick = { activePreset = null; config = config.copy(biomes = b) },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(b.label)) },
                                        )
                                    }
                                }

                                Text(stringResource(Res.string.awg_spawn_location), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AwgSpawn.entries.forEach { sp ->
                                        FilterChip(
                                            selected = config.spawn == sp,
                                            onClick = { activePreset = null; config = config.copy(spawn = sp) },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(sp.label)) },
                                        )
                                    }
                                }

                                Text(stringResource(Res.string.awg_starter_equipment), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AwgEquipment.entries.forEach { eq ->
                                        FilterChip(
                                            selected = config.equipment == eq,
                                            onClick = { activePreset = null; config = config.copy(equipment = eq) },
                                            enabled = !isGenerating,
                                            label = { FitText(stringResource(eq.label)) },
                                        )
                                    }
                                }

                                Text(stringResource(Res.string.awg_world_modifiers), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AwgBoolChip(stringResource(Res.string.awg_preset_shattered_isles), config.shattered, !isGenerating) { activePreset = null; config = config.copy(shattered = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_sunken), config.sunken, !isGenerating) { activePreset = null; config = config.copy(sunken = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_purity), config.purity, !isGenerating) { activePreset = null; config = config.copy(purity = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_preset_hardmode_start), config.hardmode, !isGenerating) { activePreset = null; config = config.copy(hardmode = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_hardmode_loot), config.hardmodeLoot, !isGenerating) { activePreset = null; config = config.copy(hardmodeLoot = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_double_trouble), config.doubleTrouble, !isGenerating) { activePreset = null; config = config.copy(doubleTrouble = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_avoidant_evil), config.avoidantEvil, !isGenerating) { activePreset = null; config = config.copy(avoidantEvil = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_trim_evil_tendrils), config.trimEvilTendrils, !isGenerating) { activePreset = null; config = config.copy(trimEvilTendrils = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_celebration), config.celebration, !isGenerating) { activePreset = null; config = config.copy(celebration = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_hive_queen), config.hiveQueen, !isGenerating) { activePreset = null; config = config.copy(hiveQueen = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_for_the_worthy), config.forTheWorthy, !isGenerating) { activePreset = null; config = config.copy(forTheWorthy = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_preset_ascent_underworld), config.ascent, !isGenerating) { activePreset = null; config = config.copy(ascent = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_dont_dig_up), config.dontDigUp, !isGenerating) { activePreset = null; config = config.copy(dontDigUp = it) }
                                    AwgBoolChip(stringResource(Res.string.awg_chip_unpainted), config.unpainted, !isGenerating) { activePreset = null; config = config.copy(unpainted = it) }
                                }

                                if (effectiveTrack.supports145Options) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                    Text(stringResource(Res.string.awg_145_options), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AwgBoolChip(stringResource(Res.string.awg_chip_both_evils), config.bothEvils, !isGenerating) { activePreset = null; config = config.copy(bothEvils = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_all_ores), config.allOres, !isGenerating) { activePreset = null; config = config.copy(allOres = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_jagged_rocks), config.jaggedRocks, !isGenerating) { activePreset = null; config = config.copy(jaggedRocks = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_preset_frozen_tundra), config.tundra, !isGenerating) { activePreset = null; config = config.copy(tundra = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_glitched), config.glitched, !isGenerating) { activePreset = null; config = config.copy(glitched = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_sonar), config.sonar, !isGenerating) { activePreset = null; config = config.copy(sonar = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_the_constant), config.theConstant, !isGenerating) { activePreset = null; config = config.copy(theConstant = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_skyblock), config.skyblock, !isGenerating) { activePreset = null; config = config.copy(skyblock = it) }
                                        AwgBoolChip(stringResource(Res.string.awg_chip_vampirism), config.vampirism, !isGenerating) { activePreset = null; config = config.copy(vampirism = it) }
                                    }

                                    Text(stringResource(Res.string.awg_aether_layout), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AwgAetherStyle.entries.forEach { ae ->
                                            FilterChip(
                                                selected = config.aether == ae,
                                                onClick = { config = config.copy(aether = ae) },
                                                enabled = !isGenerating,
                                                label = { FitText(stringResource(ae.label)) },
                                            )
                                        }
                                    }

                                    AwgSliderRow(
                                        label = stringResource(Res.string.awg_loot_randomizer),
                                        value = config.lootRandomizer,
                                        range = 0f..4f,
                                        display = String.format(Locale.US, "%.1f", config.lootRandomizer),
                                        enabled = !isGenerating,
                                        onValueChange = { config = config.copy(lootRandomizer = (it * 2f).toInt() / 2f) },
                                    )
                                    AwgSliderRow(
                                        label = stringResource(Res.string.awg_connected_teleporters),
                                        value = config.teleporters.toFloat(),
                                        range = 0f..40f,
                                        display = "${config.teleporters}",
                                        enabled = !isGenerating,
                                        onValueChange = { config = config.copy(teleporters = it.toInt()) },
                                    )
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
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showBiomeSizes = !showBiomeSizes },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(Res.string.awg_biome_sizes_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(Res.string.awg_biome_sizes_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showBiomeSizes) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showBiomeSizes) {
                                        AwgSliderRow(stringResource(Res.string.awg_size_snow), config.snowSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.snowSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(snowSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_desert), config.desertSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.desertSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(desertSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_jungle), config.jungleSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.jungleSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(jungleSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_evil), config.evilSize, 0.3f..2.6f, "${String.format(Locale.US, "%.2f", config.evilSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(evilSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_ocean), config.oceanSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.oceanSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(oceanSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_ocean_caves), config.oceanCaveSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.oceanCaveSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(oceanCaveSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_dungeon), config.dungeonSize, 0.4f..2.5f, "${String.format(Locale.US, "%.2f", config.dungeonSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(dungeonSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_temple), config.templeSize, 0.4f..2.5f, "${String.format(Locale.US, "%.2f", config.templeSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(templeSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_aether), config.aetherSize, 0.4f..2.5f, "${String.format(Locale.US, "%.2f", config.aetherSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(aetherSize = (it * 20f).toInt() / 20f)
                                        }
                                        if (config.biomes == AwgBiomeLayout.PATCHES) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                            AwgSliderRow(stringResource(Res.string.awg_size_patches), config.patchesSize, 0.3f..3.0f, "${String.format(Locale.US, "%.2f", config.patchesSize)}x", !isGenerating) {
                                                activePreset = null; config = config.copy(patchesSize = (it * 10f).toInt() / 10f)
                                            }
                                            AwgSliderRow(stringResource(Res.string.awg_patches_humidity), config.patchesHumidity, -0.6f..0.6f, String.format(Locale.US, "%+.2f", config.patchesHumidity), !isGenerating) {
                                                activePreset = null; config = config.copy(patchesHumidity = (it * 20f).toInt() / 20f)
                                            }
                                            AwgSliderRow(stringResource(Res.string.awg_patches_temp), config.patchesTemperature, -0.6f..0.6f, String.format(Locale.US, "%+.2f", config.patchesTemperature), !isGenerating) {
                                                activePreset = null; config = config.copy(patchesTemperature = (it * 20f).toInt() / 20f)
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        Text(stringResource(Res.string.awg_mini_biomes_header), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        AwgSliderRow(stringResource(Res.string.awg_size_marble), config.marbleSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.marbleSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(marbleSize = (it * 20f).toInt() / 20f, marbleFreq = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_granite), config.graniteSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.graniteSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(graniteSize = (it * 20f).toInt() / 20f, graniteFreq = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_mushroom), config.glowingMushroomSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.glowingMushroomSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(glowingMushroomSize = (it * 20f).toInt() / 20f, glowingMushroomFreq = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_hives), config.hiveSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.hiveSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(hiveSize = (it * 20f).toInt() / 20f, hiveFreq = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_spiders), config.spiderNestSize, 0.3f..3.0f, "${String.format(Locale.US, "%.2f", config.spiderNestSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(spiderNestSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_size_moss), config.glowingMossSize, 0.3f..2.5f, "${String.format(Locale.US, "%.2f", config.glowingMossSize)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(glowingMossSize = (it * 20f).toInt() / 20f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_living_trees), config.livingTrees, 0f..3.0f, "${String.format(Locale.US, "%.2f", config.livingTrees)}x", !isGenerating) {
                                            activePreset = null; config = config.copy(livingTrees = (it * 10f).toInt() / 10f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_gems), config.gems, 0.25f..3.0f, "${String.format(Locale.US, "%.2f", config.gems)}x", !isGenerating) {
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
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showHellShaping = !showHellShaping },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(Res.string.awg_hell_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(Res.string.awg_hell_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showHellShaping) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showHellShaping) {
                                        if (!isTmlServer) {
                                            AwgNoticeBanner(isWarning = false, text = stringResource(Res.string.awg_hell_tml_only_note))
                                        }
                                        val startY = config.hell.effectiveStartY(config.effectiveHeight)
                                        AwgSliderRow(
                                            label = stringResource(Res.string.awg_hell_height),
                                            value = config.hell.height.toFloat(),
                                            range = AwgHellShapingConfig.MIN_HEIGHT.toFloat()..AwgHellShapingConfig.MAX_HEIGHT.toFloat(),
                                            display = stringResource(Res.string.awg_hell_height_value, config.hell.height, startY),
                                            enabled = !isGenerating && isTmlServer,
                                        ) {
                                            activePreset = null
                                            val snapped = ((it / 10f).toInt() * 10).coerceIn(AwgHellShapingConfig.MIN_HEIGHT, AwgHellShapingConfig.MAX_HEIGHT)
                                            config = config.copy(hell = config.hell.copy(height = snapped))
                                        }
                                        val lavaDisplay = if (config.hell.lavaLevel <= 0.04f) {
                                            stringResource(Res.string.awg_hell_lava_dry)
                                        } else {
                                            "${String.format(Locale.US, "%.2f", config.hell.lavaLevel)}x"
                                        }
                                        AwgSliderRow(
                                            label = stringResource(Res.string.awg_hell_lava),
                                            value = config.hell.lavaLevel,
                                            range = 0f..1.5f,
                                            display = lavaDisplay,
                                            enabled = !isGenerating && isTmlServer,
                                        ) {
                                            activePreset = null
                                            config = config.copy(hell = config.hell.copy(lavaLevel = (it * 20f).toInt() / 20f))
                                        }
                                        AwgToggleRow(
                                            title = stringResource(Res.string.awg_hell_bridge),
                                            subtitle = stringResource(Res.string.awg_hell_bridge_sub),
                                            checked = config.hell.hellbridge,
                                            enabled = !isGenerating && isTmlServer,
                                        ) {
                                            activePreset = null
                                            config = config.copy(hell = config.hell.copy(hellbridge = it))
                                        }
                                        if (config.hell.height != AwgHellShapingConfig.VANILLA_HEIGHT) {
                                            AwgNoticeBanner(
                                                isWarning = false,
                                                text = stringResource(
                                                    Res.string.awg_hell_vanilla_zone_note,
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
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showHardmodeGen = !showHardmodeGen },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(Res.string.awg_hardmode_gen_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(Res.string.awg_hardmode_gen_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showHardmodeGen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }
                                    if (showHardmodeGen) {
                                        if (!isTmlServer) {
                                            AwgNoticeBanner(isWarning = false, text = stringResource(Res.string.awg_hell_tml_only_note))
                                        }
                                        val hm = config.hardmodeConfig
                                        Text(stringResource(Res.string.awg_hm_pattern_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                            AwgSliderRow(
                                                label = stringResource(Res.string.awg_hm_width),
                                                value = hm.widthScale,
                                                range = 0.3f..2.0f,
                                                display = "${String.format(Locale.US, "%.2f", hm.widthScale)}x",
                                                enabled = !isGenerating && isTmlServer,
                                            ) {
                                                activePreset = null
                                                config = config.copy(hardmodeConfig = hm.copy(widthScale = (it * 20f).toInt() / 20f))
                                            }
                                            Text(stringResource(Res.string.awg_hm_protections_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                AwgBoolChip(stringResource(Res.string.awg_hm_protect_spawn), hm.protectSpawn, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectSpawn = it)) }
                                                AwgBoolChip(stringResource(Res.string.awg_hm_protect_jungle), hm.protectJungle, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectJungle = it)) }
                                                AwgBoolChip(stringResource(Res.string.awg_hm_protect_snow), hm.protectSnow, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectSnow = it)) }
                                                AwgBoolChip(stringResource(Res.string.awg_hm_protect_desert), hm.protectDesert, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectDesert = it)) }
                                                AwgBoolChip(stringResource(Res.string.awg_hm_protect_dungeon), hm.protectDungeonTemple, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectDungeonTemple = it)) }
                                                AwgBoolChip(stringResource(Res.string.awg_hm_protect_modded), hm.protectModded, !isGenerating && isTmlServer) { activePreset = null; config = config.copy(hardmodeConfig = hm.copy(protectModded = it)) }
                                            }
                                        }
                                        Text(stringResource(Res.string.awg_hm_ores_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                        AwgNoticeBanner(isWarning = false, text = stringResource(Res.string.awg_hm_server_only_note))
                                    }
                                }
                            }
                        }
                    }
                    AwgWizardStep.MODS -> {
                        if (selectedServer != null) {
                            item {
                                AwgCard(title = null, subtitle = null) {
                                    AwgToggleRow(
                                        title = stringResource(Res.string.awg_inject_title),
                                        subtitle = stringResource(Res.string.awg_inject_subtitle),
                                        checked = injectModWorldGen,
                                        enabled = !isGenerating && bridgeBundled && tmlInstalled,
                                        onCheckedChange = { enabled ->
                                            injectToggleCustomized = true
                                            injectModWorldGen = enabled
                                            if (enabled) selectedTrack = AwgReleaseTrack.V1_6_1
                                        },
                                    )

                                    if (!bridgeBundled) {
                                        AwgNoticeBanner(
                                            isWarning = true,
                                            text = stringResource(Res.string.awg_bridge_not_bundled_local),
                                        )
                                    } else if (!tmlInstalled) {
                                        AwgNoticeBanner(
                                            isWarning = true,
                                            text = stringResource(Res.string.awg_install_tml_for_injection),
                                        )
                                    }

                                    if (injectModWorldGen && (config.size == AwgWorldSize.CUSTOM || config.shattered || config.biomes == AwgBiomeLayout.PATCHES)) {
                                        AwgNoticeBanner(
                                            isWarning = true,
                                            text = stringResource(Res.string.awg_compat_tip),
                                        )
                                    }

                                    if (injectModWorldGen) {
                                        OutlinedTextField(
                                            value = skipPassesText,
                                            onValueChange = { skipPassesText = it },
                                            label = { FitText(stringResource(Res.string.awg_skip_passes_label)) },
                                            placeholder = { FitText(stringResource(Res.string.awg_skip_passes_placeholder)) },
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
                                                            text = stringResource(Res.string.awg_missing_deps_local, depCheck.missingInstalled.joinToString(", ")),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        OutlinedButton(
                                                            onClick = { selectedModIds = selectedModIds + depCheck.missingInstalled },
                                                            enabled = !isGenerating,
                                                            shape = RoundedCornerShape(10.dp),
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        ) {
                                                            Text(stringResource(Res.string.awg_enable_all), style = MaterialTheme.typography.labelSmall)
                                                        }
                                                    }
                                                }
                                                if (depCheck.missingUnavailable.isNotEmpty()) {
                                                    Text(
                                                        text = stringResource(Res.string.awg_missing_deps_unavailable, depCheck.missingUnavailable.joinToString(", ")),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedTextField(
                                            value = modSearch,
                                            onValueChange = { modSearch = it },
                                            label = { FitText(stringResource(Res.string.awg_filter_mods)) },
                                            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                                            singleLine = true,
                                            enabled = !isGenerating,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedButton(
                                            onClick = { catalogRefreshTick++ },
                                            enabled = !isGenerating,
                                            shape = RoundedCornerShape(10.dp),
                                        ) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(Res.string.ios_refresh), modifier = Modifier.size(16.dp))
                                        }
                                    }

                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    selectedModIds = withContext(Dispatchers.IO) { modInjector.loadEnabledModIds(selectedServer) }
                                                }
                                            },
                                            enabled = !isGenerating,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        ) { Text(stringResource(Res.string.awg_server_current_mods), style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { selectedModIds = modCatalog.map { it.modName }.toSet() },
                                            enabled = !isGenerating && modCatalog.isNotEmpty(),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        ) { Text(stringResource(Res.string.awg_select_all_count, modCatalog.size), style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { selectedModIds = emptySet() },
                                            enabled = !isGenerating && selectedModIds.isNotEmpty(),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        ) { Text(stringResource(Res.string.console_clear), style = MaterialTheme.typography.labelSmall) }
                                    }

                                    if (modCatalog.isEmpty()) {
                                        Text(
                                            text = stringResource(Res.string.awg_no_tmod_files),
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
                                                    .heightIn(max = 260.dp)
                                                    .verticalScroll(rememberScrollState())
                                                    .padding(vertical = 4.dp),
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
                                                            .padding(horizontal = 8.dp, vertical = 4.dp),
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
                                                                add(if (item.inServerDir) stringResource(Res.string.awg_mod_source_server) else stringResource(Res.string.awg_mod_source_library))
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
                                stringResource(Res.string.awg_preset_shattered_isles).takeIf { config.shattered },
                                stringResource(Res.string.awg_chip_sunken).takeIf { config.sunken },
                                stringResource(Res.string.awg_chip_purity).takeIf { config.purity },
                                stringResource(Res.string.awg_preset_hardmode_start).takeIf { config.hardmode },
                                stringResource(Res.string.awg_chip_hardmode_loot).takeIf { config.hardmodeLoot },
                                stringResource(Res.string.awg_chip_double_trouble).takeIf { config.doubleTrouble },
                                stringResource(Res.string.awg_chip_avoidant_evil).takeIf { config.avoidantEvil },
                                stringResource(Res.string.awg_chip_trim_evil_tendrils).takeIf { config.trimEvilTendrils },
                                stringResource(Res.string.awg_chip_celebration).takeIf { config.celebration },
                                stringResource(Res.string.awg_chip_hive_queen).takeIf { config.hiveQueen },
                                stringResource(Res.string.awg_chip_for_the_worthy).takeIf { config.forTheWorthy },
                                stringResource(Res.string.awg_preset_ascent_underworld).takeIf { config.ascent },
                                stringResource(Res.string.awg_chip_dont_dig_up).takeIf { config.dontDigUp },
                                stringResource(Res.string.awg_chip_unpainted).takeIf { config.unpainted },
                            ) + if (effectiveTrack.supports145Options) {
                                listOfNotNull(
                                    stringResource(Res.string.awg_chip_both_evils).takeIf { config.bothEvils },
                                    stringResource(Res.string.awg_chip_all_ores).takeIf { config.allOres },
                                    stringResource(Res.string.awg_chip_jagged_rocks).takeIf { config.jaggedRocks },
                                    stringResource(Res.string.awg_preset_frozen_tundra).takeIf { config.tundra },
                                    stringResource(Res.string.awg_chip_glitched).takeIf { config.glitched },
                                    stringResource(Res.string.awg_chip_sonar).takeIf { config.sonar },
                                    stringResource(Res.string.awg_chip_the_constant).takeIf { config.theConstant },
                                    stringResource(Res.string.awg_chip_skyblock).takeIf { config.skyblock },
                                    stringResource(Res.string.awg_chip_vampirism).takeIf { config.vampirism },
                                )
                            } else {
                                emptyList()
                            }
                            val yes = stringResource(Res.string.awg_review_yes)
                            val no = stringResource(Res.string.awg_review_no)
                            AwgCard(title = stringResource(Res.string.awg_review_summary_title), subtitle = stringResource(Res.string.awg_step_review_subtitle)) {
                                AwgReviewSection(stringResource(Res.string.awg_card_target_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.TARGET }) {
                                    AwgReviewRow(stringResource(Res.string.awg_review_server), selectedServer?.name ?: stringResource(Res.string.awg_review_none))
                                    AwgReviewRow(stringResource(Res.string.awg_review_engine), effectiveTrack.shortLabel)
                                }
                                AwgReviewSection(stringResource(Res.string.awg_card_presets_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.PRESET }) {
                                    AwgReviewRow(stringResource(Res.string.awg_review_preset), activePreset?.let { stringResource(it.label) } ?: stringResource(Res.string.awg_review_preset_custom))
                                }
                                AwgReviewSection(stringResource(Res.string.awg_card_world_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.WORLD }) {
                                    AwgReviewRow(stringResource(Res.string.awg_world_name_label), config.worldName)
                                    AwgReviewRow(stringResource(Res.string.awg_seed_label), config.seed.ifBlank { stringResource(Res.string.awg_review_seed_random) })
                                    AwgReviewRow(
                                        stringResource(Res.string.awg_world_dimensions),
                                        if (config.size == AwgWorldSize.CUSTOM) stringResource(Res.string.awg_size_custom_dims, config.effectiveWidth, config.effectiveHeight) else stringResource(config.size.label),
                                    )
                                    AwgReviewRow(stringResource(Res.string.difficulty_label), stringResource(config.difficulty.label))
                                    AwgReviewRow(stringResource(Res.string.awg_world_evil), stringResource(config.evil.label))
                                    AwgReviewRow(stringResource(Res.string.awg_starter_home), if (config.home) yes else no)
                                }
                                AwgReviewSection(stringResource(Res.string.awg_card_variations_title), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.VARIATIONS }) {
                                    AwgReviewRow(stringResource(Res.string.awg_biome_layout), stringResource(config.biomes.label))
                                    AwgReviewRow(stringResource(Res.string.awg_spawn_location), stringResource(config.spawn.label))
                                    AwgReviewRow(stringResource(Res.string.awg_starter_equipment), stringResource(config.equipment.label))
                                    AwgReviewRow(stringResource(Res.string.awg_world_modifiers), modifierLabels.joinToString(", ").ifEmpty { stringResource(Res.string.awg_review_none) })
                                    if (config.hell.isCustom) {
                                        val hellDesc = "${config.hell.height}t (Y=${config.hell.effectiveStartY(config.effectiveHeight)}) · Lava ${String.format(Locale.US, "%.1f", config.hell.lavaLevel)}x" +
                                            if (config.hell.hellbridge) " · Hellbridge" else ""
                                        AwgReviewRow(stringResource(Res.string.awg_review_hell), hellDesc)
                                    }
                                    if (config.hardmodeConfig.isCustom) {
                                        val hmDesc = "${stringResource(config.hardmodeConfig.pattern.labelRes())} · ${String.format(Locale.US, "%.2f", config.hardmodeConfig.widthScale)}x · ${stringResource(config.hardmodeConfig.ores.labelRes())}"
                                        AwgReviewRow(stringResource(Res.string.awg_review_hardmode_gen), hmDesc)
                                    }
                                }
                                if (AwgWizardStep.MODS in steps) {
                                    AwgReviewSection(stringResource(Res.string.awg_review_mods), enabled = !isGenerating, onEdit = { currentStep = AwgWizardStep.MODS }) {
                                        AwgReviewRow(stringResource(Res.string.awg_review_mods), stringResource(Res.string.awg_review_mods_selected, selectedModIds.size))
                                        AwgReviewRow(stringResource(Res.string.awg_review_mods_inject), if (injectModWorldGen) yes else no)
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
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { showAdvancedMultipliers = !showAdvancedMultipliers },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(Res.string.awg_multipliers_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(stringResource(Res.string.awg_multipliers_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(if (showAdvancedMultipliers) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                                    }

                                    if (showAdvancedMultipliers) {
                                        AwgSliderRow(stringResource(Res.string.awg_ore_multiplier), config.ore, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.ore)}x", !isGenerating) {
                                            config = config.copy(ore = (it * 4f).toInt() / 4f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_life_crystals), config.lifeCrystals, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.lifeCrystals)}x", !isGenerating) {
                                            config = config.copy(lifeCrystals = (it * 4f).toInt() / 4f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_chests), config.chests, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.chests)}x", !isGenerating) {
                                            config = config.copy(chests = (it * 4f).toInt() / 4f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_traps), config.traps, 0f..20f, "${String.format(Locale.US, "%.1f", config.traps)}x", !isGenerating) {
                                            config = config.copy(traps = (it * 2f).toInt() / 2f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_surface_hills), config.surfaceAmplitude, 0.2f..3.0f, "${String.format(Locale.US, "%.2f", config.surfaceAmplitude)}x", !isGenerating) {
                                            config = config.copy(surfaceAmplitude = (it * 10f).toInt() / 10f)
                                        }
                                        AwgSliderRow(stringResource(Res.string.awg_meteorites), config.meteorites.toFloat(), 0f..10f, "${config.meteorites}", !isGenerating) {
                                            config = config.copy(meteorites = it.toInt())
                                        }
                                        OutlinedTextField(
                                            value = config.extraIniOverrides,
                                            onValueChange = { config = config.copy(extraIniOverrides = it) },
                                            label = { FitText(stringResource(Res.string.awg_extra_lines_label)) },
                                            placeholder = { Text("dungeonSize = 1.4\nlivingTrees = 2.0\ngems = 1.5") },
                                            enabled = !isGenerating,
                                            minLines = 3,
                                            maxLines = 6,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        OutlinedButton(
                                            onClick = { showIniPreview = !showIniPreview },
                                            shape = RoundedCornerShape(10.dp),
                                        ) {
                                            Icon(Icons.Outlined.Code, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (showIniPreview) stringResource(Res.string.awg_hide_ini_preview) else stringResource(Res.string.awg_inspect_ini))
                                        }
                                        if (showIniPreview) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            ) {
                                                Text(
                                                    text = config.renderIni(effectiveTrack, defaultAwgWorldName),
                                                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    lineHeight = 15.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            val willInject = isTmlServer && injectModWorldGen && selectedModIds.isNotEmpty()
                            AwgCard(
                                title = if (willInject) stringResource(Res.string.awg_generate_inject_title, selectedModIds.size) else stringResource(Res.string.awg_generate_import),
                                subtitle = if (willInject) {
                                    stringResource(Res.string.awg_generate_inject_subtitle)
                                } else {
                                    stringResource(Res.string.awg_generate_import_subtitle)
                                },
                            ) {
                                AwgToggleRow(
                                    title = stringResource(Res.string.awg_auto_backup),
                                    subtitle = stringResource(Res.string.awg_auto_backup_subtitle),
                                    checked = autoBackup,
                                    enabled = !isGenerating,
                                    onCheckedChange = { autoBackup = it },
                                )
                                AwgToggleRow(
                                    title = stringResource(Res.string.awg_map_preview_toggle),
                                    subtitle = stringResource(Res.string.awg_map_preview_toggle_subtitle),
                                    checked = config.generateMapPreview,
                                    enabled = !isGenerating,
                                    onCheckedChange = { config = config.copy(generateMapPreview = it) },
                                )

                                if (downloadProgress != null) {
                                    val (done, total) = downloadProgress!!
                                    if (total > 0L) {
                                        LinearProgressIndicator(
                                            progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }

                                statusText?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                }
                                errorText?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    val canRun = selectedServer != null && activeRunningServerId != selectedServer.id && !isInstalling
                                    Button(
                                        onClick = { triggerGenerate() },
                                        enabled = canRun && !isGenerating,
                                        modifier = Modifier.weight(1f).height(46.dp),
                                        shape = RoundedCornerShape(13.dp),
                                    ) {
                                        if (isGenerating) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Spacer(Modifier.width(8.dp))
                                            Text(if (willInject) stringResource(Res.string.awg_generating_injecting) else stringResource(Res.string.awg_generating), fontWeight = FontWeight.Bold)
                                        } else {
                                            Icon(Icons.Outlined.Terrain, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(if (willInject) stringResource(Res.string.awg_generate_inject_button) else stringResource(Res.string.awg_generate_import), fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    if (isGenerating) {
                                        OutlinedButton(
                                            onClick = { modInjector.cancelActiveInjection() },
                                            modifier = Modifier.height(46.dp),
                                            shape = RoundedCornerShape(13.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        ) {
                                            Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(Res.string.cancel))
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { triggerGenerate(overrideSeed = Random.nextInt(100_000, 999_999_999).toString()) },
                                            enabled = canRun,
                                            modifier = Modifier.height(46.dp),
                                            shape = RoundedCornerShape(13.dp),
                                        ) {
                                            Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(Res.string.awg_reroll_seed))
                                        }
                                    }
                                }

                                if (logLines.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Text(
                                            text = logLines.joinToString("\n"),
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 210.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (previewFile != null && previewFile!!.isFile) {
                            item {
                                AwgCard(
                                    title = stringResource(Res.string.awg_map_preview_title),
                                    subtitle = stringResource(Res.string.awg_map_preview_subtitle),
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { revealSpoilers = !revealSpoilers },
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Icon(if (revealSpoilers) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (revealSpoilers) stringResource(Res.string.awg_hide_map_preview) else stringResource(Res.string.awg_reveal_map_preview))
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    if (Desktop.isDesktopSupported()) {
                                                        Desktop.getDesktop().open(previewFile!!)
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Icon(Icons.Outlined.OpenInNew, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(Res.string.awg_open_png))
                                        }
                                    }

                                    if (revealSpoilers) {
                                        val bmp = previewBitmap
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = stringResource(Res.string.awg_map_preview_cd),
                                                contentScale = ContentScale.Fit,
                                                filterQuality = FilterQuality.None,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio((bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(1.5f, 4.0f))
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color.Black),
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier.fillMaxWidth().height(120.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (stepIndex > 0) {
                    OutlinedButton(
                        onClick = { goToStep(stepIndex - 1) },
                        enabled = !isGenerating && !isInstalling,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.back))
                    }
                }
                if (stepIndex < steps.lastIndex) {
                    Button(
                        onClick = { if (stepIsValid(activeStep)) goToStep(stepIndex + 1) },
                        enabled = stepIsValid(activeStep) && !isGenerating && !isInstalling,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.continue_label))
                    }
                }
            }
        }
    }
}

private enum class AwgWizardStep { TARGET, PRESET, WORLD, VARIATIONS, MODS, REVIEW }

@Composable
private fun AwgStepIndicator(stepIndex: Int, stepCount: Int, title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(Res.string.step_of, stepIndex + 1, stepCount), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(stepCount) { index ->
                Surface(
                    modifier = Modifier.weight(1f).height(4.dp),
                    shape = RoundedCornerShape(50),
                    color = if (index <= stepIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    content = {},
                )
            }
        }
    }
}

@Composable
private fun AwgReviewSection(title: String, enabled: Boolean, onEdit: () -> Unit, content: @Composable () -> Unit) {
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
                Text(stringResource(Res.string.edit))
            }
        }
        content()
    }
}

@Composable
private fun AwgReviewRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.4f),
        )
    }
}

@Composable
private fun AwgCard(
    title: String?,
    subtitle: String?,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null || subtitle != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    title?.let { Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            content()
        }
    }
}

@Composable
private fun AwgNoticeBanner(isWarning: Boolean, text: String) {
    val tint = if (isWarning) Color(0xFFEAB308) else MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun AwgBoolChip(label: String, selected: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    FilterChip(
        selected = selected,
        onClick = { onToggle(!selected) },
        enabled = enabled,
        label = { FitText(label) },
    )
}

@Composable
private fun AwgToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun AwgSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: String,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(display, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCreateAwgServerDialog(
    platform: DesktopAppPlatform,
    onDismiss: () -> Unit,
    onCreated: (ServerConfig) -> Unit,
) {
    val defaultName = stringResource(Res.string.awg_quick_default_world_name)
    var name by remember { mutableStateOf(defaultName) }
    var useTml by remember { mutableStateOf(true) }
    var vanillaVersion by remember { mutableStateOf("1.4.4.9") }
    var size by remember { mutableStateOf(AwgWorldSize.MEDIUM) }
    var diff by remember { mutableStateOf(AwgDifficulty.EXPERT) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = readableDialogContainerColor(),
        title = { Text(stringResource(Res.string.awg_new_server_profile), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { FitText(stringResource(Res.string.awg_server_world_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(Res.string.awg_server_software), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = useTml, onClick = { useTml = true }, label = { FitText("tModLoader (1.4.4.9)") })
                    FilterChip(selected = !useTml && vanillaVersion == "1.4.4.9", onClick = { useTml = false; vanillaVersion = "1.4.4.9" }, label = { FitText("Terraria 1.4.4.9") })
                    FilterChip(selected = !useTml && vanillaVersion == "1.4.5", onClick = { useTml = false; vanillaVersion = "1.4.5" }, label = { FitText("Terraria 1.4.5") })
                }
                if (useTml) {
                    AwgNoticeBanner(isWarning = true, text = stringResource(Res.string.awg_tml_vanilla_world_notice_upcoming))
                }
                Text(stringResource(Res.string.files_details_size), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(AwgWorldSize.SMALL, AwgWorldSize.MEDIUM, AwgWorldSize.LARGE).forEach { sz ->
                        FilterChip(selected = size == sz, onClick = { size = sz }, label = { FitText(stringResource(when (sz) { AwgWorldSize.SMALL -> Res.string.world_size_small; AwgWorldSize.LARGE -> Res.string.world_size_large; else -> Res.string.world_size_medium })) })
                    }
                }
                Text(stringResource(Res.string.difficulty_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AwgDifficulty.entries.forEach { d ->
                        FilterChip(selected = diff == d, onClick = { diff = d }, label = { FitText(stringResource(d.label)) })
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanName = name.trim().ifBlank { defaultName }
                val software = if (useTml) {
                    ServerSoftware.TMODLOADER
                } else {
                    ServerSoftware.entries.firstOrNull { it != ServerSoftware.TMODLOADER } ?: ServerSoftware.TMODLOADER
                }
                val domainSize = WorldSize.entries.firstOrNull { it.name.equals(size.name, true) } ?: WorldSize.LARGE
                val domainDiff = WorldDifficulty.entries.firstOrNull {
                    it.name.equals(diff.name, true) || (diff == AwgDifficulty.CLASSIC && it.name.equals("NORMAL", true))
                } ?: WorldDifficulty.EXPERT

                val server = ServerConfig(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    software = software,
                    version = if (useTml) "tModLoader" else vanillaVersion,
                    world = WorldSettings(
                        worldName = cleanName,
                        worldSize = domainSize,
                        difficulty = domainDiff,
                        seed = "",
                        maxPlayers = 8,
                        port = 7777,
                    ),
                    createdAt = System.currentTimeMillis(),
                    memoryLimitMb = null,
                    publicIp = PublicIpConfig(enabled = false, remotePort = 7777),
                )
                val saveErr = platform.saveServer(server)
                if (saveErr != null) {
                    error = saveErr
                } else {
                    onCreated(server)
                }
            }) {
                Text(stringResource(Res.string.nav_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
