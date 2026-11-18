import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { PortailApp } from './PortailApp';
import { stubFetch } from './testUtils';

const L = 'PERSONNE(ID)>CONTRAT(PERSONNE_ID)';
const fiche = (table: string, tableLabel: string, id: string, display: string, fields: unknown[] = []) =>
  ({ table, tableLabel, id, display, fields });
const link = (name: string, label: string, table: string, id: string, value: string) =>
  ({ name, label, type: 'STRING', value, link: { table, id } });
const page = (items: { id: string; display: string }[]) => ({ items, page: 0, size: 20, total: items.length });

function routes() {
  return {
    '/objets': [
      { name: 'CONTRAT', label: 'Contrats', central: false, openable: true },
      { name: 'PERSONNE', label: 'Personnes', central: true, openable: true },
    ],
    '/objets/PERSONNE?page=0&size=20': page([{ id: '1', display: 'Personne A' }, { id: '2', display: 'Personne B' }]),
    '/objets/PERSONNE/1': fiche('PERSONNE', 'Personne', '1', 'Personne A'),
    '/objets/PERSONNE/2': fiche('PERSONNE', 'Personne', '2', 'Personne B'),
    '/objets/PERSONNE/1/relations': [
      { linkId: L, direction: 'CHILDREN', table: 'CONTRAT', label: 'Contrats', kind: 'COMPOSITION', count: 1, id: null },
    ],
    '/objets/PERSONNE/2/relations': [],
    ['/objets/PERSONNE/1/relations/' + encodeURIComponent(L) + '?page=0&size=20']: page([{ id: '10', display: 'Contrat X' }]),
    '/objets/CONTRAT/10': fiche('CONTRAT', 'Contrat', '10', 'Contrat X', [
      link('A', 'Assuré', 'PERSONNE', '1', 'Dupont'),
      link('B', 'Bénéficiaire', 'PERSONNE', '2', 'Martin'),
    ]),
    '/objets/CONTRAT/10/relations': [],
  };
}

const trail = () =>
  within(screen.getByRole('navigation', { name: "Fil d'Ariane" }))
    .getAllByRole('listitem')
    .map((li) => li.textContent);

beforeEach(() => { sessionStorage.clear(); window.location.hash = ''; });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

test("l'accueil liste l'objet central", async () => {
  stubFetch(routes());
  render(<PortailApp apiBaseUrl="/api/v1" />);
  expect(await screen.findByRole('heading', { name: 'Personnes' })).toBeTruthy();
  expect(await screen.findByRole('button', { name: 'Personne A' })).toBeTruthy();
  expect(trail()).toEqual(['Accueil']);
});

test("le fil s'allonge puis se tronque", async () => {
  stubFetch(routes());
  render(<PortailApp apiBaseUrl="/api/v1" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Personne A' }));
  await screen.findByRole('heading', { name: 'Personne A' });
  expect(trail()).toEqual(['Accueil', 'Personne A']);
  fireEvent.click(await screen.findByRole('button', { name: 'Contrat X' }));
  await screen.findByRole('heading', { name: 'Contrat X' });
  expect(trail()).toEqual(['Accueil', 'Personne A', 'Contrat X']);
  fireEvent.click(screen.getByRole('button', { name: 'Dupont' }));
  await screen.findByRole('heading', { name: 'Personne A' });
  expect(trail()).toEqual(['Accueil', 'Personne A']);
});

test('cliquer une entrée du fil y revient', async () => {
  stubFetch(routes());
  render(<PortailApp apiBaseUrl="/api/v1" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Personne A' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Contrat X' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Martin' }));
  await screen.findByRole('heading', { name: 'Personne B' });
  expect(trail()).toEqual(['Accueil', 'Personne A', 'Contrat X', 'Personne B']);
  const nav = screen.getByRole('navigation', { name: "Fil d'Ariane" });
  fireEvent.click(within(nav).getByRole('button', { name: 'Contrat X' }));
  await screen.findByRole('heading', { name: 'Contrat X' });
  expect(trail()).toEqual(['Accueil', 'Personne A', 'Contrat X']);
});

test('Accueil vide le fil', async () => {
  stubFetch(routes());
  render(<PortailApp apiBaseUrl="/api/v1" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Personne A' }));
  await screen.findByRole('heading', { name: 'Personne A' });
  fireEvent.click(screen.getByRole('button', { name: 'Accueil' }));
  await screen.findByRole('heading', { name: 'Personnes' });
  expect(trail()).toEqual(['Accueil']);
});

test('le fil survit à un rechargement (sessionStorage)', async () => {
  stubFetch(routes());
  const first = render(<PortailApp apiBaseUrl="/api/v1" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Personne A' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Contrat X' }));
  await screen.findByRole('heading', { name: 'Contrat X' });
  first.unmount();
  render(<PortailApp apiBaseUrl="/api/v1" />);
  await screen.findByRole('heading', { name: 'Contrat X' });
  expect(trail()).toEqual(['Accueil', 'Personne A', 'Contrat X']);
});

test('un lien orphelin affiche « Élément introuvable » sans casser le fil', async () => {
  stubFetch({ ...routes(), '/objets/PERSONNE/9': 404, '/objets/PERSONNE/9/relations': 404 });
  window.location.hash = '#/o/PERSONNE/9';
  render(<PortailApp apiBaseUrl="/api/v1" />);
  expect(await screen.findByText('Élément introuvable')).toBeTruthy();
  expect(trail()).toEqual(['Accueil']);
});

test("après un 404, l'entrée précédente du fil redevient cliquable", async () => {
  stubFetch({ ...routes(), '/objets/PERSONNE/9': 404 });
  sessionStorage.setItem('portailgen.trail', JSON.stringify([{ table: 'PERSONNE', id: '1', display: 'Personne A' }]));
  window.location.hash = '#/o/PERSONNE/9';
  render(<PortailApp apiBaseUrl="/api/v1" />);
  expect(await screen.findByText('Élément introuvable')).toBeTruthy();
  const nav = screen.getByRole('navigation', { name: "Fil d'Ariane" });
  fireEvent.click(within(nav).getByRole('button', { name: 'Personne A' }));
  await screen.findByRole('heading', { name: 'Personne A' });
  expect(trail()).toEqual(['Accueil', 'Personne A']);
});
