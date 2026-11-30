import { useEffect, useState } from 'react';
import type { Api, ObjetInfo } from './api';
import { formatCount } from './format';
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
  useEffect(() => {
    let cancelled = false;
    apiRef.current.objets().then(
      (o) => { if (!cancelled) setObjets([...o].sort((a, b) => Number(b.central) - Number(a.central))); },
      (e: unknown) => { if (!cancelled) setError(e instanceof Error ? e.message : String(e)); },
    );
    return () => { cancelled = true; };
  }, [apiRef]);
  return (
    <section className="pg-home">
      <h1 className="pg-title">{title}</h1>
      <SearchBox big autoFocus onSubmit={(q) => navigate({ kind: 'search', q })} />
      {error && <ErrorMessage message={error} />}
      {!error && !objets && <Loading />}
      {objets && (
        <>
          <h2 className="pg-home-sub">Parcourir les données</h2>
          <div className="pg-tiles">
            {objets.map((o) => (
              <button key={o.name} type="button" className="pg-tile" onClick={() => navigate({ kind: 'table', table: o.name })}>
                <b>{o.label}</b>
                {o.count !== null && <span>{formatCount(o.count)}</span>}
              </button>
            ))}
          </div>
        </>
      )}
    </section>
  );
}
