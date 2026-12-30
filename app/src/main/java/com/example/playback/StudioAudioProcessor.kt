package com.example.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.EqualizerPreset
import com.example.data.model.ReplayGainMode
import com.example.data.model.UserPreferences
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Immutable snapshot of real-time studio DSP parameters consumed by [StudioAudioProcessor].
 */
data class StudioDspConfig(
    val eqPreampDb: Float = 0f,
    val useSystemEqualizer: Boolean = false,
    val eqBandGainsDb: FloatArray = FloatArray(10),
    val toneBassDb: Float = 0f,
    val toneMidDb: Float = 0f,
    val toneTrebleDb: Float = 0f,
    val stereoBalance: Float = 0f,
    val spatialAudioEnabled: Boolean = false,
    val dolbyAtmosEnabled: Boolean = false,
    val loudnessNormalizationEnabled: Boolean = false,
    val replayGainMode: ReplayGainMode = ReplayGainMode.OFF
) {
    val isNeutral: Boolean
        get() = !dolbyAtmosEnabled && !spatialAudioEnabled && (
            useSystemEqualizer || (
                abs(eqPreampDb) < 0.05f &&
                    eqBandGainsDb.all { abs(it) < 0.05f } &&
                    abs(toneBassDb) < 0.05f &&
                    abs(toneMidDb) < 0.05f &&
                    abs(toneTrebleDb) < 0.05f &&
                    abs(stereoBalance) < 0.01f &&
                    !loudnessNormalizationEnabled &&
                    replayGainMode == ReplayGainMode.OFF
                )
            )

    fun fingerprint(): Int {
        var h = eqPreampDb.toBits()
        h = 31 * h + if (useSystemEqualizer) 1 else 0
        h = 31 * h + eqBandGainsDb.contentHashCode()
        h = 31 * h + toneBassDb.toBits()
        h = 31 * h + toneMidDb.toBits()
        h = 31 * h + toneTrebleDb.toBits()
        h = 31 * h + stereoBalance.toBits()
        h = 31 * h + if (spatialAudioEnabled) 1 else 0
        h = 31 * h + if (dolbyAtmosEnabled) 1 else 0
        h = 31 * h + if (loudnessNormalizationEnabled) 1 else 0
        h = 31 * h + replayGainMode.ordinal
        return h
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StudioDspConfig) return false
        return eqPreampDb == other.eqPreampDb &&
            useSystemEqualizer == other.useSystemEqualizer &&
            eqBandGainsDb.contentEquals(other.eqBandGainsDb) &&
            toneBassDb == other.toneBassDb &&
            toneMidDb == other.toneMidDb &&
            toneTrebleDb == other.toneTrebleDb &&
            stereoBalance == other.stereoBalance &&
            spatialAudioEnabled == other.spatialAudioEnabled &&
            dolbyAtmosEnabled == other.dolbyAtmosEnabled &&
            loudnessNormalizationEnabled == other.loudnessNormalizationEnabled &&
            replayGainMode == other.replayGainMode
    }

    override fun hashCode(): Int = fingerprint()

    companion object {
        fun fromPreferences(prefs: UserPreferences): StudioDspConfig {
            val bands = prefs.normalizedEqBands
            return StudioDspConfig(
                eqPreampDb = prefs.eqPreampDb.coerceIn(-12f, 12f),
                useSystemEqualizer = prefs.useSystemEqualizer,
                eqBandGainsDb = FloatArray(10) { i -> bands.getOrElse(i) { 0f } },
                toneBassDb = prefs.toneBassDb.coerceIn(-12f, 12f),
                toneMidDb = prefs.toneMidDb.coerceIn(-12f, 12f),
                toneTrebleDb = prefs.toneTrebleDb.coerceIn(-12f, 12f),
                stereoBalance = prefs.stereoBalance.coerceIn(-1f, 1f),
                spatialAudioEnabled = prefs.spatialAudioEnabled,
                dolbyAtmosEnabled = prefs.dolbyAtmosEnabled,
                loudnessNormalizationEnabled = prefs.loudnessNormalizationEnabled,
                replayGainMode = prefs.replayGainMode
            )
        }
    }
}

/**
 * Shared live DSP parameter bus read by ExoPlayer's [StudioAudioProcessor] without service restarts.
 */
object StudioDspController {
    @Volatile
    var activeConfig: StudioDspConfig = StudioDspConfig()
        private set

    @Volatile
    var configVersion: Int = 0
        private set

    fun updateFromPreferences(prefs: UserPreferences) {
        val next = StudioDspConfig.fromPreferences(prefs)
        if (next != activeConfig) {
            activeConfig = next
            configVersion++
        }
    }
}

/**
 * Lock-free 256-slot ring buffer (~2.0s at 8ms hops) carrying real-time decoded audio energy
 * from ExoPlayer's [StudioAudioProcessor] to the Speaker Now Playing UI with zero permissions.
 *
 * Samples are indexed by **exact decoded stream position (ms)** rather than bursty wall-clock
 * decode times, and read at ExoPlayer's interpolated hardware playhead (`player.currentPosition`)
 * so cone bounce and sound-wave ripples lock tightly to audible sound on speaker, wired, or BT.
 */
object StudioBassTelemetry {
    private const val RING_SIZE = 256
    private const val RING_MASK = RING_SIZE - 1
    private const val STALE_TIMEOUT_NANOS = 600_000_000L
    private const val MAX_POS_DELTA_MS = 1_500L

    data class BassSample(
        val bassLevel: Float = 0f,
        val punchLevel: Float = 0f,
        val subEnergy: Float = 0f,
        val waveLevel: Float = 0f
    )

    data class MotionStep(
        val excursion: Float,
        val surroundFlex: Float,
        val waveEnergy: Float,
        val triggeredBeatWave: Boolean
    )

