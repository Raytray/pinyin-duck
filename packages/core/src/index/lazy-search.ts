/**
 * Search over the B-tree dictionary.
 *
 * The search is synchronous, and it decodes only the pages a query touches rather than
 * materializing all 122k entries:
 *
 *   1. exact matches come from a single root-to-leaf descent
 *   2. prefix matches come from that descent plus a bounded forward leaf scan
 *   3. a multi-syllable query also looks up each leading run of its syllables, so `nihao`
 *      can still offer `你` and `womenjintian` offers `我们`
 *
 * Ranking goes through the shared `scoreEntry` and `compareScored`. Memory is bounded
 * by the page cache plus the `maxMatches` scan budget, not the dictionary size.
 *
 * Alongside the words it offers at most one Sentence candidate (`sentence/`), placed by the
 * rules of issue #30: candidates that leave nothing to compose come first; among them the
 * sentence leads only when its path score beats every such word scored as a one-word path;
 * a partial sentence ranks above words that cover less of the query; and a sentence showing
 * the same Hanzi as a word candidate is dropped, the word winning.
 */

import type { Candidate, SearchOptions, SearchResult, ScriptType, Span } from '../types.js';
import {
  cleanPinyin,
  cleanQuery,
  normalizePinyin,
  parseToneFilter,
  pinyinAfter,
  pinyinNumbersToMarks,
  segmentPinyin,
  type ToneConstraint,
} from '../parser/pinyin.js';
import { BTreeDictionary } from '../data/btree-dictionary.js';
import type { StoredEntry } from '../data/btree-codec.js';
import type { BigramTable } from '../bigram/bigram-codec.js';
import { isSpanIn, queryBoundaries, spansForced } from '../sentence/lattice.js';
import { findSentence, oneWordPathScore, wordCost, type SentenceResult } from '../sentence/sentence-search.js';
import {
  DEFAULT_MAX_MATCHES,
  compareScored,
  entryToCandidate,
  hanziIn,
  scoreEntry,
  type ScorableEntry,
  type ScoredEntry,
} from './ranking.js';

/** The longest leading run of syllables looked up as a word, Rime's `max_word_length`. */
const MAX_LEADING_SYLLABLES = 10;

interface ScoredStoredEntry extends ScoredEntry {
  stored: StoredEntry;
  /** How much of the query the word covers: all of it, its own key, or nothing. */
  covers: number;
}

/** How much of `tonelessQuery` a word keyed `key` covers. */
function coverage(key: string, tonelessQuery: string): number {
  if (key.startsWith(tonelessQuery)) return tonelessQuery.length;
  return tonelessQuery.startsWith(key) ? key.length : 0;
}

/** Coverage first, then `compareScored`: the order the word candidates are shown in. */
function compareRanked(a: ScoredStoredEntry, b: ScoredStoredEntry): number {
  return b.covers - a.covers || compareScored(a, b);
}

/**
 * The first `k` of `items` in `compareRanked` order, without sorting the rest: a heap with
 * the worst of the leaders at its root, so each further item is compared with that one and
 * the heap never grows past `k`.
 */
function topRanked(items: Iterable<ScoredStoredEntry>, k: number): ScoredStoredEntry[] {
  const heap: ScoredStoredEntry[] = [];
  if (k <= 0) return heap;
  const worse = (i: number, j: number) => compareRanked(heap[i], heap[j]) > 0;
  const swap = (i: number, j: number) => {
    [heap[i], heap[j]] = [heap[j], heap[i]];
  };
  for (const item of items) {
    if (heap.length < k) {
      heap.push(item);
      for (let i = heap.length - 1; i > 0; ) {
        const parent = (i - 1) >> 1;
        if (!worse(i, parent)) break;
        swap(i, parent);
        i = parent;
      }
    } else if (compareRanked(item, heap[0]) < 0) {
      heap[0] = item;
      for (let i = 0; ; ) {
        let worst = i;
        const left = 2 * i + 1;
        if (left < k && worse(left, worst)) worst = left;
        if (left + 1 < k && worse(left + 1, worst)) worst = left + 1;
        if (worst === i) break;
        swap(i, worst);
        i = worst;
      }
    }
  }
  return heap.sort(compareRanked);
}

