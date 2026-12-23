/**
 * The composition state machine: the committed text, the pinyin being composed, which
 * candidate is highlighted, and what each action does to them. The web counterpart of
 * Android's `PinyinDuckSession`.
 *
 * Free of React and the DOM: events become actions in `keymap.ts`, and the dictionary is
 * reached only through `CompositionEnv`, so the rules can be tested directly.
 */

import type { Candidate, FixedWord, ScriptType, SearchResult, Span } from '@pinyinduck/core';
import { carryFixedWords, composingAfter } from '../sentence/fixed-words';

/** Alternatives a word menu offers, one per digit key. */
const MENU_ALTERNATIVES = 9;

export interface CompositionState {
  /** The committed text, and the caret in it that the next commit goes to. */
  text: string;
  caret: number;
  /**
   * Set, as a new object each time, when an action has replaced text, so the caret is put
   * back after the textarea takes the new value.
   */
  caretRestore: { position: number } | null;
  script: ScriptType;
  /** The pinyin being composed; '' when not composing. */
  buffer: string;
  page: number;
  /** The highlighted candidate's index on the page. */
  selected: number;
  /**
   * The Fixed words the learner has chosen in the Sentence candidate being composed. The
   * engine is stateless, so they are passed on every search.
   */
  fixedWords: FixedWord[];
  /** The word of the highlighted Sentence candidate whose menu is open, or null. */
  menuWord: number | null;
  detailRequested: boolean;
  /** Counts the openings of the Candidate detail: each one asks for the detail file. */
  detailOpens: number;
}

/** What the rules need to know about the dictionary. */
export interface CompositionEnv {
  pageSize: number;
  /**
   * True only while a dictionary load is in flight. A failed load is terminal, so the
   * learner must still be able to commit the raw pinyin they typed.
   */
  pending: boolean;
  search(buffer: string, script: ScriptType, fixedWords: readonly FixedWord[]): SearchResult;
  alternatives(buffer: string, span: Span, script: ScriptType): Candidate[];
}

/** A range of the committed text, collapsed when it is only a caret. */
export interface TextSelection {
  start: number;
  end: number;
}

export type Direction = 'next' | 'prev';

export type CompositionAction =
  // Keys.
  | { type: 'letter'; letter: string; selection: TextSelection }
  | { type: 'digit'; digit: number }
  | { type: 'punctuation'; mark: string; selection: TextSelection }
  | { type: 'space'; selection: TextSelection }
  | { type: 'enter'; selection: TextSelection }
  | { type: 'backspace'; selection: TextSelection }
  | { type: 'delete'; selection: TextSelection }
  | { type: 'cut'; selection: TextSelection }
  | { type: 'escape' }
  | { type: 'cancel' }
  | { type: 'move'; direction: Direction }
  | { type: 'wordCursor'; direction: Direction }
  | { type: 'nextPage' }
  | { type: 'prevPage' }
  // The popup. `toggleDetail` with no index means the highlighted candidate.
  | { type: 'select'; index: number }
  | { type: 'highlight'; index: number }
  | { type: 'toggleDetail'; index?: number }
  | { type: 'toggleWordMenu'; index: number; wordIndex: number }
  | { type: 'swapWord'; alternative: number }
  | { type: 'commitThrough' }
  // The textarea and the toolbar.
  | { type: 'input'; text: string; caret: number }
  | { type: 'caret'; position: number }
  | { type: 'toggleScript' }
  | { type: 'clear' };

export function initialCompositionState(script: ScriptType): CompositionState {
  return {
    text: '',
    caret: 0,
    caretRestore: null,
    script,
    buffer: '',
    page: 0,
    selected: 0,
    fixedWords: [],
    menuWord: null,
    detailRequested: false,
    detailOpens: 0,
  };
}

/** The candidates the state stands for, and the page of them on screen. */
export function candidatesOf(state: CompositionState, env: CompositionEnv) {
  const all = state.buffer ? env.search(state.buffer, state.script, state.fixedWords).candidates : [];
  const start = state.page * env.pageSize;
  return {
    all,
    page: all.slice(start, start + env.pageSize),
    totalPages: Math.max(1, Math.ceil(all.length / env.pageSize)),
  };
}

