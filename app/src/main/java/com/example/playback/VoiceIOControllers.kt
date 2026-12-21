package com.example.playback

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class VoiceSpeechCallbacks(
    val onReady: () -> Unit = {},
    val onRmsNormalized: (Float) -> Unit,
    val onPartialText: (String) -> Unit,
    val onFinalText: (String) -> Unit,
    val onFailure: (message: String, unavailable: Boolean) -> Unit
)

class VoiceSpeechController(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicLong(0L)
    private var recognizer: SpeechRecognizer? = null

    fun isRecognitionSupported(): Boolean = runCatching {
        SpeechRecognizer.isRecognitionAvailable(appContext)
    }.getOrDefault(false)

    fun start(callbacks: VoiceSpeechCallbacks) {
        val token = generation.incrementAndGet()
        runOnMain {
            if (generation.get() != token) return@runOnMain
            if (!isRecognitionSupported()) {
                callbacks.onFailure(
                    "Speech recognition service is unavailable on this device. You can still tap a quick command below.",
                    true
                )
                return@runOnMain
            }

            releaseRecognizerLocked()
            val instance = runCatching {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }.getOrNull()

            if (instance == null) {
                callbacks.onFailure(
                    "Unable to initialize the device speech recognizer right now.",
                    true
                )
                return@runOnMain
            }

            recognizer = instance
            instance.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (generation.get() == token) callbacks.onReady()
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    if (generation.get() != token) return
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    callbacks.onRmsNormalized(normalized)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    if (generation.get() != token) return
                    if (error == SpeechRecognizer.ERROR_CLIENT) return
                    val (msg, isUnavailable) = describeRecognizerError(error)
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        releaseRecognizerLocked()
                    }
                    callbacks.onFailure(msg, isUnavailable)
                }

                override fun onResults(results: Bundle?) {
                    if (generation.get() != token) return
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { it.isNotBlank() }
                        ?.trim()
                    if (!spoken.isNullOrBlank()) {
                        callbacks.onFinalText(spoken)
                    } else {
                        callbacks.onFailure("No words were recognized. Tap the mic to try again.", false)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (generation.get() != token) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { it.isNotBlank() }
                        ?.trim()
                    if (!partial.isNullOrBlank()) {
                        callbacks.onPartialText(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }

            runCatching {
                instance.startListening(intent)
            }.onFailure {
                releaseRecognizerLocked()
                callbacks.onFailure("Could not start listening for voice input.", true)
            }
        }
    }

    fun finishCapture() {
        runOnMain {
            runCatching { recognizer?.stopListening() }
        }
    }

    fun cancel() {
        generation.incrementAndGet()
        runOnMain {
            runCatching { recognizer?.cancel() }
        }
    }

    fun release() {
        generation.incrementAndGet()
        runOnMain {
            releaseRecognizerLocked()
        }
    }

    private fun releaseRecognizerLocked() {
        val current = recognizer ?: return
        recognizer = null
        runCatching {
            current.cancel()
            current.destroy()
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun describeRecognizerError(code: Int): Pair<String, Boolean> = when (code) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "Microphone access is needed to listen for voice commands." to false
        SpeechRecognizer.ERROR_AUDIO ->
            "Could not capture audio from the microphone. Please try again." to false
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "A network issue interrupted speech recognition. Try again." to false
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            "The speech recognizer is busy right now. Tap to retry." to false
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "No speech was heard. Tap the mic and try again." to false
        SpeechRecognizer.ERROR_NO_MATCH ->
            "Could not match that phrase. Tap the mic to retry." to false
        SpeechRecognizer.ERROR_SERVER ->
            "The recognition service returned an error. Please retry." to false
        else ->
            "Voice recognition stopped unexpectedly. Tap the mic to retry." to false
    }
}

class VoiceFeedbackController(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val utteranceCounter = AtomicLong(0L)

    @Volatile
    private var engineReady = false

    @Volatile
    private var released = false

    private var tts: TextToSpeech? = null
    private var activeTimeout: Runnable? = null
    private var activeUtteranceId: String? = null
    private var activeCompletion: (() -> Unit)? = null

    init {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (released) {
                    runOnMain { shutdownEngineLocked() }
                    return@TextToSpeech
                }
                if (status == TextToSpeech.SUCCESS) {
                    runOnMain {
                        val engine = tts ?: return@runOnMain
                        val attrs = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                        engine.setAudioAttributes(attrs)
                        val defaultResult = engine.setLanguage(Locale.getDefault())
                        if (defaultResult == TextToSpeech.LANG_MISSING_DATA ||
                            defaultResult == TextToSpeech.LANG_NOT_SUPPORTED
                        ) {
                            engine.setLanguage(Locale.US)
                        }
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit

                            override fun onDone(utteranceId: String?) {
                                completeIfCurrent(utteranceId)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                completeIfCurrent(utteranceId)
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                completeIfCurrent(utteranceId)
                            }

                            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                                completeIfCurrent(utteranceId)
                            }
                        })
                        engineReady = true
                    }
                }
            }
        }
    }

    fun isReady(): Boolean = engineReady && !released && tts != null

    fun speak(rawMessage: String, timeoutMs: Long = 4000L, onFinished: () -> Unit): Boolean {
        val spokenText = formatVoiceFeedbackForSpeech(rawMessage)
        val engine = tts
        if (released || !engineReady || engine == null || spokenText.isBlank()) {
            runOnMain(onFinished)
            return false
        }

        val completedOnce = AtomicBoolean(false)
        val safeFinish: () -> Unit = {
            if (completedOnce.compareAndSet(false, true)) {
                runOnMain(onFinished)
            }
        }

        runOnMain {
            if (released) {
                safeFinish()
                return@runOnMain
            }
            clearPendingLocked()
            val utteranceId = "artsong_voice_${utteranceCounter.incrementAndGet()}"
            activeUtteranceId = utteranceId
            activeCompletion = safeFinish

            val timeoutRunnable = Runnable {
                if (activeUtteranceId == utteranceId) {
                    runCatching { tts?.stop() }
                    clearPendingLocked()
                    safeFinish()
                }
            }
            activeTimeout = timeoutRunnable
            mainHandler.postDelayed(timeoutRunnable, timeoutMs)

            val queued = runCatching {
                engine.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            }.getOrDefault(TextToSpeech.ERROR)

            if (queued != TextToSpeech.SUCCESS) {
                clearPendingLocked()
                safeFinish()
            }
        }
        return true
    }

    fun stop() {
        runOnMain {
            clearPendingLocked()
            runCatching { tts?.stop() }
        }
    }

    fun release() {
        released = true
        engineReady = false
        runOnMain {
            clearPendingLocked()
            shutdownEngineLocked()
        }
    }

    private fun completeIfCurrent(utteranceId: String?) {
        if (utteranceId == null) return
        runOnMain {
            if (activeUtteranceId == utteranceId) {
                val callback = activeCompletion
                clearPendingLocked()
                callback?.invoke()
            }
        }
    }

    private fun clearPendingLocked() {
        activeTimeout?.let(mainHandler::removeCallbacks)
        activeTimeout = null
        activeUtteranceId = null
        activeCompletion = null
    }

    private fun shutdownEngineLocked() {
        val engine = tts ?: return
        tts = null
        runCatching {
            engine.stop()
            engine.shutdown()
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

fun formatVoiceFeedbackForSpeech(raw: String): String {
    return raw
        .replace(" — ", " by ")
        .replace("\"", "")
        .replace(Regex("""^(Playing|Playing next|Resumed|Liked|Repeat):\s*"""), "$1 ")
        .replace(Regex("""\b(\d+)\s*min\b""")) { match ->
            val n = match.groupValues[1]
            if (n == "1") "1 minute" else "$n minutes"
        }
        .replace(Regex("""\s+"""), " ")
        .trim()
}
