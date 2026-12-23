package dev.pinyinduck.android.engine

/**
 * Candidate scoring and projection.
 *
 * A port of `packages/core/src/index/ranking.ts`. The constants are unchanged, so the
 * keyboard ranks exactly what the web app ranks: a shared formula is what stops the two
 * clients from disagreeing about which character is the better answer.
 *
 * How many prefix entries one query may consider before the scan stops.
 *
 * A one-letter query such as `n` prefixes more than ten thousand entries, so the scan
 * needs a ceiling to stay bounded. It sits above the widest prefix in the shipped
 * CC-CEDICT corpus (10,266 entries, for `s`) so the default path never truncates and
 * `total` stays the same number the web app reports.
 */
const val DEFAULT_MAX_MATCHES = 16384

/**
 * Counts characters rather than UTF-16 units.
 *
 * The counterpart of `countCharacters` in `packages/core/src/index/ranking.ts`, and it must
 * stay a separate function rather than an inline `.length` because the two disagree
 * whenever a string holds a character outside the BMP.
 */
fun countCharacters(text: String): Int = text.codePointCount(0, text.length)

/** The fields that participate in scoring. */
data class ScorableEntry(
    val simplified: String,
    /** Toneless pinyin, which is the B-tree key. */
    val pinyinClean: String,
    val pinyinNumbers: String,
    val frequency: Int,
    val hskLevel: Int? = null,
    /** Cached code-point count of [simplified], computed once per entry. */
    val characterCount: Int = countCharacters(simplified),
) {
    /** Where each stored syllable ends and its tone, computed only when a tone is typed. */
    val syllableTones: List<ToneConstraint> by lazy(LazyThreadSafetyMode.NONE) { syllableToneEnds(pinyinNumbers) }
}

/**
 * The ranking bonus for each stored HSK level, indexed by level: 1-6, and 7 for the 7-9
 * band. `HSK_BONUS` in `packages/core/src/index/ranking.ts`, and the values must match.
 *
 * Front-loaded: HSK 1 words are the ones a learner meets first, so the bonus falls fastest
 * over levels 1-3 and flattens over the advanced levels. The 7-9 band still gets a little,
 * so it settles a close call against a word with no level.
 */
private val HSK_BONUS = intArrayOf(0, 30000, 22000, 16000, 11000, 7000, 4000, 2000)

/** What a stored HSK level adds to a score. No level (0 or null) or any other value adds nothing. */
private fun hskBonus(hskLevel: Int?): Int = hskLevel?.let { HSK_BONUS.getOrNull(it) } ?: 0

/**
 * Scores an entry against a toneless query.
 *
 * Match quality dominates. The tiers are spaced 50000 apart and the largest popularity
 * contribution below is 20000, so a very common character can never outrank a better
 * match: typing `nihao` must offer 你好, not the far more frequent 你.
 */
fun scoreEntry(
    entry: ScorableEntry,
    tonelessQuery: String,
    toneFilter: List<ToneConstraint>,
): Int {
    var score = 0
    val isExactPinyin = entry.pinyinClean == tonelessQuery
    val startsWithPinyin = entry.pinyinClean.startsWith(tonelessQuery)
    val isPrefixQuery = tonelessQuery.startsWith(entry.pinyinClean)

    if (isExactPinyin) {
        score += 100000
    } else if (startsWithPinyin) {
        score += 50000
    } else if (isPrefixQuery) {
        // e.g. the entry is "ni" while the query is "nihao".
        score += 20000
    }

    // Prefer a multi-character word over a single character with the same reading. The
    // boost is capped rather than scaled by length, or an 8-character exact match such as
    // 中国中央电视台 would bury the common 2-character word inside it.
    //
    // Length is counted in code points. `String.length` counts UTF-16 units, and CC-CEDICT
    // holds single characters outside the BMP (CJK extension B and later), which encode as
    // a surrogate pair. The naive length calls every one of them a multi-character word and
    // hands a rare 𬤊 the boost that should go to 你好 — enough to rank it above a common
    // character with the same reading, which is exactly the divergence
    // PinyinEngineParityTest exists to catch.
    if (isExactPinyin && entry.characterCount > 1) {
        score += 20000
    }

    // Popularity and difficulty are tiebreakers within a tier. Frequency is compressed
    // to at most 20000 so it orders candidates but cannot promote a weaker match.
    // This is `(frequency / 5)` rounded half up, in integer arithmetic.
    score += (2 * entry.frequency + 5) / 10

    score += hskBonus(entry.hskLevel)

    if (toneFilter.isNotEmpty()) {
        // Each typed tone constrains the syllable that ends where it was typed: in
        // `nihao4` the 4 belongs to hao. Anchoring on the toneless offset also checks the
        // syllable boundary, so 彼岸 (bi3 an4) cannot satisfy `bian3`. A tone typed past
        // the end of the entry says nothing about it and is skipped. This mirrors
        // `scoreEntry` in packages/core/src/index/ranking.ts exactly.
        var matched = 0
        var mismatched = false
        for (constraint in toneFilter) {
            if (constraint.offset <= 0 || constraint.offset > entry.pinyinClean.length) continue
            val syllable = entry.syllableTones.firstOrNull { it.offset == constraint.offset }
            if (syllable != null && syllable.tone == constraint.tone) {
                matched++
            } else {
                mismatched = true
            }
        }
        score += if (mismatched) -500000 else matched * 200000
    }

    return score
}

