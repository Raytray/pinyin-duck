package dev.pinyinduck.android.engine

/**
 * Pinyin parsing, segmentation and tone-mark conversion.
 *
 * This is a faithful port of `packages/core/src/parser/pinyin.ts`. The algorithms,
 * the syllable table and the tone-mark placement rules are identical, so a query the web
 * app segments one way is segmented the same way here. `packages/core`'s unit tests pin
 * the TypeScript behaviour; the Android parity test pins this port against the same cases.
 *
 * Valid Mandarin pinyin syllables, toneless and lowercased.
 */
val VALID_PINYIN_SYLLABLES: Set<String> =
    setOf(
        "a",
        "ai",
        "an",
        "ang",
        "ao",
        "ba",
        "bai",
        "ban",
        "bang",
        "bao",
        "bei",
        "ben",
        "beng",
        "bi",
        "bian",
        "biao",
        "bie",
        "bin",
        "bing",
        "bo",
        "bu",
        "ca",
        "cai",
        "can",
        "cang",
        "cao",
        "ce",
        "cen",
        "ceng",
        "cha",
        "chai",
        "chan",
        "chang",
        "chao",
        "che",
        "chen",
        "cheng",
        "chi",
        "chong",
        "chou",
        "chu",
        "chua",
        "chuai",
        "chuan",
        "chuang",
        "chui",
        "chun",
        "chuo",
        "ci",
        "cong",
        "cou",
        "cu",
        "cuan",
        "cui",
        "cun",
        "cuo",
        "da",
        "dai",
        "dan",
        "dang",
        "dao",
        "de",
        "dei",
        "den",
        "deng",
        "di",
        "dia",
        "dian",
        "diao",
        "die",
        "ding",
        "diu",
        "dong",
        "dou",
        "du",
        "duan",
        "dui",
        "dun",
        "duo",
        "e",
        "ei",
        "en",
        "eng",
        "er",
        "fa",
        "fan",
        "fang",
        "fei",
        "fen",
        "feng",
        "fo",
        "fou",
        "fu",
        "ga",
        "gai",
        "gan",
        "gang",
        "gao",
        "ge",
        "gei",
        "gen",
        "geng",
        "gong",
        "gou",
        "gu",
        "gua",
        "guai",
        "guan",
        "guang",
        "gui",
        "gun",
        "guo",
        "ha",
        "hai",
        "han",
        "hang",
        "hao",
        "he",
        "hei",
        "hen",
        "heng",
        "hm",
        "hng",
        "hong",
        "hou",
        "hu",
        "hua",
        "huai",
        "huan",
        "huang",
        "hui",
        "hun",
        "huo",
        "ji",
        "jia",
        "jian",
        "jiang",
        "jiao",
        "jie",
        "jin",
        "jing",
        "jiong",
        "jiu",
        "ju",
        "juan",
        "jue",
        "jun",
        "ka",
        "kai",
        "kan",
        "kang",
        "kao",
        "ke",
        "kei",
        "ken",
        "keng",
        "kong",
        "kou",
        "ku",
        "kua",
        "kuai",
        "kuan",
        "kuang",
        "kui",
        "kun",
        "kuo",
        "la",
        "lai",
        "lan",
        "lang",
        "lao",
        "le",
        "lei",
        "leng",
        "li",
        "lia",
        "lian",
        "liang",
        "liao",
        "lie",
        "lin",
        "ling",
        "liu",
        "lo",
        "long",
        "lou",
        "lu",
        "luan",
        "lun",
        "luo",
        "lv",
        "lü",
        "lve",
        "lüe",
        "ma",
        "mai",
        "man",
        "mang",
        "mao",
        "me",
        "mei",
        "men",
        "meng",
        "mi",
        "mian",
        "miao",
        "mie",
        "min",
        "ming",
        "miu",
        "mo",
        "mou",
        "mu",
        "na",
        "nai",
        "nan",
        "nang",
        "nao",
        "ne",
        "nei",
        "nen",
        "neng",
        "ng",
        "ni",
        "nian",
        "niang",
        "niao",
        "nie",
        "nin",
        "ning",
        "niu",
        "nong",
        "nou",
        "nu",
        "nuan",
        "nun",
        "nuo",
        "nv",
        "nü",
        "nve",
        "nüe",
        "o",
        "ou",
        "pa",
        "pai",
        "pan",
        "pang",
        "pao",
        "pei",
        "pen",
        "peng",
        "pi",
        "pian",
        "piao",
        "pie",
        "pin",
        "ping",
        "po",
        "pou",
        "pu",
        "qi",
        "qia",
        "qian",
        "qiang",
        "qiao",
        "qie",
        "qin",
        "qing",
        "qiong",
        "qiu",
        "qu",
        "quan",
        "que",
        "qun",
        "ran",
        "rang",
        "rao",
        "re",
        "ren",
        "reng",
        "ri",
        "rong",
        "rou",
        "ru",
        "rua",
        "ruan",
        "rui",
        "run",
        "ruo",
        "sa",
        "sai",
        "san",
        "sang",
        "sao",
        "se",
        "sen",
        "seng",
        "sha",
        "shai",
        "shan",
        "shang",
        "shao",
        "she",
        "shei",
        "shen",
        "sheng",
        "shi",
        "shou",
        "shu",
        "shua",
        "shuai",
        "shuan",
        "shuang",
        "shui",
        "shun",
        "shuo",
        "si",
        "song",
        "sou",
        "su",
        "suan",
        "sui",
        "sun",
        "suo",
        "ta",
        "tai",
        "tan",
        "tang",
        "tao",
        "te",
        "teng",
        "ti",
        "tian",
        "tiao",
        "tie",
        "ting",
        "tong",
        "tou",
        "tu",
        "tuan",
        "tui",
        "tun",
        "tuo",
        "wa",
        "wai",
        "wan",
        "wang",
        "wei",
        "wen",
        "weng",
        "wo",
        "wu",
        "xi",
        "xia",
        "xian",
        "xiang",
        "xiao",
        "xie",
        "xin",
        "xing",
        "xiong",
        "xiu",
        "xu",
        "xuan",
        "xue",
        "xun",
        "ya",
        "yan",
        "yang",
        "yao",
        "ye",
        "yi",
        "yin",
        "ying",
        "yo",
        "yong",
        "you",
        "yu",
        "yuan",
        "yue",
        "yun",
        "za",
        "zai",
        "zan",
        "zang",
        "zao",
        "ze",
        "zei",
        "zen",
        "zeng",
        "zha",
        "zhai",
        "zhan",
        "zhang",
        "zhao",
        "zhe",
        "zhei",
        "zhen",
        "zheng",
        "zhi",
        "zhong",
        "zhou",
        "zhu",
        "zhua",
        "zhuai",
        "zhuan",
        "zhuang",
        "zhui",
        "zhun",
        "zhuo",
        "zi",
        "zong",
        "zou",
        "zu",
        "zuan",
        "zui",
        "zun",
        "zuo",
    )

