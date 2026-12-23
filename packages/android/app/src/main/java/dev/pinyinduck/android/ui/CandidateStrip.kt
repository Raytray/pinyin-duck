package dev.pinyinduck.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pinyinduck.android.R
import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.ime.KeyboardUiState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/** The least height of the strip, which grows with the system font size. */
private val STRIP_MIN_HEIGHT = 48.dp

/** The widest a candidate's chip gets; a longer gloss is cut short. */
private val CHIP_MAX_WIDTH = 112.dp

private val CHIP_HANZI = stripTextStyle(19.sp, HANZI_LINE)
private val CHIP_GLOSS = stripTextStyle(12.sp)

/**
 * The candidates in one row that scrolls with a swipe.
 *
 * The highlighted candidate is always in view: the strip scrolls to it when a hardware arrow
 * moves it, and when a swipe leaves it behind the highlight moves to the first candidate on
 * screen, so Space never commits one the learner cannot see (#89).
 */
@Composable
internal fun CandidateStrip(
    state: KeyboardUiState,
    callbacks: KeyboardCallbacks,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(
    modifier =
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 4.dp),
    contentAlignment = Alignment.CenterStart,
) {
    // A sentence may take more of the strip than a word, but leaves the next candidate showing.
    val sentenceWidth = maxWidth * 0.65f

    // As tall with no candidates as with them, so the keyboard keeps its height from the first
    // key typed to the last candidate picked.
    Box(modifier = Modifier.fillMaxWidth().height(stripHeight()), contentAlignment = Alignment.Center) {
        if (state.candidates.isEmpty()) {
            Text(
                text =
                    when {
                        state.buffer.isEmpty() || state.searching -> ""
                        // Not "No match": nothing has been searched yet, and telling the
                        // user their pinyin does not exist when the dictionary simply has
                        // not finished mapping is both wrong and needlessly alarming.
                        state.loading -> stringResource(R.string.loading)
                        else -> stringResource(R.string.no_match)
                    },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            CandidateRow(state, callbacks, sentenceWidth)
        }
    }
}

@Composable
private fun CandidateRow(
    state: KeyboardUiState,
    callbacks: KeyboardCallbacks,
    sentenceWidth: Dp,
) {
    val listState = rememberLazyListState()
    // The strip's own scrolls are requests, which never count as a scroll in progress: that is how
    // KeepHighlightInView tells them from the user's.
    // A new composition starts from the beginning of its candidates.
    LaunchedEffect(state.buffer) { listState.requestScrollToItem(0) }
    LaunchedEffect(state.candidates, state.selectedIndex) {
        if (state.selectedIndex < 0) return@LaunchedEffect
        withFrameNanos {}
        if (!listState.showsWhole(state.selectedIndex)) listState.requestScrollToItem(state.selectedIndex)
    }
    KeepHighlightInView(listState, state, callbacks.onHighlight)

    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(state.candidates) { index, candidate ->
            // Keyed by Hanzi, so a press does not fire on a successor. Not the list's key, which
            // would also anchor the scroll position.
            key(candidate.hanzi) {
                if (candidate.isSentence) {
                    SentenceStripSlot(
                        sentence = candidate,
                        index = index,
                        selected = index == state.selectedIndex,
                        onClick = { callbacks.onSelectCandidate(candidate) },
                        onShowAll = callbacks.onToggleExpanded,
                        onShowDetail = { callbacks.onShowDetail(candidate) },
                        modifier = Modifier.widthIn(min = STRIP_MIN_HEIGHT, max = sentenceWidth),
                    )
                } else {
                    StripCandidate(
                        candidate = candidate,
                        index = index,
                        selected = index == state.selectedIndex,
                        onClick = { callbacks.onSelectCandidate(candidate) },
                        onLongClick = { callbacks.onShowDetail(candidate) },
                    )
                }
            }
        }
    }
}

/**
 * After the user scrolls the highlight off screen, by finger, mouse wheel or screen reader,
 * highlights the first candidate on it, so that Space never commits one out of sight.
 */
@Composable
private fun KeepHighlightInView(
    listState: LazyListState,
    state: KeyboardUiState,
    onHighlight: (Candidate) -> Unit,
) {
    val selected by rememberUpdatedState(state.selectedIndex)
    val candidates by rememberUpdatedState(state.candidates)
    val highlight by rememberUpdatedState(onHighlight)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.drop(1).collectLatest { scrolling ->
            if (scrolling) return@collectLatest
            // The fling that follows a finger, if there is one, starts by now and takes over.
            withFrameNanos {}
            if (selected >= 0 && !listState.showsWhole(selected)) {
                listState.firstWhole()?.let { index -> candidates.getOrNull(index)?.let(highlight) }
            }
        }
    }
}

private fun LazyListState.showsWhole(index: Int): Boolean {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset >= layoutInfo.viewportStartOffset && item.offset + item.size <= layoutInfo.viewportEndOffset
}

private fun LazyListState.firstWhole(): Int? {
    val visible = layoutInfo.visibleItemsInfo
    return (visible.firstOrNull { showsWhole(it.index) } ?: visible.firstOrNull())?.index
}

/**
 * The height of the tallest thing the strip can hold, a candidate's two lines or a Sentence
 * candidate's three, at whatever size the system font makes them.
 */
@Composable
internal fun stripHeight(): Dp =
    with(LocalDensity.current) {
        val chip = stripLineHeight(CHIP_HANZI) + stripLineHeight(CHIP_GLOSS)
        // Each line is rounded up to whole pixels.
        maxOf(STRIP_MIN_HEIGHT, chip + 1.dp, sentenceBlockHeight() + 1.dp)
    }

/**
 * One candidate in the strip: its characters over the first sense of its definition (#92),
 * which gets the chip's whole width that way.
 */
@Composable
private fun StripCandidate(
    candidate: Candidate,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) = DetailLongPressTimeout {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier =
            Modifier
                .fillMaxHeight()
                .widthIn(min = STRIP_MIN_HEIGHT, max = CHIP_MAX_WIDTH)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.secondaryContainer else Color.Transparent)
                .opensCandidateDetail(index, onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = candidate.hanzi,
            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            style = CHIP_HANZI,
            maxLines = 1,
        )
        Text(
            text = wordGloss(candidate.shortGloss),
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            style = CHIP_GLOSS,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
