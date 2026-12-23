import { describe, it, expect } from 'vitest';
import { LazyPinyinSearchEngine, storedEntryToCandidate, storedEntryToScorable } from './lazy-search';
import { DEFAULT_MAX_MATCHES } from './ranking';
import { BTreeDictionary } from '../data/btree-dictionary';
import { buildBTree } from '../data/btree-builder';
import type { DictionaryRow } from '../data/dictionary-codec';
import type { StoredEntry } from '../data/btree-codec';

const rows: DictionaryRow[] = [
  ['你好', '你好', 'ni3 hao3', 'hello; hi', 60000, 0],
  ['你', '你', 'ni3', 'you (informal)', 98000, 1],
  ['尼', '尼', 'ni2', 'nun', 30000, 0],
  ['妮', '妮', 'ni1', 'girl', 12000, 0],
  ['呢', '呢', 'ne5', 'question particle', 40000, 0],
  ['霓虹灯', '霓虹燈', 'ni2 hong2 deng1', 'neon light', 200, 0],
  ['中国', '中國', 'zhong1 guo2', 'China', 58468, 1],
  ['中', '中', 'zhong1', 'middle', 50000, 0],
  ['你好吗', '你好嗎', 'ni3 hao3 ma5', 'how are you', 5000, 1],
];

function engineWith(source = rows) {
  const dictionary = BTreeDictionary.open(
    buildBTree(source)
  );
  return { dictionary, engine: new LazyPinyinSearchEngine(dictionary) };
}

const hanziOf = (result: { candidates: { hanzi: string }[] }) =>
  result.candidates.map((c) => c.hanzi);

