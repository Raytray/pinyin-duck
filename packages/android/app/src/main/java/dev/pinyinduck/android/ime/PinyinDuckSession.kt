package dev.pinyinduck.android.ime

import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.engine.FixedWord
import dev.pinyinduck.android.engine.PinyinDuckEngine
import dev.pinyinduck.android.engine.ScriptType
import dev.pinyinduck.android.engine.SearchOptions
import dev.pinyinduck.android.engine.SearchResult
import dev.pinyinduck.android.engine.toFixedWord
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask

/** Where searches run: on [worker], with each result handed back to the session on [main]. */
class SearchThreads(
    val worker: Executor,
    val main: Executor,
)

/**
 * The composition state machine: what the letters typed so far mean, which candidate is
 * highlighted, and what a key press does to the editor.
 *
 * Deliberately free of Android types. The editor is reached only through [TextSink] and
 * every decision here is a pure function of the buffer, so the rules can be tested
 * directly instead of through a keyboard.
 *
 * The pinyin being composed is held in the editor's *composing region* via
 * [TextSink.setComposingText], the way a phone keyboard shows `nihao` underlined and then
 * replaces it with 你好. That keeps what the user sees identical to what [buffer] holds,
 * and it tells the editor the text is in progress — so autocorrect leaves it alone and the
 * standard underline is shown. Committing finalises the region.
 *
 * The dictionary is *not* a constructor argument. Mapping it is real I/O on a background
 * thread, and the keyboard is on screen and being tapped long before that finishes, so the
 * session has to exist without one and have it arrive later via [onDictionaryReady]. A
 * session with no dictionary still composes: letters reach the editor and [buffer] grows.
 * It simply cannot rank anything yet, and [onDictionaryReady] ranks the backlog the moment
 * it can.
 *
 * A search can take far longer than a key press should (90 ms for `s` on a Pixel 6), so with
 * [threads] it runs in the background and [buffer] is ahead of [candidates] until it lands
 * ([isSearching]). A result for an outdated query is dropped, and anything that acts on a
 * candidate waits for the current one first. Without [threads] the search runs in place.
 */
