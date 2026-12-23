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
    val eqBandGainsDb: FloatArray = FloatArray(10),
    val toneBassDb: Float = 0f,
    val toneMidDb: Float = 0f,
    val toneTrebleDb: Float = 0f,
    val stereoBalance: Float = 0f,
    val spatialAudioEnabled: Boolean = false,
    val loudnessNormalizationEnabled: Boolean = false,
    val replayGainMode: ReplayGainMode = ReplayGainMode.OFF
) {
    val isNeutral: Boolean
        get() = eqBandGainsDb.all { abs(it) < 0.05f } &&
            abs(toneBassDb) < 0.05f &&
            abs(toneMidDb) < 0.05f &&
            abs(toneTrebleDb) < 0.05f &&
            abs(stereoBalance) < 0.01f &&
            !spatialAudioEnabled &&
            !loudnessNormalizationEnabled &&
            replayGainMode == ReplayGainMode.OFF

    fun fingerprint(): Int {
        var h = eqBandGainsDb.contentHashCode()
        h = 31 * h + toneBassDb.toBits()
        h = 31 * h + toneMidDb.toBits()
        h = 31 * h + toneTrebleDb.toBits()
        h = 31 * h + stereoBalance.toBits()
        h = 31 * h + if (spatialAudioEnabled) 1 else 0
        h = 31 * h + if (loudnessNormalizationEnabled) 1 else 0
        h = 31 * h + replayGainMode.ordinal
        return h
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StudioDspConfig) return false
        return eqBandGainsDb.contentEquals(other.eqBandGainsDb) &&
            toneBassDb == other.toneBassDb &&
            toneMidDb == other.toneMidDb &&
            toneTrebleDb == other.toneTrebleDb &&
            stereoBalance == other.stereoBalance &&
            spatialAudioEnabled == other.spatialAudioEnabled &&
            loudnessNormalizationEnabled == other.loudnessNormalizationEnabled &&
            replayGainMode == other.replayGainMode
    }

    override fun hashCode(): Int = fingerprint()

    companion object {
        fun fromPreferences(prefs: UserPreferences): StudioDspConfig {
            val bands = prefs.normalizedEqBands
            return StudioDspConfig(
                eqBandGainsDb = FloatArray(10) { i -> bands.getOrElse(i) { 0f } },
                toneBassDb = prefs.toneBassDb.coerceIn(-12f, 12f),
                toneMidDb = prefs.toneMidDb.coerceIn(-12f, 12f),
                toneTrebleDb = prefs.toneTrebleDb.coerceIn(-12f, 12f),
                stereoBalance = prefs.stereoBalance.coerceIn(-1f, 1f),
                spatialAudioEnabled = prefs.spatialAudioEnabled,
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
 * Lock-free timestamped ring buffer carrying real-time decoded bass energy (20-120 Hz)
 * from ExoPlayer's [StudioAudioProcessor] to the Speaker Now Playing UI with zero permissions.
 * Consumers read slightly delayed by audio output buffer latency so cone excursion lands
 * directly on the audible kick drum hit.
 */
object StudioBassTelemetry {
    private const val RING_SIZE = 64
    private const val RING_MASK = RING_SIZE - 1
    private const val STALE_TIMEOUT_NANOS = 450_000_000L

    data class BassSample(
        val bassLevel: Float = 0f,
        val punchLevel: Float = 0f,
        val subEnergy: Float = 0f
    )

    private val timestampsNs = LongArray(RING_SIZE)
    private val bassValues = FloatArray(RING_SIZE)
    private val punchValues = FloatArray(RING_SIZE)
    private val subValues = FloatArray(RING_SIZE)

    @Volatile
    private var writeSeq: Int = 0

    fun publish(bass: Float, punch: Float, sub: Float, nowNs: Long = System.nanoTime()) {
        val seq = writeSeq
        val slot = seq and RING_MASK
        timestampsNs[slot] = nowNs
        bassValues[slot] = bass.coerceIn(0f, 1f)
        punchValues[slot] = punch.coerceIn(0f, 1f)
        subValues[slot] = sub.coerceIn(0f, 1f)
        writeSeq = seq + 1
    }

    fun clear() {
        timestampsNs.fill(0L)
        bassValues.fill(0f)
        punchValues.fill(0f)
        subValues.fill(0f)
        writeSeq = 0
    }

    fun sampleDelayed(
        latencyMs: Long = 105L,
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
            subEnergy = subValues[bestSlot]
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
        val target = (sample.bassLevel * 0.62f + sample.punchLevel * 0.56f + sample.subEnergy * 0.18f)
            .coerceIn(0f, 1f)
        val rate = if (target > current) 38f else 12.5f
        val alpha = 1f - kotlin.math.exp(-rate * dt)
        return (current + (target - current) * alpha).coerceIn(0f, 1f)
    }
}

/**
 * Real-time PCM AudioProcessor implementing:
 * - 10-band ISO Studio Equalizer (31 Hz .. 16 kHz)
 * - 3-band quick tone shaping (Bass, Mid, Treble)
 * - Mid/Side Spatial Audio stereo widening
 * - Stereo L/R balance
 * - ReplayGain & Loudness Normalization envelope leveling
 *
 * Supports both PCM_16BIT and PCM_FLOAT so ExoPlayer can adjust EQ live with zero glitches.
 */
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

    private var lastConfigVersion = -1
    private var cachedConfig = StudioDspConfig()
    private var rmsEnergy = 0.04
    private var currentNormGain = 1.0
    private var makeupGainLinear = 1.0
    private var leftGain = 1.0
    private var rightGain = 1.0
    private var sampleBuffer = DoubleArray(2)

    // Real-time bass envelope state (runs even in neutral/transparent DSP mode)
    private var bassPeakTracker = 0.18
    private var bassFastEnv = 0.0
    private var bassPrevNorm = 0.0
    private var bassAccumSq = 0.0
    private var bassAccumPeak = 0.0
    private var bassAccumFrames = 0
    private var bassHopFrames = 512

    private fun configureBassAnalyzer(sampleRateHz: Int) {
        val sr = sampleRateHz.toDouble().coerceAtLeast(8000.0)
        // 2-pole Butterworth low-pass at 115 Hz isolates kick drums & sub-bass fundamentals cleanly
        val freq = 115.0
        val q = 0.7071
        val w0 = 2.0 * PI * freq / sr
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val invA0 = 1.0 / (1.0 + alpha)
        bassAnalyzerFilter.ensureChannels(1)
        bassAnalyzerFilter.b0 = ((1.0 - cosW0) * 0.5) * invA0
        bassAnalyzerFilter.b1 = (1.0 - cosW0) * invA0
        bassAnalyzerFilter.b2 = ((1.0 - cosW0) * 0.5) * invA0
        bassAnalyzerFilter.a1 = (-2.0 * cosW0) * invA0
        bassAnalyzerFilter.a2 = (1.0 - alpha) * invA0
        // Set bypass = false by calling configurePeaking? No, configure directly via helper:
        bassAnalyzerFilter.setCoefficients(
            b0 = bassAnalyzerFilter.b0,
            b1 = bassAnalyzerFilter.b1,
            b2 = bassAnalyzerFilter.b2,
            a1 = bassAnalyzerFilter.a1,
            a2 = bassAnalyzerFilter.a2
        )
        bassHopFrames = (sr * 0.012).toInt().coerceIn(256, 2048) // ~12ms telemetry resolution
    }

    private fun analyzeBassSampleMono(mono: Double) {
        val low = bassAnalyzerFilter.process(0, mono)
        val a = abs(low)
        bassAccumSq += low * low
        if (a > bassAccumPeak) bassAccumPeak = a
        bassAccumFrames++
        if (bassAccumFrames >= bassHopFrames) {
            val rms = sqrt(bassAccumSq / bassAccumFrames)
            val blended = rms * 0.68 + bassAccumPeak * 0.32
            // Track dynamic ceiling slowly so both mellow tracks & heavy bass drops punch nicely
            if (blended > bassPeakTracker) {
                bassPeakTracker = bassPeakTracker * 0.45 + blended * 0.55
            } else {
                bassPeakTracker = (bassPeakTracker * 0.992).coerceAtLeast(0.085)
            }
            val rawNorm = ((blended - 0.012) / (bassPeakTracker - 0.012).coerceAtLeast(0.06)).coerceIn(0.0, 1.0)
            // Punchy perceptual curve emphasizes kick attacks and suppresses quiet noise floor
            val shaped = rawNorm.pow(1.28)
            val punch = ((shaped - bassFastEnv) * 3.1).coerceIn(0.0, 1.0)
            val risePunch = ((shaped - bassPrevNorm) * 2.4).coerceIn(0.0, 1.0)
            bassFastEnv = bassFastEnv * 0.72 + shaped * 0.28
            bassPrevNorm = shaped
            StudioBassTelemetry.publish(
                bass = shaped.toFloat(),
                punch = maxOf(punch, risePunch).toFloat(),
                sub = (rms / bassPeakTracker.coerceAtLeast(0.085)).coerceIn(0.0, 1.0).toFloat()
            )
            bassAccumSq = 0.0
            bassAccumPeak = 0.0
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
        configureBassAnalyzer(inputAudioFormat.sampleRate)
        lastConfigVersion = -1
        return inputAudioFormat
    }

    override fun onFlush() {
        isoBands.forEach { it.resetState() }
        toneBassFilter.resetState()
        toneMidFilter.resetState()
        toneTrebleFilter.resetState()
        bassAnalyzerFilter.resetState()
        bassAccumSq = 0.0
        bassAccumPeak = 0.0
        bassAccumFrames = 0
        bassFastEnv = 0.0
        bassPrevNorm = 0.0
        rmsEnergy = 0.04
        currentNormGain = 1.0
    }

    override fun onReset() {
        onFlush()
        StudioBassTelemetry.clear()
        bassPeakTracker = 0.18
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
        makeupGainLinear = 10.0.pow(replayGainDb / 20.0)

        val bal = cfg.stereoBalance.toDouble().coerceIn(-1.0, 1.0)
        leftGain = if (bal > 0.0) (1.0 - bal) else 1.0
        rightGain = if (bal < 0.0) (1.0 + bal) else 1.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        syncConfigIfNeeded()
        val cfg = cachedConfig

        val outBuffer = replaceOutputBuffer(remaining)
        val channels = inputAudioFormat.channelCount
        val useFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (useFloat) 4 else 2
        val frameCount = remaining / (channels * bytesPerSample)

        if (cfg.isNeutral) {
            // Read-only low-frequency bass scan preserving bit-transparent output bytes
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
                analyzeBassSampleMono(monoSum / tapChannels)
            }
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val useDynamicNorm = cfg.loudnessNormalizationEnabled || cfg.replayGainMode == ReplayGainMode.SMART

        for (frame in 0 until frameCount) {
            var frameEnergy = 0.0
            for (ch in 0 until channels) {
                var s = if (useFloat) {
                    inputBuffer.float.toDouble()
                } else {
                    inputBuffer.short.toDouble() / 32768.0
                }

                // 10-band ISO Studio EQ
                for (b in 0 until 10) {
                    s = isoBands[b].process(ch, s)
                }
                // 3-band quick tone shaping
                s = toneBassFilter.process(ch, s)
                s = toneMidFilter.process(ch, s)
                s = toneTrebleFilter.process(ch, s)

                sampleBuffer[ch] = s
                frameEnergy += s * s
            }

            // Spatial Audio Mid/Side widening for stereo streams
            if (cfg.spatialAudioEnabled && channels >= 2) {
                val l = sampleBuffer[0]
                val r = sampleBuffer[1]
                val mid = (l + r) * 0.5 * 0.94
                val side = (l - r) * 0.5 * 1.48
                sampleBuffer[0] = mid + side
                sampleBuffer[1] = mid - side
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

            val totalGain = makeupGainLinear * currentNormGain
            for (ch in 0 until channels) {
                val pan = when (ch) {
                    0 -> leftGain
                    1 -> rightGain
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
                analyzeBassSampleMono(monoOut * totalGain)
            }
        }

        // Copy any trailing partial bytes safely
        while (inputBuffer.hasRemaining()) {
            outBuffer.put(inputBuffer.get())
        }
        outBuffer.flip()
    }
}
