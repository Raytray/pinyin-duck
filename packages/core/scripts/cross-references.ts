/**
 * Which CC-CEDICT definitions only point somewhere else: "see 西安市", "erhua variant of 好玩",
 * "used in 躊躇", "abbr. for 體格檢查". A short gloss that only does this says nothing, so the
 * build gives it the meaning of the word referred to, and ranks a reading that only does
 * this below its siblings (`rare-readings.ts`).
 */

import type { CrossRef } from '../src/detail/detail-codec.js';
import { formatGloss, MAX_GLOSS } from '../src/dictionary/gloss.js';
import { glossInScript } from '../src/dictionary/script-pairs.js';
import { normalizePinyin } from '../src/parser/pinyin.js';
import { classifyDefinition, HANZI_WORD, isCommonLine, parseRichText } from './build-detail.js';
import type { DictionaryEntry, RawCedictLine } from './build-dictionary.js';

/** Stands for a word `parseRichText` found, in the text the pattern below reads. */
const FOUND = '\u0001';

/**
 * A reference: a word `parseRichText` found, or bare Hanzi, which it leaves as text when
 * CC-CEDICT gives neither a reading nor a `trad|simp` pair.
 */
const REFERENCE = String.raw`(?:${FOUND}|${HANZI_WORD})`;

/** The words that introduce a reference, after any notes such as "(dialect)". */
const POINTER = String.raw`(?:see(?: also)?|used in|same as|erhua form of|also written|abbr\. (?:for|to|of)|(?:[\w()-]+ ){0,3}variant of)`;

const CROSS_REFERENCE = new RegExp(
  String.raw`^((?:\([^)]*\)\s*)*${POINTER})\s+(${REFERENCE})((?:\s*(?:,|and|or|、)\s*${REFERENCE})*)(?:\s*\([^)]*\))*$`,
  'u'
);

/** What a definition that is only a cross-reference says. */
export interface CrossReference {
  /** The words before the target: "see", "erhua variant of". */
  pointer: string;
  /** The first word referred to, `trad|simp` or one form. */
  target: string;
  /** The target's reading, when CC-CEDICT gives one. */
  reading?: string;
}

/** The cross-reference a definition consists of, or null when it says anything of its own. */
export function crossReference(definition: string): CrossReference | null {
  // The words are read as the Candidate detail reads them. A reading on its own names none.
  const words: CrossRef[] = [];
  const text = parseRichText(definition.trim())
    .map((part) => {
      if (typeof part === 'string') return part;
      if (!part.traditional) return '';
      words.push(part);
      return FOUND;
    })
    .join('');
  const match = CROSS_REFERENCE.exec(text);
  if (!match) return null;
  const [, pointer, target] = match;
  if (target !== FOUND) return { pointer, target };
  // A note before the pointer may name words too.
  const { traditional, simplified, pinyinNumbers } = words[pointer.split(FOUND).length - 1];
  const form = traditional === simplified ? traditional : `${traditional}|${simplified}`;
  return pinyinNumbers ? { pointer, target: form, reading: pinyinNumbers } : { pointer, target: form };
}

/** A definition that carries no meaning either way: measure words, pronunciation or a note. */
function isAside(definition: string): boolean {
  const parsed = classifyDefinition(definition);
  if (parsed.type === 'measureWords') return true;
  if (parsed.type === 'tag' && /Pronounced$/.test(parsed.tag.kind)) return true;
  return /^\(.*\)$/.test(definition);
}

/** Whether `definitions` say nothing but where to look. */
export function onlyCrossReferences(definitions: readonly string[]): boolean {
  const meanings = definitions.map((definition) => definition.trim()).filter((d) => d && !isAside(d));
  return meanings.length > 0 && meanings.every((definition) => crossReference(definition) !== null);
}

/** Entries by each form a reference may name them by: either form, or `trad|simp`. */
export type TargetIndex = ReadonlyMap<string, DictionaryEntry[]>;

export function targetIndex(entries: readonly DictionaryEntry[]): TargetIndex {
  const index = new Map<string, DictionaryEntry[]>();
  for (const entry of entries) {
    const { traditional, simplified } = entry;
    for (const form of new Set([traditional, simplified, `${traditional}|${simplified}`])) {
      const named = index.get(form);
      if (named) named.push(entry);
      else index.set(form, [entry]);
    }
  }
  return index;
}

/** The least of a short gloss the borrowed meaning may be cut down to. */
const MIN_MEANING = 30;

/** The note after the borrowed meaning, which says how the two words are related. */
function relation(pointer: string, target: string): string {
  if (/used in$/.test(pointer)) return `(in ${target})`;
  if (/see also$/.test(pointer)) return `(see ${target})`;
  return `(= ${target})`;
}

/**
 * The short gloss of an entry whose gloss line only points elsewhere: the meaning of the word
 * it points to, then that word ("Xi'an, capital of Shaanxi province (= 西安市)"). Null when the
 * line says something of its own, or the target is missing or itself only points elsewhere.
 *
 * `lineOf` picks the line an entry's short gloss comes from.
 */
export function resolvedGloss(
  entry: DictionaryEntry,
  targets: TargetIndex,
  lineOf: (entry: DictionaryEntry) => RawCedictLine
): string | null {
  const definitions = lineOf(entry).definitions;
  if (!onlyCrossReferences(definitions)) return null;
  const reference = definitions.map(crossReference).find((found) => found !== null)!;
  const reading = reference.reading === undefined ? undefined : normalizePinyin(reference.reading);
  // Of several entries the reference could mean, a common word over a name, then the one
  // with the most to say, then the first in CC-CEDICT.
  const meaningful = (targets.get(reference.target) ?? [])
    .filter((target) => target !== entry && (reading === undefined || target.pinyinNumbers === reading))
    .map((target) => ({ target, line: lineOf(target) }))
    .filter(({ line }) => !onlyCrossReferences(line.definitions))
    .sort(
      (a, b) =>
        Number(isCommonLine(b.line)) - Number(isCommonLine(a.line)) ||
        b.line.definitions.length - a.line.definitions.length ||
        a.target.fileOrder - b.target.fileOrder
    );
  if (meaningful.length === 0) return null;
  const note = relation(reference.pointer, reference.target);
  // A pair in the note is one form by the time it is shown.
  const room = Math.max(MIN_MEANING, MAX_GLOSS - glossInScript(note, 'simplified').length - 1);
  const meaning = formatGloss(meaningful[0].line.definitions, room);
  return meaning ? `${meaning} ${note}` : null;
}
