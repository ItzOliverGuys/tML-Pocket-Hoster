package com.tml.pockethoster.ui.screens

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tml.pockethoster.awg.AndroidAwgAetherStyle
import com.tml.pockethoster.awg.AndroidAwgBiomeLayout
import com.tml.pockethoster.awg.AndroidAwgConfig
import com.tml.pockethoster.awg.AndroidAwgDifficulty
import com.tml.pockethoster.awg.AndroidAwgEquipment
import com.tml.pockethoster.awg.AndroidAwgEvil
import com.tml.pockethoster.awg.AndroidAwgPreset
import com.tml.pockethoster.awg.AndroidAwgResult
import com.tml.pockethoster.awg.AndroidAwgRunner
import com.tml.pockethoster.awg.AndroidAwgSpawn
import com.tml.pockethoster.awg.AndroidAwgTrack
import com.tml.pockethoster.awg.AndroidAwgWorldSize
import com.tml.pockethoster.awg.AndroidAwgWorldMarker
import com.tml.pockethoster.R
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import com.tml.pockethoster.ui.components.FitText
import java.io.File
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
    val scope = rememberCoroutineScope()

    var selectedServerId by remember(servers) { mutableStateOf(servers.firstOrNull()?.id) }
    LaunchedEffect(servers) {
        if (selectedServerId == null || servers.none { it.id == selectedServerId }) {
            selectedServerId = servers.firstOrNull()?.id
        }
    }
    val selectedServer = servers.firstOrNull { it.id == selectedServerId }
    val recommendedTrack = selectedServer?.let { AndroidAwgTrack.recommendedFor(it) } ?: AndroidAwgTrack.V1_6_1

    var selectedTrack by remember(selectedServerId) { mutableStateOf(recommendedTrack) }
    var config by remember(selectedServerId) {
        mutableStateOf(selectedServer?.let { AndroidAwgConfig.fromServer(it) } ?: AndroidAwgConfig())
    }
    var customWidthText by remember(selectedServerId) { mutableStateOf(config.customWidth.toString()) }
    var customHeightText by remember(selectedServerId) { mutableStateOf(config.customHeight.toString()) }
    var activePreset by remember(selectedServerId) { mutableStateOf<AndroidAwgPreset?>(AndroidAwgPreset.BALANCED) }
    var autoBackup by remember { mutableStateOf(true) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showIniPreview by remember { mutableStateOf(false) }

    val binaryReady = remember(selectedTrack) { runner.isBinaryAvailable(selectedTrack) }
    var isGenerating by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val logLines = remember { mutableStateListOf<String>() }

    var previewFile by remember(selectedServerId) {
        mutableStateOf(selectedServerId?.let { runner.previewFileFor(it) })
    }
    var previewRevision by remember { mutableIntStateOf(0) }
    var selectedHasAwgWorld by remember(selectedServerId) { mutableStateOf(false) }
    LaunchedEffect(selectedServer, previewRevision) {
        val srv = selectedServer
        selectedHasAwgWorld = srv != null && withContext(Dispatchers.IO) { AndroidAwgWorldMarker.isAwgWorld(context, srv) }
    }
    var revealSpoilers by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(previewFile, previewRevision, revealSpoilers) {
        val file = previewFile
        if (!revealSpoilers || file == null || !file.isFile) {
            previewBitmap = null
            return@LaunchedEffect
        }
        previewBitmap = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }

    fun triggerGenerate(overrideSeed: String? = null) {
        val srv = selectedServer ?: return
        if (isGenerating) return
        if (activeRunningServerId == srv.id) {
            errorText = "Stop \"${srv.name}\" before replacing its world file."
            return
        }
        val runCfg = if (overrideSeed != null) {
            config = config.copy(seed = overrideSeed)
            config
        } else {
            config
        }
        isGenerating = true
        errorText = null
        statusText = "Running Terra AWG ${selectedTrack.tag}…"
        logLines.clear()

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runner.generateAndImport(
                    server = srv,
                    track = selectedTrack,
                    config = runCfg,
                    autoBackupExisting = autoBackup,
                    onStatus = { msg -> scope.launch { statusText = msg } },
                    onLogLine = { line ->
                        scope.launch {
                            logLines.add(line)
                            if (logLines.size > 140) logLines.removeAt(0)
                        }
                    },
                )
            }
            isGenerating = false
            when (result) {
                is AndroidAwgResult.Success -> {
                    val backupNote = if (result.backupCreated) " · old world backed up" else ""
                    statusText = "Ready: ${result.worldFile.name} (${AndroidAwgRunner.formatMb(result.worldSizeBytes)}) in ${String.format(Locale.US, "%.1fs", result.elapsedMs / 1000.0)}$backupNote"
                    previewFile = result.previewPngFile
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

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        FitText("Terra AWG World Studio", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Native Android alternative worldgen", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (isGenerating) runner.cancelActive()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Engine Track & Native Binary Status
            item {
                MobileAwgCard("Engine Version", "Match v1.6.1 for 1.4.4.9 / tModLoader, or v2.2.0 for Terraria 1.4.5") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AndroidAwgTrack.entries.forEach { track ->
                            FilterChip(
                                selected = selectedTrack == track,
                                onClick = { selectedTrack = track },
                                enabled = !isGenerating,
                                label = { FitText(track.shortLabel) },
                            )
                        }
                    }
                    if (binaryReady) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("Native binary bundled (${selectedTrack.libName})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    } else {
                        MobileAwgNotice(
                            isWarning = true,
                            text = "${selectedTrack.libName} is missing in this APK. Install a CI-built release APK to run Terra AWG natively on Android.",
                        )
                    }
                }
            }

            // 2. Target Server
            item {
                MobileAwgCard("Target Server", "Choose which server receives the generated .wld") {
                    if (servers.isEmpty()) {
                        Text(
                            text = "Create a server on the Home tab first so Terra AWG has a Worlds folder to import into.",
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
                                val label = "${srv.name} · ${if (srv.software == ServerSoftware.TMODLOADER) "tML" else (srv.version ?: "Terraria")}${if (hasWld) " (has .wld)" else ""}"
                                FilterChip(
                                    selected = srv.id == selectedServerId,
                                    onClick = { selectedServerId = srv.id },
                                    enabled = !isGenerating,
                                    label = { FitText(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                        if (selectedServer != null) {
                            if (selectedTrack != recommendedTrack) {
                                MobileAwgNotice(
                                    isWarning = true,
                                    text = "Version mismatch: recommended track for ${selectedServer.name} is ${recommendedTrack.shortLabel}.",
                                )
                            }
                            if (selectedServer.software == ServerSoftware.TMODLOADER) {
                                // Terra AWG only runs vanilla worldgen, so tModLoader users get a heads-up (never shown for vanilla Terraria).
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
                                    text = "${selectedServer.name} is currently running. Stop it before replacing its world.",
                                )
                            }
                        }
                    }
                }
            }

            // 3. Presets
            item {
                MobileAwgCard("Presets", "16 curated styles including Bridges, Buried, Downfall, Microcosm, Mountaineer & Webbed") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AndroidAwgPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = activePreset == preset,
                                onClick = {
                                    activePreset = preset
                                    val next = config.withPreset(preset, selectedTrack)
                                    config = next
                                    customWidthText = next.customWidth.toString()
                                    customHeightText = next.customHeight.toString()
                                },
                                enabled = !isGenerating,
                                leadingIcon = if (preset.v2Highlight) {
                                    { Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(14.dp)) }
                                } else null,
                                label = { FitText(preset.label) },
                            )
                        }
                    }
                    activePreset?.let {
                        Text(it.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // 4. World Setup
            item {
                MobileAwgCard("World Setup", "Name, seed, size, difficulty, evil & starter home") {
                    OutlinedTextField(
                        value = config.worldName,
                        onValueChange = { config = config.copy(worldName = it) },
                        label = { FitText("World Name") },
                        singleLine = true,
                        enabled = !isGenerating,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.seed,
                        onValueChange = { config = config.copy(seed = it) },
                        label = { FitText("Seed (blank = RANDOM)") },
                        singleLine = true,
                        enabled = !isGenerating,
                        trailingIcon = {
                            IconButton(
                                onClick = { config = config.copy(seed = Random.nextInt(100_000, 999_999_999).toString()) },
                                enabled = !isGenerating,
                            ) {
                                Icon(Icons.Outlined.Casino, contentDescription = "Random Seed")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text("World Size", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AndroidAwgWorldSize.entries.forEach { sz ->
                            FilterChip(
                                selected = config.size == sz,
                                onClick = { activePreset = null; config = config.copy(size = sz) },
                                enabled = !isGenerating,
                                label = { FitText(sz.label) },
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
                                label = { FitText("Width") },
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
                                label = { FitText("Height") },
                                singleLine = true,
                                enabled = !isGenerating,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Text("Difficulty", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AndroidAwgDifficulty.entries.forEach { d ->
                            FilterChip(selected = config.difficulty == d, onClick = { config = config.copy(difficulty = d) }, enabled = !isGenerating, label = { FitText(d.label) })
                        }
                    }

                    Text("World Evil", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AndroidAwgEvil.entries.forEach { ev ->
                            FilterChip(selected = config.evil == ev, onClick = { config = config.copy(evil = ev) }, enabled = !isGenerating, label = { FitText(ev.label) })
                        }
                    }

                    MobileAwgToggle("Starter Home at Spawn", "Build a starter base at spawn", config.home, !isGenerating) {
                        config = config.copy(home = it)
                    }
                }
            }

            // 5. Variations & Secret Seeds
            item {
                MobileAwgCard("Variations & Secret Seeds", "Mix biome layouts, spawn rules, modifiers & secret seeds") {
                    Text("Biome Layout", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AndroidAwgBiomeLayout.entries.forEach { b ->
                            FilterChip(selected = config.biomes == b, onClick = { activePreset = null; config = config.copy(biomes = b) }, enabled = !isGenerating, label = { FitText(b.label) })
                        }
                    }
                    Text("Spawn Location", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AndroidAwgSpawn.entries.forEach { sp ->
                            FilterChip(selected = config.spawn == sp, onClick = { activePreset = null; config = config.copy(spawn = sp) }, enabled = !isGenerating, label = { FitText(sp.label) })
                        }
                    }
                    Text("Starter Equipment", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AndroidAwgEquipment.entries.forEach { eq ->
                            FilterChip(selected = config.equipment == eq, onClick = { activePreset = null; config = config.copy(equipment = eq) }, enabled = !isGenerating, label = { FitText(eq.label) })
                        }
                    }
                    Text("Modifiers & Secret Seeds", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MobileAwgChip("Shattered", config.shattered, !isGenerating) { activePreset = null; config = config.copy(shattered = it) }
                        MobileAwgChip("Sunken", config.sunken, !isGenerating) { activePreset = null; config = config.copy(sunken = it) }
                        MobileAwgChip("Purity", config.purity, !isGenerating) { activePreset = null; config = config.copy(purity = it) }
                        MobileAwgChip("Hardmode", config.hardmode, !isGenerating) { activePreset = null; config = config.copy(hardmode = it) }
                        MobileAwgChip("Hardmode Loot", config.hardmodeLoot, !isGenerating) { activePreset = null; config = config.copy(hardmodeLoot = it) }
                        MobileAwgChip("Double Trouble", config.doubleTrouble, !isGenerating) { activePreset = null; config = config.copy(doubleTrouble = it) }
                        MobileAwgChip("Avoidant Evil", config.avoidantEvil, !isGenerating) { activePreset = null; config = config.copy(avoidantEvil = it) }
                        MobileAwgChip("Trim Evil Tendrils", config.trimEvilTendrils, !isGenerating) { activePreset = null; config = config.copy(trimEvilTendrils = it) }
                        MobileAwgChip("Celebrationmk10", config.celebration, !isGenerating) { activePreset = null; config = config.copy(celebration = it) }
                        MobileAwgChip("Hive Queen", config.hiveQueen, !isGenerating) { activePreset = null; config = config.copy(hiveQueen = it) }
                        MobileAwgChip("For the Worthy", config.forTheWorthy, !isGenerating) { activePreset = null; config = config.copy(forTheWorthy = it) }
                        MobileAwgChip("Ascent", config.ascent, !isGenerating) { activePreset = null; config = config.copy(ascent = it) }
                        MobileAwgChip("Don't Dig Up", config.dontDigUp, !isGenerating) { activePreset = null; config = config.copy(dontDigUp = it) }
                    }
                    if (selectedTrack.supports145Options) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        Text("Terraria 1.4.5 Options (v2.2.0)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MobileAwgChip("Both Evils", config.bothEvils, !isGenerating) { activePreset = null; config = config.copy(bothEvils = it) }
                            MobileAwgChip("All Ores", config.allOres, !isGenerating) { activePreset = null; config = config.copy(allOres = it) }
                            MobileAwgChip("Jagged Rocks", config.jaggedRocks, !isGenerating) { activePreset = null; config = config.copy(jaggedRocks = it) }
                            MobileAwgChip("Frozen Tundra", config.tundra, !isGenerating) { activePreset = null; config = config.copy(tundra = it) }
                            MobileAwgChip("Glitched", config.glitched, !isGenerating) { activePreset = null; config = config.copy(glitched = it) }
                            MobileAwgChip("Sonar", config.sonar, !isGenerating) { activePreset = null; config = config.copy(sonar = it) }
                            MobileAwgChip("The Constant", config.theConstant, !isGenerating) { activePreset = null; config = config.copy(theConstant = it) }
                            MobileAwgChip("Skyblock", config.skyblock, !isGenerating) { activePreset = null; config = config.copy(skyblock = it) }
                            MobileAwgChip("Vampirism", config.vampirism, !isGenerating) { activePreset = null; config = config.copy(vampirism = it) }
                        }
                        Text("Aether Layout", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AndroidAwgAetherStyle.entries.forEach { ae ->
                                FilterChip(selected = config.aether == ae, onClick = { config = config.copy(aether = ae) }, enabled = !isGenerating, label = { FitText(ae.label) })
                            }
                        }
                        MobileAwgSlider("Loot Randomizer", config.lootRandomizer, 0f..4f, String.format(Locale.US, "%.1f", config.lootRandomizer), !isGenerating) {
                            config = config.copy(lootRandomizer = (it * 2f).toInt() / 2f)
                        }
                        MobileAwgSlider("Teleporters", config.teleporters.toFloat(), 0f..40f, "${config.teleporters}", !isGenerating) {
                            config = config.copy(teleporters = it.toInt())
                        }
                    }
                }
            }

            // 6. Collapsible Multipliers & Raw INI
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
                                Text("Multipliers & Raw INI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Ore, crystals, chests, traps, surface height & custom keys", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                        }
                        if (showAdvanced) {
                            MobileAwgSlider("Ore", config.ore, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.ore)}x", !isGenerating) {
                                config = config.copy(ore = (it * 4f).toInt() / 4f)
                            }
                            MobileAwgSlider("Life Crystals", config.lifeCrystals, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.lifeCrystals)}x", !isGenerating) {
                                config = config.copy(lifeCrystals = (it * 4f).toInt() / 4f)
                            }
                            MobileAwgSlider("Chests", config.chests, 0.25f..3f, "${String.format(Locale.US, "%.2f", config.chests)}x", !isGenerating) {
                                config = config.copy(chests = (it * 4f).toInt() / 4f)
                            }
                            MobileAwgSlider("Traps (>15 = No Traps)", config.traps, 0f..20f, "${String.format(Locale.US, "%.1f", config.traps)}x", !isGenerating) {
                                config = config.copy(traps = (it * 2f).toInt() / 2f)
                            }
                            MobileAwgSlider("Surface Hills", config.surfaceAmplitude, 0.2f..3f, "${String.format(Locale.US, "%.2f", config.surfaceAmplitude)}x", !isGenerating) {
                                config = config.copy(surfaceAmplitude = (it * 10f).toInt() / 10f)
                            }
                            OutlinedTextField(
                                value = config.extraIniOverrides,
                                onValueChange = { config = config.copy(extraIniOverrides = it) },
                                label = { FitText("Extra [variation] key = value lines") },
                                enabled = !isGenerating,
                                minLines = 2,
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(onClick = { showIniPreview = !showIniPreview }, shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Outlined.Code, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (showIniPreview) "Hide INI Preview" else "Inspect terra-awg.ini")
                            }
                            if (showIniPreview) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Text(
                                        text = config.renderIni(selectedTrack),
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

            // 7. Generate Action + Live Log
            item {
                MobileAwgCard("Generate & Import", "Runs Terra AWG natively on your phone and imports directly into SaveData/Worlds/") {
                    MobileAwgToggle("Auto-backup existing world", "Saves a snapshot ZIP before overwriting", autoBackup, !isGenerating) { autoBackup = it }
                    MobileAwgToggle("Generate Map Preview PNG", "Hidden behind spoiler guard until revealed", config.generateMapPreview, !isGenerating) {
                        config = config.copy(generateMapPreview = it)
                    }

                    statusText?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
                    errorText?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error) }

                    val canRun = binaryReady && selectedServer != null && activeRunningServerId != selectedServer.id
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { triggerGenerate() },
                            enabled = canRun && !isGenerating,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(13.dp),
                        ) {
                            if (isGenerating) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Generating…", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Outlined.Terrain, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Generate World", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (isGenerating) {
                            OutlinedButton(
                                onClick = { runner.cancelActive() },
                                modifier = Modifier.height(46.dp),
                                shape = RoundedCornerShape(13.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(18.dp))
                            }
                        } else {
                            OutlinedButton(
                                onClick = { triggerGenerate(overrideSeed = Random.nextInt(100_000, 999_999_999).toString()) },
                                enabled = canRun,
                                modifier = Modifier.height(46.dp),
                                shape = RoundedCornerShape(13.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Re-Roll")
                            }
                        }
                    }

                    if (logLines.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = logLines.joinToString("\n"),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp, max = 160.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                            )
                        }
                    }
                }
            }

            // 8. Spoiler-Guarded Map Preview
            if (previewFile != null && previewFile!!.isFile) {
                item {
                    MobileAwgCard("World Map Preview", "Hidden by default to avoid spoilers") {
                        OutlinedButton(onClick = { revealSpoilers = !revealSpoilers }, shape = RoundedCornerShape(12.dp)) {
                            Icon(if (revealSpoilers) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (revealSpoilers) "Hide Map Preview" else "Reveal Map Preview (Spoilers)")
                        }
                        if (revealSpoilers) {
                            val bmp = previewBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "Terra AWG map preview",
                                    contentScale = ContentScale.Fit,
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio((bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(1.5f, 4.0f))
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.Black),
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

@Composable
private fun MobileAwgCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
