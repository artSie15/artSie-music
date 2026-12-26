package com.example.playback

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.example.data.local.DacProfileDao
import com.example.data.model.AudioCodec
import com.example.data.model.AudioPipelineState
import com.example.data.model.DacProfile
import com.example.data.model.LookAheadEntry
import com.example.data.model.PipelineStage
import com.example.data.model.QualityBadge
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class DetectedOutputDevice(
    val id: String,
    val name: String,
    val typeLabel: String,
    val isUsbDac: Boolean,
    val maxSampleRateHz: Int,
    val maxBitDepth: Int,
    val supportsBitPerfectDirect: Boolean
)

class AudioPipelineEngine(
    private val context: Context,
    private val dacProfileDao: DacProfileDao,
    private val logger: DiagnosticLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _pipelineState = MutableStateFlow(AudioPipelineState())
    val pipelineState: StateFlow<AudioPipelineState> = _pipelineState.asStateFlow()

    private val _activeDevice = MutableStateFlow(defaultSpeakerDevice())
    val activeDevice: StateFlow<DetectedOutputDevice> = _activeDevice.asStateFlow()

    private val _availableOutputs = MutableStateFlow<List<DetectedOutputDevice>>(listOf(defaultSpeakerDevice()))
    val availableOutputs: StateFlow<List<DetectedOutputDevice>> = _availableOutputs.asStateFlow()

    private var lastSampleRateHz: Int = 48000
    private var lastBitDepth: Int = 24
    private var volumePersistJob: Job? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshDevices()
        }
    }

    init {
        runCatching { audioManager.registerAudioDeviceCallback(deviceCallback, null) }
        refreshDevices()
    }

    fun refreshDevices() {
        scope.launch {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val usbAudioDevice = findUsbAudioHardwareName()
            val mapped = outputs.mapNotNull { info ->
                when (info.type) {
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_ACCESSORY -> {
                        val rates = info.sampleRates.filter { it > 0 }
                        val maxRate = rates.maxOrNull() ?: 384000
                        DetectedOutputDevice(
                            id = "usb_${info.id}_${info.productName}",
                            name = usbAudioDevice ?: info.productName?.toString().orEmpty().ifBlank { "USB Audio DAC" },
                            typeLabel = "USB DAC (UAC2 Direct)",
                            isUsbDac = true,
                            maxSampleRateHz = maxRate.coerceAtLeast(192000),
                            maxBitDepth = 32,
                            supportsBitPerfectDirect = true
                        )
                    }
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> DetectedOutputDevice(
                        id = "wired_${info.id}",
                        name = info.productName?.toString()?.ifBlank { "Wired Headphones" } ?: "Wired Headphones",
                        typeLabel = "3.5mm / Wired",
                        isUsbDac = false,
                        maxSampleRateHz = info.sampleRates.maxOrNull() ?: 96000,
                        maxBitDepth = 24,
                        supportsBitPerfectDirect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    )
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> DetectedOutputDevice(
                        id = "bt_${info.id}_${info.productName}",
                        name = info.productName?.toString()?.ifBlank { "Bluetooth Audio" } ?: "Bluetooth Audio",
                        typeLabel = if (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET) "LE Audio" else "Bluetooth A2DP",
                        isUsbDac = false,
                        maxSampleRateHz = info.sampleRates.maxOrNull() ?: 96000,
                        maxBitDepth = 24,
                        supportsBitPerfectDirect = false
                    )
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> DetectedOutputDevice(
                        id = "speaker_builtin",
                        name = "Device Speaker",
                        typeLabel = "Internal DAC",
                        isUsbDac = false,
                        maxSampleRateHz = 48000,
                        maxBitDepth = 24,
                        supportsBitPerfectDirect = false
                    )
                    else -> null
                }
            }.distinctBy { it.id }

            _availableOutputs.value = mapped.ifEmpty { listOf(defaultSpeakerDevice()) }
            val preferred = mapped.firstOrNull { it.isUsbDac }
                ?: mapped.firstOrNull { it.typeLabel.contains("Wired") }
                ?: mapped.firstOrNull { it.typeLabel.contains("Bluetooth") || it.typeLabel.contains("LE Audio") }
                ?: detectPrimaryOutputDevice()

            _activeDevice.value = preferred
            logger.log("AudioPipeline", "Active output route: ${preferred.name} (${preferred.typeLabel}, max ${preferred.maxBitDepth}b/${preferred.maxSampleRateHz / 1000}kHz)")

            val existing = dacProfileDao.getProfile(preferred.id)
            if (existing == null) {
                dacProfileDao.upsertProfile(
                    DacProfile(
                        deviceId = preferred.id,
                        deviceName = preferred.name,
                        isUsbDirect = preferred.isUsbDac,
                        maxSampleRateHz = preferred.maxSampleRateHz,
                        maxBitDepth = preferred.maxBitDepth,
                        savedVolumePercent = if (preferred.isUsbDac) 45 else 100,
                        safeVolumeCapPercent = 100,
                        leadInSilenceMs = if (preferred.isUsbDac) 180 else 60,
                        hardwareVolumeSupported = !preferred.isUsbDac || preferred.supportsBitPerfectDirect
                    )
                )
            } else if (existing.safeVolumeCapPercent == 85) {
                dacProfileDao.upsertProfile(existing.copy(safeVolumeCapPercent = 100))
            }
        }
    }

    private fun defaultSpeakerDevice() = DetectedOutputDevice(
        id = "speaker_builtin",
        name = "Device Speaker",
        typeLabel = "Internal DAC",
        isUsbDac = false,
        maxSampleRateHz = 48000,
        maxBitDepth = 24,
        supportsBitPerfectDirect = false
    )

    private fun detectPrimaryOutputDevice(): DetectedOutputDevice {
        val usbName = findUsbAudioHardwareName()
        return if (usbName != null) {
            DetectedOutputDevice(
                id = "usb_direct_$usbName",
                name = usbName,
                typeLabel = "USB DAC (UAC2 Direct)",
                isUsbDac = true,
                maxSampleRateHz = 384000,
                maxBitDepth = 32,
                supportsBitPerfectDirect = true
            )
        } else {
            DetectedOutputDevice(
                id = "speaker_builtin",
                name = "Device Speaker",
                typeLabel = "Internal DAC",
                isUsbDac = false,
                maxSampleRateHz = 48000,
                maxBitDepth = 24,
                supportsBitPerfectDirect = false
            )
        }
    }

    private fun findUsbAudioHardwareName(): String? {
        val devices = usbManager?.deviceList?.values ?: return null
        for (device in devices) {
            for (i in 0 until device.interfaceCount) {
                if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                    return device.productName ?: device.manufacturerName ?: "USB Audio Class 2.0 DAC"
                }
            }
        }
        return null
    }

    fun selectOutputDevice(device: DetectedOutputDevice) {
        _activeDevice.value = device
        logger.log("AudioPipeline", "User selected output route: ${device.name}")
    }

    /**
     * Evaluates and builds the live audio pipeline state for a track + look-ahead queue.
     * Returns true if sample-rate or bit-depth changed (requiring DAC lead-in silence).
     */
    fun planPath(
        track: Track?,
        upcomingTracks: List<Track>,
        prefs: UserPreferences
    ): Boolean {
        if (track == null) {
            _pipelineState.value = AudioPipelineState(
                usbDacConnected = _activeDevice.value.isUsbDac,
                usbDacName = _activeDevice.value.takeIf { it.isUsbDac }?.name
            )
            return false
        }

        val device = _activeDevice.value
        val upgraded = prefs.seamlessQualityUpgrade && !track.upgradeFlacUri.isNullOrBlank()
        val effectiveCodec = if (upgraded) AudioCodec.FLAC else track.codec
        val effectiveSampleRate = if (upgraded) maxOf(track.sampleRateHz, 96000) else track.sampleRateHz
        val effectiveBitDepth = if (upgraded) maxOf(track.bitDepth, 24) else track.bitDepth

        val targetRate = effectiveSampleRate.coerceAtMost(device.maxSampleRateHz)
        val targetBits = effectiveBitDepth.coerceAtMost(device.maxBitDepth)
        val isRateMatched = targetRate == effectiveSampleRate && targetBits == effectiveBitDepth
        val dspActive = prefs.hasActiveStudioDsp
        val isBitPerfect = prefs.bitPerfectMode &&
            !dspActive &&
            effectiveCodec.isLossless &&
            isRateMatched &&
            (device.supportsBitPerfectDirect || prefs.directUsbDacEnabled && device.isUsbDac)

        val rateChanged = (targetRate != lastSampleRateHz || targetBits != lastBitDepth)
        lastSampleRateHz = targetRate
        lastBitDepth = targetBits

        val badge = when {
            upgraded -> QualityBadge.LOSSLESS_UPGRADED
            isBitPerfect -> QualityBadge.BIT_PERFECT
            effectiveCodec.isLossless || isRateMatched -> QualityBadge.ORIGINAL_QUALITY
            else -> QualityBadge.ADAPTIVE_MIX
        }

        val fidelityScore = computeFidelityScore(
            codec = effectiveCodec,
            sampleRateHz = targetRate,
            bitDepth = targetBits,
            bitPerfect = isBitPerfect,
            usbDac = device.isUsbDac,
            upgraded = upgraded
        )

        val lookAhead = upcomingTracks.take(prefs.losslessLookAheadCount.coerceIn(1, 3)).map { next ->
            val hasFlacUpgrade = prefs.seamlessQualityUpgrade && !next.upgradeFlacUri.isNullOrBlank()
            LookAheadEntry(
                trackId = next.id,
                title = next.title,
                formatBadge = if (hasFlacUpgrade) "FLAC 24b/96kHz" else next.formatBadge,
                isCached = next.sourceType.name == "LOCAL" || hasFlacUpgrade,
                upgradedFromLossy = hasFlacUpgrade
            )
        }

        val khzStr = if (targetRate % 1000 == 0) "${targetRate / 1000} kHz" else "${targetRate / 1000f} kHz"
        val sourceSpec = "${effectiveCodec.label} • ${effectiveBitDepth}-bit / ${effectiveSampleRate / 1000} kHz"

        val systemSpatializerActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            runCatching {
                val sp = audioManager.spatializer
                sp.isAvailable && sp.isEnabled
            }.getOrDefault(false)
        } else {
            false
        }

        val dspDetail = when {
            prefs.dolbyAtmosEnabled && !prefs.useSystemEqualizer && (
                kotlin.math.abs(prefs.eqPreampDb) > 0.05f ||
                    prefs.normalizedEqBands.any { kotlin.math.abs(it) > 0.05f } ||
                    kotlin.math.abs(prefs.toneBassDb) > 0.05f ||
                    kotlin.math.abs(prefs.toneMidDb) > 0.05f ||
                    kotlin.math.abs(prefs.toneTrebleDb) > 0.05f
                ) -> "Dolby Atmos + Studio DSP (${prefs.eqPreset.label})"
            prefs.dolbyAtmosEnabled -> "Dolby Atmos Spatial"
            dspActive -> "Studio DSP (${prefs.eqPreset.label})"
            prefs.bitPerfectMode -> "Bit-Perfect Bypass"
            else -> "Safe Headroom (-1.0 dB)"
        }
        val dspSpec = if (dspActive) {
            buildList {
                if (prefs.dolbyAtmosEnabled) {
                    add(if (systemSpatializerActive) "Atmos • Spatializer" else "Atmos 3D Surround")
                }
                if (!prefs.useSystemEqualizer) {
                    if (prefs.normalizedEqBands.any { kotlin.math.abs(it) > 0.05f }) add("10-Band EQ")
                    if (prefs.spatialAudioEnabled && !prefs.dolbyAtmosEnabled) add("Spatial")
                    if (prefs.replayGainMode.name != "OFF") add("RG ${prefs.replayGainMode.label}")
                    if (prefs.loudnessNormalizationEnabled) add("Norm")
                }
            }.ifEmpty { listOf("Tone / Balance") }.joinToString(" • ")
        } else if (prefs.bitPerfectMode) {
            "Zero Resample"
        } else {
            "ReplayGain + Limiter"
        }

        _pipelineState.value = AudioPipelineState(
            sourceStage = PipelineStage(
                stageName = "Source",
                detail = track.sourceType.name.lowercase().replaceFirstChar { it.uppercase() },
                spec = sourceSpec
            ),
            decoderStage = PipelineStage(
                stageName = "Decoder",
                detail = if (effectiveCodec.isLossless) "Media3 Lossless PCM" else "Media3 Float32",
                spec = "${effectiveBitDepth}b/${effectiveSampleRate / 1000}kHz"
            ),
            dspStage = PipelineStage(
                stageName = "DSP",
                detail = dspDetail,
                spec = dspSpec,
                isBypassed = prefs.bitPerfectMode && !dspActive
            ),
            outputStage = PipelineStage(
                stageName = "Output",
                detail = device.name,
                spec = "${targetBits}-bit / $khzStr"
            ),
            badge = badge,
            fidelityScore = fidelityScore,
            usbDacConnected = device.isUsbDac,
            usbDacName = device.takeIf { it.isUsbDac }?.name,
            activeSampleRateHz = targetRate,
            activeBitDepth = targetBits,
            leadInActive = rateChanged && prefs.leadInSilenceMs > 0,
            lookAheadQueue = lookAhead
        )

        logger.log(
            "AudioPipeline",
            "Path: ${track.title} -> ${badge.label} (Score $fidelityScore) | ${targetBits}b/$khzStr on ${device.name}"
        )
        return rateChanged
    }

    fun clearLeadInFlag() {
        _pipelineState.value = _pipelineState.value.copy(leadInActive = false)
    }

    fun computeFidelityScore(
        codec: AudioCodec,
        sampleRateHz: Int,
        bitDepth: Int,
        bitPerfect: Boolean,
        usbDac: Boolean,
        upgraded: Boolean
    ): Int {
        var score = when {
            codec.isLossless -> 80f
            codec == AudioCodec.OPUS -> 66f
            codec == AudioCodec.M4A -> 62f
            else -> 54f
        }
        if (bitDepth >= 24) score += 7f
        if (sampleRateHz >= 88200) score += 5f
        if (sampleRateHz >= 192000) score += 3f
        if (bitPerfect) score += 4f
        if (usbDac) score += 3f
        if (upgraded) score += 2f
        return score.roundToInt().coerceIn(40, 100)
    }

    fun applySafeVolume(requestedPercent: Int, prefs: UserPreferences): Float {
        val capped = requestedPercent.coerceIn(0, prefs.safeVolumeCapPercent)
        val device = _activeDevice.value
        val targetCap = prefs.safeVolumeCapPercent
        volumePersistJob?.cancel()
        volumePersistJob = scope.launch {
            delay(250)
            val current = dacProfileDao.getProfile(device.id)
            if (current != null) {
                dacProfileDao.upsertProfile(
                    current.copy(
                        savedVolumePercent = capped,
                        safeVolumeCapPercent = targetCap
                    )
                )
            }
        }
        return (capped / 100f).coerceIn(0f, 1f)
    }

    fun release() {
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
    }
}
