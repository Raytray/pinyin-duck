package dev.pinyinduck.android.ime

import dev.pinyinduck.android.engine.ScriptType
import dev.pinyinduck.android.engine.SearchOptions
import dev.pinyinduck.android.engine.TestDictionary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

/**
 * The composition rules, exercised against a fake editor.
 *
 * Every assertion is on the *editor's* text, not just the session's buffer, because the
 * keyboard writes pinyin into the field as it is typed and then replaces it. Buffer and
 * editor drifting apart is the failure that produces the classic "the cursor ate my
 * character" bug, and it is invisible if a test only inspects the session's own state.
 */
class PinyinDuckSessionTest {
    /**
     * A stand-in editor that models the composing region separately from committed text.
     *
     * The real editor keeps the two apart: `setComposingText` sets the underlined,
     * in-progress region, and `commitText` finalises it. A fake that only has one buffer
     * cannot tell the difference between "the pinyin is being composed" and "the pinyin
     * has been committed as text", which is the distinction the whole change turns on.
     */
    private class FakeEditor : TextSink {
        internal val committed = StringBuilder()
        internal var composing = ""
        var enterCount = 0

        /** What the user actually sees: committed text followed by the composing region. */
        val text: String get() = committed.toString() + composing

        override fun textBeforeCursor(length: Int): CharSequence? = if (silent) null else text.takeLast(length)

        /** An editor that cannot report its text. */
        var silent = false

        override fun setComposingText(text: String) {
            composing = text
        }

        override fun commitText(text: String) {
            // Committing finalises any composing region and appends the new text.
            committed.append(text)
            composing = ""
        }

        /** The committed text the user has selected, as `InputConnection` would report it. */
        var selection = ""

        override fun sendBackspace() {
            // What a `KEYCODE_DEL` does in a real editor: the selection if there is one,
            // otherwise a single character behind the cursor.
            if (selection.isNotEmpty()) {
                committed.setLength(committed.length - selection.length)
                selection = ""
            } else {
                committed.setLength((committed.length - 1).coerceAtLeast(0))
            }
        }

        var finishCount = 0

        override fun finishComposingText() {
            finishCount++
            committed.append(composing)
            composing = ""
        }

        override fun sendEnter() {
            enterCount++
        }
    }

    /** An executor that holds what it is given until [run], so a test decides when a search lands. */
    private class Held : Executor {
        private val tasks = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }

