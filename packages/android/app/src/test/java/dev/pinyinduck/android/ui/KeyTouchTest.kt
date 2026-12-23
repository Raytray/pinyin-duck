package dev.pinyinduck.android.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.pinyinduck.android.ime.KeyboardPreferences
import dev.pinyinduck.android.ime.KeyboardUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Which key a finger reaches, and when that key acts. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class KeyTouchTest {
    @get:Rule
    val compose = createComposeRule()

    private val typed = mutableListOf<KeyAction>()

    private fun show(state: KeyboardUiState = KeyboardUiState(loading = false)) {
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(
                    state = state,
                    callbacks = KeyboardCallbacks({ typed.add(it) }, {}, {}, {}, {}),
                )
            }
        }
    }

    private fun bounds(label: String): Rect = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot

    private fun tap(at: Offset): List<KeyAction> {
        typed.clear()
        compose.onRoot().performTouchInput { click(at) }
        compose.waitForIdle()
        return typed.toList()
    }

    private fun letters(word: String) = word.map { KeyAction.Letter(it) }

    // --- feedback (#100) ------------------------------------------------------------

    @Test
    fun aKeyVibratesAsTheFingerLandsAndNotWhenTheSettingIsOff() {
        lateinit var view: View
        var preferences by mutableStateOf(KeyboardPreferences())
        compose.setContent {
            view = LocalView.current
            PinyinDuckTheme(preferences) {
                PinyinDuckKeyboard(
                    state = KeyboardUiState(loading = false),
                    callbacks = KeyboardCallbacks({ typed.add(it) }, {}, {}, {}, {}),
                )
            }
        }

        val q = bounds("q").center
        compose.onRoot().performTouchInput { down(q) }
        compose.runOnIdle {
            assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, shadowOf(view).lastHapticFeedbackPerformed())
        }
        compose.onRoot().performTouchInput { up() }

        preferences = KeyboardPreferences(vibration = false)
        compose.waitForIdle()
        compose.runOnIdle { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        compose.onNodeWithText("w").performClick()
        compose.runOnIdle {
            assertEquals(HapticFeedbackConstants.CLOCK_TICK, shadowOf(view).lastHapticFeedbackPerformed())
        }
    }

    // --- long press (#159) ------------------------------------------------------------

    private fun hold(label: String) {
        val at = bounds(label).center
        compose.onRoot().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(600)
    }

    private fun release() {
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test
    fun holdingATopRowLetterTypesItsDigitAndNotTheLetter() {
        show()

        "qp".forEach {
            hold(it.toString())
            release()
        }

        assertEquals(listOf<KeyAction>(KeyAction.Symbol("1"), KeyAction.Symbol("0")), typed)
    }

    @Test
    fun aDigitIsOfferedToScreenReadersAsACustomAction() {
        show()

        val actions = compose.onNodeWithText("q").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.single { it.label == "Type 1" }.action() }

        assertEquals(listOf<KeyAction>(KeyAction.Symbol("1")), typed)
    }

    @Test
    fun aHeldFullStopOffersItsMarksToATap() {
        show()

        hold("。")
        release()
        assertEquals(emptyList<KeyAction>(), typed)

        compose.onNodeWithText("《").performClick()

        assertEquals(listOf<KeyAction>(KeyAction.Symbol("《")), typed)
        compose.onNodeWithTag(ALTERNATES_TAG).assertDoesNotExist()
    }

    @Test
    fun aHeldCommaTakesTheMarkTheFingerSlidesTo() {
        show()

        hold("，")
        val target = bounds("；").center
        compose.onRoot().performTouchInput { moveTo(target) }
        release()

        assertEquals(listOf<KeyAction>(KeyAction.Symbol("；")), typed)
        compose.onNodeWithTag(ALTERNATES_TAG).assertDoesNotExist()
    }

    @Test
    fun typingPutsAnOpenPopupAway() {
        show()
        hold("，")
        release()

        assertEquals(letters("a"), tap(bounds("a").center))
        compose.onNodeWithTag(ALTERNATES_TAG).assertDoesNotExist()
    }

    @Test
    fun aSecondFingerTakesTheMarkTheFirstHasSlidTo() {
        show()
        hold("，")
        val mark = bounds("、").center
        val letter = bounds("l").center

        compose.onRoot().performTouchInput {
            moveTo(mark)
            down(1, letter)
            up(1)
            up(0)
        }
        compose.waitForIdle()

        assertEquals(listOf(KeyAction.Symbol("、"), KeyAction.Letter('l')), typed)
    }

    @Test
    fun aPopupGoesWithTheFieldModeOrCompositionItWasOpenedIn() {
        val idle = KeyboardUiState(loading = false)
        var state by mutableStateOf(idle)
        compose.setContent {
            PinyinDuckTheme { PinyinDuckKeyboard(state = state, callbacks = KeyboardCallbacks({}, {}, {}, {}, {})) }
        }

        for (next in listOf(idle.copy(field = 1), idle.copy(english = true), idle.copy(expanded = true), idle.copy(buffer = "a"))) {
            state = idle
            compose.waitForIdle()
            hold("，")
            release()
            compose.onNodeWithTag(ALTERNATES_TAG).assertExists()

            state = next
            compose.waitForIdle()

            compose.onNodeWithTag(ALTERNATES_TAG).assertDoesNotExist()
        }
    }

    @Test
    fun aFieldForPlainTextIsOfferedOnlyAsciiMarks() {
        show(KeyboardUiState(loading = false, direct = true))

        for (mark in listOf(",", ".")) {
            val actions = compose.onNodeWithText(mark).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            assertTrue("$mark: ${actions.map { it.label }}", actions.all { action -> action.label.all { it.code < 128 } })
        }
    }

    @Test
    fun screenReadersAreOfferedEveryMark() {
        show()

        val actions = compose.onNodeWithText("，").fetchSemanticsNode().config[SemanticsActions.CustomActions]

        assertEquals(listOf("Type 、", "Type ；", "Type ："), actions.map { it.label })
    }

    @Test
    @Config(qualifiers = "w240dp-h891dp")
    fun thePopupStaysInsideTheWindow() {
        show()
        val width =
            compose
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.width

        for (mark in listOf("，", "。")) {
            hold(mark)
            release()
            val popup = compose.onNodeWithTag(ALTERNATES_TAG).fetchSemanticsNode().boundsInRoot
            assertTrue("$mark: $popup in $width", popup.left >= 0 && popup.right <= width)
        }
    }

    @Test
    fun theNumberRowIsASettingAndOffByDefault() {
        var preferences by mutableStateOf(KeyboardPreferences())
        compose.setContent {
            PinyinDuckTheme(preferences) {
                PinyinDuckKeyboard(
                    state = KeyboardUiState(loading = false),
                    callbacks = KeyboardCallbacks({ typed.add(it) }, {}, {}, {}, {}),
                )
            }
        }
        compose.onNodeWithText("5").assertDoesNotExist()

        preferences = KeyboardPreferences(numberRow = true)
        compose.waitForIdle()
        compose.onNodeWithText("5").performClick()

        assertEquals(listOf<KeyAction>(KeyAction.Digit(5)), typed)
    }

    // --- sliding on space (#160) ------------------------------------------------------

    private fun slideOnSpace(
        by: Float,
        state: KeyboardUiState = KeyboardUiState(loading = false),
    ): List<Int> {
        val moves = mutableListOf<Int>()
        compose.setContent {
            PinyinDuckTheme {
                PinyinDuckKeyboard(
                    state = state,
                    callbacks = KeyboardCallbacks({ typed.add(it) }, {}, {}, {}, {}, onMoveCursor = { moves.add(it) }),
                )
            }
        }
        val at = bounds("中文").center
        compose.onRoot().performTouchInput {
            down(at)
            repeat(10) { moveBy(Offset(by / 10, 0f)) }
        }
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        return moves
    }

    @Test
    fun slidingRightOnSpaceMovesTheCursorRightAndTypesNothing() {
        val moves = slideOnSpace(66f)

        // One step as the slide starts at 16 dp, then one every 10 dp.
        assertEquals(6, moves.sum())
        assertEquals(emptyList<KeyAction>(), typed)
    }

    @Test
    fun slidingLeftOnSpaceMovesTheCursorLeft() {
        assertEquals(-6, slideOnSpace(-66f).sum())
        assertEquals(emptyList<KeyAction>(), typed)
    }

    @Test
    fun whileComposingASlideTypesNoSpace() {
        slideOnSpace(66f, KeyboardUiState(loading = false, buffer = "ni"))

        assertEquals(emptyList<KeyAction>(), typed)
    }

    @Test
    fun aShortTapOnSpaceIsUnchanged() {
        show()
        val at = bounds("中文").center

        compose.onRoot().performTouchInput {
            down(at)
            moveBy(Offset(10f, 0f))
            up()
        }

        compose.runOnIdle { assertEquals(listOf<KeyAction>(KeyAction.Space), typed) }
    }

    @Test
    fun aSlowSlideOnSpaceDoesNotSwitchTheLanguage() {
        show()
        val at = bounds("中文").center

        // Well on its way, but not yet as far as a slide, when the long press would come.
        compose.onRoot().performTouchInput {
            down(at)
            moveBy(Offset(12f, 0f))
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().performTouchInput { up() }

        compose.runOnIdle { assertEquals(listOf<KeyAction>(KeyAction.Space), typed) }
    }

    // --- every point belongs to a key (#152) --------------------------------------

    @Test
    fun aTapBetweenTwoRowsTypes() {
        show()
        val q = bounds("q")
        val a = bounds("a")

        val between = tap(Offset(a.center.x, (q.bottom + a.top) / 2))

        assertEquals(1, between.size)
    }

    @Test
    fun aTapBesideTheMiddleRowTypesItsEndLetter() {
        show()
        val a = bounds("a")
        val l = bounds("l")
        val width =
            compose
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.width

        assertEquals(letters("a"), tap(Offset(1f, a.center.y)))
        assertEquals(letters("a"), tap(Offset(1f, a.top + 1)))
        assertEquals(letters("l"), tap(Offset(width - 1, l.center.y)))
    }

    @Test
    fun noPointOfTheKeyAreaIsDead() {
        show()
        val top = bounds("q").top - 2
        val bottom = bounds("?123").bottom + 2
        val width =
            compose
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.width
        val dead = mutableListOf<Offset>()

        var y = top
        while (y < bottom) {
            var x = 1f
            while (x < width) {
                if (tap(Offset(x, y)).size != 1) dead.add(Offset(x, y))
                x += 13
            }
            y += 7
        }

        assertEquals(emptyList<Offset>(), dead)
    }

    // --- overlapping fingers (#153) ------------------------------------------------

    @Test
    fun overlappingFingersTypeInTheOrderTheyLanded() {
        show()
        val n = bounds("n").center
        val i = bounds("i").center

        compose.onRoot().performTouchInput {
            down(0, n)
            down(1, i)
            up(1)
            up(0)
        }
        compose.waitForIdle()

        assertEquals(letters("ni"), typed)
    }

    @Test
    fun aSecondFingerCommitsAKeyThatStillWaitsForItsRelease() {
        show()
        val i = bounds("i").center
        val n = bounds("n").center

        compose.onRoot().performTouchInput {
            down(0, i)
            down(1, n)
            up(1)
            up(0)
        }
        compose.waitForIdle()

        assertEquals(letters("in"), typed)
    }

    @Test
    fun slidingOffALetterStillTypesIt() {
        show()
        val g = bounds("g").center
        val q = bounds("q").center
        val y = bounds("y").center

        compose.onRoot().performTouchInput {
            down(g)
            moveTo(q)
            up()
            down(y)
            moveTo(q)
            up()
        }
        compose.waitForIdle()

        assertEquals(letters("gy"), typed)
    }
}