class PinyinDuckSession(
    private val sink: TextSink,
    script: ScriptType = ScriptType.SIMPLIFIED,
    private val threads: SearchThreads? = null,
) {
    /** Called after every state change so a UI can refresh. */
    var onChange: (() -> Unit)? = null

    /** Called when a key is ignored because the composition is [MAX_BUFFER_LENGTH] long. */
    var onLimitReached: (() -> Unit)? = null

    /** The dictionary to rank against, or null until [onDictionaryReady] installs one. */
    private var engine: PinyinDuckEngine? = null

    /**
     * The background search for the current query, until its result is applied. It is cancelled
     * when the composition moves on, so one that has not started is skipped.
     */
    private var pending: FutureTask<SearchResult>? = null

    /** Whether [candidates] are still those of an earlier query. */
    val isSearching: Boolean get() = pending != null

    /** Whether the dictionary has arrived, so a composition can be ranked. */
    val isReady: Boolean get() = engine != null

    var script: ScriptType = script
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    /** The pinyin typed so far, which is also what is sitting in the editor. */
    var buffer: String = ""
        private set

    /** Ranked candidates for [buffer]. Empty while nothing is composed. */
    var candidates: List<Candidate> = emptyList()
        private set

    /** Candidates available in total, which can exceed [candidates] by [FETCH_LIMIT]. */
    var total: Int = 0
        private set

    /** Index into [candidates] of the highlighted one, or -1 when there is none. */
    var selectedIndex: Int = -1
        private set

    val isComposing: Boolean get() = buffer.isNotEmpty()

    /**
     * Whether keys skip composition and go straight to the editor, as in a password, email
     * or number field (see [FieldPolicy]).
     *
     * While set, letters and digits are committed as typed, case included, so nothing ever
     * enters [buffer] and no candidates are ranked: a password is never shown as composing
     * text or offered back as a suggestion. Turning it on drops any composition in progress
     * without touching the editor, the same as [reset].
     */
    var direct: Boolean = false
        set(value) {
            field = value
            if (value && isComposing) reset()
        }

    /**
     * Whether the learner has switched to English mode (#101): letters and digits are typed as
     * Latin text, case included, with no composition or candidates, so "Starbucks" goes in as
     * typed instead of being read as pinyin. Space then only inserts a space.
     *
     * Unlike [direct], which the field imposes, this is the learner's choice, and it is
     * ignored in a direct field (already Latin). Turning it on finishes any composition the way
     * punctuation does, so the pinyin typed so far is not lost.
     */
    var english: Boolean = false
        set(value) {
            if (field == value) return
            if (value) finishComposition()
            field = value
            notifyChanged()
        }

    /** Whether letters and digits go to the editor as typed, from the field or the learner. */
    private val typesLatin: Boolean get() = direct || english

    /**
     * The Fixed words the learner has chosen in the Sentence candidate being composed (#37),
     * passed with every search, since the engine keeps no state. They last while the learner
     * types on ([carryFixedWords] drops one a Backspace reaches into), and go on every commit,
     * on cancelling, and on [dropFixedWords].
     */
    var fixedWords: List<FixedWord> = emptyList()
        private set

    /**
     * The word menu's alternatives for word [word] of the Sentence candidate at [index]: every
     * entry on the same span of the query, in word-candidate order. Empty when that is not a
     * word of a Sentence candidate (the leftover pinyin of a partial one is not a word).
     * [index] is into the current [candidates]; see [indexOfCurrent].
     */
    fun wordAlternatives(
        index: Int,
        word: Int,
    ): List<Candidate> {
        val span =
            candidates
                .getOrNull(index)
                ?.words
                ?.getOrNull(word)
                ?.span ?: return emptyList()
        val engine = engine ?: return emptyList()
        return engine.alternativesForSpan(buffer, span, script)
    }

    /**
     * Fixes [alternative] (one of [wordAlternatives]) on its span, in place of any fixed word it
     * overlaps, and rebuilds the sentence around it. The edited sentence ranks first and is
     * highlighted.
     */
    fun fixWord(alternative: Candidate) {
        val span = alternative.span ?: return
        fixedWords = fixedWords.filter { it.span.end <= span.start || it.span.start >= span.end } + alternative.toFixedWord()
        refresh(resetSelection = true)
    }

    /** Drops every Fixed word and keeps the composition, as when the keyboard is put away. */
    fun dropFixedWords() {
        if (fixedWords.isEmpty()) return
        fixedWords = emptyList()
        refresh(resetSelection = true)
    }

    /**
     * Commits [sentence] up to and including its word [word], and leaves the rest of the
     * composition composing, searched again like a prefix word's leftover.
     */
    fun commitThrough(
        sentence: Candidate,
        word: Int,
    ) {
        val tapped = sentence.words?.getOrNull(word) ?: return
        val words = candidates.getOrNull(indexOfCurrent(sentence))?.words ?: return
        val now = words.getOrNull(word)?.takeIf { it.hanzi == tapped.hanzi } ?: return
        val span = now.span ?: return
        sink.commitText(words.take(word + 1).joinToString("") { it.hanzi })
        composeNext(composingAfter(buffer, span.end))
    }

    /** Whether anything is selected or offered. */
    val hasCandidates: Boolean get() = candidates.isNotEmpty()

    /** Clears the composition without touching the editor, on a new editing session. */
    fun reset() {
        buffer = ""
        fixedWords = emptyList()
        clearRanking()
    }

    /**
     * Installs the dictionary and ranks whatever is already buffered.
     *
     * The refresh is the point of the whole two-phase design. Pinyin typed while the
     * dictionary was still mapping is already sitting in the editor's composing region, so
     * it needs its candidates the instant the engine exists — not after the user happens to
     * press another key and provoke a second refresh. Without this, the wait for the
     * dictionary would cost the user every letter they typed during it.
     */
    fun onDictionaryReady(engine: PinyinDuckEngine) {
        this.engine = engine
        refresh()
    }

    /**
     * Appends a letter to the composition, or inserts it directly when not composing.
     *
     * Shift is only case, never a Latin escape: a capital composes exactly like its lower-case
     * letter, wherever it falls in the word and whichever keyboard sent it. A direct field is
     * the exception, since there the letter goes to the app as typed.
     */
    fun typeLetter(typed: Char) {
        if (typesLatin) {
            sink.commitText(typed.toString())
            return
        }
        val letter = if (typed in 'A'..'Z') typed.lowercaseChar() else typed
        if (!isComposing && !isPinyinLetter(letter)) {
            sink.commitText(letter.toString())
            return
        }
        append(letter)
    }

    /**
     * Handles a digit.
     *
     * While a composition is active a 1-5 is a tone number, so `shi` then `4` filters to
     * shì. This is the one place the two clients deliberately differ: on the web the
     * digit keys are taken by candidate selection for the whole composition, which leaves
     * no room for tone input. On a phone the candidates are picked by tapping, so the
     * number row is free to carry tone numbers instead.
     */
    fun typeDigit(digit: Int) {
        if (typesLatin) {
            sink.commitText(digit.toString())
            return
        }
        if (!isComposing || digit !in 1..5) {
            if (isComposing) {
                // A non-tone digit cannot continue the pinyin, so the composition ends:
                // the pinyin is committed as text and the digit inserted alongside it.
                // The old code appended the digit to the editor while leaving the buffer
                // untouched, which meant the editor held `shi0` against a buffer of `shi` —
                // the exact drift the composing region exists to prevent.
                sink.commitText(buffer + digit.toString())
                composeNext("")
            } else {
                sink.commitText(digit.toString())
            }
            return
        }
        append(digit.digitToChar())
    }

    /**
     * Adds [typed] to the composition. A full one ignores the key and never commits: the limit
     * only guards against an unbounded search, and what to commit is the learner's choice.
     */
    private fun append(typed: Char) {
        if (buffer.length >= MAX_BUFFER_LENGTH) {
            onLimitReached?.invoke()
            return
        }
        edit(buffer + typed)
    }

    /**
     * Space: commits the highlighted candidate while composing, otherwise inserts a space.
     *
     * With no candidates at all the raw pinyin is committed as text, which is the only way
     * out of an input the dictionary cannot resolve, such as `qqq`.
     */
    fun space() {
        if (!isComposing) {
            sink.commitText(" ")
            return
        }
        awaitSearch()
        if (selectedIndex in candidates.indices) {
            commitCandidate(selectedIndex)
        } else {
            keepBufferAsText()
        }
    }

    /**
     * Backspace: removes the last buffered character, or sends a Backspace key press when
     * nothing is being composed, so the editor deletes the selection or one grapheme.
     */
    fun backspace() {
        if (!isComposing) {
            sink.sendBackspace()
            return
        }
        edit(buffer.dropLast(1))
    }

    /**
     * Enter sends the platform Enter key even mid-composition, matching the Android
     * convention that the return key is "done" rather than "accept the top candidate".
     * Space is what commits a candidate.
     */
    fun enter() = sink.sendEnter()

    /** Abandons the composition and removes the pinyin from the editor. */
    fun cancelComposition() {
        if (!isComposing) return
        // Committing an empty string clears the composing region. Deleting the surrounding
        // text instead would also remove anything the user had already committed before the
        // composition started.
        sink.commitText("")
        composeNext("")
    }

    /**
     * The editor reports where the selection and the composing region now are.
     *
     * Ends the composition when the cursor has left the composing span, as it does when the
     * learner taps elsewhere in the field. The pinyin stays in the field as ordinary text,
     * the way Gboard Pinyin leaves it, and the next letter starts a new composition at the
     * cursor.
     *
     * The updates our own [TextSink.setComposingText] causes put the cursor exactly at the end
     * of the span, so they do not end it.
     *
     * An update with no composing region ([composingStart] below zero), or one not as long as
     * the buffer, is either a late report of an earlier edit of ours (a chained commit, fast
     * typing) or the app changing the text under us, as Ctrl+Backspace or a Send button does,
     * or a length limit cutting the pinyin short. The editor's text tells them apart: our edits
     * all reach it before it answers, so after one of ours the buffer is still before the
     * cursor. When it is not, the composition ends, so the next letter does not bring back
     * what the field no longer holds.
     */
    fun onSelectionChanged(
        selectionStart: Int,
        selectionEnd: Int,
        composingStart: Int,
        composingEnd: Int,
    ) {
        if (!isComposing) return
        if (composingStart >= 0 && composingEnd - composingStart == buffer.length) {
            if (selectionStart == composingEnd && selectionEnd == composingEnd) return
        } else {
            val before = sink.textBeforeCursor(buffer.length) ?: return
            // Nothing before a cursor that is not at the start is an editor that cannot say.
            if (before.isEmpty() && selectionStart > 0) return
            // A field may change the case, for one that asks for capitals.
            if (before.toString().equals(buffer, ignoreCase = true)) return
        }
        sink.finishComposingText()
        reset()
    }

    /** Toggles Simplified/Traditional, keeping the composition. */
    fun toggleScript() {
        script = script.toggled()
    }

    /** Moves the highlight by [delta], rolling across the candidate list. */
    fun moveSelection(delta: Int) {
        awaitSearch()
        if (candidates.isEmpty()) return
        val next = (selectedIndex + delta).coerceIn(0, candidates.size - 1)
        if (next == selectedIndex) return
        selectedIndex = next
        notifyChanged()
    }

    /** Moves the highlight to [candidate] without committing it, if it is still offered. */
    fun highlight(candidate: Candidate) {
        val at = indexOfCurrent(candidate)
        if (at < 0 || at == selectedIndex) return
        selectedIndex = at
        notifyChanged()
    }

    /** Moves the highlight by a whole page. */
    fun moveSelectionByPage(
        delta: Int,
        pageSize: Int,
    ) = moveSelection(delta * pageSize)

    /** Commits [candidate], keeping any leftover pinyin buffered, if it is still offered. */
    fun selectCandidate(candidate: Candidate) {
        val at = indexOfCurrent(candidate)
        if (at >= 0) commitCandidate(at)
    }

    /**
     * Types a punctuation mark, finishing any composition first.
     *
     * Punctuation cannot continue pinyin, so like Space it commits the highlighted candidate,
     * then the mark: `nihao` then `。` becomes 你好。 rather than `nihao。`. Pinyin the chosen
     * candidate did not cover (the `hao` after 你, or `qqq` with no candidate at all) is kept as
     * text before the mark, so nothing typed is dropped. Raw pinyin stays reachable through the
     * clear key, which abandons the composition, and Enter.
     */
    fun typePunctuation(mark: String) {
        finishComposition()
        sink.commitText(mark)
    }

    /** Commits the highlighted candidate, then any pinyin it left as text; a no-op when idle. */
    private fun finishComposition() {
        if (!isComposing) return
        awaitSearch()
        val chosen = candidates.getOrNull(selectedIndex)
        // Leftover pinyin stays as text, so it is committed with the candidate and never searched.
        sink.commitText(if (chosen == null) buffer else chosen.hanzi + chosen.remainingPinyin)
        composeNext("")
    }

    private fun commitCandidate(index: Int) {
        val candidate = candidates[index]
        // Committing replaces the composing region with the chosen characters.
        sink.commitText(candidate.hanzi)

        // Partial-match chaining: selecting 你 from `nihao` leaves `hao` buffered so the
        // rest of the phrase can be finished without retyping.
        composeNext(candidate.remainingPinyin)
    }

    /**
     * Starts composing [remaining] after a commit. The Fixed words belonged to what was just
     * committed, so they go.
     */
    private fun composeNext(remaining: String) {
        buffer = remaining
        fixedWords = emptyList()
        // What was offered for the committed text must not linger while the rest is searched.
        clearRanking(notify = false)
        if (remaining.isNotEmpty()) sink.setComposingText(remaining)
        refresh(resetSelection = true)
    }

    /** Changes the composition to [next] in place, keeping the Fixed words it still holds. */
    private fun edit(next: String) {
        buffer = next
        fixedWords = carryFixedWords(fixedWords, next)
        sink.setComposingText(next)
        refresh(resetSelection = true)
    }

    private fun keepBufferAsText() {
        // The pinyin is in the composing region; committing it finalises it as ordinary
        // text. This is the only way out of an input the dictionary cannot resolve, such
        // as `qqq`.
        sink.commitText(buffer)
        composeNext("")
    }

    private fun refresh(resetSelection: Boolean = false) {
        if (buffer.isEmpty()) {
            clearRanking()
            return
        }

        val engine = engine
        if (engine == null) {
            // Nothing to rank yet, but the buffer is already in the editor's composing
            // region, so it stays exactly where it is — clearing it here would desync the
            // editor from [buffer] and lose the user's typing. `onDictionaryReady` ranks it.
            clearRanking()
            return
        }

        val query = buffer
        val options = SearchOptions(script = script, limit = FETCH_LIMIT, fixedWords = fixedWords)
        val search = { engine.search(query, options) }
        // Until a background result lands, the old list is shown from its start.
        if (resetSelection && candidates.isNotEmpty()) selectedIndex = 0
        if (threads == null) {
            show(search())
            return
        }

        pending?.cancel(false)
        val task = FutureTask(search)
        pending = task
        threads.worker.execute {
            task.run()
            threads.main.execute { settle(task) }
        }
        notifyChanged()
    }

    /** Applies [task]'s result, unless the composition has moved on since it was asked for. */
    private fun settle(task: FutureTask<SearchResult>) {
        if (pending !== task) return
        val result = task.get()
        pending = null
        show(result)
    }

    /** Makes [candidates] those of [buffer], running the search here if it has not started. */
    private fun awaitSearch() {
        val task = pending ?: return
        task.run()
        settle(task)
    }

    /**
     * Where [candidate], as the learner saw it, is among the current query's results, or -1
     * when they no longer offer it, so that a tap never picks something else. Waits for a
     * search on its way. A list holds each Hanzi once, so that is what identifies it.
     */
    fun indexOfCurrent(candidate: Candidate): Int {
        awaitSearch()
        return candidates.indexOfFirst { it.hanzi == candidate.hanzi }
    }

    private fun show(result: SearchResult) {
        candidates = result.candidates
        total = result.total
        // A composition that suddenly matches nothing should not keep a stale highlight.
        selectedIndex = if (candidates.isEmpty()) -1 else selectedIndex.coerceIn(0, candidates.size - 1)
        notifyChanged()
    }

    /**
     * Drops the ranking, and any search on its way, while leaving [buffer] alone.
     *
     * The buffer and the editor's composing region are two views of the same text, so
     * forgetting the candidates must never mean forgetting what the user typed.
     */
    private fun clearRanking(notify: Boolean = true) {
        pending?.cancel(false)
        pending = null
        candidates = emptyList()
        total = 0
        selectedIndex = -1
        if (notify) notifyChanged()
    }

    private fun notifyChanged() = onChange?.invoke()

    private fun isPinyinLetter(letter: Char): Boolean = letter in 'a'..'z'

    companion object {
        /**
         * How many candidates one keystroke ranks.
         *
         * Ranking sorts the whole result set before slicing, so a cap only hides the tail
         * of a broad syllable. The widest prefix in the corpus is `s` at 10,266 entries,
         * but the count that matters here is the deduplicated hanzi, and 500 covers every
         * realistic query with room for paging.
         */
        const val FETCH_LIMIT = 500

        /** Longest composition held; a key that would make it longer is ignored. */
        const val MAX_BUFFER_LENGTH = 60
    }
}
