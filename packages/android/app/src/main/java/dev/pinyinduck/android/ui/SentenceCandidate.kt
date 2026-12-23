package dev.pinyinduck.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.pinyinduck.android.R
import dev.pinyinduck.android.engine.Candidate
import dev.pinyinduck.android.engine.FixedWord
import dev.pinyinduck.android.ime.OpenWordMenu

/*
 * Sentence candidates on the keyboard (#46, decided on #36, variant B of the prototype).
 *
 * A Sentence candidate is drawn as interlinear word blocks, as on web: each word's tone-marked
 * pinyin over its Hanzi over a one-sense gloss. In the strip it takes a double-width slot and
 * shows as many words as fit, then a "+N" chip for the rest and a faded "+fe" chip for pinyin
 * left over; in the Expanded candidate list it is a full-width card whose blocks wrap.
 */

/** The Sentence candidate's slot in the strip. */
const val SENTENCE_SLOT_TAG = "sentenceSlot"

/**
 * The strip slot's horizontal padding, in dp: its word blocks and chips sit inside it. An Int,
 * not a [Dp], so device tests can read it as a constant.
 */
const val SENTENCE_SLOT_PADDING_DP = 4

/** The "+N" chip counting the words the strip slot has no room for. */
const val MORE_WORDS_CHIP_TAG = "moreWordsChip"

/** The faded "+fe" chip for the pinyin a partial sentence leaves to compose next. */
const val LEFTOVER_CHIP_TAG = "leftoverChip"

/** The Sentence candidate's card in the Expanded candidate list. */
const val SENTENCE_CARD_TAG = "sentenceCard"

/** Whether this is a Sentence candidate rather than a word. */
val Candidate.isSentence: Boolean get() = words != null

/** Senses in a short gloss are joined with this (see `formatGloss` in core). */
private const val SENSE_SEPARATOR = " / "

/**
 * The gloss drawn under one word of a Sentence candidate: the first sense of its short gloss,
 * with any leading parenthetical ("(loanword)") dropped, so it fits under the word. A sense
 * that is nothing but a parenthetical is kept whole rather than left empty. A port of the web's
 * `wordGloss` (`packages/web/src/sentence/word-gloss.ts`).
 */
internal fun wordGloss(shortGloss: String): String {
    val first = shortGloss.split(SENSE_SEPARATOR)[0].trim()
    return first.replace(LEADING_PARENTHETICAL, "").ifEmpty { first }
}

private val LEADING_PARENTHETICAL = Regex("^\\([^)]*\\)\\s*")

/** What TalkBack says for one word: its Hanzi, reading and gloss. */
internal fun wordDescription(word: Candidate): String =
    listOf(word.hanzi, word.pinyinMarks, wordGloss(word.shortGloss)).filter { it.isNotEmpty() }.joinToString(", ")

/** What TalkBack says for the whole sentence, including the pinyin it leaves to compose. */
@Composable
private fun sentenceDescription(sentence: Candidate): String =
    if (sentence.remainingPinyin.isEmpty()) {
        stringResource(R.string.sentence_description, sentence.hanzi, sentence.pinyinMarks)
    } else {
        stringResource(R.string.sentence_description_leftover, sentence.hanzi, sentence.pinyinMarks, sentence.remainingPinyin)
    }

/** How one word block is drawn: smaller in the strip, where it has to fit the strip's height. */
private class BlockStyle(
    val pinyin: TextStyle,
    val hanzi: TextStyle,
    val gloss: TextStyle,
    /** The widest a gloss may make its block; a longer gloss is cut short with an ellipsis. */
    val glossCap: Dp,
)

private val STRIP_BLOCK =
    BlockStyle(
        pinyin = stripTextStyle(9.sp),
        hanzi = stripTextStyle(15.sp, HANZI_LINE),
        gloss = stripTextStyle(12.sp),
        glossCap = 72.dp,
    )

private val CARD_BLOCK =
    BlockStyle(
        pinyin = TextStyle(fontSize = 11.sp, lineHeight = 13.sp),
        hanzi = TextStyle(fontSize = 20.sp, lineHeight = 24.sp),
        gloss = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        glossCap = 96.dp,
    )

/** The space between word blocks, and between the last of them and a chip. */
private val BLOCK_SPACING = 3.dp

/**
 * One word: pinyin over Hanzi over its gloss, centred in a column as wide as the wider of the
 * pinyin and the Hanzi, or the gloss up to [BlockStyle.glossCap].
 */
