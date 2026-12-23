/**
 * What the search and the short glosses promise, checked on the real dictionary and bigram
 * table: a fixture cannot say which word the shipped corpus puts first. CI builds both assets
 * before the core tests; locally, run `npm run build:dict` and `npm run build:bigrams`.
 */

import { describe, it, expect, beforeAll } from 'vitest';
import * as fs from 'fs';
import * as path from 'path';

import { BTreeDictionary } from '../src/data/btree-dictionary.js';
import { BigramTable } from '../src/bigram/bigram-codec.js';
import { LazyPinyinSearchEngine } from '../src/index/lazy-search.js';
import { glossInScript } from '../src/dictionary/script-pairs.js';
import type { StoredEntry } from '../src/data/btree-codec.js';
import type { Candidate } from '../src/types.js';
import { onlyCrossReferences } from './cross-references.js';

const PUBLIC = path.resolve(__dirname, '../../web/public');
const read = (name: string) => new Uint8Array(fs.readFileSync(path.join(PUBLIC, name)));

let dictionary: BTreeDictionary;
let engine: LazyPinyinSearchEngine;

beforeAll(() => {
  dictionary = BTreeDictionary.open(read('dictionary.btree'));
  engine = new LazyPinyinSearchEngine(dictionary, { bigrams: BigramTable.open(read('bigrams.bin')) });
});

/** The first candidates for `query`, a page of five unless `limit` says more. */
const top = (query: string, limit = 5): Candidate[] => engine.search(query, { limit }).candidates;
const hanzi = (query: string, limit = 5): string[] => top(query, limit).map((candidate) => candidate.hanzi);

describe('spellings of ü (#131)', () => {
  it('offers 略 for lue and 虐 for nue', () => {
    expect(hanzi('lue')[0]).toBe('略');
    expect(hanzi('nue')[0]).toBe('虐');
  });

  it('offers the ju, qu, xu and yu words for jv, qv, xv and yv', () => {
    for (const [typed, written] of [['jv', 'ju'], ['qv', 'qu'], ['xv', 'xu'], ['yv', 'yu']]) {
      expect(hanzi(typed, 20), typed).toEqual(hanzi(written, 20));
    }
    expect(hanzi('jv')).toContain('句');
  });

  it('finds them inside longer input, typed in full or not', () => {
    expect(hanzi('celue')[0]).toBe('策略');
    expect(hanzi('nuedai')[0]).toBe('虐待');
    expect(hanzi('qinlu', 50)).not.toContain('侵略');
    expect(hanzi('qinlue')[0]).toBe('侵略');
    expect(hanzi('nuedaidongwu')[0]).toContain('虐待');
  });

  it('splits lue like lu and e only where a boundary is typed', () => {
    expect(hanzi('lue', 50)).not.toContain('路而');
    expect(hanzi("lu'e", 50)).toContain('路');
    expect(hanzi('luer')).toContain('鲁尔河');
  });
});

describe('typed syllable boundaries (#130)', () => {
  it('ranks 西安 first for xi\'an and xi an, and leaves xian as it was', () => {
    for (const query of ["xi'an", 'xi an', 'xi-an']) {
      expect(hanzi(query)[0], query).toBe('西安');
      expect(hanzi(query, 100), query).not.toContain('先');
    }
    expect(hanzi('xian')[0]).toBe('先');
  });

  it('honours a boundary inside a longer query', () => {
    for (const query of ["xi'anren", 'xi an ren']) {
      expect(hanzi(query, 100), query).not.toContain('先');
      expect(hanzi(query, 100), query).not.toContain('先人');
    }
  });

  it('keeps a word the boundary is still being typed for', () => {
    expect(hanzi("xi'")).toContain('西');
    expect(hanzi("xi'", 100)).not.toContain('先');
    expect(hanzi("xi'a")).toContain('西安');
  });
});

describe('the leading words of a longer input (#137)', () => {
  const cases = [
    ['womenj', '我们'],
    ['womenjintian', '我们'],
    ['xihuanchi', '喜欢'],
    ['xianzaiwo', '现在'],
    ['zhongguorenmen', '中国人'],
    ['zhongguorenmen', '中国'],
    ["xi'anren", '西安'],
  ];

  it.each(cases)('offers %s %s on the first page, above single characters', (query, word) => {
    const page = top(query);
    const at = page.findIndex((candidate) => candidate.hanzi === word);
    const sentence = page.findIndex((candidate) => candidate.words);
    const character = page.findIndex((candidate) => !candidate.words && [...candidate.hanzi].length === 1);

    expect(at).toBeGreaterThanOrEqual(0);
    // Below the Sentence candidate, when there is one.
    expect(at).toBeGreaterThan(sentence);
    if (character >= 0) expect(at).toBeLessThan(character);
  });

  it('leaves jintian to compose after 我们 is picked from womenjintian', () => {
    const word = top('womenjintian').find((candidate) => candidate.hanzi === '我们');
    expect(word?.remainingPinyin).toBe('jintian');
  });
});

