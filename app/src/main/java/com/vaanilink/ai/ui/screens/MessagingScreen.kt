package com.vaanilink.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaanilink.ai.domain.model.ChatMessage
import com.vaanilink.ai.domain.model.CommunicationMode
import com.vaanilink.ai.domain.model.DeliveryStatus
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.ui.components.SectionHeader
import com.vaanilink.ai.ui.components.StatusBadge
import com.vaanilink.ai.ui.components.UnavailableStateBanner
import com.vaanilink.ai.ui.components.VaaniCard
import com.vaanilink.ai.ui.theme.RoyalBlue
import com.vaanilink.ai.ui.theme.StatusError
import com.vaanilink.ai.ui.theme.StatusSuccess
import com.vaanilink.ai.ui.theme.StatusWarning
import com.vaanilink.ai.ui.viewmodel.MessagingViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessagingScreen(
    viewModel: MessagingViewModel,
    onOpenDiscovery: () -> Unit = {},
    onOpenSos: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var messageInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader(
                title = "Peer Messaging",
                modifier = Modifier.weight(1f),
                subtitle = state.activePeerName?.let {
                    "Connected to $it via ${state.activeTransport.displayName}"
                } ?: "No active peer connection"
            )
            Button(
                onClick = onOpenSos,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StatusError,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = "Emergency SOS"
                )
                Text(" SOS")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CommunicationMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.communicationMode == mode,
                    onClick = { viewModel.setCommunicationMode(mode) },
                    label = { Text(mode.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        VaaniCard(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = when (state.activeSelection.selectedTransport) {
                            TransportType.BLUETOOTH_CLASSIC -> Icons.Rounded.Bluetooth
                            TransportType.WIFI_DIRECT -> Icons.Rounded.Wifi
                            TransportType.NONE -> Icons.Rounded.AutoAwesome
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = state.activeSelection.selectedTransport.displayName,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                StatusBadge(
                    label = state.communicationMode.label,
                    color = if (state.activeSelection.selectedTransport == TransportType.NONE) {
                        StatusWarning
                    } else {
                        StatusSuccess
                    }
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = state.activeSelection.explanation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            state.latestRecovery?.let { rec ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Recovery: ${rec.summary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (rec.recovered) StatusSuccess else StatusWarning
                )
            }
        }

        state.errorMessage?.let { error ->
            Spacer(modifier = Modifier.height(8.dp))
            VaaniCard(containerColor = StatusError.copy(alpha = 0.10f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusError,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { viewModel.dismissError() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            tint = StatusError
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (state.messages.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UnavailableStateBanner(
                        title = if (state.activeTransport == TransportType.NONE) {
                            "Messaging Unavailable Until Connected"
                        } else {
                            "Ready for Adaptive Peer Messaging"
                        },
                        description = if (state.activeTransport == TransportType.NONE) {
                            state.activeSelection.explanation
                        } else {
                            "Send a message using ${state.communicationMode.label} (${state.activeTransport.displayName})."
                        },
                        icon = Icons.Rounded.ChatBubbleOutline
                    )
                    if (state.activeTransport == TransportType.NONE) {
                        FilledTonalButton(
                            onClick = onOpenDiscovery,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Device Discovery to Connect Peer")
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        MessageBubble(
                            message = msg,
                            onRetry = { viewModel.retryMessage(msg.id) }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = messageInput,
                onValueChange = { messageInput = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        if (state.activeTransport == TransportType.NONE) {
                            "Connect a peer first..."
                        } else {
                            "Message via ${state.activeTransport.displayName}..."
                        }
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                enabled = state.activeTransport != TransportType.NONE
            )
            IconButton(
                onClick = {
                    viewModel.sendMessage(messageInput)
                    messageInput = ""
                },
                enabled = state.activeTransport != TransportType.NONE && messageInput.isNotBlank(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send message"
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    onRetry: () -> Unit
) {
    val alignment = if (message.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart
    val bubbleColor = if (message.isOutgoing) {
        RoyalBlue
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (message.isOutgoing) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 310.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isOutgoing) 18.dp else 4.dp,
                bottomEnd = if (message.isOutgoing) 4.dp else 18.dp
            ),
            color = bubbleColor
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!message.isOutgoing) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = contentColor
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val transportIcon = when (message.transport) {
                        TransportType.BLUETOOTH_CLASSIC -> Icons.Rounded.Bluetooth
                        TransportType.WIFI_DIRECT -> Icons.Rounded.Wifi
                        TransportType.NONE -> Icons.Rounded.ChatBubbleOutline
                    }
                    Icon(
                        imageVector = transportIcon,
                        contentDescription = message.transport.displayName,
                        tint = contentColor.copy(alpha = 0.85f),
                        modifier = Modifier.height(13.dp)
                    )
                    Text(
                        text = "${message.transport.displayName} • #${message.sequenceNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.82f)
                    )
                    Text(
                        text = "• ${formatter.format(Date(message.timestampMs))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.78f)
                    )
                }
                if (message.isOutgoing) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val statusIcon = when (message.deliveryStatus) {
                            DeliveryStatus.SENDING -> Icons.Rounded.Schedule
                            DeliveryStatus.SENT -> Icons.Rounded.Check
                            DeliveryStatus.DELIVERED -> Icons.Rounded.DoneAll
                            DeliveryStatus.FAILED -> Icons.Rounded.ErrorOutline
                        }
                        val statusDetail = buildString {
                            append(message.deliveryStatus.label)
                            if (message.retryCount > 0) append(" (Retry #${message.retryCount})")
                            message.ackLatencyMs?.let { append(" • $it ms") }
                        }
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = message.deliveryStatus.label,
                            tint = contentColor.copy(alpha = 0.92f),
                            modifier = Modifier.height(14.dp)
                        )
                        Text(
                            text = statusDetail,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.88f)
                        )
                        if (message.deliveryStatus == DeliveryStatus.FAILED) {
                            TextButton(onClick = onRetry) {
                                Text("Retry", color = Color.White)
                            }
                        }
                    }
                    message.recoveryNote?.let { note ->
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.86f)
                        )
                    }
                }
            }
        }
    }
}