@Composable
private fun WordBlock(
    word: Candidate,
    selected: Boolean,
    style: BlockStyle,
    modifier: Modifier = Modifier,
    open: Boolean = false,
) {
    // One colour for all three lines on a highlighted block: the variant colour is for surfaces.
    val colors = MaterialTheme.colorScheme
    val (text, secondary) =
        when {
            open -> colors.onPrimaryContainer to colors.onPrimaryContainer
            selected -> colors.onSecondaryContainer to colors.onSecondaryContainer
            else -> colors.onSurface to colors.onSurfaceVariant
        }
    Layout(
        modifier = modifier,
        content = {
            Text(text = word.pinyinMarks, color = secondary, style = style.pinyin, maxLines = 1)
            Text(
                text = word.hanzi,
                color = text,
                style = style.hanzi,
                maxLines = 1,
            )
            Text(
                text = wordGloss(word.shortGloss),
                color = secondary,
                style = style.gloss,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        },
    ) { measurables, constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val pinyin = measurables[0].measure(loose)
        val hanzi = measurables[1].measure(loose)
        val gloss = measurables[2].measure(Constraints(maxWidth = minOf(style.glossCap.roundToPx(), constraints.maxWidth)))
        val width = maxOf(pinyin.width, hanzi.width, gloss.width)
        val height = pinyin.height + hanzi.height + gloss.height
        layout(width, height) {
            pinyin.place((width - pinyin.width) / 2, 0)
            hanzi.place((width - hanzi.width) / 2, pinyin.height)
            gloss.place((width - gloss.width) / 2, pinyin.height + hanzi.height)
        }
    }
}

/** A line of Latin text in the strip is this many times its font size high. */
private const val LATIN_LINE = 1.25f

/** And a line of Hanzi this many: their font is a fallback, which Android gives a taller line. */
internal const val HANZI_LINE = 1.6f

/**
 * Text in the strip, whose line is [line] ems high: proportional to the font, so it holds the
 * glyphs at every system font size, and known, so the strip's height can be worked out.
 */
internal fun stripTextStyle(
    size: TextUnit,
    line: Float = LATIN_LINE,
) = TextStyle(
    fontSize = size,
    lineHeight = line.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

internal fun Density.stripLineHeight(style: TextStyle): Dp = style.fontSize.toDp() * style.lineHeight.value

/** How tall a word block in the strip is, for the strip to take its height from. */
internal fun Density.sentenceBlockHeight(): Dp =
    with(STRIP_BLOCK) { stripLineHeight(pinyin) + stripLineHeight(hanzi) + stripLineHeight(gloss) }

/** A small rounded label: the "+N" count, or the faded leftover pinyin. */
@Composable
private fun Chip(
    text: String,
    faded: Boolean,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontStyle = if (faded) FontStyle.Italic else FontStyle.Normal,
        maxLines = 1,
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

/** How many of [widths], from the first, fit in [available] with [spacing] between them. */
internal fun wordsThatFit(
    widths: List<Int>,
    spacing: Int,
    available: Int,
): Int {
    var used = 0
    widths.forEachIndexed { i, width ->
        used += width + if (i > 0) spacing else 0
        if (used > available) return i
    }
    return widths.size
}

/**
 * The strip slot's content: as many word blocks as fit, then the chips.
 *
 * Room for both chips is taken before any word is fitted, which is what the prototype got
 * wrong: it fitted two words first and the leftover chip was clipped off the slot's end. The
 * leftover chip's width is known up front; the "+N" chip's depends on how many words fit, so
 * the widest it can be, "+<all the words>", is reserved instead. It is only reserved when the
 * words do not all fit beside the leftover chip, since then there is no "+N" to show.
 */
@Composable
private fun FittedWordBlocks(
    sentence: Candidate,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val words = sentence.words.orEmpty()
    val leftover = sentence.remainingPinyin
    SubcomposeLayout(modifier) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val spacing = BLOCK_SPACING.roundToPx()
        val leftoverChip =
            if (leftover.isEmpty()) {
                null
            } else {
                subcompose("leftover") {
                    Chip("+$leftover", faded = true, modifier = Modifier.testTag(LEFTOVER_CHIP_TAG))
                }.single().measure(loose)
            }
        val blocks =
            words.mapIndexed { i, word ->
                subcompose("word$i") { WordBlock(word, selected, STRIP_BLOCK) }.single().measure(loose)
            }
        val widths = blocks.map { it.width }
        val forWords = constraints.maxWidth - (leftoverChip?.let { it.width + spacing } ?: 0)

        var shown = wordsThatFit(widths, spacing, forWords)
        var moreChip: Placeable? = null
        if (shown < words.size) {
            val widest = subcompose("moreReserve") { Chip("+${words.size}", faded = false) }.single().measure(loose)
            shown = wordsThatFit(widths, spacing, forWords - widest.width - spacing)
            moreChip =
                subcompose("more") {
                    Chip("+${words.size - shown}", faded = false, modifier = Modifier.testTag(MORE_WORDS_CHIP_TAG))
                }.single().measure(loose)
        }

        val placed = blocks.take(shown) + listOfNotNull(moreChip, leftoverChip)
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else placed.maxOfOrNull { it.height } ?: 0
        val width = (placed.sumOf { it.width } + spacing * (placed.size - 1).coerceAtLeast(0)).coerceAtMost(constraints.maxWidth)
        layout(width, height) {
            var x = 0
            placed.forEach {
                it.place(x, (height - it.height) / 2)
                x += it.width + spacing
            }
        }
    }
}

/**
 * The Sentence candidate in the strip: a wider slot than a word candidate's.
 *
 * A tap commits what it covers; a long press opens the Expanded candidate list, where nothing
 * is cut short (#36). TalkBack users get the Candidate detail directly as a custom action,
 * since a timed press to reach the list and then a second press is not discoverable.
 */
@Composable
internal fun SentenceStripSlot(
    sentence: Candidate,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onShowAll: () -> Unit,
    onShowDetail: () -> Unit,
    modifier: Modifier = Modifier,
) = DetailLongPressTimeout {
    val colors = MaterialTheme.colorScheme
    val description = sentenceDescription(sentence)
    val showDetails = stringResource(R.string.show_details)
    val showAll = stringResource(R.string.cd_expand_candidates)
    Box(
        modifier =
            modifier
                .fillMaxHeight()
                .testTag(SENTENCE_SLOT_TAG)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.secondaryContainer else colors.surfaceBright)
                .semantics {
                    contentDescription = description
                    customActions =
                        listOf(
                            CustomAccessibilityAction(showDetails) {
                                onShowDetail()
                                true
                            },
                        )
                }.detailAnchor(index)
                .combinedClickable(onLongClickLabel = showAll, onLongClick = onShowAll, onClick = onClick)
                .padding(horizontal = SENTENCE_SLOT_PADDING_DP.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        FittedWordBlocks(sentence, selected)
    }
}

/**
 * The Sentence candidate in the Expanded candidate list: a full-width card, its blocks
 * wrapping onto more rows, and under it the word menu while one is open on it ([menu]).
 *
 * A tap on one word's block opens that word's menu (#47, decided on #37), and a long press on
 * it opens the Candidate detail at that word. A tap anywhere else on the card commits the
 * whole sentence; a long press there opens the detail from the top. The faded leftover of a
 * partial sentence is not a word, so it has no menu: a tap on it commits, as on the card.
 */
@Composable
internal fun SentenceCard(
    sentence: Candidate,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onShowDetail: () -> Unit,
    onShowWordDetail: (Int) -> Unit,
    menu: OpenWordMenu? = null,
    fixedWords: List<FixedWord> = emptyList(),
    onOpenWordMenu: (Int) -> Unit = {},
    onSwapWord: (Candidate) -> Unit = {},
    onCommitThrough: (Int) -> Unit = {},
) = DetailLongPressTimeout {
    val words = sentence.words.orEmpty()
    val colors = MaterialTheme.colorScheme
    val description = sentenceDescription(sentence)
    val showDetails = stringResource(R.string.show_details)
    val fixedState = stringResource(R.string.state_fixed)
    Column(Modifier.fillMaxWidth()) {
        FlowRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(3.dp)
                    .testTag(SENTENCE_CARD_TAG)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) colors.secondaryContainer else colors.surfaceBright)
                    .semantics {
                        contentDescription = description
                        customActions =
                            listOf(
                                CustomAccessibilityAction(showDetails) {
                                    onShowDetail()
                                    true
                                },
                            )
                    }.detailAnchor(index)
                    .combinedClickable(onLongClickLabel = showDetails, onLongClick = onShowDetail, onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            words.forEachIndexed { i, word ->
                val open = menu?.word == i
                val fixed = word.isFixedIn(fixedWords)
                val showAlternatives = stringResource(R.string.show_alternatives_for, word.hanzi)
                val showWordDetails = stringResource(R.string.show_details_for, word.hanzi)
                WordBlock(
                    word = word,
                    selected = selected,
                    style = CARD_BLOCK,
                    open = open,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (open) colors.primaryContainer else Color.Transparent)
                            .then(if (fixed) Modifier.fixedMark(colors.primary) else Modifier)
                            .semantics {
                                contentDescription = wordDescription(word)
                                this.selected = open
                                if (fixed) stateDescription = fixedState
                            }.combinedClickable(
                                onClickLabel = showAlternatives,
                                onClick = { onOpenWordMenu(i) },
                                onLongClickLabel = showWordDetails,
                                onLongClick = { onShowWordDetail(i) },
                            ).padding(horizontal = 2.dp, vertical = 1.dp),
                )
            }
            if (sentence.remainingPinyin.isNotEmpty()) {
                val useSentence = stringResource(R.string.use_candidate, sentence.hanzi)
                // Its own tap, the card's: without one, a tap on it could reach the block
                // beside it, which Compose stretches to a minimum touch target.
                LeftoverBlock(
                    sentence.remainingPinyin,
                    if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    Modifier.align(Alignment.CenterVertically).clickable(onClickLabel = useSentence, onClick = onClick),
                )
            }
        }
        val word = menu?.let { words.getOrNull(it.word) }
        if (menu != null && word != null) {
            WordMenu(word, menu.alternatives, onSwapWord = onSwapWord, onCommitThrough = { onCommitThrough(menu.word) })
        }
    }
}

