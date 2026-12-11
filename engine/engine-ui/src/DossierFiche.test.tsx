import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { DossierFiche } from './DossierFiche';
import { createApi, type FicheData } from './api';
import { toHash } from './router';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

const fiche: FicheData = {
  table: 'PERSONNE', tableLabel: 'Personne', id: 'P1', display: 'DUPONT Jean',
  fields: [
    { name: 'NOM', label: 'Nom', type: 'STRING', value: 'DUPONT', link: null },
    { name: 'NAISS', label: 'Naissance', type: 'DATE', value: '1938-02-04', link: null },
    { name: 'CONJOINT', label: 'Conjoint', type: 'STRING', value: 'DUPONT Marie', link: { table: 'PERSONNE', id: 'P2' } },
  ],
  badge: { text: 'Décédé le {value}', value: '2019-06-11', type: 'DATE' },
};
const LV = 'PERSONNE(ID)>VERSEMENT(PERSONNE_ID)';
const LA = 'PERSONNE(ID)>AVENANT(PERSONNE_ID)';
const LD = 'PERSONNE(ID)>ADRESSE(PERSONNE_ID)';
const LJ = 'PERSONNE(ID)>JOURNAL(PERSONNE_ID)';
const rel = (linkId: string, table: string, label: string, kind: string, count: number, direction = 'CHILDREN', id: string | null = null) =>
  ({ linkId, direction, table, label, kind, count, id });
const childUrl = (linkId: string) => `/objets/PERSONNE/P1/relations/${encodeURIComponent(linkId)}?page=0&size=5`;
const childPage = (n: number, total: number) => ({
  columns: [{ name: 'N', label: 'Numéro', type: 'STRING', opens: true }],
  items: Array.from({ length: n }, (_, i) => ({ id: `X${i}`, display: `Ligne ${i}`, values: [{ value: `Ligne ${i}`, link: null }] })),
  page: 0, size: 5, total,
});

test('bandeau : type, titre, badge formaté, champ-lien cliquable', async () => {
  stubFetch({ '/objets/PERSONNE/P1': fiche, '/objets/PERSONNE/P1/relations': [] });
  const onOpen = vi.fn();
  const onLoaded = vi.fn();
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={onOpen} onLoaded={onLoaded} />);
  expect(await screen.findByRole('heading', { level: 1, name: 'DUPONT Jean' })).toBeTruthy();
  expect(screen.getByText('Personne')).toBeTruthy();
  expect(screen.getByText('Décédé le 11/06/2019')).toBeTruthy();
  expect(screen.getByText('04/02/1938')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'DUPONT Marie' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'P2');
  expect(onLoaded).toHaveBeenCalledWith(fiche);
});

test('champ-lien : libellé de la cible à la place de la clé brute, clé brute sans libellé', async () => {
  const withLabels: FicheData = {
    ...fiche,
    fields: [
      { name: 'CONJOINT', label: 'Conjoint', type: 'INTEGER', value: 8003, link: { table: 'PERSONNE', id: 'P2', label: 'DUPONT Marie' } },
      { name: 'ASSURE', label: 'Assuré', type: 'INTEGER', value: 42, link: { table: 'PERSONNE', id: 'P9', label: null } },
    ],
  };
  stubFetch({ '/objets/PERSONNE/P1': withLabels, '/objets/PERSONNE/P1/relations': [] });
  const onOpen = vi.fn();
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={onOpen} />);
  fireEvent.click(await screen.findByRole('button', { name: 'DUPONT Marie' }));
  expect(onOpen).toHaveBeenCalledWith('PERSONNE', 'P2');
  expect(screen.queryByText('8003')).toBeNull();
  expect(screen.getByRole('button', { name: '42' })).toBeTruthy();
});

test('sans badge : aucun badge affiché', async () => {
  stubFetch({ '/objets/PERSONNE/P1': { ...fiche, badge: null }, '/objets/PERSONNE/P1/relations': [] });
  const { container } = render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={vi.fn()} />);
  await screen.findByRole('heading', { level: 1 });
  expect(container.querySelector('.pg-badge')).toBeNull();
});

test('sections : compositions d’abord, 5 lignes, "Voir les 37"', async () => {
  const fetchFn = stubFetch({
    '/objets/PERSONNE/P1': fiche,
    '/objets/PERSONNE/P1/relations': [
      rel('P', 'PERSONNE', 'Parent', 'REFERENCE', 1, 'PARENT', 'P0'),
      rel(LA, 'AVENANT', 'Avenants', 'REFERENCE', 3),
      rel(LV, 'VERSEMENT', 'Versements', 'COMPOSITION', 37),
    ],
    [childUrl(LV)]: childPage(5, 37),
    [childUrl(LA)]: childPage(3, 3),
  });
  const onOpen = vi.fn();
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={onOpen} />);
  const h2 = await screen.findAllByRole('heading', { level: 2 });
  expect(h2.map((h) => h.textContent)).toEqual(['Versements · 37', 'Avenants · 3']);
  const versements = screen.getByRole('heading', { level: 2, name: 'Versements · 37' }).closest('section') as HTMLElement;
  expect(await within(versements).findAllByRole('row')).toHaveLength(6);
  const more = within(versements).getByRole('link', { name: 'Voir les 37' });
  expect(more.getAttribute('href')).toBe(toHash({ kind: 'related', table: 'PERSONNE', id: 'P1', linkId: LV }));
  const avenants = screen.getByRole('heading', { level: 2, name: 'Avenants · 3' }).closest('section') as HTMLElement;
  await within(avenants).findAllByRole('row');
  expect(within(avenants).queryByRole('link')).toBeNull();
  fireEvent.click(within(versements).getByRole('button', { name: 'Ligne 0' }));
  expect(onOpen).toHaveBeenCalledWith('VERSEMENT', 'X0');
  expect(screen.queryByText(/Parent/)).toBeNull();
  // une seule requête par section
  expect(fetchFn.mock.calls.filter(([u]) => String(u).includes('/relations/')).length).toBe(2);
});