/** A stored entry's Hanzi as [script] displays it. `hanziIn` in `ranking.ts`. */
internal fun hanziIn(
    entry: StoredEntry,
    script: ScriptType,
): String = if (script == ScriptType.TRADITIONAL) entry.traditional else entry.simplified

/**
 * One form of a word in a gloss: Hanzi with whatever is written against it (卡拉OK, 珍·奧斯汀),
 * ended by spaces, ASCII punctuation (bar the "..." of 以...為例) and Chinese brackets.
 * (`FORM_CHAR` leaves "…" out; `PART` lets it back in.)
 */
private const val FORM_CHAR = "[^\\s|!-/:-@\\[-`{-~（）「」《》『』【】〔〕。；：…]"
private const val PART = "(?:$FORM_CHAR|\\.\\.\\.|…)"
private const val FORM = "$PART*\\p{script=Han}$PART*"

/** A `traditional|simplified` pair in a gloss. */
private val SCRIPT_PAIR = Regex("($FORM)\\|($FORM)")

/** [gloss] with each pair written in [script]. `glossInScript` in `script-pairs.ts`. */
internal fun glossInScript(
    gloss: String,
    script: ScriptType,
): String {
    // Most glosses name no other word; skip the pattern for them.
    if ('|' !in gloss) return gloss
    return SCRIPT_PAIR.replace(gloss) {
        val (traditional, simplified) = it.destructured
        when {
            script != ScriptType.TRADITIONAL -> simplified
            // The "…" of a cut-off gloss ends up on the second form; keep it.
            simplified.endsWith('…') && !traditional.endsWith('…') -> "$traditional…"
            else -> traditional
        }
    }
}

/** Projects a ranked entry into the candidate the UI renders. */
fun entryToCandidate(
    entry: ScorableEntry,
    traditional: String,
    pinyinMarks: String,
    shortGloss: String,
    script: ScriptType,
    tonelessQuery: String,
    entryIds: List<Int> = emptyList(),
    query: String = tonelessQuery,
): Candidate {
    val hanzi = if (script == ScriptType.TRADITIONAL) traditional else entry.simplified
    val remainingPinyin =
        // Cut from what was typed, which has the same letters as the toneless query.
        if (tonelessQuery.startsWith(entry.pinyinClean)) {
            pinyinAfter(query, entry.pinyinClean.length)
        } else {
            ""
        }

    return Candidate(
        id = "${entry.simplified}-${entry.pinyinNumbers}",
        hanzi = hanzi,
        simplified = entry.simplified,
        traditional = traditional,
        pinyinMarks = pinyinMarks,
        pinyinNumbers = entry.pinyinNumbers,
        shortGloss = glossInScript(shortGloss, script),
        frequency = entry.frequency,
        matchedPinyin = entry.pinyinClean,
        remainingPinyin = remainingPinyin,
        entryIds = entryIds,
    )
}
