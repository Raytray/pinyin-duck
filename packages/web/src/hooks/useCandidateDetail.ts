/** The open Candidate detail: what it shows, and the loading of the detail file behind it. */

import { useMemo, useLayoutEffect, useSyncExternalStore } from 'react';
import {
  candidateDetail,
  type BTreeDictionary,
  type Candidate,
  type DetailView,
  type ScriptType,
} from '@pinyinduck/core';
import { createDetailLoader, type DetailLoadState } from '../detail/detail-loader';

/**
 * The open Candidate detail: the highlighted candidate, and its detail view once the detail
 * file is in. Until then `status` says whether it is on its way or failed to load.
 */
export interface OpenCandidateDetail {
  candidate: Candidate;
  /** The candidate's index on the current page. */
  index: number;
  status: 'loading' | 'ready' | 'failed';
  view?: DetailView;
  /** For a Sentence candidate, once ready: one detail view per word, in order. */
  wordViews?: DetailView[];
}

interface CandidateDetailOptions {
  dictionary: BTreeDictionary | null;
  detailUrl: string;
  requested: boolean;
  /** Counts the openings; each one asks for the file. */
  opens: number;
  /** The highlighted candidate, if there is one. */
  candidate: Candidate | undefined;
  index: number;
  script: ScriptType;
}

const IDLE: DetailLoadState = { status: 'idle' };
const NO_SUBSCRIPTION = () => () => {};

export function useCandidateDetail({
  dictionary,
  detailUrl,
  requested,
  opens,
  candidate,
  index,
  script,
}: CandidateDetailOptions): OpenCandidateDetail | null {
  // One loader per dictionary, because the detail file must come from the same build. It
  // fetches nothing until the first Candidate detail opens.
  const loader = useMemo(
    () => (dictionary ? createDetailLoader({ url: detailUrl, buildId: dictionary.buildId }) : null),
    [dictionary, detailUrl]
  );
  const load = useSyncExternalStore(loader?.subscribe ?? NO_SUBSCRIPTION, () => loader?.state ?? IDLE);

  // Every opening asks for the detail file, so after a failed load the next open tries
  // again; moving the highlight while it is open does not. Before paint, so a reopened
  // detail never shows the last failure.
  useLayoutEffect(() => {
    if (requested) loader?.request();
  }, [loader, opens, requested]);

  // Open only while there is a highlighted candidate to show, so a query with no match
  // hides the detail rather than leaving an invisible one for Esc to close.
  const shown = requested ? candidate : undefined;
  return useMemo((): OpenCandidateDetail | null => {
    if (!shown) return null;
    const base = { candidate: shown, index };
    if (load.status === 'ready') {
      try {
        // A Sentence candidate stands for no entry of its own: each word has its view.
        if (shown.words) {
          const wordViews = shown.words.map((word) => candidateDetail(word, script, load.file));
          return { ...base, status: 'ready', wordViews };
        }
        return { ...base, status: 'ready', view: candidateDetail(shown, script, load.file) };
      } catch {
        // An entry id the file does not hold: the file is broken, which reads as a failed load.
        return { ...base, status: 'failed' };
      }
    }
    return { ...base, status: load.status === 'failed' ? 'failed' : 'loading' };
  }, [shown, index, load, script]);
}
