package dev.pinyinduck.android.ime

import android.app.Activity
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
// Real text layout: without it every character has no width and an arrow jumps to the end.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CursorKeysTest {
    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    @Test
    fun aStepIsTheArrowKeyOfItsDirection() {
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, CursorKeys.keyFor(-1))
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, CursorKeys.keyFor(3))
    }

    @Test
    fun thereAreNoMoreStepsThanCharactersAhead() {
        assertEquals(2, CursorKeys.within("abc", 2))
        assertEquals(1, CursorKeys.within("a", 3))
        assertEquals(0, CursorKeys.within("", 3))
        assertEquals(1, CursorKeys.within("𠀀", 3))
    }

    @Test
    fun anEditorThatCannotSayWhatIsAheadGetsEveryStep() {
        assertEquals(3, CursorKeys.within(null, 3))
    }

    @Test
    fun theArrowKeysStepOverACharacterOutsideTheBasicPlaneInOneMove() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(field)
        field.setText("a𠀀b")
        field.requestFocus()
        // The movement method needs the text laid out, which the first pass of the window does.
        shadowOf(Looper.getMainLooper()).idle()
        field.measure(exactly(400), exactly(100))
        field.layout(0, 0, 400, 100)
        field.setSelection(field.length())
        assertEquals(4, field.selectionStart)

        fun press(step: Int): Int {
            val key = CursorKeys.keyFor(step)
            field.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            field.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            return field.selectionStart
        }

        assertEquals(listOf(3, 1, 0), listOf(press(-1), press(-1), press(-1)))
        assertEquals(listOf(1, 3), listOf(press(1), press(1)))
    }
}