/**
 * Collects the best-scoring entry per displayed Hanzi against `query`, so dedup and ranking
 * happen in one pass with no full-dictionary materialization. With a tone filter, entries it
 * rules out (score 0 or less) are skipped. So are entries whose syllables run across a typed
 * boundary (`forced`, offsets into the whole query; `query` starts at `start` of it), so
 * `xi'an` offers 西安 but not 先.
 */
function bestPerHanzi(
  script: ScriptType,
  query: string,
  toneFilter: readonly ToneConstraint[],
  forced: readonly boolean[],
  start = 0
) {
  const chosen = new Map<string, ScoredStoredEntry>();
  const consider = (stored: StoredEntry): void => {
    // A row for one script only stands in for rows the other script shows instead.
    if (stored.onlyIn && stored.onlyIn !== script) return;
    if (!spansForced(stored.pinyinNumbers, start, start + stored.key.length, forced)) return;
    const entry = storedEntryToScorable(stored);
    const score = scoreEntry(entry, query, toneFilter);
    if (toneFilter.length > 0 && score <= 0) return;
    const hanzi = hanziIn(stored, script);
    const candidate = { entry, score, stored, covers: coverage(stored.key, query) };
    // Ties go through the shared order rather than "first seen wins", so the reading
    // that represents a hanzi does not depend on page scan order.
    const previous = chosen.get(hanzi);
    if (!previous || compareScored(candidate, previous) < 0) chosen.set(hanzi, candidate);
  };
  return { chosen, consider };
}

export interface SearchEngineOptions {
  /**
   * The bigram table Sentence candidates score word pairs with. Optional: without it every
   * pair backs off to unigram with no penalty, and the web app loads it after the dictionary.
   */
  bigrams?: BigramTable;
}

export class LazyPinyinSearchEngine {
  private readonly bigrams?: BigramTable;

  constructor(
    private readonly dictionary: BTreeDictionary,
    engineOptions: SearchEngineOptions = {}
  ) {
    this.bigrams = engineOptions.bigrams;
  }

  search(query: string, options: SearchOptions = {}): SearchResult {
    const rawQuery = query.trim().toLowerCase();
    if (!rawQuery) {
      return { query: rawQuery, segments: [], candidates: [], total: 0 };
    }

    const script: ScriptType = options.script || 'simplified';
    const limit = options.limit ?? 10;
    const offset = options.offset ?? 0;
    const maxMatches = options.maxMatches ?? DEFAULT_MAX_MATCHES;

    const segments = segmentPinyin(rawQuery);
    const tonelessQuery = cleanQuery(rawQuery);
    const toneFilter = parseToneFilter(rawQuery);
    // No letters (a lone apostrophe): the empty key is a prefix of every entry.
    if (!tonelessQuery) return { query: rawQuery, segments, candidates: [], total: 0 };

    // Where an apostrophe, a space, a hyphen or a tone digit was typed.
    const { forced } = queryBoundaries(rawQuery);

    const { chosen, consider } = bestPerHanzi(script, tonelessQuery, toneFilter, forced);
    for (const entry of this.dictionary.lookupExact(tonelessQuery)) consider(entry);
    if (!options.exactOnly) this.dictionary.scanPrefixWithin(tonelessQuery, maxMatches, consider);

    // An input longer than one word also offers the words it starts with: every leading run
    // of its syllables (`womenj` offers 我 and 我们).
    let run = 0;
    for (const segment of segments.slice(0, MAX_LEADING_SYLLABLES)) {
      run += cleanPinyin(segment).length;
      if (run >= tonelessQuery.length) break; // the whole query, looked up above
      for (const entry of this.dictionary.lookupExact(tonelessQuery.slice(0, run))) consider(entry);
    }

    const found = findSentence(this.dictionary, rawQuery, {
      script,
      toneFilter,
      bigrams: this.bigrams,
      exactOnly: options.exactOnly,
      maxMatches,
      fixedWords: options.fixedWords,
    });
    // The edited sentence (#37): the learner's own choice comes first, ahead of every word, and
    // a word showing the same Hanzi is the one dropped. Otherwise a sentence repeating a word is.
    if (found?.fixed) chosen.delete(sentenceHanzi(found, script));
    const sentence = found && !chosen.has(sentenceHanzi(found, script)) ? found : null;

    // Coverage first (#30): words that leave nothing to compose, then the rest by how much
    // of the query they cover, each group in the shared order. A broad prefix such as `s`
    // matches thousands of words, so only the ones up to the end of this page are ordered.
    const needed = offset + limit;
    const ranked =
      needed >= chosen.size ? [...chosen.values()].sort(compareRanked) : topRanked(chosen.values(), needed);

    const ordered: Array<{ item: ScoredStoredEntry } | { sentence: SentenceResult }> = ranked.map((item) => ({ item }));
    if (sentence) {
      const position = sentence.fixed ? 0 : this.sentencePosition(sentence, chosen.values(), tonelessQuery.length);
      // A slot past the words kept for this page is past the page too.
      if (position <= ordered.length) ordered.splice(position, 0, { sentence });
    }

    const total = chosen.size + (sentence ? 1 : 0);
    // What a pick leaves is cut from this: as typed, apostrophes and tones included, but with
    // ü as the dictionary spells it.
    const typed = normalizePinyin(rawQuery);
    const candidates = ordered
      .slice(offset, offset + limit)
      .map((slot) =>
        'sentence' in slot
          ? sentenceToCandidate(slot.sentence, script, tonelessQuery, typed)
          : storedEntryToCandidate(slot.item.stored, script, tonelessQuery, typed)
      );

    return {
      query: rawQuery,
      segments,
      candidates,
      total,
    };
  }

