package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.ArtSongDatabase
import com.example.data.local.AuthCookieStore
import com.example.data.local.ExcludedTracksStore
import com.example.data.local.IntegrationsStore
import com.example.data.local.MusicSourceConfigStore
import com.example.data.local.RecentPlaysStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.DiscordPresenceClient
import com.example.data.remote.InnerTubeClient
import com.example.data.remote.ListenBrainzClient
import com.example.data.remote.OpenMusicRepository
import com.example.data.remote.SecureDnsResolver
import com.example.data.remote.SpotifyIntegrationClient
import com.example.data.repository.DownloadManager
import com.example.data.repository.LocalBackupRepository
import com.example.data.repository.LocalLibraryScanner
import com.example.data.repository.LocalScanOptions
import com.example.data.repository.LyricsEngine
import com.example.data.repository.OnlineArtworkResolver
import com.example.data.repository.StreamingAndImportClient
import com.example.data.repository.YouTubeMusicRepository
import com.example.playback.AudioPipelineEngine
import com.example.playback.DiagnosticLogger
import com.example.playback.PlaybackManager
import com.example.playback.StreamCacheProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val logger = DiagnosticLogger(application)
    val database = ArtSongDatabase.getInstance(application)
    val prefsRepo = UserPreferencesRepository(application)
    val authCookieStore = AuthCookieStore(application)
    val musicSourceConfigStore = MusicSourceConfigStore(application)
    val integrationsStore = IntegrationsStore(application)
    val recentPlaysStore = RecentPlaysStore(application)
    val excludedTracksStore = ExcludedTracksStore(application)

    val secureDnsResolver = SecureDnsResolver()

    val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(secureDnsResolver)
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 12
            }
        )
        .connectionPool(ConnectionPool(20, 5, TimeUnit.MINUTES))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val streamCacheProvider = StreamCacheProvider(
        context = application,
        sharedHttpClient = sharedHttpClient,
        authHeadersProvider = musicSourceConfigStore::authHeadersForUrl
    )

    val innerTubeClient = InnerTubeClient(
        authCookieStore = authCookieStore,
        logger = logger,
        context = application,
        sharedHttpClient = sharedHttpClient,
        streamOpeningSeeder = { vid, url -> streamCacheProvider.verifyAndSeedOpening(vid, url) },
        maxAudioBitrateKbpsProvider = {
            val prefs = latestPreferences
            val isUnmeteredOrWifi = runCatching {
                val cm = application.getSystemService(android.net.ConnectivityManager::class.java)
                    ?: return@runCatching true
                val network = cm.activeNetwork ?: return@runCatching true
                val caps = cm.getNetworkCapabilities(network) ?: return@runCatching true
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            }.getOrDefault(true)
            val activeQuality = if (isUnmeteredOrWifi) prefs.wifiStreamQuality else prefs.mobileStreamQuality
            activeQuality.maxAudioBitrateKbps
        }
    )

    val youTubeMusicRepository = YouTubeMusicRepository(
        context = application,
        innerTubeClient = innerTubeClient,
        authCookieStore = authCookieStore,
        trackDao = database.trackDao(),
        tasteMemoryDao = database.tasteMemoryDao(),
        logger = logger,
        streamCacheProvider = streamCacheProvider
    )

    val openMusicRepository = OpenMusicRepository(
        configStore = musicSourceConfigStore,
        sharedHttpClient = sharedHttpClient,
        logger = logger,
        streamCacheProvider = streamCacheProvider,
        cacheDir = application.cacheDir
    )

    val audioPipeline = AudioPipelineEngine(
        context = application,
        dacProfileDao = database.dacProfileDao(),
        logger = logger
    )

    val playbackManager = PlaybackManager(
        context = application,
        trackDao = database.trackDao(),
        dacProfileDao = database.dacProfileDao(),
        tasteMemoryDao = database.tasteMemoryDao(),
        prefsRepo = prefsRepo,
        audioPipeline = audioPipeline,
        logger = logger,
        recentPlaysStore = recentPlaysStore
    ).apply {
        streamingFastPeek = { track ->
            if (track.isOpenMusicTrack) {
                openMusicRepository.peekCachedTrack(track)
            } else {
                youTubeMusicRepository.peekCachedTrack(track)
            }
        }
        streamingUriResolver = { track, forceRefresh ->
            if (track.isOpenMusicTrack) {
                openMusicRepository.resolveTrackForPlaybackResult(track, forceRefresh).getOrDefault(track)
            } else {
                youTubeMusicRepository.resolveTrackForPlayback(track, forceRefresh)
            }
        }
        streamingResultResolver = { track, forceRefresh ->
            if (track.isOpenMusicTrack) {
                openMusicRepository.resolveTrackForPlaybackResult(track, forceRefresh)
            } else {
                youTubeMusicRepository.resolveTrackForPlaybackResult(track, forceRefresh)
            }
        }
        streamingVideoFastPeek = { track ->
            youTubeMusicRepository.peekCachedVideoTrack(track)
        }
        streamingVideoQualityPeek = { track ->
            youTubeMusicRepository.peekCachedVideoQuality(track)
        }
        streamingIsArtTrackOnlyPeek = { track ->
            youTubeMusicRepository.isArtTrackOnlyVideo(track)
        }
        onTrackVideoAvailabilityDetected = { track, available ->
            youTubeMusicRepository.recordTrackVideoAvailability(track, available)
        }
        streamingVideoResolver = { track, forceRefresh ->
            youTubeMusicRepository.resolveVideoTrackForPlaybackResult(track, forceRefresh)
        }
        streamingVideoByHeightResolver = { track, forceRefresh, preferredHeightPx ->
            youTubeMusicRepository.resolveVideoTrackForPlaybackResult(track, forceRefresh, preferredHeightPx)
        }
        streamingVideoQualitiesResolver = { track, forceRefresh ->
            youTubeMusicRepository.fetchPlayableVideoQualities(track, forceRefresh)
        }
        onVideoQualitySelected = { track, option ->
            youTubeMusicRepository.cacheSelectedVideoQuality(track, option)
        }
        onStreamPlaybackError = { failedTrack ->
            if (failedTrack.isOpenMusicTrack) {
                openMusicRepository.markStreamFailed(failedTrack)
            } else {
                youTubeMusicRepository.markStreamFailed(failedTrack, failedTrack.uri)
            }
        }
        onStreamPlaybackSuccess = { activeTrack ->
            if (activeTrack.isOpenMusicTrack) {
                openMusicRepository.clearStreamFailures(activeTrack)
            } else {
                youTubeMusicRepository.clearStreamFailures(activeTrack)
            }
        }
        onVideoStreamPlaybackError = { failedTrack, failedUrl ->
            youTubeMusicRepository.markVideoStreamFailed(failedTrack, failedUrl)
        }
        onVideoStreamPlaybackSuccess = { activeTrack ->
            youTubeMusicRepository.clearVideoStreamFailures(activeTrack)
        }
        onPlaybackBusyChanged = { busy ->
            youTubeMusicRepository.setPlaybackBusy(busy)
            openMusicRepository.setPlaybackBusy(busy)
        }
        onCancelPrewarmForVideo = { vid ->
            if (vid.startsWith("ia_") || vid.startsWith("jam_") || vid.startsWith("sub_") || vid.startsWith("jf_")) {
                openMusicRepository.cancelPrewarm(vid)
            } else {
                youTubeMusicRepository.cancelPrewarmForVideo(vid)
            }
        }
        onPrebufferNextTrack = { track ->
            if (track.isOpenMusicTrack) {
                openMusicRepository.prebufferNextTrack(track)
            } else {
                youTubeMusicRepository.prebufferNextTrack(track)
            }
        }
        onCachePlayedTrackForOffline = { track ->
            if (track.isOpenMusicTrack) {
                openMusicRepository.cacheTrackForOffline(track, isPinnedLiked = track.isLiked)
            } else {
                youTubeMusicRepository.cacheTrackForOffline(track, isPinnedLiked = track.isLiked)
            }
        }
    }.also { pm ->
        youTubeMusicRepository.activePlayingVideoIdProvider = { pm.currentPlayingVideoId() }
        youTubeMusicRepository.onStreamResolved = { videoId, stream ->
            pm.onExternalStreamResolved(videoId, stream.url, stream.codec, stream.bitrateKbps)
        }
        openMusicRepository.activePlayingCacheIdProvider = { pm.currentPlayingVideoId() }
        openMusicRepository.onStreamResolved = { cacheId, url, codec, bitrateKbps ->
            pm.onExternalStreamResolved(cacheId, url, codec, bitrateKbps)
        }
    }

    val scanner = LocalLibraryScanner(
        context = application,
        trackDao = database.trackDao(),
        folderDao = database.folderDao(),
        logger = logger,
        excludedTracksStore = excludedTracksStore
    )

    val streamingClient = StreamingAndImportClient(
        trackDao = database.trackDao(),
        playlistDao = database.playlistDao(),
        addonServerDao = database.addonServerDao(),
        ytmRepo = youTubeMusicRepository,
        logger = logger,
        openMusicRepository = openMusicRepository
    )

    val lyricsEngine = LyricsEngine(
        context = application,
        trackDao = database.trackDao(),
        logger = logger
    )

    val downloadManager = DownloadManager(
        context = application,
        downloadDao = database.downloadDao(),
        logger = logger,
        sharedHttpClient = sharedHttpClient,
        streamRefresher = { track ->
            if (track.isOpenMusicTrack) {
                openMusicRepository.resolveTrackForDownloadResult(
                    track = track,
                    forceRefresh = track.uri.startsWith("http://") || track.uri.startsWith("https://")
                )
            } else {
                youTubeMusicRepository.resolveTrackForPlaybackResult(track, forceRefresh = true)
            }
        },
        videoStreamRefresher = { track ->
            youTubeMusicRepository.resolveVideoTrackForPlaybackResult(track, forceRefresh = true)
        },
        videoHeightStreamRefresher = { track, heightPx ->
            youTubeMusicRepository.resolveVideoTrackForPlaybackResult(
                track = track,
                forceRefresh = true,
                preferredHeightPx = heightPx
            )
        },
        audioFormatRefresher = { track, preferredContainer, preferredBitrateKbps, excludedUrls, excludedClients ->
            youTubeMusicRepository.resolveDownloadAudioCandidatesForRetry(
                track = track,
                preferredContainer = preferredContainer,
                preferredBitrateKbps = preferredBitrateKbps,
                excludedUrls = excludedUrls,
                excludedClients = excludedClients
            )
        },
        videoFormatRefresher = { track, targetHeightPx, preferredContainer, excludedUrls, excludedClients ->
            youTubeMusicRepository.resolveDownloadVideoCandidatesForRetry(
                track = track,
                targetHeightPx = targetHeightPx,
                preferredContainer = preferredContainer,
                excludedUrls = excludedUrls,
                excludedClients = excludedClients
            )
        },
        authHeadersProvider = musicSourceConfigStore::authHeadersForUrl
    ).also { dm ->
        dm.onVideoDownloaded = { track, savedUri ->
            if (track.isYouTubeMusicTrack) {
                youTubeMusicRepository.registerOfflineVideoUri(track, savedUri)
            }
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching {
                    val parsed = android.net.Uri.parse(savedUri)
                    val isMediaStoreVideo = savedUri.startsWith("content://media/") && savedUri.contains("/video/")
                    val idSuffix = savedUri.substringAfterLast('/', "").substringBefore('?')
                    val localVideoId = when {
                        isMediaStoreVideo && idSuffix.toLongOrNull() != null -> "msv_$idSuffix"
                        else -> "dlv_${track.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")}"
                    }
                    val rawName = when {
                        savedUri.startsWith("file://") -> java.io.File(parsed.path.orEmpty()).name
                        savedUri.startsWith("content://") -> {
                            runCatching {
                                application.contentResolver.query(
                                    parsed,
                                    arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                                    null,
                                    null,
                                    null
                                )?.use { c ->
                                    if (c.moveToFirst()) c.getString(0) else null
                                }
                            }.getOrNull() ?: parsed.lastPathSegment?.substringAfterLast('/').orEmpty()
                        }
                        else -> track.fileName
                    }
                    val ext = rawName.substringAfterLast('.', "").lowercase()
                        .takeIf { it in setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp") }
                        ?: "mp4"
                    val safeFileName = if (rawName.substringAfterLast('.', "").lowercase() in setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp")) {
                        rawName
                    } else {
                        "${track.title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim().ifBlank { localVideoId }}.$ext"
                    }
                    val folderPath = when {
                        savedUri.startsWith("file://") -> java.io.File(parsed.path.orEmpty()).parent ?: "Offline Videos"
                        savedUri.startsWith("content://media/") -> "Movies/artSie"
                        else -> "Offline Videos"
                    }
                    val localVideoTrack = com.example.data.model.Track(
                        id = localVideoId,
                        title = track.title,
                        artist = track.artist,
                        albumArtist = track.albumArtist,
                        album = track.album,
                        trackNumber = track.trackNumber,
                        durationMs = track.durationMs,
                        uri = savedUri,
                        artworkUri = track.artworkUri,
                        folderPath = folderPath,
                        fileName = safeFileName,
                        sourceType = com.example.data.model.SourceType.LOCAL,
                        codec = com.example.data.model.AudioCodec.fromExtensionOrMime(ext)
                            .takeIf { it != com.example.data.model.AudioCodec.UNKNOWN }
                            ?: com.example.data.model.AudioCodec.M4A,
                        sampleRateHz = track.sampleRateHz.takeIf { it > 0 } ?: 48000,
                        bitDepth = 16,
                        bitrateKbps = track.bitrateKbps.takeIf { it > 0 } ?: 192,
                        videoStreamUrl = savedUri,
                        genre = track.genre,
                        year = track.year
                    )
                    excludedTracksStore.unexcludeByUriOrFileName(savedUri, safeFileName)
                    database.trackDao().upsertTrack(localVideoTrack)
                }.onFailure { err ->
                    logger.log("Downloads", "Failed to index downloaded video: ${err.message}")
                }
            }
        }
        dm.onPublicFileSaved = { savedUri, fileName ->
            excludedTracksStore.unexcludeByUriOrFileName(savedUri, fileName)
        }
        dm.prefsProvider = { latestPreferences }
    }

    @Volatile var latestPreferences: com.example.data.model.UserPreferences = com.example.data.model.UserPreferences()

    val onlineArtworkResolver = OnlineArtworkResolver(
        context = application,
        trackDao = database.trackDao(),
        recentPlaysStore = recentPlaysStore,
        playbackManager = playbackManager,
        innerTubeClient = innerTubeClient,
        http = sharedHttpClient,
        logger = logger
    )

    val backupRepo = LocalBackupRepository(
        context = application,
        trackDao = database.trackDao(),
        playlistDao = database.playlistDao(),
        prefsRepo = prefsRepo,
        logger = logger
    )

    val listenBrainzClient = ListenBrainzClient(
        httpClient = sharedHttpClient,
        logger = logger
    )

    val spotifyIntegrationClient = SpotifyIntegrationClient(
        httpClient = sharedHttpClient,
        logger = logger
    )

    val discordPresenceClient = DiscordPresenceClient(
        httpClient = sharedHttpClient,
        logger = logger
    )
}

