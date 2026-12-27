package com.tml.pockethoster.awg

import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.WorldDifficulty
import com.tml.pockethoster.domain.WorldSize
import java.util.Locale

enum class AndroidAwgTrack(
    val version: String,
    val tag: String,
    val libName: String,
    val shortLabel: String,
    val supports145Options: Boolean,
) {
    V1_6_1(
        version = "1.6.1",
        tag = "v1.6.1",
        libName = "libterra_awg_161.so",
        shortLabel = "v1.6.1 (1.4.4.9 / tML)",
        supports145Options = false,
    ),
    V2_2_0(
        version = "2.2.0",
        tag = "v2.2.0",
        libName = "libterra_awg_220.so",
        shortLabel = "v2.2.0 (1.4.5)",
        supports145Options = true,
    );

    companion object {
        fun recommendedFor(server: ServerConfig): AndroidAwgTrack {
            if (server.software == ServerSoftware.TMODLOADER) return V1_6_1
            val v = server.version.orEmpty().trim()
            return if (v.startsWith("1.4.5") || v.startsWith("1.5")) V2_2_0 else V1_6_1
        }
    }
}

enum class AndroidAwgWorldSize(val label: String, val width: Int, val height: Int) {
    SMALL("Small (4200 × 1200)", 4200, 1200),
    MEDIUM("Medium (6400 × 1800)", 6400, 1800),
    LARGE("Large (8400 × 2400)", 8400, 2400),
    CUSTOM("Custom (W × H)", 6400, 1800);

    companion object {
        const val MIN_CUSTOM_WIDTH = 1200
        const val MAX_CUSTOM_WIDTH = 12000
        const val MIN_CUSTOM_HEIGHT = 550
        const val MAX_CUSTOM_HEIGHT = 3600

        fun fromServerSize(size: WorldSize): AndroidAwgWorldSize = when (size.name.uppercase(Locale.ROOT)) {
            "SMALL" -> SMALL
            "LARGE" -> LARGE
            else -> MEDIUM
        }
    }
}

enum class AndroidAwgDifficulty(val label: String, val iniValue: String) {
    JOURNEY("Journey", "journey"),
    CLASSIC("Classic", "classic"),
    EXPERT("Expert", "expert"),
    MASTER("Master", "master");

    companion object {
        fun fromServerDifficulty(difficulty: WorldDifficulty): AndroidAwgDifficulty =
            when (difficulty.name.uppercase(Locale.ROOT)) {
                "JOURNEY" -> JOURNEY
                "EXPERT" -> EXPERT
                "MASTER" -> MASTER
                else -> CLASSIC
            }
    }
}

enum class AndroidAwgEvil(val label: String, val iniValue: String) {
    RANDOM("Random", "RANDOM"),
    CORRUPTION("Corruption", "corruption"),
    CRIMSON("Crimson", "crimson"),
}

enum class AndroidAwgEquipment(val label: String, val iniValue: String) {
    NONE("None", "none"),
    IRON("Iron", "iron"),
    PLATINUM("Platinum", "platinum"),
    HELLSTONE("Hellstone", "hellstone"),
    MYTHRIL("Mythril", "mythril"),
}

enum class AndroidAwgSpawn(val label: String, val iniValue: String) {
    NORMAL("Normal", "normal"),
    SURFACE("Surface", "surface"),
    ASHEN("Ashen Fields", "ashen"),
    CLOUD("Sky Cloud", "cloud"),
    OCEAN("Ocean", "ocean"),
    CAVERN("Cavern", "cavern"),
    UNDERWORLD("Underworld", "underworld"),
}

enum class AndroidAwgBiomeLayout(val label: String, val iniValue: String) {
    COLUMNS("Columns", "columns"),
    LAYERS("Layers", "layers"),
    PATCHES("Patches", "patches"),
}

enum class AndroidAwgAetherStyle(val label: String, val iniValue: String) {
    RANDOM("Random", "RANDOM"),
    RIFT("Rift", "rift"),
    CRYSTALLINE("Crystalline", "crystalline"),
    GROVE("Grove", "grove"),
}

