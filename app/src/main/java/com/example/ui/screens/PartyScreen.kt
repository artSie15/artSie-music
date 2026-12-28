package com.example.ui.screens

import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.GoogleAuthState
import com.example.data.model.PartySessionState
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun PartyScreen(
    partyState: PartySessionState,
    queue: List<Track>,
    currentIndex: Int,
    canUndoQueue: Boolean,
    authState: GoogleAuthState,
    serverUrl: String,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onUpdateServerUrl: (String) -> Unit,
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
    var showJoinDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var joinCode by remember { mutableStateOf("") }
    var peerName by remember { mutableStateOf("") }
    var serverInput by remember(serverUrl) { mutableStateOf(serverUrl) }
    var pingRefreshNonce by remember { mutableIntStateOf(0) }
    var measuredPingMs by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(serverUrl, pingRefreshNonce) {
        measuredPingMs = measureServerLatencyMs(serverUrl)
    }

    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val cardColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.48f)
    val cardBorder = BorderStroke(1.dp, onSurface.copy(alpha = 0.08f))
    val pingText = measuredPingMs?.let { stringResource(R.string.party_ping_ms, it) }
        ?: stringResource(R.string.party_ping_default)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("party_screen")
    ) {
        val containerMaxHeight = maxHeight
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 140.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .heightIn(min = (containerMaxHeight - 148.dp).coerceAtLeast(0.dp)),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top section: latency pill (no back button), heading, sign-in card
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable { pingRefreshNonce += 1 }
                                .testTag("party_ping_pill"),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, onSurface.copy(alpha = 0.52f))
                            ) {
                                Text(
                                    text = pingText,
                                    color = onSurface.copy(alpha = 0.92f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = stringResource(R.string.party_title),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp
                        ),
                        color = onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(16.dp))

                    // Account sign-in card
                    Surface(
                        onClick = {
                            if (authState.isSignedIn) {
                                showSignOutDialog = true
                            } else {
                                onSignInGoogle()
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        color = cardColor,
                        border = cardBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp)
                            .testTag("party_sign_in_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (authState.isSignedIn) {
                                    Icons.Rounded.VerifiedUser
                                } else {
                                    Icons.AutoMirrored.Rounded.Login
                                },
                                contentDescription = stringResource(R.string.party_cd_sign_in),
                                tint = onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (authState.isSignedIn) {
                                        authState.accountLabel?.takeIf { it.isNotBlank() }
                                            ?: stringResource(R.string.party_sign_in_title)
                                    } else {
                                        stringResource(R.string.party_sign_in_title)
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 16.sp
                                    ),
                                    color = onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (authState.isSignedIn) {
                                        stringResource(
                                            R.string.party_signed_in_subtitle,
                                            authState.accountLabel?.takeIf { it.isNotBlank() } ?: "Google"
                                        )
                                    } else {
                                        stringResource(R.string.party_signed_out_subtitle)
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = stringResource(R.string.party_cd_chevron),
                                tint = onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = stringResource(R.string.party_account_helper),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        ),
                        color = onSurfaceVariant.copy(alpha = 0.86f)
                    )
                }

                // Center hero section (or active session + queue when inside a party)
                if (partyState.isActive) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = cardColor,
                            border = cardBorder,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Groups,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Room ${partyState.roomCode}",
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = onSurface
                                    )
                                }
                                Text(
                                    text = partyState.statusNote,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = onSurfaceVariant
                                )
                                partyState.lastError?.let { err ->
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                if (partyState.connectedPeers.isNotEmpty()) {
                                    Text(
                                        text = "Connected: ${partyState.connectedPeers.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val text = onExportPartyQueue()
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, text)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(intent, "Share artSie Party Queue")
                                            )
                                        },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("party_share_queue_btn")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share Queue", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = onLeaveParty,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("party_leave_btn")
                                    ) {
                                        Text("Leave", maxLines = 1)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Shared Queue (${queue.size})",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = onSurface
                            )
                            if (canUndoQueue) {
                                OutlinedButton(
                                    onClick = onUndoQueue,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Undo")
                                }
                            }
                        }

                        if (queue.isEmpty()) {
                            Text(
                                text = "Queue is empty. Play any track to populate the shared party queue.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                queue.forEachIndexed { idx, track ->
                                    val isCurrent = idx == currentIndex
                                    Surface(
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                        } else {
                                            cardColor
                                        },
                                        contentColor = onSurface,
                                        border = if (!isCurrent) cardBorder else null,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.width(26.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = track.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${track.artist} • ${track.formatBadge}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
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
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Soft radial glow behind centered circular person icon
                        Box(
                            modifier = Modifier.size(210.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                onSurface.copy(alpha = 0.16f),
                                                onSurface.copy(alpha = 0.05f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                            Surface(
                                shape = CircleShape,
                                color = onSurface.copy(alpha = 0.10f),
                                border = BorderStroke(1.5.dp, onSurface.copy(alpha = 0.15f)),
                                modifier = Modifier.size(106.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = stringResource(R.string.party_cd_person),
                                        tint = onSurface.copy(alpha = 0.62f),
                                        modifier = Modifier.size(46.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Text(
                            text = stringResource(R.string.party_hero_title),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp
                            ),
                            color = onSurface,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.party_hero_subtitle),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            ),
                            color = onSurfaceVariant.copy(alpha = 0.88f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 330.dp)
                        )

                        Spacer(Modifier.height(26.dp))

                        val createContainer = if (authState.isSignedIn) {
                            onSurface
                        } else {
                            onSurface.copy(alpha = 0.14f)
                        }
                        val createContent = if (authState.isSignedIn) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            onSurface.copy(alpha = 0.45f)
                        }

                        Button(
                            onClick = {
                                if (authState.isSignedIn) {
                                    onStartParty()
                                } else {
                                    onSignInGoogle()
                                }
                            },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = createContainer,
                                contentColor = createContent
                            ),
                            contentPadding = PaddingValues(vertical = 16.dp, horizontal = 24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .testTag("start_party_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.party_create_button),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                maxLines = 1
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        TextButton(
                            onClick = { showJoinDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("party_join_existing_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.party_join_existing),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = onSurface.copy(alpha = 0.82f)
                            )
                        }

                        partyState.lastError?.let { err ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Bottom section: Use your own server
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.party_server_section_header),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.8.sp
                        ),
                        color = onSurfaceVariant.copy(alpha = 0.82f),
                        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                    )

                    Surface(
                        onClick = {
                            serverInput = serverUrl
                            showServerDialog = true
                        },
                        shape = RoundedCornerShape(18.dp),
                        color = cardColor,
                        border = cardBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp)
                            .testTag("party_custom_server_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = stringResource(R.string.party_cd_server),
                                tint = onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.party_server_title),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 16.sp
                                    ),
                                    color = onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (serverUrl.isBlank()) {
                                        stringResource(R.string.party_server_default_subtitle)
                                    } else {
                                        serverUrl
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = stringResource(R.string.party_cd_chevron),
                                tint = onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = stringResource(R.string.party_server_helper),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        ),
                        color = onSurfaceVariant.copy(alpha = 0.86f)
                    )
                }
            }
        }
    }

    if (showJoinDialog) {
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            title = { Text(stringResource(R.string.party_join_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { joinCode = it },
                        label = { Text(stringResource(R.string.party_join_code_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("party_join_code_input")
                    )
                    OutlinedTextField(
                        value = peerName,
                        onValueChange = { peerName = it },
                        label = { Text(stringResource(R.string.party_join_name_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("party_join_name_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJoinDialog = false
                        onJoinParty(joinCode, peerName)
                    },
                    enabled = joinCode.isNotBlank(),
                    modifier = Modifier.testTag("party_join_confirm_btn")
                ) {
                    Text(stringResource(R.string.party_join_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) {
                    Text(stringResource(R.string.party_cancel))
                }
            }
        )
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text(stringResource(R.string.party_server_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = serverInput,
                        onValueChange = { serverInput = it },
                        placeholder = { Text(stringResource(R.string.party_server_dialog_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("party_server_url_input")
                    )
                    Text(
                        text = stringResource(R.string.party_server_helper),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showServerDialog = false
                        onUpdateServerUrl(serverInput.trim())
                    },
                    modifier = Modifier.testTag("party_server_save_btn")
                ) {
                    Text(stringResource(R.string.party_server_dialog_save))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (serverUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                showServerDialog = false
                                serverInput = ""
                                onUpdateServerUrl("")
                            }
                        ) {
                            Text(stringResource(R.string.party_server_dialog_reset))
                        }
                    }
                    TextButton(onClick = { showServerDialog = false }) {
                        Text(stringResource(R.string.party_cancel))
                    }
                }
            }
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text(stringResource(R.string.party_sign_out_title)) },
            text = { Text(stringResource(R.string.party_sign_out_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        onSignOutGoogle()
                    },
                    modifier = Modifier.testTag("party_sign_out_confirm_btn")
                ) {
                    Text(stringResource(R.string.party_sign_out_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text(stringResource(R.string.party_cancel))
                }
            }
        )
    }
}

private suspend fun measureServerLatencyMs(rawUrl: String): Int? = withContext(Dispatchers.IO) {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return@withContext null
    val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        "https://$trimmed"
    }
    var conn: HttpURLConnection? = null
    try {
        val url = URL(normalized)
        val start = SystemClock.elapsedRealtime()
        conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 2500
            readTimeout = 2500
            instanceFollowRedirects = true
        }
        conn.connect()
        conn.responseCode
        val elapsed = (SystemClock.elapsedRealtime() - start).toInt()
        elapsed.coerceAtLeast(1)
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}
