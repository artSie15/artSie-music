package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import com.example.R
import com.example.data.local.DiscordArtworkSource
import com.example.data.local.DiscordStatusType
import com.example.data.local.GoogleAuthState
import com.example.data.local.IntegrationsUiState
import com.example.data.model.AddonServer
import com.example.data.model.AudioCodec
import com.example.data.model.DacProfile
import com.example.data.model.DownloadLocationMode
import com.example.data.model.KeepScreenOnMode
import com.example.data.model.LibraryFastScrollMode
import com.example.data.model.NowPlayingSkin
import com.example.data.model.SpeakerDesign
import com.example.data.model.ThemeMode
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.model.VinylFinish
import com.example.data.remote.SpotifyPlaylistSummary
import java.util.Locale
import com.example.data.repository.DownloadTemplateEngine
import com.example.ui.components.BuyMeACoffeeDialog
import com.example.ui.components.CustomColorPickerDialog
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.WallpaperBackgroundLayer
import com.example.ui.theme.CustomColorRole
import com.example.ui.theme.LocalThemePalette
import com.example.ui.theme.argbLongToOpaqueColor
import com.example.ui.theme.colorToOpaqueArgbLong
import com.example.ui.theme.themeGradientBorderStroke

private enum class SettingsSubScreen {
    MAIN,
    ACCOUNT_INTEGRATIONS,
    SPOTIFY,
    SPOTIFY_SETUP,
    DISCORD
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    prefs: UserPreferences,
    authState: GoogleAuthState,
    dacProfiles: List<DacProfile>,
    addonServers: List<AddonServer>,
    diagnosticLogs: List<String>,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onPickWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onResetDefaultWallpaper: () -> Unit,
    onPickDownloadSafFolder: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onAddAddonServer: (String, String) -> Unit,
    onDeleteAddonServer: (AddonServer) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onExportDiagnostics: () -> String,
    sleepTimerRemainingMs: Long? = null,
    onSetSleepTimerMinutes: (Int?) -> Unit = {},
    songCacheBytes: Long = 0L,
    imageCacheBytes: Long = 0L,
    onRefreshStorageStats: () -> Unit = {},
    onClearSongCache: () -> Unit = {},
    onClearImageCache: () -> Unit = {},
    integrationsState: IntegrationsUiState = IntegrationsUiState(),
    integrationBusy: Boolean = false,
    spotifyPlaylists: List<SpotifyPlaylistSummary> = emptyList(),
    onOpenSpotifyWebSignIn: () -> Unit = {},
    onSaveSpotifySpDc: (String, (Boolean) -> Unit) -> Unit = { _, _ -> },
    onDisconnectSpotify: () -> Unit = {},
    onToggleDisableSpotifyCanvas: (Boolean) -> Unit = {},
    onTogglePrioritizeSpotifyCanvas: (Boolean) -> Unit = {},
    onLoadSpotifyPlaylists: () -> Unit = {},
    onImportSpotifyPlaylist: (SpotifyPlaylistSummary) -> Unit = {},
    onOpenDiscordWebSignIn: () -> Unit = {},
    onSaveDiscordToken: (String, (Boolean) -> Unit) -> Unit = { _, _ -> },
    onDisconnectDiscord: () -> Unit = {},
    onDismissDiscordWarning: () -> Unit = {},
    onUpdateDiscordPrefs: (
        Boolean?, Boolean?, Boolean?, Boolean?,
        DiscordArtworkSource?, Boolean?, DiscordStatusType?, String?,
        String?, String?, String?, String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onToggleListenBrainz: (Boolean) -> Unit = {},
    onSaveListenBrainzToken: (String, (Boolean) -> Unit) -> Unit = { _, _ -> },
    onDisconnectListenBrainz: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var settingsSubScreen by remember { mutableStateOf(SettingsSubScreen.MAIN) }
    var settingsQuery by remember { mutableStateOf("") }
    var serverName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf("") }
    var lastLogPath by remember { mutableStateOf<String?>(null) }
    var showVinylAppearance by remember { mutableStateOf(false) }
    var showSpeakerAppearance by remember { mutableStateOf(false) }
    var showNowPlayingSkinSettings by remember { mutableStateOf(false) }
    var showWallpaperSettings by remember { mutableStateOf(false) }
    var showEqualizerStudio by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showBuyMeACoffee by remember { mutableStateOf(false) }
    var downloadsExpanded by remember { mutableStateOf(false) }
    var editingColorTarget by remember { mutableStateOf<Pair<CustomColorRole, Color>?>(null) }
    val activePalette = LocalThemePalette.current

