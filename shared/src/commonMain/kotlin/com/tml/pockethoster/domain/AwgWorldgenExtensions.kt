package com.tml.pockethoster.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pattern used when Hardmode biomes (Hallow & Evil) are generated. */
enum class AwgHardmodePattern(val key: String) {
    VANILLA_V("vanilla_v"),
    NARROW_V("narrow_v"),
    WIDE_V("wide_v"),
    COLUMNS("columns"),
    POCKETS("pockets"),
    OUTER_EDGES("outer_edges"),
    DISABLED("disabled"),
}

/** Hardmode ore tier behavior when entering Hardmode / smashing altars. */
enum class AwgHardmodeOres(val key: String) {
    VANILLA("vanilla"),
    ALL_SIX("all6"),
    AUTO_WOF("auto_wof"),
}

/**
 * Underworld / Hell shaping controls applied by `PocketHosterAwgBridge` right after loading the
 * Terra AWG base world and before modded WorldGen passes run.
 */
data class AwgHellShapingConfig(
    val height: Int = VANILLA_HEIGHT,
    val lavaLevel: Float = 1.0f,
    val hellbridge: Boolean = false,
) {
    val isCustom: Boolean
        get() = height != VANILLA_HEIGHT || abs(lavaLevel - 1.0f) > 0.03f || hellbridge

    fun effectiveStartY(worldHeight: Int): Int =
        (worldHeight - height.coerceIn(MIN_HEIGHT, MAX_HEIGHT)).coerceAtLeast(100)

    fun toBridgeEnv(): String {
        val clampedH = height.coerceIn(MIN_HEIGHT, MAX_HEIGHT)
        val clampedLava = lavaLevel.coerceIn(0f, 1.5f)
        return "height=$clampedH;lava=${formatTwoDecimals(clampedLava)};bridge=$hellbridge"
    }

    companion object {
        const val VANILLA_HEIGHT = 200
        const val MIN_HEIGHT = 120
        const val MAX_HEIGHT = 420
    }
}

/**
 * Server-side Hardmode biome & ore generation configuration.
 * - Written next to `<WorldName>.wld` as `<WorldName>.hardmode.json` for `PocketHosterHardmode.tmod`
 *   (runs automatically when Wall of Flesh is defeated, zero client mod required).
 * - Also passed to `PocketHosterAwgBridge` during Stage 2 when `hardmode = true` so instant Hardmode
 *   worlds immediately reflect the chosen pattern and protections in `modded-preview.png`.
 */
data class AwgHardmodeConfig(
    val pattern: AwgHardmodePattern = AwgHardmodePattern.VANILLA_V,
    val widthScale: Float = 1.0f,
    val protectSpawn: Boolean = false,
    val protectJungle: Boolean = false,
    val protectSnow: Boolean = false,
    val protectDesert: Boolean = false,
    val protectDungeonTemple: Boolean = false,
    val protectModded: Boolean = false,
    val ores: AwgHardmodeOres = AwgHardmodeOres.VANILLA,
) {
    val hasAnyProtection: Boolean
        get() = protectSpawn || protectJungle || protectSnow || protectDesert || protectDungeonTemple || protectModded

    val isCustom: Boolean
        get() = pattern != AwgHardmodePattern.VANILLA_V ||
            abs(widthScale - 1.0f) > 0.04f ||
            hasAnyProtection ||
            ores != AwgHardmodeOres.VANILLA

    fun toBridgeEnv(instant: Boolean): String {
        val w = widthScale.coerceIn(0.3f, 2.0f)
        return buildString {
            append("instant=").append(instant)
            append(";pattern=").append(pattern.key)
            append(";width=").append(formatTwoDecimals(w))
            append(";protectSpawn=").append(protectSpawn)
            append(";protectJungle=").append(protectJungle)
            append(";protectSnow=").append(protectSnow)
            append(";protectDesert=").append(protectDesert)
            append(";protectDungeonTemple=").append(protectDungeonTemple)
            append(";protectModded=").append(protectModded)
            append(";ores=").append(ores.key)
        }
    }

    fun toSidecarJson(): String {
        val w = formatTwoDecimals(widthScale.coerceIn(0.3f, 2.0f))
        return buildString {
            appendLine("{")
            appendLine("  \"pattern\": \"${pattern.key}\",")
            appendLine("  \"widthScale\": $w,")
            appendLine("  \"protectSpawn\": $protectSpawn,")
            appendLine("  \"protectJungle\": $protectJungle,")
            appendLine("  \"protectSnow\": $protectSnow,")
            appendLine("  \"protectDesert\": $protectDesert,")
            appendLine("  \"protectDungeonTemple\": $protectDungeonTemple,")
            appendLine("  \"protectModded\": $protectModded,")
            appendLine("  \"ores\": \"${ores.key}\"")
            appendLine("}")
        }
    }
}

private fun formatTwoDecimals(value: Float): String {
    val scaled = (value * 100f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absScaled = abs(scaled)
    val whole = absScaled / 100
    val frac = absScaled % 100
    val fracStr = if (frac < 10) "0$frac" else "$frac"
    return "$sign$whole.$fracStr"
}
