import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Fiche } from './Fiche';
import { createApi } from './api';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

test('Fiche affiche libellés métier et lien cliquable', async () => {
  stubFetch({
    '/objets/CONTRAT/C%2F1': {
      table: 'CONTRAT', tableLabel: 'Contrat', id: 'C/1', display: 'Contrat 1',
      fields: [
        { name: 'DATE_EFFET', label: "Date d'effet du contrat", type: 'DATE', value: '1998-03-01', link: null },
        { name: 'CREE', label: 'Créé le', type: 'TIMESTAMP', value: '2024-05-06T13:45:09', link: null },
        { name: 'PRIME', label: 'Prime', type: 'DECIMAL', value: '1234.5', link: null },
        { name: 'NOTE', label: 'Note', type: 'STRING', value: null, link: null },
        { name: 'ASSURE', label: 'Assuré', type: 'STRING', value: 'Dupont', link: { table: 'PERSONNE', id: 'P~7' } },
      ],
    },
  });
  const onOpen = vi.fn();
  render(<Fiche api={api} table="CONTRAT" id="C/1" onOpen={onOpen} />);
  expect(await screen.findByRole('heading', { name: 'Contrat 1' })).toBeTruthy();
  expect(screen.getByText('Contrat')).toBeTruthy();
  expect(screen.getByText("Date d'effet du contrat :")).toBeTruthy();
  expect(screen.getByText('01/03/1998')).toBeTruthy();
  expect(screen.getByText(/06\/05\/2024.*13:45/)).toBeTruthy();
  expect(screen.getByText(/1\s?234,50/)).toBeTruthy();
  expect(screen.getByText('—')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Dupont' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'P~7');
});

test('Fiche introuvable', async () => {
  stubFetch({ '/objets/CONTRAT/X': 404 });
  render(<Fiche api={api} table="CONTRAT" id="X" onOpen={() => {}} />);
  expect(await screen.findByText('Élément introuvable')).toBeTruthy();
});
