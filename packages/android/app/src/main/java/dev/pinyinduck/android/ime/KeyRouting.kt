package dev.pinyinduck.android.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import dev.pinyinduck.android.R
import dev.pinyinduck.android.ui.KeyAction

/**
 * What a physical key press means to the keyboard.
 *
 * Split out of [PinyinDuckImeService] so the mapping is plain data rather than framework
 * callbacks. An IME's key handling is easy to get subtly wrong — swallowing a key the app
 * behind it needed, or treating a tone digit as plain text — and here it can be tested
 * directly instead of through a running service.
 */
object KeyRouting {
    /**
     * How many candidates a hardware up or down arrow moves the highlight by: about as many as
     * the strip shows at once. The strip scrolls to wherever the highlight goes.
     */
    const val PAGE_SIZE = 4

    /** The keys that only mean something to the keyboard while it has a composition. */
    private val IDLE_PASS_THROUGH =
        setOf(
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_ESCAPE,
        )

    /** What the keyboard should do about a key, or `null` to let the system have it. */
    sealed interface Outcome {
        /** Act on the composition. */
        data class Act(
            val action: KeyAction,
        ) : Outcome

        /** Move the candidate selection by [delta] positions. */
        data class Move(
            val delta: Int,
        ) : Outcome

        /** Move the candidate selection by [pages] pages. */
        data class MoveByPage(
            val pages: Int,
        ) : Outcome

        /** Send the field's own action, or a raw Enter when it declares none. */
        data object Enter : Outcome

        /** Abandon the composition. */
        data object Cancel : Outcome

        /** Back or Esc while a Sentence candidate's word menu is open: close only the menu. */
        data object CloseWordMenu : Outcome

        /**
         * Close the Candidate detail bubble and do nothing else.
         *
         * Back and Esc while the bubble is open (#11): the press is consumed, so the second
         * one is the ordinary Back (hide the keyboard) or Esc (cancel the composition).
         */
        data object CloseDetail : Outcome
    }

    /**
     * Whether a press is a shortcut, which belongs to the app.
     *
     * Ctrl and Meta always make one. Alt, which is also AltGr, does not when it is how the
     * layout types a character pinyin uses: a tone digit or an apostrophe on a compact or
     * non-US keyboard. [typed] is the event's character and [withoutAlt] what the same key
     * types with Alt up.
     */
    fun isShortcut(
        ctrlOrMeta: Boolean,
        alt: Boolean,
        typed: Char,
        withoutAlt: Char,
    ): Boolean = ctrlOrMeta || (alt && (typed == withoutAlt || unicodeAction(typed) == null))

