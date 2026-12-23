/** Loads the dictionary and the bigram table, and builds the search engine over them. */

import { useState, useMemo, useCallback, useEffect } from 'react';
import {
  LazyPinyinSearchEngine,
  loadDictionary,
  loadBigramTable,
  type BigramTable,
  type BTreeDictionary,
  type DownloadProgress,
} from '@pinyinduck/core';
import { reloading } from '../reload-fetch';

export type DictionaryStatus = 'loading' | 'ready' | 'error';

/**
 * Where the bigram table is: not configured, waiting for the dictionary or downloading,
 * loaded, or failed (search then scores Sentence candidates unigram only).
 */
export type BigramStatus = 'none' | 'loading' | 'ready' | 'failed';

/** " 42%" of the download, or " 1.2 MB" when the server did not say how big it is. */
function describeProgress(progress: DownloadProgress): string {
  if (progress.total) {
    return ` ${Math.min(100, Math.floor((progress.loaded / progress.total) * 100))}%`;
  }
  return ` ${(progress.loaded / 1_000_000).toFixed(1)} MB`;
}

export function useDictionary(dictionaryUrl: string, bigramsUrl: string | null) {
  const [dictionary, setDictionary] = useState<BTreeDictionary | null>(null);
  const [bigrams, setBigrams] = useState<BigramTable | null>(null);
  const [bigramFailed, setBigramFailed] = useState(false);
  const [status, setStatus] = useState<DictionaryStatus>('loading');
  const [error, setError] = useState<string | null>(null);
  // The label rather than the byte counts, so the hundreds of chunks a download arrives in
  // re-render only when the percentage or tenth of a megabyte on screen changes.
  const [downloadProgress, setDownloadProgress] = useState('');
  // Counts the retries, each of which downloads the dictionary again.
  const [attempt, setAttempt] = useState(0);

  // The whole dictionary is downloaded once, compressed, and searched in memory. The
  // download is a few megabytes, so its progress is shown. Typing works while it loads,
  // but nothing commits until it is ready.
  useEffect(() => {
    const controller = new AbortController();
    let cancelled = false;

    loadDictionary(dictionaryUrl, {
      signal: controller.signal,
      ...(attempt > 0 && { fetchImpl: reloading() }),
      onProgress: (progress) => {
        if (!cancelled) setDownloadProgress(describeProgress(progress));
      },
    })
      .then((dictionary) => {
        if (cancelled) return;
        setDictionary(dictionary);
        setStatus('ready');
      })
      .catch((err: unknown) => {
        if (cancelled || (err instanceof Error && err.name === 'AbortError')) return;
        console.error('Could not load the dictionary:', err);
        setError(err instanceof Error ? err.message : String(err));
        setStatus('error');
      });

    return () => {
      cancelled = true;
      controller.abort();
    };
  }, [dictionaryUrl, attempt]);

  // The bigram table loads after the dictionary, so it never delays the first candidates.
  // Until it arrives, and for good if it fails, Sentence candidates score unigram only.
  useEffect(() => {
    if (!dictionary || !bigramsUrl) return;
    const controller = new AbortController();
    let cancelled = false;
    loadBigramTable(bigramsUrl, {
      signal: controller.signal,
      ...(attempt > 0 && { fetchImpl: reloading() }),
    })
      .then((table) => {
        if (!cancelled) setBigrams(table);
      })
      .catch((err: unknown) => {
        if (cancelled || (err instanceof Error && err.name === 'AbortError')) return;
        setBigramFailed(true);
        console.warn(`Sentence candidates will score without bigrams: ${err instanceof Error ? err.message : String(err)}`);
      });
    return () => {
      cancelled = true;
      controller.abort();
    };
  }, [dictionary, bigramsUrl, attempt]);

  const bigramStatus: BigramStatus = !bigramsUrl
    ? 'none'
    : bigrams
      ? 'ready'
      : bigramFailed
        ? 'failed'
        : 'loading';

  const engine = useMemo(
    () => (dictionary ? new LazyPinyinSearchEngine(dictionary, bigrams ? { bigrams } : {}) : null),
    [dictionary, bigrams]
  );

  /** A search hit a corrupt page: the asset is broken, so the failure sticks. */
  const reportBroken = useCallback((message: string) => {
    console.error('Could not load the dictionary:', message);
    setError(message);
    setStatus('error');
  }, []);

  /** Downloads the dictionary again after a failure, without reloading the page. */
  const retry = useCallback(() => {
    setStatus('loading');
    setError(null);
    setDownloadProgress('');
    setDictionary(null);
    setBigrams(null);
    setBigramFailed(false);
    setAttempt((n) => n + 1);
  }, []);

  return {
    retry,
    dictionary,
    engine,
    status,
    error,
    downloadProgress,
    entryCount: dictionary?.entryCount ?? 0,
    bigramStatus,
    reportBroken,
  };
}