describe('LazyPinyinSearchEngine', () => {
  it('returns an empty result for a blank query', () => {
    const { engine } = engineWith();
    for (const query of ['', '   ']) {
      expect(engine.search(query)).toEqual({
        query: '',
        segments: [],
        candidates: [],
        total: 0,
      });
    }
  });

  it('offers nothing for a query with no letters', () => {
    // Its toneless form is empty, which as a prefix would match the whole dictionary.
    const { engine } = engineWith();
    for (const query of ["'", '’', "''", '-', '1', '3\'', '?', '你']) {
      const result = engine.search(query);
      expect(result.candidates, query).toEqual([]);
      expect(result.total, query).toBe(0);
    }
  });

  it('drops words whose syllables run across a typed boundary', () => {
    const { engine } = engineWith([
      ['先', '先', 'xian1', 'first', 90000, 1],
      ['西安', '西安', 'xi1 an1', "Xi'an", 40000, 0],
      ['西', '西', 'xi1', 'west', 60000, 1],
    ]);

    expect(hanziOf(engine.search('xian'))).toEqual(['先', '西安']);
    for (const query of ["xi'an", 'xi an', 'xi-an', "xi'a"]) {
      expect(hanziOf(engine.search(query)), query).not.toContain('先');
      expect(hanziOf(engine.search(query))[0], query).toBe('西安');
    }
  });

  it('offers every leading run of syllables, longest first', () => {
    const { engine } = engineWith([
      ['我', '我', 'wo3', 'I', 90000, 1],
      ['我们', '我們', 'wo3 men5', 'we', 80000, 1],
      ['我们的', '我們的', 'wo3 men5 de5', 'our', 5000, 0],
    ]);

    const result = engine.search('womendejia', { exactOnly: true });
    expect(hanziOf(result)).toEqual(['我们的', '我们', '我']);
    expect(result.candidates.map((c) => c.remainingPinyin)).toEqual(['jia', 'dejia', 'mendejia']);
  });

  it('ranks an exact multi-character match above a more frequent partial match', () => {
    // The headline ranking rule: 你 must not bury 你好 for the query "nihao".
    const { engine } = engineWith();
    const result = engine.search('nihao', { limit: 10 });

    expect(hanziOf(result)[0]).toBe('你好');
    expect(hanziOf(result)).toContain('你');
  });

  it('normalizes case and surrounding whitespace', () => {
    const { engine } = engineWith();
    const result = engine.search('  NIHAO  ');
    expect(result.query).toBe('nihao');
    expect(hanziOf(result)[0]).toBe('你好');
  });

  it('reports the syllables it segmented out of the query', () => {
    const { engine } = engineWith();
    expect(engine.search('nihao').segments).toEqual(['ni', 'hao']);
  });

  it('falls back to the first syllable for a multi-syllable query', () => {
    // "hao" is not a word in the fixture, so only the first-syllable fallback can
    // surface 你 as a partial match.
    const { engine } = engineWith();
    const result = engine.search('nihao', { limit: 10 });
    expect(hanziOf(result)).toContain('你');
  });

  it('paginates with limit and offset over the full ranked list', () => {
    const { engine } = engineWith();
    const all = engine.search('ni', { limit: 20 });

    const page1 = engine.search('ni', { limit: 2, offset: 0 });
    const page2 = engine.search('ni', { limit: 2, offset: 2 });

    expect(hanziOf(page1)).toEqual(hanziOf(all).slice(0, 2));
    expect(hanziOf(page2)).toEqual(hanziOf(all).slice(2, 4));
    // total is the size of the whole match set, not of the returned page.
    expect(page1.total).toBe(all.total);
  });

  it('skips prefix candidates when exactOnly is set', () => {
    const { engine } = engineWith();
    const all = hanziOf(engine.search('ni', { limit: 20 }));
    const exact = hanziOf(engine.search('ni', { limit: 20, exactOnly: true }));

    expect(exact.every((h) => all.includes(h))).toBe(true);
    expect(exact.length).toBeLessThan(all.length);
  });

  it('returns nothing for pinyin the dictionary does not contain', () => {
    const { engine } = engineWith();
    const result = engine.search('qqq');
    expect(result.candidates).toEqual([]);
    expect(result.total).toBe(0);
  });

  it('projects the traditional form when that script is selected', () => {
    const { engine } = engineWith();
    const result = engine.search('nihongdeng', { limit: 5, script: 'traditional' });

    expect(hanziOf(result)).toContain('霓虹燈');
    // The simplified form is still what identifies the candidate.
    expect(result.candidates[0].simplified).toBe('霓虹灯');
  });

  it('cuts every page out of the same ranking, whatever the page size', () => {
    // A page is selected without sorting every match, so check it against the full sort.
    const many: DictionaryRow[] = Array.from({ length: 200 }, (_, i) => {
      const hanzi = String.fromCodePoint(0x4e00 + i);
      // Repeating frequencies and levels, so ties reach the later keys of the order.
      return [hanzi, hanzi, `ni${(i % 4) + 1}`, 'x', ((i * 37) % 11) * 5000, i % 8];
    });
    const { engine } = engineWith([...rows, ...many]);
    const all = hanziOf(engine.search('ni', { limit: Infinity }));

    expect(all.length).toBeGreaterThan(200);
    for (const [limit, offset] of [[0, 0], [1, 0], [5, 0], [5, 5], [7, 130], [50, all.length - 3]]) {
      const page = engine.search('ni', { limit, offset });
      expect(hanziOf(page)).toEqual(all.slice(offset, offset + limit));
      expect(page.total).toBe(all.length);
    }
  });

  describe('a simplified form shared by several headwords', () => {
    // What the dictionary build writes for 後 hòu (entry 1) and 后 hòu (entry 0).
    const hou: DictionaryRow[] = [
      ['后', '後', 'hou4', 'behind / empress', 70000, 0, [1, 0], 'simplified'],
      ['后', '后', 'hou4', 'empress / queen', 70000, 0, [0], 'traditional'],
      ['后', '後', 'hou4', 'behind / back / rear', 70000, 0, [1], 'traditional'],
      ['猴', '猴', 'hou2', 'monkey', 20000, 0, [2]],
    ];

    it('is one candidate in simplified script, standing for both entries', () => {
      const { engine } = engineWith(hou);
      const result = engine.search('hou', { script: 'simplified' });
      expect(result.candidates.map((c) => [c.hanzi, c.shortGloss, c.entryIds])).toEqual([
        ['后', 'behind / empress', [1, 0]],
        ['猴', 'monkey', [2]],
      ]);
      expect(result.total).toBe(2);
    });

    it('is one candidate per headword in traditional script', () => {
      const { engine } = engineWith(hou);
      const result = engine.search('hou', { script: 'traditional' });
      expect(result.candidates.map((c) => [c.hanzi, c.shortGloss, c.entryIds])).toEqual([
        // Equal in every ranking term, so the traditional form settles it.
        ['后', 'empress / queen', [0]],
        ['後', 'behind / back / rear', [1]],
        ['猴', 'monkey', [2]],
      ]);
    });
  });

  it('drops an entry whose tones cannot satisfy a typed tone filter', () => {
    const { engine } = engineWith();

    // 你 is ni3 and 尼 is ni2, so a "ni3" filter must not offer 尼.
    const result = engine.search('ni3', { limit: 10 });
    expect(hanziOf(result)).toContain('你');
    expect(hanziOf(result)).not.toContain('尼');
  });

  it('settles ties by form and reading rather than by insertion order', () => {
    // Equal-score readings of one hanzi, plus equal-score distinct hanzi, inserted in an
    // order that differs from the order the tie rules pick.
    const tied: DictionaryRow[] = [
      ['甲', '甲', 'ma1', 'a', 100, 0],
      ['乙', '乙', 'ma1', 'b', 100, 0],
      ['行', '行', 'hang4', 'row', 100, 0],
      ['行', '行', 'hang2', 'to walk', 100, 0],
    ];
    const { engine } = engineWith(tied);
    const idsFor = (query: string) =>
      engine.search(query, { limit: 10 }).candidates.map((c) => c.id);

    // 乙 (U+4E59) sorts before 甲 (U+7532), and hang2 before hang4.
    for (const query of ['ma', 'm']) {
      expect(idsFor(query), query).toEqual(['乙-ma1', '甲-ma1']);
    }
    for (const query of ['hang', 'h']) {
      expect(idsFor(query), query).toEqual(['行-hang2']);
    }
  });

  it('deduplicates readings that share a displayed form', () => {
    // 行 under two readings is one candidate, not two.
    const duplicated: DictionaryRow[] = [
      ['行', '行', 'hang2', 'to walk', 50000, 0],
      ['行', '行', 'xing2', 'to conduct', 40000, 0],
      ['行', '行', 'hang2', 'duplicate', 100, 0],
    ];
    const { engine } = engineWith(duplicated);
    const result = engine.search('hang', { limit: 10 });

    expect(result.total).toBe(1);
    expect(hanziOf(result)).toEqual(['行']);
    // The more frequent reading is the one that survives.
    expect(result.candidates[0].pinyinNumbers).toBe('hang2');
  });

  it('bounds the scan so a wide prefix cannot run without limit', () => {
    // 50 readings under a two-letter prefix, none of them an exact match for it, so
    // the prefix scan is the only thing that can find them.
    const many: DictionaryRow[] = Array.from({ length: 50 }, (_, i) => [
      `字${i}`,
      `字${i}`,
      `n${i}ian3`,
      'gloss',
      i,
      0,
    ]);
    const { engine } = engineWith(many);

    const capped = engine.search('n', { limit: 50, maxMatches: 5 });
    const uncapped = engine.search('n', { limit: 50 });

    expect(capped.total).toBeLessThanOrEqual(5);
    expect(uncapped.total).toBe(50);
  });

  it('always looks up exact readings, whatever the scan budget is', () => {
    // The exact key holds the readings that match the query outright, so the budget
    // trims the prefix tail and never the exact matches themselves.
    const { engine } = engineWith();
    const result = engine.search('ni', { limit: 50, maxMatches: 1 });

    expect(hanziOf(result)).toEqual(expect.arrayContaining(['你', '尼', '妮']));
  });

  it('takes its default scan budget from the shared ranking constant', () => {
    const { engine } = engineWith();
    // Wide enough that the default path never truncates, so `total` counts every match.
    expect(DEFAULT_MAX_MATCHES).toBe(16384);
    // "ni" exactly plus "nihao", "nihaoma" and "nihongdeng" under it.
    expect(engine.search('ni', { limit: 50 }).total).toBe(6);
  });

  it('orders equally scored candidates deterministically', () => {
    // Same frequency, same HSK level, same key: only the tie-break can order these,
    // and it must not depend on page layout or scan order.
    const tied: DictionaryRow[] = [
      ['丙', '丙', 'bing3', 'third', 0, 0],
      ['甲', '甲', 'bing3', 'first', 0, 0],
      ['乙', '乙', 'bing3', 'second', 0, 0],
    ];
    const { engine } = engineWith(tied);

    const first = hanziOf(engine.search('bing', { limit: 10 }));
    const second = hanziOf(engine.search('bing', { limit: 10 }));

    // Tie order falls back to the code-unit order of the displayed form.
    expect(first).toEqual(['丙', '乙', '甲']);
    expect(second).toEqual(first);
  });

  it('keeps the leftover pinyin when a candidate is a partial match', () => {
    const { engine } = engineWith();
    const result = engine.search('nihao', { limit: 10 });
    const ni = result.candidates.find((c) => c.hanzi === '你')!;

    expect(ni.matchedPinyin).toBe('ni');
    expect(ni.remainingPinyin).toBe('hao');
  });

  it('leaves no remainder for a candidate that consumes the whole query', () => {
    const { engine } = engineWith();
    const result = engine.search('nihao', { limit: 10 });
    const nihao = result.candidates.find((c) => c.hanzi === '你好')!;

    expect(nihao.matchedPinyin).toBe('nihao');
    expect(nihao.remainingPinyin).toBe('');
  });

  it('derives tone marks for the displayed pinyin', () => {
    const { engine } = engineWith();
    const result = engine.search('nihao', { limit: 10 });

    expect(result.candidates[0].pinyinMarks).toBe('nǐ hǎo');
  });

  it('surfaces the stored gloss and frequency on each candidate', () => {
    const { engine } = engineWith();
    const [first] = engine.search('nihao', { limit: 1 }).candidates;

    expect(first.shortGloss).toBe('hello; hi');
    expect(first.frequency).toBe(60000);
  });
});

describe('storedEntry projection', () => {
  const entry: StoredEntry = {
    key: 'ni',
    simplified: '你',
    traditional: '你',
    pinyinNumbers: 'ni3',
    shortGloss: 'you',
    frequency: 100,
    hskLevel: 1,
    entryIds: [5],
  };

  it('exposes the key as the clean pinyin the scorer expects', () => {
    expect(storedEntryToScorable(entry)).toEqual({
      simplified: '你',
      pinyinClean: 'ni',
      pinyinNumbers: 'ni3',
      frequency: 100,
      hskLevel: 1,
      traditional: '你',
    });
  });

  it('treats a zero HSK level as unknown rather than HSK zero', () => {
    expect(storedEntryToScorable({ ...entry, hskLevel: 0 }).hskLevel).toBeUndefined();
  });

  it('builds a candidate with derived tone marks', () => {
    const candidate = storedEntryToCandidate(entry, 'simplified', 'nihao');

    expect(candidate.hanzi).toBe('你');
    expect(candidate.pinyinMarks).toBe('nǐ');
    expect(candidate.remainingPinyin).toBe('hao');
    expect(candidate.entryIds).toEqual([5]);
  });
});
