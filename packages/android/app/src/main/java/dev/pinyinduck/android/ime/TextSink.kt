package dev.pinyinduck.android.ime

/**
 * Where composed text goes.
 *
 * The composition rules live in [PinyinDuckSession], which knows nothing about Android.
 * Keeping the sink this narrow means the whole buffer/commit state machine can be tested
 * against a fake editor, which is the part of an IME most likely to be wrong.
 */
interface TextSink {
    /**
     * Replaces the composing region with [text].
     *
     * The editor shows this with an underline and does not run autocorrect over it, which
     * is what keeps `nihao` from being "corrected" into something else while it is still
     * being typed. Committing ([commitText]) finalises the region.
     */
    fun setComposingText(text: String)

    /**
     * Finalises the composing region as ordinary text without moving the cursor.
     *
     * [commitText] cannot do this: it also puts the cursor back after the committed text,
     * which is exactly where the cursor must not go when the learner has moved it elsewhere.
     */
    fun finishComposingText()

    /** Up to [length] characters before the cursor as the editor has them now, or null if it cannot say. */
    fun textBeforeCursor(length: Int): CharSequence?

    /** Inserts text at the cursor, finalising any composing region. */
    fun commitText(text: String)

    /**
     * Sends a Backspace key press, so the editor deletes the selection if there is one and
     * otherwise one grapheme behind the cursor.
     */
    fun sendBackspace()

    /** Sends a raw key event, for Enter and the like. */
    fun sendEnter()
}