    private val streamMsValues = LongArray(RING_SIZE)
    private val timestampsNs = LongArray(RING_SIZE)
    private val bassValues = FloatArray(RING_SIZE)
    private val punchValues = FloatArray(RING_SIZE)
    private val subValues = FloatArray(RING_SIZE)
    private val waveValues = FloatArray(RING_SIZE)

    @Volatile
    private var writeSeq: Int = 0

    // Interpolated hardware-output playhead anchor updated by ArtSongPlaybackService (main thread)
    @Volatile
    private var playheadAnchorMs: Long = -1L

    @Volatile
    private var playheadAnchorNs: Long = 0L

    @Volatile
    private var playheadSpeed: Float = 1f

    @Volatile
    private var playheadPlaying: Boolean = false

    @Volatile
    private var pendingFlushAnchorMs: Long = -1L

    fun onSeek(positionMs: Long, isPlaying: Boolean, speed: Float = 1f, nowNs: Long = System.nanoTime()) {
        val safePos = positionMs.coerceAtLeast(0L)
        pendingFlushAnchorMs = safePos
        playheadAnchorMs = safePos
        playheadAnchorNs = nowNs
        playheadSpeed = speed.coerceIn(0.25f, 4f)
        playheadPlaying = isPlaying
        clearSamplesOnly()
    }

    fun setPlaybackState(isPlaying: Boolean, positionMs: Long, speed: Float = 1f, nowNs: Long = System.nanoTime()) {
        val safePos = positionMs.coerceAtLeast(0L)
        playheadAnchorMs = safePos
        playheadAnchorNs = nowNs
        playheadSpeed = speed.coerceIn(0.25f, 4f)
        playheadPlaying = isPlaying
        if (pendingFlushAnchorMs < 0L && safePos >= 0L) {
            pendingFlushAnchorMs = safePos
        }
    }

    fun syncPlayhead(positionMs: Long, speed: Float = 1f, nowNs: Long = System.nanoTime()) {
        playheadAnchorMs = positionMs.coerceAtLeast(0L)
        playheadAnchorNs = nowNs
        playheadSpeed = speed.coerceIn(0.25f, 4f)
        playheadPlaying = true
    }

    fun consumeFlushAnchorMs(): Long {
        val pending = pendingFlushAnchorMs
        if (pending >= 0L) {
            pendingFlushAnchorMs = -1L
            return pending
        }
        return playheadAnchorMs.coerceAtLeast(0L)
    }

    fun currentAudiblePositionMs(nowNs: Long = System.nanoTime()): Long? {
        val anchorMs = playheadAnchorMs
        if (anchorMs < 0L) return null
        if (!playheadPlaying) return anchorMs
        val elapsedNs = (nowNs - playheadAnchorNs).coerceIn(0L, 1_000_000_000L)
        return anchorMs + ((elapsedNs * playheadSpeed) / 1_000_000f).toLong()
    }

    fun publishAtStreamMs(
        audioMs: Long,
        bass: Float,
        punch: Float,
        sub: Float,
        wave: Float = 0f,
        nowNs: Long = System.nanoTime()
    ) {
        val seq = writeSeq
        val slot = seq and RING_MASK
        streamMsValues[slot] = audioMs
        timestampsNs[slot] = nowNs
        bassValues[slot] = bass.coerceIn(0f, 1f)
        punchValues[slot] = punch.coerceIn(0f, 1f)
        subValues[slot] = sub.coerceIn(0f, 1f)
        waveValues[slot] = wave.coerceIn(0f, 1f)
        writeSeq = seq + 1
    }

    fun publish(
        bass: Float,
        punch: Float,
        sub: Float,
        wave: Float = 0f,
        nowNs: Long = System.nanoTime()
    ) {
        publishAtStreamMs(
            audioMs = -1L,
            bass = bass,
            punch = punch,
            sub = sub,
            wave = wave,
            nowNs = nowNs
        )
    }

    private fun clearSamplesOnly() {
        streamMsValues.fill(-1L)
        timestampsNs.fill(0L)
        bassValues.fill(0f)
        punchValues.fill(0f)
        subValues.fill(0f)
        waveValues.fill(0f)
        writeSeq = 0
    }

    fun clear() {
        clearSamplesOnly()
        playheadAnchorMs = -1L
        playheadAnchorNs = 0L
        playheadPlaying = false
        pendingFlushAnchorMs = -1L
    }

