import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { TableView } from './TableView';
import { createApi } from './api';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

const col = [{ name: 'NOM', label: 'Nom', type: 'STRING', opens: true }];
const row = (id: string | null, v: string) => ({ id, display: v, values: [{ value: v, link: null }] });
const objets = (openable = true) => [{ name: 'PERSONNE', label: 'Personnes', central: true, openable, count: 25 }];

test('TableView : pagination et filtre q', async () => {
  stubFetch({
    '/objets': objets(),
    '/objets/PERSONNE?page=0&size=20&q=dup': { columns: col, items: [row('1', 'A')], page: 0, size: 20, total: 25 },
    '/objets/PERSONNE?page=1&size=20&q=dup': { columns: col, items: [row('2', 'B')], page: 1, size: 20, total: 25 },
  });
  const onOpen = vi.fn();
  render(<TableView api={api} table="PERSONNE" q="dup" onOpen={onOpen} />);
  expect(await screen.findByRole('heading', { level: 1, name: 'Personnes — résultats pour « dup »' })).toBeTruthy();
  fireEvent.click(await screen.findByRole('button', { name: 'A' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', '1');
  expect(screen.queryByText(/ne s’ouvrent pas/)).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Suivant' }));
  expect(await screen.findByRole('button', { name: 'B' })).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'A' })).toBeNull();
});

test('TableView : table non ouvrable, aucune ouverture', async () => {
  stubFetch({
    '/objets': objets(false),
    '/objets/PERSONNE?page=0&size=20': { columns: col, items: [row('1', 'A')], page: 0, size: 20, total: 1 },
  });
  render(<TableView api={api} table="PERSONNE" onOpen={() => {}} />);
  expect(await screen.findByText('A')).toBeTruthy();
  expect(screen.getByRole('heading', { level: 1, name: 'Personnes' })).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'A' })).toBeNull();
  expect(screen.getByText(/ne s’ouvrent pas/)).toBeTruthy();
});

test('TableView : table inconnue → message', async () => {
  stubFetch({ '/objets': objets(), '/objets/X?page=0&size=20': 404 });
  render(<TableView api={api} table="X" onOpen={() => {}} />);
  expect(await screen.findByRole('alert')).toBeTruthy();
});
