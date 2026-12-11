import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Home } from './Home';
import { createApi } from './api';
import { formatCount } from './format';
import { stubFetch } from './testUtils';

beforeEach(() => { window.location.hash = ''; });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

const objets = [
  { name: 'CONTRAT', label: 'Contrats', central: false, openable: true, entryPoint: true, count: 25000 },
  { name: 'PERSONNE', label: 'Personnes', central: true, openable: true, entryPoint: true, count: 10000 },
  { name: 'HISTO', label: 'Historique brut', central: false, openable: false, entryPoint: true, count: null },
];

test('Home : tuiles avec comptes, ordre de l\'API conservé, clic → liste', async () => {
  stubFetch({ '/objets': [objets[1], objets[0], objets[2]] });
  render(<Home api={api} title="Portail historique" />);
  expect(screen.getByRole('heading', { level: 1, name: 'Portail historique' })).toBeTruthy();
  const tiles = await screen.findAllByRole('button', { name: /Personnes|Contrats|Historique/ });
  expect(tiles.map((t) => t.querySelector('b')?.textContent)).toEqual(['Personnes', 'Contrats', 'Historique brut']);
  expect(tiles[0].querySelector('span')?.textContent).toBe(formatCount(10000));
  fireEvent.click(tiles[1]);
  expect(window.location.hash).toBe('#/t/CONTRAT');
});

test('Home : table non ouvrable a une tuile, comptage inconnu sans « null » ni « 0 »', async () => {
  stubFetch({ '/objets': objets });
  render(<Home api={api} title="P" />);
  const tile = await screen.findByRole('button', { name: /Historique brut/ });
  expect(tile.textContent).toBe('Historique brut');
  fireEvent.click(tile);
  expect(window.location.hash).toBe('#/t/HISTO');
});

test('Home : soumettre la recherche navigue vers #/recherche?q=dupont', async () => {
  stubFetch({ '/objets': objets });
  render(<Home api={api} title="P" />);
  await screen.findByRole('button', { name: /Personnes/ });
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'dupont' } });
  fireEvent.click(screen.getByRole('button', { name: 'Rechercher' }));
  expect(window.location.hash).toBe('#/recherche?q=dupont');
});

test('Home : erreur API affichée', async () => {
  stubFetch({});
  render(<Home api={api} title="P" />);
  expect(await screen.findByRole('alert')).toBeTruthy();
});

test('Home : n\'affiche que les points d\'entrée, dans l\'ordre reçu', async () => {
  stubFetch({ '/objets': [objets[0], { ...objets[1], entryPoint: false }, objets[2]] });
  render(<Home api={api} title="P" />);
  const tiles = await screen.findAllByRole('button', { name: /Personnes|Contrats|Historique/ });
  expect(tiles.map((t) => t.querySelector('b')?.textContent)).toEqual(['Contrats', 'Historique brut']);
});