    /**
     * Exact hardware-synchronized lookup interpolating between adjacent 8ms stream hops.
     * Falls back seamlessly to [sampleDelayed] if stream timestamps aren't anchored yet.
     */
    fun sampleForAudibleTime(
        audibleMs: Long?,
        nowNs: Long = System.nanoTime(),
        fallbackLatencyMs: Long = 165L
    ): BassSample {
        if (audibleMs == null || audibleMs < 0L) {
            return sampleDelayed(latencyMs = fallbackLatencyMs, nowNs = nowNs)
        }
        val latestSeq = writeSeq
        if (latestSeq <= 0) return BassSample()
        val latestSlot = (latestSeq - 1) and RING_MASK
        val latestStreamMs = streamMsValues[latestSlot]
        if (latestStreamMs < 0L) {
            return sampleDelayed(latencyMs = fallbackLatencyMs, nowNs = nowNs)
        }
        // If stream anchor drifted temporarily, fall back smoothly rather than freezing at zero
        if (abs(latestStreamMs - audibleMs) > MAX_POS_DELTA_MS) {
            return sampleDelayed(latencyMs = fallbackLatencyMs, nowNs = nowNs)
        }
        if (nowNs - timestampsNs[latestSlot] > STALE_TIMEOUT_NANOS) {
            return BassSample()
        }

        val count = minOf(latestSeq, RING_SIZE)
        var upperSlot = latestSlot
        var lowerSlot = -1
        for (i in 1..count) {
            val idx = (latestSeq - i) and RING_MASK
            val ms = streamMsValues[idx]
            if (ms < 0L) break
            if (ms <= audibleMs) {
                lowerSlot = idx
                break
            }
            upperSlot = idx
        }
        if (lowerSlot < 0) {
            return BassSample(
                bassLevel = bassValues[upperSlot],
                punchLevel = punchValues[upperSlot],
                subEnergy = subValues[upperSlot],
                waveLevel = waveValues[upperSlot]
            )
        }
        if (lowerSlot == upperSlot) {
            return BassSample(
                bassLevel = bassValues[lowerSlot],
                punchLevel = punchValues[lowerSlot],
                subEnergy = subValues[lowerSlot],
                waveLevel = waveValues[lowerSlot]
            )
        }
        val ms0 = streamMsValues[lowerSlot]
        val ms1 = streamMsValues[upperSlot]
        val span = (ms1 - ms0).coerceAtLeast(1L)
        val t = ((audibleMs - ms0).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        return BassSample(
            bassLevel = bassValues[lowerSlot] + (bassValues[upperSlot] - bassValues[lowerSlot]) * t,
            punchLevel = punchValues[lowerSlot] + (punchValues[upperSlot] - punchValues[lowerSlot]) * t,
            subEnergy = subValues[lowerSlot] + (subValues[upperSlot] - subValues[lowerSlot]) * t,
            waveLevel = waveValues[lowerSlot] + (waveValues[upperSlot] - waveValues[lowerSlot]) * t
        )
    }

    fun sampleDelayed(
        latencyMs: Long = 165L,
        nowNs: Long = System.nanoTime()
    ): BassSample {
        val latestSeq = writeSeq
        if (latestSeq <= 0) return BassSample()
        val latestSlot = (latestSeq - 1) and RING_MASK
        if (nowNs - timestampsNs[latestSlot] > STALE_TIMEOUT_NANOS) {
            return BassSample()
        }
        val targetNs = nowNs - latencyMs * 1_000_000L
        var bestSlot = latestSlot
        var bestDelta = Long.MAX_VALUE
        val count = minOf(latestSeq, RING_SIZE)
        for (i in 1..count) {
            val idx = (latestSeq - i) and RING_MASK
            val ts = timestampsNs[idx]
            if (ts <= 0L) continue
            val delta = abs(targetNs - ts)
            if (delta < bestDelta) {
                bestDelta = delta
                bestSlot = idx
            }
            if (ts < targetNs) break
        }
        return BassSample(
            bassLevel = bassValues[bestSlot],
            punchLevel = punchValues[bestSlot],
            subEnergy = subValues[bestSlot],
            waveLevel = waveValues[bestSlot]
        )
    }

    /**
     * Taut mechanical woofer suspension follower: rapid outward thrust on kick transients
     * and crisp damped recoil back to rest without sluggish floatiness.
     */
    fun stepExcursion(
        current: Float,
        sample: BassSample,
        dtSeconds: Float
    ): Float {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        val target = (sample.bassLevel * 0.64f + sample.punchLevel * 0.60f + sample.subEnergy * 0.22f)
            .coerceIn(0f, 1f)
        val rate = if (target > current) 52f else 15.5f
        val alpha = 1f - kotlin.math.exp(-rate * dt)
        return (current + (target - current) * alpha).coerceIn(0f, 1f)
    }

    /**
     * Joint follower driving cone throw, rubber surround flex, traveling wave shimmer,
     * and discrete shockwave ring triggers synchronized directly to audible kick hits.
     */
    fun stepBounceAndWave(
        currentExcursion: Float,
        currentSurroundFlex: Float,
        currentWaveEnergy: Float,
        sample: BassSample,
        dtSeconds: Float,
        canTriggerWave: Boolean
    ): MotionStep {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        val nextExc = stepExcursion(currentExcursion, sample, dt)
        val surroundTarget = (sample.subEnergy * 0.52f + nextExc * 0.58f).coerceIn(0f, 1f)
        val surroundRate = if (surroundTarget > currentSurroundFlex) 42f else 11.5f
        val nextSurround = (currentSurroundFlex + (surroundTarget - currentSurroundFlex) *
            (1f - kotlin.math.exp(-surroundRate * dt))).coerceIn(0f, 1f)

        val waveTarget = (sample.waveLevel * 0.62f + sample.punchLevel * 0.48f + sample.bassLevel * 0.28f)
            .coerceIn(0f, 1f)
        val waveRate = if (waveTarget > currentWaveEnergy) 36f else 8.5f
        val nextWave = (currentWaveEnergy + (waveTarget - currentWaveEnergy) *
            (1f - kotlin.math.exp(-waveRate * dt))).coerceIn(0f, 1f)

        val rise = nextExc - currentExcursion
        val trigger = canTriggerWave && (
            (sample.punchLevel > 0.34f && nextExc > 0.32f) ||
                (rise > 0.055f && nextExc > 0.36f)
            )
        return MotionStep(
            excursion = nextExc,
            surroundFlex = nextSurround,
            waveEnergy = nextWave,
            triggeredBeatWave = trigger
        )
    }
}

/**
 * Real-time PCM AudioProcessor implementing:
 * - 10-band ISO Studio Equalizer (31 Hz .. 16 kHz)
 * - 3-band quick tone shaping (Bass, Mid, Treble)
 * - Real-time Dolby Atmos spatializer (center bass anchor, frequency-selective Mid/Side stage,
 *   overhead air presence, and damped Haas early reflections) for stereo streams, with
 *   bit-clean passthrough for discrete multichannel streams
 * - Mid/Side Spatial Audio stereo widening
 * - Stereo L/R balance
 * - ReplayGain & Loudness Normalization envelope leveling
 *
 * Supports both PCM_16BIT and PCM_FLOAT so ExoPlayer can adjust EQ live with zero glitches.
 */
internal object AtmosSpatialMath {
    const val LOW_SPLIT_HZ = 220.0
    const val SUB_BASS_HZ = 55.0
    const val SUB_BASS_GAIN_DB = 3.5
    const val WARMTH_HZ = 100.0
    const val WARMTH_GAIN_DB = 6.0
    const val AIR_HZ = 8800.0
    const val AIR_GAIN_DB = 2.6
    const val REFLECTION_DAMP_HZ = 5200.0
    const val LOW_SIDE_FOCUS = 0.50
    const val HIGH_MID_BLEND = 0.96
    const val HIGH_SIDE_WIDTH = 1.62
    const val CROSS_REFLECTION_GAIN = 0.16
    const val SELF_REFLECTION_CANCEL = 0.05
    const val HEADROOM_TRIM = 1.22 // +1.7 dB louder with soft-knee limiting