/**
 * The open word menu (#37): one word of the highlighted Sentence candidate, the alternatives
 * it can be swapped for, numbered from 1, and then "Commit through" that word.
 */
export interface OpenWordMenu {
  /** The Sentence candidate's index on the current page. */
  index: number;
  /** Which of its words the menu is for. */
  wordIndex: number;
  word: Candidate;
  alternatives: Candidate[];
}

/**
 * The menu is only ever for a word of the highlighted candidate, and only while that is a
 * Sentence candidate. The faded "next" leftover is not a word, so it has none.
 */
export function wordMenuOf(state: CompositionState, env: CompositionEnv): OpenWordMenu | null {
  const { menuWord, selected, buffer, script } = state;
  if (menuWord === null) return null;
  const word = candidatesOf(state, env).page[selected]?.words?.[menuWord];
  if (!word?.span) return null;
  const alternatives = env.alternatives(buffer, word.span, script).slice(0, MENU_ALTERNATIVES);
  return { index: selected, wordIndex: menuWord, word, alternatives };
}

/**
 * Moves the highlight to row `selected` of page `page`. The word menu belongs to the row and
 * the sentence it was opened on, so every move closes it, even one that stays put: this is
 * the one place it closes, apart from Esc.
 */
function moveHighlight(state: CompositionState, page: number, selected: number): CompositionState {
  return { ...state, page, selected, menuWord: null };
}

/**
 * Sets the composition buffer and goes back to the first candidate on page one. The Fixed
 * words last while the learner types on, less any a Backspace reached into.
 */
function setBuffer(state: CompositionState, buffer: string): CompositionState {
  return moveHighlight(
    {
      ...state,
      buffer,
      fixedWords: carryFixedWords(state.fixedWords, buffer),
      // The detail belongs to a composition: it stays open while the user types on, and
      // goes when the composition ends.
      detailRequested: buffer === '' ? false : state.detailRequested,
    },
    0,
    0
  );
}

/**
 * Ends what is being composed, leaving `buffer` to compose next. Every commit and a cancel
 * go through here, and drop every Fixed word and the Candidate detail: they belonged to
 * what was just ended, even when pinyin is left over to compose next.
 */
function composeAfresh(state: CompositionState, buffer: string): CompositionState {
  return { ...setBuffer(state, buffer), fixedWords: [], detailRequested: false };
}

/** Replaces committed text `[from, to)` with `insert`, leaving the caret after it. */
function replaceText(state: CompositionState, from: number, to: number, insert: string): CompositionState {
  const caret = from + insert.length;
  return {
    ...state,
    text: state.text.slice(0, from) + insert + state.text.slice(to),
    caret,
    caretRestore: { position: caret },
  };
}

/** Commits `text` at the caret, leaving `rest` to compose next. */
function commit(state: CompositionState, text: string, rest = ''): CompositionState {
  return composeAfresh(replaceText(state, state.caret, state.caret, text), rest);
}

/** Commits row `index` of the page. */
function select(state: CompositionState, index: number, env: CompositionEnv): CompositionState {
  const candidate = candidatesOf(state, env).page[index];
  if (!candidate) return state;
  // A partial match leaves the pinyin it did not consume to compose next; a full match
  // leaves nothing.
  return commit(state, candidate.hanzi, candidate.remainingPinyin);
}

/** Commits the raw pinyin, untranslated. */
function commitRaw(state: CompositionState): CompositionState {
  return commit(state, state.buffer);
}

/**
 * Commits the highlighted Sentence candidate up to and including the menu's word. The rest
 * of what was typed stays composing and is searched again, like the leftover of a prefix word.
 */
function commitThrough(state: CompositionState, env: CompositionEnv): CompositionState {
  const menu = wordMenuOf(state, env);
  const words = menu ? candidatesOf(state, env).page[menu.index]?.words : undefined;
  if (!menu || !words || !menu.word.span) return state;
  const through = words.slice(0, menu.wordIndex + 1).map((w) => w.hanzi).join('');
  return commit(state, through, composingAfter(state.buffer, menu.word.span.end));
}

/**
 * Swaps the menu's word for alternative `n` (from 0): it becomes a Fixed word on its span,
 * in place of any fixed on that span, and the sentence is rebuilt around it. The edited
 * sentence comes first, so the highlight goes back to it.
 */
