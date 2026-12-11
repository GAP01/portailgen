import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { PortailApp } from './PortailApp';
import type { Edition, EditColumn } from './edition';
import { stubFetch } from './testUtils';

beforeEach(() => { window.location.hash = ''; sessionStorage.clear(); });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

const objets = [
  { name: 'PERSONNE', label: 'Personnes', central: true, openable: true, entryPoint: true, count: 10 },
  { name: 'ADRESSE', label: 'Adresses', central: false, openable: true, entryPoint: false, count: 5 },
];
const fiche = {
  table: 'PERSONNE', tableLabel: 'Personne', id: 'P1', display: 'DUPONT Jean',
  fields: [
    { name: 'NOM', label: 'Nom', type: 'STRING', value: 'DUPONT', link: null },
    { name: 'VILLE', label: 'Ville', type: 'STRING', value: 'Lyon', link: null },
  ],
  badge: null,
};
const cols: EditColumn[] = [
  { name: 'NOM', label: 'Nom', detectedLabel: 'Nom', hidden: false, codes: {}, opens: true, opensRank: 0 },
  { name: 'VILLE', label: 'Ville', detectedLabel: 'Ville', hidden: false, codes: {}, opens: false, opensRank: null },
  { name: 'SECRET', label: 'Secret', detectedLabel: 'Secret', hidden: true, codes: {}, opens: false, opensRank: null },
];
function fake(over: Partial<Edition> = {}): Edition {
  return {
    apply: vi.fn(async () => []),
    columns: vi.fn(async () => cols),
    values: vi.fn(async () => [{ value: 'A', count: 3 }, { value: 'B', count: 2 }]),
    ...over,
  };
}
const routes = { '/objets': objets, '/objets/PERSONNE/P1': fiche, '/objets/PERSONNE/P1/relations': [] };

