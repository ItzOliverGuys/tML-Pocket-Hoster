package com.tml.pockethoster.ui.ios

import androidx.compose.ui.window.ComposeUIViewController
import com.tml.pockethoster.engine.DarwinEngine
import com.tml.pockethoster.engine.DarwinFs
import com.tml.pockethoster.engine.DarwinPaths
import com.tml.pockethoster.engine.DarwinSelfTest
import com.tml.pockethoster.engine.NativeCrashLog
import com.tml.pockethoster.sync.core.parseSyncAuthCallbackCode
import kotlinx.coroutines.flow.MutableStateFlow
import platform.UIKit.UIViewController

private val paths by lazy { DarwinPaths.default() }
private val engine by lazy { DarwinEngine(paths) }
private val pendingSyncAuthCode = MutableStateFlow<String?>(null)

/** Installs the fatal-signal crash log at launch, before the UI or the server can crash. */
fun installCrashLog() {
    com.tml.pockethoster.ui.SharedTextResources.install()
    DarwinFs.mkdirs(paths.serversRoot)
    NativeCrashLog.install(paths.crashLogFile)
}

/** Handles `tmlhoster://auth/callback?code=...` deep links from Safari Discord OAuth. */
fun handleIncomingUrl(url: String) {
    parseSyncAuthCallbackCode(url)?.let { code ->
        pendingSyncAuthCode.value = code
    }
}

/** The iOS app's root view controller (called from Swift as MainViewControllerKt.MainViewController()). */
fun MainViewController(): UIViewController = ComposeUIViewController {
    PocketHosterIosApp(
        paths = paths,
        engine = engine,
        pendingSyncAuthCode = pendingSyncAuthCode,
        onConsumeSyncAuthCode = { pendingSyncAuthCode.value = null },
    )
}

/** Runs the embedded-runtime self-test and returns the process exit code (Swift calls this for `--tph-selftest`). */
fun runDarwinSelfTest(): Int = DarwinSelfTest.runAndReport()

/** CI experiment: installs and starts vanilla Terraria [version] (Swift calls this for `--tph-terraria-trial <version>`). */
fun runTerrariaTrial(version: String): Int = DarwinSelfTest.runTerrariaTrial(version)
