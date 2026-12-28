package com.tml.pockethoster.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tml.pockethoster.ui.pixel.platformPrefGet
import com.tml.pockethoster.ui.pixel.platformPrefPut

/**
 * A language offered in Settings → Language. [tag] is the language of a resource folder
 * (values-ru → "ru"); the list comes from the folders that hold a strings.xml ([SupportedLanguages],
 * generated at build time), so a new translation shows up without code changes.
 */
class AppLanguage private constructor(val tag: String) {
    /** The language's own name, in itself ("English", "Русский"). */
    val nativeName: String get() = languageNativeName(tag)

    override fun equals(other: Any?): Boolean = other is AppLanguage && other.tag == tag
    override fun hashCode(): Int = tag.hashCode()
    override fun toString(): String = tag

    companion object {
        /** Every language with a strings.xml, English first. */
        val entries: List<AppLanguage> = SupportedLanguages.tags.map { AppLanguage(it) }
        val ENGLISH: AppLanguage = entries.first { it.tag == "en" }

        fun fromTag(tag: String?): AppLanguage? = entries.firstOrNull { it.tag == tag }
        /** The system's language when the app has it, English otherwise. */
        fun forSystem(language: String?): AppLanguage =
            fromTag(language) ?: entries.firstOrNull { it.tag.substringBefore('-') == language } ?: ENGLISH
    }
}

/** [tag]'s name in that language itself, first letter capitalised ("English", "Русский"). */
fun languageNativeName(tag: String): String =
    NATIVE_NAME_OVERRIDES[tag]
        ?: platformLanguageNativeName(tag).ifBlank { tag }.replaceFirstChar { it.uppercaseChar() }

// Names the platform spells differently from how the language picker should show them
// (Locale gives "中文 (中国)" for zh-CN; the UI text is Simplified Chinese).
private val NATIVE_NAME_OVERRIDES: Map<String, String> = mapOf(
    "zh-CN" to "简体中文",
)

/**
 * The shared app's language choice (desktop and iOS). Saved with the app's other preferences; with
 * nothing saved the app follows the system language.
 *
 * On desktop the choice applies at once ([applied] changes and the app UI is rebuilt). On iOS the
 * system reads the app's language at launch, so a change applies after the app restarts.
 */
object AppLanguageSettings {
    private const val KEY = "app/language"

    /** The language picked in Settings (or the system's when nothing was picked). */
    var selected: AppLanguage by mutableStateOf(load())
        private set

    /** The language the UI shows now; changes only when a choice can apply without a restart. */
    var applied: AppLanguage by mutableStateOf(selected)
        private set

    /** True on platforms where a change needs an app restart (iOS). */
    val needsRestart: Boolean get() = platformLanguageNeedsRestart()

    private fun load(): AppLanguage =
        AppLanguage.fromTag(runCatching { platformPrefGet(KEY) }.getOrNull())
            ?: AppLanguage.forSystem(platformSystemLanguage())

    /** Applies a saved choice; call once at startup before any UI is shown. */
    fun applySaved() {
        val saved = AppLanguage.fromTag(runCatching { platformPrefGet(KEY) }.getOrNull()) ?: return
        platformApplyLanguage(saved.tag)
        selected = saved
        applied = saved
    }

    /** Saves [language] and applies it (at once, or after a restart where [needsRestart]). */
    fun select(language: AppLanguage) {
        if (language == selected) return
        runCatching { platformPrefPut(KEY, language.tag) }
        platformApplyLanguage(language.tag)
        selected = language
        if (!needsRestart) applied = language
    }
}

/** The system's language code ("ru", "en", ...), ignoring the app's own choice where possible. */
internal expect fun platformSystemLanguage(): String?

/** Points this platform's resource lookup at [tag]. */
internal expect fun platformApplyLanguage(tag: String)

internal expect fun platformLanguageNeedsRestart(): Boolean

/** [tag]'s name in that language (Locale.getDisplayName(itself) / NSLocale), may be lowercase. */
internal expect fun platformLanguageNativeName(tag: String): String