function swapWord(state: CompositionState, n: number, env: CompositionEnv): CompositionState {
  const alt = wordMenuOf(state, env)?.alternatives[n];
  if (!alt?.span) return state;
  const span = alt.span;
  const word = { simplified: alt.simplified, traditional: alt.traditional, pinyinNumbers: alt.pinyinNumbers };
  const fixedWords = [
    ...state.fixedWords.filter((f) => f.span.end <= span.start || f.span.start >= span.end),
    { span, word },
  ];
  return moveHighlight({ ...state, fixedWords }, 0, 0);
}

function move(state: CompositionState, direction: Direction, env: CompositionEnv): CompositionState {
  const candidates = candidatesOf(state, env);
  if (candidates.page.length === 0) return state;
  let { page, selected } = state;
  if (direction === 'next') {
    if (selected + 1 < candidates.page.length) {
      selected++;
    } else if (page + 1 < candidates.totalPages) {
      page++;
      selected = 0;
    }
  } else if (selected > 0) {
    selected--;
  } else if (page > 0) {
    page--;
    selected = env.pageSize - 1;
  }
  return moveHighlight(state, page, selected);
}

/**
 * Moves the word cursor one block along the highlighted Sentence candidate, opening that
 * block's menu. From closed it starts at the end it moves from; past either end it closes.
 * On any other candidate, moves the highlight as a plain arrow would.
 */
function wordCursor(state: CompositionState, direction: Direction, env: CompositionEnv): CompositionState {
  const words = candidatesOf(state, env).page[state.selected]?.words;
  if (!words) return move(state, direction, env);
  const step = direction === 'next' ? 1 : -1;
  const next =
    state.menuWord === null ? (direction === 'next' ? 0 : words.length - 1) : state.menuWord + step;
  return { ...state, menuWord: next >= 0 && next < words.length ? next : null, detailRequested: false };
}

/**
 * Opens or closes the detail of row `index`: it closes only if that row's detail is the one
 * already open.
 */
function toggleDetail(state: CompositionState, index: number, env: CompositionEnv): CompositionState {
  const { page } = candidatesOf(state, env);
  if (!page[index]) return state;
  // Open only while there is a highlighted candidate to show.
  const closing = state.detailRequested && !!page[state.selected] && index === state.selected;
  return {
    ...moveHighlight(state, state.page, index),
    detailRequested: !closing,
    detailOpens: closing ? state.detailOpens : state.detailOpens + 1,
  };
}

/** Opens the menu of word `wordIndex` of row `index`, or closes it if it is open. */
function toggleWordMenu(
  state: CompositionState,
  index: number,
  wordIndex: number,
  env: CompositionEnv
): CompositionState {
  if (!candidatesOf(state, env).page[index]?.words?.[wordIndex]) return state;
  const menu = wordMenuOf(state, env);
  const closing = menu?.index === index && menu.wordIndex === wordIndex;
  return { ...state, selected: index, menuWord: closing ? null : wordIndex, detailRequested: false };
}

/**
 * Backspace and Delete. While composing, Backspace edits the buffer. Otherwise both remove
 * the selection, or one character on their side of the caret: a whole code point, so a
 * surrogate pair goes at once.
 */
function erase(
  state: CompositionState,
  side: 'backspace' | 'delete',
  { start, end }: TextSelection
): CompositionState {
  const { text, buffer } = state;
  if (buffer) return side === 'backspace' ? setBuffer(state, buffer.slice(0, -1)) : state;
  if (start !== end) return replaceText(state, start, end, '');
  if (side === 'backspace' && start > 0) {
    const width = start >= 2 && text.codePointAt(start - 2)! > 0xffff ? 2 : 1;
    return replaceText(state, start - width, start, '');
  }
  if (side === 'delete' && start < text.length) {
    const width = text.codePointAt(start)! > 0xffff ? 2 : 1;
    return replaceText(state, start, start + width, '');
  }
  return state;
}

