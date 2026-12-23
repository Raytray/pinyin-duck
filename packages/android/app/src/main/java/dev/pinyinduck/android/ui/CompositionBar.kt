package dev.pinyinduck.android.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pinyinduck.android.R
import dev.pinyinduck.android.engine.ScriptType
import dev.pinyinduck.android.ime.KeyboardUiState

/** The narrowest composition bar that shows the tone keys and still leaves the pinyin readable (#95). */
private val TONE_KEYS_MIN_BAR_WIDTH = 360.dp

/** The height of every control in the bar, and the width of all but the narrow ones (#156). */
private val BAR_TARGET = 48.dp
private val NARROW_BUTTON_WIDTH = 40.dp

/** The most of a shared row the pinyin takes from the candidates. */
private val SHARED_PINYIN_WIDTH = 140.dp

@Composable
internal fun CompositionBar(
    state: KeyboardUiState,
    callbacks: KeyboardCallbacks,
    /** The candidate strip, where the bar and the strip share one row (#161). */
    strip: (@Composable (Modifier) -> Unit)? = null,
) = BoxWithConstraints {
    // The tone keys take about 160 dp, so on a narrower bar they would squeeze the pinyin out of
    // sight; the digits on ?123 still work there.
    val tones =
        maxWidth >= TONE_KEYS_MIN_BAR_WIDTH &&
            showsToneRow(state.layout, state.buffer.isNotEmpty(), state.direct, state.english, state.expanded)
    val feedback = rememberKeyFeedback()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                // A shared row is the strip's height before there is a strip in it, so the first
                // key typed does not make the keyboard taller.
                .then(if (strip != null) Modifier.height(maxOf(BAR_TARGET, stripHeight())) else Modifier)
                .padding(horizontal = if (tones) 2.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            when {
                state.dictionaryError != null -> HintText(state.dictionaryError)
                // Checked before `loading`, because the buffer is the more specific fact and
                // it is the one the user is looking for. The session accepts letters while
                // the dictionary is still mapping, so a composition can be in progress with
                // the load unfinished, and showing the loading hint then would hide the
                // pinyin the user just typed behind a message about the dictionary.
                state.buffer.isNotEmpty() ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.buffer,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 18.sp,
                            maxLines = 1,
                            softWrap = false,
                            // The newest letters are the ones being checked.
                            overflow = TextOverflow.StartEllipsis,
                            modifier =
                                if (strip ==
                                    null
                                ) {
                                    Modifier.weight(1f, fill = false)
                                } else {
                                    Modifier.widthIn(max = SHARED_PINYIN_WIDTH)
                                },
                        )
                        // The list's own header used to say this; here it costs no extra row,
                        // which the bubble needs on a short window (#22).
                        if (state.expanded) {
                            Text(
                                text = "  ${matchCountLabel(state.candidates.size, state.total)}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        strip?.invoke(Modifier.padding(start = 6.dp).weight(1f))
                    }
                state.loading -> HintText(stringResource(R.string.loading_dictionary))
                // Only the first few uses explain how to type (#163).
                state.showHint -> HintText(stringResource(R.string.idle_hint))
            }
        }

        val buttonWidth = if (tones) NARROW_BUTTON_WIDTH else BAR_TARGET
        // The tone marks sit in the bar rather than in a row of their own: a row above the letters
        // would make the keyboard taller as soon as a letter is typed, and the app behind it would
        // jump (#95, #36).
        if (tones) {
            toneRow.forEachIndexed { i, key ->
                ToneKey(key, tone = i + 1) {
                    feedback.press(key.action)
                    callbacks.onKey(key.action)
                }
            }
        } else {
            // The tone keys take its place while composing; ▴ opens a list that has it again.
            IconLabel(
                text = if (state.script == ScriptType.TRADITIONAL) "繁" else "简",
                description = stringResource(R.string.cd_script_toggle),
                state =
                    stringResource(
                        if (state.script == ScriptType.TRADITIONAL) {
                            R.string.settings_script_traditional
                        } else {
                            R.string.settings_script_simplified
                        },
                    ),
                onClick = callbacks.onToggleScript,
            )
        }
        IconButton(
            width = buttonWidth,
            icon = if (state.expanded) R.drawable.ic_keyboard_arrow_down else R.drawable.ic_keyboard_arrow_up,
            description =
                stringResource(if (state.expanded) R.string.cd_collapse_candidates else R.string.cd_expand_candidates),
            onClick = callbacks.onToggleExpanded,
        )
        IconButton(
            width = buttonWidth,
            icon = R.drawable.ic_close,
            description = stringResource(R.string.cd_clear_composition),
            onClick = callbacks.onClear,
            enabled = state.buffer.isNotEmpty(),
        )
    }
}

/**
 * A hint in the composition bar. Its line height is set so that two lines fit within the bar's
 * 48 dp buttons: with the theme's 24 sp a wrapped hint made the bar taller before typing than
 * while composing, and the keyboard shrank on the first key.
 */
@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** One tone mark in the composition bar: 40 dp wide, so that five fit beside the pinyin. */
@Composable
private fun ToneKey(
    key: KeySpec,
    tone: Int,
    onClick: () -> Unit,
) {
    val description = stringResource(requireNotNull(key.description), tone)
    Box(
        modifier =
            Modifier
                .size(width = NARROW_BUTTON_WIDTH, height = BAR_TARGET)
                .clickable(onClick = onClick)
                .semantics { contentDescription = description }
                .padding(horizontal = 1.dp, vertical = 4.dp)
                .background(MaterialTheme.colorScheme.surfaceBright, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = key.label, color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp)
    }
}

/** A button of the bar drawn as a character: 简 or 繁. */
@Composable
private fun IconLabel(
    text: String,
    description: String,
    state: String,
    onClick: () -> Unit,
) = BarButton(description, onClick, enabled = true, width = BAR_TARGET, state = state) { color ->
    Text(text = text, color = color, fontSize = 15.sp)
}

/** A button of the bar drawn as a symbol. */
@Composable
private fun IconButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    width: Dp,
    enabled: Boolean = true,
) = BarButton(description, onClick, enabled, width) { color -> SymbolIcon(icon, tint = color, size = 20.sp) }

/** A button [width] wide and [BAR_TARGET] high to the finger, drawn smaller inside that. */
@Composable
private fun BarButton(
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
    width: Dp,
    state: String? = null,
    content: @Composable (Color) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier =
            Modifier
                .size(width = width, height = BAR_TARGET)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = description
                    if (state != null) stateDescription = state
                }.padding(horizontal = 3.dp, vertical = 7.dp)
                .background(if (enabled) colors.secondaryContainer else colors.surfaceBright, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        content(if (enabled) colors.onSecondaryContainer else colors.onSurface.copy(alpha = DISABLED_ALPHA))
    }
}

/**
 * The match count shown while the Expanded list is open. The session fetches at most
 * [PinyinDuckSession.FETCH_LIMIT] candidates, so when [total] is larger the list holds only
 * [listed] of them, and the label says so rather than promising [total] cards to scroll to.
 */
@Composable
private fun matchCountLabel(
    listed: Int,
    total: Int,
): String =
    if (listed < total && total > 1) {
        pluralStringResource(R.plurals.match_count_partial, total, listed, total)
    } else {
        pluralStringResource(R.plurals.match_count, total, total)
    }