    private fun softLimit(sample: Double): Double {
        val threshold = 0.85
        val headroom = 1.0 - threshold
        return when {
            sample > threshold -> threshold + headroom * tanh((sample - threshold) / headroom)
            sample < -threshold -> -threshold + headroom * tanh((sample + threshold) / headroom)
            else -> sample
        }
    }

    fun delayLengthSamples(sampleRateHz: Int, delayMs: Double, minSamples: Int, maxSamples: Int): Int {
        return ((sampleRateHz.coerceAtLeast(8000) * delayMs) / 1000.0).toInt().coerceIn(minSamples, maxSamples)
    }

    fun mixStereoAtmosFrame(
        lowL: Double,
        lowR: Double,
        warmedLowMid: Double,
        hiL: Double,
        hiR: Double,
        airedHiSide: Double,
        dampedRefFromL: Double,
        dampedRefFromR: Double
    ): Pair<Double, Double> {
        val lowSide = (lowL - lowR) * 0.5 * LOW_SIDE_FOCUS
        val hiMid = (hiL + hiR) * 0.5 * HIGH_MID_BLEND
        val outL = softLimit(
            ((warmedLowMid + lowSide) + (hiMid + airedHiSide) +
                dampedRefFromR * CROSS_REFLECTION_GAIN - dampedRefFromL * SELF_REFLECTION_CANCEL) * HEADROOM_TRIM
        )
        val outR = softLimit(
            ((warmedLowMid - lowSide) + (hiMid - airedHiSide) +
                dampedRefFromL * CROSS_REFLECTION_GAIN - dampedRefFromR * SELF_REFLECTION_CANCEL) * HEADROOM_TRIM
        )
        return outL to outR
    }
}

@OptIn(UnstableApi::class)
class StudioAudioProcessor : BaseAudioProcessor() {

    private class Biquad {
        var b0 = 1.0
        var b1 = 0.0
        var b2 = 0.0
        var a1 = 0.0
        var a2 = 0.0
        private var x1 = DoubleArray(2)
        private var x2 = DoubleArray(2)
        private var y1 = DoubleArray(2)
        private var y2 = DoubleArray(2)
        private var bypass = true

        fun resetState() {
            x1.fill(0.0)
            x2.fill(0.0)
            y1.fill(0.0)
            y2.fill(0.0)
        }

        fun ensureChannels(count: Int) {
            if (x1.size < count) {
                x1 = DoubleArray(count)
                x2 = DoubleArray(count)
                y1 = DoubleArray(count)
                y2 = DoubleArray(count)
            }
        }

        fun setBypass() {
            bypass = true
            b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        }

        fun setCoefficients(b0: Double, b1: Double, b2: Double, a1: Double, a2: Double) {
            this.b0 = b0
            this.b1 = b1
            this.b2 = b2
            this.a1 = a1
            this.a2 = a2
            this.bypass = false
        }

        fun configurePeaking(sampleRate: Double, freqHz: Double, gainDb: Double, q: Double) {
            if (abs(gainDb) < 0.05 || freqHz <= 1.0 || freqHz >= sampleRate * 0.48) {
                setBypass()
                return
            }
            bypass = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val invA0 = 1.0 / (1.0 + alpha / a)
            b0 = (1.0 + alpha * a) * invA0
            b1 = (-2.0 * cosW0) * invA0
            b2 = (1.0 - alpha * a) * invA0
            a1 = (-2.0 * cosW0) * invA0
            a2 = (1.0 - alpha / a) * invA0
        }

