package dev.pinyinduck.android.ime

import android.icu.text.BreakIterator
import android.view.KeyEvent

/**
 * Moving the cursor from the space bar (#160).
 *
 * The cursor is moved with the editor's own arrow keys rather than by setting the selection: that
 * needs the cursor's position, which not every editor reports, and offsets in UTF-16 units that
 * could land inside a surrogate pair. An editor handling an arrow key steps over whole characters.
 */
object CursorKeys {
    /** The arrow key that steps left ([steps] below zero) or right. */
    fun keyFor(steps: Int): Int = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT

    /**
     * How many of [count] steps there are characters for in the text [ahead] of the cursor: an
     * arrow key at the end of the text would move the focus out of the field. An editor that
     * cannot say what is ahead (null) gets them all.
     */
    fun within(
        ahead: CharSequence?,
        count: Int,
    ): Int {
        if (ahead == null) return count
        val characters = BreakIterator.getCharacterInstance().apply { setText(ahead.toString()) }
        return (0 until count).count { characters.next() != BreakIterator.DONE }
    }

    /** How much text to ask the editor for, to find [count] characters in it. */
    fun textFor(count: Int): Int = count * LONG_CHARACTER

    /** UTF-16 units in a long character: a family emoji joins several of them. */
    private const val LONG_CHARACTER = 16
}
