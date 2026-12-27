package com.tml.pockethoster.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.linux.ServerPlayerActions
import com.tml.pockethoster.ui.theme.DangerRed
import com.tml.pockethoster.ui.theme.UiTokens
import androidx.compose.ui.res.stringResource
import com.tml.pockethoster.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayersActionSheet(
    serverName: String,
    onlinePlayers: Int,
    maxPlayers: Int,
    playerNames: List<String>,
    onSendCommand: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var broadcastText by remember { mutableStateOf("") }
    var kickTarget by remember { mutableStateOf<String?>(null) }
    var kickReason by remember { mutableStateOf("") }
    var banTarget by remember { mutableStateOf<String?>(null) }
    var messageTarget by remember { mutableStateOf<String?>(null) }
    var directMessage by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = UiTokens.sheetContainerColor(),
        scrimColor = UiTokens.sheetScrimColor(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.players_online_players, onlinePlayers, maxPlayers),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = serverName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { onSendCommand("playing") },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.players_refresh_player_list),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (playerNames.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(UiTokens.InnerRadius),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = if (onlinePlayers > 0) {
                            stringResource(R.string.players_player_s_online_tap_refresh_to, onlinePlayers)
                        } else {
                            stringResource(R.string.players_no_players_connected_right_now)
                        },
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    playerNames.forEach { player ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(UiTokens.InnerRadius),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FitText(
                                    text = player,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        messageTarget = player
                                        directMessage = ""
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = stringResource(R.string.players_message, player.toString()),
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        kickTarget = player
                                        kickReason = ""
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PersonRemove,
                                        contentDescription = stringResource(R.string.players_kick, player.toString()),
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                IconButton(
                                    onClick = { banTarget = player },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Block,
                                        contentDescription = stringResource(R.string.players_ban, player.toString()),
                                        modifier = Modifier.size(18.dp),
                                        tint = DangerRed,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            fun sendBroadcast() {
                val cmd = ServerPlayerActions.sayCommand(broadcastText) ?: return
                broadcastText = ""
                onSendCommand(cmd)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = broadcastText,
                    onValueChange = { broadcastText = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    placeholder = {
                        FitText(stringResource(R.string.players_broadcast_server_message_say), style = MaterialTheme.typography.bodySmall)
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendBroadcast() }),
                )
                Surface(
                    onClick = { sendBroadcast() },
                    enabled = broadcastText.isNotBlank(),
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (broadcastText.isNotBlank()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.players_send_broadcast),
                            modifier = Modifier.size(19.dp),
                            tint = if (broadcastText.isNotBlank()) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                        )
                    }
                }
            }
        }
    }

    kickTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { kickTarget = null },
            containerColor = UiTokens.sheetContainerColor(),
            title = { Text(stringResource(R.string.players_kick_2, target)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.players_disconnects_from_the_server_immediately_they, target),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = kickReason,
                        onValueChange = { kickReason = it },
                        singleLine = true,
                        label = { FitText(stringResource(R.string.players_reason_optional)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        ServerPlayerActions.kickCommand(target, kickReason)?.let(onSendCommand)
                        kickTarget = null
                    },
                ) {
                    Text(stringResource(R.string.players_kick_3))
                }
            },
            dismissButton = {
                TextButton(onClick = { kickTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    banTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { banTarget = null },
            containerColor = UiTokens.sheetContainerColor(),
            title = { Text(stringResource(R.string.players_ban_2, target)) },
            text = {
                Text(
                    text = stringResource(R.string.players_adds_to_banlist_txt_and_disconnects, target),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        ServerPlayerActions.banCommand(target)?.let(onSendCommand)
                        banTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DangerRed,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.players_ban_3))
                }
            },
            dismissButton = {
                TextButton(onClick = { banTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    messageTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { messageTarget = null },
            containerColor = UiTokens.sheetContainerColor(),
            title = { Text(stringResource(R.string.players_message_2, target)) },
            text = {
                OutlinedTextField(
                    value = directMessage,
                    onValueChange = { directMessage = it },
                    singleLine = true,
                    label = { FitText(stringResource(R.string.players_server_chat_message)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        ServerPlayerActions.mentionPlayerCommand(target, directMessage)?.let(onSendCommand)
                        messageTarget = null
                    },
                    enabled = directMessage.isNotBlank(),
                ) {
                    Text(stringResource(R.string.console_send))
                }
            },
            dismissButton = {
                TextButton(onClick = { messageTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