  /**
   * Where the Sentence candidate goes among the ranked words (#30).
   *
   * A full sentence leads when no word covers the whole query, or when its path score beats
   * every word that does, scored as a one-word path; otherwise it goes right after those words
   * (a tie goes to the word: the bias is toward fewer words). A partial sentence goes before
   * the first word that covers less of the query than it does.
   */
  private sentencePosition(sentence: SentenceResult, words: Iterable<ScoredStoredEntry>, queryLength: number): number {
    const cost = wordCost(this.dictionary);
    let fullWords = 0;
    let bestWord = -Infinity;
    // Words are ranked by coverage first, so a partial sentence goes after this many.
    let coveringAsMuch = 0;
    for (const word of words) {
      if (word.covers >= sentence.covered) coveringAsMuch++;
      if (word.covers !== queryLength) continue;
      fullWords++;
      bestWord = Math.max(bestWord, oneWordPathScore(word.entry.frequency, cost));
    }
    if (!sentence.full) return coveringAsMuch;
    return fullWords === 0 || sentence.score > bestWord ? 0 : fullWords;
  }

  /**
   * The alternatives a word menu offers for one word of a Sentence candidate (#37): every
   * entry whose key is exactly the span `[start, end)` of the toneless query, one per Hanzi
   * in the active script, in word-candidate order (`scoreEntry` on the span, then
   * `compareScored`). Rare words are included, since a word the learner picks becomes a
   * fixed word and skips `MIN_SENTENCE_WORD_FREQUENCY`. A tone typed inside the span, or
   * right after its last syllable, keeps only the readings with that tone. A tone typed on
   * another word says nothing here.
   *
   * It never changes word boundaries, nor offers a word that runs across an apostrophe or
   * space typed inside the span anywhere but between its own syllables: a longer or shorter span is a different question. The
   * one exception is a span that ends the query, where the last word may have been a
   * completion (`kafe` → 咖啡), so keys that start with the span are offered after the exact
   * ones, unless `exactOnly`. Each candidate carries `span`, so it can be passed back as a
   * `FixedWord` as is. An out-of-range span gives an empty list.
   */
  alternativesForSpan(
    query: string,
    span: Span,
    options: Pick<SearchOptions, 'script' | 'exactOnly' | 'maxMatches'> = {}
  ): Candidate[] {
    const rawQuery = query.trim().toLowerCase();
    const script: ScriptType = options.script || 'simplified';
    const maxMatches = options.maxMatches ?? DEFAULT_MAX_MATCHES;
    const { toneless, forced } = queryBoundaries(rawQuery);
    if (!isSpanIn(span, toneless.length)) return [];
    const { start, end } = span;
    const key = toneless.slice(start, end);
    // The typed tones that fall on this span, as offsets into it.
    const toneFilter = parseToneFilter(rawQuery)
      .filter(({ offset }) => offset > start && offset <= end)
      .map(({ offset, tone }) => ({ offset: offset - start, tone }));

    // A word never runs across an apostrophe or space typed inside the span. One typed at its
    // end belongs to what follows, unless the span ends the query, where it stops a completion
    // running on past it.
    const boundaries = end === toneless.length ? forced : forced.slice(0, end);
    const { chosen, consider } = bestPerHanzi(script, key, toneFilter, boundaries, start);
    for (const entry of this.dictionary.lookupExact(key)) consider(entry);
    if (end === toneless.length && !options.exactOnly) {
      this.dictionary.scanPrefixWithin(key, maxMatches, (entry) => {
        if (entry.key.length > key.length) consider(entry);
      });
    }
    return Array.from(chosen.values())
      .sort(compareScored)
      .map(({ stored }) => ({ ...storedEntryToCandidate(stored, script, key), span: { start, end } }));
  }
}

