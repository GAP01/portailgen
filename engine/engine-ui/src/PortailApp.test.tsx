import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { PortailApp } from './PortailApp';
import { stubFetch } from './testUtils';

const L = 'PERSONNE(ID)>CONTRAT(PERSONNE_ID)';
const fiche = (table: string, tableLabel: string, id: string, display: string, fields: unknown[] = []) =>
  ({ table, tableLabel, id, display, fields, badge: null });
const link = (name: string, label: string, table: string, id: string, value: string) =>
  ({ name, label, type: 'STRING', value, link: { table, id } });
const page = (items: { id: string; display: string }[]) => ({
  columns: [{ name: 'NOM', label: 'Nom', type: 'STRING', opens: true }],
  items: items.map((i) => ({ ...i, values: [{ value: i.display, link: null }] })),
  page: 0, size: 20, total: items.length,
});

function routes() {
  return {
    '/objets': [
      { name: 'CONTRAT', label: 'Contrats', central: false, openable: true, entryPoint: true, count: 5 },
      { name: 'PERSONNE', label: 'Personnes', central: true, openable: true, entryPoint: true, count: 2 },
    ],
    '/objets/PERSONNE?page=0&size=20': page([{ id: '1', display: 'Personne A' }, { id: '2', display: 'Personne B' }]),
    '/objets/PERSONNE/1': fiche('PERSONNE', 'Personne', '1', 'Personne A'),
    '/objets/PERSONNE/2': fiche('PERSONNE', 'Personne', '2', 'Personne B'),
    '/objets/PERSONNE/1/relations': [
      { linkId: L, direction: 'CHILDREN', table: 'CONTRAT', label: 'Contrats', kind: 'COMPOSITION', count: 1, id: null },
    ],
    '/objets/PERSONNE/2/relations': [],
    ['/objets/PERSONNE/1/relations/' + encodeURIComponent(L) + '?page=0&size=5']: page([{ id: '10', display: 'Contrat X' }]),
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

beforeEach(() => { sessionStorage.clear(); window.location.hash = '#/t/PERSONNE'; });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

test('en-tête absent à l’accueil, présent ailleurs ; titre personnalisé', async () => {
  stubFetch(routes());
  window.location.hash = '';
  const { container } = render(<PortailApp apiBaseUrl="/api/v1" title="Mon portail" />);
  expect(container.querySelector('.pg-app')).toBeTruthy();
  expect(await screen.findByRole('heading', { level: 1, name: 'Mon portail' })).toBeTruthy();
  expect(container.querySelector('header.pg-header')).toBeNull();
  fireEvent.click(await screen.findByRole('button', { name: /Personnes/ }));
  expect(await screen.findByRole('heading', { level: 1, name: 'Personnes' })).toBeTruthy();
  const header = container.querySelector('header.pg-header') as HTMLElement;
  expect(within(header).getByRole('button', { name: 'Mon portail' })).toBeTruthy();
});

test('la recherche de l’en-tête mène aux résultats', async () => {
  stubFetch({
    ...routes(),
    '/recherche?q=dupont': { q: 'dupont', direct: null, groups: [{ table: 'PERSONNE', label: 'Personnes', total: 1, incomplete: false, columns: [{ name: 'NOM', label: 'Nom', type: 'STRING', opens: true }], items: [{ id: '1', display: 'Dupont', values: [{ value: 'Dupont', link: null }] }] }] },
  });
  render(<PortailApp apiBaseUrl="/api/v1" />);
  await screen.findByRole('button', { name: 'Personne A' });
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'dupont' } });
  fireEvent.click(screen.getByRole('button', { name: 'Rechercher' }));
  expect(await screen.findByRole('heading', { level: 2, name: /Personnes/ })).toBeTruthy();
  expect(window.location.hash).toBe('#/recherche?q=dupont');
  fireEvent.click(screen.getByRole('button', { name: 'Dupont' }));
  await screen.findByRole('heading', { name: 'Personne A' });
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
  fireEvent.click(within(screen.getByRole('navigation', { name: "Fil d'Ariane" })).getByRole('button', { name: 'Accueil' }));
  await screen.findByRole('heading', { name: 'Portail historique' });
  expect(JSON.parse(sessionStorage.getItem('portailgen.trail') ?? '[]')).toEqual([]);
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