function reduce(state: CompositionState, action: CompositionAction, env: CompositionEnv): CompositionState {
  const composing = state.buffer.length > 0;
  switch (action.type) {
    case 'letter': {
      let next = state;
      if (!composing) {
        // Starting a composition replaces any selection, so the commit lands where it was.
        const { start, end } = action.selection;
        next = start !== end ? replaceText(state, start, end, '') : { ...state, caret: start };
      }
      return setBuffer(next, state.buffer + action.letter.toLowerCase());
    }
    case 'digit': {
      // While composing, a digit is always a candidate-pick shortcut and is never
      // appended to the buffer. Out-of-range digits are swallowed, so the buffer can only
      // ever grow with letters. This makes tone numbers (e.g. "shi4") unreachable from the
      // keyboard; tone filtering remains available to callers of the search engine itself.
      // With the word menu open a digit picks an alternative for its word instead.
      const menu = wordMenuOf(state, env);
      if (menu) return swapWord(state, action.digit - 1, env);
      return select(state, action.digit - 1, env);
    }
    case 'punctuation': {
      if (!composing) {
        return replaceText(state, action.selection.start, action.selection.end, action.mark);
      }
      if (env.pending) return state;
      // The highlighted candidate, or the pinyin as typed, followed by the punctuation.
      const chosen = candidatesOf(state, env).page[state.selected]?.hanzi ?? state.buffer;
      return commit(state, chosen + action.mark);
    }
    case 'space':
      if (!composing) return replaceText(state, action.selection.start, action.selection.end, ' ');
      if (env.pending) return state;
      // Commit the highlighted candidate, or the pinyin as typed when nothing matched.
      if (candidatesOf(state, env).all.length === 0) return commitRaw(state);
      return select(state, state.selected, env);
    case 'enter':
      if (!composing) return replaceText(state, action.selection.start, action.selection.end, '\n');
      if (wordMenuOf(state, env)) return commitThrough(state, env);
      // While the dictionary is still loading, committing raw pinyin would silently
      // discard the candidate the user expects in a moment. Once the load has failed
      // there is nothing to wait for, so raw text is inserted.
      return env.pending ? state : commitRaw(state);
    case 'backspace':
    case 'delete':
      return erase(state, action.type, action.selection);
    case 'cut':
      return replaceText(state, action.selection.start, action.selection.end, '');
    case 'escape':
      // Close the word menu or Candidate detail first, then cancel composition.
      if (!composing) return state;
      if (wordMenuOf(state, env)) return { ...state, menuWord: null };
      if (state.detailRequested && candidatesOf(state, env).page[state.selected]) {
        return { ...state, detailRequested: false };
      }
      return composeAfresh(state, '');
    case 'cancel':
      return composeAfresh(state, '');
    case 'move':
      return move(state, action.direction, env);
    case 'wordCursor':
      return wordCursor(state, action.direction, env);
    case 'nextPage': {
      const { totalPages } = candidatesOf(state, env);
      return moveHighlight(state, state.page + 1 < totalPages ? state.page + 1 : state.page, 0);
    }
    case 'prevPage':
      return moveHighlight(state, state.page > 0 ? state.page - 1 : 0, 0);
    case 'select':
      return select(state, action.index, env);
    case 'highlight':
      return action.index === state.selected ? state : { ...state, selected: action.index };
    case 'toggleDetail':
      return toggleDetail(state, action.index ?? state.selected, env);
    case 'toggleWordMenu':
      return toggleWordMenu(state, action.index, action.wordIndex, env);
    case 'swapWord':
      return swapWord(state, action.alternative, env);
    case 'commitThrough':
      return commitThrough(state, env);
    case 'input':
      // Native edits of the textarea (paste, native deletion) wait for the composition.
      return composing ? state : { ...state, text: action.text, caret: action.caret };
    case 'caret':
      return action.position === state.caret ? state : { ...state, caret: action.position };
    case 'toggleScript':
      // A script change rebuilds the candidate list, and the two scripts can have different
      // numbers of candidates, so the page and highlight go back to the first candidate.
      return moveHighlight(
        { ...state, script: state.script === 'simplified' ? 'traditional' : 'simplified' },
        0,
        0
      );
    case 'clear':
      return composeAfresh({ ...state, text: '', caret: 0, caretRestore: { position: 0 } }, '');
  }
}

/** The `(state, action) → state` reducer for one dictionary. */
export function createCompositionReducer(env: CompositionEnv) {
  return (state: CompositionState, action: CompositionAction) => reduce(state, action, env);
}