    when (settingsSubScreen) {
        SettingsSubScreen.ACCOUNT_INTEGRATIONS -> {
            AccountIntegrationsScreen(
                authState = authState,
                integrationsState = integrationsState,
                isBusy = integrationBusy,
                onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                onGoogleAction = {
                    if (authState.isSignedIn) onSignOutGoogle() else onSignInGoogle()
                },
                onOpenSpotify = { settingsSubScreen = SettingsSubScreen.SPOTIFY },
                onOpenDiscord = { settingsSubScreen = SettingsSubScreen.DISCORD },
                onToggleListenBrainz = onToggleListenBrainz,
                onSaveListenBrainzToken = onSaveListenBrainzToken,
                onDisconnectListenBrainz = onDisconnectListenBrainz,
                modifier = modifier
            )
            return
        }
        SettingsSubScreen.SPOTIFY -> {
            SpotifyIntegrationScreen(
                integrationsState = integrationsState,
                playlists = spotifyPlaylists,
                isBusy = integrationBusy,
                onBack = { settingsSubScreen = SettingsSubScreen.ACCOUNT_INTEGRATIONS },
                onOpenWebSignIn = onOpenSpotifyWebSignIn,
                onOpenSetup = { settingsSubScreen = SettingsSubScreen.SPOTIFY_SETUP },
                onLoadPlaylists = onLoadSpotifyPlaylists,
                onImportPlaylist = onImportSpotifyPlaylist,
                onDisconnect = onDisconnectSpotify,
                modifier = modifier
            )
            return
        }
        SettingsSubScreen.SPOTIFY_SETUP -> {
            SpotifySetupScreen(
                integrationsState = integrationsState,
                isBusy = integrationBusy,
                onBack = { settingsSubScreen = SettingsSubScreen.SPOTIFY },
                onToggleDisableCanvas = onToggleDisableSpotifyCanvas,
                onTogglePrioritizeCanvas = onTogglePrioritizeSpotifyCanvas,
                onSaveSpDc = onSaveSpotifySpDc,
                onClearSpDc = onDisconnectSpotify,
                modifier = modifier
            )
            return
        }
        SettingsSubScreen.DISCORD -> {
            DiscordIntegrationScreen(
                integrationsState = integrationsState,
                isBusy = integrationBusy,
                onBack = { settingsSubScreen = SettingsSubScreen.ACCOUNT_INTEGRATIONS },
                onOpenWebSignIn = onOpenDiscordWebSignIn,
                onSaveToken = onSaveDiscordToken,
                onDisconnect = onDisconnectDiscord,
                onDismissWarning = onDismissDiscordWarning,
                onUpdatePrefs = onUpdateDiscordPrefs,
                modifier = modifier
            )
            return
        }
        SettingsSubScreen.MAIN -> Unit
    }

    LaunchedEffect(Unit) {
        onRefreshStorageStats()
    }

    val normalizedQuery = settingsQuery.trim().lowercase()
    fun matchesSetting(vararg keywords: String): Boolean {
        if (normalizedQuery.isEmpty()) return true
        return keywords.any { it.lowercase().contains(normalizedQuery) }
    }

    val showAccountSection = matchesSetting(
        "account", "integrations", "google", "spotify", "discord", "rich presence",
        "listenbrainz", "scrobble", "scrobbling", "canvas", "sign in", "sign out",
        "guest", "online music", "personalization"
    )
    val showLocalMusicSection = matchesSetting(
        "local music", "library", "fast scroll", "alphabet", "scroll bar",
        "filter", "non-music", "call recordings", "whatsapp", "voice notes",
        "ringtones", "notifications", "nomedia", "short audio", "ignore"
    )
    val showStorageSection = matchesSetting(
        "storage", "cache", "song cache", "image cache", "limit",
        "cached songs", "folder", "clear", "mb"
    )
    val showAppearanceSection = matchesSetting(
        "theme", "appearance", "colors", "palette", "preset", "light", "rose",
        "sunset", "midnight", "deep space", "aurora", "custom", "wallpaper",
        "blur", "dim", "skin", "vinyl", "liquid glass", "keep screen on",
        "blend", "animation", "glass", "video", "now playing", "volume", "slider"
    )
    val showVoiceSection = matchesSetting("voice", "microphone", "tts", "spoken", "feedback", "command")
    val showEqSection = matchesSetting("equalizer", "eq", "spatial", "bass", "mid", "treble", "balance", "preset", "audio")
    val showPlaybackSection = matchesSetting(
        "playback", "crossfade", "fade", "skip silence", "replaygain",
        "loudness", "normalization", "speed", "sleep timer", "shuffle", "album"
    )
    val showEngineSection = matchesSetting(
        "audiophile", "dac", "usb", "bit-perfect", "pipeline", "flac",
        "lossless", "volume cap", "hardware volume", "unplug", "phone call", "lead-in"
    )
    val showDownloadsSection = matchesSetting("download", "template", "saf", "folder", "filename", "playlist", "album artist", "tag")
    val showAddonsSection = matchesSetting("server", "addon", "add-on", "taste profile", "third-party", "navidrome", "jellyfin")
    val showBackupSection = matchesSetting("backup", "export", "restore", "diagnostic", "log", "privacy", "about", "artsie", "coffee", "tip")
    val hasAnyVisibleSection = showAccountSection || showLocalMusicSection || showStorageSection ||
        showAppearanceSection || showVoiceSection || showEqSection || showPlaybackSection ||
        showEngineSection || showDownloadsSection || showAddonsSection || showBackupSection

