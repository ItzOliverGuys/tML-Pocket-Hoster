package com.tml.pockethoster.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import com.tml.pockethoster.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

enum class AppThemeStyle(val storageKey: String, val labelRes: StringResource, val descriptionRes: StringResource) {
    PIXEL("pixel", Res.string.theme_style_pixel, Res.string.theme_style_pixel_description),
    DEFAULT("default", Res.string.theme_style_default, Res.string.theme_style_default_description),
    GLASS("glass", Res.string.theme_style_glass, Res.string.theme_style_glass_description),
    LIQUID_GLASS("liquid_glass", Res.string.theme_style_liquid_glass, Res.string.theme_style_liquid_glass_description),
    TML_CLASSIC("tml_classic", Res.string.theme_style_tml_classic, Res.string.theme_style_tml_classic_description);

    val isGlassLike: Boolean
        get() = this == GLASS || this == LIQUID_GLASS

    companion object {
        fun fromKey(key: String?): AppThemeStyle =
            entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

enum class AppThemeMode(val storageKey: String, val labelRes: StringResource) {
    SYSTEM("system", Res.string.theme_mode_system),
    DARK("dark", Res.string.theme_mode_dark),
    LIGHT("light", Res.string.theme_mode_light);

    companion object {
        fun fromKey(key: String?): AppThemeMode =
            entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

enum class GlassAccentPreset(
    val storageKey: String,
    val labelRes: StringResource,
    val darkAccent: Color,
    val lightAccent: Color,
) {
    MINT("mint", Res.string.theme_accent_mint, Color(0xFF73F4AC), Color(0xFF086449)),
    LIME("lime", Res.string.theme_accent_lime, Color(0xFFB4F04A), Color(0xFF5D9A08)),
    CYAN("cyan", Res.string.theme_accent_cyan, Color(0xFF56CCF2), Color(0xFF0077B6)),
    VIOLET("violet", Res.string.theme_accent_violet, Color(0xFFC084FC), Color(0xFF7C3AED)),
    AMBER("amber", Res.string.theme_accent_amber, Color(0xFFFBBF24), Color(0xFFD97706)),
    ROSE("rose", Res.string.theme_accent_rose, Color(0xFFFB7185), Color(0xFFE11D48));

    companion object {
        fun fromKey(key: String?): GlassAccentPreset =
            entries.firstOrNull { it.storageKey == key } ?: LIME
    }
}

@Immutable
data class AppAppearanceConfig(
    val style: AppThemeStyle = AppThemeStyle.DEFAULT,
    val mode: AppThemeMode = AppThemeMode.SYSTEM,
    val accent: GlassAccentPreset = GlassAccentPreset.LIME,
    val glassTransparency: Int = 55, // 20..85
    val flowSpeed: Int = 100,        // 0..200
    val animatedWorlds: Boolean = true,
)

val LocalAppAppearance = staticCompositionLocalOf { AppAppearanceConfig() }

/** Localized display name of this theme style. */
@Composable
fun AppThemeStyle.displayLabel(): String = stringResource(labelRes)

/** Localized one-line description of this theme style. */
@Composable
fun AppThemeStyle.displayDescription(): String = stringResource(descriptionRes)

/** Localized display name of this light/dark mode. */
@Composable
fun AppThemeMode.displayLabel(): String = stringResource(labelRes)

/** Localized display name of this accent color. */
@Composable
fun GlassAccentPreset.displayLabel(): String = stringResource(labelRes)