test('sans edition, aucun contrôle', async () => {
  stubFetch(routes);
  render(<PortailApp apiBaseUrl="/api/v1" />);
  await screen.findByText('Personnes');
  window.location.hash = '#/o/PERSONNE/P1';
  await screen.findByRole('heading', { level: 1, name: 'DUPONT Jean' });
  expect(screen.queryAllByRole('button', { name: /Renommer|Masquer|points d'entrée/ })).toHaveLength(0);
});

test('épingle d’accueil : tables hors points d’entrée en grisé', async () => {
  stubFetch({ ...routes, '/objets': [...objets, { name: 'CONTRAT', label: 'Contrats', central: false, openable: true, entryPoint: true, count: 3 }] });
  const edition = fake();
  render(<PortailApp apiBaseUrl="/api/v1" edition={edition} />);
  const tile = await screen.findByText('Adresses');
  expect(tile.closest('button')?.className).toContain('pg-tile-off');
  fireEvent.click(screen.getByRole('button', { name: /Ajouter aux points d'entrée/ }));
  expect(edition.apply).toHaveBeenCalledWith({ type: 'entryPoint', table: 'ADRESSE', active: true });
  fireEvent.click(screen.getByRole('button', { name: /Retirer des points d'entrée : Personnes/ }));
  expect(edition.apply).toHaveBeenCalledWith({ type: 'entryPoint', table: 'PERSONNE', active: false });
});

async function openFiche(edition: Edition) {
  const f = stubFetch(routes);
  window.location.hash = '#/o/PERSONNE/P1';
  render(<PortailApp apiBaseUrl="/api/v1" edition={edition} />);
  await screen.findByRole('heading', { level: 1, name: 'DUPONT Jean' });
  return f;
}

test('épingle : le dernier point d’entrée ne peut pas être retiré', async () => {
  stubFetch(routes);
  render(<PortailApp apiBaseUrl="/api/v1" edition={fake()} />);
  await screen.findByText('Adresses');
  const pin = screen.getByRole('button', { name: /Retirer des points d'entrée : Personnes/ }) as HTMLButtonElement;
  expect(pin.disabled).toBe(true);
  expect(pin.title).toBe("Au moins un point d'entrée est nécessaire");
  expect((screen.getByRole('button', { name: /Ajouter aux points d'entrée/ }) as HTMLButtonElement).disabled).toBe(false);
});

test('renommer sans changer le libellé : annulation, rien n’est envoyé', async () => {
  const edition = fake();
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Renommer Nom' }));
  const input = screen.getByRole('textbox', { name: 'Libellé du champ Nom' });
  fireEvent.change(input, { target: { value: ' Nom ' } });
  fireEvent.keyDown(input, { key: 'Enter' });
  await waitFor(() => expect(screen.queryByRole('textbox')).toBeNull());
  expect(edition.apply).not.toHaveBeenCalled();
});

test('renommer un champ : Entrée valide, Échap annule, vide = null', async () => {
  const edition = fake();
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Renommer Nom' }));
  const input = screen.getByRole('textbox', { name: 'Libellé du champ Nom' });
  fireEvent.change(input, { target: { value: 'Nom de famille' } });
  fireEvent.keyDown(input, { key: 'Enter' });
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'columnLabel', table: 'PERSONNE', column: 'NOM', label: 'Nom de famille' }));

  vi.mocked(edition.apply).mockClear();
  fireEvent.click(await screen.findByRole('button', { name: 'Renommer Nom' }));
  fireEvent.keyDown(screen.getByRole('textbox', { name: 'Libellé du champ Nom' }), { key: 'Escape' });
  expect(edition.apply).not.toHaveBeenCalled();
  expect(screen.queryByRole('textbox')).toBeNull();

  fireEvent.click(screen.getByRole('button', { name: 'Renommer Nom' }));
  const again = screen.getByRole('textbox', { name: 'Libellé du champ Nom' });
  fireEvent.change(again, { target: { value: '  ' } });
  fireEvent.keyDown(again, { key: 'Enter' });
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'columnLabel', table: 'PERSONNE', column: 'NOM', label: null }));
});

test('masquer / afficher', async () => {
  const edition = fake();
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Masquer Ville' }));
  expect(edition.apply).toHaveBeenCalledWith({ type: 'columnHidden', table: 'PERSONNE', column: 'VILLE', hidden: true });
  await waitFor(() => expect(edition.columns).toHaveBeenCalledTimes(2)); // l'écran est rechargé
  const show = await screen.findByRole('button', { name: 'Afficher Secret' });
  expect(show.closest('.pg-field')?.className).toContain('pg-field-off');
  fireEvent.click(show);
  expect(edition.apply).toHaveBeenCalledWith({ type: 'columnHidden', table: 'PERSONNE', column: 'SECRET', hidden: false });
});

test('codes : une ligne par valeur, enregistrement unique', async () => {
  const edition = fake();
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Codes de Ville' }));
  const a = await screen.findByRole('textbox', { name: 'Libellé de la valeur A' });
  fireEvent.change(a, { target: { value: 'Alpha' } });
  fireEvent.change(screen.getByRole('textbox', { name: 'Libellé de la valeur B' }), { target: { value: 'Bravo' } });
  fireEvent.click(screen.getByRole('button', { name: 'Enregistrer' }));
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'columnCodes', table: 'PERSONNE', column: 'VILLE', codes: { A: 'Alpha', B: 'Bravo' } }));
  expect(edition.apply).toHaveBeenCalledTimes(1);
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});

test('rafraîchit après correction', async () => {
  const edition = fake();
  const f = await openFiche(edition);
  const count = () => f.mock.calls.filter((c) => String(c[0]).endsWith('/objets/PERSONNE/P1')).length;
  expect(count()).toBe(1);
  fireEvent.click(screen.getByRole('button', { name: 'Masquer Ville' }));
  await waitFor(() => expect(count()).toBe(2));
});

test('erreur de correction affichée, éditeur conservé', async () => {
  const edition = fake({ apply: vi.fn(async () => { throw new Error('Libellé invalide'); }) });
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Renommer Nom' }));
  const input = screen.getByRole('textbox', { name: 'Libellé du champ Nom' });
  fireEvent.change(input, { target: { value: 'X' } });
  fireEvent.keyDown(input, { key: 'Enter' });
  expect((await screen.findByRole('alert')).textContent).toBe('Libellé invalide');
  expect(screen.getByRole('textbox', { name: 'Libellé du champ Nom' })).toBeTruthy();
});

test('colonne d’ouverture : bascule dans openColumns', async () => {
  stubFetch({
    ...routes,
    '/objets/PERSONNE?page=0&size=20': {
      columns: [{ name: 'NOM', label: 'Nom', type: 'STRING', opens: true }, { name: 'VILLE', label: 'Ville', type: 'STRING', opens: false }],
      items: [{ id: 'P1', display: 'x', values: [{ value: 'DUPONT', link: null }, { value: 'Lyon', link: null }] }],
      page: 0, size: 20, total: 1,
    },
  });
  const edition = fake();
  window.location.hash = '#/t/PERSONNE';
  render(<PortailApp apiBaseUrl="/api/v1" edition={edition} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Ouvre la fiche : Ville' }));
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'openColumns', table: 'PERSONNE', columns: ['NOM', 'VILLE'] }));
});

test('dialogue des codes : focus à l’ouverture, Échap ferme et rend le focus au déclencheur', async () => {
  await openFiche(fake());
  const trigger = screen.getByRole('button', { name: 'Codes de Ville' });
  trigger.focus();
  fireEvent.click(trigger);
  const dialog = await screen.findByRole('dialog');
  expect(document.activeElement).toBe(dialog);
  fireEvent.keyDown(document, { key: 'Escape' });
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(document.activeElement).toBe(trigger);
});

test('codes : existants conservés, libellé vidé retiré', async () => {
  const withCodes = cols.map((c) => c.name === 'VILLE' ? { ...c, codes: { A: 'Alpha', B: 'Bravo' } } : c);
  const edition = fake({ columns: vi.fn(async () => withCodes) });
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Codes de Ville' }));
  const b = await screen.findByRole('textbox', { name: 'Libellé de la valeur B' });
  await waitFor(() => expect((screen.getByRole('textbox', { name: 'Libellé de la valeur A' }) as HTMLInputElement).value).toBe('Alpha'));
  fireEvent.change(b, { target: { value: '' } });
  fireEvent.click(screen.getByRole('button', { name: 'Enregistrer' }));
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'columnCodes', table: 'PERSONNE', column: 'VILLE', codes: { A: 'Alpha' } }));
});

test('codes : erreur d’enregistrement affichée dans le dialogue, qui reste ouvert', async () => {
  const edition = fake({ apply: vi.fn(async () => { throw new Error('Code refusé'); }) });
  await openFiche(edition);
  fireEvent.click(screen.getByRole('button', { name: 'Codes de Ville' }));
  await screen.findByRole('textbox', { name: 'Libellé de la valeur A' });
  fireEvent.click(screen.getByRole('button', { name: 'Enregistrer' }));
  const dialog = screen.getByRole('dialog');
  await waitFor(() => expect(dialog.textContent).toContain('Code refusé'));
  expect(screen.getByRole('dialog')).toBeTruthy();
});

const twoOpening: EditColumn[] = [
  { name: 'NOM', label: 'Nom', detectedLabel: 'Nom', hidden: false, codes: {}, opens: true, opensRank: 0 },
  { name: 'PRENOM', label: 'Prénom', detectedLabel: 'Prénom', hidden: false, codes: {}, opens: true, opensRank: 1 },
  { name: 'VILLE', label: 'Ville', detectedLabel: 'Ville', hidden: false, codes: {}, opens: false, opensRank: null },
];
function tableRoutes(opening: string[]) {
  stubFetch({
    ...routes,
    '/objets/PERSONNE?page=0&size=20': {
      columns: twoOpening.map((c) => ({ name: c.name, label: c.label, type: 'STRING', opens: opening.includes(c.name) })),
      items: [{ id: 'P1', display: 'x', values: [{ value: 'a', link: null }, { value: 'b', link: null }, { value: 'c', link: null }] }],
      page: 0, size: 20, total: 1,
    },
  });
  window.location.hash = '#/t/PERSONNE';
}

test('colonnes d’ouverture : retrait en conservant l’ordre, ajout en fin', async () => {
  tableRoutes(['NOM', 'PRENOM']);
  const edition = fake({ columns: vi.fn(async () => twoOpening) });
  render(<PortailApp apiBaseUrl="/api/v1" edition={edition} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Ouvre la fiche : Nom' }));
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'openColumns', table: 'PERSONNE', columns: ['PRENOM'] }));
  fireEvent.click(await screen.findByRole('button', { name: 'Ouvre la fiche : Ville' }));
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'openColumns', table: 'PERSONNE', columns: ['NOM', 'PRENOM', 'VILLE'] }));
});

test('dernière colonne d’ouverture : bascule désactivée', async () => {
  tableRoutes(['NOM']);
  const edition = fake();
  render(<PortailApp apiBaseUrl="/api/v1" edition={edition} />);
  const btn = await screen.findByRole('button', { name: 'Ouvre la fiche : Nom' }) as HTMLButtonElement;
  expect(btn.disabled).toBe(true);
  expect(btn.title).toBe('Au moins une colonne doit ouvrir la fiche');
});

test('colonnes d’ouverture : l’ordre des colonnes d’affichage est conservé (titre des fiches)', async () => {
  tableRoutes(['NOM', 'PRENOM']);
  const reversed = twoOpening.map((c) => ({ ...c, opensRank: c.name === 'NOM' ? 1 : c.name === 'PRENOM' ? 0 : null }));
  const edition = fake({ columns: vi.fn(async () => reversed) });
  render(<PortailApp apiBaseUrl="/api/v1" edition={edition} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Ouvre la fiche : Ville' }));
  await waitFor(() => expect(edition.apply).toHaveBeenCalledWith({ type: 'openColumns', table: 'PERSONNE', columns: ['PRENOM', 'NOM', 'VILLE'] }));
});