    val previewSampleTrack = remember {
        Track(
            id = "preview",
            title = "Midnight Harmonics",
            artist = "Miles Ensemble",
            albumArtist = "Miles Ensemble",
            album = "Blue Sessions",
            trackNumber = 3,
            uri = "",
            codec = AudioCodec.FLAC,
            year = 2025
        )
    }
    val (previewFolder, previewFile) = remember(
        prefs.downloadFolderTemplate,
        prefs.downloadFilenameTemplate,
        prefs.downloadPerPlaylistFolder
    ) {
        DownloadTemplateEngine.renderPath(
            folderTemplate = prefs.downloadFolderTemplate,
            filenameTemplate = prefs.downloadFilenameTemplate,
            track = previewSampleTrack,
            playlistName = "Hi-Res Favorites",
            perPlaylistFolder = prefs.downloadPerPlaylistFolder
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 140.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Settings", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "artSie — Audiophile Local & Streaming Player",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { showBuyMeACoffee = true },
                    modifier = Modifier.testTag("settings_bmc_icon_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocalCafe,
                        contentDescription = stringResource(R.string.cd_buy_me_a_coffee),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Search settings pill bar
        item(key = "settings_search_bar") {
            OutlinedTextField(
                value = settingsQuery,
                onValueChange = { settingsQuery = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.settings_search_placeholder),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.settings_search_placeholder),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (settingsQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { settingsQuery = "" },
                            modifier = Modifier.testTag("settings_search_clear_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_clear_search)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.56f),
                    focusedBorderColor = activePalette.accent.copy(alpha = 0.85f),
                    unfocusedBorderColor = activePalette.teal.copy(alpha = 0.50f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_search_input")
            )
        }

        if (!hasAnyVisibleSection) {
            item(key = "settings_search_empty") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                    border = themeGradientBorderStroke(),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_search_empty, settingsQuery.trim()),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { settingsQuery = "" }) {
                            Text(stringResource(R.string.home_search_clear))
                        }
                    }
                }
            }
        }

