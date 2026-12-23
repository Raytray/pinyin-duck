import type {
  Candidate,
  FixedWord,
  LazyPinyinSearchEngine,
  ScriptType,
  SearchResult,
  Span,
} from '@pinyinduck/core';

/** Candidates fetched per query; the popup pages through them a screen at a time. */
const CANDIDATE_LIMIT = 50;

const EMPTY_RESULT: SearchResult = { query: '', segments: [], candidates: [], total: 0 };

type SearchEngine = Pick<LazyPinyinSearchEngine, 'search' | 'alternativesForSpan'>;

/** `read`, remembering its last answer for as long as the arguments stay the same. */
function rememberLast<Args extends unknown[], T>(read: (...args: Args) => T): (...args: Args) => T {
  let last: { args: Args; value: T } | null = null;
  return (...args) => {
    if (!last || args.some((arg, i) => arg !== last!.args[i])) last = { args, value: read(...args) };
    return last.value;
  };
}

/**
 * Reads the dictionary through `engine`, remembering the last answers: the reducer and the
 * render both ask about the same composition.
 */
export function createLookup(engine: SearchEngine | null) {
  let error: string | null = null;

  /**
   * Only a corrupt page throws here: opening the asset already checked its header, directory
   * and page bounds. The read finds nothing, and the error is kept to be reported rather than
   * letting the broken asset pass for "no match".
   */
  function guarded<T>(read: () => T, nothing: T): T {
    try {
      return read();
    } catch (err) {
      error = err instanceof Error ? err.message : String(err);
      return nothing;
    }
  }

  const alternatives = rememberLast((buffer: string, start: number, end: number, script: ScriptType) =>
    guarded<Candidate[]>(() => engine?.alternativesForSpan(buffer, { start, end }, { script }) ?? [], [])
  );

  return {
    search: rememberLast((buffer: string, script: ScriptType, fixedWords: readonly FixedWord[]) => {
      if (!engine || !buffer) return EMPTY_RESULT;
      return guarded(
        () => engine.search(buffer, { script, limit: CANDIDATE_LIMIT, offset: 0, fixedWords }),
        EMPTY_RESULT
      );
    }),
    alternatives: (buffer: string, span: Span, script: ScriptType) =>
      alternatives(buffer, span.start, span.end, script),
    /** What went wrong reading the dictionary, once something has. */
    error: () => error,
  };
}
