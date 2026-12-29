package com.tml.pockethoster.desktop.awg

import com.tml.pockethoster.desktop.DesktopOs
import com.tml.pockethoster.domain.AwgHardmodeConfig
import com.tml.pockethoster.domain.AwgHardmodeOres
import com.tml.pockethoster.domain.AwgHardmodePattern
import com.tml.pockethoster.domain.AwgHellShapingConfig
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.WorldDifficulty
import com.tml.pockethoster.domain.WorldSize
import java.util.Locale
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString
import org.jetbrains.compose.resources.StringResource

enum class AwgReleaseTrack(
    val version: String,
    val tag: String,
    val shortLabel: String,
    val description: StringResource,
    val supports145Options: Boolean,
) {
    V1_6_1(
        version = "1.6.1",
        tag = "v1.6.1",
        shortLabel = "v1.6.1 (1.4.4.9 / tML)",
        description = Res.string.awg_track_desc_v161,
        supports145Options = false,
    ),
    V2_2_0(
        version = "2.2.0",
        tag = "v2.2.0",
        shortLabel = "v2.2.0 (1.4.5)",
        description = Res.string.awg_track_desc_v220,
        supports145Options = true,
    );

    fun assetFilename(os: DesktopOs): String = when (os) {
        DesktopOs.WINDOWS -> "terra-awg-$version-mingw-w64-ucrt-static.zip"
        DesktopOs.LINUX -> "terra-awg-$version-ubuntu-24.04.zip"
        DesktopOs.MACOS -> "terra-awg-$version-mac-arm.zip"
    }

    fun downloadUrl(os: DesktopOs): String =
        "https://github.com/alpha0010/terra-awg/releases/download/$tag/${assetFilename(os)}"

    companion object {
        fun recommendedFor(server: ServerConfig): AwgReleaseTrack {
            if (server.software == ServerSoftware.TMODLOADER) return V1_6_1
            val v = server.version.orEmpty().trim()
            return if (v.startsWith("1.4.5") || v.startsWith("1.5")) V2_2_0 else V1_6_1
        }
    }
}

enum class AwgWorldSize(
    val label: StringResource,
    val width: Int,
    val height: Int,
    val autocreateCode: Int,
) {
    SMALL(Res.string.awg_size_small, 4200, 1200, 1),
    MEDIUM(Res.string.awg_size_medium, 6400, 1800, 2),
    LARGE(Res.string.awg_size_large, 8400, 2400, 3),
    CUSTOM(Res.string.awg_size_custom, 6400, 1800, 2);

    companion object {
        const val MIN_CUSTOM_WIDTH = 1200
        const val MAX_CUSTOM_WIDTH = 12000
        const val MIN_CUSTOM_HEIGHT = 550
        const val MAX_CUSTOM_HEIGHT = 3600

        fun fromServerSize(size: WorldSize): AwgWorldSize = when (size.name.uppercase(Locale.ROOT)) {
            "SMALL" -> SMALL
            "LARGE" -> LARGE
            else -> MEDIUM
        }
    }
}

enum class AwgDifficulty(val label: StringResource, val iniValue: String, val serverCode: Int) {
    JOURNEY(Res.string.difficulty_journey, "journey", 3),
    CLASSIC(Res.string.awg_difficulty_classic, "classic", 0),
    EXPERT(Res.string.difficulty_expert, "expert", 1),
    MASTER(Res.string.difficulty_master, "master", 2);

    companion object {
        fun fromServerDifficulty(difficulty: WorldDifficulty): AwgDifficulty =
            when (difficulty.name.uppercase(Locale.ROOT)) {
                "JOURNEY" -> JOURNEY
                "EXPERT" -> EXPERT
                "MASTER" -> MASTER
                else -> CLASSIC
            }
    }
}

enum class AwgEvil(val label: StringResource, val iniValue: String) {
    RANDOM(Res.string.review_random_seed, "RANDOM"),
    CORRUPTION(Res.string.awg_evil_corruption, "corruption"),
    CRIMSON(Res.string.awg_evil_crimson, "crimson"),
}

