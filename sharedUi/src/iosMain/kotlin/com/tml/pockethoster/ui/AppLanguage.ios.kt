package com.tml.pockethoster.ui

import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleIdentifier
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages

internal actual fun platformSystemLanguage(): String? =
    (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-')?.substringBefore('_')

// iOS reads AppleLanguages when the app launches, so the new language shows after a restart.
internal actual fun platformApplyLanguage(tag: String) {
    // iOS names Simplified Chinese zh-Hans; keep the region so values-zh-rCN still matches.
    val appleTag = if (tag == "zh-CN") "zh-Hans-CN" else tag
    NSUserDefaults.standardUserDefaults.setObject(listOf(appleTag), forKey = "AppleLanguages")
}

internal actual fun platformLanguageNeedsRestart(): Boolean = true

internal actual fun platformLanguageNativeName(tag: String): String =
    NSLocale(localeIdentifier = tag).displayNameForKey(NSLocaleIdentifier, tag) ?: tag
