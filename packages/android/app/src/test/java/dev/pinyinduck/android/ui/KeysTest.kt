package dev.pinyinduck.android.ui

import dev.pinyinduck.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Key layout construction.
 *
 * The layouts are data rather than nested views, so these assertions pin the properties the
 * UI depends on: a way back to letters from every layer, the keys a keyboard must always
 * offer, and shift that only ever changes a letter's case without moving it.
 */
class KeysTest {
    private fun actions(
        layout: KeyLayout,
        shift: Boolean = false,
    ): List<KeyAction> = keyRows(layout, shift).flatten().map { it.action }

    @Test
    fun theNumberLayerOffersAWayBackToLetters() {
        // Getting stranded on the numbers or symbols page would be unrecoverable.
        for (layout in listOf(KeyLayout.NUMBERS, KeyLayout.SYMBOLS)) {
            assertTrue(
                "$layout has no key back to letters",
                actions(layout).any { it is KeyAction.SwitchTo && it.layout == KeyLayout.LETTERS },
            )
        }
    }

    @Test
    fun everyLayerOffersSpaceEnterAndBackspace() {
        for (layout in KeyLayout.entries) {
            val actions = actions(layout)
            assertTrue("$layout is missing space", actions.any { it is KeyAction.Space })
            assertTrue("$layout is missing enter", actions.any { it is KeyAction.Enter })
            assertTrue("$layout is missing backspace", actions.any { it is KeyAction.Backspace })
        }
    }

    @Test
    fun everyLayerIsReachableFromEveryOtherLayer() {
        // The layer switch keys are direct hops, so reachability is transitive closure rather
        // than a single hop. A user must never be stranded on a layer with no way onward.
        fun reachable(from: KeyLayout): Set<KeyLayout> {
            val seen = mutableSetOf(from)
            var changed = true
            while (changed) {
                changed = false
                for (layer in seen.toList()) {
                    for (action in actions(layer)) {
                        if (action is KeyAction.SwitchTo && seen.add(action.layout)) changed = true
                    }
                }
            }
            return seen
        }

        for (from in KeyLayout.entries) {
            assertEquals("every layer should be reachable from $from", KeyLayout.entries.toSet(), reachable(from))
        }
    }

    @Test
    fun everyPrintableAsciiSymbolIsReachableOnTheTypedLayers() {
        // URLs, dates and code need / { } and the rest; a gap means a character that cannot be
        // typed at all (#94). Letters and digits have their own layers, so only symbols are checked.
        val typed =
            listOf(KeyLayout.LETTERS, KeyLayout.NUMBERS, KeyLayout.SYMBOLS)
                .flatMap { actions(it) }
                .filterIsInstance<KeyAction.Symbol>()
                .map { it.value }
                .toSet()
        val symbols = ('!'..'~').filterNot { it.isLetterOrDigit() }.map { it.toString() }

        assertEquals("ASCII symbols with no key", emptyList<String>(), symbols.filterNot { it in typed })
    }

    @Test
    fun noSymbolIsOnMoreThanOneOfTheNumberAndSymbolPages() {
        // The bottom row's comma and full stop repeat on every page by design; anything else
        // twice wastes a slot that another symbol needs (#94).
        val onPages =
            listOf(KeyLayout.NUMBERS, KeyLayout.SYMBOLS).flatMap { layout ->
                keyRows(layout, shift = false)
                    .dropLast(1)
                    .flatten()
                    .map { it.action }
                    .filterIsInstance<KeyAction.Symbol>()
                    .map { it.value }
            }

        val duplicated =
            onPages
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys
                .toList()

        assertEquals("duplicated symbols", emptyList<String>(), duplicated)
    }

    @Test
    fun theSymbolPageFirstRowIsAsFullAsTheOthers() {
        val widths = keyRows(KeyLayout.SYMBOLS, shift = false).take(2).map { row -> row.size }

        assertTrue("first row has ${widths[0]} keys against ${widths[1]}", widths[0] >= widths[1])
    }

    @Test
    fun theToneRowEntersTonesOneToFiveInOrder() {
        assertEquals(listOf(1, 2, 3, 4, 5), toneRow.map { (it.action as KeyAction.Digit).value })
        assertEquals(listOf("ˉ", "ˊ", "ˇ", "ˋ", "·"), toneRow.map { it.label })
        assertTrue("every tone key needs a spoken name", toneRow.all { it.description != null })
    }

    @Test
    fun theToneRowShowsOnlyWhileComposingPinyinOnTheLetterPage() {
        fun shown(
            layout: KeyLayout = KeyLayout.LETTERS,
            composing: Boolean = true,
            direct: Boolean = false,
            english: Boolean = false,
            expanded: Boolean = false,
        ) = showsToneRow(layout, composing, direct, english, expanded)

        assertTrue(shown())
        assertFalse("nothing to put a tone on", shown(composing = false))
        assertFalse("the digits are on the number page", shown(layout = KeyLayout.NUMBERS))
        assertFalse("English mode types Latin", shown(english = true))
        assertFalse("a direct field never composes", shown(direct = true))
        assertFalse("the Expanded list needs the room", shown(expanded = true))
    }

