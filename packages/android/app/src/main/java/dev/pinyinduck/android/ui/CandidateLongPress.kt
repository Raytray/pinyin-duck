package dev.pinyinduck.android.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dev.pinyinduck.android.R

/**
 * A candidate that commits on tap and opens its Candidate detail on long press: a strip
 * candidate or a card in the Expanded candidate list.
 *
 * TalkBack users get the detail as a named custom action as well (#11), since a timed press is
 * not something they can discover; the long-click label names the same thing for the
 * double-tap-hold. It is also the bubble's [detailAnchor]. Call it inside
 * [DetailLongPressTimeout] for the long press to take [DETAIL_LONG_PRESS_MILLIS].
 */
internal fun Modifier.opensCandidateDetail(
    index: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier =
    composed {
        val showDetails = stringResource(R.string.show_details)
        semantics {
            customActions =
                listOf(
                    CustomAccessibilityAction(showDetails) {
                        onLongClick()
                        true
                    },
                )
        }.detailAnchor(index)
            .combinedClickable(onLongClickLabel = showDetails, onLongClick = onLongClick, onClick = onClick)
    }

/** How long a press on a candidate takes to open its Candidate detail (#5): about half a second. */
internal const val DETAIL_LONG_PRESS_MILLIS = 450L

/**
 * Gives [content]'s long presses [DETAIL_LONG_PRESS_MILLIS] instead of the platform's timeout,
 * which is 400 or 500 ms depending on the Android version. Scoped to one candidate so the keys
 * keep the platform's.
 */
@Composable
internal fun DetailLongPressTimeout(content: @Composable () -> Unit) {
    val platform = LocalViewConfiguration.current
    val configuration =
        remember(platform) {
            object : ViewConfiguration by platform {
                override val longPressTimeoutMillis = DETAIL_LONG_PRESS_MILLIS
            }
        }
    CompositionLocalProvider(LocalViewConfiguration provides configuration, content = content)
}