/** A Sentence candidate's Hanzi in the active script. */
function sentenceHanzi(sentence: SentenceResult, script: ScriptType): string {
  return sentence.words.map(({ entry }) => hanziIn(entry, script)).join('');
}

/**
 * Projects a Sentence candidate into a candidate: each word as its own candidate, and the
 * outer fields joined from them. The outer `entryIds` is empty; the words carry theirs.
 */
export function sentenceToCandidate(
  sentence: SentenceResult,
  script: ScriptType,
  tonelessQuery: string,
  query: string = tonelessQuery
): Candidate {
  const words = sentence.words.map(({ entry, start, end }) => ({
    ...storedEntryToCandidate(entry, script, tonelessQuery.slice(start, end)),
    span: { start, end },
  }));
  const join = (field: (word: Candidate) => string, separator = '') => words.map(field).join(separator);
  const simplified = join((word) => word.simplified);
  const pinyinNumbers = join((word) => word.pinyinNumbers, ' ');
  return {
    id: `${simplified}-${pinyinNumbers}`,
    hanzi: join((word) => word.hanzi),
    simplified,
    traditional: join((word) => word.traditional),
    pinyinMarks: join((word) => word.pinyinMarks, ' '),
    pinyinNumbers,
    shortGloss: join((word) => word.shortGloss, ' · '),
    frequency: 0,
    matchedPinyin: join((word) => word.matchedPinyin),
    remainingPinyin: sentence.full ? '' : pinyinAfter(query, sentence.covered),
    entryIds: [],
    words,
  };
}

/** Projects a stored leaf entry into the fields scoring needs. */
export function storedEntryToScorable(entry: StoredEntry): ScorableEntry {
  return {
    simplified: entry.simplified,
    pinyinClean: entry.key,
    pinyinNumbers: entry.pinyinNumbers,
    frequency: entry.frequency,
    hskLevel: entry.hskLevel || undefined,
    traditional: entry.traditional,
  };
}

/** Projects a stored leaf entry into a rendered candidate. */
export function storedEntryToCandidate(
  entry: StoredEntry,
  script: ScriptType,
  tonelessQuery: string,
  query: string = tonelessQuery
) {
  return entryToCandidate(
    {
      ...storedEntryToScorable(entry),
      traditional: entry.traditional,
      pinyinMarks: pinyinNumbersToMarks(entry.pinyinNumbers),
      shortGloss: entry.shortGloss,
      entryIds: entry.entryIds,
    },
    script,
    tonelessQuery,
    query
  );
}