/** Tone marks indexed by `tone - 1`, for tones 1 to 5 (neutral). */
private val TONE_MARKS: Map<Char, Array<String>> =
    mapOf(
        'a' to arrayOf("ā", "á", "ǎ", "à", "a"),
        'e' to arrayOf("ē", "é", "ě", "è", "e"),
        'i' to arrayOf("ī", "í", "ǐ", "ì", "i"),
        'o' to arrayOf("ō", "ó", "ǒ", "ò", "o"),
        'u' to arrayOf("ū", "ú", "ǔ", "ù", "u"),
        'ü' to arrayOf("ǖ", "ǘ", "ǚ", "ǜ", "ü"),
    )

/** Precomposed marked vowels mapped back to their toneless letter. */
private val TONE_CHAR_MAP: Map<Char, Char> =
    buildMap {
        putAll("āáǎà".map { it to 'a' })
        putAll("ēéěè".map { it to 'e' })
        putAll("īíǐì".map { it to 'i' })
        putAll("ōóǒò".map { it to 'o' })
        putAll("ūúǔù".map { it to 'u' })
        putAll("ǖǘǚǜ".map { it to 'ü' })
    }

/** Letters a pinyin syllable may be spelled with: `a-z`, `ü`, and the marked `ü` vowels. */
private const val SYLLABLE_LETTERS = "a-züǗ-ǜ"

