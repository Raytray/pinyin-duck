package dev.pinyinduck.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** How often a held ⌫ deletes again. */
private const val REPEAT_MILLIS = 90L

/** How far a finger on space moves before it is sliding the cursor rather than tapping. */
private val SLIDE_START = 16.dp

/** How far it then moves for each character. */
private val SLIDE_STEP = 10.dp

/** A key by its place in the grid. */
internal data class KeyPosition(
    val row: Int,
    val column: Int,
)

/** Where the keys are, and which of them have a finger on them. */
internal class KeyTouchState {
    var grid: LayoutCoordinates? = null

    /** The alternates of a held key, while they are on show (#159). */
    var popup by mutableStateOf<KeyPopup?>(null)

    private val options = mutableMapOf<Int, LayoutCoordinates>()
    private val keys = mutableMapOf<KeyPosition, LayoutCoordinates>()

    /** The keys under a finger, with what each was when the finger landed. */
    val pressed = mutableStateMapOf<KeyPosition, KeySpec>()

    fun place(
        at: KeyPosition,
        coordinates: LayoutCoordinates,
    ) {
        keys[at] = coordinates
    }

    fun remove(at: KeyPosition) {
        keys.remove(at)
    }

    fun placeOption(
        index: Int,
        coordinates: LayoutCoordinates,
    ) {
        options[index] = coordinates
    }

    fun removeOption(index: Int) {
        options.remove(index)
    }

    /** Where the key is in the grid. */
    fun bounds(at: KeyPosition): Rect? = boundsOf(keys[at])

    private fun boundsOf(coordinates: LayoutCoordinates?): Rect? {
        val grid = grid?.takeIf { it.isAttached } ?: return null
        val inside = coordinates?.takeIf { it.isAttached } ?: return null
        return grid.localBoundingBoxOf(inside, clipBounds = false)
    }

    /** The alternate under a finger that taps at [point], if there is one. */
    fun optionAt(point: Offset): Int? = options.entries.firstOrNull { boundsOf(it.value)?.contains(point) == true }?.key

    /** The alternate a finger sliding along [x] is under: the nearest, so past the ends counts. */
    fun optionNearest(x: Float): Int? =
        options.entries
            .mapNotNull { option -> boundsOf(option.value)?.let { option.key to distance(x, it.left, it.right) } }
            .minByOrNull { it.second }
            ?.first

    /**
     * The key a finger at [point] is on (#152). Every point of the grid belongs to one: first the
     * nearest row, then the nearest key in it, so the gaps are halved between their neighbours and
     * the keys at the ends of a row reach the screen edge.
     */
    fun keyAt(point: Offset): KeyPosition? {
        val placed = keys.keys.mapNotNull { at -> bounds(at)?.let { at to it } }
        val row = placed.minByOrNull { (_, key) -> distance(point.y, key.top, key.bottom) }?.first?.row
        return placed
            .filter { it.first.row == row }
            .minByOrNull { (_, key) -> distance(point.x, key.left, key.right) }
            ?.first
    }

    private fun distance(
        value: Float,
        from: Float,
        to: Float,
    ) = maxOf(from - value, value - to, 0f)
}

/** The popup over the key [at] with its [options], and the one the finger is on. */
internal data class KeyPopup(
    val at: KeyPosition,
    val options: List<KeySpec>,
    val selected: Int? = null,
)

/** What the grid's gestures can do. */
internal class KeyTouchActions(
    val onKey: (KeyAction) -> Unit,
    /** A finger has landed on a key. */
    val onDown: (KeyAction) -> Unit,
    /** What holding this key does, if anything other than repeating it. */
    val longPress: (KeySpec) -> (() -> Unit)?,
    /** A finger on space has slid this many characters, negative to the left. */
    val onSlide: (Int) -> Unit,
)

/** One finger on the grid. */
private class Finger(
    val at: KeyPosition,
    val spec: KeySpec,
    val landed: Offset,
) {
    /** Whether the key has already acted, or been given up, so lifting the finger does nothing. */
    var done = false

    /** For space, how far along the slide the cursor has been moved, or null if not sliding. */
    var slidTo: Float? = null

    /** The long press or the repeat still to come. */
    var timer: Job? = null
}

private val KeySpec.actsOnPress: Boolean
    get() =
        when (action) {
            // q to p have a digit to wait for, so they are not typed until they are lifted.
            is KeyAction.Letter -> alternates.isEmpty()
            KeyAction.Shift, is KeyAction.SwitchTo -> true
            else -> false
        }

/** A slide off one of these keeps it from acting; off any other key, what was pressed is still typed. */
private val KeySpec.cancelledBySlidingOff: Boolean
    get() = action == KeyAction.Backspace || action == KeyAction.Enter

