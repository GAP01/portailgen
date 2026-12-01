import { useEffect, useState } from 'react';
import { navigate, toHash } from './router';
import type { Api, SearchResponse } from './api';
import { DataTable } from './DataTable';
import { formatCount } from './format';
import { Empty, ErrorMessage, Loading } from './Status';
import { useLatest } from './useLatest';

export interface SearchResultsProps {
  /** Create once (module level or useMemo): its identity is ignored. */
  api: Api;
  q: string;
  onOpen: (table: string, id: string) => void;
}

type State = { q: string; data?: SearchResponse; error?: string };

export function SearchResults({ api, q, onOpen }: SearchResultsProps) {
  const apiRef = useLatest(api);
  const [state, setState] = useState<State | null>(null);

  useEffect(() => {
    let cancelled = false;
    apiRef.current.search(q).then(
      (data) => {
        if (cancelled) return;
        if (data.direct) {
          // remplace l'entrée courante : Retour revient avant la recherche
          window.location.replace(toHash({ kind: 'fiche', table: data.direct.table, id: data.direct.id }));
          return;
        }
        setState({ q, data });
      },
      (e: unknown) => { if (!cancelled) setState({ q, error: e instanceof Error ? e.message : String(e) }); },
    );
    return () => { cancelled = true; };
  }, [apiRef, q]);

  const current = state && state.q === q ? state : null;
  const terms = q.split(/\s+/).filter((t) => t !== '');
  return (
    <section>
      <h1 className="pg-title">Résultats pour « {q} »</h1>
      {!current && <Loading />}
      {current?.error && <ErrorMessage message={current.error} />}
      {current?.data && current.data.groups.length === 0 && <Empty>Aucun résultat pour « {q} »</Empty>}
      {current?.data?.groups.map((g) => (
        <section key={g.table} className="pg-group" aria-labelledby={`pg-grp-${g.table}`}>
          <h2 id={`pg-grp-${g.table}`}>{g.label}{!g.incomplete && ` (${formatCount(g.total)})`}</h2>
          {g.incomplete && <p className="pg-status">Recherche incomplète pour ce type</p>}
          {!(g.incomplete && g.items.length === 0) && (
            <DataTable columns={g.columns} rows={g.items} table={g.table} openable onOpen={onOpen} highlight={terms} />
          )}
          {!g.incomplete && g.total > g.items.length && (
            <button type="button" className="pg-more" onClick={() => navigate({ kind: 'table', table: g.table, q })}>
              Voir les {formatCount(g.total)} résultats
            </button>
          )}
        </section>
      ))}
    </section>
  );
}
