package com.tml.pockethoster.ui

import kotlinx.coroutines.runBlocking

internal actual fun <T> runResourceBlocking(block: suspend () -> T): T = runBlocking { block() }
