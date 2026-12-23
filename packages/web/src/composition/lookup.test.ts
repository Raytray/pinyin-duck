import { describe, expect, it, vi } from 'vitest';
import { createLookup } from './lookup';

const NO_FIXED_WORDS: never[] = [];
const found = { query: 'ni', segments: [], candidates: [], total: 1 };

function engineWith(overrides: Partial<Parameters<typeof createLookup>[0] & object> = {}) {
  return { search: vi.fn(() => found), alternativesForSpan: vi.fn(() => []), ...overrides };
}

describe('createLookup', () => {
  it('asks the engine once for the same question', () => {
    const engine = engineWith();
    const lookup = createLookup(engine);
    lookup.search('ni', 'simplified', NO_FIXED_WORDS);
    lookup.search('ni', 'simplified', NO_FIXED_WORDS);
    lookup.alternatives('ni', { start: 0, end: 2 }, 'simplified');
    lookup.alternatives('ni', { start: 0, end: 2 }, 'simplified');
    expect(engine.search).toHaveBeenCalledTimes(1);
    expect(engine.alternativesForSpan).toHaveBeenCalledTimes(1);

    lookup.search('ni', 'traditional', NO_FIXED_WORDS);
    lookup.alternatives('ni', { start: 0, end: 1 }, 'simplified');
    expect(engine.search).toHaveBeenCalledTimes(2);
    expect(engine.alternativesForSpan).toHaveBeenCalledTimes(2);
  });

  it('keeps the error of a corrupt page met by either read, and finds nothing', () => {
    const corrupt = () => {
      throw new Error('bad page');
    };
    const searching = createLookup(engineWith({ search: corrupt }));
    expect(searching.search('ni', 'simplified', NO_FIXED_WORDS).candidates).toEqual([]);
    expect(searching.error()).toBe('bad page');

    const swapping = createLookup(engineWith({ alternativesForSpan: corrupt }));
    expect(swapping.error()).toBeNull();
    expect(swapping.alternatives('ni', { start: 0, end: 2 }, 'simplified')).toEqual([]);
    expect(swapping.error()).toBe('bad page');
  });

  it('finds nothing before the dictionary is in', () => {
    expect(createLookup(null).search('ni', 'simplified', NO_FIXED_WORDS).candidates).toEqual([]);
  });
});
