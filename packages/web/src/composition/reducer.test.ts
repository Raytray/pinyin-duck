import { describe, expect, it } from 'vitest';
import type { Candidate, FixedWord } from '@pinyinduck/core';
import {
  candidatesOf,
  createCompositionReducer,
  initialCompositionState,
  wordMenuOf,
  type CompositionAction,
  type CompositionEnv,
  type CompositionState,
} from './reducer';

/** A candidate with only what the composition rules read. */
function candidate(hanzi: string, extra: Partial<Candidate> = {}): Candidate {
  return { id: hanzi, hanzi, simplified: hanzi, traditional: hanzi, remainingPinyin: '', ...extra } as Candidate;
}

const word = (hanzi: string, start: number, end: number, pinyinNumbers: string) =>
  candidate(hanzi, { span: { start, end }, pinyinNumbers });

const SENTENCE = candidate('我想喝', { words: [word('我', 0, 2, 'wo3'), word('想', 2, 7, 'xiang3'), word('喝', 7, 9, 'he1')] });

/** Twelve numbered candidates for `shi`, a prefix word for `nihao`, a sentence for `woxianghe`. */
const RESULTS: Record<string, Candidate[]> = {
  shi: Array.from({ length: 12 }, (_, i) => candidate(`是${i}`)),
  nihao: [candidate('你好'), candidate('你', { remainingPinyin: 'hao' })],
  hao: [candidate('好')],
  woxianghe: [SENTENCE, candidate('我', { remainingPinyin: 'xianghe' })],
  xiang3he1: [candidate('想喝')],
  "wo3xiang3he1": [SENTENCE],
  he: [candidate('喝')],
};

function setup(options: Partial<CompositionEnv> = {}) {
  const searches: (readonly FixedWord[])[] = [];
  const env: CompositionEnv = {
    pageSize: 5,
    pending: false,
    search: (buffer, script, fixedWords) => {
      searches.push(fixedWords);
      const candidates = (RESULTS[buffer] ?? []).map((c) =>
        script === 'traditional' ? { ...c, hanzi: `繁${c.hanzi}` } : c
      );
      return { query: buffer, segments: [], candidates, total: candidates.length };
    },
    alternatives: (_buffer, span) => [word('向', span.start, span.end, 'xiang4'), word('想', span.start, span.end, 'xiang3')],
    ...options,
  };
  const reducer = createCompositionReducer(env);
  const run = (state: CompositionState, ...actions: CompositionAction[]) => actions.reduce(reducer, state);
  return { env, run, searches };
}

const start = initialCompositionState('simplified');
const caretAt = (position: number) => ({ start: position, end: position });
const type = (letters: string, at = 0): CompositionAction[] =>
  [...letters].map((letter) => ({ type: 'letter', letter, selection: caretAt(at) }));
const space: CompositionAction = { type: 'space', selection: caretAt(0) };
const enter: CompositionAction = { type: 'enter', selection: caretAt(0) };

