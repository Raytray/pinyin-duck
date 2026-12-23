package dev.pinyinduck.android.ui

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import dev.pinyinduck.android.ime.KeyboardPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyFeedbackTest {
    private val vibrations = mutableListOf<Int>()
    private val sounds = mutableListOf<Int>()

    private fun press(
        preferences: KeyboardPreferences,
        vararg actions: KeyAction,
    ) {
        val feedback = KeyFeedback(preferences, { vibrations.add(it) }, { sounds.add(it) })
        actions.forEach(feedback::press)
    }

    @Test
    fun byDefaultAKeyVibratesAndIsSilent() {
        press(KeyboardPreferences(), KeyAction.Letter('a'))

        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), vibrations)
        assertEquals(emptyList<Int>(), sounds)
    }

    @Test
    fun soundWithoutVibrationPlaysTheClickOfTheKind() {
        press(
            KeyboardPreferences(vibration = false, sound = true),
            KeyAction.Letter('a'),
            KeyAction.Backspace,
            KeyAction.Space,
            KeyAction.Enter,
        )

        assertEquals(emptyList<Int>(), vibrations)
        assertEquals(
            listOf(
                AudioManager.FX_KEYPRESS_STANDARD,
                AudioManager.FX_KEYPRESS_DELETE,
                AudioManager.FX_KEYPRESS_SPACEBAR,
                AudioManager.FX_KEYPRESS_RETURN,
            ),
            sounds,
        )
    }
}
