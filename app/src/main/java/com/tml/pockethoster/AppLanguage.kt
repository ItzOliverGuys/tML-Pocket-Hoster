package com.tml.pockethoster

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The app's language (Settings → Language): one of [supported], the languages that have a
 * sharedUi composeResources/values[-code]/strings.xml (English, Russian, Spanish and Simplified Chinese today).
 *
 * Android 13+ keeps the choice as the app's per-app locale ([LocaleManager]); the system applies it
 * to every process (the UI, `:server`, `:workshop`) and recreates the screen. Older versions save it
 * in [PREFS] and [wrap] applies it to the Application and Activity contexts of each process.
 * With nothing chosen, the app follows the device language when the app has it, English otherwise.
 */
object AppLanguage {
    const val ENGLISH = "en"
    /** Generated at build time from the strings.xml folders, English first. */
    val supported: List<String> = com.tml.pockethoster.ui.SupportedLanguages.tags

    private const val PREFS = "app_language"
    private const val KEY = "language"

    private fun normalize(language: String?): String =
        language?.takeIf { it in supported }
            ?: supported.firstOrNull { it.substringBefore('-') == language }
            ?: ENGLISH

    /** [tag]'s name in that language itself ("English", "Русский"). */
    fun displayName(tag: String): String = com.tml.pockethoster.ui.languageNativeName(tag)

    /** Language saved on Android 12 and older; null follows the device. */
    private fun saved(context: Context): String? =
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) }
            .getOrNull()
            ?.takeIf { it in supported }

    /** The language the app shows now. */
    fun current(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java)
            val appLocales = manager?.applicationLocales
            if (appLocales != null && !appLocales.isEmpty) return normalize(appLocales[0].language)
            val system = manager?.systemLocales
            if (system != null && !system.isEmpty) return normalize(system[0].language)
            return normalize(Resources.getSystem().configuration.locales[0]?.language)
        }
        return saved(context) ?: normalize(Resources.getSystem().configuration.locales[0]?.language)
    }

    /**
     * Context for [base] in the saved language (Android 12 and older). Called from
     * `attachBaseContext` of the Application (every process) and of [MainActivity].
     */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = saved(base) ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /** Saves and applies [tag]; the screen is recreated in the new language. */
    fun select(context: Context, tag: String) {
        val language = normalize(tag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The system saves it, updates every process and recreates the activity itself.
            context.getSystemService(LocaleManager::class.java)?.applicationLocales = LocaleList.forLanguageTags(language)
            return
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language).commit()
        val app = context.applicationContext
        // Code without a Context (notifications, checks) reads strings in the new language too.
        AppStrings.installLocalized(wrap(app))
        context.findActivity()?.recreate()
    }

    private fun Context.findActivity(): Activity? {
        var ctx: Context? = this
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }
}
