package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String, val isLight: Boolean) {
    LIGHT("Light", isLight = true),
    ROSE("Rose", isLight = true),
    SUNSET_UI("Sunset UI", isLight = true),
    MIDNIGHT("Midnight", isLight = false),
    DEEP_SPACE("Deep Space", isLight = false),
    AURORA("Aurora", isLight = false),
    CUSTOM("Custom", isLight = false)
}

@Serializable
enum class AppMode(val label: String) {
    ONLINE_AND_LOCAL("Online & Local"),
    LOCAL_ONLY("Local only")
}

@Serializable
enum class LibraryFastScrollMode(val label: String) {
    ALPHABET("Alphabet (A-Z)"),
    SCROLL_BAR("Scroll bar")
}

@Serializable
enum class HomeMusicSource(val label: String) {
    BOTH("Both"),
    Y_MUSIC("Y Music"),
    OPEN_MUSIC("Open")
}

@Serializable
enum class NowPlayingSkin(val label: String) {
    DEFAULT("Default"),
    POSTER("Poster"),
    VINYL("Vinyl"),
    SPEAKER("Speaker")
}

@Serializable
enum class PosterLyricsPosition(val label: String) {
    TOP("Top"),
    CENTER("Center"),
    BOTTOM("Bottom")
}

@Serializable
enum class SpeakerDesign(val label: String, val subtitle: String) {
    STUDIO_WOOFER("Studio Woofer", "Ambient cone & bolted bezel"),
    CARBON_KEVLAR("Carbon Kevlar", "Woven yellow Kevlar & brass"),
    TITANIUM_SILVER("Titanium", "Brushed silver Hi-Fi cone"),
    AMBER_VINTAGE("Vintage Paper", "Walnut rim & pleated cloth"),
    OBSIDIAN_NEON("Sub Glow", "Stealth cone & bass LED ring"),
    PEARL_CERAMIC("Ceramic White", "Satin pearl & soft surround")
}

@Serializable
enum class VinylFinish(val label: String) {
    SHIMMER("Shimmer"),
    METALLIC("Metallic"),
    GLITTER("Glitter"),
    PICTURE_DISC("Picture disc"),
    PINWHEEL("Pinwheel"),
    TRI_COLOR("Tri-Color"),
    CLASSIC_BLACK("Classic Wax"),
    AMBER_TRANSLUCENT("Amber Smoke"),
    BRUSHED_GOLD("Gold Master"),
    COBALT_CLEAR("Cobalt Ice");

    companion object {
        val featuredEntries: List<VinylFinish> = listOf(
            SHIMMER,
            METALLIC,
            GLITTER,
            PICTURE_DISC,
            PINWHEEL,
            TRI_COLOR
        )
    }
}

@Serializable
enum class KeepScreenOnMode(val label: String) {
    OFF("Off"),
    NOW_PLAYING("Now Playing"),
    ALWAYS("Always")
}

@Serializable
enum class AutoplayMode(val label: String) {
    OFF("Off"),
    FAMILIAR("Familiar"),
    DISCOVERY("Discovery")
}

@Serializable
enum class SecureDnsMode(
    val title: String,
    val subtitle: String,
    val endpointUrl: String?
) {
    OFF(
        title = "Off (System default)",
        subtitle = "Use your device or network's default DNS",
        endpointUrl = null
    ),
    CLOUDFLARE(
        title = "Cloudflare",
        subtitle = "cloudflare-dns.com/dns-query",
        endpointUrl = "https://cloudflare-dns.com/dns-query"
    ),
    GOOGLE(
        title = "Google",
        subtitle = "dns.google/dns-query",
        endpointUrl = "https://dns.google/dns-query"
    ),
    QUAD9(
        title = "Quad9",
        subtitle = "dns.quad9.net/dns-query",
        endpointUrl = "https://dns.quad9.net/dns-query"
    ),
    ADGUARD(
        title = "AdGuard",
        subtitle = "dns.adguard-dns.com/dns-query",
        endpointUrl = "https://dns.adguard-dns.com/dns-query"
    ),
    CUSTOM(
        title = "Custom",
        subtitle = "Enter a custom DNS-over-HTTPS URL",
        endpointUrl = null
    );

    fun summarySubtitle(customUrl: String): String {
        return when (this) {
            CUSTOM -> customUrl.trim().removePrefix("https://").ifBlank { subtitle }
            OFF -> title
            else -> title
        }
    }
}

