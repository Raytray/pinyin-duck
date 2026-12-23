package dev.pinyinduck.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.pinyinduck.android.R
import dev.pinyinduck.android.ime.KeyboardUiState

/** Whether a finger is on the key, which a test reads in place of its colour. */
internal val KeyPressedKey = SemanticsPropertyKey<Boolean>("KeyPressed")

/** The preview bubble above a pressed letter key (#100). */
internal const val KEY_PREVIEW_TAG = "keyPreview"

@Composable
internal fun KeyboardGrid(
    state: KeyboardUiState,
    callbacks: KeyboardCallbacks,
    modifier: Modifier = Modifier,
    /** Whether the rows share what height there is, in a keyboard that is capped (#161). */
    squeezed: Boolean = false,
    /** Whether the letters have a row of digits above them. */
    numberRow: Boolean = false,
) {
    val rowHeight =
        LocalKeyboardPreferences.current.height.rowDp
            .dp
    // Remembered, so that a keystroke or a new candidate leaves the keys it does not change alone.
    val rows =
        remember(state.layout, state.shift, state.direct, state.english, state.enterLabel, numberRow) {
            keyRows(state.layout, state.shift, state.direct, state.english, state.enterLabel, numberRow)
        }

    val touch = remember { KeyTouchState() }
    val currentRows by rememberUpdatedState(rows)
    val feedback = rememberKeyFeedback()

    // Long-press on space switches 中文 / English (#101); not in a direct field, which is Latin
    // already and whose space bar says "space".
    fun longPress(key: KeySpec): (() -> Unit)? =
        if (key.action is KeyAction.Space && !state.direct) {
            { callbacks.onKey(KeyAction.ToggleEnglish) }
        } else {
            null
        }

    val actions by rememberUpdatedState(
        KeyTouchActions(
            onKey = callbacks.onKey,
            onDown = feedback::press,
            longPress = ::longPress,
            onSlide = { steps -> if (callbacks.onMoveCursor(steps)) feedback.tick() },
        ),
    )

    // A popup belongs to the field, the keys and the composition it was opened over.
    LaunchedEffect(state.field, state.layout, state.direct, state.english, state.expanded, state.buffer) { touch.popup = null }

    Box(modifier) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .onGloballyPositioned { touch.grid = it }
                    // Before the padding, so the keys at the edges reach the edges of the screen.
                    .keyTouches(
                        touch,
                        keySpec = { currentRows.getOrNull(it.row)?.getOrNull(it.column) },
                        actions = { actions },
                    ).padding(if (squeezed) 2.dp else 3.dp),
            verticalArrangement = Arrangement.spacedBy(if (squeezed) 3.dp else 5.dp),
        ) {
            // A squeezed key has no room to grow its label: the large text setting would cut it off.
            val density = LocalDensity.current
            val keyDensity = if (squeezed) Density(density.density, fontScale = 1f) else density
            CompositionLocalProvider(LocalDensity provides keyDensity) {
                rows.forEachIndexed { index, row ->
                    // The middle letter row has nine keys against ten, so inset it to sit under the
                    // row above rather than stretching its keys out of alignment.
                    val middle = if (numberRow) 2 else 1
                    val inset = if (state.layout == KeyLayout.LETTERS && index == middle) 6.dp else 0.dp
                    Row(
                        modifier =
                            Modifier
                                .then(if (squeezed) Modifier.weight(1f, fill = false) else Modifier)
                                .fillMaxWidth()
                                .padding(horizontal = inset),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        row.forEachIndexed { column, key ->
                            val isShift = key.action is KeyAction.Shift
                            val at = KeyPosition(index, column)
                            DisposableEffect(at) { onDispose { touch.remove(at) } }
                            KeyboardKey(
                                key = key,
                                pressed = touch.pressed[at],
                                // Shift says whether it is on, and a second, locked look for caps lock (#100).
                                toggled = isShift && state.shift,
                                capsLockMark = isShift && state.capsLock,
                                stateDescription =
                                    if (isShift) {
                                        stringResource(
                                            when {
                                                state.capsLock -> R.string.caps_lock_on
                                                state.shift -> R.string.shift_on
                                                else -> R.string.shift_off
                                            },
                                        )
                                    } else {
                                        null
                                    },
                                onPress = { callbacks.onKey(key.action) },
                                onLongPress = longPress(key),
                                onAlternate = { callbacks.onKey(it.action) },
                                onShowAlternates = { touch.popup = KeyPopup(at, key.alternates) },
                                height = rowHeight,
                                modifier = Modifier.onGloballyPositioned { touch.place(at, it) },
                            )
                        }
                    }
                }
            }
        }
        AlternatesPopup(
            touch,
            onPick = {
                touch.popup = null
                callbacks.onKey(it.action)
            },
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
private fun RowScope.KeyboardKey(
    key: KeySpec,
    /** What the key was when the finger now on it landed, or null with no finger on it. */
    pressed: KeySpec?,
    onPress: () -> Unit,
    onLongPress: (() -> Unit)?,
    onAlternate: (KeySpec) -> Unit,
    onShowAlternates: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
    toggled: Boolean = false,
    capsLockMark: Boolean = false,
    stateDescription: String? = null,
) {
    val shownPressed = pressed != null

    val switchLanguage = stringResource(R.string.switch_language)
    // What a screen reader offers on top of the key itself.
    val offered = key.alternates.map { it to stringResource(R.string.type_alternate, it.label) }
    val showAlternates = stringResource(R.string.show_alternates)
    // A lit key (Enter, or Shift when on) is drawn in the primary colour.
    val lit = toggled || key.style == KeyStyle.ACCENT
    val colors = MaterialTheme.colorScheme
    val special = key.style == KeyStyle.SPECIAL
    val (background, contentColor) =
        when {
            // A tint over primary would cost the label its contrast, so a lit key changes role.
            lit && shownPressed -> colors.primaryContainer to colors.onPrimaryContainer
            lit -> colors.primary to colors.onPrimary
            // A tint over secondaryContainer is not safe in every wallpaper scheme either.
            special && shownPressed -> colors.surfaceContainerHighest to colors.onSurface
            special -> colors.secondaryContainer to colors.onSecondaryContainer
            shownPressed -> pressedContainer(colors.surfaceBright, colors.onSurface) to colors.onSurface
            else -> colors.surfaceBright to colors.onSurface
        }

    // The preview and the key are siblings in this box: the key clips itself to its rounded
    // shape, which would cut off a preview drawn inside it.
    Box(
        modifier =
            modifier
                .weight(key.width)
                .height(height)
                .zIndex(if (shownPressed) 1f else 0f),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(6.dp))
                    .background(background)
                    // Touches are read by the grid (see keyTouches); these actions are for
                    // screen readers.
                    .semantics(mergeDescendants = true) {
                        this[KeyPressedKey] = shownPressed
                        if (stateDescription != null) this.stateDescription = stateDescription
                        onClick {
                            onPress()
                            true
                        }
                        if (onLongPress != null) {
                            onLongClick(switchLanguage) {
                                onLongPress()
                                true
                            }
                            customActions =
                                listOf(
                                    CustomAccessibilityAction(switchLanguage) {
                                        onLongPress()
                                        true
                                    },
                                )
                        } else if (offered.isNotEmpty()) {
                            val only = offered.singleOrNull()
                            onLongClick(only?.second ?: showAlternates) {
                                if (only != null) onAlternate(only.first) else onShowAlternates()
                                true
                            }
                            customActions =
                                offered.map { (alternate, label) ->
                                    CustomAccessibilityAction(label) {
                                        onAlternate(alternate)
                                        true
                                    }
                                }
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            val description = key.description?.let { stringResource(it) }
            if (key.icon != null) {
                SymbolIcon(key.icon, tint = contentColor, description = description)
            } else {
                val label = key.labelRes?.let { stringResource(it) } ?: key.label
                Text(
                    text = label,
                    color = contentColor,
                    fontSize =
                        when {
                            label.length > 3 || key.action is KeyAction.Space -> 12.sp
                            // Two full-width glyphs (？！ …… ——) would fill a whole key at 18sp.
                            label.length == 2 -> 14.sp
                            else -> 18.sp
                        },
                    fontWeight = if (key.style == KeyStyle.ACCENT) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    // A field can supply any action label, so a long one is cut rather than spilling.
                    overflow = TextOverflow.Ellipsis,
                )
            }
            key.alternates.singleOrNull()?.let { alternate ->
                Text(
                    text = alternate.label,
                    color = if (shownPressed) colors.onSurface else colors.onSurfaceVariant,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 3.dp, top = 1.dp)
                            // The custom action says it; read as text it would rename the key.
                            .clearAndSetSemantics {},
                )
            }
            if (capsLockMark) {
                // A bar under the arrow tells caps lock from one-shot Shift, which has the same
                // lit key without it.
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                            .size(width = 14.dp, height = 2.dp)
                            .background(contentColor, RoundedCornerShape(1.dp)),
                )
            }
        }

        // A held letter previews its digit once that has been typed.
        if (pressed != null && (pressed.action is KeyAction.Letter || key.action is KeyAction.Letter)) KeyPreview(pressed.label)
    }
}

/**
 * The bubble above a pressed letter key, so the letter is readable around the finger (#100).
 *
 * Drawn above the key, outside its bounds (the key's parent is not clipped), so on the top row
 * it covers the candidate strip while the finger is down. Kept to 36 dp wide, about a key on a
 * 360 dp phone, so the first and last keys of a row do not push it off the screen edge.
 */
@Composable
private fun BoxScope.KeyPreview(label: String) {
    Box(
        modifier =
            Modifier
                .align(Alignment.TopCenter)
                .wrapContentSize(Alignment.TopCenter, unbounded = true)
                .offset(y = -(KEY_PREVIEW_HEIGHT + 6.dp))
                .size(KEY_PREVIEW_WIDTH, KEY_PREVIEW_HEIGHT)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 26.sp,
            maxLines = 1,
            modifier = Modifier.testTag(KEY_PREVIEW_TAG),
        )
    }
}

private val KEY_PREVIEW_WIDTH = 36.dp
private val KEY_PREVIEW_HEIGHT = 52.dp