/** Whether this word of a sentence sits on the span of one of [fixedWords]. */
private fun Candidate.isFixedIn(fixedWords: List<FixedWord>): Boolean {
    val on = span ?: return false
    return fixedWords.any { it.span == on }
}

/** The mark under a Fixed word's block: a short accent bar, so a swapped word stands out. */
private fun Modifier.fixedMark(color: Color): Modifier =
    drawBehind {
        val inset = size.width * 0.2f
        drawLine(color, Offset(inset, size.height - 1.5f), Offset(size.width - inset, size.height - 1.5f), strokeWidth = 3f)
    }

/** The word menu under a Sentence candidate's card. */
const val WORD_MENU_TAG = "wordMenu"

/**
 * One word's menu, as a chip row under the card (#37): every alternative on the word's span,
 * scrolling sideways, then "Commit through <word>", which stays in view at the row's end
 * however many alternatives there are. The word in the sentence now is marked among them.
 */
@Composable
private fun WordMenu(
    word: Candidate,
    alternatives: List<Candidate>,
    onSwapWord: (Candidate) -> Unit,
    onCommitThrough: () -> Unit,
) {
    val alternativesFor = stringResource(R.string.alternatives_for, word.hanzi)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 3.dp, vertical = 2.dp)
                .testTag(WORD_MENU_TAG)
                .semantics {
                    contentDescription = alternativesFor
                    isTraversalGroup = true
                },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(alternatives) { alternative ->
                AlternativeChip(alternative, current = alternative.hanzi == word.hanzi, onClick = { onSwapWord(alternative) })
            }
        }
        Text(
            text = stringResource(R.string.commit_through, word.hanzi),
            color = MaterialTheme.colorScheme.onPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onCommitThrough)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
        )
    }
}