/** A syllable is letters followed by an optional tone digit 1-5. */
private val SYLLABLE_PATTERN = Regex("^([$SYLLABLE_LETTERS]+)([1-5]?)$")

/** Runs of whitespace, apostrophes and hyphens that separate syllables. */
private val SYLLABLE_SEPARATORS = Regex("[ \t'’-]")

/** A run of whitespace, which [normalizePinyin] collapses to one space. */
private val WHITESPACE_RUN = Regex("\\s+")

/** j, q, x and y are only ever followed by ü, which pinyin writes `u`: `jv` is `ju`. */
private val UMLAUT_AFTER_JQXY = Regex("([jqxy])ü")

/**
 * `lue` and `nue` without the dots. A final r, n or ng, or an i, means `lu` or `nu` before a
 * syllable starting with e instead (`luer`, 鲁尔).
 */
private val UNDOTTED_LUE_NUE = Regex("([nl])ue(?!i|[nr](?![aeiouü]))")

/**
 * Normalizes pinyin text: ü's other spellings (`u:`, `v`) become ü, and whitespace is
 * collapsed and trimmed. Readings, keys and typed text all go through it, and running it
 * twice changes nothing. `normalizePinyin` in `pinyin.ts`.
 */
fun normalizePinyin(input: String): String =
    input
        .lowercase()
        .replace("u:", "ü")
        .replace('v', 'ü')
        .replace(WHITESPACE_RUN, " ")
        .trim()

/**
 * [normalizePinyin] for text the learner typed, which also reads `jv` as `ju` and `lue` as
 * `lüe`. Only for typed text: a reading or key may hold `lu` then `e` (卡尔斯鲁厄). No rule
 * changes the number of letters. `typedPinyin` in `pinyin.ts`.
 */
fun typedPinyin(query: String): String =
    normalizePinyin(query)
        .replace(UMLAUT_AFTER_JQXY, "$1u")
        .replace(UNDOTTED_LUE_NUE, "$1üe")

/**
 * Converts a single numbered syllable to marked pinyin, e.g. `hao3` to `hǎo` and `lv4`
 * to `lǜ`. Returns the input unchanged when it is not a syllable.
 */
fun toneNumberToMark(syllable: String): String {
    val normalized = normalizePinyin(syllable)
    val match = SYLLABLE_PATTERN.matchEntire(normalized) ?: return syllable

    val letters = match.groupValues[1]
    val toneText = match.groupValues[2]
    val tone = if (toneText.isEmpty()) 5 else toneText.toInt()
    // Tone 5 is the neutral tone and is written without a mark, and an absent tone digit
    // leaves the syllable unmarked too.
    if (tone == 5 || tone == 0 || toneText.isEmpty()) return letters

    val toneIndex = tone - 1

    // Placement rules: a or e takes the mark, then the o of ou, then the last vowel.
    if ('a' in letters) return letters.replaceFirst("a", TONE_MARKS.getValue('a')[toneIndex])
    if ('e' in letters) return letters.replaceFirst("e", TONE_MARKS.getValue('e')[toneIndex])
    if ("ou" in letters) return letters.replaceFirst("o", TONE_MARKS.getValue('o')[toneIndex])

    for (i in letters.indices.reversed()) {
        val marks = TONE_MARKS[letters[i]] ?: continue
        return letters.substring(0, i) + marks[toneIndex] + letters.substring(i + 1)
    }

    return letters
}