/** The fingers on the grid and what each of them is doing. */
private class KeyGestures(
    private val state: KeyTouchState,
    private val scope: CoroutineScope,
    private val longPressMillis: Long,
    private val slop: Float,
    private val slideStart: Float,
    private val slideStep: Float,
    private val keySpec: (KeyPosition) -> KeySpec?,
    private val actions: () -> KeyTouchActions,
) {
    private val fingers = mutableMapOf<PointerId, Finger>()

    fun down(change: PointerInputChange) {
        // A tap on an alternate takes it; a touch anywhere else puts the popup away and types,
        // after the alternate that a finger still down has slid to.
        state.popup?.let { popup ->
            val option = popup.selected ?: state.optionAt(change.position)
            state.popup = null
            option?.let { pick(popup, it) }
            if (option != null && popup.selected == null) return
        }
        val at = state.keyAt(change.position) ?: return
        val spec = keySpec(at) ?: return
        val finger = Finger(at, spec, change.position)
        // A second finger means the first has finished with its key, so it acts now: thumbs that
        // overlap type in the order they landed (#153).
        fingers.values.forEach(::commit)
        fingers[change.id] = finger
        state.pressed[at] = spec
        actions().onDown(spec.action)

        // A letter with nothing to wait for is typed as the finger lands, and so are the keys that
        // change what the next finger types.
        if (spec.actsOnPress) {
            commit(finger)
            return
        }
        val longPress = actions().longPress(spec)
        val repeats = spec.action == KeyAction.Backspace
        if (!repeats && longPress == null && spec.alternates.isEmpty()) return
        finger.timer =
            scope.launch {
                delay(longPressMillis)
                finger.done = true
                if (longPress != null) {
                    longPress()
                } else if (!repeats) {
                    hold(finger)
                }
                while (repeats && isActive) {
                    actions().onKey(KeyAction.Backspace)
                    delay(REPEAT_MILLIS)
                }
            }
    }

    /** A key with one alternate types it; one with several offers them. */
    private fun hold(finger: Finger) {
        val only = finger.spec.alternates.singleOrNull()
        if (only != null) {
            // The preview shows what was typed.
            state.pressed[finger.at] = only
            actions().onKey(only.action)
        } else {
            state.popup = KeyPopup(finger.at, finger.spec.alternates)
        }
    }

    private fun pick(
        popup: KeyPopup,
        option: Int,
    ) {
        popup.options.getOrNull(option)?.let {
            actions().onDown(it.action)
            actions().onKey(it.action)
        }
    }

    fun move(change: PointerInputChange) {
        val finger = fingers[change.id] ?: return
        if (finger.spec.action == KeyAction.Space) {
            // A finger on the move is not holding space, even before it has gone far enough to
            // slide, or a slow drag would switch the language on its way (#160).
            if ((change.position - finger.landed).getDistance() > slideStart / 2) finger.timer?.cancel()
            slide(finger, change.position.x)
            return
        }
        val popup = state.popup?.takeIf { it.at == finger.at }
        if (popup != null) {
            // Only a finger that has moved chooses: one that just lifts leaves the popup up.
            val slid = (change.position - finger.landed).getDistance() > slop
            val below = state.bounds(finger.at)?.let { change.position.y > it.bottom } ?: true
            val choice = if (slid && !below) state.optionNearest(change.position.x) else null
            state.popup = popup.copy(selected = choice)
            return
        }
        // Most keys have acted by now, and where their finger goes no longer matters.
        if (finger.done && !finger.spec.cancelledBySlidingOff) return
        if (state.keyAt(change.position) == finger.at) return
        if (finger.spec.cancelledBySlidingOff) {
            giveUp(finger)
        } else {
            // The finger has left the key, so it is no longer holding it for its long press.
            finger.timer?.cancel()
        }
    }

    /** A drag along space moves the cursor, and then types no space (#160). */
    private fun slide(
        finger: Finger,
        x: Float,
    ) {
        var from = finger.slidTo
        if (from == null) {
            val moved = x - finger.landed.x
            // Once the key has acted, by its long press or a second finger, it is not slid.
            if (finger.done || abs(moved) < slideStart) return
            finger.done = true
            finger.timer?.cancel()
            // The first character goes as the slide starts.
            from = finger.landed.x + sign(moved) * (slideStart - slideStep)
        }
        val steps = ((x - from) / slideStep).toInt()
        finger.slidTo = from + steps * slideStep
        if (steps != 0) actions().onSlide(steps)
    }

    fun up(change: PointerInputChange) {
        val finger = fingers.remove(change.id) ?: return
        // A cancelled gesture arrives as a release that is already consumed.
        if (!change.isConsumed) {
            commit(finger)
            val popup = state.popup?.takeIf { it.at == finger.at }
            val choice = popup?.selected
            if (popup != null && choice != null) {
                state.popup = null
                pick(popup, choice)
            }
        }
        finger.timer?.cancel()
        state.pressed.remove(finger.at)
    }

    private fun commit(finger: Finger) {
        if (finger.done) return
        finger.done = true
        finger.timer?.cancel()
        actions().onKey(finger.spec.action)
    }

    private fun giveUp(finger: Finger) {
        finger.done = true
        finger.timer?.cancel()
        state.pressed.remove(finger.at)
    }

    fun clear() {
        fingers.values.forEach { giveUp(it) }
        fingers.clear()
        state.popup = null
    }
}

/**
 * The one gesture handler of the key grid. The keys draw themselves and describe themselves to
 * screen readers; every touch is read here, so that a finger between two keys still types and
 * fingers that overlap act in the order they landed.
 */
internal fun Modifier.keyTouches(
    state: KeyTouchState,
    keySpec: (KeyPosition) -> KeySpec?,
    actions: () -> KeyTouchActions,
): Modifier =
    pointerInput(state) {
        coroutineScope {
            val gestures =
                KeyGestures(
                    state,
                    this,
                    viewConfiguration.longPressTimeoutMillis,
                    viewConfiguration.touchSlop,
                    SLIDE_START.toPx(),
                    SLIDE_STEP.toPx(),
                    keySpec,
                    actions,
                )
            try {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { change ->
                            when {
                                change.changedToDownIgnoreConsumed() -> gestures.down(change)
                                change.changedToUpIgnoreConsumed() -> gestures.up(change)
                                else -> gestures.move(change)
                            }
                            change.consume()
                        }
                    }
                }
            } finally {
                gestures.clear()
            }
        }
    }
