package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.playback.VoiceFeedbackController
import com.example.playback.VoiceSpeechCallbacks
import com.example.playback.VoiceSpeechController
import com.example.ui.viewmodel.ArtSongViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface VoiceSessionState {
    data object Hidden : VoiceSessionState
    data class Listening(
        val partialText: String = "",
        val rmsLevel: Float = 0f
    ) : VoiceSessionState

    data class Processing(val transcript: String) : VoiceSessionState

    data class Result(
        val transcript: String,
        val success: Boolean,
        val message: String,
        val isSpeaking: Boolean,
        val fallbackSearchQuery: String? = null
    ) : VoiceSessionState

    data class Unavailable(val reason: String) : VoiceSessionState
}

@Stable
class VoiceSessionHost(
    private val speechController: VoiceSpeechController,
    private val feedbackController: VoiceFeedbackController,
    private val scope: CoroutineScope,
    private val unavailableMessage: String,
    private val isSpokenFeedbackEnabled: () -> Boolean,
    private val onSetDucking: (Boolean) -> Unit,
    private val onExecuteCommand: suspend (String) -> ArtSongViewModel.VoiceCommandOutcome
) {
    var state by mutableStateOf<VoiceSessionState>(VoiceSessionState.Hidden)
        private set

    val isVisible: Boolean
        get() = state !is VoiceSessionState.Hidden

    private var sessionId = 0L
    private var activeJob: Job? = null

    fun startListening() {
        val token = ++sessionId
        activeJob?.cancel()
        feedbackController.stop()
        speechController.cancel()

        if (!speechController.isRecognitionSupported()) {
            onSetDucking(false)
            state = VoiceSessionState.Unavailable(unavailableMessage)
            return
        }

        onSetDucking(true)
        state = VoiceSessionState.Listening()

        speechController.start(
            VoiceSpeechCallbacks(
                onRmsNormalized = { rms ->
                    if (sessionId != token) return@VoiceSpeechCallbacks
                    val current = state as? VoiceSessionState.Listening ?: return@VoiceSpeechCallbacks
                    state = current.copy(rmsLevel = rms)
                },
                onPartialText = { partial ->
                    if (sessionId != token) return@VoiceSpeechCallbacks
                    val current = state as? VoiceSessionState.Listening ?: return@VoiceSpeechCallbacks
                    state = current.copy(partialText = partial)
                },
                onFinalText = { finalText ->
                    if (sessionId != token) return@VoiceSpeechCallbacks
                    speechController.cancel()
                    runCommand(finalText, token)
                },
                onFailure = { message, unavailable ->
                    if (sessionId != token) return@VoiceSpeechCallbacks
                    speechController.cancel()
                    onSetDucking(false)
                    state = if (unavailable) {
                        VoiceSessionState.Unavailable(message)
                    } else {
                        VoiceSessionState.Result(
                            transcript = "",
                            success = false,
                            message = message,
                            isSpeaking = false
                        )
                    }
                }
            )
        )
    }

    fun onPrimaryOrbClick() {
        when (val current = state) {
            is VoiceSessionState.Listening -> {
                val captured = current.partialText.trim()
                if (captured.isEmpty()) {
                    dismiss()
                } else {
                    val token = sessionId
                    speechController.finishCapture()
                    activeJob?.cancel()
                    activeJob = scope.launch {
                        delay(700L)
                        if (sessionId == token && state is VoiceSessionState.Listening) {
                            speechController.cancel()
                            runCommand(captured, token)
                        }
                    }
                }
            }

            is VoiceSessionState.Result,
            is VoiceSessionState.Unavailable -> startListening()

            VoiceSessionState.Hidden,
            is VoiceSessionState.Processing -> Unit
        }
    }

    fun submitCommand(commandText: String) {
        val trimmed = commandText.trim()
        if (trimmed.isEmpty()) return
        val token = ++sessionId
        activeJob?.cancel()
        feedbackController.stop()
        speechController.cancel()
        onSetDucking(true)
        runCommand(trimmed, token)
    }

    fun dismiss() {
        sessionId++
        activeJob?.cancel()
        activeJob = null
        speechController.cancel()
        feedbackController.stop()
        onSetDucking(false)
        state = VoiceSessionState.Hidden
    }

    private fun runCommand(transcript: String, token: Long) {
        state = VoiceSessionState.Processing(transcript)
        activeJob?.cancel()
        activeJob = scope.launch {
            val outcome = runCatching { onExecuteCommand(transcript) }
                .getOrElse {
                    ArtSongViewModel.VoiceCommandOutcome(
                        success = false,
                        message = "Could not complete that voice command."
                    )
                }
            if (sessionId != token) return@launch

            val shouldSpeak = isSpokenFeedbackEnabled() && feedbackController.isReady()
            state = VoiceSessionState.Result(
                transcript = transcript,
                success = outcome.success,
                message = outcome.message,
                isSpeaking = shouldSpeak,
                fallbackSearchQuery = outcome.unknownQuery?.takeIf { it.isNotBlank() }
            )

            if (shouldSpeak) {
                val started = feedbackController.speak(outcome.message) {
                    if (sessionId != token) return@speak
                    onSetDucking(false)
                    val cur = state as? VoiceSessionState.Result
                    if (cur != null) {
                        state = cur.copy(isSpeaking = false)
                    }
                    if (outcome.success) {
                        activeJob?.cancel()
                        activeJob = scope.launch {
                            delay(350L)
                            if (sessionId == token) {
                                state = VoiceSessionState.Hidden
                            }
                        }
                    }
                }
                if (!started && sessionId == token) {
                    onSetDucking(false)
                    val cur = state as? VoiceSessionState.Result
                    if (cur != null) state = cur.copy(isSpeaking = false)
                    scheduleAutoDismissIfSuccess(outcome.success, token)
                }
            } else {
                onSetDucking(false)
                scheduleAutoDismissIfSuccess(outcome.success, token)
            }
        }
    }

    private fun scheduleAutoDismissIfSuccess(success: Boolean, token: Long) {
        if (!success) return
        activeJob?.cancel()
        activeJob = scope.launch {
            delay(1400L)
            if (sessionId == token) {
                state = VoiceSessionState.Hidden
            }
        }
    }

    internal fun release() {
        dismiss()
        speechController.release()
        feedbackController.release()
    }
}

@Composable
fun rememberVoiceSessionHost(
    spokenFeedbackEnabled: Boolean,
    onSetDucking: (Boolean) -> Unit,
    onExecuteCommand: suspend (String) -> ArtSongViewModel.VoiceCommandOutcome
): VoiceSessionHost {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentSpokenEnabled by rememberUpdatedState(spokenFeedbackEnabled)
    val currentOnSetDucking by rememberUpdatedState(onSetDucking)
    val currentOnExecute by rememberUpdatedState(onExecuteCommand)
    val unavailableMsg = remember(context) { context.getString(R.string.voice_unavailable_default) }

    val host = remember(context.applicationContext) {
        VoiceSessionHost(
            speechController = VoiceSpeechController(context),
            feedbackController = VoiceFeedbackController(context),
            scope = scope,
            unavailableMessage = unavailableMsg,
            isSpokenFeedbackEnabled = { currentSpokenEnabled },
            onSetDucking = { currentOnSetDucking(it) },
            onExecuteCommand = { currentOnExecute(it) }
        )
    }

    DisposableEffect(lifecycleOwner, host) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && host.isVisible) {
                host.dismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            host.release()
        }
    }

    return host
}
