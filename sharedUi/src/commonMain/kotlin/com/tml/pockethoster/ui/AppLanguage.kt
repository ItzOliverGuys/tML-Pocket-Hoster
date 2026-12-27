package com.tml.pockethoster.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tml.pockethoster.ui.pixel.platformPrefGet
import com.tml.pockethoster.ui.pixel.platformPrefPut

/** Languages offered in Settings → Language. [tag] is the resource qualifier (values-ru). */
enum class AppLanguage(val tag: String) {
    ENGLISH("en"),
    RUSSIAN("ru");

    companion object {
        fun fromTag(tag: String?): AppLanguage? = entries.firstOrNull { it.tag == tag }
        /** Russian when the system language is Russian, English otherwise. */
        fun forSystem(language: String?): AppLanguage = if (language == RUSSIAN.tag) RUSSIAN else ENGLISH
    }
}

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
