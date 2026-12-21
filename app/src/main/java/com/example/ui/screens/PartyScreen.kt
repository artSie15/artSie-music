package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.PartySessionState
import com.example.data.model.Track

@Composable
fun PartyScreen(
    partyState: PartySessionState,
    queue: List<Track>,
    currentIndex: Int,
    canUndoQueue: Boolean,
    onStartParty: () -> Unit,
    onJoinParty: (String, String) -> Unit,
    onLeaveParty: () -> Unit,
    onExportPartyQueue: () -> String,
    onRemoveFromQueue: (Int) -> Unit,
    onUndoQueue: () -> Unit,
    onPlayFromQueue: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var joinCode by remember { mutableStateOf("") }
    var peerName by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("party_screen"),
        contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 140.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Listen Together", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Privacy-first manual queue sharing and resilient party playback.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            if (partyState.isActive) "Room ${partyState.roomCode}" else "Party Session",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Text(partyState.statusNote, style = MaterialTheme.typography.bodyMedium)
                    partyState.lastError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }

                    if (partyState.isActive) {
                        Text(
                            "Connected: ${partyState.connectedPeers.joinToString(", ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val text = onExportPartyQueue()
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share artSie Party Queue"))
                            }) {
                                Icon(Icons.Filled.Share, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Share Queue")
                            }
                            OutlinedButton(onClick = onLeaveParty) {
                                Text("Leave Room")
                            }
                        }
                    } else {
                        Button(
                            onClick = onStartParty,
                            modifier = Modifier.fillMaxWidth().testTag("start_party_btn")
                        ) {
                            Text("Host Listen Together Session")
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = joinCode,
                                onValueChange = { joinCode = it },
                                label = { Text("Room Code") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = peerName,
                                onValueChange = { peerName = it },
                                label = { Text("Your Name") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedButton(
                            onClick = { onJoinParty(joinCode, peerName) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Join Room")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Shared Queue (${queue.size})", style = MaterialTheme.typography.titleMedium)
                if (canUndoQueue) {
                    OutlinedButton(onClick = onUndoQueue) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Undo Queue")
                    }
                }
            }
        }

        if (queue.isEmpty()) {
            item {
                Text(
                    "Queue is empty. Play any track from Home, Library, or Search to populate the shared party queue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            itemsIndexed(queue, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                val isCurrent = idx == currentIndex
                Surface(
                    color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = if (!isCurrent) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)) else null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${idx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Text("${track.artist} • ${track.formatBadge}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        IconButton(onClick = { onPlayFromQueue(track) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play track")
                        }
                        if (!isCurrent) {
                            IconButton(onClick = { onRemoveFromQueue(idx) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove from queue")
                            }
                        }
                    }
                }
            }
        }
    }
}