enum class AwgEquipment(val label: StringResource, val iniValue: String) {
    NONE(Res.string.readiness_none, "none"),
    IRON(Res.string.awg_equipment_iron, "iron"),
    PLATINUM(Res.string.awg_equipment_platinum, "platinum"),
    HELLSTONE(Res.string.awg_equipment_hellstone, "hellstone"),
    MYTHRIL(Res.string.awg_equipment_mythril, "mythril"),
}

enum class AwgSpawn(val label: StringResource, val iniValue: String) {
    NORMAL(Res.string.difficulty_normal, "normal"),
    SURFACE(Res.string.awg_spawn_surface, "surface"),
    ASHEN(Res.string.awg_spawn_ashen, "ashen"),
    CLOUD(Res.string.awg_spawn_cloud, "cloud"),
    OCEAN(Res.string.awg_spawn_ocean, "ocean"),
    CAVERN(Res.string.awg_spawn_cavern, "cavern"),
    UNDERWORLD(Res.string.awg_spawn_underworld, "underworld"),
}

enum class AwgBiomeLayout(val label: StringResource, val iniValue: String) {
    COLUMNS(Res.string.awg_biomes_columns, "columns"),
    LAYERS(Res.string.awg_biomes_layers, "layers"),
    PATCHES(Res.string.awg_biomes_patches, "patches"),
}

enum class AwgAetherStyle(val label: StringResource, val iniValue: String) {
    RANDOM(Res.string.review_random_seed, "RANDOM"),
    RIFT(Res.string.awg_aether_rift, "rift"),
    CRYSTALLINE(Res.string.awg_aether_crystalline, "crystalline"),
    GROVE(Res.string.awg_aether_grove, "grove"),
}

fun AwgHardmodePattern.labelRes(): StringResource = when (this) {
    AwgHardmodePattern.VANILLA_V -> Res.string.awg_hm_pattern_vanilla_v
    AwgHardmodePattern.NARROW_V -> Res.string.awg_hm_pattern_narrow_v
    AwgHardmodePattern.WIDE_V -> Res.string.awg_hm_pattern_wide_v
    AwgHardmodePattern.COLUMNS -> Res.string.awg_hm_pattern_columns
    AwgHardmodePattern.POCKETS -> Res.string.awg_hm_pattern_pockets
    AwgHardmodePattern.OUTER_EDGES -> Res.string.awg_hm_pattern_outer_edges
    AwgHardmodePattern.DISABLED -> Res.string.awg_hm_pattern_disabled
}

fun AwgHardmodeOres.labelRes(): StringResource = when (this) {
    AwgHardmodeOres.VANILLA -> Res.string.awg_hm_ores_vanilla
    AwgHardmodeOres.ALL_SIX -> Res.string.awg_hm_ores_all6
    AwgHardmodeOres.AUTO_WOF -> Res.string.awg_hm_ores_auto_wof
}