@Serializable
enum class LyricsAnimationStyle(val label: String) {
    KARAOKE_GLOW("Rise & Glow"),
    SPRING_SLIDE("Spring Slide"),
    TYPEWRITER_FADE("Editorial Fade"),
    MINIMAL_FOCUS("Minimal Focus")
}

@Serializable
enum class DownloadLocationMode(val label: String) {
    PUBLIC_MUSIC_ARTSONG("Public Music/artSie"),
    CUSTOM_SAF("Custom SAF Folder"),
    PRIVATE_HIDDEN("Private Offline Package")
}

@Serializable
enum class DownloadQuality(
    val title: String,
    val detail: String,
    val summary: String,
    val maxAudioBitrateKbps: Int?
) {
    LOSSLESS(
        title = "Lossless",
        detail = "Bit-exact if a source has it, best Opus if not · ~35 MB per track",
        summary = "~35 MB per track, whatever the connection",
        maxAudioBitrateKbps = null
    ),
    HIGH(
        title = "High",
        detail = "Best audio on offer; source quality first · ~8 MB per track",
        summary = "~8 MB per track, source quality first",
        maxAudioBitrateKbps = 256
    ),
    STANDARD(
        title = "Standard",
        detail = "~128 kbps Opus · fits more on the device · ~4 MB per track",
        summary = "~128 kbps Opus · ~4 MB per track",
        maxAudioBitrateKbps = 140
    )
}

@Serializable
enum class ReplayGainMode(val label: String) {
    OFF("Off"),
    TRACK("Track"),
    ALBUM("Album"),
    SMART("Smart")
}

@Serializable
enum class EqualizerPreset(val label: String, val gainsDb: List<Float>) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST("Bass Boost", listOf(6.0f, 5.5f, 4.0f, 2.0f, 0.5f, 0f, 0f, 0f, 0.5f, 1.0f)),
    VOCAL("Vocal", listOf(-2.0f, -1.5f, -0.5f, 1.0f, 3.0f, 4.0f, 3.0f, 1.5f, 0f, -1.0f)),
    ROCK("Rock", listOf(4.5f, 3.5f, 2.0f, 0.5f, -1.5f, -1.0f, 1.5f, 3.0f, 4.0f, 4.5f)),
    ELECTRONIC("Electronic", listOf(5.0f, 4.5f, 2.0f, 0f, -1.5f, 1.0f, 0.5f, 2.5f, 4.0f, 4.5f)),
    ACOUSTIC("Acoustic", listOf(3.0f, 2.5f, 1.5f, 0.5f, 1.0f, 1.5f, 2.5f, 3.0f, 2.5f, 1.5f)),
    CLASSICAL("Classical", listOf(3.5f, 3.0f, 2.0f, 1.0f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3.5f)),
    JAZZ("Jazz", listOf(3.0f, 2.0f, 1.0f, 1.5f, -1.0f, -1.0f, 0f, 1.5f, 2.5f, 3.0f)),
    POP("Pop", listOf(-1.0f, 1.0f, 3.0f, 4.0f, 3.0f, 0.5f, -1.0f, -1.0f, 1.0f, 2.0f)),
    CUSTOM("Custom", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f));

    companion object {
        val selectablePresets: List<EqualizerPreset> = listOf(
            FLAT,
            BASS_BOOST,
            VOCAL,
            ROCK,
            ELECTRONIC,
            ACOUSTIC,
            CLASSICAL,
            JAZZ,
            POP
        )
        val bandLabels: List<String> = listOf(
            "31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz",
            "1k Hz", "2k Hz", "4k Hz", "8k Hz", "16k Hz"
        )
        val shortBandLabels: List<String> = listOf(
            "31", "62", "125", "250", "500",
            "1k", "2k", "4k", "8k", "16k"
        )
        val bandFrequenciesHz: FloatArray = floatArrayOf(
            31f, 62f, 125f, 250f, 500f,
            1000f, 2000f, 4000f, 8000f, 16000f
        )
        val speedPresets: List<Float> = listOf(0.75f, 1.0f, 1.25f, 1.5f)
    }
}

