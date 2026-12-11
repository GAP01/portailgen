import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { DataTable } from './DataTable';
import type { ColumnInfo, RowSummary } from './api';
import { EditionContext, type EditionState } from './edition';

afterEach(cleanup);

const columns: ColumnInfo[] = [
  { name: 'NOM', label: 'Nom', type: 'STRING', opens: true },
  { name: 'NAISS', label: 'Naissance', type: 'DATE', opens: false },
  { name: 'ADR', label: 'Adresse', type: 'STRING', opens: false },
];
const rows: RowSummary[] = [
  { id: 'i1', display: 'DUPONT', values: [{ value: 'DUPONT', link: null }, { value: '1938-02-04', link: null }, { value: 'Rue 1', link: { table: 'ADRESSE', id: 'a1' } }] },
  { id: null, display: 'ORPHELIN', values: [{ value: 'ORPHELIN', link: null }, { value: null, link: null }, { value: null, link: null }] },
];

test('DataTable : en-têtes, cellule-lien, ligne non ouvrable', () => {
  const onOpen = vi.fn();
  render(<DataTable columns={columns} rows={rows} table="PERSONNE" openable onOpen={onOpen} />);
  const heads = screen.getAllByRole('columnheader');
  expect(heads.map((h) => h.textContent)).toEqual(['Nom', 'Naissance', 'Adresse']);
  expect(heads.every((h) => h.getAttribute('scope') === 'col')).toBe(true);
  expect(screen.getByText('04/02/1938')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'DUPONT' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'i1');
  fireEvent.click(screen.getByRole('button', { name: 'Rue 1' }));
  expect(onOpen).toHaveBeenCalledWith('ADRESSE', 'a1');
  expect(screen.getByText('ORPHELIN')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'ORPHELIN' })).toBeNull();
});

test('DataTable : table non ouvrable, aucun bouton sur la première cellule', () => {
  render(<DataTable columns={columns} rows={rows} table="T" openable={false} onOpen={() => {}} />);
  expect(screen.queryByRole('button', { name: 'DUPONT' })).toBeNull();
});

test('DataTable surligne les termes', () => {
  const r: RowSummary[] = [{ id: 'i1', display: 'DUPONT', values: [{ value: 'DUPONT', link: null }, { value: null, link: null }, { value: 'Hélène', link: null }] }];
  const { container } = render(<DataTable columns={columns} rows={r} table="P" openable onOpen={() => {}} highlight={['dup', 'HELEN']} />);
  const marks = [...container.querySelectorAll('mark')].map((m) => m.textContent);
  expect(marks).toEqual(['DUP', 'Hélèn']);
  expect(container.querySelector('button')?.textContent).toBe('DUPONT');
});

test('DataTable : première cellule vide mais ligne ouvrable → bouton « — » ; lien vide reste cliquable', () => {
  const onOpen = vi.fn();
  const r: RowSummary[] = [{ id: 'i9', display: '', values: [{ value: null, link: null }, { value: null, link: null }, { value: null, link: { table: 'ADRESSE', id: 'a9' } }] }];
  render(<DataTable columns={columns} rows={r} table="PERSONNE" openable onOpen={onOpen} />);
  const buttons = screen.getAllByRole('button', { name: '—' });
  expect(buttons).toHaveLength(2);
  fireEvent.click(buttons[0]);
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'i9');
  fireEvent.click(buttons[1]);
  expect(onOpen).toHaveBeenCalledWith('ADRESSE', 'a9');
});

test('DataTable : montants (décimaux) alignés à droite, entiers à gauche', () => {
  const cols: ColumnInfo[] = [{ name: 'NOM', label: 'Nom', type: 'STRING', opens: false }, { name: 'MT', label: 'Montant', type: 'DECIMAL', opens: false }, { name: 'RG', label: 'Rang', type: 'INTEGER', opens: false }];
  const r: RowSummary[] = [{ id: 'i1', display: 'A', values: [{ value: 'A', link: null }, { value: 12.5, link: null }, { value: 3, link: null }] }];
  render(<DataTable columns={cols} rows={r} table="T" openable={false} onOpen={() => {}} />);
  expect(screen.getByRole('columnheader', { name: 'Montant' }).className).toBe('pg-num');
  expect(screen.getByRole('columnheader', { name: 'Nom' }).className).toBe('');
  expect(screen.getByRole('columnheader', { name: 'Rang' }).className).toBe('');
  expect(screen.getByText('12,50').closest('td')?.className).toBe('pg-num');
});

test('DataTable : ouvre depuis les colonnes opens', () => {
  const onOpen = vi.fn();
  const cols: ColumnInfo[] = [{ name: 'ID', label: 'Id', type: 'INTEGER', opens: false }, { name: 'NOM', label: 'Nom', type: 'STRING', opens: true }];
  const r: RowSummary[] = [{ id: 'i1', display: 'DUPONT', values: [{ value: 7, link: null }, { value: 'DUPONT', link: null }] }];
  render(<DataTable columns={cols} rows={r} table="PERSONNE" openable onOpen={onOpen} />);
  expect(screen.queryByRole('button', { name: '7' })).toBeNull();
  const btn = screen.getByRole('button', { name: 'DUPONT' });
  expect(btn.className).toBe('pg-link');
  fireEvent.click(btn);
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'i1');
});

test('DataTable : affiche le libellé de code, valeur brute en infobulle', () => {
  const cols: ColumnInfo[] = [{ name: 'FAM', label: 'Famille', type: 'STRING', opens: false }];
  const r: RowSummary[] = [{ id: 'i1', display: 'x', values: [{ value: 'FV1', text: 'Famille vie', link: null }] }];
  render(<DataTable columns={cols} rows={r} table="T" openable onOpen={() => {}} />);
  expect(screen.getByText('Famille vie').getAttribute('title')).toBe('FV1');
  expect(screen.queryByText('FV1')).toBeNull();
});

function withEdition(ui: React.ReactElement) {
  const state: EditionState = {
    edition: { apply: vi.fn(async () => []), columns: vi.fn(async () => []), values: vi.fn(async () => []) },
    correct: vi.fn(async () => true),
    fail: vi.fn(),
  };
  return render(<EditionContext.Provider value={state}>{ui}</EditionContext.Provider>);
}

test('mode édition : pas de bascule d’ouverture sur les colonnes via: (raccourcis)', () => {
  const cols: ColumnInfo[] = [
    { name: 'NOM', label: 'Nom', type: 'STRING', opens: true },
    { name: 'via:LIB', label: 'Contrat', type: 'STRING', opens: false },
  ];
  withEdition(<DataTable columns={cols} rows={[]} table="PERSONNE" openable onOpen={() => {}} />);
  expect(screen.getByRole('button', { name: 'Ouvre la fiche : Nom' })).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Ouvre la fiche : Contrat' })).toBeNull();
});

test('mode édition : pas de bascule d’ouverture sur une table sans clé primaire', () => {
  const cols: ColumnInfo[] = [
    { name: 'A', label: 'A', type: 'STRING', opens: false },
    { name: 'B', label: 'B', type: 'STRING', opens: false },
  ];
  withEdition(<DataTable columns={cols} rows={[]} table="SANS_CLE" openable onOpen={() => {}} />);
  expect(screen.queryAllByRole('button', { name: /Ouvre la fiche/ })).toHaveLength(0);
});
