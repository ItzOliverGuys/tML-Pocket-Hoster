package com.tml.pockethoster.ui

import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/** Runs [block] to completion on the calling thread (the same way `stringResource` reads resources). */
internal expect fun <T> runResourceBlocking(block: suspend () -> T): T

/**
 * Reads a string resource outside composition from code that cannot suspend, such as platform
 * callbacks that return an error message. Composables use `stringResource` and suspend code
 * uses `getString` instead.
 */
fun resString(resource: StringResource, vararg formatArgs: Any?): String {
    val args = Array<Any>(formatArgs.size) { formatArgs[it].toString() }
    return runResourceBlocking { getString(resource, *args) }
}

/** Plural form of [resString]. */
fun resPlural(resource: PluralStringResource, quantity: Int, vararg formatArgs: Any?): String {
    val args = Array<Any>(formatArgs.size) { formatArgs[it].toString() }
    return runResourceBlocking { getPluralString(resource, quantity, *args) }
}
