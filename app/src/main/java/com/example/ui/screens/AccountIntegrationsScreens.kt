package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.DiscordArtworkSource
import com.example.data.local.DiscordStatusType
import com.example.data.local.GoogleAuthState
import com.example.data.local.IntegrationsStore
import com.example.data.local.IntegrationsUiState
import com.example.data.remote.SpotifyPlaylistSummary
import com.example.ui.components.LiquidGlassCard
import com.example.ui.theme.themeGradientBorderStroke

// ---- Shared Transparent Wallpaper-See-Through Components ----

@Composable
private fun IntegrationBackButton(
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = "Back",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun TransparentIntegrationCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = themeGradientBorderStroke(),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
    ) {
        content()
    }
}

@Composable
private fun IntegrationSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(
            letterSpacing = 1.1.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp)
    )
}

@Composable
private fun IntegrationCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp)
    )
}

@Composable
private fun SpotifyMarkIcon(
    size: Dp = 26.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = w * 0.48f
        drawCircle(color = tint, radius = r, center = Offset(w / 2f, h / 2f))
        val cutColor = Color.Black.copy(alpha = 0.85f)
        // Three subtle wave arcs
        val stroke1 = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
        val stroke2 = Stroke(width = w * 0.075f, cap = StrokeCap.Round)
        val stroke3 = Stroke(width = w * 0.065f, cap = StrokeCap.Round)
        drawArc(
            color = cutColor,
            startAngle = 212f,
            sweepAngle = 116f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.25f),
            size = Size(w * 0.68f, h * 0.56f),
            style = stroke1
        )
        drawArc(
            color = cutColor,
            startAngle = 214f,
            sweepAngle = 112f,
            useCenter = false,
            topLeft = Offset(w * 0.21f, h * 0.40f),
            size = Size(w * 0.58f, h * 0.46f),
            style = stroke2
        )
        drawArc(
            color = cutColor,
            startAngle = 216f,
            sweepAngle = 108f,
            useCenter = false,
            topLeft = Offset(w * 0.26f, h * 0.54f),
            size = Size(w * 0.48f, h * 0.36f),
            style = stroke3
        )
    }
}

@Composable
private fun DiscordMarkIcon(
    size: Dp = 26.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val body = Path().apply {
            moveTo(w * 0.22f, h * 0.24f)
            quadraticTo(w * 0.50f, h * 0.16f, w * 0.78f, h * 0.24f)
            cubicTo(w * 0.90f, h * 0.40f, w * 0.92f, h * 0.62f, w * 0.84f, h * 0.76f)
            quadraticTo(w * 0.72f, h * 0.84f, w * 0.60f, h * 0.79f)
            lineTo(w * 0.56f, h * 0.72f)
            quadraticTo(w * 0.50f, h * 0.75f, w * 0.44f, h * 0.72f)
            lineTo(w * 0.40f, h * 0.79f)
            quadraticTo(w * 0.28f, h * 0.84f, w * 0.16f, h * 0.76f)
            cubicTo(w * 0.08f, h * 0.62f, w * 0.10f, h * 0.40f, w * 0.22f, h * 0.24f)
            close()
        }
        drawPath(path = body, color = tint)
        val eyeColor = Color.Black.copy(alpha = 0.85f)
        drawOval(
            color = eyeColor,
            topLeft = Offset(w * 0.30f, h * 0.43f),
            size = Size(w * 0.14f, h * 0.16f)
        )
        drawOval(
            color = eyeColor,
            topLeft = Offset(w * 0.56f, h * 0.43f),
            size = Size(w * 0.14f, h * 0.16f)
        )
    }
}

// ---- 1. Account & integrations (Hub Screen) ----