        fun configureLowShelf(sampleRate: Double, freqHz: Double, gainDb: Double, slope: Double = 0.85) {
            if (abs(gainDb) < 0.05 || freqHz <= 1.0 || freqHz >= sampleRate * 0.48) {
                setBypass()
                return
            }
            bypass = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 * 0.5 * sqrt(((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0).coerceAtLeast(0.01))
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val invA0 = 1.0 / ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) * invA0
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) * invA0
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) * invA0
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) * invA0
            a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) * invA0
        }

        fun configureHighShelf(sampleRate: Double, freqHz: Double, gainDb: Double, slope: Double = 0.85) {
            if (abs(gainDb) < 0.05 || freqHz <= 1.0 || freqHz >= sampleRate * 0.48) {
                setBypass()
                return
            }
            bypass = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 * 0.5 * sqrt(((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0).coerceAtLeast(0.01))
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val invA0 = 1.0 / ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) * invA0
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) * invA0
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) * invA0
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) * invA0
            a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) * invA0
        }

        fun configureLowPass(sampleRate: Double, freqHz: Double, q: Double = 0.7071) {
            if (freqHz <= 1.0 || freqHz >= sampleRate * 0.48) {
                setBypass()
                return
            }
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val invA0 = 1.0 / (1.0 + alpha)
            setCoefficients(
                b0 = ((1.0 - cosW0) * 0.5) * invA0,
                b1 = (1.0 - cosW0) * invA0,
                b2 = ((1.0 - cosW0) * 0.5) * invA0,
                a1 = (-2.0 * cosW0) * invA0,
                a2 = (1.0 - alpha) * invA0
            )
        }

        fun process(ch: Int, sample: Double): Double {
            if (bypass) return sample
            val out = b0 * sample + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch]
            x2[ch] = x1[ch]
            x1[ch] = sample
            y2[ch] = y1[ch]
            y1[ch] = out
            return out
        }
    }

    private val isoBands = Array(10) { Biquad() }
    private val toneBassFilter = Biquad()
    private val toneMidFilter = Biquad()
    private val toneTrebleFilter = Biquad()
    private val bassAnalyzerFilter = Biquad()
    private val midWaveFilter = Biquad()
    private val atmosLowSplit = Biquad()
    private val atmosSubBassShelf = Biquad()
    private val atmosWarmthShelf = Biquad()
    private val atmosSideAirShelf = Biquad()
    private val atmosReverbDampL = Biquad()
    private val atmosReverbDampR = Biquad()
    private var atmosDelayBufL = DoubleArray(512)
    private var atmosDelayBufR = DoubleArray(768)
    private var atmosDelayPosL = 0
    private var atmosDelayPosR = 0

    // Dedicated Spatial Audio 3D soundstage filters & Haas early-reflection buffers
    private val spatialLowSplit = Biquad()
    private val spatialSideAirShelf = Biquad()
    private val spatialRefDampL = Biquad()
    private val spatialRefDampR = Biquad()
    private var spatialDelayBufL = DoubleArray(384)
    private var spatialDelayBufR = DoubleArray(640)
    private var spatialDelayPosL = 0
    private var spatialDelayPosR = 0

    private var lastConfigVersion = -1
    private var cachedConfig = StudioDspConfig()
    private var rmsEnergy = 0.04
    private var currentNormGain = 1.0
    private var makeupGainLinear = 1.0
    private var leftGain = 1.0
    private var rightGain = 1.0
    private var sampleBuffer = DoubleArray(2)

    // Real-time dual-band bass + sound-wave envelope state (runs even in neutral/transparent DSP mode)
    private var bassPeakTracker = 0.14
    private var bassFastEnv = 0.0
    private var bassPrevNorm = 0.0
    private var bassAccumSq = 0.0
    private var bassAccumPeak = 0.0
    private var wavePeakTracker = 0.12
    private var waveAccumSq = 0.0
    private var bassAccumFrames = 0
    private var bassHopFrames = 352
    private var analyzerSampleRateHz = 44100
    private var streamAnchorMs = 0L
    private var decodedFramesSinceAnchor = 0L
    private var needFlushAnchorSync = true

    private fun configureBassAnalyzer(sampleRateHz: Int) {
        val sr = sampleRateHz.toDouble().coerceAtLeast(8000.0)
        analyzerSampleRateHz = sr.toInt()
        // 2-pole Butterworth low-pass at 125 Hz isolates kick drums, reggae basslines & sub fundamentals
        val freq = 125.0
        val q = 0.7071
        val w0 = 2.0 * PI * freq / sr
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val invA0 = 1.0 / (1.0 + alpha)
        bassAnalyzerFilter.ensureChannels(1)
        bassAnalyzerFilter.setCoefficients(
            b0 = ((1.0 - cosW0) * 0.5) * invA0,
            b1 = (1.0 - cosW0) * invA0,
            b2 = ((1.0 - cosW0) * 0.5) * invA0,
            a1 = (-2.0 * cosW0) * invA0,
            a2 = (1.0 - alpha) * invA0
        )
        // Band-pass at 260 Hz captures snare snaps, acoustic groove & vocal chest energy for radial sound waves
        val wFreq = 260.0
        val wQ = 0.85
        val ww0 = 2.0 * PI * wFreq / sr
        val wCos = cos(ww0)
        val wAlpha = sin(ww0) / (2.0 * wQ)
        val wInvA0 = 1.0 / (1.0 + wAlpha)
        midWaveFilter.ensureChannels(1)
        midWaveFilter.setCoefficients(
            b0 = wAlpha * wInvA0,
            b1 = 0.0,
            b2 = -wAlpha * wInvA0,
            a1 = (-2.0 * wCos) * wInvA0,
            a2 = (1.0 - wAlpha) * wInvA0
        )
        bassHopFrames = (sr * 0.008).toInt().coerceIn(192, 1024) // ~8ms (125 Hz) telemetry resolution
    }

    private fun analyzeBassSampleMono(mono: Double, bufferNowNs: Long) {
        val low = bassAnalyzerFilter.process(0, mono)
        val mid = midWaveFilter.process(0, mono)
        val a = abs(low)
        bassAccumSq += low * low
        waveAccumSq += mid * mid
        if (a > bassAccumPeak) bassAccumPeak = a
        bassAccumFrames++
        decodedFramesSinceAnchor++
        if (bassAccumFrames >= bassHopFrames) {
            val rms = sqrt(bassAccumSq / bassAccumFrames)
            val waveRms = sqrt(waveAccumSq / bassAccumFrames)
            val blended = rms * 0.62 + bassAccumPeak * 0.38
            // Adaptive ceiling responds quickly to loud drops & gently relaxes so soft reggae/acoustic grooves punch too
            if (blended > bassPeakTracker) {
                bassPeakTracker = bassPeakTracker * 0.40 + blended * 0.60
            } else {
                bassPeakTracker = (bassPeakTracker * 0.9945).coerceAtLeast(0.055)
            }
            if (waveRms > wavePeakTracker) {
                wavePeakTracker = wavePeakTracker * 0.42 + waveRms * 0.58
            } else {
                wavePeakTracker = (wavePeakTracker * 0.994).coerceAtLeast(0.045)
            }

            val rawNorm = ((blended - 0.008) / (bassPeakTracker - 0.008).coerceAtLeast(0.04)).coerceIn(0.0, 1.0)
            val shaped = rawNorm.pow(1.18)
            val punch = ((shaped - bassFastEnv) * 3.4).coerceIn(0.0, 1.0)
            val risePunch = ((shaped - bassPrevNorm) * 2.6).coerceIn(0.0, 1.0)
            bassFastEnv = bassFastEnv * 0.70 + shaped * 0.30
            bassPrevNorm = shaped

            val waveNorm = ((waveRms - 0.006) / (wavePeakTracker - 0.006).coerceAtLeast(0.035)).coerceIn(0.0, 1.0)
            val waveShaped = waveNorm.pow(1.08)

            val streamMs = streamAnchorMs + (decodedFramesSinceAnchor * 1000L) / analyzerSampleRateHz.coerceAtLeast(8000)
            StudioBassTelemetry.publishAtStreamMs(
                audioMs = streamMs,
                bass = shaped.toFloat(),
                punch = maxOf(punch, risePunch).toFloat(),
                sub = (rms / bassPeakTracker.coerceAtLeast(0.055)).coerceIn(0.0, 1.0).toFloat(),
                wave = waveShaped.toFloat(),
                nowNs = bufferNowNs
            )
            bassAccumSq = 0.0
            bassAccumPeak = 0.0
            waveAccumSq = 0.0
            bassAccumFrames = 0
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || inputAudioFormat.channelCount <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val channels = inputAudioFormat.channelCount
        if (sampleBuffer.size < channels) sampleBuffer = DoubleArray(channels)
        isoBands.forEach { it.ensureChannels(channels) }
        toneBassFilter.ensureChannels(channels)
        toneMidFilter.ensureChannels(channels)
        toneTrebleFilter.ensureChannels(channels)
        configureAtmosStage(inputAudioFormat.sampleRate)
        configureBassAnalyzer(inputAudioFormat.sampleRate)
        lastConfigVersion = -1
        return inputAudioFormat
    }

    private fun configureAtmosStage(sampleRateHz: Int) {
        val sr = sampleRateHz.toDouble().coerceAtLeast(8000.0)
        atmosLowSplit.ensureChannels(2)
        atmosSubBassShelf.ensureChannels(1)
        atmosWarmthShelf.ensureChannels(1)
        atmosSideAirShelf.ensureChannels(1)
        atmosReverbDampL.ensureChannels(1)
        atmosReverbDampR.ensureChannels(1)

        atmosLowSplit.configureLowPass(sr, AtmosSpatialMath.LOW_SPLIT_HZ, q = 0.7071)
        atmosSubBassShelf.configureLowShelf(sr, AtmosSpatialMath.SUB_BASS_HZ, AtmosSpatialMath.SUB_BASS_GAIN_DB)
        atmosWarmthShelf.configureLowShelf(sr, AtmosSpatialMath.WARMTH_HZ, AtmosSpatialMath.WARMTH_GAIN_DB)
        atmosSideAirShelf.configureHighShelf(sr, AtmosSpatialMath.AIR_HZ, AtmosSpatialMath.AIR_GAIN_DB)
        atmosReverbDampL.configureLowPass(sr, AtmosSpatialMath.REFLECTION_DAMP_HZ, q = 0.7071)
        atmosReverbDampR.configureLowPass(sr, AtmosSpatialMath.REFLECTION_DAMP_HZ, q = 0.7071)

        val lenL = AtmosSpatialMath.delayLengthSamples(sampleRateHz, delayMs = 11.5, minSamples = 32, maxSamples = 4096)
        val lenR = AtmosSpatialMath.delayLengthSamples(sampleRateHz, delayMs = 17.3, minSamples = 48, maxSamples = 6144)
        if (atmosDelayBufL.size != lenL) atmosDelayBufL = DoubleArray(lenL) else atmosDelayBufL.fill(0.0)
        if (atmosDelayBufR.size != lenR) atmosDelayBufR = DoubleArray(lenR) else atmosDelayBufR.fill(0.0)
        atmosDelayPosL = 0
        atmosDelayPosR = 0

        spatialLowSplit.ensureChannels(2)
        spatialSideAirShelf.ensureChannels(1)
        spatialRefDampL.ensureChannels(1)
        spatialRefDampR.ensureChannels(1)
        spatialLowSplit.configureLowPass(sr, 145.0, q = 0.7071)
        spatialSideAirShelf.configureHighShelf(sr, 5200.0, 3.8)
        spatialRefDampL.configureLowPass(sr, 4800.0, q = 0.7071)
        spatialRefDampR.configureLowPass(sr, 4800.0, q = 0.7071)
        val spLenL = AtmosSpatialMath.delayLengthSamples(sampleRateHz, delayMs = 7.8, minSamples = 24, maxSamples = 2048)
        val spLenR = AtmosSpatialMath.delayLengthSamples(sampleRateHz, delayMs = 12.6, minSamples = 36, maxSamples = 3072)
        if (spatialDelayBufL.size != spLenL) spatialDelayBufL = DoubleArray(spLenL) else spatialDelayBufL.fill(0.0)
        if (spatialDelayBufR.size != spLenR) spatialDelayBufR = DoubleArray(spLenR) else spatialDelayBufR.fill(0.0)
        spatialDelayPosL = 0
        spatialDelayPosR = 0
    }

    override fun onFlush() {
        isoBands.forEach { it.resetState() }
        toneBassFilter.resetState()
        toneMidFilter.resetState()
        toneTrebleFilter.resetState()
        bassAnalyzerFilter.resetState()
        midWaveFilter.resetState()
        atmosLowSplit.resetState()
        atmosSubBassShelf.resetState()
        atmosWarmthShelf.resetState()
        atmosSideAirShelf.resetState()
        atmosReverbDampL.resetState()
        atmosReverbDampR.resetState()
        atmosDelayBufL.fill(0.0)
        atmosDelayBufR.fill(0.0)
        atmosDelayPosL = 0
        atmosDelayPosR = 0
        spatialLowSplit.resetState()
        spatialSideAirShelf.resetState()
        spatialRefDampL.resetState()
        spatialRefDampR.resetState()
        spatialDelayBufL.fill(0.0)
        spatialDelayBufR.fill(0.0)
        spatialDelayPosL = 0
        spatialDelayPosR = 0
        bassAccumSq = 0.0
        bassAccumPeak = 0.0
        waveAccumSq = 0.0
        bassAccumFrames = 0
        bassFastEnv = 0.0
        bassPrevNorm = 0.0
        decodedFramesSinceAnchor = 0L
        needFlushAnchorSync = true
        rmsEnergy = 0.04
        currentNormGain = 1.0
    }

    override fun onReset() {
        onFlush()
        StudioBassTelemetry.clear()
        bassPeakTracker = 0.14
        wavePeakTracker = 0.12
        streamAnchorMs = 0L
        lastConfigVersion = -1
    }

    private fun syncConfigIfNeeded() {
        val ver = StudioDspController.configVersion
        if (ver == lastConfigVersion) return
        lastConfigVersion = ver
        val cfg = StudioDspController.activeConfig
        cachedConfig = cfg
        val sr = inputAudioFormat.sampleRate.toDouble().coerceAtLeast(8000.0)
        val freqs = EqualizerPreset.bandFrequenciesHz

        for (i in 0 until 10) {
            val gainDb = cfg.eqBandGainsDb.getOrElse(i) { 0f }.toDouble()
            when (i) {
                0 -> isoBands[i].configureLowShelf(sr, freqs[i].toDouble(), gainDb)
                9 -> isoBands[i].configureHighShelf(sr, freqs[i].toDouble(), gainDb)
                else -> isoBands[i].configurePeaking(sr, freqs[i].toDouble(), gainDb, q = 1.41)
            }
        }
        toneBassFilter.configureLowShelf(sr, 110.0, cfg.toneBassDb.toDouble())
        toneMidFilter.configurePeaking(sr, 1000.0, cfg.toneMidDb.toDouble(), q = 0.9)
        toneTrebleFilter.configureHighShelf(sr, 7500.0, cfg.toneTrebleDb.toDouble())

        val replayGainDb = when (cfg.replayGainMode) {
            ReplayGainMode.OFF -> 0.0
            ReplayGainMode.TRACK -> -1.5
            ReplayGainMode.ALBUM -> -0.8
            ReplayGainMode.SMART -> -1.0
        }
        val preampDb = cfg.eqPreampDb.toDouble().coerceIn(-12.0, 12.0)
        makeupGainLinear = 10.0.pow((replayGainDb + preampDb) / 20.0)

        val bal = cfg.stereoBalance.toDouble().coerceIn(-1.0, 1.0)
        leftGain = if (bal > 0.0) (1.0 - bal) else 1.0
        rightGain = if (bal < 0.0) (1.0 + bal) else 1.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        syncConfigIfNeeded()
        val cfg = cachedConfig

        val bufferNowNs = System.nanoTime()
        if (needFlushAnchorSync) {
            streamAnchorMs = StudioBassTelemetry.consumeFlushAnchorMs()
            decodedFramesSinceAnchor = 0L
            needFlushAnchorSync = false
        } else {
            val audibleMs = StudioBassTelemetry.currentAudiblePositionMs(bufferNowNs)
            if (audibleMs != null) {
                val estStreamMs = streamAnchorMs + (decodedFramesSinceAnchor * 1000L) / analyzerSampleRateHz.coerceAtLeast(8000)
                if (abs(estStreamMs - audibleMs) > 1_200L) {
                    streamAnchorMs = audibleMs
                    decodedFramesSinceAnchor = 0L
                }
            }
        }

        val outBuffer = replaceOutputBuffer(remaining)
        val channels = inputAudioFormat.channelCount
        val useFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (useFloat) 4 else 2
        val frameCount = remaining / (channels * bytesPerSample)

        if (cfg.isNeutral) {
            // Read-only dual-band bass + sound-wave scan preserving bit-transparent output bytes
            val startPos = inputBuffer.position()
            for (frame in 0 until frameCount) {
                val frameOffset = startPos + frame * channels * bytesPerSample
                var monoSum = 0.0
                val tapChannels = minOf(channels, 2)
                for (ch in 0 until tapChannels) {
                    val sampleOffset = frameOffset + ch * bytesPerSample
                    monoSum += if (useFloat) {
                        inputBuffer.getFloat(sampleOffset).toDouble()
                    } else {
                        inputBuffer.getShort(sampleOffset).toDouble() / 32768.0
                    }
                }
                analyzeBassSampleMono(monoSum / tapChannels, bufferNowNs)
            }
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val runEqAndTone = !cfg.useSystemEqualizer
        val useDynamicNorm = runEqAndTone && (cfg.loudnessNormalizationEnabled || cfg.replayGainMode == ReplayGainMode.SMART)
        val effMakeupGain = if (runEqAndTone) makeupGainLinear else 1.0
        val effLeftGain = if (runEqAndTone) leftGain else 1.0
        val effRightGain = if (runEqAndTone) rightGain else 1.0

        for (frame in 0 until frameCount) {
            var frameEnergy = 0.0
            for (ch in 0 until channels) {
                var s = if (useFloat) {
                    inputBuffer.float.toDouble()
                } else {
                    inputBuffer.short.toDouble() / 32768.0
                }

                if (runEqAndTone) {
                    // 10-band ISO Studio EQ
                    for (b in 0 until 10) {
                        s = isoBands[b].process(ch, s)
                    }
                    // 3-band quick tone shaping
                    s = toneBassFilter.process(ch, s)
                    s = toneMidFilter.process(ch, s)
                    s = toneTrebleFilter.process(ch, s)
                }

                sampleBuffer[ch] = s
                frameEnergy += s * s
            }

            if (cfg.dolbyAtmosEnabled && channels == 2) {
                // Real-time Dolby Atmos virtualization for stereo tracks:
                // anchor low-end in center, widen upper stage with airy side shelf, add damped early reflections.
                val l = sampleBuffer[0]
                val r = sampleBuffer[1]
                val lowL = atmosLowSplit.process(0, l)
                val lowR = atmosLowSplit.process(1, r)
                val hiL = l - lowL
                val hiR = r - lowR
                val lowMid = (lowL + lowR) * 0.5
                val warmedLowMid = atmosWarmthShelf.process(0, atmosSubBassShelf.process(0, lowMid))
                val airedHiSide = atmosSideAirShelf.process(0, (hiL - hiR) * 0.5 * AtmosSpatialMath.HIGH_SIDE_WIDTH)
                val dampedRefFromL = atmosReverbDampL.process(0, atmosDelayBufL[atmosDelayPosL])
                val dampedRefFromR = atmosReverbDampR.process(0, atmosDelayBufR[atmosDelayPosR])
                atmosDelayBufL[atmosDelayPosL] = hiL
                atmosDelayBufR[atmosDelayPosR] = hiR
                atmosDelayPosL = if (atmosDelayPosL + 1 >= atmosDelayBufL.size) 0 else atmosDelayPosL + 1
                atmosDelayPosR = if (atmosDelayPosR + 1 >= atmosDelayBufR.size) 0 else atmosDelayPosR + 1
                val (atmosL, atmosR) = AtmosSpatialMath.mixStereoAtmosFrame(
                    lowL = lowL,
                    lowR = lowR,
                    warmedLowMid = warmedLowMid,
                    hiL = hiL,
                    hiR = hiR,
                    airedHiSide = airedHiSide,
                    dampedRefFromL = dampedRefFromL,
                    dampedRefFromR = dampedRefFromR
                )
                sampleBuffer[0] = atmosL
                sampleBuffer[1] = atmosR
            } else if (cfg.spatialAudioEnabled && channels >= 2 && !cfg.dolbyAtmosEnabled) {
                // Audible 3D Spatial Audio virtualizer: anchor lows in center, boost airy stereo width,
                // and add subtle damped Haas cross-channel early reflections for real depth even on small drivers.
                val l = sampleBuffer[0]
                val r = sampleBuffer[1]
                val lowL = spatialLowSplit.process(0, l)
                val lowR = spatialLowSplit.process(1, r)
                val hiL = l - lowL
                val hiR = r - lowR
                val lowMid = (lowL + lowR) * 0.5
                val hiMid = (hiL + hiR) * 0.5 * 0.88
                val hiSide = spatialSideAirShelf.process(0, (hiL - hiR) * 0.5 * 1.92)
                val refFromL = spatialRefDampL.process(0, spatialDelayBufL[spatialDelayPosL])
                val refFromR = spatialRefDampR.process(0, spatialDelayBufR[spatialDelayPosR])
                spatialDelayBufL[spatialDelayPosL] = hiL
                spatialDelayBufR[spatialDelayPosR] = hiR
                spatialDelayPosL = if (spatialDelayPosL + 1 >= spatialDelayBufL.size) 0 else spatialDelayPosL + 1
                spatialDelayPosR = if (spatialDelayPosR + 1 >= spatialDelayBufR.size) 0 else spatialDelayPosR + 1
                sampleBuffer[0] = (lowL * 0.55 + lowMid * 0.50) + hiMid + hiSide + refFromR * 0.22 - refFromL * 0.06
                sampleBuffer[1] = (lowR * 0.55 + lowMid * 0.50) + hiMid - hiSide + refFromL * 0.22 - refFromR * 0.06
            }

            // Gentle Loudness Normalization / Smart ReplayGain envelope follower
            if (useDynamicNorm && channels > 0) {
                val instRms = sqrt(frameEnergy / channels)
                rmsEnergy = rmsEnergy * 0.9994 + instRms * 0.0006
                val targetRms = if (cfg.replayGainMode == ReplayGainMode.SMART) 0.16 else 0.18
                val desiredGain = (targetRms / rmsEnergy.coerceAtLeast(0.015)).coerceIn(0.55, 1.45)
                currentNormGain = currentNormGain * 0.998 + desiredGain * 0.002
            } else {
                currentNormGain = 1.0
            }

            val totalGain = effMakeupGain * currentNormGain
            for (ch in 0 until channels) {
                val pan = when (ch) {
                    0 -> effLeftGain
                    1 -> effRightGain
                    else -> 1.0
                }
                var out = sampleBuffer[ch] * totalGain * pan
                // Smooth soft-knee limiter prevents harsh digital clipping on boosts
                if (out > 0.85 || out < -0.85) {
                    out = tanh(out * 1.02) * 0.98
                } else {
                    out = out.coerceIn(-1.0, 1.0)
                }
                if (useFloat) {
                    outBuffer.putFloat(out.toFloat())
                } else {
                    val pcm = (out * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    outBuffer.putShort(pcm.toShort())
                }
            }
            if (channels > 0) {
                val monoOut = if (channels >= 2) (sampleBuffer[0] + sampleBuffer[1]) * 0.5 else sampleBuffer[0]
                analyzeBassSampleMono(monoOut * totalGain, bufferNowNs)
            }
        }

        // Copy any trailing partial bytes safely
        while (inputBuffer.hasRemaining()) {
            outBuffer.put(inputBuffer.get())
        }
        outBuffer.flip()
    }
}