enum class AndroidAwgPreset(
    val label: String,
    val summary: String,
    val v2Highlight: Boolean = false,
) {
    BALANCED("Balanced AWG", "Fresh networked caves, colliding biomes, and reworked structures."),
    SHATTERED_ISLES("Shattered Isles", "Floating island archipelago with extra sky clouds and asteroids."),
    SUNKEN_WORLD("Sunken World", "Flooded surface oceans with a starter home at spawn."),
    HARDMODE_START("Hardmode Start", "Begin in Hardmode with rebalanced chests and Hellstone starter gear."),
    DOUBLE_TROUBLE("Double Trouble", "Both evil biomes and all ore tiers (Drunk World), with tidy evil boundaries."),
    PURE_SANCTUARY("Pure Sanctuary", "Non-spreading biomes only with a starter home and generous crystals."),
    BIOME_PATCHES("Biome Patches", "Organic patch-based biome mosaic instead of vertical columns."),
    ASCENT_UNDERWORLD("Ascent", "Underworld spawn progression without full Remix rules."),
    BRIDGES("Bridges", "Shattered floating islands stitched together by short minecart bridge spans."),
    BURIED("Buried", "Cavern spawn beneath a flooded surface, rich in glowing moss, mushrooms, pots, and rails."),
    DOWNFALL("Downfall", "Sky-cloud spawn above a shattered, double-evil, meteor-scarred world."),
    MICROCOSM("Microcosm", "Compact 1270 × 580 mini-world packed with boosted ore, chests, crystals, and trees."),
    MOUNTAINEER("Mountaineer", "Ocean spawn facing towering jagged peaks across sweeping biome patches.", v2Highlight = true),
    WEBBED("Webbed", "Dense oversized spider nests and heavy cobwebs throughout the underground.", v2Highlight = true),
    FROZEN_TUNDRA("Frozen Tundra", "Frozen themed world (v2.2.0 Tundra mode; expanded Snow on v1.6.1).", v2Highlight = true),
    CHAOS_RANDOMIZER("Chaos Error", "Jagged chasms, Glitched seed, scrambled loot, and teleporter network (v2.2.0).", v2Highlight = true),
}

