package com.tml.pockethoster.ui

import java.util.Locale

// The Android app has its own Settings → Language (per-app locale); the shared screens only need
// these to compile there.
internal actual fun platformSystemLanguage(): String? = Locale.getDefault().language

internal actual fun platformApplyLanguage(tag: String) = Unit

internal actual fun platformLanguageNeedsRestart(): Boolean = false

internal actual fun platformLanguageNativeName(tag: String): String =
    Locale.forLanguageTag(tag).let { it.getDisplayName(it) }
