import { useCallback, useEffect, useMemo, useState } from 'react';
import { createApi, type FicheData, type ObjetInfo } from './api';
import { Breadcrumb } from './Breadcrumb';
import { Fiche } from './Fiche';
import { ObjectList } from './ObjectList';
import { Relations } from './Relations';
import { TrailProvider, useTrail } from './TrailContext';

export interface PortailAppProps { apiBaseUrl: string }

type Route = { kind: 'home' } | { kind: 'fiche'; table: string; id: string };

function parseHash(hash: string): Route {
  const m = /^#\/o\/([^/]+)\/([^/]+)$/.exec(hash);
  if (m) {
    try {
      return { kind: 'fiche', table: decodeURIComponent(m[1]), id: decodeURIComponent(m[2]) };
    } catch {
      /* hash mal formé : retour à l'accueil */
    }
  }
  return { kind: 'home' };
}

function useRoute(): Route {
  const [hash, setHash] = useState(() => window.location.hash);
  useEffect(() => {
    const onChange = () => setHash(window.location.hash);
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return useMemo(() => parseHash(hash), [hash]);
}

const go = (table: string, id: string) => {
  window.location.hash = `#/o/${encodeURIComponent(table)}/${encodeURIComponent(id)}`;
};
const goHome = () => { window.location.hash = '#/'; };

function Home({ api, onOpen }: { api: ReturnType<typeof createApi>; onOpen: (t: string, i: string) => void }) {
  const { clear } = useTrail();
  const [central, setCentral] = useState<ObjetInfo | null | undefined>(undefined);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => { clear(); }, [clear]);
  useEffect(() => {
    let cancelled = false;
    api.objets().then(
      (o) => { if (!cancelled) setCentral(o.find((x) => x.central) ?? null); },
      (e: unknown) => { if (!cancelled) setError(e instanceof Error ? e.message : String(e)); },
    );
    return () => { cancelled = true; };
  }, [api]);
  if (error) return <p role="alert">{error}</p>;
  if (central === undefined) return <p>Chargement…</p>;
  if (central === null) return <p role="alert">Aucun objet central n'est défini dans le métamodèle.</p>;
  return (
    <section>
      <h1>{central.label}</h1>
      <ObjectList api={api} table={central.name} onOpen={onOpen} />
    </section>
  );
}

function FicheRoute({ api, table, id, onOpen, shown, onShown }: { api: ReturnType<typeof createApi>; table: string; id: string; onOpen: (t: string, i: string) => void; shown: boolean; onShown: () => void }) {
  const { visit } = useTrail();
  const onLoaded = useCallback((f: FicheData) => {
    visit({ table, id, display: f.display });
    onShown();
  }, [visit, table, id, onShown]);
  return (
    <>
      <Fiche api={api} table={table} id={id} onOpen={onOpen} onLoaded={onLoaded} />
      {shown && <Relations api={api} table={table} id={id} onOpen={onOpen} />}
    </>
  );
}

function Shell({ apiBaseUrl }: PortailAppProps) {
  const api = useMemo(() => createApi(apiBaseUrl), [apiBaseUrl]);
  const route = useRoute();
  const [shownKey, setShownKey] = useState<string | null>(null);
  const routeKey = route.kind === 'fiche' ? route.table + '/' + route.id : null;
  const onShown = useCallback(() => setShownKey(routeKey), [routeKey]);
  return (
    <div className="pg-app">
      <Breadcrumb onHome={goHome} onOpen={go} current={route.kind === 'fiche' && shownKey === routeKey ? route : null} />
      {route.kind === 'home'
        ? <Home api={api} onOpen={go} />
        : <FicheRoute key={route.table + '/' + route.id} api={api} table={route.table} id={route.id} onOpen={go} shown={shownKey === routeKey} onShown={onShown} />}
    </div>
  );
}

export function PortailApp(props: PortailAppProps) {
  return (
    <TrailProvider>
      <Shell {...props} />
    </TrailProvider>
  );
}
