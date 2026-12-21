package com.example.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlin.math.hypot

/**
 * Tracks root-relative bounds of currently focused text input fields so that tapping outside
 * the active input (and outside the soft keyboard) dismisses focus and hides the keyboard
 * without interfering with normal clicks or scrolling.
 */
class FocusedTextBoundsRegistry {
    private val boundsByKey = mutableStateMapOf<Any, Rect>()
    private val focusedKeys = mutableStateMapOf<Any, Boolean>()

    fun updateBounds(key: Any, rect: Rect) {
        boundsByKey[key] = rect
    }

    fun updateFocused(key: Any, isFocused: Boolean) {
        if (isFocused) {
            focusedKeys[key] = true
        } else {
            focusedKeys.remove(key)
        }
    }

    fun remove(key: Any) {
        boundsByKey.remove(key)
        focusedKeys.remove(key)
    }

    fun isInsideFocusedInput(x: Float, y: Float): Boolean {
        for (key in focusedKeys.keys) {
            val rect = boundsByKey[key] ?: continue
            if (x in rect.left..rect.right && y in rect.top..rect.bottom) {
                return true
            }
        }
        return false
    }
}

val LocalFocusedTextBoundsRegistry = compositionLocalOf<FocusedTextBoundsRegistry?> { null }

/**
 * Registers a text field's bounds while it is focused so [autoDismissKeyboardOnTapOutside]
 * keeps the keyboard open when tapping inside the focused input itself (e.g., to move the cursor).
 */
fun Modifier.trackFocusedInputBounds(): Modifier = composed {
    val registry = LocalFocusedTextBoundsRegistry.current
    val key = remember { Any() }
    if (registry != null) {
        DisposableEffect(registry, key) {
            onDispose { registry.remove(key) }
        }
    }
    this
        .onGloballyPositioned { coords ->
            registry?.updateBounds(key, coords.boundsInRoot())
        }
        .onFocusChanged { state ->
            registry?.updateFocused(key, state.isFocused)
        }
}

/**
 * Observes taps at [PointerEventPass.Initial] without consuming pointer events.
 * When the soft keyboard is visible and the user taps outside any tracked focused text input,
 * clears focus and hides the soft keyboard.
 */
fun Modifier.autoDismissKeyboardOnTapOutside(
    registryOverride: FocusedTextBoundsRegistry? = null
): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val registry = registryOverride ?: LocalFocusedTextBoundsRegistry.current
    val density = LocalDensity.current
    val imeBottomPx by rememberUpdatedState(WindowInsets.ime.getBottom(density))

    this.pointerInput(focusManager, keyboardController, registry) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (imeBottomPx <= 0) return@awaitEachGesture

            val downPos = down.position
            var movedPastSlop = false
            var pointerUp = false

            while (!pointerUp) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    pointerUp = true
                } else {
                    val dx = change.position.x - downPos.x
                    val dy = change.position.y - downPos.y
                    if (hypot(dx, dy) > touchSlop) {
                        movedPastSlop = true
                        break
                    }
                }
            }

            if (pointerUp && !movedPastSlop && imeBottomPx > 0) {
                val insideInput = registry?.isInsideFocusedInput(downPos.x, downPos.y) ?: false
                if (!insideInput) {
                    focusManager.clearFocus(force = false)
                    keyboardController?.hide()
                }
            }
        }
    }
}
