import { glossInScript } from './script-pairs';
import { describe, it, expect } from 'vitest';
import { formatGloss } from './gloss';

describe('formatGloss', () => {
  it('joins definitions with a slash', () => {
    expect(formatGloss(['hello', 'hi'])).toBe('hello / hi');
  });

  it('keeps at most three definitions', () => {
    expect(formatGloss(['a', 'b', 'c', 'd'])).toBe('a / b / c');
  });

  it('drops classifier annotations', () => {
    expect(formatGloss(['CL:個|个[ge4]', 'classifier'])).toBe('classifier');
  });

  it('strips internal pronunciation bracket tags', () => {
    expect(formatGloss(['see 塔 [ta3]'])).toBe('see 塔');
  });

  it('collapses runs of internal whitespace left by stripping', () => {
    expect(formatGloss(['a   [ge4]   b'])).toBe('a b');
  });

  it('removes duplicate definitions', () => {
    expect(formatGloss(['to walk', 'to walk', 'to stroll'])).toBe('to walk / to stroll');
  });

  it('truncates a long gloss with an ellipsis', () => {
    const gloss = formatGloss(['x'.repeat(100)], 20);
    expect(gloss).toHaveLength(20);
    expect(gloss.endsWith('…')).toBe(true);
  });

  it('does not truncate at the exact limit', () => {
    expect(formatGloss(['abcde'], 5)).toBe('abcde');
  });

  it('returns an empty string for no definitions', () => {
    expect(formatGloss([])).toBe('');
    expect(formatGloss(['   '])).toBe('');
  });

  describe('cross-reference filtering', () => {
    // A cross-reference is only noise once a real meaning has been kept; otherwise it
    // is the only definition available and dropping it would leave nothing to show.
    it('drops a cross-reference that follows a real definition', () => {
      expect(formatGloss(['to walk', 'variant of 走'])).toBe('to walk');
      expect(formatGloss(['to walk', 'see also 走'])).toBe('to walk');
      expect(formatGloss(['to walk', 'same as 走'])).toBe('to walk');
      expect(formatGloss(['to walk', 'archaic variant of 走'])).toBe('to walk');
    });

    it('keeps a cross-reference when it is the only definition', () => {
      expect(formatGloss(['variant of 走'])).toBe('variant of 走');
      expect(formatGloss(['see also 走'])).toBe('see also 走');
    });

    it('does not match a cross-reference mid-string', () => {
      expect(formatGloss(['a variant of 走'])).toBe('a variant of 走');
    });
  });

  describe('what a short gloss leaves out (#135)', () => {
    it('gives nothing for definitions that are only measure words or pronunciations', () => {
      expect(formatGloss(['CL:個|个[ge4]', 'CL:隻|只[zhi1]'])).toBe('');
      expect(formatGloss(['also pr. [shei2]', 'Taiwan pr. [wei2] or [wei4]'])).toBe('');
      expect(formatGloss(['Taiwan pr. [ji4]', 'to hit'])).toBe('to hit');
      expect(formatGloss(['kampong', 'also pr. gānbōng, imitating Malay'])).toBe('kampong');
    });

    it('drops measure words written inside a sense', () => {
      expect(formatGloss(['bed (CL:張|张[zhang1])'])).toBe('bed');
      expect(formatGloss(['song (CL:首[shou3],支[zhi1])', 'to sing'])).toBe('song / to sing');
      expect(formatGloss(['a lock (of hair, CL:把[ba3])'])).toBe('a lock (of hair)');
    });

    it('drops a pronunciation inside a sense, leaving no fragment behind', () => {
      expect(formatGloss(['embankment (Taiwan pr. [ti2])'])).toBe('embankment');
      expect(formatGloss(['and; with, Taiwan pr. [han4]'])).toBe('and; with');
      expect(formatGloss(['(of speech) slow (also pr. [man4])'])).toBe('slow (of speech)');
      expect(formatGloss(['interjection (pr. [ei1] in Taiwan)'])).toBe('interjection');
      expect(formatGloss(['outside (Taiwan pr. [wai4 mian5] for this sense)'])).toBe('outside');
    });

    it('puts the meaning before a note on its usage', () => {
      expect(formatGloss(['(onom.) cry of a rooster'])).toBe('cry of a rooster (onom.)');
      expect(formatGloss(['(coll.) (of a person) tall'])).toBe('tall (coll.) (of a person)');
      expect(formatGloss(['(bound form (rare)) to sing'])).toBe('to sing (bound form (rare))');
    });

    it('leaves a parenthetical that is the sense, or part of its first word', () => {
      expect(formatGloss(['(a modal particle)'])).toBe('(a modal particle)');
      expect(formatGloss(['(re)construction'])).toBe('(re)construction');
      expect(formatGloss(["(one's) own"])).toBe("(one's) own");
    });
  });
});

describe('a traditional|simplified pair in a gloss', () => {
  it('shows the side of the active script', () => {
    const gloss = 'see 廣州市|广州市 and 卡拉OK|卡拉OK';
    expect(glossInScript(gloss, 'simplified')).toBe('see 广州市 and 卡拉OK');
    expect(glossInScript(gloss, 'traditional')).toBe('see 廣州市 and 卡拉OK');
    expect(glossInScript('as in 以...為例|以...为例, "for example"', 'simplified')).toBe('as in 以...为例, "for example"');
  });

  it('keeps the mark of a cut-off gloss in either script', () => {
    expect(glossInScript('see 廣州市|广州市…', 'traditional')).toBe('see 廣州市…');
    expect(glossInScript('after 對…|对… etc', 'traditional')).toBe('after 對… etc');
  });

  it('is never cut through', () => {
    const gloss = formatGloss([`${'a'.repeat(58)} 廣州市|广州市[Guang3 zhou1 Shi4]`]);
    expect(gloss).toBe(`${'a'.repeat(58)}…`);
  });
});