describe('composing', () => {
  it('collects letters in lower case, leaving the text alone', () => {
    const state = setup().run(start, ...type('NiHao'));
    expect(state.buffer).toBe('nihao');
    expect(state.text).toBe('');
  });

  it('commits the highlighted candidate on Space, at the caret', () => {
    const state = setup().run(
      { ...start, text: '甲乙', caret: 2 },
      ...type('nihao', 1),
      space
    );
    expect(state).toMatchObject({ text: '甲你好乙', caret: 3, caretRestore: { position: 3 }, buffer: '' });
  });

  it('replaces a selection when a composition starts', () => {
    const state = setup().run(
      { ...start, text: '甲乙丙', caret: 0 },
      { type: 'letter', letter: 'n', selection: { start: 1, end: 2 } }
    );
    expect(state).toMatchObject({ text: '甲丙', caret: 1, buffer: 'n' });
  });

  it('keeps the pinyin a prefix word left to compose next', () => {
    const state = setup().run(start, ...type('nihao'), { type: 'select', index: 1 });
    expect(state).toMatchObject({ text: '你', buffer: 'hao' });
  });

  it('commits the pinyin as typed on Enter, or on Space with no candidate', () => {
    expect(setup().run(start, ...type('nihao'), enter)).toMatchObject({ text: 'nihao', buffer: '' });
    expect(setup().run(start, ...type('qqq'), space)).toMatchObject({ text: 'qqq', buffer: '' });
  });

  it('commits nothing while the dictionary is loading', () => {
    const { run } = setup({ pending: true });
    const composing = run(start, ...type('nihao'));
    const comma: CompositionAction = { type: 'punctuation', mark: '，', selection: caretAt(0) };
    for (const action of [space, enter, comma]) expect(run(composing, action)).toBe(composing);
  });

  it('follows punctuation onto the highlighted candidate', () => {
    const state = setup().run(start, ...type('nihao'), { type: 'punctuation', mark: '。', selection: caretAt(0) });
    expect(state).toMatchObject({ text: '你好。', buffer: '' });
  });

  it('edits the buffer on Backspace, and ends the composition on Escape', () => {
    const { run } = setup();
    const composing = run(start, ...type('nihao'));
    expect(run(composing, { type: 'backspace', selection: caretAt(0) }).buffer).toBe('niha');
    expect(run(composing, { type: 'escape' })).toMatchObject({ text: '', buffer: '' });
  });

  it('ignores native textarea changes until the composition ends', () => {
    const { run } = setup();
    const composing = run(start, ...type('ni'));
    const paste: CompositionAction = { type: 'input', text: 'pasted', caret: 6 };
    expect(run(composing, paste)).toBe(composing);
    expect(run(start, paste)).toMatchObject({ text: 'pasted', caret: 6 });
  });
});

describe('editing the committed text', () => {
  const text = { ...start, text: '甲𠀀乙', caret: 3 };

  it('erases a whole code point on either side of the caret', () => {
    const { run } = setup();
    expect(run(text, { type: 'backspace', selection: caretAt(3) })).toMatchObject({ text: '甲乙', caret: 1 });
    expect(run(text, { type: 'delete', selection: caretAt(1) })).toMatchObject({ text: '甲乙', caret: 1 });
  });

  it('erases or cuts a selection, and clears everything', () => {
    const { run } = setup();
    expect(run(text, { type: 'cut', selection: { start: 0, end: 3 } }).text).toBe('乙');
    expect(run(text, { type: 'delete', selection: { start: 0, end: 3 } }).text).toBe('乙');
    expect(run(text, { type: 'clear' })).toMatchObject({ text: '', caret: 0 });
  });
});

describe('paging and selection', () => {
  const { env, run } = setup();
  const composing = run(start, ...type('shi'));
  const highlighted = (state: CompositionState) => candidatesOf(state, env).page[state.selected].hanzi;

  it('pages forwards and back, stopping at both ends', () => {
    const last = run(composing, { type: 'nextPage' }, { type: 'nextPage' }, { type: 'nextPage' });
    expect(last).toMatchObject({ page: 2, selected: 0 });
    expect(candidatesOf(last, env)).toMatchObject({ totalPages: 3 });
    expect(run(composing, { type: 'prevPage' }).page).toBe(0);
  });

  it('moves the highlight across page boundaries', () => {
    const next: CompositionAction = { type: 'move', direction: 'next' };
    const second = run(composing, next, next, next, next, next);
    expect(second).toMatchObject({ page: 1, selected: 0 });
    expect(highlighted(run(second, { type: 'move', direction: 'prev' }))).toBe('是4');
  });

  it('picks a candidate of the page by digit', () => {
    expect(run(composing, { type: 'nextPage' }, { type: 'digit', digit: 2 }).text).toBe('是6');
  });

  it('swallows a digit with no candidate, so a tone number never enters the buffer', () => {
    const lastPage = run(composing, { type: 'nextPage' }, { type: 'nextPage' });
    for (const digit of [0, 4, 9]) expect(run(lastPage, { type: 'digit', digit })).toBe(lastPage);
  });

  it('goes back to the first candidate when the buffer or the script changes', () => {
    const moved = run(composing, { type: 'nextPage' }, { type: 'highlight', index: 3 });
    expect(run(moved, ...type('x'))).toMatchObject({ page: 0, selected: 0 });
    const traditional = run(moved, { type: 'toggleScript' });
    expect(traditional).toMatchObject({ script: 'traditional', page: 0, selected: 0, buffer: 'shi' });
    expect(run(traditional, space).text).toBe('繁是0');
  });
});

