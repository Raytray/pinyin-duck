/**
 * A short gloss is one string for both scripts, so a Chinese word in it is written as
 * CC-CEDICT writes it, `traditional|simplified` ("see 廣州市|广州市"), and each client shows
 * the side for the active script.
 */

import type { ScriptType } from '../types.js';

/**
 * One form of a word: Hanzi with whatever is written against it (卡拉OK, 珍·奧斯汀, the
 * full-width comma of an idiom, the "..." of 以...為例), ended by spaces, other ASCII
 * punctuation and Chinese brackets.
 */
const FORM_CHAR = String.raw`[^\s|!-/:-@\[-\x60{-~（）「」《》『』【】〔〕。；：…]`;
const PART = String.raw`(?:${FORM_CHAR}|\.\.\.|…)`;
const FORM = String.raw`${PART}*\p{Script=Han}${PART}*`;

/** A `traditional|simplified` pair in a gloss. */
export const SCRIPT_PAIR = new RegExp(`(${FORM})\\|(${FORM})`, 'gu');

/** `gloss` with each pair written in `script`. */
export function glossInScript(gloss: string, script: ScriptType): string {
  // Most glosses name no other word; skip the pattern for them.
  if (!gloss.includes('|')) return gloss;
  return gloss.replace(SCRIPT_PAIR, (_, traditional: string, simplified: string) => {
    if (script !== 'traditional') return simplified;
    // The "…" of a cut-off gloss ends up on the second form; keep it.
    return simplified.endsWith('…') && !traditional.endsWith('…') ? `${traditional}…` : traditional;
  });
}
