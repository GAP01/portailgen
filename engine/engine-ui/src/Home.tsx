import { useEffect, useState } from 'react';
import type { Api, ObjetInfo } from './api';
import { useEdition } from './edition';
import { formatCount } from './format';
import { InlineEdit } from './InlineEdit';
import { navigate } from './router';
import { SearchBox } from './SearchBox';
import { ErrorMessage, Loading } from './Status';
import { useLatest } from './useLatest';

export interface HomeProps {
  /** Create once (module level or useMemo): its identity is ignored. */
  api: Api;
  title: string;
}

export function Home({ api, title }: HomeProps) {
  const apiRef = useLatest(api);
  const [objets, setObjets] = useState<ObjetInfo[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const ed = useEdition();
  const editing = ed !== null;
  const [renaming, setRenaming] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    apiRef.current.objets().then(
      (o) => { if (!cancelled) setObjets(editing ? o : o.filter((x) => x.entryPoint)); },
      (e: unknown) => { if (!cancelled) setError(e instanceof Error ? e.message : String(e)); },
    );
    return () => { cancelled = true; };
  }, [apiRef, editing]);
  const entryCount = objets ? objets.filter((o) => o.entryPoint).length : 0;
  const ordered = objets && (editing ? [...objets.filter((o) => o.entryPoint), ...objets.filter((o) => !o.entryPoint)] : objets);
  return (
    <section className="pg-home">
      <h1 className="pg-title">{title}</h1>
      <SearchBox big autoFocus onSubmit={(q) => navigate({ kind: 'search', q })} />
      {error && <ErrorMessage message={error} />}
      {!error && !objets && <Loading />}
      {ordered && (
        <>
          <h2 className="pg-home-sub">Parcourir les données</h2>
          <div className="pg-tiles">
            {ordered.map((o) => {
              const tile = (
                <button key={o.name} type="button" className={o.entryPoint ? 'pg-tile' : 'pg-tile pg-tile-off'} onClick={() => navigate({ kind: 'table', table: o.name })}>
                  <b>{o.label}</b>
                  {o.count !== null && <span>{formatCount(o.count)}</span>}
                </button>
              );
              if (!ed) return tile;
              return (
                <div key={o.name} className="pg-tile-box">
                  {renaming === o.name
                    ? (
                      <InlineEdit
                        label={`Libellé de la table ${o.label}`}
                        initial={o.label}
                        onCancel={() => setRenaming(null)}
                        onCommit={async (label) => {
                          const ok = await ed.correct({ type: 'tableLabel', table: o.name, label });
                          if (ok) setRenaming(null);
                          return ok;
                        }}
                      />
                    )
                    : tile}
                  <span className="pg-tile-tools">
                    <button type="button" className="pg-tool" aria-label={`Renommer la table ${o.label}`} onClick={() => setRenaming(o.name)}>✎</button>
                    <button
                      type="button" className="pg-tool"
                      aria-label={o.entryPoint ? `Retirer des points d'entrée : ${o.label}` : `Ajouter aux points d'entrée : ${o.label}`}
                      // Retirer le dernier ramènerait toutes les tables à l'accueil.
                      disabled={o.entryPoint && entryCount <= 1}
                      title={o.entryPoint && entryCount <= 1 ? "Au moins un point d'entrée est nécessaire" : undefined}
                      onClick={() => void ed.correct({ type: 'entryPoint', table: o.name, active: !o.entryPoint })}
                    >📌</button>
                  </span>
                </div>
              );
            })}
          </div>
        </>
      )}
    </section>
  );
}
