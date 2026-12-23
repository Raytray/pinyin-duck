/**
 * Downloads the whole dictionary asset and opens it in memory.
 *
 * The web app holds the full asset (about 9.6MB) so that every search is synchronous
 * and a commit always lands when its key is pressed. The build ships the asset gzipped
 * (`dictionary.btree.gz`, about 4.3MB) and the browser decompresses it here, so the
 * download size does not depend on whether the host compresses binary files.
 */

import { BTreeDictionary, malformedDictionary } from './btree-dictionary.js';
import { fetchAsset, type LoadAssetOptions } from './load-asset.js';

export type { DownloadProgress } from './load-asset.js';

export type LoadDictionaryOptions = LoadAssetOptions;

/** Fetches, decompresses and opens the dictionary served at `url`. */
export async function loadDictionary(
  url: string,
  options: LoadDictionaryOptions = {}
): Promise<BTreeDictionary> {
  const bytes = await fetchAsset(url, options, {
    name: 'the dictionary',
    hint: 'Run "npm run build:dict" to generate it.',
    malformed: malformedDictionary,
  });
  return BTreeDictionary.open(bytes);
}