        // 0. Account & integrations
        if (showAccountSection) item(key = "settings_section_account") {
            val connectedServices = buildList {
                if (authState.isSignedIn) add("Google")
                if (integrationsState.isSpotifyConnected) add("Spotify")
                if (integrationsState.isDiscordConnected) add("Discord")
                if (integrationsState.isListenBrainzConnected) add("ListenBrainz")
            }
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = themeGradientBorderStroke(),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { settingsSubScreen = SettingsSubScreen.ACCOUNT_INTEGRATIONS }
                    .testTag("settings_open_integrations_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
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
                            imageVector = Icons.Filled.AccountCircle,
                            contentDescription = null,
                            tint = if (connectedServices.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Account & integrations",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = if (connectedServices.isNotEmpty()) {
                                "Connected: ${connectedServices.joinToString(", ")}"
                            } else {
                                "Google, Spotify, Discord & ListenBrainz"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = "Open account and integrations",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // LOCAL MUSIC (Library fast scroll, non-music filter, .nomedia skip, short audio threshold)
        if (showLocalMusicSection) item(key = "settings_section_local_music") {
            SettingsSectionBlock(header = stringResource(R.string.settings_local_music_header)) {
                Text(
                    text = stringResource(R.string.settings_library_fast_scroll),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LibraryFastScrollMode.entries.forEach { mode ->
                        val active = prefs.libraryFastScrollMode == mode
                        Surface(
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                            contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            border = if (active) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable { onUpdatePrefs { it.copy(libraryFastScrollMode = mode) } }
                                .testTag("settings_fast_scroll_${mode.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_filter_non_music_title),
                    subtitle = stringResource(R.string.settings_filter_non_music_subtitle),
                    checked = prefs.filterNonMusicAudio,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(filterNonMusicAudio = v) } },
                    modifier = Modifier.testTag("settings_filter_non_music_switch")
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_skip_nomedia_title),
                    subtitle = stringResource(R.string.settings_skip_nomedia_subtitle),
                    checked = prefs.skipNomediaFolders,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(skipNomediaFolders = v) } },
                    modifier = Modifier.testTag("settings_skip_nomedia_switch")
                )

                val shortLabel = if (prefs.ignoreShortAudioSeconds <= 0) {
                    stringResource(R.string.settings_ignore_short_audio_off)
                } else {
                    stringResource(R.string.settings_ignore_short_audio, prefs.ignoreShortAudioSeconds)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = shortLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Slider(
                        value = prefs.ignoreShortAudioSeconds.toFloat().coerceIn(0f, 120f),
                        onValueChange = { value ->
                            onUpdatePrefs { it.copy(ignoreShortAudioSeconds = value.roundToInt().coerceIn(0, 120)) }
                        },
                        valueRange = 0f..120f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier.testTag("settings_ignore_short_audio_slider")
                    )
                }
            }
        }

        // STORAGE (Song cache limit, cached songs folder toggle, Clear song/image cache buttons)
        if (showStorageSection) item(key = "settings_section_storage") {
            val songMbText = remember(songCacheBytes) {
                String.format(Locale.US, "%.1f", songCacheBytes / (1024f * 1024f))
            }
            val imageMbText = remember(imageCacheBytes) {
                String.format(Locale.US, "%.1f", imageCacheBytes / (1024f * 1024f))
            }
            SettingsSectionBlock(header = stringResource(R.string.settings_storage_header)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_song_cache_limit, prefs.songCacheLimitMb),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Slider(
                        value = prefs.songCacheLimitMb.toFloat().coerceIn(64f, 2048f),
                        onValueChange = { value ->
                            val snapped = ((value / 64f).roundToInt() * 64).coerceIn(64, 2048)
                            onUpdatePrefs { it.copy(songCacheLimitMb = snapped) }
                        },
                        valueRange = 64f..2048f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier.testTag("settings_song_cache_limit_slider")
                    )
                }

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_show_cached_folder_title),
                    subtitle = stringResource(R.string.settings_show_cached_folder_subtitle),
                    checked = prefs.showCachedSongsFolder,
                    onCheckedChange = { v ->
                        onUpdatePrefs { it.copy(showCachedSongsFolder = v) }
                        if (v) onRefreshStorageStats()
                    },
                    modifier = Modifier.testTag("settings_show_cached_folder_switch")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClearSongCache)
                            .testTag("settings_clear_song_cache_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                            Text(
                                text = stringResource(R.string.settings_clear_song_cache, songMbText),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClearImageCache)
                            .testTag("settings_clear_image_cache_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                            Text(
                                text = stringResource(R.string.settings_clear_image_cache, imageMbText),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 1. Theme & Appearance
        if (showAppearanceSection) item(key = "settings_section_appearance") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_theme_appearance_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.settings_theme_appearance_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SettingsCard(title = "Presets & Wallpaper") {
                PresetsAndPalettePicker(
                    selectedMode = prefs.themeMode,
                    onSelectMode = { mode -> onUpdatePrefs { it.copy(themeMode = mode) } },
                    onEditColor = { role ->
                        val startColor = if (prefs.themeMode == ThemeMode.CUSTOM) {
                            when (role) {
                                CustomColorRole.TEXT -> argbLongToOpaqueColor(prefs.customTextColorArgb)
                                CustomColorRole.ACCENT -> argbLongToOpaqueColor(prefs.customAccentColorArgb)
                                CustomColorRole.TEAL -> argbLongToOpaqueColor(prefs.customTealColorArgb)
                            }
                        } else {
                            when (role) {
                                CustomColorRole.TEXT -> activePalette.text
                                CustomColorRole.ACCENT -> activePalette.accent
                                CustomColorRole.TEAL -> activePalette.teal
                            }
                        }
                        if (prefs.themeMode != ThemeMode.CUSTOM) {
                            val textArgb = colorToOpaqueArgbLong(activePalette.text)
                            val accentArgb = colorToOpaqueArgbLong(activePalette.accent)
                            val tealArgb = colorToOpaqueArgbLong(activePalette.teal)
                            onUpdatePrefs {
                                it.copy(
                                    themeMode = ThemeMode.CUSTOM,
                                    customTextColorArgb = textArgb,
                                    customAccentColorArgb = accentArgb,
                                    customTealColorArgb = tealArgb
                                )
                            }
                        }
                        editingColorTarget = role to startColor
                    }
                )

                Spacer(Modifier.height(6.dp))
                Text("Background Wallpaper", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { showWallpaperSettings = true }
                        .padding(12.dp)
                        .testTag("settings_open_wallpaper_modal_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (prefs.wallpaperEnabled) {
                            WallpaperBackgroundLayer(
                                enabled = true,
                                customWallpaperPath = prefs.customWallpaperPath,
                                blurDp = prefs.wallpaperBlurDp,
                                dimAlpha = prefs.wallpaperDimAlpha,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.HideImage,
                                contentDescription = "No wallpaper active",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                !prefs.wallpaperEnabled -> "No Wallpaper (Theme Color)"
                                !prefs.customWallpaperPath.isNullOrBlank() -> "Custom Wallpaper"
                                else -> "Default Wallpaper"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (prefs.wallpaperEnabled) {
                                "Blur ${prefs.wallpaperBlurDp.roundToInt()} dp • Dim ${(prefs.wallpaperDimAlpha * 100f).roundToInt()}%"
                            } else {
                                "Tap to choose image, blur & dim"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showWallpaperSettings = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("settings_open_wallpaper_modal_button")
                ) {
                    Icon(Icons.Filled.Wallpaper, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Wallpaper Settings (Choose / Blur / Dim)")
                }

                Spacer(Modifier.height(4.dp))
                Text("Now Playing Skin & Vinyl", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { showNowPlayingSkinSettings = true }
                        .padding(12.dp)
                        .testTag("settings_open_now_playing_skin_modal_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = prefs.nowPlayingSkin.label,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when (prefs.nowPlayingSkin) {
                                NowPlayingSkin.VINYL -> "${prefs.vinylFinish.label} • ${if (prefs.vinylLandscapeFullDisc) "Full disc" else "Cropped"}"
                                NowPlayingSkin.SPEAKER -> "${prefs.speakerDesign.label} • Bass-reactive woofer"
                                else -> "Skin, cover background, blur & volume slider"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = "Open Now Playing skin settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text("Keep Screen On", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeepScreenOnMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.keepScreenOnMode == mode,
                            onClick = { onUpdatePrefs { it.copy(keepScreenOnMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = "Disable Blend Effects",
                    subtitle = "Use flat background instead of album color gradients",
                    checked = prefs.disableBlendEffects,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(disableBlendEffects = v) } }
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_liquid_glass_title),
                    subtitle = stringResource(R.string.settings_liquid_glass_subtitle),
                    checked = prefs.liquidGlassEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(liquidGlassEnabled = v) } },
                    modifier = Modifier.testTag("settings_liquid_glass_switch")
                )
                SettingsSwitchRow(
                    title = "Reduce Dynamic Blur",
                    subtitle = "Lower GPU overdraw in Now Playing & overlays (excludes mini player)",
                    checked = prefs.reduceDynamicBlur,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(reduceDynamicBlur = v) } }
                )
                SettingsSwitchRow(
                    title = "Reduce Animation",
                    subtitle = "Disable vinyl spin & 60fps rim visualizer motion",
                    checked = prefs.reduceAnimation,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(reduceAnimation = v) } }
                )
            }
            }
        }

        // Voice Control
        if (showVoiceSection) item(key = "settings_section_voice") {
            SettingsCard(title = stringResource(R.string.settings_voice_title)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_voice_button_title),
                    subtitle = stringResource(R.string.settings_voice_button_subtitle),
                    checked = prefs.voiceButtonEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(voiceButtonEnabled = v) } },
                    modifier = Modifier.testTag("settings_voice_button_switch")
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_voice_tts_title),
                    subtitle = stringResource(R.string.settings_voice_tts_subtitle),
                    checked = prefs.voiceSpokenFeedbackEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(voiceSpokenFeedbackEnabled = v) } },
                    modifier = Modifier.testTag("settings_voice_tts_switch")
                )
            }
        }

        // 2. Equalizer & Spatial Audio
        if (showEqSection) item(key = "settings_section_eq") {
            EqualizerAndSpatialSection(
                prefs = prefs,
                onOpenEqStudio = { showEqualizerStudio = true },
                onUpdatePrefs = onUpdatePrefs
            )
        }

        // 3. Playback Controls (Crossfade, Fade, Skip Silence, ReplayGain, Speed, Sleep Timer)
        if (showPlaybackSection) item(key = "settings_section_playback") {
            PlaybackSettingsSection(
                prefs = prefs,
                sleepTimerRemainingMs = sleepTimerRemainingMs,
                onOpenSleepTimer = { showSleepTimerDialog = true },
                onUpdatePrefs = onUpdatePrefs
            )
        }

        // 5. Audio Engine & USB DAC Pipeline
        if (showEngineSection) item(key = "settings_section_engine") {
            SettingsCard(title = "Audiophile Playback Engine & DAC") {
                OutlinedButton(
                    onClick = onOpenPipelineInspector,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.GraphicEq, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Inspect Live Audio Pipeline & Output Routes")
                }

                SettingsSwitchRow(
                    title = "Bit-Perfect Path Planning",
                    subtitle = "Bypass DSP & resampling when output matches source sample rate",
                    checked = prefs.bitPerfectMode,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(bitPerfectMode = v) } }
                )
                SettingsSwitchRow(
                    title = "Direct USB DAC Support (up to 32-bit / 384 kHz)",
                    subtitle = "Prefer UAC2 hardware path when a USB DAC is attached",
                    checked = prefs.directUsbDacEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(directUsbDacEnabled = v) } }
                )
                SettingsSwitchRow(
                    title = "Seamless Quality Upgrade (Lossy → FLAC)",
                    subtitle = "Upgrade queued lossy tracks to lossless FLAC with 3-track look-ahead",
                    checked = prefs.seamlessQualityUpgrade,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(seamlessQualityUpgrade = v) } }
                )
                SettingsSwitchRow(
                    title = "Prefer Music-Only Mode",
                    subtitle = "Audio-first playback for local video files (online video disabled)",
                    checked = prefs.preferMusicOnly,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(preferMusicOnly = v) } }
                )
                SettingsSwitchRow(
                    title = "Hardware Volume Control",
                    subtitle = "Use hardware mixer when supported; fallback to software gain",
                    checked = prefs.hardwareVolumeControl,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(hardwareVolumeControl = v) } }
                )
                SettingsSwitchRow(
                    title = "Pause on Headphone Unplug / Phone Call",
                    subtitle = "Protect ears & interrupt playback cleanly",
                    checked = prefs.pauseOnHeadphoneUnplug && prefs.pauseOnPhoneCall,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(pauseOnHeadphoneUnplug = v, pauseOnPhoneCall = v) } }
                )

                Text("DAC Stability Lead-In Silence: ${prefs.leadInSilenceMs} ms", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = prefs.leadInSilenceMs / 1000f,
                    onValueChange = { frac -> onUpdatePrefs { it.copy(leadInSilenceMs = (frac * 1000).toInt()) } }
                )

                Text("Per-DAC Safe Volume Cap: ${prefs.safeVolumeCapPercent}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = ((prefs.safeVolumeCapPercent - 50) / 50f).coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        val next = (50 + kotlin.math.round(frac * 50f).toInt()).coerceIn(50, 100)
                        onUpdatePrefs { it.copy(safeVolumeCapPercent = next) }
                    }
                )

                if (dacProfiles.isNotEmpty()) {
                    Text("Saved DAC Volume Profiles", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    dacProfiles.forEach { profile ->
                        Text(
                            "• ${profile.deviceName}: ${profile.savedVolumePercent}% (Cap ${profile.safeVolumeCapPercent}%, Max ${profile.maxBitDepth}b/${profile.maxSampleRateHz / 1000}kHz)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Downloads & Template Engine (collapsible dropdown)
        if (showDownloadsSection) item(key = "settings_section_downloads") {
            val isExpanded = downloadsExpanded || normalizedQuery.isNotEmpty()
            val arrowRotation by animateFloatAsState(
                targetValue = if (isExpanded) 180f else 0f,
                animationSpec = spring(stiffness = 500f),
                label = "downloads_dropdown_arrow"
            )
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = themeGradientBorderStroke(),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_downloads_card")
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) {
                                downloadsExpanded = !downloadsExpanded
                            }
                            .padding(vertical = 8.dp)
                            .testTag("settings_downloads_header"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Downloads & Naming Templates",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (isExpanded) {
                                "Collapse Downloads & Naming Templates"
                            } else {
                                "Expand Downloads & Naming Templates"
                            },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(24.dp)
                                .rotate(arrowRotation)
                        )
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = expandVertically(animationSpec = spring(stiffness = 400f)) + fadeIn(),
                        exit = shrinkVertically(animationSpec = spring(stiffness = 400f)) + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DownloadLocationMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = prefs.downloadLocationMode == mode,
                                        onClick = { onUpdatePrefs { it.copy(downloadLocationMode = mode) } },
                                        label = { Text(mode.label) }
                                    )
                                }
                            }
                            if (prefs.downloadLocationMode == DownloadLocationMode.CUSTOM_SAF) {
                                OutlinedButton(onClick = onPickDownloadSafFolder) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (prefs.downloadCustomSafUri != null) "Change SAF Folder" else "Choose SAF Folder")
                                }
                            }

                            OutlinedTextField(
                                value = prefs.downloadFolderTemplate,
                                onValueChange = { v -> onUpdatePrefs { it.copy(downloadFolderTemplate = v) } },
                                label = { Text("Folder Template") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = prefs.downloadFilenameTemplate,
                                onValueChange = { v -> onUpdatePrefs { it.copy(downloadFilenameTemplate = v) } },
                                label = { Text("Filename Template") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text("Tap Tag Chip to Append to Filename", style = MaterialTheme.typography.labelSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                DownloadTemplateEngine.availableChips.forEach { chip ->
                                    AssistChip(
                                        onClick = {
                                            onUpdatePrefs {
                                                it.copy(downloadFilenameTemplate = "${it.downloadFilenameTemplate} $chip".trim())
                                            }
                                        },
                                        label = { Text(chip, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }

                            Surface(
                                color = Color.Transparent,
                                border = themeGradientBorderStroke(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("Live Template Preview", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text("$previewFolder/$previewFile", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            SettingsSwitchRow(
                                title = "Per-Playlist Subfolders",
                                subtitle = "Organize playlist downloads in dedicated folders",
                                checked = prefs.downloadPerPlaylistFolder,
                                onCheckedChange = { v -> onUpdatePrefs { it.copy(downloadPerPlaylistFolder = v) } }
                            )
                            SettingsSwitchRow(
                                title = "Album Artist Tagging",
                                subtitle = "Write Album Artist metadata on every download",
                                checked = prefs.tagAlbumArtistOnDownload,
                                onCheckedChange = { v -> onUpdatePrefs { it.copy(tagAlbumArtistOnDownload = v) } }
                            )
                        }
                    }
                }
            }
        }

        // 4. Optional Add-On Servers & Taste Profile
        if (showAddonsSection) item(key = "settings_section_addons") {
            SettingsCard(title = "Add-On Servers & Taste Profile") {
                OutlinedTextField(
                    value = prefs.activeProfileName,
                    onValueChange = { v -> onUpdatePrefs { it.copy(activeProfileName = v) } },
                    label = { Text("Local Taste Profile (No Account Required)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = serverName,
                        onValueChange = { serverName = it },
                        label = { Text("Server Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("Base URL") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                }
                Button(
                    onClick = {
                        if (serverUrl.isNotBlank()) {
                            onAddAddonServer(serverName, serverUrl)
                            serverName = ""
                            serverUrl = ""
                        }
                    },
                    enabled = serverUrl.isNotBlank()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Third-Party Server")
                }

                addonServers.forEach { srv ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(srv.name, style = MaterialTheme.typography.bodyLarge)
                            Text(srv.baseUrl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onDeleteAddonServer(srv) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete server")
                        }
                    }
                }
            }
        }

        // 5. Local Backups, Diagnostics & About artSie
        if (showBackupSection) item(key = "settings_section_backup") {
            SettingsCard(title = "Backups, Privacy & About artSie") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Backup, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Export Backup")
                    }
                    OutlinedButton(onClick = onRestoreBackup, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Restore, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Restore")
                    }
                }

                Button(
                    onClick = { lastLogPath = onExportDiagnostics() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.BugReport, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Export Local Diagnostic Log (${diagnosticLogs.size} events)")
                }
                lastLogPath?.let { path ->
                    Text("Saved locally: $path", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }

                OutlinedButton(
                    onClick = { showBuyMeACoffee = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_bmc_card_button")
                ) {
                    Icon(Icons.Filled.LocalCafe, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.bmc_title))
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    "artSie v1.0.0 • Open-Source Spirit (GPL-3.0) • Zero Ads • Zero Forced Accounts • Local-First Privacy",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showNowPlayingSkinSettings) {
        NowPlayingSkinSettingsDialog(
            prefs = prefs,
            onUpdatePrefs = onUpdatePrefs,
            onOpenVinylPreview = { showVinylAppearance = true },
            onOpenSpeakerPreview = { showSpeakerAppearance = true },
            onDismiss = { showNowPlayingSkinSettings = false }
        )
    }

    if (showVinylAppearance) {
        VinylAppearanceDialog(
            currentFinish = prefs.vinylFinish,
            track = previewSampleTrack,
            palette = com.example.ui.theme.AlbumAmbientExtractor.fallbackForTrack(previewSampleTrack),
            isPlaying = true,
            reduceAnimation = prefs.reduceAnimation,
            onSelectFinish = { finish -> onUpdatePrefs { it.copy(vinylFinish = finish) } },
            onDismiss = { showVinylAppearance = false }
        )
    }

    if (showSpeakerAppearance) {
        SpeakerAppearanceDialog(
            currentDesign = prefs.speakerDesign,
            track = previewSampleTrack,
            palette = com.example.ui.theme.AlbumAmbientExtractor.fallbackForTrack(previewSampleTrack),
            isPlaying = true,
            reduceAnimation = prefs.reduceAnimation,
            onSelectDesign = { design -> onUpdatePrefs { it.copy(speakerDesign = design) } },
            onDismiss = { showSpeakerAppearance = false }
        )
    }

    if (showWallpaperSettings) {
        WallpaperSettingsDialog(
            prefs = prefs,
            onPickWallpaper = onPickWallpaper,
            onRemoveWallpaper = onRemoveWallpaper,
            onResetDefaultWallpaper = onResetDefaultWallpaper,
            onBlurChange = { blur -> onUpdatePrefs { it.copy(wallpaperBlurDp = blur) } },
            onDimChange = { dim -> onUpdatePrefs { it.copy(wallpaperDimAlpha = dim) } },
            onDismiss = { showWallpaperSettings = false }
        )
    }

    if (showEqualizerStudio) {
        EqualizerStudioDialog(
            prefs = prefs,
            onUpdatePrefs = onUpdatePrefs,
            onDismiss = { showEqualizerStudio = false }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            onSelectMinutes = onSetSleepTimerMinutes,
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showBuyMeACoffee) {
        BuyMeACoffeeDialog(
            onDismiss = { showBuyMeACoffee = false }
        )
    }

    editingColorTarget?.let { (role, initialColor) ->
        CustomColorPickerDialog(
            role = role,
            initialColor = initialColor,
            onDismiss = { editingColorTarget = null },
            onConfirm = { chosen ->
                val argb = colorToOpaqueArgbLong(chosen)
                onUpdatePrefs { current ->
                    when (role) {
                        CustomColorRole.TEXT -> current.copy(themeMode = ThemeMode.CUSTOM, customTextColorArgb = argb)
                        CustomColorRole.ACCENT -> current.copy(themeMode = ThemeMode.CUSTOM, customAccentColorArgb = argb)
                        CustomColorRole.TEAL -> current.copy(themeMode = ThemeMode.CUSTOM, customTealColorArgb = argb)
                    }
                }
                editingColorTarget = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingSkinSettingsDialog(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onOpenVinylPreview: () -> Unit,
    onOpenSpeakerPreview: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 520.dp)
                .heightIn(max = 720.dp)
                .testTag("now_playing_skin_settings_modal")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Now Playing Skin & Vinyl",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        "Now Playing Skin",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NowPlayingSkin.entries.forEach { skin ->
                            FilterChip(
                                selected = prefs.nowPlayingSkin == skin,
                                onClick = { onUpdatePrefs { it.copy(nowPlayingSkin = skin) } },
                                label = { Text(skin.label) }
                            )
                        }
                    }

                    val blendEffectsEnabled = !prefs.disableBlendEffects
                    Text(
                        text = stringResource(R.string.settings_np_bg_section_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_dynamic_cover_color_bg_title),
                        subtitle = stringResource(R.string.settings_dynamic_cover_color_bg_subtitle),
                        checked = prefs.dynamicCoverColorBgEnabled,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(dynamicCoverColorBgEnabled = v) } },
                        modifier = Modifier.testTag("settings_dynamic_cover_color_bg_switch")
                    )
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_np_bg_blur_title),
                        subtitle = stringResource(R.string.settings_np_bg_blur_subtitle),
                        checked = prefs.nowPlayingBgBlurEnabled,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(nowPlayingBgBlurEnabled = v) } },
                        modifier = Modifier.testTag("settings_now_playing_bg_blur_switch")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_np_bg_blur_amount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (blendEffectsEnabled && prefs.nowPlayingBgBlurEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                }
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_np_bg_blur_value,
                                    prefs.nowPlayingBgBlurDp.roundToInt()
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (blendEffectsEnabled && prefs.nowPlayingBgBlurEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                }
                            )
                        }
                        Slider(
                            value = prefs.nowPlayingBgBlurDp.coerceIn(0f, 36f),
                            onValueChange = { blur -> onUpdatePrefs { it.copy(nowPlayingBgBlurDp = blur) } },
                            valueRange = 0f..36f,
                            enabled = blendEffectsEnabled && prefs.nowPlayingBgBlurEnabled,
                            modifier = Modifier.testTag("settings_now_playing_bg_blur_slider")
                        )
                    }
                    if (!blendEffectsEnabled) {
                        Text(
                            text = stringResource(R.string.settings_np_bg_blend_disabled_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = stringResource(R.string.settings_np_controls_section_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_np_volume_slider_title),
                        subtitle = stringResource(R.string.settings_np_volume_slider_subtitle),
                        checked = prefs.showNowPlayingVolumeSlider,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(showNowPlayingVolumeSlider = v) } },
                        modifier = Modifier.testTag("settings_now_playing_volume_slider_switch")
                    )

                    Text(
                        "Vinyl Finish",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VinylFinish.entries.forEach { finish ->
                            FilterChip(
                                selected = prefs.vinylFinish == finish,
                                onClick = { onUpdatePrefs { it.copy(vinylFinish = finish) } },
                                label = { Text(finish.label) }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenVinylPreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_open_vinyl_appearance_button")
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Vinyl Appearance Preview")
                    }

                    SettingsSwitchRow(
                        title = "Vinyl Landscape Full-Disc Mode",
                        subtitle = "Show complete rotating platter instead of cropped disc in landscape",
                        checked = prefs.vinylLandscapeFullDisc,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(vinylLandscapeFullDisc = v) } }
                    )

                    Text(
                        text = stringResource(R.string.layout_picker_speaker_design),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeakerDesign.entries.forEach { design ->
                            FilterChip(
                                selected = prefs.speakerDesign == design,
                                onClick = { onUpdatePrefs { it.copy(speakerDesign = design) } },
                                label = { Text(design.label) },
                                modifier = Modifier.testTag("settings_speaker_design_${design.name.lowercase()}")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenSpeakerPreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_open_speaker_appearance_button")
                    ) {
                        Icon(Icons.Filled.Speaker, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Speaker Design Preview")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("now_playing_skin_settings_done_button")
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperSettingsDialog(
    prefs: UserPreferences,
    onPickWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onResetDefaultWallpaper: () -> Unit,
    onBlurChange: (Float) -> Unit,
    onDimChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 520.dp)
                .heightIn(max = 720.dp)
                .testTag("wallpaper_settings_modal")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Wallpaper, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Background Wallpaper",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(152.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                            RoundedCornerShape(16.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    WallpaperBackgroundLayer(
                        enabled = prefs.wallpaperEnabled,
                        customWallpaperPath = prefs.customWallpaperPath,
                        blurDp = prefs.wallpaperBlurDp,
                        dimAlpha = prefs.wallpaperDimAlpha,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = when {
                                !prefs.wallpaperEnabled -> "Wallpaper Removed"
                                !prefs.customWallpaperPath.isNullOrBlank() -> "Custom Wallpaper"
                                else -> "Default Wallpaper"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (prefs.wallpaperEnabled) Color.White else MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (prefs.wallpaperEnabled) {
                                "Blur ${prefs.wallpaperBlurDp.roundToInt()} dp • Dim ${(prefs.wallpaperDimAlpha * 100f).roundToInt()}%"
                            } else {
                                "Using solid theme background"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (prefs.wallpaperEnabled) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPickWallpaper,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("wallpaper_choose_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Choose", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onRemoveWallpaper,
                        enabled = prefs.wallpaperEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("wallpaper_remove_button")
                    ) {
                        Icon(Icons.Filled.HideImage, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Remove", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (!prefs.wallpaperEnabled || !prefs.customWallpaperPath.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onResetDefaultWallpaper,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("wallpaper_reset_default_button")
                    ) {
                        Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Use Default Wallpaper")
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Blur", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${prefs.wallpaperBlurDp.roundToInt()} dp",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = prefs.wallpaperBlurDp.coerceIn(0f, 30f),
                        onValueChange = onBlurChange,
                        valueRange = 0f..30f,
                        enabled = prefs.wallpaperEnabled,
                        modifier = Modifier.testTag("wallpaper_blur_slider")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Dim", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${(prefs.wallpaperDimAlpha * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = prefs.wallpaperDimAlpha.coerceIn(0f, 0.85f),
                        onValueChange = onDimChange,
                        valueRange = 0f..0.85f,
                        enabled = prefs.wallpaperEnabled,
                        modifier = Modifier.testTag("wallpaper_dim_slider")
                    )
                }

                Text(
                    text = "Wallpaper applies across tabs and browse views, while Now Playing keeps its dedicated album art skins.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("wallpaper_modal_done_button")
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetsAndPalettePicker(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    onEditColor: (CustomColorRole) -> Unit
) {
    val palette = LocalThemePalette.current
    val isCustomSelected = selectedMode == ThemeMode.CUSTOM
    Surface(
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("presets_palette_panel")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "PRESETS & PALETTE",
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
                            )
                            .border(
                                width = if (isSelected) 1.8.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                shape = CircleShape
                            )
                            .clickable { onSelectMode(mode) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                            .testTag("theme_preset_${mode.name.lowercase()}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (mode == ThemeMode.CUSTOM) {
                                Icon(
                                    imageVector = Icons.Filled.Palette,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PalettePreviewSwatch(
                    label = "BG",
                    swatch = palette.bg,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface
                )
                PalettePreviewSwatch(
                    label = "Card",
                    swatch = palette.card,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface
                )
                PaletteSwatchToken(
                    role = CustomColorRole.TEXT,
                    swatch = palette.text,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightEditable = isCustomSelected,
                    onClick = { onEditColor(CustomColorRole.TEXT) }
                )
                PaletteSwatchToken(
                    role = CustomColorRole.ACCENT,
                    swatch = palette.accent,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightEditable = isCustomSelected,
                    onClick = { onEditColor(CustomColorRole.ACCENT) }
                )
                PaletteSwatchToken(
                    role = CustomColorRole.TEAL,
                    swatch = palette.teal,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightEditable = isCustomSelected,
                    onClick = { onEditColor(CustomColorRole.TEAL) }
                )
            }

            Text(
                text = stringResource(
                    if (isCustomSelected) R.string.theme_palette_custom_hint else R.string.theme_palette_edit_hint
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PaletteSwatchToken(
    role: CustomColorRole,
    swatch: Color,
    outline: Color,
    textColor: Color,
    highlightEditable: Boolean,
    onClick: () -> Unit
) {
    val editDescription = stringResource(R.string.cd_edit_color_swatch, role.label)
    val pillBorder = if (highlightEditable) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    } else {
        outline.copy(alpha = 0.35f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, pillBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics {
                contentDescription = editDescription
                this.role = Role.Button
            }
            .testTag("palette_swatch_${role.name.lowercase()}")
    ) {
        Text(
            text = role.label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = textColor
        )
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 22.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(1.dp, outline.copy(alpha = 0.85f), RoundedCornerShape(7.dp))
                .padding(2.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(swatch)
        )
        if (highlightEditable) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun PalettePreviewSwatch(
    label: String,
    swatch: Color,
    outline: Color,
    textColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = textColor
        )
        Box(
            modifier = Modifier
                .size(width = 26.dp, height = 22.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(1.dp, outline.copy(alpha = 0.85f), RoundedCornerShape(7.dp))
                .padding(2.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(swatch)
        )
    }
}

@Composable
private fun SettingsSectionBlock(
    header: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium.copy(
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        content()
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = themeGradientBorderStroke(),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