/**
 * Converts a numbered multi-syllable string to tone marks, keeping the original
 * separators: `ni3 hao3` becomes `nǐ hǎo` and `tian1'an1` becomes `tiān'ān`.
 */
fun pinyinNumbersToMarks(pinyinWithNumbers: String): String {
    val out = StringBuilder(pinyinWithNumbers.length)
    var index = 0

    while (index < pinyinWithNumbers.length) {
        if (isSyllableSeparator(pinyinWithNumbers[index])) {
            out.append(pinyinWithNumbers[index])
            index++
        } else {
            val end =
                generateSequence(index) { it + 1 }
                    .first { it >= pinyinWithNumbers.length || isSyllableSeparator(pinyinWithNumbers[it]) }
            out.append(toneNumberToMark(pinyinWithNumbers.substring(index, end)))
            index = end
        }
    }

    return out.toString()
}

private fun isSyllableSeparator(char: Char): Boolean = char == ' ' || char == '\t' || char == '\'' || char == '’' || char == '-'

/**
 * Segments pinyin into valid Mandarin syllables.
 *
 * Handles an unbroken toneless string (`nihao` becomes `ni` + `hao`), explicit
 * separators (`xi'an` becomes `xi` + `an`), and tone numbers (`ni3hao3` becomes `ni3` +
 * `hao3`).
 */
fun segmentPinyin(input: String): List<String> {
    val cleaned = typedPinyin(input)
    if (cleaned.isEmpty()) return emptyList()

    if (SYLLABLE_SEPARATORS.containsMatchIn(cleaned)) {
        return SYLLABLE_SEPARATORS
            .split(cleaned)
            .filter { it.isNotEmpty() }
            .flatMap { segmentContinuousPinyin(it) }
    }

    return segmentContinuousPinyin(cleaned)
}

/** Longest chunk to try: a 6-letter syllable ("zhuang") plus a tone digit, with headroom. */
private const val MAX_SYLLABLE_CHUNK = 8

private fun isSyllableChunk(chunk: String): Boolean {
    val match = SYLLABLE_PATTERN.matchEntire(chunk) ?: return false
    return match.groupValues[1] in VALID_PINYIN_SYLLABLES
}

/**
 * Segments an unbroken run into syllables, longest match first, backtracking when a
 * choice strands the rest of the input.
 *
 * A plain greedy pass split `jianguo` into `jiang` + `uo`, leaving a non-syllable behind
 * even though `jian` + `guo` exists. The longest syllable is still tried first, so any
 * input the greedy pass split validly is split the same way; a shorter syllable is tried
 * only when the longer one leaves a remainder that cannot be split. Failed positions are
 * memoized, so the search stays linear in the input length.
 *
 * When no split covers the whole input, the longest splittable prefix is split and the
 * remainder is emitted verbatim, so unresolvable input such as `qqq` still reaches the
 * search engine and can be committed as raw text.
 */
private fun segmentContinuousPinyin(text: String): List<String> {
    val n = text.length

    // reachable[j]: text[0, j) splits into valid syllables. `end` is the furthest such j.
    val reachable = BooleanArray(n + 1)
    reachable[0] = true
    var end = 0
    for (j in 1..n) {
        for (i in maxOf(0, j - MAX_SYLLABLE_CHUNK) until j) {
            if (reachable[i] && isSyllableChunk(text.substring(i, j))) {
                reachable[j] = true
                end = j
                break
            }
        }
    }

    val result = ArrayList<String>()
    val dead = HashSet<Int>()

    fun split(index: Int): Boolean {
        if (index == end) return true
        if (index in dead) return false
        for (length in minOf(MAX_SYLLABLE_CHUNK, end - index) downTo 1) {
            val chunk = text.substring(index, index + length)
            if (!isSyllableChunk(chunk)) continue
            result.add(chunk)
            if (split(index + length)) return true
            result.removeAt(result.lastIndex)
        }
        dead.add(index)
        return false
    }

    // text[0, end) is splittable by construction, so this always succeeds.
    split(0)
    if (end < n) result.add(text.substring(end))
    return result
}