describe('rare readings (#133)', () => {
  it.each([
    ['bianyi', '便宜'],
    ['heng', '行'],
    ['hu', '和'],
    ['ga', '夹'],
    ['se', '塞'],
    ['zhuo', '着'],
  ])('%s no longer ranks %s first', (query, word) => {
    expect(hanzi(query)[0]).not.toBe(word);
  });
});

describe('short glosses (#134)', () => {
  /** Every row of the shipped dictionary. */
  const rows = (): StoredEntry[] => {
    const all: StoredEntry[] = [];
    dictionary.scanPrefix('', (entry) => {
      all.push(entry);
    });
    return all;
  };

  it('gives every HSK word a meaning rather than a pointer', () => {
    const pointers = rows()
      // The rows a simplified candidate shows. A traditional-only row can be a rare variant
      // headword whose target is a pointer too, which is left alone.
      .filter((entry) => entry.hskLevel > 0 && entry.onlyIn !== 'traditional')
      .filter((entry) => onlyCrossReferences(entry.shortGloss.split(' / ')))
      .map((entry) => `${entry.simplified} ${entry.shortGloss}`);
    expect(pointers).toEqual([]);
  });

  it('shows no traditional|simplified pair in either script', () => {
    const raw = rows().flatMap((entry) =>
      (['simplified', 'traditional'] as const)
        .map((script) => glossInScript(entry.shortGloss, script))
        .filter((gloss) => gloss.includes('|'))
    );
    expect(raw).toEqual([]);
  });

  it.each([
    ['guangzhou', '广州', 'Guangzhou'],
    ['yidianr', '一点儿', 'a bit'],
    ['tijian', '体检', 'physical examination'],
  ])('%s says what %s means', (query, word, meaning) => {
    expect(top(query).find((candidate) => candidate.hanzi === word)?.shortGloss).toContain(meaning);
  });
});

describe('short glosses without leftovers (#135)', () => {
  it('has no measure words, dangling pronunciation note or empty parentheses', () => {
    const leftovers: string[] = [];
    dictionary.scanPrefix('', (entry) => {
      // A note with its reading taken out is left dangling; "the Taiwan pr. of 垃圾" is not.
      if (/CL:|(^|\/ )(Taiwan|also) pr\.|(Taiwan|also) pr\.\s*($|[)/…])|\(\s*\)/.test(entry.shortGloss)) {
        leftovers.push(`${entry.simplified} ${entry.shortGloss}`);
      }
    });
    expect(leftovers).toEqual([]);
  });

  it.each([
    ['wo', '喔', /^(?!.*Taiwan).*\S/],
    ['chuang', '床', /^bed/],
    ['zhi', '只', /^(?!\()/],
  ])('%s starts %s with its meaning', (query, word, gloss) => {
    const found = engine.search(query, { limit: 100 }).candidates;
    expect(found.find((candidate) => candidate.hanzi === word)?.shortGloss).toMatch(gloss);
  });
});

describe('pinyin left over after a candidate is picked', () => {
  const remaining = (query: string, word: string) =>
    engine.search(query, { limit: 100 }).candidates.find((candidate) => candidate.hanzi === word)?.remainingPinyin;

  it.each([
    ["wolu'e", '我', "lu'e"],
    ["xi'anxi'an", '西安', "xi'an"],
    ['wo3hao3', '我', 'hao3'],
    ["wo lu'e", '我', "lu'e"],
    // The dictionary's spelling of ü, which the sentence card shows ("then ü").
    ['wov', '我', 'ü'],
  ])('keeps what was typed: %s, picking %s', (query, word, rest) => {
    expect(remaining(query, word)).toBe(rest);
  });

  it('keeps what was typed after a partial Sentence candidate', () => {
    const sentence = top("woxianghekafeiq'q").find((candidate) => candidate.words);
    expect(sentence?.remainingPinyin).toBe("q'q");
    const partial = top('woxianghekafeiv').find((candidate) => candidate.words);
    expect(partial?.remainingPinyin).toBe('ü');
  });
});

describe('a boundary typed at the end of the query (#130)', () => {
  it('keeps the word menu from completing across it', () => {
    const hanziFor = (query: string) =>
      engine.alternativesForSpan(query, { start: 0, end: 2 }).map((candidate) => candidate.hanzi);
    expect(hanziFor('xi')).toContain('先');
    expect(hanziFor("xi'")).not.toContain('先');
    expect(hanziFor("xi'")).toContain('西安');
  });
});