@Composable
fun AccountIntegrationsScreen(
    authState: GoogleAuthState,
    integrationsState: IntegrationsUiState,
    isBusy: Boolean,
    onBack: () -> Unit,
    onGoogleAction: () -> Unit,
    onOpenSpotify: () -> Unit,
    onOpenDiscord: () -> Unit,
    onToggleListenBrainz: (Boolean) -> Unit,
    onSaveListenBrainzToken: (String, (Boolean) -> Unit) -> Unit,
    onDisconnectListenBrainz: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    var showListenBrainzDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 140.dp)
            .testTag("account_integrations_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        IntegrationBackButton(
            onClick = onBack,
            testTag = "account_integrations_back_button"
        )

        Text(
            text = "Account & integrations",
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        // Google account card
        TransparentIntegrationCard(
            onClick = onGoogleAction,
            modifier = Modifier.testTag("integrations_google_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PersonOutline,
                        contentDescription = null,
                        tint = if (authState.isSignedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (authState.isSignedIn) {
                            authState.accountLabel ?: "Google Account"
                        } else {
                            "Not signed in"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (authState.isSignedIn) {
                            "Signed in • Tap to sign out"
                        } else {
                            "Tap to sign in with Google"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Spotify section
        IntegrationSectionLabel("Spotify")
        TransparentIntegrationCard(
            onClick = onOpenSpotify,
            modifier = Modifier.testTag("integrations_spotify_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                SpotifyMarkIcon(size = 28.dp, tint = MaterialTheme.colorScheme.onSurface)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Spotify",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = if (integrationsState.isSpotifyConnected) {
                            integrationsState.spotifyDisplayName ?: "Connected"
                        } else {
                            "Tap to connect"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (integrationsState.isSpotifyConnected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IntegrationCaption("Sign in to load your playlists. Playback uses YouTube Music.")

        // Discord Rich Presence section
        IntegrationSectionLabel("Rich Presence")
        TransparentIntegrationCard(
            onClick = onOpenDiscord,
            modifier = Modifier.testTag("integrations_discord_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                DiscordMarkIcon(size = 28.dp, tint = MaterialTheme.colorScheme.onSurface)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Discord",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = when {
                            integrationsState.isDiscordConnected && integrationsState.discordPresenceEnabled ->
                                integrationsState.discordDisplayName ?: "Connected"
                            integrationsState.isDiscordConnected ->
                                "${integrationsState.discordDisplayName ?: "Connected"} • Paused"
                            else -> "Tap to connect"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (integrationsState.isDiscordConnected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IntegrationCaption("Show what you are playing on your Discord profile.")

        // ListenBrainz Scrobbling section
        IntegrationSectionLabel("Scrobbling")
        TransparentIntegrationCard(
            onClick = { showListenBrainzDialog = true },
            modifier = Modifier.testTag("integrations_listenbrainz_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Cloud,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ListenBrainz",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = if (integrationsState.isListenBrainzConnected) {
                            integrationsState.listenBrainzUsername ?: "Connected"
                        } else {
                            "Enter a token to enable"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (integrationsState.isListenBrainzConnected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(
                    checked = integrationsState.listenBrainzEnabled,
                    onCheckedChange = { wantEnabled ->
                        if (!integrationsState.isListenBrainzConnected) {
                            showListenBrainzDialog = true
                        } else {
                            onToggleListenBrainz(wantEnabled)
                        }
                    },
                    modifier = Modifier.testTag("integrations_listenbrainz_switch")
                )
            }
        }
        IntegrationCaption("Scrobble your listens to ListenBrainz.")
    }

    if (showListenBrainzDialog) {
        ListenBrainzTokenDialog(
            isConnected = integrationsState.isListenBrainzConnected,
            username = integrationsState.listenBrainzUsername,
            isBusy = isBusy,
            onSave = { token ->
                onSaveListenBrainzToken(token) { ok ->
                    if (ok) showListenBrainzDialog = false
                }
            },
            onDisconnect = {
                onDisconnectListenBrainz()
                showListenBrainzDialog = false
            },
            onDismiss = { showListenBrainzDialog = false }
        )
    }
}

// ---- 2. Spotify Sub-Screen ----

@Composable
fun SpotifyIntegrationScreen(
    integrationsState: IntegrationsUiState,
    playlists: List<SpotifyPlaylistSummary>,
    isBusy: Boolean,
    onBack: () -> Unit,
    onOpenWebSignIn: () -> Unit,
    onOpenSetup: () -> Unit,
    onLoadPlaylists: () -> Unit,
    onImportPlaylist: (SpotifyPlaylistSummary) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("spotify_integration_screen"),
        contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 140.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            IntegrationBackButton(
                onClick = onBack,
                testTag = "spotify_integration_back_button"
            )
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                SpotifyMarkIcon(size = 40.dp, tint = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = "Spotify",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        item {
            Text(
                text = "Sign in to load your playlists. Playback uses YouTube Music.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!integrationsState.isSpotifyConnected) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onOpenWebSignIn,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("spotify_signin_button")
                    ) {
                        Text(
                            text = "Sign in with Spotify",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenSetup,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("spotify_use_spdc_button")
                    ) {
                        Text(
                            text = "Use sp_dc token",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }
        } else {
            item {
                TransparentIntegrationCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Connected as ${integrationsState.spotifyDisplayName ?: "Spotify Account"}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Session encrypted on-device with Android Keystore",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onLoadPlaylists,
                                enabled = !isBusy,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("spotify_load_playlists_button")
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Load Playlists")
                                }
                            }
                            OutlinedButton(
                                onClick = onDisconnect,
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("spotify_disconnect_button")
                            ) {
                                Text("Disconnect")
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onOpenSetup,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("spotify_open_setup_button")
                ) {
                    Text("Canvas & sp_dc token settings")
                }
            }

            if (playlists.isNotEmpty()) {
                item {
                    IntegrationSectionLabel("Your playlists (${playlists.size})")
                }
                items(playlists, key = { it.id }) { pl ->
                    TransparentIntegrationCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${pl.trackCount} tracks" + (pl.ownerName?.let { " • $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { onImportPlaylist(pl) },
                                enabled = !isBusy,
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("spotify_import_playlist_${pl.id}")
                            ) {
                                Text("Import")
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- 3. Set up Spotify (Canvas toggles + sp_dc token) ----

@Composable
fun SpotifySetupScreen(
    integrationsState: IntegrationsUiState,
    isBusy: Boolean,
    onBack: () -> Unit,
    onToggleDisableCanvas: (Boolean) -> Unit,
    onTogglePrioritizeCanvas: (Boolean) -> Unit,
    onSaveSpDc: (String, (Boolean) -> Unit) -> Unit,
    onClearSpDc: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 140.dp)
            .testTag("spotify_setup_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IntegrationBackButton(
                onClick = onBack,
                testTag = "spotify_setup_back_button"
            )
            Text(
                text = "Set up Spotify",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Text(
            text = "To use Spotify Canvas, provide your Spotify sp_dc cookie.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        TransparentIntegrationCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleDisableCanvas(!integrationsState.disableSpotifyCanvas) }
                        .padding(vertical = 12.dp)
                        .testTag("spotify_disable_canvas_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.HideImage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Disable Spotify Canvas",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                        )
                        Text(
                            text = "Never use Spotify Canvas. Animated artwork comes from the other sources instead",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = integrationsState.disableSpotifyCanvas,
                        onCheckedChange = onToggleDisableCanvas,
                        modifier = Modifier.testTag("spotify_disable_canvas_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTogglePrioritizeCanvas(!integrationsState.prioritizeSpotifyCanvas) }
                        .padding(vertical = 12.dp)
                        .testTag("spotify_prioritize_canvas_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Prioritize Spotify Canvas",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                        )
                        Text(
                            text = "Try Spotify before Apple Music and other animated cover providers",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = integrationsState.prioritizeSpotifyCanvas,
                        onCheckedChange = onTogglePrioritizeCanvas,
                        modifier = Modifier.testTag("spotify_prioritize_canvas_switch")
                    )
                }
            }
        }

        Text(
            text = "1. Sign in at open.spotify.com in a browser.\n" +
                "2. Open Developer Tools, then Application and Cookies.\n" +
                "3. Copy the value of the sp_dc cookie.\n" +
                "4. Paste it below.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 22.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        OutlinedTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it },
            label = { Text("sp_dc token") },
            placeholder = { Text(if (integrationsState.isSpotifyConnected) "Saved encrypted (paste to replace)" else "sp_dc token") },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(
                        imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showToken) "Hide token" else "Show token"
                    )
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("spotify_spdc_input")
        )

        Button(
            onClick = {
                onSaveSpDc(tokenInput) { ok ->
                    if (ok) {
                        tokenInput = ""
                        onBack()
                    }
                }
            },
            enabled = !isBusy && tokenInput.isNotBlank(),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.onSurface,
                contentColor = MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("spotify_spdc_save_button")
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.surface
                )
            } else {
                Text(
                    text = "Save",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }

        if (integrationsState.isSpotifyConnected) {
            OutlinedButton(
                onClick = onClearSpDc,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("spotify_spdc_clear_button")
            ) {
                Text("Clear saved sp_dc token")
            }
        }
    }
}

// ---- 4. Discord Rich Presence Screen ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscordIntegrationScreen(
    integrationsState: IntegrationsUiState,
    isBusy: Boolean,
    onBack: () -> Unit,
    onOpenWebSignIn: () -> Unit,
    onSaveToken: (String, (Boolean) -> Unit) -> Unit,
    onDisconnect: () -> Unit,
    onDismissWarning: () -> Unit,
    onUpdatePrefs: (
        presenceEnabled: Boolean?,
        leadWithSong: Boolean?,
        showAudioQuality: Boolean?,
        showOutputDevice: Boolean?,
        artworkSource: DiscordArtworkSource?,
        customCardEnabled: Boolean?,
        customStatus: DiscordStatusType?,
        customWording: String?,
        button1Label: String?,
        button1Url: String?,
        button2Label: String?,
        button2Url: String?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    var showTokenDialog by remember { mutableStateOf(false) }
    var showArtworkPicker by remember { mutableStateOf(false) }

    val connected = integrationsState.isDiscordConnected

    // Local draft fields for custom card editor
    var wordingDraft by remember(integrationsState.discordCustomWording) {
        mutableStateOf(integrationsState.discordCustomWording)
    }
    var btn1LabelDraft by remember(integrationsState.discordButton1Label) {
        mutableStateOf(integrationsState.discordButton1Label)
    }
    var btn1UrlDraft by remember(integrationsState.discordButton1Url) {
        mutableStateOf(integrationsState.discordButton1Url)
    }
    var btn2LabelDraft by remember(integrationsState.discordButton2Label) {
        mutableStateOf(integrationsState.discordButton2Label)
    }
    var btn2UrlDraft by remember(integrationsState.discordButton2Url) {
        mutableStateOf(integrationsState.discordButton2Url)
    }
    val btn1UrlValid = IntegrationsStore.isValidOptionalHttpUrl(btn1UrlDraft)
    val btn2UrlValid = IntegrationsStore.isValidOptionalHttpUrl(btn2UrlDraft)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 140.dp)
            .testTag("discord_integration_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        IntegrationBackButton(
            onClick = onBack,
            testTag = "discord_integration_back_button"
        )

        Text(
            text = "Discord",
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        // Connection card
        TransparentIntegrationCard(
            onClick = { if (connected) onDisconnect() else onOpenWebSignIn() },
            modifier = Modifier.testTag("discord_connect_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
                ) {
                    DiscordMarkIcon(
                        size = 26.dp,
                        tint = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (connected) {
                            integrationsState.discordDisplayName ?: "Connected"
                        } else {
                            "Not connected"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = if (connected) "Tap to disconnect" else "Tap to sign in with Discord",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Enter a token instead card
        TransparentIntegrationCard(
            onClick = { showTokenDialog = true },
            modifier = Modifier.testTag("discord_enter_token_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enter a token instead",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Use this if the login page does not load",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        IntegrationCaption("Signing in opens Discord's login page. Nothing is typed into artSie.")

        // Dismissible warning card
        AnimatedVisibility(
            visible = !integrationsState.discordWarningDismissed,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            TransparentIntegrationCard(
                modifier = Modifier.testTag("discord_warning_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Discord does not offer an API that lets apps set your presence, so this feature signs in as your account and uses Discord's protocol. Your token stays encrypted on this device and is sent only to Discord. It grants access to your full account, and account automation violates Discord's terms. Use it only if you accept that risk.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 19.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onDismissWarning,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("discord_warning_got_it_button")
                        ) {
                            Text(
                                text = "Got it",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Grouped RICH PRESENCE card
        IntegrationSectionLabel("Rich Presence")
        TransparentIntegrationCard(
            modifier = Modifier
                .alpha(if (connected) 1f else 0.62f)
                .testTag("discord_presence_group_card")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                DiscordSwitchRow(
                    icon = { DiscordMarkIcon(size = 22.dp, tint = MaterialTheme.colorScheme.onSurface) },
                    title = "Show what I am playing",
                    subtitle = if (connected) "Updates your Discord listening status" else "Connect an account first",
                    checked = integrationsState.discordPresenceEnabled,
                    enabled = connected,
                    onCheckedChange = { onUpdatePrefs(it, null, null, null, null, null, null, null, null, null, null, null) },
                    testTag = "discord_show_playing_switch"
                )
                DiscordRowDivider()
                DiscordSwitchRow(
                    icon = { Icon(Icons.Filled.LocalOffer, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    title = "Lead with the song",
                    subtitle = "Puts the title on the bold line instead of the artist",
                    checked = integrationsState.discordLeadWithSong,
                    enabled = connected,
                    onCheckedChange = { onUpdatePrefs(null, it, null, null, null, null, null, null, null, null, null, null) },
                    testTag = "discord_lead_song_switch"
                )
                DiscordRowDivider()
                DiscordSwitchRow(
                    icon = { Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    title = "Show audio quality",
                    subtitle = "Hi-Res, lossless and Dolby specs on the presence card",
                    checked = integrationsState.discordShowAudioQuality,
                    enabled = connected,
                    onCheckedChange = { onUpdatePrefs(null, null, it, null, null, null, null, null, null, null, null, null) },
                    testTag = "discord_show_quality_switch"
                )
                DiscordRowDivider()
                DiscordSwitchRow(
                    icon = { Icon(Icons.Filled.Headphones, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    title = "Show output device",
                    subtitle = "Connected USB DAC or Bluetooth device on the card",
                    checked = integrationsState.discordShowOutputDevice,
                    enabled = connected,
                    onCheckedChange = { onUpdatePrefs(null, null, null, it, null, null, null, null, null, null, null, null) },
                    testTag = "discord_show_output_switch"
                )
                DiscordRowDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = connected) { showArtworkPicker = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("discord_artwork_source_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Filled.Album, contentDescription = null, modifier = Modifier.size(22.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Album artwork source",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Online catalog used for local track covers",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = integrationsState.discordArtworkSource.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DiscordRowDivider()
                DiscordSwitchRow(
                    icon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    title = "Customize the card",
                    subtitle = "Status, wording and both buttons",
                    checked = integrationsState.discordCustomCardEnabled,
                    enabled = connected,
                    onCheckedChange = { onUpdatePrefs(null, null, null, null, null, it, null, null, null, null, null, null) },
                    testTag = "discord_customize_card_switch"
                )

                AnimatedVisibility(visible = connected && integrationsState.discordCustomCardEnabled) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Status",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            DiscordStatusType.entries.forEach { status ->
                                FilterChip(
                                    selected = integrationsState.discordCustomStatus == status,
                                    onClick = {
                                        onUpdatePrefs(null, null, null, null, null, null, status, null, null, null, null, null)
                                    },
                                    label = { Text(status.label) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }

                        OutlinedTextField(
                            value = wordingDraft,
                            onValueChange = { wordingDraft = it.take(100) },
                            label = { Text("Wording ({title}, {artist}, {album})") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = btn1LabelDraft,
                            onValueChange = { btn1LabelDraft = it.take(32) },
                            label = { Text("Button 1 label") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = btn1UrlDraft,
                            onValueChange = { btn1UrlDraft = it.take(512) },
                            label = { Text("Button 1 URL (https://...)") },
                            isError = !btn1UrlValid,
                            singleLine = true,
                            supportingText = if (!btn1UrlValid) {
                                { Text("Enter an http:// or https:// URL") }
                            } else null,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = btn2LabelDraft,
                            onValueChange = { btn2LabelDraft = it.take(32) },
                            label = { Text("Button 2 label") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = btn2UrlDraft,
                            onValueChange = { btn2UrlDraft = it.take(512) },
                            label = { Text("Button 2 URL (https://...)") },
                            isError = !btn2UrlValid,
                            singleLine = true,
                            supportingText = if (!btn2UrlValid) {
                                { Text("Enter an http:// or https:// URL") }
                            } else null,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                onUpdatePrefs(
                                    null, null, null, null, null, null, null,
                                    wordingDraft, btn1LabelDraft, btn1UrlDraft, btn2LabelDraft, btn2UrlDraft
                                )
                            },
                            enabled = btn1UrlValid && btn2UrlValid,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("discord_custom_card_save_button")
                        ) {
                            Text("Save card customization")
                        }
                    }
                }
            }
        }
    }

    if (showTokenDialog) {
        TokenInputModalDialog(
            title = "Enter Discord Token",
            description = "Stored encrypted on this device with Android Keystore and sent only to Discord.",
            placeholder = "Paste Discord user token",
            isBusy = isBusy,
            isConnected = connected,
            confirmLabel = "Connect",
            onConfirm = { token ->
                onSaveToken(token) { ok ->
                    if (ok) showTokenDialog = false
                }
            },
            onDisconnect = {
                onDisconnect()
                showTokenDialog = false
            },
            onDismiss = { showTokenDialog = false }
        )
    }

    if (showArtworkPicker) {
        Dialog(onDismissRequest = { showArtworkPicker = false }) {
            LiquidGlassCard(
                cornerRadius = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
            ) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Album artwork source",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                        DiscordArtworkSource.entries.forEach { source ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onUpdatePrefs(null, null, null, null, source, null, null, null, null, null, null, null)
                                        showArtworkPicker = false
                                    }
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(
                                    selected = integrationsState.discordArtworkSource == source,
                                    onClick = {
                                        onUpdatePrefs(null, null, null, null, source, null, null, null, null, null, null, null)
                                        showArtworkPicker = false
                                    }
                                )
                                Text(source.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscordSwitchRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        icon()
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun DiscordRowDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

// ---- 5. ListenBrainz & Shared Token Dialogs ----

@Composable
private fun ListenBrainzTokenDialog(
    isConnected: Boolean,
    username: String?,
    isBusy: Boolean,
    onSave: (String) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val desc = if (isConnected && !username.isNullOrBlank()) {
        "Connected as $username. Paste a new ListenBrainz user token to replace it, or disconnect below."
    } else {
        "Paste your ListenBrainz user token from listenbrainz.org/settings. It is encrypted on-device with Android Keystore."
    }
    TokenInputModalDialog(
        title = "ListenBrainz",
        description = desc,
        placeholder = "User token",
        isBusy = isBusy,
        isConnected = isConnected,
        confirmLabel = "Verify & Save",
        onConfirm = onSave,
        onDisconnect = onDisconnect,
        onDismiss = onDismiss
    )
}

@Composable
private fun TokenInputModalDialog(
    title: String,
    description: String,
    placeholder: String,
    isBusy: Boolean,
    isConnected: Boolean,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 26.dp,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp)
                .testTag("integration_token_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text(placeholder) },
                        singleLine = true,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { visible = !visible }) {
                                Icon(
                                    imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (visible) "Hide token" else "Show token"
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("integration_token_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isConnected) {
                            TextButton(
                                onClick = onDisconnect,
                                enabled = !isBusy,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Disconnect", color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = { onConfirm(input) },
                                enabled = !isBusy && input.isNotBlank(),
                                shape = CircleShape,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("integration_token_confirm_button")
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Text(confirmLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