        fun run() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }

    private val worker = Held()
    private val main = Held()

    /** A session whose searches run only when the test says so, as on the keyboard's own thread. */
    private val background by lazy {
        PinyinDuckSession(sink = editor, threads = SearchThreads(worker, main)).also {
            it.onDictionaryReady(TestDictionary.engine)
        }
    }

    /** Runs every search and delivers every result waiting. */
    private fun land() {
        worker.run()
        main.run()
    }

    private fun PinyinDuckSession.letters(text: String) = text.forEach { typeLetter(it) }

    private val editor = FakeEditor()
    private val session =
        PinyinDuckSession(sink = editor).also {
            // The dictionary arrives separately, the way the service delivers it once its
            // background load finishes. Handing it over here keeps every test below on the
            // same ready path the running keyboard is on.
            it.onDictionaryReady(TestDictionary.engine)
        }

    private fun type(text: String) = text.forEach { session.typeLetter(it) }

    @Test
    fun typedLettersAppearInTheEditorAndTheBuffer() {
        type("nihao")

        assertEquals("nihao", editor.text.toString())
        assertEquals("nihao", session.buffer)
        assertTrue(session.isComposing)
        assertTrue("expected candidates for nihao", session.hasCandidates)
    }

    @Test
    fun aLeadingCapitalComposesLikeAnyOtherLetter() {
        type("Nihao")

        assertEquals("nihao", session.buffer)
        assertTrue(session.isComposing)
        assertTrue("expected candidates for Nihao", session.hasCandidates)
        assertEquals("", editor.committed.toString())
    }

    @Test
    fun aCapitalMidWordComposesLikeAnyOtherLetter() {
        type("niHao")
        session.space()

        assertEquals("你好", editor.text.toString())
    }

    // A long-pressed digit (#159) goes to the session as a symbol, not as a tone number.
    @Test
    fun aLongPressedDigitCommitsTheHighlightedCandidateAndThenTypesTheDigit() {
        type("nihao")
        session.typePunctuation("1")

        assertEquals("你好1", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun spaceCommitsTheTopCandidate() {
        type("nihao")
        session.space()

        assertEquals("你好", editor.text.toString())
        assertFalse(session.isComposing)
    }

    @Test
    fun selectingAPartialMatchKeepsTheLeftoverPinyinBuffered() {
        type("nihao")
        // 你 sits below 你好 and consumes only "ni", leaving "hao" to finish the phrase.
        val ni = session.candidates.first { it.hanzi == "你" }
        session.selectCandidate(ni)

        assertEquals("你hao", editor.text.toString())
        assertEquals("hao", session.buffer)
        assertTrue(session.isComposing)

        session.space()
        assertEquals("你好", editor.text.toString())
        assertFalse(session.isComposing)
    }

    @Test
    fun theFirstWordOfALongerInputCanBePickedAndLeavesTheRestComposing() {
        // #137: only the first syllable's characters were offered beside the sentence.
        type("womenjintian")
        session.moveSelection(session.candidates.indexOfFirst { it.hanzi == "我们" })
        session.space()

        assertEquals("我们jintian", editor.text)
        assertEquals("jintian", session.buffer)
        assertTrue(session.isComposing)
    }

    @Test
    fun spaceCommitsAWholeSentenceCandidate() {
        // #30: a full sentence ranks first, and Space commits all of it.
        type("woxianghekafei")
        assertEquals("我想喝咖啡", session.candidates.first().hanzi)
        assertTrue(session.candidates.first().words != null)

        session.space()

        assertEquals("我想喝咖啡", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun aPartialSentenceCommitsWhatItCoversAndLeavesTheRestComposing() {
        // `qqq` cannot be built into a word, so the sentence stops short of it (#30).
        type("woxianghekafeiqqq")
        val partial = session.candidates.first()
        assertEquals("我想喝咖啡", partial.hanzi)
        assertTrue(partial.words != null)
        assertEquals("qqq", partial.remainingPinyin)

        session.space()

        assertEquals("我想喝咖啡qqq", editor.text)
        assertEquals("qqq", session.buffer)
    }

    // --- the word menu: Fixed words and commit-through (#37, #47) --------------------

    @Test
    fun aWordOfTheSentenceCanBeSwappedForAnAlternativeOnItsSpan() {
        type("woxianghekafei")
        val drink = session.candidates.first().words!![2]
        assertEquals("喝", drink.hanzi)

        val alternatives = session.wordAlternatives(0, 2)
        assertTrue("和 is not among ${alternatives.map { it.hanzi }}", alternatives.any { it.hanzi == "和" })
        session.fixWord(alternatives.first { it.hanzi == "和" })

        val edited = session.candidates.first()
        assertEquals("我想和咖啡", edited.hanzi)
        assertEquals(0, session.selectedIndex)
        assertEquals(listOf("和"), session.fixedWords.map { it.simplified })
        assertEquals("the composition is untouched", "woxianghekafei", editor.text)
    }

    @Test
    fun swappingAFixedWordAgainReplacesIt() {
        type("woxianghekafei")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "喝" })

        assertEquals("我想喝咖啡", session.candidates.first().hanzi)
        assertEquals(listOf("喝"), session.fixedWords.map { it.simplified })
    }

    @Test
    fun anEditedSentenceCommitsWithSpaceAndDropsItsFixedWords() {
        type("woxianghekafei")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        session.space()

        assertEquals("我想和咖啡", editor.text)
        assertEquals(emptyList<Any>(), session.fixedWords)
    }

    @Test
    fun fixedWordsLastWhileTheLearnerTypesOn() {
        type("woxianghe")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        type("kafei")

        assertEquals("我想和咖啡", session.candidates.first().hanzi)
        assertEquals(listOf("和"), session.fixedWords.map { it.simplified })
    }

    @Test
    fun aBackspaceIntoAFixedWordsSpanDropsIt() {
        type("woxianghekafei")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        repeat(5) { session.backspace() }
        assertEquals("woxianghe", session.buffer)
        assertEquals("a Backspace short of its span keeps it", listOf("和"), session.fixedWords.map { it.simplified })

        session.backspace()
        assertEquals(emptyList<Any>(), session.fixedWords)
        type("ekafei")
        assertEquals("我想喝咖啡", session.candidates.first().hanzi)
    }

    @Test
    fun cancellingTheCompositionDropsTheFixedWords() {
        type("woxianghekafei")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        session.cancelComposition()
        type("woxianghekafei")

        assertEquals("我想喝咖啡", session.candidates.first().hanzi)
    }

    @Test
    fun droppingTheFixedWordsKeepsTheCompositionAndRebuildsTheSentence() {
        type("woxianghekafei")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        session.dropFixedWords()

        assertEquals("woxianghekafei", session.buffer)
        assertEquals("我想喝咖啡", session.candidates.first().hanzi)
    }

    @Test
    fun committingThroughAWordCommitsUpToItAndLeavesTheRestComposing() {
        type("woxianghekafei")

        session.commitThrough(session.candidates[0], 1)

        assertEquals("我想", editor.committed.toString())
        assertEquals("hekafei", editor.composing)
        assertEquals("hekafei", session.buffer)
        assertTrue(session.hasCandidates)
    }

    @Test
    fun committingThroughAFixedWordCommitsItAndDropsTheFixedWords() {
        type("woxianghekafei")
        session.fixWord(session.wordAlternatives(0, 2).first { it.hanzi == "和" })

        session.commitThrough(session.candidates[0], 2)

        assertEquals("我想和", editor.committed.toString())
        assertEquals("kafei", session.buffer)
        assertEquals(emptyList<Any>(), session.fixedWords)
    }

    @Test
    fun committingThroughCarriesAToneDigitTypedAfterTheWord() {
        type("wo")
        session.typeDigit(3)
        type("xiang")
        session.typeDigit(3)
        type("he")

        session.commitThrough(session.candidates[0], 0)

        assertEquals("我", editor.committed.toString())
        assertEquals("xiang3he", session.buffer)
    }

    @Test
    fun aPartialSentenceCommitsThroughItsLastWordAndLeavesTheLeftover() {
        type("woxianghekafeiqqq")
        val words = session.candidates.first().words!!

        session.commitThrough(session.candidates[0], words.lastIndex)

        assertEquals("我想喝咖啡", editor.committed.toString())
        assertEquals("qqq", session.buffer)
    }

    @Test
    fun aWordCandidateHasNoWordsToSwapOrCommitThrough() {
        type("mao")

        assertEquals(emptyList<Any>(), session.wordAlternatives(0, 0))
        session.commitThrough(session.candidates[0], 0)

        assertEquals("mao", session.buffer)
        assertEquals("", editor.committed.toString())
    }

    @Test
    fun backspaceRemovesOneBufferedCharacter() {
        type("nih")
        session.backspace()

        assertEquals("ni", editor.text.toString())
        assertEquals("ni", session.buffer)
    }

    @Test
    fun backspaceClearsTheCompositionWithoutEatingEditorText() {
        type("n")
        session.backspace()

        assertEquals("", editor.text.toString())
        assertEquals("", session.buffer)
    }

    @Test
    fun backspaceWithNoCompositionDeletesBeforeTheCursor() {
        session.typeLetter('h')
        session.typeLetter('i')
        session.backspace()

        assertEquals("h", editor.text.toString())
    }

    @Test
    fun movingTheCursorOutOfTheCompositionLeavesThePinyinAsText() {
        editor.commitText("你好我")
        session.typeLetter('m')
        session.typeLetter('a')

        // The learner taps the start of the field: the cursor is at 0, the span still 3..5.
        session.onSelectionChanged(0, 0, 3, 5)

        assertEquals("你好我ma", editor.text)
        assertEquals(1, editor.finishCount)
        assertEquals("", session.buffer)
        assertTrue(session.candidates.isEmpty())

        // The next letter starts a new composition rather than extending the old one.
        session.typeLetter('n')
        assertEquals("n", session.buffer)
    }

    @Test
    fun theCursorSittingAtTheEndOfTheCompositionDoesNotEndIt() {
        // What the editor reports after our own setComposingText: cursor at the span's end.
        session.typeLetter('m')
        session.typeLetter('a')

        session.onSelectionChanged(2, 2, 0, 2)

        assertEquals("ma", session.buffer)
        assertEquals(0, editor.finishCount)
    }

    @Test
    fun selectingTextAcrossTheCompositionEndsIt() {
        // Only a caret at the end of the span is "still composing": a selection that merely
        // reaches the span's end has left it.
        session.typeLetter('m')
        session.typeLetter('a')

        session.onSelectionChanged(0, 2, 0, 2)

        assertEquals("", session.buffer)
        assertEquals(1, editor.finishCount)
    }

    @Test
    fun aStaleUpdateForAnEarlierSpanDoesNotEndTheComposition() {
        // Typed `n`, `i`, `h` quickly: a delayed report for the two-letter span arrives while
        // the buffer is already three letters long.
        session.typeLetter('n')
        session.typeLetter('i')
        session.typeLetter('h')

        session.onSelectionChanged(1, 1, 0, 2)

        assertEquals("nih", session.buffer)
        assertEquals(0, editor.finishCount)
    }

    @Test
    fun aSelectionChangeWithNothingComposingDoesNothing() {
        session.onSelectionChanged(0, 0, 3, 5)

        assertEquals(0, editor.finishCount)
    }

    @Test
    fun anUpdateWithNoComposingRegionDoesNotEndTheComposition() {
        // A stale report from before a chained commit, or any report with the region gone,
        // says nothing about where the cursor is relative to the current composition.
        session.typeLetter('m')
        session.typeLetter('a')

        session.onSelectionChanged(0, 0, -1, -1)

        assertEquals("ma", session.buffer)
        assertEquals(0, editor.finishCount)
    }

    @Test
    fun backspaceWithNoCompositionDeletesTheSelection() {
        // `deleteSurroundingText` leaves a selection alone and eats the text before it, so
        // the keyboard has to send a Backspace key press and let the editor decide.
        editor.commitText("你好我")
        editor.selection = "你好我"

        session.backspace()

        assertEquals("", editor.text.toString())
    }

    @Test
    fun spaceWithNothingComposingInsertsASpace() {
        // A digit starts no composition, so this is plain text followed by a space.
        session.typeDigit(4)
        session.space()

        assertEquals("4 ", editor.text.toString())
    }

    @Test
    fun unresolvableInputCommitsAsRawPinyin() {
        type("qqq")
        assertFalse("qqq should match nothing", session.hasCandidates)

        session.space()
        assertEquals("qqq", editor.text.toString())
        assertFalse(session.isComposing)
    }

    @Test
    fun cancellingRemovesThePinyinFromTheEditor() {
        type("nihao")
        session.cancelComposition()

        assertEquals("", editor.text.toString())
        assertEquals("", session.buffer)
    }

    @Test
    fun enterSendsThePlatformKeyEvenMidComposition() {
        // Space is what commits a candidate; Enter stays "done", as Android users expect.
        type("nihao")
        session.enter()

        assertEquals(1, editor.enterCount)
        assertTrue("the composition is left alone", session.isComposing)
    }

    @Test
    fun aDigitDuringCompositionIsAToneNumber() {
        type("shi")
        session.typeDigit(4)

        assertEquals("shi4", session.buffer)
        assertEquals("shi4", editor.text.toString())
        assertEquals("是", session.candidates.first().hanzi)
    }

    @Test
    fun aDigitWithNoCompositionIsOrdinaryText() {
        session.typeDigit(4)

        assertEquals("4", editor.text.toString())
        assertFalse(session.isComposing)
    }

    @Test
    fun switchingScriptKeepsTheComposition() {
        type("zhongguo")
        assertEquals("中国", session.candidates.first().hanzi)

        session.toggleScript()
        assertEquals(ScriptType.TRADITIONAL, session.script)
        assertEquals("中國", session.candidates.first().hanzi)
        assertEquals("zhongguo", session.buffer)

        session.space()
        assertEquals("中國", editor.text.toString())
    }

    @Test
    fun movingTheSelectionIsBoundedByTheCandidateList() {
        type("ta")
        session.moveSelection(1)
        assertEquals(1, session.selectedIndex)

        session.moveSelection(-1)
        assertEquals(0, session.selectedIndex)

        session.moveSelection(-5)
        assertEquals("selection stops at the first candidate", 0, session.selectedIndex)

        session.moveSelection(Int.MAX_VALUE)
        assertEquals(session.candidates.lastIndex, session.selectedIndex)
    }

    @Test
    fun highlightingMovesTheSelectionWithoutCommitting() {
        type("ta")

        session.highlight(session.candidates[5])
        assertEquals(5, session.selectedIndex)
        assertEquals("ta", session.buffer)

        session.highlight(session.candidates[0].copy(hanzi = "龘龘"))
        assertEquals("a candidate that is not offered is ignored", 5, session.selectedIndex)
    }

    @Test
    fun pagingMovesTheSelectionByAWholePage() {
        type("ta")
        session.moveSelectionByPage(1, pageSize = 5)
        assertEquals(5, session.selectedIndex)
    }

    @Test
    fun theSelectionIsResetWhenTheBufferChanges() {
        type("shi")
        session.moveSelection(3)
        assertEquals(3, session.selectedIndex)

        session.typeLetter('i')
        assertEquals("a new buffer restarts at the top candidate", 0, session.selectedIndex)
    }

    @Test
    fun aNonPinyinKeyWithNoCompositionInsertsItDirectly() {
        // Punctuation and digits must not start a composition they cannot contribute to.
        session.typeDigit(0)
        session.typeDigit(7)
        session.typeDigit(9)

        assertEquals("079", editor.text.toString())
        assertFalse(session.isComposing)
        assertEquals("", session.buffer)
    }

    @Test
    fun aDigitThatIsNotAToneNumberIsPlainTextEvenWhileComposing() {
        type("shi")
        // 0 is never a tone, so it cannot continue the pinyin. The composition ends and
        // the digit is inserted alongside the committed text.
        session.typeDigit(0)

        assertEquals("shi0", editor.text.toString())
        assertEquals("the composition must not absorb it", "", session.buffer)
    }

    @Test
    fun thePinyinIsHeldInTheComposingRegionNotCommitted() {
        // The whole point of the composing region: the editor is told the pinyin is in
        // progress, so it underlines it and leaves it alone. Committing it as plain text
        // would let autocorrect "fix" `nihao` into something else.
        type("nihao")

        assertEquals("nothing should be committed while composing", "", editor.committed.toString())
        assertEquals("nihao", editor.composing)
        assertEquals("nihao", editor.text.toString())
    }

    @Test
    fun committingFinalisesTheComposingRegion() {
        type("nihao")
        session.space()

        assertEquals("你好", editor.committed.toString())
        assertEquals("the composing region should be empty after committing", "", editor.composing)
    }

    @Test
    fun aFortyLetterSentenceIsTypedAndCommittedWhole() {
        // #162: the old limit of 20 committed the top candidate partway through.
        val sentence = "woxianghekafeinixianghechamawomenyiqiquba"
        assertTrue(sentence.length >= 40)

        type(sentence)
        assertEquals("", editor.committed.toString())
        assertEquals(sentence, session.buffer)

        session.space()

        assertEquals("", session.buffer)
        assertTrue("pinyin was left over: ${editor.text}", editor.text.none { it in 'a'..'z' })
    }

    @Test
    fun aLetterAtTheLimitIsIgnoredAndCommitsNothing() {
        repeat(PinyinDuckSession.MAX_BUFFER_LENGTH) { session.typeLetter('a') }
        val atLimit = session.buffer

        var ignored = 0
        session.onLimitReached = { ignored++ }

        session.typeLetter('b')
        session.typeLetter('\'')
        session.typeDigit(3)

        assertEquals(3, ignored)

        assertEquals(PinyinDuckSession.MAX_BUFFER_LENGTH, atLimit.length)
        assertEquals(atLimit, session.buffer)
        assertEquals(atLimit, editor.composing)
        assertEquals("", editor.committed.toString())
    }

    @Test
    fun aLongToneRunIsRefusedRatherThanGrowingTheBuffer() {
        type("shi")
        repeat(PinyinDuckSession.MAX_BUFFER_LENGTH + 5) { session.typeDigit(3) }

        assertEquals(
            PinyinDuckSession.MAX_BUFFER_LENGTH,
            session.buffer.length,
        )
    }

    // --- searching in the background (#165) -------------------------------------

    @Test
    fun aKeyPressDoesNotWaitForItsSearch() {
        background.letters("nihao")

        assertEquals("nihao", editor.composing)
        assertTrue(background.isSearching)
        assertTrue(background.candidates.isEmpty())

        land()

        assertFalse(background.isSearching)
        assertEquals("你好", background.candidates.first().hanzi)
        assertEquals(0, background.selectedIndex)
    }

    @Test
    fun aResultForAnOutdatedQueryIsDropped() {
        background.letters("ni")
        worker.run()
        // The result for `ni` is waiting to be delivered when the next letters are typed.
        background.letters("hao")
        var changes = 0
        background.onChange = { changes++ }

        main.run()

        assertEquals("an outdated result was applied", 0, changes)
        assertTrue(background.candidates.isEmpty())
        assertTrue(background.isSearching)

        land()

        assertEquals("你好", background.candidates.first().hanzi)
    }

    @Test
    fun resettingDropsTheSearchOnItsWay() {
        background.letters("ni")
        background.reset()

        land()

        assertFalse(background.isSearching)
        assertTrue(background.candidates.isEmpty())
    }

    @Test
    fun spaceWaitsForTheCurrentQueryRatherThanCommittingAStaleCandidate() {
        background.letters("ni")
        land()
        background.letters("hao")

        background.space()

        assertEquals("你好", editor.committed.toString())
        assertEquals("", background.buffer)
    }

    @Test
    fun punctuationWaitsForTheCurrentQuery() {
        background.letters("nihao")

        background.typePunctuation("。")

        assertEquals("你好。", editor.committed.toString())
    }

    @Test
    fun tappingACandidateStillOnScreenCommitsItAgainstTheCurrentQuery() {
        background.letters("ni")
        land()
        val ni = background.candidates.first { it.hanzi == "你" }
        background.letters("hao")

        background.selectCandidate(ni)

        assertEquals("你", editor.committed.toString())
        assertEquals("hao", editor.composing)
    }

    @Test
    fun tappingACandidateTheCurrentQueryNoLongerOffersDoesNothing() {
        background.letters("n")
        land()
        val shown = background.candidates
        background.letters("ihao")
        val current = TestDictionary.engine.search("nihao", SearchOptions(limit = PinyinDuckSession.FETCH_LIMIT))
        val offered = current.candidates.map { it.hanzi }
        val gone = shown.first { it.hanzi !in offered }

        background.selectCandidate(gone)

        assertEquals("", editor.committed.toString())
        assertEquals("nihao", background.buffer)
        assertEquals(0, background.selectedIndex)
    }

    @Test
    fun anArrowMovesThroughTheCurrentQuerysCandidates() {
        background.letters("ni")

        background.moveSelection(1)

        assertFalse(background.isSearching)
        assertEquals(1, background.selectedIndex)
    }

    @Test
    fun committingDropsTheOfferedListUntilTheLeftoverIsSearched() {
        background.letters("nihao")
        land()

        background.selectCandidate(background.candidates.first { it.hanzi == "你" })

        assertEquals("hao", background.buffer)
        assertTrue(background.candidates.isEmpty())
        land()
        assertEquals("好", background.candidates.first().hanzi)
    }

    @Test
    fun aWordMenuOpensAgainstTheCurrentSentence() {
        background.letters("woxianghekafei")

        land()
        val sentence = background.candidates.first()
        background.typeLetter('v')
        val at = background.indexOfCurrent(sentence)
        val alternatives = background.wordAlternatives(at, 0)

        assertFalse(background.isSearching)
        assertTrue(alternatives.isNotEmpty())
    }

    @Test
    fun switchingScriptWhileASearchIsOnItsWayKeepsTheResetItOwed() {
        background.letters("ni")
        land()
        background.moveSelection(2)
        background.typeLetter('h')
        assertEquals("the old list is shown from its start", 0, background.selectedIndex)

        background.toggleScript()
        land()

        assertEquals(0, background.selectedIndex)
        assertEquals("nih", background.buffer)
    }

    @Test
    fun switchingScriptOnItsOwnKeepsTheHighlight() {
        background.letters("ni")
        land()
        background.moveSelection(2)

        background.toggleScript()
        land()

        assertEquals(2, background.selectedIndex)
    }

    // --- the app changes the text under a composition ---------------------------

    /** Reports the editor as holding no composing region, with the cursor after its text. */
    private fun reportNoRegion() {
        val at = editor.text.length
        session.onSelectionChanged(at, at, -1, -1)
    }

    @Test
    fun aRegionTheAppRemovedEndsTheComposition() {
        type("nihao")
        editor.composing = ""

        reportNoRegion()
        type("n")

        assertEquals("n", editor.text)
        assertEquals("n", session.buffer)
    }

    @Test
    fun aRegionTheAppCutBackEndsTheComposition() {
        type("nihao")
        editor.composing = "ni"

        session.onSelectionChanged(2, 2, 0, 2)

        assertFalse(session.isComposing)
        assertEquals("ni", editor.committed.toString())
    }

    @Test
    fun aLateReportOfAnEarlierEditLeavesTheComposition() {
        type("nihao")

        // No region, a region from a letter ago, and one from before a Backspace.
        reportNoRegion()
        session.onSelectionChanged(4, 4, 0, 4)
        session.onSelectionChanged(5, 5, 0, 6)

        assertEquals("nihao", session.buffer)
    }

    @Test
    fun aFieldThatCapitalisesThePinyinKeepsTheComposition() {
        type("ni")
        editor.composing = "NI"

        reportNoRegion()

        assertEquals("ni", session.buffer)
    }

    @Test
    fun aFieldThatCutsThePinyinShortEndsTheComposition() {
        type("niha")
        // What a `TextView` with a length limit of 3 does: keeps what fits, drops the region.
        editor.composing = "nih"

        session.onSelectionChanged(3, 3, -1, -1)

        assertFalse(session.isComposing)
        assertEquals("nih", editor.committed.toString())
    }

    @Test
    fun anEditorThatCannotSayWhatItHoldsKeepsTheComposition() {
        type("nihao")
        editor.silent = true
        reportNoRegion()
        editor.silent = false
        editor.composing = ""

        // Empty text before a cursor that is not at the start says nothing either.
        session.onSelectionChanged(5, 5, -1, -1)

        assertEquals("nihao", session.buffer)
    }

    @Test
    fun cancellingWithNothingComposingDoesNothing() {
        session.typeDigit(4)
        session.cancelComposition()

        assertEquals("4", editor.text.toString())
    }

    @Test
    fun cancellingClearsAnyHighlight() {
        type("ta")
        session.moveSelection(5)
        session.cancelComposition()

        assertEquals(-1, session.selectedIndex)
        assertFalse(session.hasCandidates)
    }

    @Test
    fun movingTheSelectionWithNoCandidatesIsHarmless() {
        session.moveSelection(1)
        session.moveSelectionByPage(1, pageSize = 9)
        assertEquals(-1, session.selectedIndex)
    }

    @Test
    fun selectingACandidateThatIsNotOfferedDoesNothing() {
        type("nihao")
        val before = editor.text.toString()

        session.selectCandidate(session.candidates[0].copy(hanzi = "龘龘"))

        assertEquals(before, editor.text.toString())
        assertEquals("nihao", session.buffer)
    }

    @Test
    fun punctuationWithNothingComposingJustInsertsTheMark() {
        session.typeDigit(4)
        session.typePunctuation("。")

        assertEquals("4。", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun punctuationCommitsTheHighlightedCandidateThenTheMark() {
        type("nihao")
        session.typePunctuation("。")

        assertEquals("你好。", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun punctuationCommitsTheCandidateTheUserHighlighted() {
        type("nihao")
        session.moveSelection(session.candidates.indexOfFirst { it.hanzi == "你" })
        session.typePunctuation("，")

        // 你 covers only `ni`; the leftover `hao` is kept as text so no input is lost.
        assertEquals("你hao，", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun punctuationAfterPinyinWithNoCandidateKeepsTheRawLetters() {
        type("qqq")
        session.typePunctuation("？")

        assertEquals("qqq？", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun theScriptSetterWithNoChangeDoesNotRefresh() {
        type("nihao")
        var changes = 0
        session.onChange = { changes++ }

        session.script = session.script
        assertEquals(0, changes)

        session.script = session.script.toggled()
        assertEquals(1, changes)
    }

    @Test
    fun theCandidatesAreCappedAtTheScanBudget() {
        // `s` is the widest prefix in the corpus, so this is the query that would hit the
        // cap. The list is bounded but `total` still reports the true count.
        type("s")
        assertTrue(session.total > session.candidates.size)
        assertEquals(PinyinDuckSession.FETCH_LIMIT, session.candidates.size)
    }

    @Test
    fun aBroadSyllablePagesThroughManyCandidates() {
        type("ta")

        assertTrue("expected a large candidate list", session.total > 100)
        // Paging must not disturb the composition.
        session.moveSelectionByPage(1, pageSize = 9)
        assertEquals(9, session.selectedIndex)
        assertEquals("ta", session.buffer)
    }

    @Test
    fun resettingLeavesTheEditorAlone() {
        type("nihao")
        session.reset()

        assertEquals("", session.buffer)
        assertEquals("nihao", editor.text.toString())
    }

    // --- before the dictionary arrives ------------------------------------------------

    /**
     * A session with no dictionary yet.
     *
     * This is the state the keyboard is in for the whole window between `onCreate` and the
     * background load finishing, and it is the state the bug lived in: keys arriving in it
     * used to be dropped, because the session itself did not exist until the load was done.
     */
    private fun pending() = PinyinDuckSession(sink = editor)

    @Test
    fun lettersTypedBeforeTheDictionaryArrivesStillReachTheEditor() {
        val pending = pending()

        "ni".forEach { pending.typeLetter(it) }

        assertEquals("ni", editor.composing)
        assertEquals("ni", pending.buffer)
    }

    @Test
    fun nothingCanBeRankedBeforeTheDictionaryArrives() {
        val pending = pending()

        "nih".forEach { pending.typeLetter(it) }

        assertFalse(pending.hasCandidates)
        assertEquals(0, pending.total)
        assertEquals(-1, pending.selectedIndex)
    }

    @Test
    fun theDictionaryRanksWhateverWasTypedBeforeItArrived() {
        // The point of `onDictionaryReady`: the pinyin typed during the load is already in
        // the editor, so it gets candidates the moment the engine exists rather than waiting
        // for the user to press another key to provoke a refresh.
        val pending = pending()
        "nih".forEach { pending.typeLetter(it) }

        pending.onDictionaryReady(TestDictionary.engine)

        assertTrue("the backlog must be ranked", pending.hasCandidates)
        assertEquals("nih", pending.buffer)
        assertEquals("the top candidate should be highlighted", 0, pending.selectedIndex)
    }

    @Test
    fun aCompositionIsNotForgottenWhileTheDictionaryIsMissing() {
        // The buffer and the editor's composing region are two views of one text, so
        // forgetting the ranking must never mean forgetting what the user typed. This is
        // the desync that makes a keyboard look like it ate the character.
        val pending = pending()

        pending.typeLetter('n')
        pending.typeLetter('i')

        assertEquals("ni", pending.buffer)
        assertEquals("ni", editor.composing)
    }

    @Test
    fun spaceWithNoDictionaryCommitsTheRawPinyinRatherThanNothing() {
        // If the dictionary never arrives — a corrupt asset, a failed map — the keyboard has
        // to degrade to a plain text keyboard. It must not become one that eats input and
        // types nothing at all.
        val pending = pending()
        "ni".forEach { pending.typeLetter(it) }

        pending.space()

        assertEquals("ni", editor.committed.toString())
        assertFalse(pending.isComposing)
    }

    @Test
    fun aCandidateCanBePickedOnceTheDictionaryArrives() {
        val pending = pending()
        "nihao".forEach { pending.typeLetter(it) }
        pending.onDictionaryReady(TestDictionary.engine)

        pending.space()

        assertEquals("你好", editor.text.toString())
        assertFalse(pending.isComposing)
    }

    @Test
    fun theScriptCanBeToggledBeforeTheDictionaryArrivesAndIsNotUndone() {
        // The toggle is live during the load, so nothing downstream may re-read the stored
        // preference and silently roll the user's own choice back.
        val pending = pending()
        pending.toggleScript()
        pending.typeLetter('n')

        pending.onDictionaryReady(TestDictionary.engine)

        assertEquals(ScriptType.TRADITIONAL, pending.script)
        assertEquals("n", pending.buffer)
    }

    @Test
    fun pinyinTypedInTheChosenScriptRanksInThatScript() {
        val pending = pending()
        pending.toggleScript()
        "zhongguo".forEach { pending.typeLetter(it) }

        pending.onDictionaryReady(TestDictionary.engine)

        assertEquals("中國", pending.candidates.first().hanzi)
    }

    @Test
    fun installingTheDictionaryWithNothingComposedIsHarmless() {
        val pending = pending()
        assertFalse(pending.isReady)

        pending.onDictionaryReady(TestDictionary.engine)

        assertTrue(pending.isReady)
        assertEquals("", pending.buffer)
        assertFalse(pending.hasCandidates)
    }

    // --- English mode (#101) ------------------------------------------------------

    @Test
    fun englishModeTypesLettersAndDigitsAsLatinTextWithoutComposing() {
        session.english = true
        type("Starbucks")
        session.typeDigit(4)
        session.space()
        type("ni")

        assertEquals("Starbucks4 ni", editor.text)
        assertEquals("", editor.composing)
        assertEquals("", session.buffer)
        assertFalse(session.hasCandidates)
    }

    @Test
    fun turningEnglishModeOnCommitsTheHighlightedCandidateAndKeepsTheRest() {
        type("nihao")
        session.english = true

        assertFalse(session.isComposing)
        assertTrue(editor.text.startsWith("你"))
        assertEquals("", editor.composing)
    }

    @Test
    fun turningEnglishModeOffComposesPinyinAgain() {
        session.english = true
        session.english = false
        type("ni")

        assertEquals("ni", session.buffer)
        assertTrue(session.hasCandidates)
    }

    // --- direct input (password, email and number fields) ------------------------

    @Test
    fun directInputCommitsLettersAsTypedWithoutComposing() {
        session.direct = true
        type("niHao")

        assertEquals("niHao", editor.committed.toString())
        assertEquals("", editor.composing)
        assertEquals("", session.buffer)
        assertFalse(session.hasCandidates)
    }

    @Test
    fun directInputCommitsEveryDigitIncludingToneDigits() {
        session.direct = true
        type("shi")
        (0..9).forEach { session.typeDigit(it) }

        assertEquals("shi0123456789", editor.text)
        assertFalse(session.isComposing)
    }

    @Test
    fun directInputSpaceAndBackspaceActOnTheText() {
        session.direct = true
        type("ab")
        session.space()
        session.backspace()
        session.backspace()

        assertEquals("a", editor.text)
    }

    @Test
    fun turningDirectInputOnDropsAComposition() {
        type("ni")
        session.direct = true

        assertEquals("", session.buffer)
        assertFalse(session.hasCandidates)
    }

    @Test
    fun turningDirectInputOffComposesAgain() {
        session.direct = true
        session.direct = false
        type("ni")

        assertEquals("ni", session.buffer)
        assertTrue(session.hasCandidates)
    }
}
