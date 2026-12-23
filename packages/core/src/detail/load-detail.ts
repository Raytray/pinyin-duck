/**
 * Downloads the Candidate detail file and opens it in memory (ADR 0002).
 *
 * The web app fetches it in full the first time a Candidate detail opens, through the same
 * gzip-sniffing loader as the dictionary, and holds it decompressed. A file from another build than the
 * dictionary is a failed load, like an HTTP error or a truncated download.
 */

import { fetchAsset, type LoadAssetOptions } from '../data/load-asset.js';
import { DetailFile, malformedDetailFile } from './detail-codec.js';

export type LoadDetailFileOptions = LoadAssetOptions;

/** Fetches, decompresses and opens the detail file at `url`, built with `buildId`. */
export async function loadDetailFile(
  url: string,
  buildId: number,
  options: LoadDetailFileOptions = {}
): Promise<DetailFile> {
  const bytes = await fetchAsset(url, options, {
    name: 'the Candidate detail file',
    malformed: malformedDetailFile,
  });
  return DetailFile.open(bytes, buildId);
}