/** Strips tone numbers, diacritics and apostrophes to a toneless pinyin key. */
fun cleanPinyin(pinyin: String): String {
    val builder = StringBuilder(pinyin.length)
    for (char in normalizePinyin(pinyin)) {
        // A marked vowel collapses to its base letter; digits and apostrophes drop out.
        val mapped = TONE_CHAR_MAP[char] ?: char
        if (mapped in 'a'..'z' || mapped == 'ü') builder.append(mapped)
    }
    return builder.toString()
}

/** The toneless search key of typed text: [cleanPinyin] of [typedPinyin]. */
fun cleanQuery(query: String): String = cleanPinyin(typedPinyin(query))

/**
 * A tone typed in a query, anchored where its syllable ends.
 *
 * [offset] counts toneless pinyin letters before the digit, so in `nihao4` the 4 sits at
 * offset 5 and constrains the syllable ending there (`hao`), not the first one. The same
 * shape describes a stored syllable, with [tone] 0 when it carries no digit.
 */
data class ToneConstraint(
    val offset: Int,
    val tone: Int,
)

/**
 * Same normalization as [cleanPinyin], one character at a time: the toneless letter [char]
 * stands for, or null when it is not a pinyin letter (a digit, an apostrophe, a space).
 */
internal fun tonelessLetter(char: Char): Char? {
    val mapped = TONE_CHAR_MAP[char] ?: char
    return if (mapped in 'a'..'z' || mapped == 'ü') mapped else null
}

/**
 * What was typed in [query] after its first [letters] toneless pinyin letters, an offset in
 * [cleanQuery] of it. Apostrophes and tone digits survive, so the rest reads as it did:
 * `wolu'e` leaves `lu'e`, not `lue`. Any of them right before the next letter go with what
 * came before. `pinyinAfter` in `pinyin.ts`.
 */
internal fun pinyinAfter(
    query: String,
    letters: Int,
): String {
    var seen = 0
    for ((i, char) in query.withIndex()) {
        if (tonelessLetter(char) != null && ++seen > letters) return query.substring(i)
    }
    return ""
}

/**
 * Reads the tone digits (1-5) typed in a query, each anchored at the toneless offset where
 * it was typed. Offsets line up with [cleanPinyin] of the query, the key the engine
 * searches on. Digits outside 1-5 are not tones and are ignored.
 */
fun parseToneFilter(input: String): List<ToneConstraint> {
    val normalized = typedPinyin(input)
    val constraints = ArrayList<ToneConstraint>()
    var offset = 0
    for (char in normalized) {
        if (char in '1'..'5') {
            constraints.add(ToneConstraint(offset, char - '0'))
        } else if (tonelessLetter(char) != null) {
            offset++
        }
    }
    return constraints
}

/**
 * The syllables of a stored numbered reading (e.g. `ni3 hao3`), each as the toneless offset
 * where it ends plus its tone (0 when the syllable has no digit). Tokens with no pinyin
 * letters (CC-CEDICT's `·` and `,`) are not syllables and are skipped.
 */
fun syllableToneEnds(pinyinNumbers: String): List<ToneConstraint> {
    // One pass, as a search runs this on every row it scans once a boundary or tone is typed.
    val ends = ArrayList<ToneConstraint>()
    var offset = 0
    var letters = false
    var tone = 0
    for (i in 0..pinyinNumbers.length) {
        val char = if (i < pinyinNumbers.length) pinyinNumbers[i] else ' '
        if (char == ' ' || char == '\'' || char == '’' || char == '-') {
            if (letters) ends.add(ToneConstraint(offset, tone))
            letters = false
            tone = 0
        } else if (char in 'a'..'z' || char in 'A'..'Z' || char == 'ü' || char == 'Ü') {
            offset++
            letters = true
            tone = 0
        } else {
            // Only a digit that closes the syllable is its tone.
            tone = if (char in '1'..'5') char - '0' else 0
        }
    }
    return ends
}
