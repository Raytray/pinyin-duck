/**
 * Utilities for cleaning and formatting dictionary definitions into
 * concise, readable candidate card glosses for language learners.
 *
 * A short gloss shows only a few characters on a phone, so it spends them on meaning: measure
 * words and pronunciations are left out (the Candidate detail has both), and a note on usage
 * follows the meaning it is about.
 */

import { SCRIPT_PAIR } from './script-pairs.js';

/** How long a short gloss may be. */
export const MAX_GLOSS = 65;

/** Readings in brackets, as CC-CEDICT writes them: `[ge4]`, `[lu:4 se4]`, `[nu : 3]`. */
const READING = /\[[a-z0-9\s:,·'’]+\]/gi;

/** Measure words, to the end of the list or of the note holding them: "CL:張|张[zhang1]". */
const MEASURE_WORDS = /[,;]?\s*\bCL:[^()]*/g;

/** A note on how the word is said: "also pr. [shei2]", "Taiwan pr. [wei2] or [wei4]". */
const PRONUNCIATION =
  /[,;]?\s*(?:(?:also|but|Taiwan|Tw|old|formerly|colloquially|coll\.)\s+)*\bpr\.\s*\[[^\]]*\](?:\s*(?:,|or|and)\s*\[[^\]]*\])*(?:\s+(?:in Taiwan|for this sense))?/gi;

/** A definition that opens as such a note, however the reading after it is written. */
const PRONUNCIATION_ONLY = /^(?:also|Taiwan) pr\./i;

/** A whole parenthetical that was nothing but what was taken out of it. */
const EMPTY_NOTE = /\(\s*(?:(?:also|or|and|in Taiwan)\s*)?[,;:]?\s*\)/g;

/** Parentheticals that are part of the phrase they open, not a note on it: "(one's) own". */
const PART_OF_THE_PHRASE = /^(?:a|an|the|to|in|on|of|at|one's|sb's|sth)$/i;

/** Where the parenthetical opening `text` closes, or -1. Parentheticals nest. */
function closingParenthesis(text: string): number {
  let depth = 0;
  for (let i = 0; i < text.length; i++) {
    if (text[i] === '(') depth++;
    else if (text[i] === ')' && --depth === 0) return i;
  }
  return -1;
}

/** "(onom.) cry of a rooster" as "cry of a rooster (onom.)": the meaning first. */
function meaningFirst(sense: string): string {
  const notes: string[] = [];
  let rest = sense;
  while (rest.startsWith('(')) {
    const close = closingParenthesis(rest);
    // Only a note standing apart from a meaning that follows: not "(re)build", not a sense
    // that is nothing but the note.
    if (close < 0 || rest[close + 1] !== ' ' || PART_OF_THE_PHRASE.test(rest.slice(1, close))) break;
    notes.push(rest.slice(0, close + 1));
    rest = rest.slice(close + 2).trim();
  }
  return [rest, ...notes].join(' ');
}

/** One definition as a short gloss shows it; empty when it had no meaning to show. */
function cleanDefinition(definition: string): string {
  if (PRONUNCIATION_ONLY.test(definition)) return '';
  const sense = definition
    .replace(PRONUNCIATION, '')
    .replace(MEASURE_WORDS, '')
    .replace(READING, '')
    .replace(EMPTY_NOTE, '')
    .replace(/\s{2,}/g, ' ')
    .replace(/\(\s*[,;]\s*/g, '(')
    .replace(/\s+([,;)])/g, '$1')
    .replace(/^[\s,;:]+|[\s,;:]+$/g, '');
  return meaningFirst(sense);
}

/**
 * Cleans a list of raw CC-CEDICT definition lines and produces a crisp, readable gloss.
 *
 * Example input: ["hello", "how are you"]
 * Example output: "hello / how are you"
 *
 * Empty when the lines hold no meaning, such as only measure words.
 */
export function formatGloss(rawDefs: string[], maxLength: number = MAX_GLOSS): string {
  const cleanedDefs: string[] = [];

  for (const def of rawDefs) {
    const sense = cleanDefinition(def.trim());
    if (!sense) continue;

    // Filter out archaic / cross reference indicators if we have other meanings
    if (/^(variant of|see also|same as|archaic variant of)/i.test(sense) && cleanedDefs.length > 0) {
      continue;
    }

    if (!cleanedDefs.includes(sense)) {
      cleanedDefs.push(sense);
    }

    if (cleanedDefs.length >= 3) break;
  }

  return truncateGloss(cleanedDefs.join(' / '), maxLength);
}

/** Cuts a gloss to `maxLen` characters, ending in "…". */
export function truncateGloss(text: string, maxLen: number = MAX_GLOSS): string {
  if (text.length <= maxLen) return text;
  let cut = maxLen - 1;
  // Never through a `traditional|simplified` pair, which would show both forms.
  for (const pair of text.matchAll(SCRIPT_PAIR)) {
    if (pair.index < cut && cut < pair.index + pair[0].length) cut = pair.index;
  }
  return text.slice(0, cut).trimEnd() + '…';
}
