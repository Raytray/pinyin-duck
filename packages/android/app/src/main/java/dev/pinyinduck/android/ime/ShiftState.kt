package dev.pinyinduck.android.ime

/**
 * Shift as a phone keyboard has it (#100): off, on for the next letter only, or caps lock.
 *
 * [shift] is whether letters are drawn and typed upper case, so caps lock has it set too; the
 * keys only ever read that, and [capsLock] is what decides whether a letter drops it.
 */
internal data class ShiftState(
    val shift: Boolean = false,
    val capsLock: Boolean = false,
) {
    /**
     * The state after a tap on ⇧, [sinceLastTapMillis] after the previous tap (null for the
     * first). A second tap soon after the first is the double tap that locks caps; later, it
     * turns Shift off again; and in caps lock any tap turns it off.
     */
    fun tapped(sinceLastTapMillis: Long?): ShiftState =
        when {
            capsLock -> ShiftState()
            shift && sinceLastTapMillis != null && sinceLastTapMillis <= DOUBLE_TAP_MILLIS -> ShiftState(shift = true, capsLock = true)
            shift -> ShiftState()
            else -> ShiftState(shift = true)
        }

    /** One-shot Shift ends with the letter it capitalised; caps lock stays. */
    fun afterLetter(): ShiftState = if (capsLock) this else ShiftState()

    companion object {
        /** How soon the second tap has to follow the first to count as a double tap. */
        const val DOUBLE_TAP_MILLIS = 400L
    }
}