    @Test
    fun shiftChangesTheCaseOfALetterWithoutMovingIt() {
        val lower = actions(KeyLayout.LETTERS, shift = false).filterIsInstance<KeyAction.Letter>()
        val upper = actions(KeyLayout.LETTERS, shift = true).filterIsInstance<KeyAction.Letter>()

        assertTrue("expected letters in the layout", lower.isNotEmpty())
        assertEquals("shift must not add or remove keys", lower.size, upper.size)
        assertTrue("shifted letters must be upper case", upper.all { it.value.isUpperCase() })
        // Order has to survive a shift, or a shifted tap would commit the wrong syllable.
        assertEquals(lower.map { it.value.lowercaseChar() }, upper.map { it.value.lowercaseChar() })
    }

    @Test
    fun shiftNeverAffectsDigitsOrSymbols() {
        for (layout in listOf(KeyLayout.NUMBERS, KeyLayout.SYMBOLS)) {
            assertEquals(actions(layout, shift = false), actions(layout, shift = true))
        }
    }

    @Test
    fun digitsAreTypedAsDigitsRatherThanLetters() {
        val digits = actions(KeyLayout.NUMBERS).filterIsInstance<KeyAction.Digit>()
        // Reading order, which is how the keys are laid out: 1 through 0, not 0 through 9.
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0), digits.map { it.value })
    }

    @Test
    fun everyRowIsNonEmpty() {
        for (layout in KeyLayout.entries) {
            keyRows(layout, shift = false).forEachIndexed { index, row ->
                assertTrue("$layout row $index is empty", row.isNotEmpty())
            }
        }
    }

    @Test
    fun theBottomRowAlwaysCarriesTheCoreKeys() {
        // The last row is what a thumb rests on, so these four are pinned to it rather than
        // allowed to move around between layers.
        for (layout in KeyLayout.entries) {
            val bottom = keyRows(layout, shift = false).last().map { it.action }
            assertTrue("$layout bottom row lost space", bottom.any { it is KeyAction.Space })
            assertTrue("$layout bottom row lost enter", bottom.any { it is KeyAction.Enter })
        }
    }

    private fun symbols(layout: KeyLayout): List<String> = actions(layout).filterIsInstance<KeyAction.Symbol>().map { it.value }

    @Test
    fun theLetterPageTypesChineseCommaAndFullStop() {
        val symbols = symbols(KeyLayout.LETTERS)

        assertTrue("，" in symbols)
        assertTrue("。" in symbols)
        assertTrue("," !in symbols && "." !in symbols)
    }

    @Test
    fun theChinesePunctuationPageOffersTheCommonMarks() {
        val symbols = symbols(KeyLayout.PUNCTUATION)

        for (mark in listOf("？", "！", "、", "：", "；", "“", "”", "‘", "’", "《", "》", "（", "）", "……", "——", "「", "」", "·")) {
            assertTrue("missing $mark", mark in symbols)
        }
    }

    @Test
    fun asciiPunctuationStaysOnTheNumberPage() {
        val symbols = symbols(KeyLayout.NUMBERS)

        assertTrue("," in symbols && "." in symbols && "?" in symbols && "!" in symbols)
    }

    @Test
    fun theChinesePunctuationPageIsOpenedFromLettersAndLeftToLettersOrNumbers() {
        assertTrue(actions(KeyLayout.LETTERS).any { it is KeyAction.SwitchTo && it.layout == KeyLayout.PUNCTUATION })
        for (target in listOf(KeyLayout.LETTERS, KeyLayout.NUMBERS)) {
            assertTrue(
                "no key from the punctuation page to $target",
                actions(KeyLayout.PUNCTUATION).any { it is KeyAction.SwitchTo && it.layout == target },
            )
        }
    }

    @Test
    fun englishModeHasAsciiMarksAndNamesTheModeOnTheSpaceBar() {
        val english = keyRows(KeyLayout.LETTERS, shift = false, english = true).flatten()
        val chinese = keyRows(KeyLayout.LETTERS, shift = false).flatten()

        assertEquals(listOf(",", "."), english.map { it.action }.filterIsInstance<KeyAction.Symbol>().map { it.value })
        assertEquals(R.string.key_space_english, english.first { it.action is KeyAction.Space }.labelRes)
        assertEquals(R.string.key_space_chinese, chinese.first { it.action is KeyAction.Space }.labelRes)
    }

    @Test
    fun aDirectFieldKeepsAsciiCommaAndFullStopOnTheLetterPage() {
        val symbols = keyRows(KeyLayout.LETTERS, shift = false, direct = true).flatten().map { it.action }
        val values = symbols.filterIsInstance<KeyAction.Symbol>().map { it.value }

        assertEquals(listOf(",", "."), values)
    }
}