test('relations toutes vides : pas de section, ligne "Sans élément : Adresses, Journal d’édition", aucun appel children', async () => {
  const fetchFn = stubFetch({
    '/objets/PERSONNE/P1': fiche,
    '/objets/PERSONNE/P1/relations': [
      rel(LJ, 'JOURNAL', 'Journal d’édition', 'REFERENCE', 0),
      rel(LD, 'ADRESSE', 'Adresses', 'REFERENCE', 0),
    ],
  });
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={vi.fn()} />);
  expect(await screen.findByText('Sans élément : Adresses, Journal d’édition')).toBeTruthy();
  expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0);
  expect(fetchFn.mock.calls.filter(([u]) => String(u).includes('/relations/'))).toHaveLength(0);
});

test('aucune relation enfant : ni section ni ligne Sans élément', async () => {
  stubFetch({
    '/objets/PERSONNE/P1': fiche,
    '/objets/PERSONNE/P1/relations': [rel('P', 'PERSONNE', 'Parent', 'REFERENCE', 1, 'PARENT', 'P0')],
  });
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={vi.fn()} />);
  await screen.findByRole('heading', { level: 1 });
  expect(screen.queryByText(/Sans élément/)).toBeNull();
  expect(screen.queryAllByRole('heading', { level: 2 })).toHaveLength(0);
});

test('404 : message et retour à l’accueil', async () => {
  stubFetch({ '/objets/PERSONNE/P1': 404, '/objets/PERSONNE/P1/relations': 404 });
  window.location.hash = '#/o/PERSONNE/P1';
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={vi.fn()} />);
  expect(await screen.findByText('Élément introuvable')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Retour à l’accueil' }));
  expect(window.location.hash).toBe('#/');
});

test('changement de fiche : la réponse périmée est ignorée', async () => {
  let release: (v: Response) => void = () => {};
  const slow = new Promise<Response>((r) => { release = r; });
  const json = (b: unknown) => new Response(JSON.stringify(b), { status: 200 });
  vi.stubGlobal('fetch', vi.fn((url: string) => {
    if (url.endsWith('/objets/PERSONNE/P1')) return slow;
    if (url.endsWith('/objets/PERSONNE/P2')) return Promise.resolve(json({ ...fiche, id: 'P2', display: 'DUPONT Marie', badge: null }));
    return Promise.resolve(json([]));
  }));
  const { rerender } = render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={vi.fn()} />);
  rerender(<DossierFiche api={api} table="PERSONNE" id="P2" onOpen={vi.fn()} />);
  await screen.findByRole('heading', { level: 1, name: 'DUPONT Marie' });
  release(json(fiche));
  await new Promise((r) => setTimeout(r, 10));
  expect(screen.getByRole('heading', { level: 1, name: 'DUPONT Marie' })).toBeTruthy();
});

test('afficheLesRaccourcisEnTete', async () => {
  const LS = 'PERSONNE(ID)>CLADRROL(ADO_R_PER_PROP,ADO_R_STI)';
  stubFetch({
    '/objets/PERSONNE/P1': fiche,
    '/objets/PERSONNE/P1/relations': [
      rel(LD, 'ADRESSE', 'Adresses', 'COMPOSITION', 2),
      rel(LS, 'CESTI', 'Souscriptions', 'SHORTCUT', 12, 'SHORTCUT'),
    ],
    [childUrl(LD)]: childPage(2, 2),
    [childUrl(LS)]: {
      columns: [{ name: 'via:ROLE', label: 'Rôle', type: 'STRING', opens: true }],
      items: [{ id: 'S1', display: 'Souscription 1', values: [{ value: 'Souscription 1', link: null }] }],
      page: 0, size: 5, total: 12,
    },
  });
  const onOpen = vi.fn();
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={onOpen} />);
  const h2 = await screen.findAllByRole('heading', { level: 2 });
  expect(h2.map((h) => h.textContent)).toEqual(['Souscriptions · 12', 'Adresses · 2']);
  const sec = screen.getByRole('heading', { level: 2, name: 'Souscriptions · 12' }).closest('section') as HTMLElement;
  fireEvent.click(await within(sec).findByRole('button', { name: 'Souscription 1' }));
  expect(onOpen).toHaveBeenCalledWith('CESTI', 'S1');
  expect(within(sec).getByRole('link', { name: 'Voir les 12' }).getAttribute('href'))
    .toBe(toHash({ kind: 'related', table: 'PERSONNE', id: 'P1', linkId: LS }));
});

test('DossierFiche : affiche le libellé de code, valeur brute en infobulle', async () => {
  const f: FicheData = { ...fiche, fields: [{ name: 'FAM', label: 'Famille', type: 'STRING', value: 'FV1', text: 'Famille vie', link: null }], badge: null };
  stubFetch({ '/objets/PERSONNE/P1': f, '/objets/PERSONNE/P1/relations': [] });
  render(<DossierFiche api={api} table="PERSONNE" id="P1" onOpen={() => {}} />);
  expect((await screen.findByText('Famille vie')).getAttribute('title')).toBe('FV1');
  expect(screen.queryByText('FV1')).toBeNull();
});