/** One alternative in the word menu: its Hanzi and reading over a one-sense gloss. */
@Composable
private fun AlternativeChip(
    alternative: Candidate,
    current: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val text = if (current) colors.onSecondaryContainer else colors.onSurface
    val secondary = if (current) colors.onSecondaryContainer else colors.onSurfaceVariant
    val use = stringResource(R.string.use_candidate, alternative.hanzi)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (current) colors.secondaryContainer else colors.surfaceBright)
                .semantics(mergeDescendants = true) {
                    contentDescription = wordDescription(alternative)
                    selected = current
                }.clickable(onClickLabel = use, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = alternative.hanzi, color = text, fontSize = 17.sp, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text(text = alternative.pinyinMarks, color = secondary, fontSize = 10.sp, maxLines = 1)
        }
        Text(
            text = wordGloss(alternative.shortGloss),
            color = secondary,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 72.dp),
        )
    }
}

/** The pinyin a partial sentence leaves over, faded and underlined, labelled "next" as on web. */
@Composable
private fun LeftoverBlock(
    leftover: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val then = stringResource(R.string.then_leftover, leftover)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.semantics { contentDescription = then },
    ) {
        Text(
            text = leftover,
            color = color,
            fontSize = 16.sp,
            modifier =
                Modifier.drawBehind {
                    drawLine(
                        color.copy(alpha = 0.6f),
                        Offset(0f, size.height),
                        Offset(size.width, size.height),
                        strokeWidth = 1.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)),
                    )
                },
        )
        Text(text = stringResource(R.string.next_leftover), color = color, fontSize = 9.sp)
    }
}
