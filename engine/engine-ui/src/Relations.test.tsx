import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Relations } from './Relations';
import { createApi } from './api';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');
const L1 = 'CONTRAT(ID)>VERSEMENT(CONTRAT_ID)';
const L2 = 'CONTRAT(ID)>AVENANT(CONTRAT_ID)';

test('Relations : onglets avec compteurs', async () => {
  stubFetch({
    '/objets/CONTRAT/1/relations': [
      { linkId: 'P', direction: 'PARENT', table: 'PERSONNE', label: 'Personne (assuré)', kind: 'REFERENCE', count: 1, id: 'P1' },
      { linkId: 'Q', direction: 'PARENT', table: 'PERSONNE', label: 'Personne (orpheline)', kind: 'REFERENCE', count: 0, id: null },
      { linkId: L1, direction: 'CHILDREN', table: 'VERSEMENT', label: 'Versements', kind: 'COMPOSITION', count: 142, id: null },
      { linkId: L2, direction: 'CHILDREN', table: 'AVENANT', label: 'Avenants', kind: 'COMPOSITION', count: 0, id: null },
    ],
    ['/objets/CONTRAT/1/relations/' + encodeURIComponent(L1) + '?page=0&size=20']: {
      columns: [{ name: 'N', label: 'N', type: 'STRING' }], items: [{ id: 'V1', display: 'Versement 1', values: [{ value: 'Versement 1', link: null }] }], page: 0, size: 20, total: 142,
    },
    ['/objets/CONTRAT/1/relations/' + encodeURIComponent(L2) + '?page=0&size=20']: {
      columns: [], items: [], page: 0, size: 20, total: 0,
    },
  });
  const onOpen = vi.fn();
  render(<Relations api={api} table="CONTRAT" id="1" onOpen={onOpen} />);
  expect(await screen.findByRole('tab', { name: 'Versements (142)' })).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Personne (assuré)' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'P1');
  expect(screen.getByText('Personne (orpheline)')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Personne (orpheline)' })).toBeNull();
  fireEvent.click(await screen.findByRole('button', { name: 'Versement 1' }));
  expect(onOpen).toHaveBeenCalledWith('VERSEMENT', 'V1');
  fireEvent.click(screen.getByRole('tab', { name: 'Avenants (0)' }));
  expect(await screen.findByText('Aucun élément')).toBeTruthy();
});
