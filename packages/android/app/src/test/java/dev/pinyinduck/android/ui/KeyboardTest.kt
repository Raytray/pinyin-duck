package dev.pinyinduck.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.engine.ScriptType
import dev.pinyinduck.android.ime.KeyboardUiState
import dev.pinyinduck.android.ime.OpenDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The keyboard as drawn.
 *
 * The composition rules are covered against a fake editor in `PinyinDuckSessionTest`; what
 * is checked here is that the UI reflects that state and that every control reports the
 * action it advertises. A keyboard that ranks correctly but never shows the candidate, or
 * whose expand button does nothing, fails the user while every engine test passes.
 */
@RunWith(RobolectricTestRunner::class)
class KeyboardTest {
    @get:Rule
    val compose = createComposeRule()

    /** Records what the user tapped, so each control can be tied to the action it triggers. */
    private class Recorder {
        /** The list on screen, which callbacks hand candidates back from. */
        var shown: List<Candidate> = emptyList()

        val keys = mutableListOf<KeyAction>()
        val selected = mutableListOf<Int>()
        val highlighted = mutableListOf<Int>()
        var scriptToggles = 0
        var expandedToggles = 0
        var clears = 0

        fun callbacks() =
            KeyboardCallbacks(
                onKey = { keys.add(it) },
                onSelectCandidate = { selected.add(shown.indexOf(it)) },
                onHighlight = { highlighted.add(shown.indexOf(it)) },
                onToggleScript = { scriptToggles++ },
                onToggleExpanded = { expandedToggles++ },
                onClear = { clears++ },
            )
    }

    // --- strip paging follows the highlight (#89) ---------------------------------

    private val tenCandidates get() = (0 until 10).map { candidate("字$it", "zì") }
    private val thirtyCandidates get() = (0 until 30).map { candidate("字$it", "zì") }

    @Test
    fun theStripStartsScrolledToTheHighlight() {
        show(Recorder(), buffer = "zi", candidates = thirtyCandidates, selectedIndex = 15)

        compose.onNodeWithText("字15").assertIsDisplayed()
        compose.onAllNodesWithText("字0").assertCountEquals(0)
    }

    @Test
    fun theStripFollowsTheHighlightWhenItMoves() {
        var state by mutableStateOf(KeyboardUiState(buffer = "zi", candidates = thirtyCandidates, total = 30, selectedIndex = 0))
        compose.setContent {
            PinyinDuckTheme { PinyinDuckKeyboard(state = state, callbacks = Recorder().callbacks()) }
        }
        compose.onNodeWithText("字0").assertIsDisplayed()

        state = state.copy(selectedIndex = 15)
        compose.waitForIdle()

        compose.onNodeWithText("字15").assertIsDisplayed()
        compose.onAllNodesWithText("字0").assertCountEquals(0)
    }

    // --- the strip (#156, #92) --------------------------------------------------

    @Test
    fun aSwipeScrollsTheStripAndMovesTheHighlightToACandidateOnScreen() {
        val recorder = Recorder()
        show(recorder, buffer = "zi", candidates = tenCandidates, selectedIndex = 0)

        compose.onNodeWithText("字1").performTouchInput { swipeLeft(startX = right, endX = left - 300) }
        compose.waitForIdle()

        compose.onNodeWithText("字0").assertDoesNotExist()
        val highlighted = recorder.highlighted.single()
        compose.onNodeWithText("字$highlighted").assertIsDisplayed()
    }

    @Test
    fun aScreenReadersScrollMovesTheHighlightToACandidateOnScreen() {
        val recorder = Recorder()
        show(recorder, buffer = "zi", candidates = thirtyCandidates, selectedIndex = 0)

        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(1500f, 0f) }
        compose.waitForIdle()

