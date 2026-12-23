/**
 * Puts the parts of the input method together for the app: the dictionary
 * (`useDictionary`), the composition rules (`composition/reducer`), the key map
 * (`composition/keymap`) and the Candidate detail (`useCandidateDetail`).
 */

import { useMemo, useReducer, useEffect } from 'react';
import type { FixedWord, ScriptType } from '@pinyinduck/core';
import { DICTIONARY_URL } from '../dictionary-asset';
import { DETAIL_URL } from '../detail-asset';
import { BIGRAMS_URL } from '../bigram-asset';
import {
  candidatesOf,
  createCompositionReducer,
  initialCompositionState,
  wordMenuOf,
  type CompositionEnv,
  type OpenWordMenu,
} from '../composition/reducer';
import { mapInput, mapKeyDown } from '../composition/keymap';
import { createLookup } from '../composition/lookup';
import { useDictionary } from './useDictionary';
import { useCandidateDetail, type OpenCandidateDetail } from './useCandidateDetail';

export type { OpenCandidateDetail, OpenWordMenu };

export interface UsePinyinDuckOptions {
  pageSize?: number;
  initialScript?: ScriptType;
  dictionaryUrl?: string;
  detailUrl?: string;
  /** The bigram table Sentence candidates score with; none means unigram only. */
  bigramsUrl?: string | null;
}

/** What the popup needs to draw word menus and act on them. */
export interface WordMenuControls {
  menu: OpenWordMenu | null;
  /** The Fixed words, so their blocks can be marked. */
  fixedWords: readonly FixedWord[];
  /** Opens word `wordIndex` of row `index`'s menu, or closes it if open. */
  toggle: (index: number, wordIndex: number) => void;
  /** Swaps the menu's word for its alternative `n`, from 0. */
  swap: (n: number) => void;
  commitThrough: () => void;
}

export function usePinyinDuck(options: UsePinyinDuckOptions = {}) {
  const {
    pageSize = 5,
    initialScript = 'simplified',
    dictionaryUrl = DICTIONARY_URL,
    detailUrl = DETAIL_URL,
    bigramsUrl = BIGRAMS_URL ?? null,
  } = options;

  const { dictionary, engine, reportBroken, ...loading } = useDictionary(dictionaryUrl, bigramsUrl);
  const pending = loading.status === 'loading';

  const lookup = useMemo(() => createLookup(engine), [engine]);
  const env = useMemo(
    (): CompositionEnv => ({
      pageSize,
      pending,
      search: lookup.search,
      alternatives: lookup.alternatives,
    }),
    [pageSize, pending, lookup]
  );
  const reducer = useMemo(() => createCompositionReducer(env), [env]);
  const [state, dispatch] = useReducer(reducer, initialScript, initialCompositionState);

  // The search is synchronous and takes a few milliseconds, so the candidate list is
  // derived while rendering and always belongs to the buffer on screen.
  const candidates = candidatesOf(state, env);
  const menu = useMemo(() => wordMenuOf(state, env), [state, env]);

  const lookupError = lookup.error();
  useEffect(() => {
    if (lookupError !== null) reportBroken(lookupError);
  }, [lookupError, reportBroken]);

  const detail = useCandidateDetail({
    dictionary,
    detailUrl,
    requested: state.detailRequested,
    opens: state.detailOpens,
    candidate: candidates.page[state.selected],
    index: state.selected,
    script: state.script,
  });

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    const textarea = e.currentTarget;
    const selection = { start: textarea.selectionStart, end: textarea.selectionEnd };
    const command = mapKeyDown(e, { composing: state.buffer.length > 0, selection });
    if (!command) return;
    if (command.preventDefault) e.preventDefault();
    if (command.effect === 'copySelection') {
      navigator.clipboard.writeText(state.text.slice(selection.start, selection.end)).catch(() => {});
    }
    if (command.action) dispatch(command.action);
    if (command.effect === 'selectAll') textarea.select();
    if (command.effect === 'syncCaret') {
      // After the textarea has moved the caret.
      setTimeout(() => dispatch({ type: 'caret', position: textarea.selectionStart }), 0);
    }
  };

  return {
    script: state.script,
    toggleScript: () => dispatch({ type: 'toggleScript' }),
    committedText: state.text,
    clearAll: () => dispatch({ type: 'clear' }),
    dictionary: loading,
    textarea: {
      insertPos: state.caret,
      caretRestore: state.caretRestore,
      onKeyDown: handleKeyDown,
      onChange: (e: React.ChangeEvent<HTMLTextAreaElement>) => dispatch(mapInput(e.target)),
      onCaretMove: (position: number) => dispatch({ type: 'caret', position }),
    },
    compositionBuffer: state.buffer,
    popup: {
      candidates: candidates.page,
      selectedIndex: state.selected,
      currentPage: state.page,
      totalPages: candidates.totalPages,
      onSelectCandidate: (index: number) => dispatch({ type: 'select', index }),
      onNextPage: () => dispatch({ type: 'nextPage' }),
      onPrevPage: () => dispatch({ type: 'prevPage' }),
      onHoverIndex: (index: number) => dispatch({ type: 'highlight', index }),
      detail,
      onToggleDetail: (index: number) => dispatch({ type: 'toggleDetail', index }),
      wordMenu: {
        menu,
        fixedWords: state.fixedWords,
        toggle: (index: number, wordIndex: number) => dispatch({ type: 'toggleWordMenu', index, wordIndex }),
        swap: (alternative: number) => dispatch({ type: 'swapWord', alternative }),
        commitThrough: () => dispatch({ type: 'commitThrough' }),
      } satisfies WordMenuControls,
    },
  };
}

export type PinyinDuck = ReturnType<typeof usePinyinDuck>;
