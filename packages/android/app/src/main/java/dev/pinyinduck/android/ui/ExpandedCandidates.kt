package dev.pinyinduck.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.ime.KeyboardUiState

/**
 * The full candidate list with the English definitions.
 *
 * This is the point of the app: `你` and `泥` both read `nǐ`/`ní` and mean nothing alike, so
 * the gloss next to each character is what stops a learner picking the wrong one.
 *
 * It sits under the composition bar, which stays on screen, so the collapse control, 简/繁 and ✕
 * are the same as in the strip view (#97). The list scrolls rather than pages, so the session's
 * up to [PinyinDuckSession.FETCH_LIMIT] candidates all stay reachable.
 *
 * While a Candidate detail bubble is open the list shrinks to about a row, scrolled to the card
 * the bubble is for, so the keyboard is shorter and the bubble has room above it (#22); it comes
 * back to full height when the bubble closes. The insets stay at the full-height top
 * meanwhile (see [KeyboardWindow]), so the host app does not move.
 */
@Composable
internal fun ExpandedCandidates(
    state: KeyboardUiState,
    callbacks: KeyboardCallbacks,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(6.dp),
    ) {
        val gridState = rememberLazyGridState()
        val detailIndex = state.detailIndex
        // Where the list was scrolled to before the bubble opened, so closing it puts the list
        // back there instead of leaving it on the card the bubble was for, which could scroll
        // a Sentence card at the top out of view (#97).
        var scrollBeforeDetail by remember { mutableStateOf<Pair<Int, Int>?>(null) }
        LaunchedEffect(detailIndex) {
            if (detailIndex != null) {
                if (scrollBeforeDetail == null) {
                    scrollBeforeDetail = gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                }
                // The list has just shrunk under the bubble; keep the card it is for in view.
                withFrameNanos {}
                if (!gridState.layoutInfo.showsWhole(detailIndex)) gridState.scrollToItem(detailIndex)
            } else {
                // Cleared only once the restore has run: a bubble reopened during the frame
                // wait cancels this effect, and the saved position must survive that.
                scrollBeforeDetail?.let { (index, offset) ->
                    withFrameNanos {}
                    gridState.scrollToItem(index, offset)
                    scrollBeforeDetail = null
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.height(if (state.detailOpen) EXPANDED_LIST_HEIGHT_UNDER_DETAIL else EXPANDED_LIST_HEIGHT),
        ) {
            itemsIndexed(
                items = state.candidates,
                // A Sentence candidate is a full-width card spanning both columns (#36).
                span = { _, candidate -> GridItemSpan(if (candidate.isSentence) maxLineSpan else 1) },
            ) { index, candidate ->
                // Keyed inside the item, not by a list key, which would also anchor the scroll.
                key(candidate.hanzi) {
                    if (candidate.isSentence) {
                        SentenceCard(
                            sentence = candidate,
                            index = index,
                            selected = index == state.selectedIndex,
                            onClick = { callbacks.onSelectCandidate(candidate) },
                            onShowDetail = { callbacks.onShowDetail(candidate) },
                            onShowWordDetail = { word -> callbacks.onShowWordDetail(candidate, word) },
                            menu = state.wordMenu?.takeIf { it.index == index },
                            fixedWords = state.fixedWords,
                            onOpenWordMenu = { word -> callbacks.onOpenWordMenu(candidate, word) },
                            onSwapWord = callbacks.onSwapWord,
                            onCommitThrough = { word -> callbacks.onCommitThrough(candidate, word) },
                        )
                    } else {
                        CandidateCard(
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
}

/** The Expanded candidate list's height: three rows of cards, give or take. */
private val EXPANDED_LIST_HEIGHT = 196.dp

/**
 * Its height while the Candidate detail bubble is open: about one row, so the bubble gets the
 * rest (#22). At full height a landscape phone has no room above the keyboard at all.
 */
private val EXPANDED_LIST_HEIGHT_UNDER_DETAIL = 72.dp

/** Whether the item at [index] is laid out with no part of it scrolled off. */
private fun LazyGridLayoutInfo.showsWhole(index: Int): Boolean {
    val item = visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset.y >= viewportStartOffset && item.offset.y + item.size.height <= viewportEndOffset
}

@Composable
private fun CandidateCard(
    candidate: Candidate,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) = DetailLongPressTimeout {
    val colors = MaterialTheme.colorScheme
    val primaryText = if (selected) colors.onSecondaryContainer else colors.onSurface
    val secondaryText = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Column(
        modifier =
            Modifier
                .padding(3.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) colors.secondaryContainer else colors.surfaceBright)
                .opensCandidateDetail(index, onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = candidate.hanzi,
                color = primaryText,
                fontSize = 21.sp,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = candidate.pinyinMarks,
                color = secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = candidate.shortGloss,
            color = secondaryText,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
