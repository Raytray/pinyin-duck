package dev.pinyinduck.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** The popup of a held key's alternates (#159). */
internal const val ALTERNATES_TAG = "alternates"

/**
 * The alternates of a held key, in a row above it and pushed inwards where that would leave the
 * window. The finger slides to one, or lifts and taps one; the grid reads both, and the click
 * here is for screen readers.
 */
@Composable
internal fun AlternatesPopup(
    state: KeyTouchState,
    onPick: (KeySpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val popup = state.popup ?: return
    val key = state.bounds(popup.at) ?: return
    val colors = MaterialTheme.colorScheme

    Layout(
        modifier = modifier,
        content = {
            Row(
                modifier =
                    Modifier
                        .testTag(ALTERNATES_TAG)
                        .shadow(4.dp, RoundedCornerShape(8.dp))
                        .background(colors.surfaceContainerHighest, RoundedCornerShape(8.dp))
                        .padding(4.dp),
            ) {
                popup.options.forEachIndexed { index, option ->
                    val chosen = index == popup.selected
                    DisposableEffect(index) { onDispose { state.removeOption(index) } }
                    Box(
                        modifier =
                            Modifier
                                .size(width = 40.dp, height = 48.dp)
                                .onGloballyPositioned { state.placeOption(index, it) }
                                .background(if (chosen) colors.primary else colors.surfaceContainerHighest, RoundedCornerShape(6.dp))
                                .semantics(mergeDescendants = true) {
                                    selected = chosen
                                    onClick {
                                        onPick(option)
                                        true
                                    }
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = option.label, color = if (chosen) colors.onPrimary else colors.onSurface, fontSize = 20.sp)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val row = measurables.single().measure(Constraints())
        layout(constraints.maxWidth, constraints.maxHeight) {
            val x = (key.center.x - row.width / 2).roundToInt().coerceIn(0, (constraints.maxWidth - row.width).coerceAtLeast(0))
            row.place(x, key.top.roundToInt() - row.height - 4.dp.roundToPx())
        }
    }
}
