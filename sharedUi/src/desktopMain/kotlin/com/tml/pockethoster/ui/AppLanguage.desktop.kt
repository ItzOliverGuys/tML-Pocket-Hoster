package com.tml.pockethoster.ui

import java.util.Locale

// user.language is the JVM's start-up (system) language; Locale.setDefault does not change it.
internal actual fun platformSystemLanguage(): String? = System.getProperty("user.language")

// Compose resources read Locale.current, which on desktop is the JVM default locale.
internal actual fun platformApplyLanguage(tag: String) {
    Locale.setDefault(Locale.forLanguageTag(tag))
}

internal actual fun platformLanguageNeedsRestart(): Boolean = false

internal actual fun platformLanguageNativeName(tag: String): String =
    Locale.forLanguageTag(tag).let { it.getDisplayName(it) }
