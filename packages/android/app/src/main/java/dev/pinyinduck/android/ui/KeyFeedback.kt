package dev.pinyinduck.android.ui

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import dev.pinyinduck.android.ime.KeyboardPreferences

/** What a key press feels and sounds like, as the settings have it (#100). */
internal class KeyFeedback(
    private val preferences: KeyboardPreferences,
    private val vibrate: (Int) -> Unit,
    private val play: (Int) -> Unit,
) {
    fun press(action: KeyAction) {
        // The system's own setting for touch vibration still applies to this.
        if (preferences.vibration) vibrate(HapticFeedbackConstants.KEYBOARD_TAP)
        if (preferences.sound) play(soundOf(action))
    }

    /** One character of a slide along the space bar. */
    fun tick() {
        if (preferences.vibration) vibrate(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun soundOf(action: KeyAction) =
        when (action) {
            KeyAction.Backspace -> AudioManager.FX_KEYPRESS_DELETE
            KeyAction.Space -> AudioManager.FX_KEYPRESS_SPACEBAR
            KeyAction.Enter -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
}

@Composable
internal fun rememberKeyFeedback(): KeyFeedback {
    val view = LocalView.current
    val preferences = LocalKeyboardPreferences.current
    return remember(view, preferences) {
        val audio = view.context.getSystemService(AudioManager::class.java)
        KeyFeedback(
            preferences,
            vibrate = { view.performHapticFeedback(it) },
            // A negative volume is the device's own level for key clicks.
            play = { audio?.playSoundEffect(it, -1f) },
        )
    }
}
