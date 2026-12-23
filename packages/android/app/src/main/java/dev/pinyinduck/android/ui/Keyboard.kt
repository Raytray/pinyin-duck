package dev.pinyinduck.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.ime.KeyboardUiState

/** Everything the keyboard needs to know, refreshed as one value after each keystroke. */
data class KeyboardCallbacks(
    val onKey: (KeyAction) -> Unit,
    val onSelectCandidate: (Candidate) -> Unit,
    val onToggleScript: () -> Unit,
    val onToggleExpanded: () -> Unit,
    val onClear: () -> Unit,
    /**
     * A long press on a strip candidate or a card in the Expanded candidate list: open the
     * Candidate detail bubble for it, or switch it there.
     */
    val onShowDetail: (Candidate) -> Unit = {},
    /**
     * Moves the highlight to a candidate without committing it, so the strip can keep the
     * highlight on screen after a swipe (#89).
     */
    val onHighlight: (Candidate) -> Unit = {},
    /**
     * A long press on one word's block in a Sentence candidate's card (#46): open the Candidate
     * detail for that candidate, scrolled to the word at the index.
     */
    val onShowWordDetail: (Candidate, Int) -> Unit = { sentence, _ -> onShowDetail(sentence) },
    /** Move the editor's cursor this many characters, negative to the left (#160); whether it could. */
    val onMoveCursor: (Int) -> Boolean = { false },
    /** Close the Candidate detail bubble, e.g. after a tap on the app area. */
    val onCloseDetail: () -> Unit = {},
    /**
     * A tap on one word's block in a Sentence candidate's card (#47): open the word menu for the
     * candidate and the word at the index, or close it if it is open there.
     */
    val onOpenWordMenu: (Candidate, Int) -> Unit = { _, _ -> },
    /** A chip in the word menu: fix this alternative in the sentence in place of the word. */
    val onSwapWord: (Candidate) -> Unit = {},
    /** The word menu's "Commit through" chip, for the candidate and word it is open on. */
    val onCommitThrough: (Candidate, Int) -> Unit = { _, _ -> },
)

/**
 * The keyboard: a composition bar and candidate area above the keys.
 *
 * Layout follows the roadmap's split between a primary candidate strip and an expanded
 * view, except that the strip scrolls rather than showing only the top three. A broad
 * syllable like `ta` has 1,476 candidates, and a strip that scrolls has them all.
 *
 * The bottom inset is the keyboard's own navigation bar, not the device's: an IME window
 * draws the switch-keyboard globe and the hide-keyboard arrow over its content rather than
 * taking space for them, so the keys have to stop short themselves.
 *
 * The device navigation bar inset is not a reliable measure of those icons: on gesture
 * navigation it is far shorter than the icons' touch targets, which is what left them
 * overlapping the comma and period keys. A fixed buffer sized to the icons' touch target
 * clears them on every navigation mode.
 */
@Composable
fun PinyinDuckKeyboard(
    state: KeyboardUiState,
    callbacks: KeyboardCallbacks,
    modifier: Modifier = Modifier,
) {
    // The globe/hide icons are drawn over the keyboard rather than reserving space, and
    // their touch targets are taller than the gesture navigation bar inset reports, so
    // take the larger of the device navigation bar and a fixed 48 dp buffer.
    val density = LocalDensity.current
    val bottomBuffer =
        with(density) {
            maxOf(WindowInsets.navigationBars.getBottom(this), 48.dp.toPx().toInt()).toDp()
        }

    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    // On its side a phone has little height, so the keyboard is capped to leave the app some,
    // and the composition bar and the strip share one row (#161). The Expanded candidate list is
    // sized by the window instead, with the keys hidden.
    val compact = landscape && !state.expanded
    val cap = if (compact) (configuration.screenHeightDp * LANDSCAPE_MAX_HEIGHT).dp else Dp.Infinity

    Column(
        modifier =
            modifier
                .heightIn(max = cap)
                .fillMaxWidth()
                // The background is drawn before the padding, so the keyboard colour reaches
                // into the strip below the keys rather than leaving the window background there.
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(bottom = bottomBuffer),
    ) {
        // The composition bar stays in both views, so the pinyin being typed, 简/繁, the
        // collapse control and ✕ are there whichever way the candidates are shown (#97).
        if (compact) {
            CompositionBar(state, callbacks) { CandidateStrip(state, callbacks, it) }
        } else {
            CompositionBar(state, callbacks)
            if (state.expanded) ExpandedCandidates(state, callbacks) else CandidateStrip(state, callbacks)
        }

        // A landscape phone has no room for the keys and the Expanded candidate list together:
        // the keyboard would fill the window and the app would hide it. The keys come back
        // when the list closes.
        if (!(state.expanded && landscape)) {
            // On a phone's side a fifth row would leave none of them tall enough to hit; the
            // digits are still there by holding q to p.
            val numberRow =
                LocalKeyboardPreferences.current.numberRow && !(landscape && configuration.screenHeightDp < SHORT_SCREEN_DP)
            KeyboardGrid(state, callbacks, Modifier.weight(1f, fill = false), squeezed = compact, numberRow = numberRow)
        }
    }
}

/** Below this a screen is a phone's on its side, by Android's own window size classes. */
private const val SHORT_SCREEN_DP = 480

/** The most of a landscape screen's height the keyboard takes with the strip showing. */
private const val LANDSCAPE_MAX_HEIGHT = 0.55f
