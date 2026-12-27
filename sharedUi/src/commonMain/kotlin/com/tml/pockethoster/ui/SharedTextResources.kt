package com.tml.pockethoster.ui

import com.tml.pockethoster.text.SharedStrings
import com.tml.pockethoster.text.SharedText
import com.tml.pockethoster.ui.res.*
import org.jetbrains.compose.resources.StringResource

/** Points the shared module's [SharedStrings] at sharedUi's string resources (desktop and iOS). */
object SharedTextResources {
    fun install() {
        SharedStrings.resolver = { id, args -> resString(resourceOf(id), *args) }
    }

    fun resourceOf(id: SharedText): StringResource = when (id) {
        SharedText.FRP_RELAY_DROPPED -> Res.string.shared_frp_relay_dropped
        SharedText.FRP_THE_GAME_SERVER -> Res.string.shared_frp_the_game_server
        SharedText.FRP_LOCAL_UNREACHABLE -> Res.string.shared_frp_local_unreachable
        SharedText.FRP_HEARTBEAT_TIMEOUT -> Res.string.shared_frp_heartbeat_timeout
        SharedText.FRP_CONNECTION_FAILED -> Res.string.shared_frp_connection_failed
        SharedText.FRP_PORT_REFUSED -> Res.string.shared_frp_port_refused
        SharedText.FRP_PORT_IN_USE -> Res.string.shared_frp_port_in_use
        SharedText.FRP_TUNNEL_HELD -> Res.string.shared_frp_tunnel_held
        SharedText.FRP_MAX_PORTS -> Res.string.shared_frp_max_ports
        SharedText.FRP_TOKEN_REJECTED -> Res.string.shared_frp_token_rejected
        SharedText.FRP_DNS -> Res.string.shared_frp_dns
        SharedText.FRP_UNREACHABLE -> Res.string.shared_frp_unreachable
        SharedText.IOS_RELAY_CUT_OFF -> Res.string.shared_ios_relay_cut_off
        SharedText.SYNC_NOT_SIGNED_IN -> Res.string.shared_sync_not_signed_in
        SharedText.SYNC_SESSION_EXPIRED -> Res.string.shared_sync_session_expired
        SharedText.SYNC_SERVER_ERROR -> Res.string.shared_sync_server_error
        SharedText.SYNC_WORLD_SHA_FAILED -> Res.string.shared_sync_world_sha_failed
        SharedText.SYNC_BACKUP_EXPIRING -> Res.string.shared_sync_backup_expiring
        SharedText.SYNC_DEFAULT_GROUP_NAME -> Res.string.shared_sync_default_group_name
        SharedText.DSYNC_COULD_NOT_WRITE -> Res.string.shared_dsync_could_not_write
        SharedText.DSYNC_NOT_SIGNED_IN -> Res.string.shared_dsync_not_signed_in
        SharedText.DSYNC_CLAIMING -> Res.string.shared_dsync_claiming
        SharedText.DSYNC_ANOTHER_MEMBER -> Res.string.shared_dsync_another_member
        SharedText.DSYNC_ALREADY_HOSTING_JOIN -> Res.string.shared_dsync_already_hosting_join
        SharedText.DSYNC_ALREADY_HOSTING -> Res.string.shared_dsync_already_hosting
        SharedText.DSYNC_LEASE_WARNING -> Res.string.shared_dsync_lease_warning
        SharedText.DSYNC_LEASE_NETWORK -> Res.string.shared_dsync_lease_network
        SharedText.DSYNC_DOWNLOADING -> Res.string.shared_dsync_downloading
        SharedText.DSYNC_SYNCED -> Res.string.shared_dsync_synced
        SharedText.DSYNC_HEARTBEAT -> Res.string.shared_dsync_heartbeat
        SharedText.DSYNC_UPLOADED -> Res.string.shared_dsync_uploaded
        SharedText.DSYNC_UPLOAD_WARNING -> Res.string.shared_dsync_upload_warning
        SharedText.DSYNC_RELEASED -> Res.string.shared_dsync_released
        SharedText.DSYNC_RELEASE_WARNING -> Res.string.shared_dsync_release_warning
        SharedText.DSYNC_ALREADY_UP_TO_DATE -> Res.string.shared_dsync_already_up_to_date
        SharedText.DSYNC_PULLED -> Res.string.shared_dsync_pulled
        SharedText.DSYNC_NO_WORLD -> Res.string.shared_dsync_no_world
        SharedText.DSYNC_CLOUD_UP_TO_DATE -> Res.string.shared_dsync_cloud_up_to_date
        SharedText.DSYNC_UPLOADED_TO -> Res.string.shared_dsync_uploaded_to
        SharedText.DENG_NO_SERVER -> Res.string.shared_deng_no_server
        SharedText.DENG_CONSOLE_CLOSED -> Res.string.shared_deng_console_closed
        SharedText.DENG_NO_PIPE -> Res.string.shared_deng_no_pipe
        SharedText.DENG_DISPLAY_NAME -> Res.string.shared_deng_display_name
        SharedText.DENG_NO_BCL -> Res.string.shared_deng_no_bcl
        SharedText.DENG_NO_BOOTSTRAP -> Res.string.shared_deng_no_bootstrap
        SharedText.DENG_TML_INSTALL_FAILED -> Res.string.shared_deng_tml_install_failed
        SharedText.DENG_ONLY_VANILLA -> Res.string.shared_deng_only_vanilla
        SharedText.DENG_NOT_SERVED -> Res.string.shared_deng_not_served
        SharedText.DENG_INSTALLED_TERRARIA -> Res.string.shared_deng_installed_terraria
        SharedText.DENG_DOWNLOAD_FAILED -> Res.string.shared_deng_download_failed
        SharedText.DENG_ALREADY_RUNNING -> Res.string.shared_deng_already_running
        SharedText.DENG_CHOOSE_VERSION -> Res.string.shared_deng_choose_version
        SharedText.DENG_INSTALL_TML_FIRST -> Res.string.shared_deng_install_tml_first
        SharedText.DENG_INSTALL_TERRARIA_FIRST -> Res.string.shared_deng_install_terraria_first
        SharedText.DENG_NO_WORLDS_FOLDER -> Res.string.shared_deng_no_worlds_folder
        SharedText.DENG_NO_WRITE_CONFIG -> Res.string.shared_deng_no_write_config
        SharedText.DENG_STARTING -> Res.string.shared_deng_starting
        SharedText.DENG_SYNC_PREVENTED -> Res.string.shared_deng_sync_prevented
        SharedText.DENG_STOPPED -> Res.string.shared_deng_stopped
        SharedText.DENG_ENDED_EXIT -> Res.string.shared_deng_ended_exit
        SharedText.DENG_STARTING_SERVER -> Res.string.shared_deng_starting_server
        SharedText.DENG_SAVING_STOPPING -> Res.string.shared_deng_saving_stopping
        SharedText.DENG_STOPPING -> Res.string.shared_deng_stopping
        SharedText.DENG_STOPPED_TML -> Res.string.shared_deng_stopped_tml
        SharedText.DENG_TYPE_COMMAND -> Res.string.shared_deng_type_command
        SharedText.DENG_SENT -> Res.string.shared_deng_sent
        SharedText.DENG_RUNNING -> Res.string.shared_deng_running
        SharedText.DENG_TML_RESTART_NEEDED -> Res.string.shared_deng_tml_restart_needed
        SharedText.DENG_NO_AOT_IMAGE -> Res.string.shared_deng_no_aot_image
        SharedText.DENG_TML_NOT_SUPPORTED -> Res.string.shared_deng_tml_not_supported
    }
}
