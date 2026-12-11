import { useMemo, useSyncExternalStore } from 'react';

export type Route =
  | { kind: 'home' }
  | { kind: 'search'; q: string }
  | { kind: 'table'; table: string; q?: string }
  | { kind: 'fiche'; table: string; id: string }
  | { kind: 'related'; table: string; id: string; linkId: string };

const HOME: Route = { kind: 'home' };
const enc = encodeURIComponent;

function queryOf(search: string): string | undefined {
  const m = /(?:^|&)q=([^&]*)/.exec(search);
  return m ? decodeURIComponent(m[1]) : undefined;
}

/** Hash inconnu ou mal encodé : accueil. */
export function parseHash(hash: string): Route {
  try {
    const raw = hash.replace(/^#/, '');
    const qi = raw.indexOf('?');
    const path = qi < 0 ? raw : raw.slice(0, qi);
    const q = qi < 0 ? undefined : queryOf(raw.slice(qi + 1));
    const seg = path.split('/').filter((s) => s !== '').map((s) => decodeURIComponent(s));
    if (seg.length === 0) return HOME;
    if (seg[0] === 'recherche' && seg.length === 1) return { kind: 'search', q: q ?? '' };
    if (seg[0] === 't' && seg.length === 2) return q ? { kind: 'table', table: seg[1], q } : { kind: 'table', table: seg[1] };
    if (seg[0] === 'o' && seg.length === 3) return { kind: 'fiche', table: seg[1], id: seg[2] };
    if (seg[0] === 'o' && seg.length === 5 && seg[3] === 'r') {
      return { kind: 'related', table: seg[1], id: seg[2], linkId: seg[4] };
    }
    return HOME;
  } catch {
    return HOME;
  }
}

export function toHash(r: Route): string {
  switch (r.kind) {
    case 'home': return '#/';
    case 'search': return `#/recherche?q=${enc(r.q)}`;
    case 'table': return `#/t/${enc(r.table)}${r.q ? `?q=${enc(r.q)}` : ''}`;
    case 'fiche': return `#/o/${enc(r.table)}/${enc(r.id)}`;
    case 'related': return `#/o/${enc(r.table)}/${enc(r.id)}/r/${enc(r.linkId)}`;
  }
}

function subscribe(cb: () => void): () => void {
  window.addEventListener('hashchange', cb);
  return () => window.removeEventListener('hashchange', cb);
}

export function useRoute(): Route {
  const hash = useSyncExternalStore(subscribe, () => window.location.hash, () => '');
  return useMemo(() => parseHash(hash), [hash]);
}

export function navigate(r: Route): void {
  window.location.hash = toHash(r);
}