data class AndroidAwgConfig(
    val worldName: String = "Terra AWG World",
    val seed: String = "",
    val size: AndroidAwgWorldSize = AndroidAwgWorldSize.MEDIUM,
    val customWidth: Int = 6400,
    val customHeight: Int = 1800,
    val difficulty: AndroidAwgDifficulty = AndroidAwgDifficulty.EXPERT,
    val evil: AndroidAwgEvil = AndroidAwgEvil.RANDOM,
    val home: Boolean = false,
    val equipment: AndroidAwgEquipment = AndroidAwgEquipment.NONE,
    val spawn: AndroidAwgSpawn = AndroidAwgSpawn.NORMAL,
    val unpainted: Boolean = false,
    val fadedMemories: Float = 0.0f,
    val doubleTrouble: Boolean = false,
    val shattered: Boolean = false,
    val sunken: Boolean = false,
    val purity: Boolean = false,
    val hardmode: Boolean = false,
    val hardmodeLoot: Boolean = false,
    val biomes: AndroidAwgBiomeLayout = AndroidAwgBiomeLayout.COLUMNS,
    val patchesSize: Float = 1.0f,
    val celebration: Boolean = false,
    val hiveQueen: Boolean = false,
    val forTheWorthy: Boolean = false,
    val ascent: Boolean = false,
    val dontDigUp: Boolean = false,
    val meteorites: Int = 0,
    val trimEvilTendrils: Boolean = false,
    val avoidantEvil: Boolean = false,
    val ore: Float = 1.0f,
    val lifeCrystals: Float = 1.0f,
    val manaCrystals: Float = 1.0f,
    val pots: Float = 1.0f,
    val chests: Float = 1.0f,
    val traps: Float = 1.0f,
    val trees: Float = 1.0f,
    val clouds: Float = 1.0f,
    val asteroids: Float = 1.0f,
    val minecartTracks: Float = 1.0f,
    val minecartLength: Float = 1.0f,
    val aetherSize: Float = 1.0f,
    val evilSize: Float = 1.0f,
    val oceanSize: Float = 1.0f,
    val graniteFreq: Float = 1.0f,
    val glowingMushroomFreq: Float = 1.0f,
    val glowingMushroomSize: Float = 1.0f,
    val spiderNestFreq: Float = 1.0f,
    val spiderNestSize: Float = 1.0f,
    val glowingMossFreq: Float = 1.0f,
    val glowingMossSize: Float = 1.0f,
    val snowSize: Float = 1.0f,
    val surfaceAmplitude: Float = 1.0f,
    val sonar: Boolean = false,
    val bothEvils: Boolean = false,
    val allOres: Boolean = false,
    val jaggedRocks: Boolean = false,
    val tundra: Boolean = false,
    val glitched: Boolean = false,
    val lootRandomizer: Float = 0.0f,
    val teleporters: Int = 0,
    val aether: AndroidAwgAetherStyle = AndroidAwgAetherStyle.RANDOM,
    val lakeSize: Float = 1.0f,
    val cobwebs: Float = 1.0f,
    val theConstant: Boolean = false,
    val skyblock: Boolean = false,
    val endlessRain: Boolean = false,
    val endlessHalloween: Boolean = false,
    val vampirism: Boolean = false,
    val extraIniOverrides: String = "",
    val generateMapPreview: Boolean = true,
) {
    val effectiveWidth: Int
        get() = if (size == AndroidAwgWorldSize.CUSTOM) {
            customWidth.coerceIn(AndroidAwgWorldSize.MIN_CUSTOM_WIDTH, AndroidAwgWorldSize.MAX_CUSTOM_WIDTH)
        } else {
            size.width
        }

    val effectiveHeight: Int
        get() = if (size == AndroidAwgWorldSize.CUSTOM) {
            customHeight.coerceIn(AndroidAwgWorldSize.MIN_CUSTOM_HEIGHT, AndroidAwgWorldSize.MAX_CUSTOM_HEIGHT)
        } else {
            size.height
        }

    val dimensionLabel: String
        get() = if (size == AndroidAwgWorldSize.CUSTOM) "Custom ($effectiveWidth × $effectiveHeight)" else size.label

    fun withPreset(preset: AndroidAwgPreset, track: AndroidAwgTrack): AndroidAwgConfig {
        val clean = AndroidAwgConfig(
            worldName = worldName,
            seed = seed,
            size = if (size == AndroidAwgWorldSize.CUSTOM && customWidth == 1270 && customHeight == 580 && preset != AndroidAwgPreset.MICROCOSM) {
                AndroidAwgWorldSize.MEDIUM
            } else {
                size
            },
            customWidth = customWidth,
            customHeight = customHeight,
            difficulty = difficulty,
            evil = evil,
            generateMapPreview = generateMapPreview,
        )
        return when (preset) {
            AndroidAwgPreset.BALANCED -> clean
            AndroidAwgPreset.SHATTERED_ISLES -> clean.copy(home = true, shattered = true, clouds = 1.5f, asteroids = 1.6f)
            AndroidAwgPreset.SUNKEN_WORLD -> clean.copy(home = true, sunken = true, oceanSize = 1.5f)
            AndroidAwgPreset.HARDMODE_START -> clean.copy(home = true, equipment = AndroidAwgEquipment.HELLSTONE, hardmode = true, hardmodeLoot = true)
            AndroidAwgPreset.DOUBLE_TROUBLE -> clean.copy(doubleTrouble = true, bothEvils = true, allOres = true, trimEvilTendrils = true, avoidantEvil = true)
            AndroidAwgPreset.PURE_SANCTUARY -> clean.copy(home = true, purity = true, lifeCrystals = 1.3f, chests = 1.25f)
            AndroidAwgPreset.BIOME_PATCHES -> clean.copy(biomes = AndroidAwgBiomeLayout.PATCHES, avoidantEvil = true)
            AndroidAwgPreset.ASCENT_UNDERWORLD -> clean.copy(home = true, ascent = true)
            AndroidAwgPreset.BRIDGES -> clean.copy(shattered = true, minecartTracks = 8.5f, minecartLength = 0.3f)
            AndroidAwgPreset.BURIED -> clean.copy(
                spawn = AndroidAwgSpawn.CAVERN,
                sunken = true,
                manaCrystals = 2.1f,
                pots = 2.5f,
                chests = 1.1f,
                minecartTracks = 1.8f,
                glowingMushroomFreq = 3.0f,
                glowingMushroomSize = 0.78f,
                glowingMossFreq = 9.0f,
                glowingMossSize = 0.89f,
                endlessRain = true,
            )
            AndroidAwgPreset.DOWNFALL -> clean.copy(
                spawn = AndroidAwgSpawn.CLOUD,
                fadedMemories = 0.05f,
                bothEvils = true,
                doubleTrouble = !track.supports145Options,
                shattered = true,
                meteorites = 5,
                clouds = 1.9f,
                evilSize = 1.94f,
                graniteFreq = 2.5f,
                glowingMushroomFreq = 2.5f,
            )
            AndroidAwgPreset.MICROCOSM -> clean.copy(
                size = AndroidAwgWorldSize.CUSTOM,
                customWidth = 1270,
                customHeight = 580,
                aetherSize = 1.1f,
                ore = 2.0f,
                lifeCrystals = 1.8f,
                manaCrystals = 0.7f,
                chests = 1.8f,
                trees = 2.0f,
                clouds = 1.7f,
                glowingMushroomSize = 1.1f,
            )
            AndroidAwgPreset.MOUNTAINEER -> clean.copy(
                spawn = AndroidAwgSpawn.OCEAN,
                jaggedRocks = true,
                biomes = AndroidAwgBiomeLayout.PATCHES,
                patchesSize = 1.72f,
                trees = 1.85f,
                lakeSize = 1.3f,
                surfaceAmplitude = 2.9f,
            )
            AndroidAwgPreset.WEBBED -> clean.copy(cobwebs = 130.0f, spiderNestFreq = 3.0f, spiderNestSize = 5.0f, endlessHalloween = true)
            AndroidAwgPreset.FROZEN_TUNDRA -> if (track.supports145Options) clean.copy(home = true, tundra = true) else clean.copy(home = true, snowSize = 2.0f)
            AndroidAwgPreset.CHAOS_RANDOMIZER -> if (track.supports145Options) {
                clean.copy(
                    home = true,
                    jaggedRocks = true,
                    glitched = true,
                    lootRandomizer = 1.5f,
                    teleporters = when (size) {
                        AndroidAwgWorldSize.SMALL -> 8
                        AndroidAwgWorldSize.LARGE -> 32
                        else -> 18
                    },
                )
            } else {
                clean.copy(home = true, shattered = true, doubleTrouble = true, celebration = true)
            }
        }
    }

    fun renderIni(track: AndroidAwgTrack): String = buildString {
        val safeName = worldName.trim().ifBlank { "Terra AWG World" }.replace("\r", "").replace("\n", "")
        val safeSeed = seed.trim().ifBlank { "RANDOM" }.replace("\r", "").replace("\n", "")

        appendLine("# Generated by tML Pocket Hoster Android AWG (${track.tag})")
        appendLine("[world]")
        appendLine("name = $safeName")
        appendLine("seed = $safeSeed")
        appendLine("width = $effectiveWidth")
        appendLine("height = $effectiveHeight")
        appendLine("mode = ${difficulty.iniValue}")
        appendLine("evil = ${evil.iniValue}")
        appendLine("home = $home")
        appendLine()

        appendLine("[variation]")
        appendLine("equipment = ${equipment.iniValue}")
        appendLine("spawn = ${spawn.iniValue}")
        appendLine("unpainted = $unpainted")
        appendLine("fadedMemories = ${fmt(fadedMemories.coerceIn(0f, 1f))}")
        if (track.supports145Options) {
            appendLine("sonar = $sonar")
            appendLine("bothEvils = $bothEvils")
            appendLine("allOres = $allOres")
        }
        appendLine("doubleTrouble = $doubleTrouble")
        appendLine("shattered = $shattered")
        if (track.supports145Options) appendLine("jaggedRocks = $jaggedRocks")
        appendLine("sunken = $sunken")
        if (track.supports145Options) appendLine("tundra = $tundra")
        appendLine("purity = $purity")
        appendLine("hardmode = $hardmode")
        appendLine("hardmodeLoot = $hardmodeLoot")
        appendLine("biomes = ${biomes.iniValue}")
        appendLine("patchesSize = ${fmt(patchesSize.coerceIn(0.1f, 4f))}")
        appendLine("celebration = $celebration")
        appendLine("hiveQueen = $hiveQueen")
        appendLine("forTheWorthy = $forTheWorthy")
        appendLine("ascent = $ascent")
        appendLine("dontDigUp = $dontDigUp")
        if (track.supports145Options) {
            appendLine("glitched = $glitched")
            appendLine("lootRandomizer = ${fmt(lootRandomizer.coerceIn(0f, 4f))}")
            appendLine("teleporters = ${teleporters.coerceIn(0, 64)}")
        }
        appendLine("meteorites = ${meteorites.coerceIn(0, 20)}")
        if (track.supports145Options) appendLine("aether = ${aether.iniValue}")
        appendLine("aetherSize = ${fmt(aetherSize.coerceIn(0.2f, 4f))}")
        appendLine("trimEvilTendrils = $trimEvilTendrils")
        appendLine("avoidantEvil = $avoidantEvil")

        appendLine("ore = ${fmt(ore.coerceIn(0f, 5f))}")
        appendLine("lifeCrystals = ${fmt(lifeCrystals.coerceIn(0f, 5f))}")
        appendLine("manaCrystals = ${fmt(manaCrystals.coerceIn(0f, 5f))}")
        appendLine("pots = ${fmt(pots.coerceIn(0f, 5f))}")
        appendLine("chests = ${fmt(chests.coerceIn(0f, 5f))}")
        appendLine("traps = ${fmt(traps.coerceIn(0f, 25f))}")
        appendLine("trees = ${fmt(trees.coerceIn(0f, 5f))}")
        appendLine("clouds = ${fmt(clouds.coerceIn(0f, 4f))}")
        appendLine("asteroids = ${fmt(asteroids.coerceIn(0f, 4f))}")
        appendLine("minecartTracks = ${fmt(minecartTracks.coerceIn(0f, 12f))}")
        appendLine("minecartLength = ${fmt(minecartLength.coerceIn(0.1f, 4f))}")
        appendLine("evilSize = ${fmt(evilSize.coerceIn(0.3f, 3f))}")
        if (track.supports145Options) {
            appendLine("lakeSize = ${fmt(lakeSize.coerceIn(0.3f, 3f))}")
            appendLine("cobwebs = ${fmt(cobwebs.coerceIn(0f, 200f))}")
        }
        appendLine("oceanSize = ${fmt(oceanSize.coerceIn(0.3f, 3f))}")
        appendLine("graniteFreq = ${fmt(graniteFreq.coerceIn(0f, 6f))}")
        appendLine("glowingMushroomFreq = ${fmt(glowingMushroomFreq.coerceIn(0f, 6f))}")
        appendLine("glowingMushroomSize = ${fmt(glowingMushroomSize.coerceIn(0.2f, 3f))}")
        appendLine("spiderNestFreq = ${fmt(spiderNestFreq.coerceIn(0f, 6f))}")
        appendLine("spiderNestSize = ${fmt(spiderNestSize.coerceIn(0.2f, 8f))}")
        appendLine("glowingMossFreq = ${fmt(glowingMossFreq.coerceIn(0f, 12f))}")
        appendLine("glowingMossSize = ${fmt(glowingMossSize.coerceIn(0.2f, 3f))}")
        appendLine("snowSize = ${fmt(snowSize.coerceIn(0.3f, 3f))}")
        appendLine("surfaceAmplitude = ${fmt(surfaceAmplitude.coerceIn(0.1f, 4f))}")

        if (track.supports145Options) {
            appendLine("theConstant = $theConstant")
            appendLine("skyblock = $skyblock")
            appendLine("endlessRain = $endlessRain")
            appendLine("endlessHalloween = $endlessHalloween")
            appendLine("vampirism = $vampirism")
        }

        val customLines = extraIniOverrides.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("[") && "=" in it }
        if (customLines.isNotEmpty()) {
            appendLine("# Custom overrides")
            customLines.forEach { appendLine(it) }
        }
        appendLine()

        appendLine("[extra]")
        appendLine("map = $generateMapPreview")
    }

    companion object {
        fun fromServer(server: ServerConfig): AndroidAwgConfig = AndroidAwgConfig(
            worldName = server.world.worldName.ifBlank { server.name },
            seed = server.world.seed,
            size = AndroidAwgWorldSize.fromServerSize(server.world.worldSize),
            difficulty = AndroidAwgDifficulty.fromServerDifficulty(server.world.difficulty),
        )

        private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)
            .replace(Regex("0+$"), "")
            .let { if (it.endsWith(".")) "${it}0" else it }
    }
}
