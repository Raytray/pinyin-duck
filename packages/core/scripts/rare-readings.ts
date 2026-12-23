/**
 * Which readings are rarer than their frequency says (#133).
 *
 * Frequency data counts written words, so every reading of a written form gets the whole
 * word's count: 行 héng would rank like xíng. A reading (a group, `simplified|pinyinNumbers`)
 * with no HSK level is discounted when
 *
 * - a sibling, another reading of the same simplified form, has one, or
 * - its definitions are only cross-references and a sibling's are not.
 *
 * Entries stay separate (ADR 0001); only their frequency changes.
 */

import { onlyCrossReferences } from './cross-references.js';
import type { DictionaryEntry } from './build-dictionary.js';

/** What a discounted reading keeps of the word's frequency, as a surname-only entry does. */
export const RARE_READING_FACTOR = 0.1;

/**
 * Readings the rules catch that are in everyday use, from going through every affected
 * reading by hand. Keyed `simplified|pinyinNumbers`.
 */
export const COMMON_READINGS: ReadonlySet<string> = new Set([
  // Words of their own.
  '了|liao3', // to finish: 受不了, 不得了
  '假|jia4', // vacation: 放假
  '应|ying1', // should
  '喂|wei2', // hello, on the phone
  '子|zi3',
  '同行|tong2 xing2', // to travel together
  '倒车|dao4 che1', // to reverse a car
  '东西|dong1 xi1', // east and west
  '尽量|jin4 liang4', // as much as possible
  // Neutral-tone and erhua readings, which are how the word is said.
  '出来|chu5 lai5',
  '过来|guo4 lai5',
  '过去|guo4 qu5',
  '花儿|hua1 r5',
  // Interjections and particles, each tone a use of its own.
  '啊|a2',
  '啊|a3',
  '啊|a4',
  '哦|o2',
  '哦|o5',
  '唉|ai1',
  '啦|la1',
  '呀|ya5',
  '哇|wa5',
  '诶|ei1',
  '诶|ei2',
  '诶|ei3',
  '诶|ei4',
]);

/** The keys of the discounted readings among `groups`, whose HSK levels are `hskLevels`. */
export function rareReadings(
  groups: ReadonlyMap<string, DictionaryEntry[]>,
  hskLevels: ReadonlyMap<string, number>
): Set<string> {
  const readings = new Map<string, { key: string; hsk: boolean; pointer: boolean }[]>();
  for (const [key, group] of groups) {
    const { simplified } = group[0];
    const definitions = group.flatMap((entry) => entry.lines.flatMap((line) => line.definitions));
    const reading = { key, hsk: hskLevels.has(key), pointer: onlyCrossReferences(definitions) };
    const siblings = readings.get(simplified);
    if (siblings) siblings.push(reading);
    else readings.set(simplified, [reading]);
  }

  const rare = new Set<string>();
  for (const siblings of readings.values()) {
    const anyHsk = siblings.some((reading) => reading.hsk);
    const anyMeaning = siblings.some((reading) => !reading.pointer);
    for (const { key, hsk, pointer } of siblings) {
      if (!hsk && (anyHsk || (pointer && anyMeaning)) && !COMMON_READINGS.has(key)) rare.add(key);
    }
  }
  return rare;
}
