package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Troubleshoot
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.local.DiscordArtworkSource
import com.example.data.local.DiscordStatusType
import com.example.data.local.GoogleAuthState
import com.example.data.local.IntegrationsUiState
import com.example.data.model.AddonServer
import com.example.data.model.AudioCodec
import com.example.data.model.DacProfile
import com.example.data.model.ThemeMode
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.remote.SpotifyPlaylistSummary
import com.example.data.repository.DownloadTemplateEngine
import com.example.ui.components.BuyMeACoffeeDialog
import com.example.ui.components.CustomColorPickerDialog
import com.example.ui.theme.CustomColorRole
import com.example.ui.theme.LocalThemePalette
import com.example.ui.theme.colorToOpaqueArgbLong

private enum class SettingsSubScreen {
    MAIN,
    ACCOUNT_INTEGRATIONS,
    SPOTIFY,
    SPOTIFY_SETUP,
    DISCORD,
    WIFI_QUALITY,
    MOBILE_QUALITY,
    DOWNLOADS,
    DOWNLOAD_QUALITY,
    DOWNLOAD_SAVE_TO,
    DOWNLOAD_FILE_TEMPLATE,
    DOWNLOAD_PLAYLIST_TEMPLATE,
    PLAYBACK,
    CONTENT_PREFERENCES,
    APPEARANCE,
    PERFORMANCE,
    LOCAL_MUSIC,
    STORAGE,
    BACKUP_RESTORE,
    MISCELLANEOUS,
    DIAGNOSTICS,
    LANGUAGE,
    CREDITS
}

