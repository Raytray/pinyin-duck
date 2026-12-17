package dev.pinyinduck.android.ui

import dev.pinyinduck.android.ime.KeyRouting

/** The keyboard layers: letters, numbers (?123), ASCII symbols (?#+=) and Chinese punctuation. */
enum class KeyLayout { LETTERS, NUMBERS, SYMBOLS, PUNCTUATION }

/** What a key does when tapped. */
sealed interface KeyAction {
    /** A pinyin letter, which starts or extends a composition. */
    data class Letter(
        val value: Char,
    ) : KeyAction

    /** A digit: a tone number while composing, plain text otherwise. */
    data class Digit(
        val value: Int,
    ) : KeyAction

    /** Punctuation and other non-pinyin text. */
    data class Symbol(
        val value: String,
    ) : KeyAction

    data object Backspace : KeyAction

    data object Space : KeyAction

    data object Enter : KeyAction

    data object Shift : KeyAction

    /**
     * Jump to a named layer.
     *
     * Explicit rather than a single "next layer" toggle, because the switch keys sit in two
     * places: the bottom row walks LETTERS → NUMBERS → SYMBOLS while the row above offers a
     * direct hop back to letters.
     */
    data class SwitchTo(
        val layout: KeyLayout,
    ) : KeyAction

    data object ToggleScript : KeyAction

    /** Switch between Chinese (pinyin) and English (plain Latin) typing (#101). */
    data object ToggleEnglish : KeyAction

    data object ToggleExpanded : KeyAction

    data object Clear : KeyAction
}

/** How a key is drawn, which is the only difference between a letter and an Enter key. */
enum class KeyStyle { NORMAL, SPECIAL, ACCENT }

/**
 * One key.
 *
 * [width] is in units of a normal key, so a row of letters sums to about the same as a row
 * that has to hold a shift key and a backspace key.
 */
data class KeySpec(
    val action: KeyAction,
    val label: String,
    val style: KeyStyle = KeyStyle.NORMAL,
    val width: Float = 1f,
    /** What a screen reader says when the label alone is no help, such as a tone mark. */
    val description: String? = null,
)

/**
 * The tone keys shown above the letters while composing (#95): the marks for tones 1 to 5, each
 * entering that tone number. Tones used to mean three taps (?123, the digit, ABC); here the
 * marks are one tap away and teach what the numbers stand for.
 */
val toneRow: List<KeySpec> =
    listOf("ˉ", "ˊ", "ˇ", "ˋ", "·").mapIndexed { index, mark ->
        KeySpec(KeyAction.Digit(index + 1), mark, description = "Tone ${index + 1}")
    }

/**
 * Whether [toneRow] is shown. Only on the letter page and only while pinyin is composing: with
 * nothing typed there is no syllable to put a tone on, a direct field never composes, and
 * English mode types the digits as plain text. The Expanded list has the match count to fit
 * beside the pinyin, so the keys wait until it is closed.
 */
fun showsToneRow(
    layout: KeyLayout,
    composing: Boolean,
    direct: Boolean,
    english: Boolean,
    expanded: Boolean = false,
): Boolean = layout == KeyLayout.LETTERS && composing && !direct && !english && !expanded

/** What the space bar says in each mode, so the mode is always visible (#101). */
const val CHINESE_SPACE_LABEL = "中文"
const val ENGLISH_SPACE_LABEL = "English"

private fun lettersOf(
    row: String,
    shift: Boolean,
): List<KeySpec> =
    row.map { char ->
        // The session lowercases a letter as it composes it, so an upper-case letter is safe to
        // pass straight through.
        val letter = if (shift) char.uppercaseChar() else char
        KeySpec(KeyAction.Letter(letter), letter.toString())
    }

private fun symbolsOf(row: String): List<KeySpec> = row.map { KeySpec(KeyAction.Symbol(it.toString()), it.toString()) }

private fun marksOf(vararg marks: String): List<KeySpec> = marks.map { KeySpec(KeyAction.Symbol(it), it) }

private fun switchTo(
    layout: KeyLayout,
    label: String,
    width: Float = 1f,
) = KeySpec(KeyAction.SwitchTo(layout), label, KeyStyle.SPECIAL, width)

private val backspaceKey = KeySpec(KeyAction.Backspace, "⌫", KeyStyle.SPECIAL, 1.5f)

