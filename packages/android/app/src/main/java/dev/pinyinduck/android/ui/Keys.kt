package dev.pinyinduck.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dev.pinyinduck.android.R
import dev.pinyinduck.android.ime.KeyRouting.EnterLabel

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
@Immutable
data class KeySpec(
    val action: KeyAction,
    /** What is drawn on the key, when that is not a word or an [icon]. */
    val label: String = "",
    val style: KeyStyle = KeyStyle.NORMAL,
    val width: Float = 1f,
    /** The word drawn on the key, in place of [label]. */
    @StringRes val labelRes: Int? = null,
    /** The symbol drawn on the key, in place of [label]. */
    @DrawableRes val icon: Int? = null,
    /**
     * What a screen reader says when what is drawn is no help, as with an [icon] or a tone mark.
     * A format argument in it takes the key's digit.
     */
    @StringRes val description: Int? = null,
    /** What holding the key offers (#159): one is typed at once, several are chosen from. */
    val alternates: List<KeySpec> = emptyList(),
)

/**
 * The tone keys shown above the letters while composing (#95): the marks for tones 1 to 5, each
 * entering that tone number. Tones used to mean three taps (?123, the digit, ABC); here the
 * marks are one tap away and teach what the numbers stand for.
 */
val toneRow: List<KeySpec> =
    listOf("ˉ", "ˊ", "ˇ", "ˋ", "·").mapIndexed { index, mark ->
        KeySpec(KeyAction.Digit(index + 1), mark, description = R.string.cd_tone)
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

private fun lettersOf(
    row: String,
    shift: Boolean,
    /** What each key types when held, in order along the row. */
    held: String = "",
): List<KeySpec> =
    row.mapIndexed { index, char ->
        // The session lowercases a letter as it composes it, so an upper-case letter is safe to
        // pass straight through.
        val letter = if (shift) char.uppercaseChar() else char
        KeySpec(
            KeyAction.Letter(letter),
            letter.toString(),
            alternates = symbolsOf(held.drop(index).take(1)),
        )
    }

private fun symbolsOf(row: String): List<KeySpec> = row.map { KeySpec(KeyAction.Symbol(it.toString()), it.toString()) }

private fun marksOf(vararg marks: String): List<KeySpec> = marks.map { KeySpec(KeyAction.Symbol(it), it) }

/** A comma or full stop, with the marks that holding it offers. */
private fun markWithAlternates(mark: String): KeySpec {
    val alternates =
        when (mark) {
            "，" -> arrayOf("、", "；", "：")
            "。" -> arrayOf("“", "”", "《", "》", "……")
            "," -> arrayOf(";", ":", "'")
            else -> arrayOf("\"", "(", ")", "-")
        }
    return KeySpec(KeyAction.Symbol(mark), mark, alternates = marksOf(*alternates))
}

private fun switchTo(
    layout: KeyLayout,
    label: String,
    width: Float = 1f,
) = KeySpec(KeyAction.SwitchTo(layout), label, KeyStyle.SPECIAL, width)

private val backspaceKey =
    KeySpec(
        KeyAction.Backspace,
        style = KeyStyle.SPECIAL,
        width = 1.5f,
        icon = R.drawable.ic_backspace,
        description = R.string.key_backspace,
    )

private val shiftKey =
    KeySpec(KeyAction.Shift, style = KeyStyle.SPECIAL, width = 1.5f, icon = R.drawable.ic_shift, description = R.string.key_shift)

/** The Enter key, drawn as what the field's action makes it. */
private fun enterKey(enter: EnterLabel): KeySpec =
    when (enter) {
        EnterLabel.Return ->
            KeySpec(
                KeyAction.Enter,
                style = KeyStyle.ACCENT,
                icon = R.drawable.ic_keyboard_return,
                description = R.string.key_enter,
            )
        // A word needs more room than the arrow, taken from the space bar.
        is EnterLabel.Action -> KeySpec(KeyAction.Enter, style = KeyStyle.ACCENT, width = 1.5f, labelRes = enter.word)
        is EnterLabel.Custom -> KeySpec(KeyAction.Enter, enter.text, KeyStyle.ACCENT, 1.5f)
    }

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
    @StringRes spaceLabel: Int = R.string.key_space,
    enter: EnterLabel = EnterLabel.Return,
): List<KeySpec> {
    val enterKey = enterKey(enter)
    return listOf(switch) +
        markWithAlternates(comma) +
        KeySpec(KeyAction.Space, width = (if (extra == null) 4f else 3f) + 1f - enterKey.width, labelRes = spaceLabel) +
        markWithAlternates(period) +
        listOfNotNull(extra) +
        enterKey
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
    enter: EnterLabel = EnterLabel.Return,
    /** Whether the letters have a row of digits above them, which the settings can add (#159). */
    numberRow: Boolean = false,
): List<List<KeySpec>> =
    when (layout) {
        KeyLayout.LETTERS ->
            listOfNotNull(
                // The same keys as on ?123, so while composing 1 to 5 are tone numbers.
                digitsOf("1234567890").takeIf { numberRow },
                lettersOf("qwertyuiop", shift, held = "1234567890"),
                lettersOf("asdfghjkl", shift),
                listOf(shiftKey) + lettersOf("zxcvbnm", shift) + backspaceKey,
                // Two hops to the symbol layer, because the number layer is in the way.
                // Email, URL and password fields take ASCII: a full-width full stop would break an
                // address, and there is no pinyin to punctuate. Otherwise the Chinese marks live
                // here, with the rest one page away on ？！ (ASCII is on ?123 and ?#+=).
                // English mode (#101) is ASCII too, and the space bar names the mode.
                if (direct) {
                    bottomRow(switchTo(KeyLayout.NUMBERS, "?123"), ",", ".", enter = enter)
                } else if (english) {
                    bottomRow(switchTo(KeyLayout.NUMBERS, "?123"), ",", ".", spaceLabel = R.string.key_space_english, enter = enter)
                } else {
                    bottomRow(
                        switchTo(KeyLayout.NUMBERS, "?123"),
                        "，",
                        "。",
                        switchTo(KeyLayout.PUNCTUATION, "？！"),
                        R.string.key_space_chinese,
                        enter,
                    )
                },
            )

        KeyLayout.NUMBERS ->
            listOf(
                digitsOf("1234567890"),
                symbolsOf("@#\$%&*-/()"),
                listOf(switchTo(KeyLayout.LETTERS, "ABC", 1.5f)) + marksOf("!", "?", "'", "\"") + backspaceKey,
                bottomRow(switchTo(KeyLayout.SYMBOLS, "?#+="), ",", ".", enter = enter),
            )

        KeyLayout.SYMBOLS ->
            listOf(
                symbolsOf("~`|\\^;:…{}"),
                symbolsOf("_+=<>€£¥·"),
                listOf(switchTo(KeyLayout.NUMBERS, "123", 1.5f)) + marksOf("[", "]") + backspaceKey,
                bottomRow(switchTo(KeyLayout.LETTERS, "ABC"), ",", ".", enter = enter),
            )

        KeyLayout.PUNCTUATION ->
            listOf(
                symbolsOf("？！、：；“”‘’·"),
                marksOf("《", "》", "（", "）", "【", "】", "……", "——"),
                listOf(switchTo(KeyLayout.LETTERS, "ABC", 1.5f)) + marksOf("「", "」") + backspaceKey,
                bottomRow(switchTo(KeyLayout.NUMBERS, "?123"), "，", "。", enter = enter),
            )
    }
