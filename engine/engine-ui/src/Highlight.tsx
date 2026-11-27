import type { ReactNode } from 'react';

/** Minuscule sans accents, avec table de correspondance vers les indices du texte d'origine. */
function fold(text: string): { norm: string; map: number[] } {
  let norm = '';
  const map: number[] = [];
  let i = 0;
  for (const ch of text) {
    const f = ch.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
    for (let k = 0; k < f.length; k++) map.push(i);
    norm += f;
    i += ch.length;
  }
  map.push(i);
  return { norm, map };
}

/** Surligne (`<mark>`) les occurrences des termes, sans tenir compte de la casse ni des accents. */
export function Highlight({ text, terms }: { text: string; terms?: string[] }): ReactNode {
  const ts = (terms ?? []).map((t) => fold(t).norm).filter((t) => t.length > 0);
  if (ts.length === 0) return text;
  const { norm, map } = fold(text);
  const hit = new Array<boolean>(norm.length).fill(false);
  for (const t of ts) {
    for (let at = norm.indexOf(t); at >= 0; at = norm.indexOf(t, at + 1)) {
      for (let k = at; k < at + t.length; k++) hit[k] = true;
    }
  }
  if (!hit.includes(true)) return text;
  const out: ReactNode[] = [];
  let k = 0;
  while (k < norm.length) {
    let e = k;
    while (e < norm.length && hit[e] === hit[k]) e++;
    const piece = text.slice(map[k], map[e]);
    out.push(hit[k] ? <mark key={k}>{piece}</mark> : piece);
    k = e;
  }
  return <>{out}</>;
}