/**
 * The bottom row every layer shares: a switch key, a comma, space, a full stop and Enter.
 *
 * An [extra] switch key after the full stop takes one unit from the space bar, so the row
 * keeps its width.
 */
private fun bottomRow(
    switch: KeySpec,
    comma: String,
    period: String,
    extra: KeySpec? = null,
    spaceLabel: String = "space",
    enterLabel: String = KeyRouting.PLAIN_ENTER_LABEL,
): List<KeySpec> {
    // A word on the Enter key needs more room than ↵, taken from the space bar.
    val enterWidth = if (enterLabel == KeyRouting.PLAIN_ENTER_LABEL) 1f else 1.5f
    return listOf(switch) +
        marksOf(comma) +
        KeySpec(KeyAction.Space, spaceLabel, KeyStyle.NORMAL, (if (extra == null) 4f else 3f) + 1f - enterWidth) +
        marksOf(period) +
        listOfNotNull(extra) +
        KeySpec(KeyAction.Enter, enterLabel, KeyStyle.ACCENT, enterWidth)
}

private fun digitsOf(row: String): List<KeySpec> = row.map { char -> KeySpec(KeyAction.Digit(char - '0'), char.toString()) }

/**
 * Builds the rows for a layer.
 *
 * Held as data rather than as nested layouts so the whole keyboard surface is one value
 * that the UI walks, which keeps adding a key a one-line change.
 */
fun keyRows(
    layout: KeyLayout,
    shift: Boolean,
    direct: Boolean = false,
    english: Boolean = false,
    enterLabel: String = KeyRouting.PLAIN_ENTER_LABEL,
): List<List<KeySpec>> =
    when (layout) {
        KeyLayout.LETTERS ->
            listOf(
                lettersOf("qwertyuiop", shift),
                lettersOf("asdfghjkl", shift),
                listOf(KeySpec(KeyAction.Shift, "⇧", KeyStyle.SPECIAL, 1.5f)) + lettersOf("zxcvbnm", shift) + backspaceKey,
                // Two hops to the symbol layer, because the number layer is in the way.
                // Email, URL and password fields take ASCII: a full-width full stop would break an
                // address, and there is no pinyin to punctuate. Otherwise the Chinese marks live
                // here, with the rest one page away on ？！ (ASCII is on ?123 and ?#+=).
                // English mode (#101) is ASCII too, and the space bar names the mode.
                if (direct) {
                    bottomRow(switchTo(KeyLayout.NUMBERS, "?123"), ",", ".", enterLabel = enterLabel)
                } else if (english) {
                    bottomRow(switchTo(KeyLayout.NUMBERS, "?123"), ",", ".", spaceLabel = ENGLISH_SPACE_LABEL, enterLabel = enterLabel)
                } else {
                    bottomRow(
                        switchTo(KeyLayout.NUMBERS, "?123"),
                        "，",
                        "。",
                        switchTo(KeyLayout.PUNCTUATION, "？！"),
                        CHINESE_SPACE_LABEL,
                        enterLabel,
                    )
                },
            )

        KeyLayout.NUMBERS ->
            listOf(
                digitsOf("1234567890"),
                symbolsOf("@#\$%&*-+()"),
                listOf(switchTo(KeyLayout.LETTERS, "ABC", 1.5f)) + marksOf("!", "?", "'", "\"") + backspaceKey,
                bottomRow(switchTo(KeyLayout.SYMBOLS, "?#+="), ",", ".", enterLabel = enterLabel),
            )

        KeyLayout.SYMBOLS ->
            listOf(
                symbolsOf("~`|\\^;:"),
                symbolsOf("_+=<>€£¥·"),
                listOf(switchTo(KeyLayout.NUMBERS, "123", 1.5f)) + marksOf("(", ")", "[", "]") + backspaceKey,
                bottomRow(switchTo(KeyLayout.LETTERS, "ABC"), ",", ".", enterLabel = enterLabel),
            )

        KeyLayout.PUNCTUATION ->
            listOf(
                symbolsOf("？！、：；“”‘’·"),
                marksOf("《", "》", "（", "）", "【", "】", "……", "——"),
                listOf(switchTo(KeyLayout.LETTERS, "ABC", 1.5f)) + marksOf("「", "」") + backspaceKey,
                bottomRow(switchTo(KeyLayout.NUMBERS, "?123"), "，", "。", enterLabel = enterLabel),
            )
    }
