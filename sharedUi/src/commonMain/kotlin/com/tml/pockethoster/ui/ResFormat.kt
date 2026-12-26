package com.tml.pockethoster.ui

/**
 * Fills the `%1$s` / `%1$d` placeholders of a string resource that was read earlier with
 * `stringResource`, for text built outside composition (click handlers, callbacks).
 */
fun String.formatArgs(vararg args: Any?): String =
    Regex("""%(\d+)\$[ds]""").replace(this) { match ->
        args.getOrNull(match.groupValues[1].toInt() - 1).toString()
    }
