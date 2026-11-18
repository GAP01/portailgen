import { vi } from 'vitest';

/** Stubs global fetch with routes keyed by URL suffix (after /api/v1). */
export function stubFetch(routes: Record<string, unknown | number>) {
  const fn = vi.fn(async (url: string | URL) => {
    const u = String(url);
    const key = Object.keys(routes).find((k) => u === '/api/v1' + k);
    if (!key) return new Response('{}', { status: 500 });
    const body = routes[key];
    if (body === 404) {
      return new Response(JSON.stringify({ message: 'Élément introuvable' }), { status: 404 });
    }
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
  });
  vi.stubGlobal('fetch', fn);
  return fn;
}