@Serializable
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DEEP_SPACE,
    val customTextColorArgb: Long = 0xFFF1F5FBL,
    val customAccentColorArgb: Long = 0xFF8B93FFL,
    val customTealColorArgb: Long = 0xFF3FDCA8L,
    val appMode: AppMode = AppMode.ONLINE_AND_LOCAL,
    val directSourceStreamEnabled: Boolean = true,
    val wifiStreamQuality: DownloadQuality = DownloadQuality.LOSSLESS,
    val mobileStreamQuality: DownloadQuality = DownloadQuality.LOSSLESS,
    val dolbyAtmosEnabled: Boolean = false,
    val nowPlayingSkin: NowPlayingSkin = NowPlayingSkin.DEFAULT,
    val posterLyricsFontSizeSp: Float = 42f,
    val posterLyricsPosition: PosterLyricsPosition = PosterLyricsPosition.BOTTOM,
    val posterLyricsLineCount: Int = 2,
    val vinylFinish: VinylFinish = VinylFinish.CLASSIC_BLACK,
    val speakerDesign: SpeakerDesign = SpeakerDesign.STUDIO_WOOFER,
    val spinCoverArt: Boolean = true,
    val vinylCoverDynamicBlur: Boolean = true,
    val vinylLandscapeFullDisc: Boolean = true,
    val dynamicCoverColorBgEnabled: Boolean = true,
    val nowPlayingBgBlurEnabled: Boolean = true,
    val nowPlayingBgBlurDp: Float = 14f,
    val showNowPlayingVolumeSlider: Boolean = true,
    val wallpaperEnabled: Boolean = true,
    val dynamicArtworkWallpaperEnabled: Boolean = false,
    val customWallpaperPath: String? = null,
    val wallpaperBlurDp: Float = 0f,
    val wallpaperDimAlpha: Float = 0.35f,
    val voiceButtonEnabled: Boolean = true,
    val voiceSpokenFeedbackEnabled: Boolean = true,
    val keepScreenOnMode: KeepScreenOnMode = KeepScreenOnMode.NOW_PLAYING,
    val disableBlendEffects: Boolean = false,
    val liquidGlassEnabled: Boolean = true,
    val reduceDynamicBlur: Boolean = false,
    val reduceAnimation: Boolean = false,
    val preferMusicOnly: Boolean = true,
    val bitPerfectMode: Boolean = true,
    val directUsbDacEnabled: Boolean = true,
    val leadInSilenceMs: Int = 120,
    val safeVolumeCapPercent: Int = 100,
    val hardwareVolumeControl: Boolean = true,
    val seamlessQualityUpgrade: Boolean = true,
    val losslessLookAheadCount: Int = 3,
    val pauseOnHeadphoneUnplug: Boolean = true,
    val pauseOnPhoneCall: Boolean = true,
    val autoplayMode: AutoplayMode = AutoplayMode.FAMILIAR,
    val playKeepsShuffle: Boolean = true,
    val eqPreset: EqualizerPreset = EqualizerPreset.FLAT,
    val eqPreampDb: Float = 0f,
    val useSystemEqualizer: Boolean = true,
    val eqBandGainsDb: List<Float> = List(10) { 0f },
    val stereoBalance: Float = 0f,
    val spatialAudioEnabled: Boolean = false,
    val toneBassDb: Float = 0f,
    val toneMidDb: Float = 0f,
    val toneTrebleDb: Float = 0f,
    val crossfadeSeconds: Int = 3,
    val fadeOnPlayPauseSkipMs: Int = 180,
    val skipSilenceEnabled: Boolean = false,
    val loudnessNormalizationEnabled: Boolean = false,
    val replayGainMode: ReplayGainMode = ReplayGainMode.OFF,
    val continueToNextAlbum: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerFadeOutEnabled: Boolean = true,
    val autoRomanizeLyrics: Boolean = true,
    val lyricsAnimationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KARAOKE_GLOW,
    val downloadQuality: DownloadQuality = DownloadQuality.LOSSLESS,
    val downloadWifiOnly: Boolean = false,
    val downloadLocationMode: DownloadLocationMode = DownloadLocationMode.PUBLIC_MUSIC_ARTSONG,
    val downloadCustomSafUri: String? = null,
    val downloadPathTemplate: String = "{albumartist}/{album}/{artist} - {title}",
    val downloadPlaylistTemplate: String = "Playlists/{playlist}/{tracknumber} - {artist} - {title}",
    val downloadFolderTemplate: String = "{album_artist}/{album}",
    val downloadFilenameTemplate: String = "{track_num} - {title}",
    val downloadPerPlaylistFolder: Boolean = true,
    val keepPlaylistsUpdated: Boolean = false,
    val downloadLikedSongs: Boolean = false,
    val downloadedPlaylistIds: Set<String> = emptySet(),
    val lastPlaylistDownloadSyncMs: Long = 0L,
    val tagAlbumArtistOnDownload: Boolean = true,
    val libraryFastScrollMode: LibraryFastScrollMode = LibraryFastScrollMode.ALPHABET,
    val filterNonMusicAudio: Boolean = true,
    val skipNomediaFolders: Boolean = true,
    val ignoreShortAudioSeconds: Int = 15,
    val songCacheLimitMb: Int = 512,
    val showCachedSongsFolder: Boolean = false,
    val playNextOnSwipe: Boolean = false,
    val dontRepeatSongsInSession: Boolean = false,
    val stopMusicOnCloseFromRecents: Boolean = true,
    val hideStatusBarInPlayer: Boolean = false,
    val showQueueHistory: Boolean = false,
    val hideSongStatus: Boolean = false,
    val smartAudioAlignment: Boolean = true,
    val bestPartButton: Boolean = false,
    val secureDnsMode: SecureDnsMode = SecureDnsMode.OFF,
    val customDnsUrl: String = "",
    val showStatsForNerds: Boolean = true,
    val partyServerUrl: String = "",
    val activeProfileName: String = "Primary Listener"
) {
    val normalizedEqBands: List<Float>
        get() = if (eqBandGainsDb.size == 10) {
            eqBandGainsDb.map { it.coerceIn(-12f, 12f) }
        } else {
            List(10) { idx -> eqBandGainsDb.getOrElse(idx) { 0f }.coerceIn(-12f, 12f) }
        }

    val hasActiveStudioDsp: Boolean
        get() = dolbyAtmosEnabled || (!useSystemEqualizer && (
            kotlin.math.abs(eqPreampDb) > 0.05f ||
                normalizedEqBands.any { kotlin.math.abs(it) > 0.05f } ||
                kotlin.math.abs(toneBassDb) > 0.05f ||
                kotlin.math.abs(toneMidDb) > 0.05f ||
                kotlin.math.abs(toneTrebleDb) > 0.05f ||
                kotlin.math.abs(stereoBalance) > 0.01f ||
                spatialAudioEnabled ||
                loudnessNormalizationEnabled ||
                replayGainMode != ReplayGainMode.OFF
            ))
}