enum class AwgPreset(
    val label: StringResource,
    val summary: StringResource,
    val v2Highlight: Boolean = false,
) {
    BALANCED(Res.string.awg_preset_balanced, Res.string.awg_preset_balanced_summary),
    MODPACK_MEGA(Res.string.awg_preset_modpack_mega, Res.string.awg_preset_modpack_mega_summary),
    MEGA_BIOMES(Res.string.awg_preset_mega_biomes, Res.string.awg_preset_mega_biomes_summary),
    SPEEDRUN_SPRINT(Res.string.awg_preset_speedrun_sprint, Res.string.awg_preset_speedrun_sprint_summary),
    SHATTERED_ISLES(Res.string.awg_preset_shattered_isles, Res.string.awg_preset_shattered_isles_summary),
    SUNKEN_WORLD(Res.string.awg_preset_sunken_world, Res.string.awg_preset_sunken_world_summary),
    HARDMODE_START(Res.string.awg_preset_hardmode_start, Res.string.awg_preset_hardmode_start_summary),
    HARDMODE_CONTAINED(Res.string.awg_preset_hardmode_contained, Res.string.awg_preset_hardmode_contained_summary),
    DOUBLE_TROUBLE(Res.string.awg_preset_double_trouble, Res.string.awg_preset_double_trouble_summary),
    PURE_SANCTUARY(Res.string.awg_preset_pure_sanctuary, Res.string.awg_preset_pure_sanctuary_summary),
    BIOME_PATCHES(Res.string.awg_preset_biome_patches, Res.string.awg_preset_biome_patches_summary),
    LAYERED_STRATA(Res.string.awg_preset_layered_strata, Res.string.awg_preset_layered_strata_summary),
    ASCENT_UNDERWORLD(Res.string.awg_preset_ascent_underworld, Res.string.awg_preset_ascent_underworld_summary),
    DEEP_HELL_FORTRESS(Res.string.awg_preset_deep_hell_fortress, Res.string.awg_preset_deep_hell_fortress_summary),
    DRY_HELL_ARENA(Res.string.awg_preset_dry_hell_arena, Res.string.awg_preset_dry_hell_arena_summary),
    SCORCHING_DUNES(Res.string.awg_preset_scorching_dunes, Res.string.awg_preset_scorching_dunes_summary),
    PRIMEVAL_JUNGLE(Res.string.awg_preset_primeval_jungle, Res.string.awg_preset_primeval_jungle_summary),
    DUNGEON_COMPLEX(Res.string.awg_preset_dungeon_complex, Res.string.awg_preset_dungeon_complex_summary),
    SPELUNKER_MAZE(Res.string.awg_preset_spelunker_maze, Res.string.awg_preset_spelunker_maze_summary),
    SKY_PARADISE(Res.string.awg_preset_sky_paradise, Res.string.awg_preset_sky_paradise_summary),
    BRIDGES(Res.string.awg_preset_bridges, Res.string.awg_preset_bridges_summary),
    BURIED(Res.string.awg_preset_buried, Res.string.awg_preset_buried_summary),
    DOWNFALL(Res.string.awg_preset_downfall, Res.string.awg_preset_downfall_summary),
    MICROCOSM(Res.string.awg_preset_microcosm, Res.string.awg_preset_microcosm_summary),
    MOUNTAINEER(Res.string.awg_preset_mountaineer, Res.string.awg_preset_mountaineer_summary, v2Highlight = true),
    WEBBED(Res.string.awg_preset_webbed, Res.string.awg_preset_webbed_summary, v2Highlight = true),
    FROZEN_TUNDRA(Res.string.awg_preset_frozen_tundra, Res.string.awg_preset_frozen_tundra_summary, v2Highlight = true),
    CHAOS_RANDOMIZER(Res.string.awg_preset_chaos_randomizer, Res.string.awg_preset_chaos_randomizer_summary, v2Highlight = true),
}