private data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: List<String>,
    val onOpen: () -> Unit
)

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
    onBack: () -> Unit = {},
    onOpenListenTogether: () -> Unit = {},
    onOpenMusicSources: () -> Unit = {},
    musicSourcesActiveCount: Int = 0,
    modifier: Modifier = Modifier
) {
    var settingsSubScreen by remember { mutableStateOf(SettingsSubScreen.MAIN) }
    var settingsQuery by remember { mutableStateOf("") }
    var showVinylAppearance by remember { mutableStateOf(false) }
    var showSpeakerAppearance by remember { mutableStateOf(false) }
    var showNowPlayingSkinSettings by remember { mutableStateOf(false) }
    var showWallpaperSettings by remember { mutableStateOf(false) }
    var showEqualizerStudio by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showBuyMeACoffee by remember { mutableStateOf(false) }
    var editingColorTarget by remember { mutableStateOf<Pair<CustomColorRole, Color>?>(null) }

    val activePalette = LocalThemePalette.current
    val activeNetwork = rememberActiveNetworkType()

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

    LaunchedEffect(Unit) {
        onRefreshStorageStats()
    }

    // Intercept system back inside sub-screens first
    if (settingsSubScreen != SettingsSubScreen.MAIN) {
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
            }
            SettingsSubScreen.WIFI_QUALITY -> {
                StreamQualitySettingsScreen(
                    title = stringResource(R.string.settings_on_wifi_title),
                    subtitle = stringResource(R.string.settings_stream_quality_wifi_subtitle),
                    selectedQuality = prefs.wifiStreamQuality,
                    isNetworkInUse = activeNetwork == ActiveNetworkType.WIFI,
                    onSelectQuality = { q -> onUpdatePrefs { it.copy(wifiStreamQuality = q) } },
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    testTag = "settings_sub_wifi_quality",
                    modifier = modifier
                )
            }
            SettingsSubScreen.MOBILE_QUALITY -> {
                StreamQualitySettingsScreen(
                    title = stringResource(R.string.settings_on_mobile_title),
                    subtitle = stringResource(R.string.settings_stream_quality_mobile_subtitle),
                    selectedQuality = prefs.mobileStreamQuality,
                    isNetworkInUse = activeNetwork == ActiveNetworkType.CELLULAR,
                    onSelectQuality = { q -> onUpdatePrefs { it.copy(mobileStreamQuality = q) } },
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    testTag = "settings_sub_mobile_quality",
                    modifier = modifier
                )
            }
            SettingsSubScreen.DOWNLOADS -> {
                DownloadsSettingsHubScreen(
                    prefs = prefs,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    onOpenQuality = { settingsSubScreen = SettingsSubScreen.DOWNLOAD_QUALITY },
                    onOpenSaveTo = { settingsSubScreen = SettingsSubScreen.DOWNLOAD_SAVE_TO },
                    onOpenFileTemplate = { settingsSubScreen = SettingsSubScreen.DOWNLOAD_FILE_TEMPLATE },
                    onOpenPlaylistTemplate = { settingsSubScreen = SettingsSubScreen.DOWNLOAD_PLAYLIST_TEMPLATE },
                    onUpdatePrefs = onUpdatePrefs,
                    modifier = modifier
                )
            }
            SettingsSubScreen.DOWNLOAD_QUALITY -> {
                DownloadQualitySettingsScreen(
                    selectedQuality = prefs.downloadQuality,
                    onSelectQuality = { quality ->
                        onUpdatePrefs { it.copy(downloadQuality = quality) }
                    },
                    onBack = { settingsSubScreen = SettingsSubScreen.DOWNLOADS },
                    modifier = modifier
                )
            }
            SettingsSubScreen.DOWNLOAD_SAVE_TO -> {
                DownloadSaveToSettingsScreen(
                    prefs = prefs,
                    onSelectLocationMode = { mode ->
                        onUpdatePrefs { it.copy(downloadLocationMode = mode) }
                    },
                    onPickSafFolder = onPickDownloadSafFolder,
                    onBack = { settingsSubScreen = SettingsSubScreen.DOWNLOADS },
                    modifier = modifier
                )
            }
            SettingsSubScreen.DOWNLOAD_FILE_TEMPLATE -> {
                DownloadTemplateEditorScreen(
                    title = stringResource(R.string.downloads_file_template_title),
                    initialTemplate = prefs.downloadPathTemplate,
                    defaultTemplate = DownloadTemplateEngine.DEFAULT_FILE_PATH_TEMPLATE,
                    presets = DownloadTemplateEngine.fileTemplatePresets,
                    samplePlaylistName = null,
                    onSave = { updated ->
                        val folderPart = updated.substringBeforeLast('/', "")
                        val filePart = updated.substringAfterLast('/')
                        onUpdatePrefs {
                            it.copy(
                                downloadPathTemplate = updated,
                                downloadFolderTemplate = folderPart,
                                downloadFilenameTemplate = filePart.ifBlank { "{artist} - {title}" }
                            )
                        }
                    },
                    onBack = { settingsSubScreen = SettingsSubScreen.DOWNLOADS },
                    modifier = modifier
                )
            }
            SettingsSubScreen.DOWNLOAD_PLAYLIST_TEMPLATE -> {
                DownloadTemplateEditorScreen(
                    title = stringResource(R.string.downloads_playlist_template_title),
                    initialTemplate = prefs.downloadPlaylistTemplate,
                    defaultTemplate = DownloadTemplateEngine.DEFAULT_PLAYLIST_PATH_TEMPLATE,
                    presets = DownloadTemplateEngine.playlistTemplatePresets,
                    samplePlaylistName = "Gym Mix",
                    onSave = { updated ->
                        onUpdatePrefs { it.copy(downloadPlaylistTemplate = updated) }
                    },
                    onBack = { settingsSubScreen = SettingsSubScreen.DOWNLOADS },
                    modifier = modifier
                )
            }
            SettingsSubScreen.PLAYBACK -> {
                PlaybackCategoryScreen(
                    prefs = prefs,
                    sleepTimerRemainingMs = sleepTimerRemainingMs,
                    onOpenEqStudio = { showEqualizerStudio = true },
                    onOpenSleepTimer = { showSleepTimerDialog = true },
                    onUpdatePrefs = onUpdatePrefs,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.CONTENT_PREFERENCES -> {
                ContentPreferencesCategoryScreen(
                    prefs = prefs,
                    addonServers = addonServers,
                    onUpdatePrefs = onUpdatePrefs,
                    onAddAddonServer = onAddAddonServer,
                    onDeleteAddonServer = onDeleteAddonServer,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.APPEARANCE -> {
                AppearanceCategoryScreen(
                    prefs = prefs,
                    onUpdatePrefs = onUpdatePrefs,
                    onOpenWallpaperSettings = { showWallpaperSettings = true },
                    onOpenNowPlayingSkinSettings = { showNowPlayingSkinSettings = true },
                    onEditColor = { role, color -> editingColorTarget = role to color },
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.PERFORMANCE -> {
                PerformanceCategoryScreen(
                    prefs = prefs,
                    dacProfiles = dacProfiles,
                    onUpdatePrefs = onUpdatePrefs,
                    onOpenPipelineInspector = onOpenPipelineInspector,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.LOCAL_MUSIC -> {
                LocalMusicCategoryScreen(
                    prefs = prefs,
                    onUpdatePrefs = onUpdatePrefs,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.STORAGE -> {
                StorageCategoryScreen(
                    prefs = prefs,
                    songCacheBytes = songCacheBytes,
                    imageCacheBytes = imageCacheBytes,
                    onRefreshStorageStats = onRefreshStorageStats,
                    onClearSongCache = onClearSongCache,
                    onClearImageCache = onClearImageCache,
                    onUpdatePrefs = onUpdatePrefs,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.BACKUP_RESTORE -> {
                BackupRestoreCategoryScreen(
                    onExportBackup = onExportBackup,
                    onRestoreBackup = onRestoreBackup,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.MISCELLANEOUS -> {
                MiscellaneousCategoryScreen(
                    prefs = prefs,
                    onUpdatePrefs = onUpdatePrefs,
                    onOpenPipelineInspector = onOpenPipelineInspector,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.DIAGNOSTICS -> {
                DiagnosticsCategoryScreen(
                    diagnosticLogs = diagnosticLogs,
                    onExportDiagnostics = onExportDiagnostics,
                    onOpenPipelineInspector = onOpenPipelineInspector,
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.LANGUAGE -> {
                LanguageCategoryScreen(
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.CREDITS -> {
                CreditsCategoryScreen(
                    onOpenBuyMeACoffee = { showBuyMeACoffee = true },
                    onBack = { settingsSubScreen = SettingsSubScreen.MAIN },
                    modifier = modifier
                )
            }
            SettingsSubScreen.MAIN -> Unit
        }
    } else {
        BackHandler(onBack = onBack)

        val connectedServices = remember(
            authState.isSignedIn,
            integrationsState.isSpotifyConnected,
            integrationsState.isDiscordConnected,
            integrationsState.isListenBrainzConnected
        ) {
            buildList {
                if (authState.isSignedIn) add("Google")
                if (integrationsState.isSpotifyConnected) add("Spotify")
                if (integrationsState.isDiscordConnected) add("Discord")
                if (integrationsState.isListenBrainzConnected) add("ListenBrainz")
            }
        }

        val normalizedQuery = settingsQuery.trim().lowercase()
        val searchEntries = remember(connectedServices, musicSourcesActiveCount) {
            listOf(
                SettingsSearchEntry(
                    id = "account",
                    title = "Account & integrations",
                    subtitle = "Google, Spotify, Discord, ListenBrainz, Canvas, scrobbling",
                    icon = Icons.Outlined.PersonOutline,
                    keywords = listOf("account", "integrations", "google", "spotify", "discord", "listenbrainz", "sign in", "canvas", "scrobble"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.ACCOUNT_INTEGRATIONS }
                ),
                SettingsSearchEntry(
                    id = "listen_together",
                    title = "Listen together",
                    subtitle = "Share a code and play the same music, in time",
                    icon = Icons.Outlined.Groups,
                    keywords = listOf("listen together", "party", "share", "code", "room", "sync"),
                    onOpen = onOpenListenTogether
                ),
                SettingsSearchEntry(
                    id = "sources",
                    title = "Sources",
                    subtitle = "Where audio comes from and the order used",
                    icon = Icons.Outlined.Extension,
                    keywords = listOf("sources", "direct source", "internet archive", "jamendo", "subsonic", "jellyfin", "navidrome", "audio quality"),
                    onOpen = onOpenMusicSources
                ),
                SettingsSearchEntry(
                    id = "wifi_quality",
                    title = "On Wi-Fi",
                    subtitle = "Wi-Fi streaming audio quality",
                    icon = Icons.Outlined.Wifi,
                    keywords = listOf("wifi", "wi-fi", "quality", "lossless", "high", "standard", "stream", "audio quality"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.WIFI_QUALITY }
                ),
                SettingsSearchEntry(
                    id = "mobile_quality",
                    title = "On mobile data",
                    subtitle = "Mobile cellular streaming audio quality",
                    icon = Icons.Filled.SignalCellularAlt,
                    keywords = listOf("mobile", "cellular", "data", "quality", "lossless", "high", "standard", "stream", "dolby", "atmos"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.MOBILE_QUALITY }
                ),
                SettingsSearchEntry(
                    id = "downloads",
                    title = "Downloads",
                    subtitle = "Quality, Wi-Fi only, save location & templates",
                    icon = Icons.Outlined.ArrowCircleDown,
                    keywords = listOf("download", "downloads", "quality", "wifi", "wi-fi", "save to", "template", "saf", "folder", "playlist", "liked"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.DOWNLOADS }
                ),
                SettingsSearchEntry(
                    id = "playback",
                    title = "Playback",
                    subtitle = "Equalizer, spatial audio, crossfade, speed & sleep timer",
                    icon = Icons.Outlined.PlayCircle,
                    keywords = listOf("playback", "equalizer", "eq", "spatial", "bass", "mid", "treble", "balance", "crossfade", "fade", "skip silence", "replaygain", "loudness", "speed", "sleep timer", "shuffle", "autoplay"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.PLAYBACK }
                ),
                SettingsSearchEntry(
                    id = "content",
                    title = "Content Preferences",
                    subtitle = "Music-only mode, romanized lyrics, taste profile & servers",
                    icon = Icons.Outlined.Videocam,
                    keywords = listOf("content", "video", "music only", "lyrics", "romanize", "animation", "taste profile", "server", "addon", "third-party"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.CONTENT_PREFERENCES }
                ),
                SettingsSearchEntry(
                    id = "appearance",
                    title = "Appearance",
                    subtitle = "Themes, custom colors, wallpaper, Now Playing skin & glass",
                    icon = Icons.Outlined.Brush,
                    keywords = listOf("appearance", "theme", "colors", "palette", "custom", "light", "rose", "sunset", "midnight", "deep space", "aurora", "wallpaper", "blur", "dim", "skin", "vinyl", "speaker", "liquid glass", "keep screen on", "blend"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.APPEARANCE }
                ),
                SettingsSearchEntry(
                    id = "performance",
                    title = "Performance",
                    subtitle = "Bit-perfect, USB DAC, volume cap, dynamic blur & animation",
                    icon = Icons.Outlined.Speed,
                    keywords = listOf("performance", "audiophile", "dac", "usb", "bit-perfect", "pipeline", "flac", "hardware volume", "volume cap", "lead-in", "unplug", "phone call", "blur", "animation", "gpu"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.PERFORMANCE }
                ),
                SettingsSearchEntry(
                    id = "local_music",
                    title = "Local Music",
                    subtitle = "Fast scroll, non-music filter, .nomedia & short audio",
                    icon = Icons.Outlined.Home,
                    keywords = listOf("local", "library", "fast scroll", "alphabet", "scroll bar", "filter", "non-music", "whatsapp", "ringtones", "nomedia", "short audio"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.LOCAL_MUSIC }
                ),
                SettingsSearchEntry(
                    id = "storage",
                    title = "Storage",
                    subtitle = "Song cache limit, cached songs folder & clear cache",
                    icon = Icons.Outlined.SdStorage,
                    keywords = listOf("storage", "cache", "song cache", "image cache", "limit", "clear", "mb", "folder"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.STORAGE }
                ),
                SettingsSearchEntry(
                    id = "backup",
                    title = "Backup and Restore",
                    subtitle = "Export or restore playlists and preferences",
                    icon = Icons.Outlined.Archive,
                    keywords = listOf("backup", "restore", "export", "import", "json"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.BACKUP_RESTORE }
                ),
                SettingsSearchEntry(
                    id = "misc",
                    title = "Miscellaneous",
                    subtitle = "Voice control, spoken feedback & audio pipeline",
                    icon = Icons.Outlined.Pending,
                    keywords = listOf("misc", "miscellaneous", "voice", "microphone", "tts", "spoken", "pipeline"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.MISCELLANEOUS }
                ),
                SettingsSearchEntry(
                    id = "diagnostics",
                    title = "Diagnostics",
                    subtitle = "Export local diagnostic log & inspect audio events",
                    icon = Icons.Outlined.Troubleshoot,
                    keywords = listOf("diagnostics", "debug", "log", "events", "pipeline", "inspect"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.DIAGNOSTICS }
                ),
                SettingsSearchEntry(
                    id = "language",
                    title = "Language",
                    subtitle = "App display language (English)",
                    icon = Icons.Outlined.Language,
                    keywords = listOf("language", "locale", "english", "translation"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.LANGUAGE }
                ),
                SettingsSearchEntry(
                    id = "credits",
                    title = "Credits",
                    subtitle = "artSie version, GPL-3.0 license & privacy",
                    icon = Icons.Outlined.Groups,
                    keywords = listOf("credits", "about", "artsie", "version", "license", "gpl", "privacy", "github"),
                    onOpen = { settingsSubScreen = SettingsSubScreen.CREDITS }
                ),
                SettingsSearchEntry(
                    id = "support",
                    title = "Support the developer",
                    subtitle = "Buy me a coffee",
                    icon = Icons.Outlined.FavoriteBorder,
                    keywords = listOf("support", "developer", "coffee", "tip", "donate"),
                    onOpen = { showBuyMeACoffee = true }
                )
            )
        }

        val searchResults = remember(normalizedQuery, searchEntries) {
            if (normalizedQuery.isEmpty()) emptyList()
            else searchEntries.filter { entry ->
                entry.title.lowercase().contains(normalizedQuery) ||
                    entry.subtitle.lowercase().contains(normalizedQuery) ||
                    entry.keywords.any { it.contains(normalizedQuery) }
            }
        }

        val searchContainerColor = if (activePalette.isLight) {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.62f)
        }

        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .testTag("settings_screen"),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 148.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Circular Back Button + Large Settings Header
            item(key = "settings_header") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsBackButton(
                        onClick = onBack,
                        testTag = "settings_back_btn"
                    )
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 36.sp,
                            lineHeight = 42.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Rounded search bar
            item(key = "settings_search_bar") {
                OutlinedTextField(
                    value = settingsQuery,
                    onValueChange = { settingsQuery = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.settings_search_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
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
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = searchContainerColor,
                        unfocusedContainerColor = searchContainerColor,
                        focusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f),
                        unfocusedBorderColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_search_input")
                )
            }

            if (normalizedQuery.isNotEmpty()) {
                item(key = "settings_search_results") {
                    SettingsSectionLabel(stringResource(R.string.settings_search_results_header))
                    Spacer(Modifier.height(6.dp))
                    if (searchResults.isEmpty()) {
                        SettingsGroupedCard {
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
                    } else {
                        SettingsGroupedCard {
                            searchResults.forEachIndexed { idx, entry ->
                                if (idx > 0) SettingsHairlineDivider()
                                SettingsNavRow(
                                    title = entry.title,
                                    subtitle = entry.subtitle,
                                    icon = entry.icon,
                                    onClick = entry.onOpen,
                                    testTag = "settings_search_hit_${entry.id}"
                                )
                            }
                        }
                    }
                }
            } else {
                // 1. App Mode segmented toggle card
                item(key = "settings_app_mode") {
                    AppModeSegmentedCard(
                        selectedMode = prefs.appMode,
                        onSelectMode = { mode -> onUpdatePrefs { it.copy(appMode = mode) } }
                    )
                }

                // 2. Account & integrations + Listen together grouped card
                item(key = "settings_account_and_social") {
                    SettingsGroupedCard {
                        SettingsNavRow(
                            title = stringResource(R.string.settings_account_title),
                            subtitle = if (connectedServices.isNotEmpty()) {
                                "Connected: ${connectedServices.joinToString(", ")}"
                            } else {
                                stringResource(R.string.settings_account_not_signed_in)
                            },
                            icon = Icons.Outlined.PersonOutline,
                            onClick = { settingsSubScreen = SettingsSubScreen.ACCOUNT_INTEGRATIONS },
                            testTag = "settings_open_integrations_card"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_listen_together_title),
                            subtitle = stringResource(R.string.settings_listen_together_subtitle),
                            icon = Icons.Outlined.Groups,
                            onClick = onOpenListenTogether,
                            testTag = "settings_listen_together_row"
                        )
                    }
                }

                // 3. AUDIO QUALITY section
                item(key = "settings_audio_quality") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsSectionLabel(stringResource(R.string.settings_audio_quality_header))
                        Spacer(Modifier.height(6.dp))
                        SettingsGroupedCard {
                            SettingsNavRow(
                                title = stringResource(R.string.settings_sources_title),
                                subtitle = if (musicSourcesActiveCount > 0) {
                                    stringResource(R.string.settings_sources_subtitle_active, musicSourcesActiveCount)
                                } else {
                                    stringResource(R.string.settings_sources_subtitle)
                                },
                                icon = Icons.Outlined.Extension,
                                onClick = onOpenMusicSources,
                                testTag = "settings_sources_row"
                            )
                            SettingsHairlineDivider()
                            SettingsToggleRow(
                                title = stringResource(R.string.settings_direct_source_title),
                                icon = Icons.Outlined.Cloud,
                                checked = prefs.directSourceStreamEnabled,
                                onCheckedChange = { v -> onUpdatePrefs { it.copy(directSourceStreamEnabled = v) } },
                                testTag = "settings_direct_source_switch"
                            )
                            SettingsHairlineDivider()
                            SettingsToggleRow(
                                title = stringResource(R.string.settings_seamless_upgrade_title),
                                subtitle = stringResource(R.string.settings_seamless_upgrade_subtitle),
                                icon = Icons.Outlined.AutoAwesome,
                                checked = prefs.seamlessQualityUpgrade,
                                onCheckedChange = { v -> onUpdatePrefs { it.copy(seamlessQualityUpgrade = v) } },
                                testTag = "settings_seamless_upgrade_switch"
                            )
                            SettingsHairlineDivider()
                            SettingsNavRow(
                                title = stringResource(R.string.settings_on_wifi_title),
                                icon = Icons.Outlined.Wifi,
                                trailingValue = prefs.wifiStreamQuality.title,
                                showInUseBadge = activeNetwork == ActiveNetworkType.WIFI,
                                onClick = { settingsSubScreen = SettingsSubScreen.WIFI_QUALITY },
                                testTag = "settings_on_wifi_row"
                            )
                            SettingsHairlineDivider()
                            SettingsNavRow(
                                title = stringResource(R.string.settings_on_mobile_title),
                                icon = Icons.Filled.SignalCellularAlt,
                                trailingValue = prefs.mobileStreamQuality.title,
                                showInUseBadge = activeNetwork == ActiveNetworkType.CELLULAR,
                                onClick = { settingsSubScreen = SettingsSubScreen.MOBILE_QUALITY },
                                testTag = "settings_on_mobile_row"
                            )
                            SettingsHairlineDivider()
                            SettingsToggleRow(
                                title = stringResource(R.string.settings_dolby_atmos_title),
                                subtitle = stringResource(
                                    if (prefs.dolbyAtmosEnabled) R.string.settings_dolby_atmos_active_subtitle
                                    else R.string.settings_dolby_atmos_subtitle
                                ),
                                leadingContent = { DolbyMarkIcon() },
                                checked = prefs.dolbyAtmosEnabled,
                                onCheckedChange = { v -> onUpdatePrefs { it.copy(dolbyAtmosEnabled = v) } },
                                testTag = "settings_dolby_atmos_switch"
                            )
                        }
                    }
                }

                // 4. Main categories navigation card (matching reference order & iconography)
                item(key = "settings_categories_card") {
                    SettingsGroupedCard {
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_downloads),
                            icon = Icons.Outlined.ArrowCircleDown,
                            onClick = { settingsSubScreen = SettingsSubScreen.DOWNLOADS },
                            testTag = "settings_downloads_card"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_playback),
                            icon = Icons.Outlined.PlayCircle,
                            onClick = { settingsSubScreen = SettingsSubScreen.PLAYBACK },
                            testTag = "settings_playback_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_content),
                            icon = Icons.Outlined.Videocam,
                            onClick = { settingsSubScreen = SettingsSubScreen.CONTENT_PREFERENCES },
                            testTag = "settings_content_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_appearance),
                            icon = Icons.Outlined.Brush,
                            onClick = { settingsSubScreen = SettingsSubScreen.APPEARANCE },
                            testTag = "settings_appearance_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_performance),
                            icon = Icons.Outlined.Speed,
                            onClick = { settingsSubScreen = SettingsSubScreen.PERFORMANCE },
                            testTag = "settings_performance_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_local_music),
                            icon = Icons.Outlined.Home,
                            onClick = { settingsSubScreen = SettingsSubScreen.LOCAL_MUSIC },
                            testTag = "settings_local_music_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_storage),
                            icon = Icons.Outlined.SdStorage,
                            onClick = { settingsSubScreen = SettingsSubScreen.STORAGE },
                            testTag = "settings_storage_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_backup),
                            icon = Icons.Outlined.Archive,
                            onClick = { settingsSubScreen = SettingsSubScreen.BACKUP_RESTORE },
                            testTag = "settings_backup_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_misc),
                            icon = Icons.Outlined.Pending,
                            onClick = { settingsSubScreen = SettingsSubScreen.MISCELLANEOUS },
                            testTag = "settings_misc_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_diagnostics),
                            icon = Icons.Outlined.Troubleshoot,
                            onClick = { settingsSubScreen = SettingsSubScreen.DIAGNOSTICS },
                            testTag = "settings_diagnostics_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_language),
                            icon = Icons.Outlined.Language,
                            onClick = { settingsSubScreen = SettingsSubScreen.LANGUAGE },
                            testTag = "settings_language_row"
                        )
                        SettingsHairlineDivider()
                        SettingsNavRow(
                            title = stringResource(R.string.settings_category_credits),
                            icon = Icons.Outlined.Groups,
                            onClick = { settingsSubScreen = SettingsSubScreen.CREDITS },
                            testTag = "settings_credits_row"
                        )
                    }
                }

                // 5. Support the developer card
                item(key = "settings_support_card") {
                    SettingsGroupedCard {
                        SettingsNavRow(
                            title = stringResource(R.string.settings_support_title),
                            subtitle = stringResource(R.string.settings_support_subtitle),
                            icon = Icons.Outlined.FavoriteBorder,
                            onClick = { showBuyMeACoffee = true },
                            testTag = "settings_bmc_card_button"
                        )
                    }
                }

                // 6. Footer version & open-source links
                item(key = "settings_footer") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        val linkColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                        Text(
                            text = "artSie ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = " · ",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                        Text(
                            text = stringResource(R.string.settings_footer_github),
                            style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
                            color = linkColor,
                            modifier = Modifier
                                .clickable { settingsSubScreen = SettingsSubScreen.CREDITS }
                                .padding(horizontal = 2.dp, vertical = 4.dp)
                        )
                        Text(
                            text = " · ",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                        Text(
                            text = stringResource(R.string.settings_footer_gpl),
                            style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
                            color = linkColor,
                            modifier = Modifier
                                .clickable { settingsSubScreen = SettingsSubScreen.CREDITS }
                                .padding(horizontal = 2.dp, vertical = 4.dp)
                        )
                        Text(
                            text = " · ",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted
                        )
                        Text(
                            text = stringResource(R.string.settings_footer_credits),
                            style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
                            color = linkColor,
                            modifier = Modifier
                                .clickable { settingsSubScreen = SettingsSubScreen.CREDITS }
                                .padding(horizontal = 2.dp, vertical = 4.dp)
                                .testTag("settings_footer_credits_link")
                        )
                    }
                }
            }
        }
    }

    // Shared dialogs accessible from any sub-screen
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
