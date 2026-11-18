import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ObjectList } from './ObjectList';
import { createApi } from './api';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

test('ObjectList : ligne sans id non cliquable', async () => {
  stubFetch({
    '/objets/HISTO?page=0&size=20': {
      items: [{ id: null, display: 'Ligne orpheline' }, { id: '1', display: 'Ligne ouvrable' }],
      page: 0, size: 20, total: 2,
    },
  });
  const onOpen = vi.fn();
  render(<ObjectList api={api} table="HISTO" onOpen={onOpen} />);
  expect(await screen.findByText('Ligne orpheline')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Ligne orpheline' })).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Ligne ouvrable' }));
  expect(onOpen).toHaveBeenCalledWith('HISTO', '1');
});

test('ObjectList : pagination Précédent / Suivant, stable au re-render', async () => {
  stubFetch({
    '/objets/T?page=0&size=20': { items: [{ id: '1', display: 'A' }], page: 0, size: 20, total: 25 },
    '/objets/T?page=1&size=20': { items: [{ id: '2', display: 'B' }], page: 1, size: 20, total: 25 },
  });
  const { rerender } = render(<ObjectList api={api} table="T" onOpen={() => {}} />);
  expect(await screen.findByText('A')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Suivant' }));
  expect(await screen.findByText('B')).toBeTruthy();
  rerender(<ObjectList api={createApi('/api/v1')} table="T" onOpen={() => {}} />);
  expect(screen.getByText('B')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Précédent' }));
  expect(await screen.findByText('A')).toBeTruthy();
});
