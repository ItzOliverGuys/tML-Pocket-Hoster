package com.tml.pockethoster.ui.app

import com.tml.pockethoster.engine.EngineRunState
import com.tml.pockethoster.service.ServerRunState
import com.tml.pockethoster.ui.res.*
import org.jetbrains.compose.resources.StringResource

/** User-facing label for a run state (never show the enum name itself). */
fun ServerRunState.labelRes(): StringResource = when (this) {
    ServerRunState.STOPPED -> Res.string.run_state_stopped
    ServerRunState.STARTING -> Res.string.run_state_starting
    ServerRunState.RUNNING -> Res.string.run_state_running
    ServerRunState.STOPPING -> Res.string.run_state_stopping
    ServerRunState.ERROR -> Res.string.run_state_error
}

fun EngineRunState.labelRes(): StringResource = toServerRunState().labelRes()
