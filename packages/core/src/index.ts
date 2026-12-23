/** What an app needs to search the built files. Building them is `@pinyinduck/core/build`. */
export * from './types.js';
export * from './parser/pinyin.js';
export * from './dictionary/script-pairs.js';
export * from './index/ranking.js';
export * from './index/lazy-search.js';
export * from './data/btree-dictionary.js';
export type { StoredEntry } from './data/btree-codec.js';
export * from './data/load-dictionary.js';
export { DetailFile } from './detail/detail-codec.js';
export type {
  CrossRef,
  DetailRecord,
  DetailSense,
  DetailTag,
  PartOfSpeech,
  RichText,
  TagKind,
} from './detail/detail-codec.js';
export * from './detail/detail-view.js';
export * from './detail/load-detail.js';
export { BigramTable } from './bigram/bigram-codec.js';
export * from './bigram/load-bigrams.js';
export * from './sentence/lattice.js';
export * from './sentence/sentence-search.js';
