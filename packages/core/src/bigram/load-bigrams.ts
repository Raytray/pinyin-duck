/**
 * Downloads the bigram table Sentence candidates score with and opens it in memory.
 *
 * The web app fetches it after the dictionary, through the same gzip-sniffing loader,
 * and hands it to the search engine once it arrives. Search works without it (unigram
 * only), so a failed load costs sentence quality, not input.
 */

import { fetchAsset, type LoadAssetOptions } from '../data/load-asset.js';
import { BigramTable, malformedBigramFile } from './bigram-codec.js';

export type LoadBigramTableOptions = LoadAssetOptions;

/** Fetches, decompresses and opens the bigram file at `url`. */
export async function loadBigramTable(url: string, options: LoadBigramTableOptions = {}): Promise<BigramTable> {
  const bytes = await fetchAsset(url, options, { name: 'the bigram file', malformed: malformedBigramFile });
  return BigramTable.open(bytes);
}
