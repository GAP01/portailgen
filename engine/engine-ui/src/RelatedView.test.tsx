import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { RelatedView } from './RelatedView';
import { createApi } from './api';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');
const LV = 'PERSONNE(ID)>VERSEMENT(PERSONNE_ID)';
const fiche = { table: 'PERSONNE', tableLabel: 'Personne', id: 'P1', display: 'DUPONT Jean', fields: [], badge: null };
const rels = [{ linkId: LV, direction: 'CHILDREN', table: 'VERSEMENT', label: 'Versements', kind: 'COMPOSITION', count: 37, id: null }];
const pageOf = (page: number) => ({
  columns: [{ name: 'N', label: 'Numéro', type: 'STRING', opens: true }],
  items: [{ id: `V${page}`, display: `Versement p${page}`, values: [{ value: `Versement p${page}`, link: null }] }],
  page, size: 20, total: 37,
});
const url = (p: number) => `/objets/PERSONNE/P1/relations/${encodeURIComponent(LV)}?page=${p}&size=20`;

test('RelatedView : pagination complète et titre', async () => {
  stubFetch({ '/objets/PERSONNE/P1': fiche, '/objets/PERSONNE/P1/relations': rels, [url(0)]: pageOf(0), [url(1)]: pageOf(1) });
  const onOpen = vi.fn();
  render(<RelatedView api={api} table="PERSONNE" id="P1" linkId={LV} onOpen={onOpen} />);
  expect(await screen.findByRole('heading', { level: 1, name: 'Versements — DUPONT Jean' })).toBeTruthy();
  expect(await screen.findByText('Versement p0')).toBeTruthy();
  expect(screen.getByText('1–20 sur 37')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Page 2' }));
  expect(await screen.findByText('Versement p1')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Versement p1' }));
  expect(onOpen).toHaveBeenCalledWith('VERSEMENT', 'V1');
});

test('RelatedView : lien inconnu → Élément introuvable', async () => {
  stubFetch({ '/objets/PERSONNE/P1': fiche, '/objets/PERSONNE/P1/relations': rels });
  window.location.hash = '#/o/PERSONNE/P1/r/zzz';
  render(<RelatedView api={api} table="PERSONNE" id="P1" linkId="zzz" onOpen={vi.fn()} />);
  expect(await screen.findByText('Élément introuvable')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Retour à l’accueil' }));
  expect(window.location.hash).toBe('#/');
});

test('RelatedView : la page revient à 0 quand le lien change', async () => {
  const L2 = 'PERSONNE(ID)>AVENANT(PERSONNE_ID)';
  stubFetch({
    '/objets/PERSONNE/P1': fiche,
    '/objets/PERSONNE/P1/relations': [...rels, { ...rels[0], linkId: L2, table: 'AVENANT', label: 'Avenants' }],
    [url(0)]: pageOf(0), [url(1)]: pageOf(1),
    [`/objets/PERSONNE/P1/relations/${encodeURIComponent(L2)}?page=0&size=20`]: { ...pageOf(0), items: [{ id: 'A', display: 'Avenant A', values: [{ value: 'Avenant A', link: null }] }] },
  });
  const { rerender } = render(<RelatedView api={api} table="PERSONNE" id="P1" linkId={LV} onOpen={vi.fn()} />);
  await screen.findByText('Versement p0');
  fireEvent.click(screen.getByRole('button', { name: 'Page 2' }));
  await screen.findByText('Versement p1');
  rerender(<RelatedView api={api} table="PERSONNE" id="P1" linkId={L2} onOpen={vi.fn()} />);
  expect(await screen.findByText('Avenant A')).toBeTruthy();
});

test('vueCompleteDUnRaccourci', async () => {
  const LS = 'PERSONNE(ID)>CLADRROL(ADO_R_PER_PROP,ADO_R_STI)';
  const sp = (p: number) => ({
    columns: [{ name: 'via:ROLE', label: 'Rôle', type: 'STRING', opens: true }],
    items: [{ id: `S${p}`, display: `Souscription p${p}`, values: [{ value: `Souscription p${p}`, link: null }] }],
    page: p, size: 20, total: 37,
  });
  const su = (p: number) => `/objets/PERSONNE/P1/relations/${encodeURIComponent(LS)}?page=${p}&size=20`;
  stubFetch({
    '/objets/PERSONNE/P1': fiche,
    '/objets/PERSONNE/P1/relations': [{ linkId: LS, direction: 'SHORTCUT', table: 'CESTI', label: 'Souscriptions', kind: 'SHORTCUT', count: 37, id: null }],
    [su(0)]: sp(0), [su(1)]: sp(1),
  });
  const onOpen = vi.fn();
  render(<RelatedView api={api} table="PERSONNE" id="P1" linkId={LS} onOpen={onOpen} />);
  expect(await screen.findByRole('heading', { level: 1, name: 'Souscriptions — DUPONT Jean' })).toBeTruthy();
  expect(await screen.findByText('Souscription p0')).toBeTruthy();
  expect(screen.getByText('1–20 sur 37')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Page 2' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Souscription p1' }));
  expect(onOpen).toHaveBeenCalledWith('CESTI', 'S1');
});
