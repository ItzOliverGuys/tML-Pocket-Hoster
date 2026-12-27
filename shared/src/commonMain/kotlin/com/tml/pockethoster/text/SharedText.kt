package com.tml.pockethoster.text

/**
 * Every user-visible message the shared module builds (engine status, sync client and relay
 * messages), by a stable id. The text itself is a string resource named `shared_<id in lowercase>`:
 * in sharedUi's compose resources (desktop, iOS) and in the Android app's `res/values`.
 */
enum class SharedText {
    FRP_RELAY_DROPPED,
    FRP_THE_GAME_SERVER,
    FRP_LOCAL_UNREACHABLE,
    FRP_HEARTBEAT_TIMEOUT,
    FRP_CONNECTION_FAILED,
    FRP_PORT_REFUSED,
    FRP_PORT_IN_USE,
    FRP_TUNNEL_HELD,
    FRP_MAX_PORTS,
    FRP_TOKEN_REJECTED,
    FRP_DNS,
    FRP_UNREACHABLE,
    IOS_RELAY_CUT_OFF,
    SYNC_NOT_SIGNED_IN,
    SYNC_SESSION_EXPIRED,
    SYNC_SERVER_ERROR,
    SYNC_WORLD_SHA_FAILED,
    SYNC_BACKUP_EXPIRING,
    SYNC_DEFAULT_GROUP_NAME,
    DSYNC_COULD_NOT_WRITE,
    DSYNC_NOT_SIGNED_IN,
    DSYNC_CLAIMING,
    DSYNC_ANOTHER_MEMBER,
    DSYNC_ALREADY_HOSTING_JOIN,
    DSYNC_ALREADY_HOSTING,
    DSYNC_LEASE_WARNING,
    DSYNC_LEASE_NETWORK,
    DSYNC_DOWNLOADING,
    DSYNC_SYNCED,
    DSYNC_HEARTBEAT,
    DSYNC_UPLOADED,
    DSYNC_UPLOAD_WARNING,
    DSYNC_RELEASED,
    DSYNC_RELEASE_WARNING,
    DSYNC_ALREADY_UP_TO_DATE,
    DSYNC_PULLED,
    DSYNC_NO_WORLD,
    DSYNC_CLOUD_UP_TO_DATE,
    DSYNC_UPLOADED_TO,
    DENG_NO_SERVER,
    DENG_CONSOLE_CLOSED,
    DENG_NO_PIPE,
    DENG_DISPLAY_NAME,
    DENG_NO_BCL,
    DENG_NO_BOOTSTRAP,
    DENG_TML_INSTALL_FAILED,
    DENG_ONLY_VANILLA,
    DENG_NOT_SERVED,
    DENG_INSTALLED_TERRARIA,
    DENG_DOWNLOAD_FAILED,
    DENG_ALREADY_RUNNING,
    DENG_CHOOSE_VERSION,
    DENG_INSTALL_TML_FIRST,
    DENG_INSTALL_TERRARIA_FIRST,
    DENG_NO_WORLDS_FOLDER,
    DENG_NO_WRITE_CONFIG,
    DENG_STARTING,
    DENG_SYNC_PREVENTED,
    DENG_STOPPED,
    DENG_ENDED_EXIT,
    DENG_STARTING_SERVER,
    DENG_SAVING_STOPPING,
    DENG_STOPPING,
    DENG_STOPPED_TML,
    DENG_TYPE_COMMAND,
    DENG_SENT,
    DENG_RUNNING,
    DENG_TML_RESTART_NEEDED,
    DENG_NO_AOT_IMAGE,
    DENG_TML_NOT_SUPPORTED,
}

/**
 * Resolves [SharedText] ids to localized text. Each app installs [resolver] at startup (sharedUi's
 * `SharedTextResources.install()` on desktop and iOS, `PocketHosterApplication` on Android). Without
 * one (unit tests) the id and its arguments are returned, so no English lives in this module.
 */
object SharedStrings {
    var resolver: ((SharedText, Array<out Any?>) -> String)? = null

    fun get(id: SharedText, vararg args: Any?): String {
        val r = resolver
        if (r != null) {
            try {
                return r(id, args)
            } catch (_: Throwable) {
            }
        }
        return if (args.isEmpty()) id.name else id.name + args.joinToString(prefix = "(", postfix = ")")
    }
}
