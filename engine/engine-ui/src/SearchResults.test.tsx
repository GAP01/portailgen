import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { SearchResults } from './SearchResults';
import { createApi } from './api';
import { stubFetch } from './testUtils';

beforeEach(() => { window.location.hash = '#/recherche?q=x'; });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

const col = [{ name: 'NOM', label: 'Nom', type: 'STRING', opens: true }];
const row = (id: string, v: string) => ({ id, display: v, values: [{ value: v, link: null }] });
const group = (over: object = {}) => ({
  table: 'PERSONNE', label: 'Personnes', total: 12, incomplete: false, columns: col,
  items: [row('1', 'DUPONT Jean'), row('2', 'Dupont Marie')], ...over,
});

test('SearchResults : groupes, surlignage, "Voir les 12 résultats"', async () => {
  stubFetch({ '/recherche?q=dupont': { q: 'dupont', groups: [group()], direct: null } });
  const onOpen = vi.fn();
  const { container } = render(<SearchResults api={api} q="dupont" onOpen={onOpen} />);
  expect(await screen.findByRole('heading', { level: 2, name: /Personnes/ })).toBeTruthy();
  expect([...container.querySelectorAll('mark')].map((m) => m.textContent)).toEqual(['DUPONT', 'Dupont']);
  fireEvent.click(screen.getByRole('button', { name: 'DUPONT Jean' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', '1');
  fireEvent.click(screen.getByRole('button', { name: 'Voir les 12 résultats' }));
  expect(window.location.hash).toBe('#/t/PERSONNE?q=dupont');
});

test('SearchResults : direct → remplace l’historique par la fiche', async () => {
  stubFetch({ '/recherche?q=C-1': { q: 'C-1', groups: [group()], direct: { table: 'CONTRAT', id: 'abc' } } });
  const before = window.history.length;
  render(<SearchResults api={api} q="C-1" onOpen={() => {}} />);
  await vi.waitFor(() => expect(window.location.hash).toBe('#/o/CONTRAT/abc'));
  expect(window.history.length).toBe(before);
});

test('SearchResults : aucun résultat', async () => {
  stubFetch({ '/recherche?q=zzz': { q: 'zzz', groups: [], direct: null } });
  render(<SearchResults api={api} q="zzz" onOpen={() => {}} />);
  expect(await screen.findByText('Aucun résultat pour « zzz »')).toBeTruthy();
});

test('SearchResults : groupe incomplet', async () => {
  stubFetch({ '/recherche?q=a': { q: 'a', groups: [group({ incomplete: true, total: 2 })], direct: null } });
  render(<SearchResults api={api} q="a" onOpen={() => {}} />);
  expect(await screen.findByText('Recherche incomplète pour ce type')).toBeTruthy();
  expect(screen.queryByRole('button', { name: /Voir les/ })).toBeNull();
});

test('SearchResults : groupe incomplet sans élément → pas de tableau vide', async () => {
  stubFetch({ '/recherche?q=ab': { q: 'ab', groups: [group({ incomplete: true, total: 0, items: [] })], direct: null } });
  render(<SearchResults api={api} q="ab" onOpen={() => {}} />);
  expect(await screen.findByRole('heading', { level: 2, name: 'Personnes' })).toBeTruthy();
  expect(screen.getByText('Recherche incomplète pour ce type')).toBeTruthy();
  expect(screen.queryByRole('table')).toBeNull();
});

test('SearchResults : 400 → message du serveur', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ message: 'Saisissez au moins 2 caractères' }), { status: 400 })));
  render(<SearchResults api={api} q="a" onOpen={() => {}} />);
  expect((await screen.findByRole('alert')).textContent).toBe('Saisissez au moins 2 caractères');
});

test('SearchResults : une réponse périmée est ignorée', async () => {
  let resolveFirst: (r: Response) => void = () => {};
  const fn = vi.fn((url: string) => url.endsWith('q=a1')
    ? new Promise<Response>((r) => { resolveFirst = r; })
    : Promise.resolve(new Response(JSON.stringify({ q: 'b2', groups: [group({ label: 'Nouveau' })], direct: null }), { status: 200 })));
  vi.stubGlobal('fetch', fn);
  const { rerender } = render(<SearchResults api={api} q="a1" onOpen={() => {}} />);
  rerender(<SearchResults api={api} q="b2" onOpen={() => {}} />);
  expect(await screen.findByRole('heading', { name: /Nouveau/ })).toBeTruthy();
  resolveFirst(new Response(JSON.stringify({ q: 'a1', groups: [group({ label: 'Ancien' })], direct: null }), { status: 200 }));
  await new Promise((r) => setTimeout(r, 10));
  expect(screen.queryByRole('heading', { name: /Ancien/ })).toBeNull();
});