class ArtSongApplication : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            val initialPrefs = runCatching { container.prefsRepo.preferencesFlow.first() }.getOrNull()
            if (initialPrefs != null) {
                container.latestPreferences = initialPrefs
                container.secureDnsResolver.updateConfig(initialPrefs.secureDnsMode, initialPrefs.customDnsUrl)
            }
            container.streamCacheProvider.warmupCache(initialLimitMb = initialPrefs?.songCacheLimitMb)
            container.prefsRepo.preferencesFlow.collect { latest ->
                container.latestPreferences = latest
                container.secureDnsResolver.updateConfig(latest.secureDnsMode, latest.customDnsUrl)
            }
        }
        appScope.launch { container.innerTubeClient.warmupForInstantPlayback() }
        appScope.launch { container.openMusicRepository.warmupForInstantPlayback() }
        appScope.launch {
            container.scanner.purgeLegacyDemoTracks()
            container.database.playlistDao().deletePlaylist("pl_audiophile_demo")
            if (container.scanner.hasAudioPermission()) {
                val p = runCatching { container.prefsRepo.preferencesFlow.first() }.getOrNull()
                val options = if (p != null) {
                    LocalScanOptions(
                        filterNonMusicAudio = p.filterNonMusicAudio,
                        skipNomediaFolders = p.skipNomediaFolders,
                        ignoreShortAudioSeconds = p.ignoreShortAudioSeconds
                    )
                } else {
                    LocalScanOptions()
                }
                container.scanner.scanMediaStore(options, respectExclusions = true)
            }
            val tracks = container.database.trackDao().getAllTracksSnapshot()
            container.onlineArtworkResolver.scheduleBackfillForTracks(tracks)
        }
        startIntegrationObservers()
    }

    private fun startIntegrationObservers() {
        // Discord Rich Presence observer
        appScope.launch {
            data class PresenceSnapshot(
                val trackId: String?,
                val isPlaying: Boolean,
                val outputLabel: String,
                val discordKey: Int
            )
            combine(
                container.playbackManager.uiState,
                container.audioPipeline.pipelineState,
                container.integrationsStore.state
            ) { pb, pipe, integ ->
                Triple(pb, pipe, integ)
            }.distinctUntilChanged { old, new ->
                val (oldPb, oldPipe, oldInt) = old
                val (newPb, newPipe, newInt) = new
                val oldOut = if (oldPipe.usbDacConnected && !oldPipe.usbDacName.isNullOrBlank()) oldPipe.usbDacName else oldPipe.outputStage.detail
                val newOut = if (newPipe.usbDacConnected && !newPipe.usbDacName.isNullOrBlank()) newPipe.usbDacName else newPipe.outputStage.detail
                PresenceSnapshot(
                    trackId = oldPb.currentTrack?.id,
                    isPlaying = oldPb.isPlaying,
                    outputLabel = oldOut.orEmpty(),
                    discordKey = oldInt.hashCode()
                ) == PresenceSnapshot(
                    trackId = newPb.currentTrack?.id,
                    isPlaying = newPb.isPlaying,
                    outputLabel = newOut.orEmpty(),
                    discordKey = newInt.hashCode()
                )
            }.collect { (pb, pipe, integ) ->
                val outputLabel = when {
                    pipe.usbDacConnected && !pipe.usbDacName.isNullOrBlank() -> pipe.usbDacName
                    pipe.outputStage.detail.isNotBlank() -> pipe.outputStage.detail
                    else -> null
                }
                val qualityLabel = pb.currentTrack?.formatBadge?.takeIf { it.isNotBlank() }
                container.discordPresenceClient.updatePresence(
                    token = container.integrationsStore.getDiscordToken(),
                    state = integ,
                    track = pb.currentTrack,
                    isPlaying = pb.isPlaying,
                    positionMs = container.playbackManager.positionMs.value,
                    audioQualityLabel = qualityLabel,
                    outputDeviceLabel = outputLabel
                )
            }
        }

        // ListenBrainz playing_now & single scrobble observer
        appScope.launch {
            var lastNowPlayingTrackId: String? = null
            var lastScrobbledTrackId: String? = null
            combine(
                container.playbackManager.uiState,
                container.playbackManager.positionMs,
                container.integrationsStore.state
            ) { pb, posMs, integ ->
                Triple(pb, posMs, integ)
            }.collect { (pb, posMs, integ) ->
                if (!integ.isListenBrainzConnected || !integ.listenBrainzEnabled) {
                    lastNowPlayingTrackId = null
                    return@collect
                }
                val track = pb.currentTrack ?: return@collect
                if (!pb.isPlaying) return@collect
                val token = container.integrationsStore.getListenBrainzToken() ?: return@collect

                if (track.id != lastNowPlayingTrackId) {
                    lastNowPlayingTrackId = track.id
                    lastScrobbledTrackId = null
                    container.listenBrainzClient.submitNowPlaying(token, track)
                }

                val durationMs = if (track.durationMs > 0L) track.durationMs else pb.durationMs
                val thresholdMs = when {
                    durationMs <= 10_000L -> Long.MAX_VALUE
                    durationMs < 60_000L -> durationMs / 2L
                    else -> minOf(durationMs / 2L, 240_000L).coerceAtLeast(30_000L)
                }
                if (posMs >= thresholdMs && track.id != lastScrobbledTrackId) {
                    lastScrobbledTrackId = track.id
                    container.listenBrainzClient.submitListen(token, track)
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient {
                container.sharedHttpClient.newBuilder()
                    .dispatcher(
                        Dispatcher().apply {
                            maxRequests = 24
                            maxRequestsPerHost = 6
                        }
                    )
                    .addNetworkInterceptor { chain ->
                        val req = chain.request()
                        val extra = container.musicSourceConfigStore.authHeadersForUrl(req.url.toString())
                        if (extra.isEmpty()) {
                            chain.proceed(req)
                        } else {
                            val b = req.newBuilder()
                            for ((k, v) in extra) {
                                if (req.header(k) == null) b.header(k, v)
                            }
                            chain.proceed(b.build())
                        }
                    }
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .precision(coil.size.Precision.INEXACT)
            .crossfade(100)
            .build()
    }
}