    /**
     * Classifies a key event.
     *
     * Returns `null` for anything the keyboard does not own, which the service must pass on
     * rather than consume, or the app behind the keyboard would never receive it.
     *
     * [unicode] is `KeyEvent.getUnicodeChar()`; [shift] is that event's shift state, since a
     * shifted letter still types a pinyin letter. [detailOpen] is whether the Candidate detail
     * bubble is open, and [wordMenuOpen] whether a Sentence candidate's word menu is; they only
     * change what Back and Esc mean. [composing] is whether any pinyin is being composed, and
     * [modified] whether Ctrl, Alt or Meta is held.
     */
    fun route(
        keyCode: Int,
        unicode: Char = 0.toChar(),
        shift: Boolean = false,
        detailOpen: Boolean = false,
        wordMenuOpen: Boolean = false,
        composing: Boolean = false,
        modified: Boolean = false,
    ): Outcome? =
        when {
            // Shortcuts are the app's, composing or not: Ctrl+arrow by word, Ctrl+Space, Ctrl+A.
            modified -> null
            wordMenuOpen && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) -> Outcome.CloseWordMenu
            detailOpen && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) -> Outcome.CloseDetail
            // With no composition there are no candidates to move through or pinyin to cancel,
            // so the cursor keys (Shift selects with them) and Esc belong to the field.
            !composing && !detailOpen && !wordMenuOpen && keyCode in IDLE_PASS_THROUGH -> null
            else -> routeComposing(keyCode, unicode, shift)
        }

    private fun routeComposing(
        keyCode: Int,
        unicode: Char,
        shift: Boolean,
    ): Outcome? =
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> Outcome.Act(KeyAction.Space)
            KeyEvent.KEYCODE_DEL -> Outcome.Act(KeyAction.Backspace)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Outcome.Enter
            KeyEvent.KEYCODE_ESCAPE -> Outcome.Cancel
            KeyEvent.KEYCODE_DPAD_LEFT -> Outcome.Move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> Outcome.Move(1)
            KeyEvent.KEYCODE_DPAD_UP -> Outcome.MoveByPage(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> Outcome.MoveByPage(1)
            else -> unicodeAction(unicode)
        }

    /**
     * Maps a printable character onto a key action.
     *
     * The apostrophe is part of pinyin, so `xi'an` is 西安 and not `xian`. Digits are routed
     * as digits rather than as letters: whether one is a tone number is a decision for the
     * session, which knows whether a composition is active.
     */
    private fun unicodeAction(unicode: Char): Outcome? =
        when {
            unicode == '\'' -> Outcome.Act(KeyAction.Letter('\''))
            unicode in '0'..'9' -> Outcome.Act(KeyAction.Digit(unicode - '0'))
            unicode in 'a'..'z' -> Outcome.Act(KeyAction.Letter(unicode))
            // Shift is only case: a capital composes like its lower-case letter, as it does from
            // the on-screen keyboard, so the key carries the lower-case letter.
            unicode in 'A'..'Z' -> Outcome.Act(KeyAction.Letter(unicode.lowercaseChar()))
            else -> null
        }

    /**
     * Whether Enter should perform the field's declared action rather than send a key event.
     *
     * A search box wants `IME_ACTION_SEARCH`, not a newline, and `imeOptions` is the only
     * place that says which. `IME_ACTION_NONE` and `IME_ACTION_UNSPECIFIED` both mean the
     * field has no opinion, so a raw Enter is sent.
     *
     * `IME_FLAG_NO_ENTER_ACTION` overrides the action: `TextView` sets it on every multiline
     * field to mean "Enter is a newline here", even though the field still reports an action
     * (usually NEXT) for its action button. Honouring that action would move focus instead of
     * typing a line break in a chat or notes app.
     */
    fun usesEditorAction(imeOptions: Int?): Boolean {
        val options = imeOptions ?: return false
        if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return false
        val action = options and EditorInfo.IME_MASK_ACTION
        return action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
    }

    /** The editor action to perform, or null when the field declares none. */
    fun editorAction(imeOptions: Int?): Int? = imeOptions?.let { it and EditorInfo.IME_MASK_ACTION }.takeIf { usesEditorAction(imeOptions) }

    /** What the Enter key says. */
    sealed interface EnterLabel {
        /** The return arrow, for an Enter key that does nothing special: a plain line break. */
        data object Return : EnterLabel

        /** The name of the field's standard action. */
        data class Action(
            @StringRes val word: Int,
        ) : EnterLabel

        /** The field's own name for its action. */
        data class Custom(
            val text: String,
        ) : EnterLabel
    }

    /**
     * What the Enter key says, so the learner can tell what it will do.
     *
     * A field's own [actionLabel] wins when the key performs the field's action; otherwise the
     * standard action's name. A field with no action, or one flagged `IME_FLAG_NO_ENTER_ACTION`
     * (where Enter types a newline, see [usesEditorAction]), keeps the plain return arrow.
     */
    fun enterLabel(
        imeOptions: Int?,
        actionLabel: CharSequence? = null,
    ): EnterLabel {
        if (!usesEditorAction(imeOptions)) return EnterLabel.Return
        actionLabel?.toString()?.takeIf { it.isNotBlank() }?.let { return EnterLabel.Custom(it) }
        return when (editorAction(imeOptions)) {
            EditorInfo.IME_ACTION_SEARCH -> EnterLabel.Action(R.string.enter_search)
            EditorInfo.IME_ACTION_SEND -> EnterLabel.Action(R.string.enter_send)
            EditorInfo.IME_ACTION_GO -> EnterLabel.Action(R.string.enter_go)
            EditorInfo.IME_ACTION_NEXT -> EnterLabel.Action(R.string.enter_next)
            EditorInfo.IME_ACTION_DONE -> EnterLabel.Action(R.string.enter_done)
            EditorInfo.IME_ACTION_PREVIOUS -> EnterLabel.Action(R.string.enter_previous)
            else -> EnterLabel.Return
        }
    }
}
