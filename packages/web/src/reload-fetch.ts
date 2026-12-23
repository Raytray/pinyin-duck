/**
 * `fetch` going past the HTTP cache, for asking again after a failed load: a host's error
 * page or a bad download can be cached, and would fail the same way again.
 */
export const reloading =
  (fetchImpl: typeof fetch = fetch): typeof fetch =>
  (input, init) =>
    fetchImpl(input, { ...init, cache: 'reload' });
