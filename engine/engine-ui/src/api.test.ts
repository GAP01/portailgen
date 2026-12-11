import { afterEach, expect, test, vi } from 'vitest';
import { BadRequestError, createApi } from './api';

afterEach(() => vi.unstubAllGlobals());

test('search : 400 → BadRequestError avec le message du serveur', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ message: 'Saisissez au moins 2 caractères.' }), { status: 400 })));
  await expect(createApi('/api/v1').search('a')).rejects.toThrow(BadRequestError);
  await expect(createApi('/api/v1').search('a')).rejects.toThrow('Saisissez au moins 2 caractères.');
});

test('page avec filtre, children avec taille, search encodé', async () => {
  const fn = vi.fn(async (_url: string) => new Response('{}', { status: 200 }));
  vi.stubGlobal('fetch', fn);
  const api = createApi('/api/v1/');
  await api.page('A B', 1, ' dup ');
  await api.children('T', 'i', 'L', 0, 5);
  await api.search('x y');
  expect(fn.mock.calls.map((c) => c[0])).toEqual([
    '/api/v1/objets/A%20B?page=1&size=20&q=dup',
    '/api/v1/objets/T/i/relations/L?page=0&size=5',
    '/api/v1/recherche?q=x%20y',
  ]);
});