@Serializable
enum class QualityBadge(val label: String) {
    BIT_PERFECT("Bit-Perfect"),
    ORIGINAL_QUALITY("Original Quality"),
    LOSSLESS_UPGRADED("Seamless FLAC"),
    ADAPTIVE_MIX("Adaptive Mix")
}

@Serializable
data class PipelineStage(
    val stageName: String,
    val detail: String,
    val spec: String,
    val isBypassed: Boolean = false
)

@Serializable
data class LookAheadEntry(
    val trackId: String,
    val title: String,
    val formatBadge: String,
    val isCached: Boolean,
    val upgradedFromLossy: Boolean = false
)

@Serializable
enum class FidelityTier {
    BIT_PERFECT,
    DIRECT_OUTPUT,
    ORIGINAL_QUALITY,
    BLUETOOTH,
    MODIFIED
}

@Serializable
data class AudioPipelineState(
    val sourceStage: PipelineStage = PipelineStage("Source", "Idle", "—"),
    val decoderStage: PipelineStage = PipelineStage("Decoder", "Standby", "PCM Float"),
    val dspStage: PipelineStage = PipelineStage("DSP", "Bit-Perfect Bypass", "0 dB Gain", isBypassed = true),
    val outputStage: PipelineStage = PipelineStage("Output", "Device Speaker", "24b/48kHz"),
    val badge: QualityBadge = QualityBadge.ORIGINAL_QUALITY,
    val fidelityTier: FidelityTier = FidelityTier.BIT_PERFECT,
    val fidelityTitle: String = "Bit-Perfect",
    val fidelityScore: Int = 100,
    val fidelityPillLabel: String = "Direct PCM",
    val fidelitySecondaryPill: String? = null,
    val fidelityCaption: String = "Verified bit-perfect • Matched rate & depth",
    val usbDacConnected: Boolean = false,
    val usbDacName: String? = null,
    val activeSampleRateHz: Int = 48000,
    val activeBitDepth: Int = 24,
    val leadInActive: Boolean = false,
    val lookAheadQueue: List<LookAheadEntry> = emptyList(),
    // Detailed signal-path telemetry matching the Audio Pipeline dialog
    val sourceLabel: String = "Idle",
    val formatLabel: String = "—",
    val bitDepthLabel: String = "—",
    val sampleRateLabel: String = "—",
    val bitrateLabel: String = "—",
    val pcmDataRateLabel: String = "—",
    val channelsLabel: String = "Stereo",
    val decoderName: String = "Standby",
    val resamplerIoRate: String = "48 kHz → 48 kHz",
    val resamplerType: String = "None",
    val resamplerCutoff: String = "—",
    val resamplerQuality: String = "Passthrough",
    val dspPcmFormat: String = "Bypassed",
    val dspSampleRate: String = "48 kHz",
    val dspProcessing: String = "Bypassed",
    val outputApi: String = "Direct PCM",
    val bitExactLabel: String = "Yes — Direct PCM",
    val outputDeviceName: String = "speaker",
    val outputRoute: String = "Built-in Speaker",
    val outputTransport: String = "Direct PCM",
    val decodedPcmSpec: String = "16-bit / 48 kHz / Stereo",
    val activeDacOutputSpec: String = "16-bit PCM / 48 kHz / Stereo"
)

@Serializable
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

@Serializable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
    val romanizedText: String? = null,
    val words: List<LyricWord> = emptyList()
)

@Serializable
data class LyricsDocument(
    val trackId: String,
    val provider: String,
    val isSynced: Boolean,
    val offsetMs: Long = 0L,
    val estimatedBpm: Int = 104,
    val beatOffsetMs: Long = 0L,
    val hasRealLyrics: Boolean = true,
    val isOnlineSource: Boolean = false,
    val onlineLyricsRemoved: Boolean = false,
    val lines: List<LyricLine> = emptyList()
)

@Serializable
data class PartySessionState(
    val roomCode: String = "",
    val hostName: String = "Local Host",
    val isHost: Boolean = false,
    val isActive: Boolean = false,
    val connectedPeers: List<String> = emptyList(),
    val statusNote: String = "Ready to start or join a manual queue session",
    val lastError: String? = null
)