        compose.onNodeWithText("字0").assertDoesNotExist()
        compose.onNodeWithText("字${recorder.highlighted.single()}").assertIsDisplayed()
    }

    @Test
    fun scrollingAwayAndBackToTheStartBringsTheHighlightBackToo() {
        val recorder = Recorder()
        recorder.shown = thirtyCandidates
        var state by mutableStateOf(KeyboardUiState(buffer = "zi", candidates = thirtyCandidates, total = 30, selectedIndex = 0))
        compose.setContent {
            PinyinDuckTheme {
                val callbacks = recorder.callbacks()
                PinyinDuckKeyboard(
                    state = state,
                    callbacks =
                        callbacks.copy(
                            onHighlight = {
                                callbacks.onHighlight(it)
                                state = state.copy(selectedIndex = thirtyCandidates.indexOf(it))
                            },
                        ),
                )
            }
        }

        for (by in listOf(1500f, -5000f)) {
            compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(by, 0f) }
            compose.waitForIdle()
        }

        assertEquals(2, recorder.highlighted.size)
        assertEquals(0, recorder.highlighted.last())
    }

    @Test
    fun theStripsOwnScrollToTheStartLeavesTheHighlightAlone() {
        val recorder = Recorder()
        recorder.shown = thirtyCandidates
        var state by mutableStateOf(KeyboardUiState(buffer = "zi", candidates = thirtyCandidates, total = 30, selectedIndex = 15))
        compose.setContent {
            PinyinDuckTheme { PinyinDuckKeyboard(state = state, callbacks = recorder.callbacks()) }
        }
        compose.waitForIdle()

        // The next letter is typed; its search has not landed, so the old candidates are still there.
        state = state.copy(buffer = "zin", searching = true)
        compose.waitForIdle()

        assertEquals(emptyList<Int>(), recorder.highlighted)
    }

    @Test
    fun aSwipeThatKeepsTheHighlightOnScreenLeavesIt() {
        val recorder = Recorder()
        show(recorder, buffer = "zi", candidates = tenCandidates, selectedIndex = 1)

        compose.onNodeWithText("字1").performTouchInput { swipeRight() }
        compose.waitForIdle()

        assertEquals(emptyList<Int>(), recorder.highlighted)
    }

    @Test
    fun theStripShowsTheFirstSenseWithoutItsLeadingNote() {
        show(Recorder(), buffer = "a", candidates = listOf(candidate("啊", "a", "(coll.) ah / oh")))

        compose.onNodeWithText("ah").assertIsDisplayed()
    }

    // --- bar controls (#156) ------------------------------------------------------

    @Test
    @Config(qualifiers = "w360dp-h780dp")
    fun atThreeHundredAndSixtyDpEveryBarControlIsLargeEnough() {
        show(Recorder(), buffer = "shi", candidates = listOf(candidate("是", "shì")))

        listOf("Tone 1", "Tone 5").forEach {
            compose.onNodeWithContentDescription(it).assertWidthIsAtLeast(40.dp).assertHeightIsAtLeast(48.dp)
        }
        listOf("Show all candidates", "Clear composition").forEach {
            compose.onNodeWithContentDescription(it).assertWidthIsAtLeast(40.dp).assertHeightIsAtLeast(48.dp)
        }
        compose.onNodeWithText("是").assertHeightIsAtLeast(48.dp)
        // The script button's room went to the tone keys; the Expanded candidate list has it.
        compose.onNodeWithText("简").assertDoesNotExist()
    }

    @Test
    fun theScriptButtonIsThereWhenTheToneKeysAreNot() {
        show(Recorder())

        compose.onNodeWithText("简").assertIsDisplayed()
    }

    // --- tone row (#95) ---------------------------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theToneRowAppearsWhileComposingAndEntersTheTone() {
        val recorder = Recorder()
        show(recorder, buffer = "shi", candidates = listOf(candidate("是", "shì")))

        compose.onNodeWithText("ˋ").performClick()

        assertEquals(listOf<KeyAction>(KeyAction.Digit(4)), recorder.keys)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theToneRowIsAbsentWhenNothingIsComposed() {
        show(Recorder())

        compose.onAllNodesWithText("ˋ").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theToneRowIsAbsentOnTheNumberPage() {
        show(Recorder(), buffer = "shi", layout = KeyLayout.NUMBERS)

        compose.onAllNodesWithText("ˋ").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun theToneKeysStayAwayOnABarTooNarrowToKeepThePinyinReadable() {
        show(Recorder(), buffer = "shi", candidates = listOf(candidate("是", "shì")))

        compose.onAllNodesWithText("ˋ").assertCountEquals(0)
        compose.onNodeWithText("shi").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theToneKeysWaitWhileTheExpandedListIsOpen() {
        show(Recorder(), buffer = "shi", expanded = true, candidates = listOf(candidate("是", "shì")))

        compose.onAllNodesWithText("ˋ").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theToneKeysHaveSpokenNames() {
        show(Recorder(), buffer = "shi", candidates = listOf(candidate("是", "shì")))

        compose.onNode(hasContentDescription("Tone 4")).assertIsDisplayed()
    }

    // --- keys -------------------------------------------------------------------

    @Test
    fun theLetterKeysAppear() {
        show(Recorder())

        compose.onNodeWithText("q").assertIsDisplayed()
        compose.onNodeWithText("p").assertIsDisplayed()
        compose.onNodeWithText("z").assertIsDisplayed()
    }

    @Test
    fun tappingALetterReportsThatLetter() {
        val recorder = Recorder()
        show(recorder)

        compose.onNodeWithText("n").performClick()
        compose.onNodeWithText("i").performClick()

        assertEquals(listOf(KeyAction.Letter('n'), KeyAction.Letter('i')), recorder.keys)
    }

    @Test
    fun shiftUppercasesTheLettersItLabels() {
        val recorder = Recorder()
        show(recorder, shift = true)

        compose.onNodeWithContentDescription("Shift").performClick()
        compose.onNodeWithText("N").performClick()

        assertEquals(KeyAction.Shift, recorder.keys.first())
        // The key carries the upper-case letter; the session lowercases the query itself.
        assertEquals(KeyAction.Letter('N'), recorder.keys.last())
    }

    @Test
    fun theCoreKeysAreAlwaysPresent() {
        show(Recorder())

        compose.onNodeWithContentDescription("Delete").assertIsDisplayed()
        compose.onNodeWithContentDescription("Enter").assertIsDisplayed()
        compose.onNodeWithText("中文").assertIsDisplayed()
        compose.onNodeWithText("?123").assertIsDisplayed()
    }

    @Test
    fun enterShowsTheFieldAction() {
        val recorder = Recorder()
        show(recorder, imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)

        compose.onAllNodesWithContentDescription("Enter").assertCountEquals(0)
        compose.onNodeWithText("Search").performClick()

        assertEquals(KeyAction.Enter, recorder.keys.last())
    }

    @Test
    fun theLayerSwitchesToDigits() {
        show(Recorder(), layout = KeyLayout.NUMBERS)

        compose.onNodeWithText("1").assertIsDisplayed()
        compose.onNodeWithText("0").assertIsDisplayed()
        compose.onNodeWithText("ABC").assertIsDisplayed()
    }

    @Test
    fun theSymbolLayerOffersItsOwnKeys() {
        show(Recorder(), layout = KeyLayout.SYMBOLS)

        compose.onNodeWithText("~").assertIsDisplayed()
        compose.onNodeWithText("123").assertIsDisplayed()
    }

    // --- candidate strip --------------------------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun typingDoesNotChangeTheKeyboardsHeight() {
        // Before typing the composition bar holds a hint that wraps to two lines on a phone;
        // it must fit the bar, or the keyboard shrinks on the first key and the app jumps.
        var state by mutableStateOf(KeyboardUiState(loading = false, dictionaryEntries = 125_276))
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(state = state, callbacks = Recorder().callbacks(), modifier = Modifier.testTag(KEYBOARD_TAG))
            }
        }
        val before = compose.onNodeWithTag(KEYBOARD_TAG).getBoundsInRoot()

        state = state.copy(buffer = "ni", candidates = listOf(candidate("你", "nǐ", "you")), total = 1)
        compose.waitForIdle()
        val composing = compose.onNodeWithTag(KEYBOARD_TAG).getBoundsInRoot()

        assertEquals(before.bottom - before.top, composing.bottom - composing.top)
    }

    @Test
    fun theStripShowsTheCompositionAndEachCandidateWithItsDefinition() {
        show(
            Recorder(),
            buffer = "nihao",
            candidates = listOf(candidate("你好", "nǐ hǎo", "hello; hi")),
        )

        compose.onNodeWithText("nihao").assertIsDisplayed()
        compose.onNodeWithText("你好").assertIsDisplayed()
        // The definition, not the pinyin: the collapsed strip has one line and the gloss is
        // what distinguishes `你` from `泥`.
        compose.onNodeWithText("hello; hi").assertIsDisplayed()
        compose.onAllNodesWithText("nǐ hǎo").assertCountEquals(0)
    }

    @Test
    fun tappingACandidateReportsItsIndex() {
        val recorder = Recorder()
        show(
            recorder,
            buffer = "ta",
            candidates = listOf(candidate("他", "tā"), candidate("她", "tā")),
        )

        compose.onNodeWithText("她").performClick()

        assertEquals(listOf(1), recorder.selected)
    }

    @Test
    fun anUnmatchedCompositionSaysSo() {
        show(Recorder(), buffer = "qqq")

        compose.onNodeWithText("No match").assertIsDisplayed()
    }

    @Test
    fun anIdleStripDoesNotClaimAMissedLookup() {
        show(Recorder())

        // Nothing composed means nothing was searched, so "No match" would wrongly imply a
        // lookup came back empty.
        compose.onAllNodesWithText("No match").assertCountEquals(0)
    }

    @Test
    fun aStripWaitingOnTheDictionaryDoesNotClaimAMissedLookup() {
        // The session accepts letters while the dictionary is still mapping, so a composition
        // can be in progress with nothing ranked yet. "No match" there would be a lie: the
        // lookup has not run, and telling the user their pinyin does not exist is worse than
        // admitting the wait.
        show(Recorder(), buffer = "ni", loading = true)

        compose.onAllNodesWithText("No match").assertCountEquals(0)
        compose.onNodeWithText("Loading", substring = true).assertIsDisplayed()
    }

    @Test
    fun aStripWaitingOnItsSearchDoesNotClaimAMissedLookup() {
        show(Recorder(), buffer = "ni", searching = true)

        compose.onAllNodesWithText("No match").assertCountEquals(0)
    }

    @Test
    fun aPressThatBeganOnAStripCandidateDoesNotFireOnTheOneThatReplacedIt() {
        assertAReplacedCandidateDoesNotTakeThePress(expanded = false)
    }

    @Test
    fun aPressThatBeganOnACardDoesNotFireOnTheOneThatReplacedIt() {
        assertAReplacedCandidateDoesNotTakeThePress(expanded = true)
    }

    /** Puts a finger on 甲, has a search result put 丙 in its place, and lifts the finger. */
    private fun assertAReplacedCandidateDoesNotTakeThePress(expanded: Boolean) {
        val recorder = Recorder()
        val before = listOf(candidate("甲", "jiǎ"), candidate("乙", "yǐ"))
        var state by mutableStateOf(KeyboardUiState(buffer = "j", candidates = before, total = 2, expanded = expanded))
        compose.setContent {
            PinyinDuckTheme { PinyinDuckKeyboard(state = state, callbacks = recorder.callbacks()) }
        }
        val finger =
            compose
                .onNodeWithText("甲")
                .fetchSemanticsNode()
                .boundsInRoot.center
        compose.onRoot().performTouchInput { down(finger) }

        state = state.copy(candidates = listOf(candidate("丙", "bǐng"), candidate("丁", "dīng")))
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }

        assertTrue("a candidate that was never pressed was committed: ${recorder.selected}", recorder.selected.isEmpty())
    }

    @Test
    fun aLongCompositionKeepsItsNewestLettersInTheBar() {
        val pinyin = "woxianghekafeinixianghechamawomenyiqiqubamingtiantianqihenha"
        show(Recorder(), buffer = pinyin)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(pinyin).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }

        assertEquals(TextOverflow.StartEllipsis, layouts.single().layoutInput.overflow)
    }

    @Test
    fun theCompositionBarShowsTypedPinyinWhileTheDictionaryLoads() {
        // The buffer is the more specific fact and the one the user is looking for. Showing
        // the loading hint over it would hide what they just typed behind a message about the
        // dictionary, which is how a keyboard mid-load reads as having swallowed the input.
        show(Recorder(), buffer = "ni", loading = true)

        compose.onNodeWithText("ni").assertIsDisplayed()
        compose.onAllNodesWithText("Loading dictionary", substring = true).assertCountEquals(0)
    }

    @Test
    fun theCompositionBarStillReportsProgressWhileNothingHasBeenTyped() {
        show(Recorder(), loading = true)

        compose.onNodeWithText("Loading dictionary", substring = true).assertIsDisplayed()
    }

    @Test
    fun aFailedDictionaryOutranksEverythingInTheBar() {
        // A load that failed outright has no composition to recover and no backlog to rank, so
        // the reason is all there is to say.
        show(Recorder(), buffer = "ni", loading = false, error = "The dictionary is missing.")

        compose.onNodeWithText("The dictionary is missing.").assertIsDisplayed()
    }

    // --- composition bar --------------------------------------------------------

    @Test
    fun theScriptButtonShowsWhichScriptIsActive() {
        show(Recorder(), script = ScriptType.SIMPLIFIED)
        compose.onNodeWithText("简").assertIsDisplayed()
    }

    @Test
    fun theTraditionalScriptIsLabelledInTraditional() {
        show(Recorder(), script = ScriptType.TRADITIONAL)
        compose.onNodeWithText("繁").assertIsDisplayed()
    }

    @Test
    fun theScriptButtonReportsAToggle() {
        val recorder = Recorder()
        show(recorder)

        compose.onNodeWithText("简").performClick()

        assertEquals(1, recorder.scriptToggles)
    }

    @Test
    fun theExpandButtonReportsAToggle() {
        val recorder = Recorder()
        show(recorder)

        compose.onNodeWithContentDescription("Show all candidates").performClick()

        assertEquals(1, recorder.expandedToggles)
    }

    @Test
    fun theClearButtonRemovesTheComposition() {
        val recorder = Recorder()
        show(recorder, buffer = "nihao")

        compose.onNodeWithContentDescription("Clear composition").performClick()

        assertEquals(1, recorder.clears)
    }

    @Test
    fun theIdleBarSaysHowToTypeAndNamesTheKeyAsItIsLabelled() {
        // The key says ?123, and while composing 1-5 on it are tones, not digits (#98).
        show(Recorder(), entries = 122_746)

        compose.onNodeWithText("Type pinyin · tones on ?123").assertIsDisplayed()
    }

    @Test
    fun theIdleBarIsQuietOnceTheKeyboardIsFamiliar() {
        show(Recorder(), entries = 122_746, showHint = false)

        compose.onAllNodesWithText("Type pinyin", substring = true).assertCountEquals(0)
    }

    @Test
    fun oneMatchIsSingular() {
        show(Recorder(), expanded = true, buffer = "xyz", total = 1, candidates = listOf(candidate("他", "tā")))

        compose.onNodeWithText("1 match", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("1 matches", substring = true).assertCountEquals(0)
    }

    @Test
    fun theMatchCountSaysHowManyOfTheTotalAreListed() {
        val listed = (1..500).map { candidate("字$it", "zì") }
        show(Recorder(), expanded = true, buffer = "ta", total = 1476, candidates = listed)

        compose.onNodeWithText("500 of 1,476 matches", substring = true).assertIsDisplayed()
    }

    @Test
    fun aLoadingDictionarySaysItIsLoading() {
        show(Recorder(), loading = true)

        compose.onNodeWithText("Loading dictionary", substring = true).assertIsDisplayed()
    }

    @Test
    fun aFailedDictionaryExplainsItself() {
        show(Recorder(), error = "dictionary.btree is missing from the app.")

        compose
            .onNodeWithText("dictionary.btree is missing from the app.", substring = true)
            .assertIsDisplayed()
    }

    // --- expanded panel ---------------------------------------------------------

    @Test
    fun theExpandedPanelListsTheDefinitions() {
        show(
            Recorder(),
            expanded = true,
            buffer = "ni",
            candidates =
                listOf(
                    candidate("你", "nǐ", "you (informal)"),
                    candidate("泥", "ní", "mud / clay"),
                ),
        )

        compose.onNodeWithText("你").assertIsDisplayed()
        compose.onNodeWithText("nǐ").assertIsDisplayed()
        compose.onNodeWithText("you (informal)").assertIsDisplayed()
        compose.onNodeWithText("泥").assertIsDisplayed()
        compose.onNodeWithText("mud / clay").assertIsDisplayed()
    }

    @Test
    fun theExpandedPanelCanBeCollapsed() {
        val recorder = Recorder()
        show(
            recorder,
            expanded = true,
            buffer = "ni",
            candidates = listOf(candidate("你", "nǐ", "you")),
        )

        compose.onNodeWithContentDescription("Show the candidate strip").performClick()

        assertEquals(1, recorder.expandedToggles)
    }

    @Test
    fun theExpandedPanelKeepsTheCompositionBarAndItsControls() {
        val recorder = Recorder()
        show(
            recorder,
            expanded = true,
            buffer = "ni",
            candidates = listOf(candidate("你", "nǐ", "you")),
        )

        compose.onNodeWithText("ni").assertIsDisplayed()
        compose.onNodeWithText("简").performClick()
        compose.onNodeWithContentDescription("Clear composition").performClick()

        assertEquals(1, recorder.scriptToggles)
        assertEquals(1, recorder.clears)
    }

    @Test
    fun theExpandedPanelShowsTheMatchCount() {
        show(
            Recorder(),
            expanded = true,
            buffer = "ta",
            total = 1476,
            candidates = (1..1476).map { candidate("字$it", "zì") },
        )

        compose.onNodeWithText("1,476 matches", substring = true).assertIsDisplayed()
    }

    @Test
    fun closingTheDetailBubbleScrollsTheListBackToWhereItWas() {
        val candidates = (0 until 40).map { candidate("字$it", "zì", "gloss$it") }
        var detail by mutableStateOf<OpenDetail?>(null)
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(
                    state =
                        KeyboardUiState(
                            loading = false,
                            buffer = "zi",
                            candidates = candidates,
                            total = candidates.size,
                            expanded = true,
                            detail = detail,
                        ),
                    callbacks = Recorder().callbacks(),
                )
            }
        }
        compose.onNodeWithText("gloss0").assertIsDisplayed()

        // The bubble opens on a card far down, and the list scrolls to it.
        detail = OpenDetail(index = 30, candidate = candidates[30], view = null)
        compose.waitForIdle()
        compose.onNodeWithText("gloss0").assertDoesNotExist()

        detail = null
        compose.waitForIdle()

        compose.onNodeWithText("gloss0").assertIsDisplayed()
    }

    @Test
    fun theWholeCardSelectsTheCandidate() {
        val recorder = Recorder()
        show(
            recorder,
            expanded = true,
            buffer = "ni",
            candidates =
                listOf(
                    candidate("你", "nǐ", "you"),
                    candidate("尼", "ní", "nun"),
                ),
        )

        // Tapping the definition rather than the character selects the same candidate.
        compose.onNodeWithText("nun").performClick()

        assertEquals(listOf(1), recorder.selected)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun inLandscapeTheKeysAreHiddenWhileTheExpandedListIsOpenAndComeBackWhenItCloses() {
        var expanded by mutableStateOf(true)
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(
                    state =
                        KeyboardUiState(
                            loading = false,
                            buffer = "ni",
                            candidates = listOf(candidate("你", "nǐ", "you")),
                            total = 1,
                            expanded = expanded,
                        ),
                    callbacks = Recorder().callbacks(),
                )
            }
        }

        compose.onNodeWithText("q").assertDoesNotExist()
        compose.onNodeWithText("you").assertIsDisplayed()

        expanded = false
        compose.waitForIdle()

        compose.onNodeWithText("q").assertIsDisplayed()
    }

    @Test
    fun inPortraitTheKeysStayWhileTheExpandedListIsOpen() {
        show(Recorder(), expanded = true, buffer = "ni", candidates = listOf(candidate("你", "nǐ", "you")))

        compose.onNodeWithText("q").assertIsDisplayed()
    }

    // --- key feedback (#100) ----------------------------------------------------

    @Test
    fun everyKeyIsMarkedPressedWhileAFingerIsDownEvenOnAPlainBackspaceTap() {
        show(Recorder())

        val backspace = iconKey("Delete")
        backspace.assert(keyPressed(false))
        backspace.performTouchInput { down(center) }
        backspace.assert(keyPressed(true))
        backspace.performTouchInput { up() }
        backspace.assert(keyPressed(false))

        val letter = key("q")
        letter.performTouchInput { down(center) }
        letter.assert(keyPressed(true))
        letter.performTouchInput { up() }
    }

    @Test
    fun aLetterKeyShowsAPreviewOfItselfWhilePressed() {
        show(Recorder())
        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertDoesNotExist()

        val q = key("q")
        q.performTouchInput { down(center) }
        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertIsDisplayed()
        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertTextEquals("q")

        q.performTouchInput { up() }
        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertDoesNotExist()
    }

    @Test
    fun aShiftedLetterPreviewsInUpperCase() {
        show(Recorder(), shift = true)

        val q = key("Q")
        q.performTouchInput { down(center) }

        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertTextEquals("Q")
        q.performTouchInput { up() }
    }

    @Test
    fun keysThatAreNotLettersShowNoPreview() {
        show(Recorder())

        iconKey("Delete").performTouchInput { down(center) }
        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertDoesNotExist()
        iconKey("Delete").performTouchInput { up() }

        key("?123").performTouchInput { down(center) }
        compose.onNodeWithTag(KEY_PREVIEW_TAG).assertDoesNotExist()
        key("?123").performTouchInput { up() }
    }

    @Test
    fun theShiftKeySaysWhetherShiftIsOffOnOrCapsLock() {
        var shift by mutableStateOf(false)
        var caps by mutableStateOf(false)
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(
                    state = KeyboardUiState(loading = false, shift = shift, capsLock = caps),
                    callbacks = Recorder().callbacks(),
                )
            }
        }
        compose.onNodeWithContentDescription("Shift").assert(hasStateDescription("Shift off"))

        shift = true
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Shift").assert(hasStateDescription("Shift on"))

        caps = true
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Shift").assert(hasStateDescription("Caps lock on"))
    }

    // --- helpers ----------------------------------------------------------------

    private fun show(
        recorder: Recorder,
        buffer: String = "",
        candidates: List<Candidate> = emptyList(),
        total: Int = candidates.size,
        selectedIndex: Int = -1,
        script: ScriptType = ScriptType.SIMPLIFIED,
        shift: Boolean = false,
        capsLock: Boolean = false,
        layout: KeyLayout = KeyLayout.LETTERS,
        expanded: Boolean = false,
        loading: Boolean = false,
        error: String? = null,
        entries: Int = 0,
        imeOptions: Int = 0,
        showHint: Boolean = true,
        searching: Boolean = false,
    ) {
        recorder.shown = candidates
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(
                    state =
                        KeyboardUiState(
                            loading = loading,
                            dictionaryError = error,
                            dictionaryEntries = entries,
                            buffer = buffer,
                            candidates = candidates,
                            total = total,
                            selectedIndex = selectedIndex,
                            script = script,
                            shift = shift,
                            capsLock = capsLock,
                            layout = layout,
                            expanded = expanded,
                            imeOptions = imeOptions,
                            showHint = showHint,
                            searching = searching,
                        ),
                    callbacks = recorder.callbacks(),
                )
            }
        }
    }

    /** A key by its label; the preview bubble's text is not one, because it has no [KeyPressedKey]. */
    private fun key(label: String) = compose.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(KeyPressedKey))

    /** A key drawn as a symbol, by what a screen reader calls it. */
    private fun iconKey(description: String) =
        compose.onNode(hasContentDescription(description) and SemanticsMatcher.keyIsDefined(KeyPressedKey))

    private fun keyPressed(expected: Boolean) = SemanticsMatcher.expectValue(KeyPressedKey, expected)

    private fun hasStateDescription(expected: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected)

    private fun candidate(
        hanzi: String,
        marks: String,
        gloss: String = "",
    ) = Candidate(
        id = "$hanzi-$marks",
        hanzi = hanzi,
        simplified = hanzi,
        traditional = hanzi,
        pinyinMarks = marks,
        pinyinNumbers = "",
        shortGloss = gloss,
        frequency = 0,
        matchedPinyin = "",
        remainingPinyin = "",
    )
}