describe('Candidate detail', () => {
  const { run } = setup();
  const composing = run(start, ...type('nihao'));

  it('opens and closes on the highlighted candidate, counting each opening', () => {
    const open = run(composing, { type: 'toggleDetail' });
    expect(open).toMatchObject({ detailRequested: true, detailOpens: 1 });
    expect(run(open, { type: 'toggleDetail' })).toMatchObject({ detailRequested: false, detailOpens: 1 });
    expect(run(open, { type: 'toggleDetail', index: 1 })).toMatchObject({ selected: 1, detailOpens: 2 });
  });

  it('closes on Escape before the composition does, and with the composition', () => {
    const open = run(composing, { type: 'toggleDetail' });
    expect(run(open, { type: 'escape' })).toMatchObject({ detailRequested: false, buffer: 'nihao' });
    expect(run(open, space).detailRequested).toBe(false);
  });
});

describe('Fixed words', () => {
  const next: CompositionAction = { type: 'wordCursor', direction: 'next' };
  const prev: CompositionAction = { type: 'wordCursor', direction: 'prev' };

  it('moves the word cursor along a sentence and off either end', () => {
    const { env, run } = setup();
    const composing = run(start, ...type('woxianghe'));
    expect(run(composing, prev).menuWord).toBe(2);
    expect(run(composing, next, next).menuWord).toBe(1);
    expect(run(composing, next, prev).menuWord).toBeNull();
    expect(wordMenuOf(run(composing, next), env)).toMatchObject({ index: 0, wordIndex: 0 });
  });

  it('moves the highlight instead on a candidate that is not a sentence', () => {
    const { run } = setup();
    expect(run(start, ...type('shi'), next).selected).toBe(1);
  });

  it('fixes the alternative picked by digit, and searches with it from then on', () => {
    const { run, env, searches } = setup();
    const state = run(start, ...type('woxianghe'), next, next, { type: 'digit', digit: 1 });
    const fixed = { span: { start: 2, end: 7 }, word: { simplified: '向', traditional: '向', pinyinNumbers: 'xiang4' } };
    expect(state).toMatchObject({ fixedWords: [fixed], menuWord: null, selected: 0 });
    candidatesOf(state, env);
    expect(searches.at(-1)).toEqual([fixed]);

    const backspaced = run(state, ...Array<CompositionAction>(3).fill({ type: 'backspace', selection: caretAt(0) }));
    expect(backspaced).toMatchObject({ buffer: 'woxian', fixedWords: [] });
    expect(run(state, space).fixedWords).toEqual([]);
  });

  it('commits through the menu word on Enter and composes the rest', () => {
    const { run } = setup();
    const state = run(start, ...type('woxianghe'), next, enter);
    expect(state).toMatchObject({ text: '我', buffer: 'xianghe', menuWord: null });
  });

  it('maps the word span past tone digits still in the buffer', () => {
    const { run } = setup();
    const toned = { ...start, buffer: 'wo3xiang3he1' };
    expect(run(toned, next, { type: 'commitThrough' })).toMatchObject({ text: '我', buffer: 'xiang3he1' });
  });

  it('closes the menu on Escape, keeping the composition', () => {
    const { run } = setup();
    expect(run(start, ...type('woxianghe'), next, { type: 'escape' })).toMatchObject({
      menuWord: null,
      buffer: 'woxianghe',
    });
  });
});