data class AwgGenerationConfig(
    val worldName: String = "",
    val seed: String = "",
    val size: AwgWorldSize = AwgWorldSize.MEDIUM,
    val customWidth: Int = 6400,
    val customHeight: Int = 1800,
    val difficulty: AwgDifficulty = AwgDifficulty.EXPERT,
    val evil: AwgEvil = AwgEvil.RANDOM,
    val home: Boolean = false,
    val equipment: AwgEquipment = AwgEquipment.NONE,
    val spawn: AwgSpawn = AwgSpawn.NORMAL,
    val unpainted: Boolean = false,
    val fadedMemories: Float = 0.0f,
    val doubleTrouble: Boolean = false,
    val shattered: Boolean = false,
    val sunken: Boolean = false,
    val purity: Boolean = false,
    val hardmode: Boolean = false,
    val hardmodeLoot: Boolean = false,
    val biomes: AwgBiomeLayout = AwgBiomeLayout.COLUMNS,
    val patchesHumidity: Float = 0.0f,
    val patchesTemperature: Float = 0.0f,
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
    val gems: Float = 1.0f,
    val traps: Float = 1.0f,
    val trees: Float = 1.0f,
    val livingTrees: Float = 1.0f,
    val clouds: Float = 1.0f,
    val asteroids: Float = 1.0f,
    val minecartTracks: Float = 1.0f,
    val minecartLength: Float = 1.0f,
    val aetherSize: Float = 1.0f,
    val dungeonSize: Float = 1.0f,
    val templeSize: Float = 1.0f,
    val evilSize: Float = 1.0f,
    val oceanSize: Float = 1.0f,
    val oceanCaveSize: Float = 1.0f,
    val marbleFreq: Float = 1.0f,
    val marbleSize: Float = 1.0f,
    val graniteFreq: Float = 1.0f,
    val graniteSize: Float = 1.0f,
    val glowingMushroomFreq: Float = 1.0f,
    val glowingMushroomSize: Float = 1.0f,
    val hiveFreq: Float = 1.0f,
    val hiveSize: Float = 1.0f,
    val spiderNestFreq: Float = 1.0f,
    val spiderNestSize: Float = 1.0f,
    val glowingMossFreq: Float = 1.0f,
    val glowingMossSize: Float = 1.0f,
    val snowSize: Float = 1.0f,
    val desertSize: Float = 1.0f,
    val jungleSize: Float = 1.0f,
    val surfaceAmplitude: Float = 1.0f,
    val hell: AwgHellShapingConfig = AwgHellShapingConfig(),
    val hardmodeConfig: AwgHardmodeConfig = AwgHardmodeConfig(),
    val sonar: Boolean = false,
    val bothEvils: Boolean = false,
    val allOres: Boolean = false,
    val jaggedRocks: Boolean = false,
    val tundra: Boolean = false,
    val rollerCoasterChance: Float = 0.0f,
    val glitched: Boolean = false,
    val lootRandomizer: Float = 0.0f,
    val teleporters: Int = 0,
    val aether: AwgAetherStyle = AwgAetherStyle.RANDOM,
    val lakeSize: Float = 1.0f,
    val cobwebs: Float = 1.0f,
    val theConstant: Boolean = false,
    val zenith: Boolean = false,
    val skyblock: Boolean = false,
    val endlessRain: Boolean = false,
    val endlessHalloween: Boolean = false,
    val endlessChristmas: Boolean = false,
    val vampirism: Boolean = false,
    val extraIniOverrides: String = "",
    val generateMapPreview: Boolean = true,
) {
    val effectiveWidth: Int
        get() = if (size == AwgWorldSize.CUSTOM) {
            customWidth.coerceIn(AwgWorldSize.MIN_CUSTOM_WIDTH, AwgWorldSize.MAX_CUSTOM_WIDTH)
        } else {
            size.width
        }

    val effectiveHeight: Int
        get() = if (size == AwgWorldSize.CUSTOM) {
            customHeight.coerceIn(AwgWorldSize.MIN_CUSTOM_HEIGHT, AwgWorldSize.MAX_CUSTOM_HEIGHT)
        } else {
            size.height
        }

    val dimensionLabel: String
        get() = if (size == AwgWorldSize.CUSTOM) resString(Res.string.awg_size_custom_dims, effectiveWidth, effectiveHeight) else resString(size.label)

    val closestAutocreateSizeCode: Int
        get() = when {
            size != AwgWorldSize.CUSTOM -> size.autocreateCode
            effectiveWidth <= 5000 -> 1
            effectiveWidth >= 7400 -> 3
            else -> 2
        }

    val needsBridgePass: Boolean
        get() = hell.isCustom || (hardmode && hardmodeConfig.isCustom)

    fun withPreset(preset: AwgPreset, track: AwgReleaseTrack): AwgGenerationConfig {
        val resetCustomDims = size == AwgWorldSize.CUSTOM &&
            ((customWidth == 1270 && customHeight == 580) || (customWidth == 8400 && customHeight == 2600))
        val clean = AwgGenerationConfig(
            worldName = worldName,
            seed = seed,
            size = if (resetCustomDims && preset != AwgPreset.MICROCOSM && preset != AwgPreset.DEEP_HELL_FORTRESS) {
                AwgWorldSize.MEDIUM
            } else {
                size
            },
            customWidth = if (resetCustomDims) 6400 else customWidth,
            customHeight = if (resetCustomDims) 1800 else customHeight,
            difficulty = difficulty,
            evil = evil,
            generateMapPreview = generateMapPreview,
        )
        return when (preset) {
            AwgPreset.BALANCED -> clean
            AwgPreset.MODPACK_MEGA -> clean.copy(
                size = AwgWorldSize.LARGE,
                avoidantEvil = true,
                trimEvilTendrils = true,
                oceanSize = 1.35f,
                desertSize = 1.25f,
                jungleSize = 1.2f,
                snowSize = 1.15f,
                dungeonSize = 1.25f,
                aetherSize = 1.2f,
                hardmodeConfig = AwgHardmodeConfig(
                    pattern = AwgHardmodePattern.NARROW_V,
                    protectSpawn = true,
                    protectJungle = true,
                    protectDungeonTemple = true,
                    protectModded = true,
                    ores = AwgHardmodeOres.ALL_SIX,
                ),
            )
            AwgPreset.MEGA_BIOMES -> clean.copy(
                snowSize = 1.8f,
                desertSize = 1.8f,
                jungleSize = 1.8f,
                dungeonSize = 1.7f,
                templeSize = 1.6f,
                aetherSize = 1.6f,
                oceanSize = 1.5f,
                surfaceAmplitude = 1.3f,
            )
            AwgPreset.SPEEDRUN_SPRINT -> clean.copy(
                size = AwgWorldSize.SMALL,
                home = true,
                ore = 1.6f,
                lifeCrystals = 1.6f,
                chests = 1.6f,
                snowSize = 0.7f,
                desertSize = 0.7f,
                jungleSize = 0.75f,
                hell = AwgHellShapingConfig(height = 200, lavaLevel = 0.5f, hellbridge = true),
            )
            AwgPreset.SHATTERED_ISLES -> clean.copy(home = true, shattered = true, clouds = 1.5f, asteroids = 1.6f)
            AwgPreset.SUNKEN_WORLD -> clean.copy(home = true, sunken = true, oceanSize = 1.5f, oceanCaveSize = 1.5f)
            AwgPreset.HARDMODE_START -> clean.copy(home = true, equipment = AwgEquipment.HELLSTONE, hardmode = true, hardmodeLoot = true)
            AwgPreset.HARDMODE_CONTAINED -> clean.copy(
                home = true,
                equipment = AwgEquipment.MYTHRIL,
                hardmode = true,
                hardmodeLoot = true,
                avoidantEvil = true,
                hardmodeConfig = AwgHardmodeConfig(
                    pattern = AwgHardmodePattern.POCKETS,
                    widthScale = 0.85f,
                    protectSpawn = true,
                    protectJungle = true,
                    protectDungeonTemple = true,
                    protectModded = true,
                    ores = AwgHardmodeOres.ALL_SIX,
                ),
            )
            AwgPreset.DOUBLE_TROUBLE -> clean.copy(doubleTrouble = true, bothEvils = true, allOres = true, trimEvilTendrils = true, avoidantEvil = true)
            AwgPreset.PURE_SANCTUARY -> clean.copy(
                home = true,
                purity = true,
                lifeCrystals = 1.3f,
                chests = 1.25f,
                hardmodeConfig = AwgHardmodeConfig(pattern = AwgHardmodePattern.DISABLED),
            )
            AwgPreset.BIOME_PATCHES -> clean.copy(biomes = AwgBiomeLayout.PATCHES, avoidantEvil = true)
            AwgPreset.LAYERED_STRATA -> clean.copy(biomes = AwgBiomeLayout.LAYERS, ore = 1.35f, minecartTracks = 1.8f, avoidantEvil = true)
            AwgPreset.ASCENT_UNDERWORLD -> clean.copy(home = true, ascent = true, spawn = AwgSpawn.UNDERWORLD)
            AwgPreset.DEEP_HELL_FORTRESS -> clean.copy(
                size = AwgWorldSize.CUSTOM,
                customWidth = 8400,
                customHeight = 2600,
                hell = AwgHellShapingConfig(height = 320, lavaLevel = 0.55f, hellbridge = true),
            )
            AwgPreset.DRY_HELL_ARENA -> clean.copy(
                hell = AwgHellShapingConfig(height = 260, lavaLevel = 0.0f, hellbridge = true),
            )
            AwgPreset.SCORCHING_DUNES -> clean.copy(
                desertSize = 2.4f,
                snowSize = 0.45f,
                patchesHumidity = -0.45f,
                patchesTemperature = 0.35f,
                surfaceAmplitude = 1.2f,
            )
            AwgPreset.PRIMEVAL_JUNGLE -> clean.copy(
                jungleSize = 2.3f,
                templeSize = 1.6f,
                hiveFreq = 2.0f,
                hiveSize = 1.5f,
                livingTrees = 2.2f,
                trees = 1.6f,
            )
            AwgPreset.DUNGEON_COMPLEX -> clean.copy(dungeonSize = 2.2f, templeSize = 1.8f, aetherSize = 1.7f, chests = 1.8f)
            AwgPreset.SPELUNKER_MAZE -> clean.copy(
                marbleFreq = 2.2f,
                marbleSize = 1.6f,
                graniteFreq = 2.2f,
                graniteSize = 1.6f,
                glowingMushroomFreq = 2.2f,
                glowingMushroomSize = 1.5f,
                glowingMossFreq = 3.0f,
                gems = 2.0f,
                minecartTracks = 2.5f,
                minecartLength = 1.8f,
            )
            AwgPreset.SKY_PARADISE -> clean.copy(
                home = true,
                spawn = AwgSpawn.CLOUD,
                clouds = 2.6f,
                asteroids = 2.2f,
                aetherSize = 1.5f,
                surfaceAmplitude = 0.55f,
            )
            AwgPreset.BRIDGES -> clean.copy(shattered = true, minecartTracks = 8.5f, minecartLength = 0.3f)
            AwgPreset.BURIED -> clean.copy(
                spawn = AwgSpawn.CAVERN,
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
            AwgPreset.DOWNFALL -> clean.copy(
                spawn = AwgSpawn.CLOUD,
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
            AwgPreset.MICROCOSM -> clean.copy(
                size = AwgWorldSize.CUSTOM,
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
            AwgPreset.MOUNTAINEER -> clean.copy(
                spawn = AwgSpawn.OCEAN,
                jaggedRocks = true,
                biomes = AwgBiomeLayout.PATCHES,
                patchesSize = 1.72f,
                trees = 1.85f,
                lakeSize = 1.3f,
                surfaceAmplitude = 2.9f,
            )
            AwgPreset.WEBBED -> clean.copy(cobwebs = 130.0f, spiderNestFreq = 3.0f, spiderNestSize = 5.0f, endlessHalloween = true)
            AwgPreset.FROZEN_TUNDRA -> if (track.supports145Options) clean.copy(home = true, tundra = true) else clean.copy(home = true, snowSize = 2.2f, desertSize = 0.45f)
            AwgPreset.CHAOS_RANDOMIZER -> if (track.supports145Options) {
                clean.copy(
                    home = true,
                    jaggedRocks = true,
                    glitched = true,
                    lootRandomizer = 1.5f,
                    teleporters = when (size) {
                        AwgWorldSize.SMALL -> 8
                        AwgWorldSize.LARGE -> 32
                        else -> 18
                    },
                )
            } else {
                clean.copy(home = true, shattered = true, doubleTrouble = true, celebration = true)
            }
        }
    }

    fun renderIni(track: AwgReleaseTrack, fallbackName: String = ""): String = buildString {
        val safeName = worldName.trim().ifBlank { fallbackName }.replace("\r", "").replace("\n", "")
        val safeSeed = seed.trim().ifBlank { "RANDOM" }.replace("\r", "").replace("\n", "")

        appendLine("# Generated by tML Pocket Hoster AWG (${track.tag})")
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
        val nativeHardmode = hardmode && !hardmodeConfig.isCustom
        appendLine("hardmode = $nativeHardmode")
        appendLine("hardmodeLoot = $hardmodeLoot")
        appendLine("biomes = ${biomes.iniValue}")
        appendLine("patchesHumidity = ${fmt(patchesHumidity.coerceIn(-1f, 1f))}")
        appendLine("patchesTemperature = ${fmt(patchesTemperature.coerceIn(-1f, 1f))}")
        appendLine("patchesSize = ${fmt(patchesSize.coerceIn(0.1f, 4f))}")
        appendLine("celebration = $celebration")
        if (track.supports145Options) appendLine("rollerCoasterChance = ${fmt(rollerCoasterChance.coerceIn(0f, 1f))}")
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
        appendLine("gems = ${fmt(gems.coerceIn(0f, 5f))}")
        appendLine("traps = ${fmt(traps.coerceIn(0f, 25f))}")
        appendLine("trees = ${fmt(trees.coerceIn(0f, 5f))}")
        appendLine("livingTrees = ${fmt(livingTrees.coerceIn(0f, 5f))}")
        appendLine("clouds = ${fmt(clouds.coerceIn(0f, 4f))}")
        appendLine("asteroids = ${fmt(asteroids.coerceIn(0f, 4f))}")
        appendLine("minecartTracks = ${fmt(minecartTracks.coerceIn(0f, 12f))}")
        appendLine("minecartLength = ${fmt(minecartLength.coerceIn(0.1f, 4f))}")
        appendLine("dungeonSize = ${fmt(dungeonSize.coerceIn(0.3f, 3f))}")
        appendLine("templeSize = ${fmt(templeSize.coerceIn(0.3f, 3f))}")
        appendLine("evilSize = ${fmt(evilSize.coerceIn(0.3f, 3f))}")
        if (track.supports145Options) {
            appendLine("lakeSize = ${fmt(lakeSize.coerceIn(0.3f, 3f))}")
            appendLine("cobwebs = ${fmt(cobwebs.coerceIn(0f, 200f))}")
        }
        appendLine("oceanSize = ${fmt(oceanSize.coerceIn(0.3f, 3f))}")
        appendLine("oceanCaveSize = ${fmt(oceanCaveSize.coerceIn(0.3f, 3f))}")
        appendLine("marbleFreq = ${fmt(marbleFreq.coerceIn(0f, 6f))}")
        appendLine("marbleSize = ${fmt(marbleSize.coerceIn(0.2f, 3f))}")
        appendLine("graniteFreq = ${fmt(graniteFreq.coerceIn(0f, 6f))}")
        appendLine("graniteSize = ${fmt(graniteSize.coerceIn(0.2f, 3f))}")
        appendLine("glowingMushroomFreq = ${fmt(glowingMushroomFreq.coerceIn(0f, 6f))}")
        appendLine("glowingMushroomSize = ${fmt(glowingMushroomSize.coerceIn(0.2f, 3f))}")
        appendLine("hiveFreq = ${fmt(hiveFreq.coerceIn(0f, 6f))}")
        appendLine("hiveSize = ${fmt(hiveSize.coerceIn(0.2f, 3f))}")
        appendLine("spiderNestFreq = ${fmt(spiderNestFreq.coerceIn(0f, 6f))}")
        appendLine("spiderNestSize = ${fmt(spiderNestSize.coerceIn(0.2f, 8f))}")
        appendLine("glowingMossFreq = ${fmt(glowingMossFreq.coerceIn(0f, 12f))}")
        appendLine("glowingMossSize = ${fmt(glowingMossSize.coerceIn(0.2f, 3f))}")
        appendLine("snowSize = ${fmt(snowSize.coerceIn(0.3f, 3f))}")
        appendLine("desertSize = ${fmt(desertSize.coerceIn(0.3f, 3f))}")
        appendLine("jungleSize = ${fmt(jungleSize.coerceIn(0.3f, 3f))}")
        appendLine("surfaceAmplitude = ${fmt(surfaceAmplitude.coerceIn(0.1f, 4f))}")

        if (track.supports145Options) {
            appendLine("theConstant = $theConstant")
            appendLine("zenith = $zenith")
            appendLine("skyblock = $skyblock")
            appendLine("endlessRain = $endlessRain")
            appendLine("endlessHalloween = $endlessHalloween")
            appendLine("endlessChristmas = $endlessChristmas")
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
        fun fromServer(server: ServerConfig): AwgGenerationConfig = AwgGenerationConfig(
            worldName = server.world.worldName.ifBlank { server.name },
            seed = server.world.seed,
            size = AwgWorldSize.fromServerSize(server.world.worldSize),
            difficulty = AwgDifficulty.fromServerDifficulty(server.world.difficulty),
        )

        private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)
            .replace(Regex("0+$"), "")
            .let { if (it.endsWith(".")) "${it}0" else it }
    }
}
