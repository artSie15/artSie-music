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

    private var lastConfigVersion = -1
    private var cachedConfig = StudioDspConfig()
    private var rmsEnergy = 0.04
    private var currentNormGain = 1.0
    private var makeupGainLinear = 1.0
    private var leftGain = 1.0
    private var rightGain = 1.0
    private var sampleBuffer = DoubleArray(2)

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
        lastConfigVersion = -1
        return inputAudioFormat
    }

    override fun onFlush() {
        isoBands.forEach { it.resetState() }
        toneBassFilter.resetState()
        toneMidFilter.resetState()
        toneTrebleFilter.resetState()
        rmsEnergy = 0.04
        currentNormGain = 1.0
    }

    override fun onReset() {
        onFlush()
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
        if (cfg.isNeutral) {
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val useFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (useFloat) 4 else 2
        val frameCount = remaining / (channels * bytesPerSample)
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
        }

        // Copy any trailing partial bytes safely
        while (inputBuffer.hasRemaining()) {
            outBuffer.put(inputBuffer.get())
        }
        outBuffer.flip()
    }
}
