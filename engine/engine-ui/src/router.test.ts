import { expect, test } from 'vitest';
import { parseHash, toHash, type Route } from './router';

test('parseHash/toHash aller-retour pour chaque route', () => {
  const routes: Route[] = [
    { kind: 'home' },
    { kind: 'search', q: 'dupont jean & fils' },
    { kind: 'table', table: 'A/B' },
    { kind: 'table', table: 'PERSONNE', q: 'dup ont' },
    { kind: 'fiche', table: 'A/B', id: 'WyIxIl0=' },
    { kind: 'related', table: 'CONTRAT', id: 'a=b/c', linkId: 'VERSEMENT_R_CONTRAT' },
  ];
  for (const r of routes) expect(parseHash(toHash(r))).toEqual(r);
  expect(toHash({ kind: 'home' })).toBe('#/');
  expect(toHash({ kind: 'fiche', table: 'A/B', id: 'x=' })).toBe('#/o/A%2FB/x%3D');
});

test('hash inconnu ou mal encodé → home', () => {
  expect(parseHash('#/o/%E0%A4%A')).toEqual({ kind: 'home' });
  expect(parseHash('#/nimporte/quoi')).toEqual({ kind: 'home' });
  expect(parseHash('')).toEqual({ kind: 'home' });
});
