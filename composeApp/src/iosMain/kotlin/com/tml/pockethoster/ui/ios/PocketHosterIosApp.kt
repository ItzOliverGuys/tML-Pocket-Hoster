package com.tml.pockethoster.ui.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.tml.pockethoster.engine.DarwinEngine
import com.tml.pockethoster.engine.DarwinPaths
import com.tml.pockethoster.ui.app.PocketHosterApp
import kotlinx.coroutines.flow.StateFlow

/**
 * The iOS app: the shared Compose UI (:sharedUi, the same theme, navigation and screens as the
 * Android app) on the in-process Darwin engine, with Cloud Group Sync + Discord OAuth wired in.
 */
@Composable
fun PocketHosterIosApp(
    paths: DarwinPaths,
    engine: DarwinEngine,
    pendingSyncAuthCode: StateFlow<String?>,
    onConsumeSyncAuthCode: () -> Unit,
) {
    val platform = remember(paths, engine) { IosAppPlatform(paths, engine.syncCoordinator) }
    val authCode by pendingSyncAuthCode.collectAsState()
    PocketHosterApp(
        engine = engine,
        platform = platform,
        pendingSyncAuthCode = authCode,
        cloudSyncTabContent = { servers, reloadServers ->
            IosCloudSyncScreen(
                coordinator = engine.syncCoordinator,
                servers = servers,
                onServersChanged = reloadServers,
                pendingAuthCode = authCode,
                onConsumeAuthCode = onConsumeSyncAuthCode,
            )
        },
    )
}
