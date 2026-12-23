package dev.pinyinduck.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.ime.KeyboardHeight
import dev.pinyinduck.android.ime.KeyboardPreferences
import dev.pinyinduck.android.ime.KeyboardUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How tall the keyboard and its keys are (#161). Real text metrics, which the strip's height is from. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardHeightTest {
    @get:Rule
    val compose = createComposeRule()

    private var preferences by mutableStateOf(KeyboardPreferences())
    private var state by mutableStateOf(KeyboardUiState(loading = false))

    private fun show() {
        compose.setContent {
            PinyinDuckTheme(preferences) { KeyboardWindow(state, KeyboardCallbacks({}, {}, {}, {}, {}), onKeyboardTop = {}) }
        }
    }

    private fun composing() =
        KeyboardUiState(
            loading = false,
            buffer = "shi",
            candidates = listOf(Candidate("是", "是", "是", "是", "shì", "shi4", "to be", 1, "shi", "")),
            total = 1,
            selectedIndex = 0,
        )

    private fun keyboardHeight(): Dp = compose.onNodeWithTag(KEYBOARD_TAG).getBoundsInRoot().height

    private fun keyHeight(label: String = "a"): Dp = compose.onNodeWithText(label).getBoundsInRoot().height

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theHeightSettingAppliesToAnOpenKeyboard() {
        show()
        assertEquals(46.dp, keyHeight())

        preferences = KeyboardPreferences(height = KeyboardHeight.TALL)
        compose.waitForIdle()
        assertEquals(54.dp, keyHeight())

        preferences = KeyboardPreferences(height = KeyboardHeight.SHORT)
        compose.waitForIdle()
        assertEquals(40.dp, keyHeight())
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun inLandscapeTheKeyboardTakesAtMostFiftyFivePercentOfTheScreen() = assertLandscapeCap(keys = 28.dp)

    @Test
    @Config(qualifiers = "w891dp-h411dp-land", fontScale = 1.5f)
    fun theLandscapeCapHoldsWithLargeText() = assertLandscapeCap(keys = 20.dp)

    private fun assertLandscapeCap(keys: Dp) {
        show()
        for (numberRow in listOf(false, true)) {
            preferences = KeyboardPreferences(height = KeyboardHeight.TALL, numberRow = numberRow)
            state = composing()
            compose.waitForIdle()

            val height = keyboardHeight()
            assertTrue("number row $numberRow: $height", height <= 411.dp * 0.55f)
            // Every row is there, and they are all the same height.
            assertEquals(keyHeight("q").value, keyHeight("?123").value, 1f)
            // The number row gives way, or its five rows would be too short to hit.
            compose.onNodeWithText("5").assertDoesNotExist()
            assertTrue("number row $numberRow: keys of ${keyHeight()}", keyHeight() >= keys)
            compose.onNodeWithText("是").assertExists()
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun aTabletOnItsSideKeepsTheNumberRow() {
        preferences = KeyboardPreferences(numberRow = true)
        show()

        assertTrue("keys of ${keyHeight("5")}", keyHeight("5") >= 40.dp)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun inLandscapeThePinyinAndTheCandidatesShareARowThatDoesNotGrowAsYouType() {
        show()
        val idle = keyboardHeight()

        state = composing()
        compose.waitForIdle()

        assertEquals(idle, keyboardHeight())
        val pinyin = compose.onNodeWithText("shi").getBoundsInRoot()
        val candidate = compose.onNodeWithText("是").getBoundsInRoot()
        assertTrue("$pinyin and $candidate", pinyin.top < candidate.bottom && candidate.top < pinyin.bottom)
        assertTrue(pinyin.right <= candidate.left)
    }
}
