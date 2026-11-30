import { useCallback, useEffect, useMemo, useState } from 'react';
import { createApi, type Api, type FicheData } from './api';
import { Breadcrumb } from './Breadcrumb';
import { DossierFiche } from './DossierFiche';
import { Header } from './Header';
import { Home } from './Home';
import { RelatedView } from './RelatedView';
import { navigate, useRoute } from './router';
import { SearchResults } from './SearchResults';
import { TableView } from './TableView';
import { TrailProvider, useTrail } from './TrailContext';

export interface PortailAppProps {
  apiBaseUrl: string;
  /** Défaut : « Portail historique ». */
  title?: string;
  logoUrl?: string;
}

const open = (table: string, id: string) => navigate({ kind: 'fiche', table, id });

function FicheRoute({ api, table, id, onShown }: { api: Api; table: string; id: string; onShown: () => void }) {
  const { visit } = useTrail();
  const onLoaded = useCallback((f: FicheData) => {
    visit({ table, id, display: f.display });
    onShown();
  }, [visit, table, id, onShown]);
  return <DossierFiche api={api} table={table} id={id} onOpen={open} onLoaded={onLoaded} />;
}

/** « Voir tout » : le parent est ajouté au fil, la vue complète est la page courante. */
function RelatedRoute({ api, table, id, linkId }: { api: Api; table: string; id: string; linkId: string }) {
  const { visit } = useTrail();
  const onLoaded = useCallback((f: FicheData) => visit({ table, id, display: f.display }), [visit, table, id]);
  return <RelatedView api={api} table={table} id={id} linkId={linkId} onOpen={open} onLoaded={onLoaded} />;
}

function Shell({ apiBaseUrl, title = 'Portail historique', logoUrl }: PortailAppProps) {
  const api = useMemo(() => createApi(apiBaseUrl), [apiBaseUrl]);
  const route = useRoute();
  const { clear } = useTrail();
  const [shownKey, setShownKey] = useState<string | null>(null);
  const routeKey = route.kind === 'fiche' ? route.table + '/' + route.id : null;
  const onShown = useCallback(() => setShownKey(routeKey), [routeKey]);

  // Accueil, recherche et listes sont des points d'entrée : le fil repart de zéro.
  const entryPoint = route.kind === 'home' || route.kind === 'search' || route.kind === 'table';
  useEffect(() => { if (entryPoint) clear(); }, [entryPoint, route, clear]);

  const goHome = useCallback(() => { clear(); navigate({ kind: 'home' }); }, [clear]);
  const initialQuery = route.kind === 'search' ? route.q : route.kind === 'table' ? route.q : undefined;

  let body;
  switch (route.kind) {
    case 'home':
      body = <Home api={api} title={title} />;
      break;
    case 'search':
      body = <SearchResults key={route.q} api={api} q={route.q} onOpen={open} />;
      break;
    case 'table':
      body = <TableView api={api} table={route.table} q={route.q} onOpen={open} />;
      break;
    case 'fiche':
      body = <FicheRoute key={routeKey} api={api} table={route.table} id={route.id} onShown={onShown} />;
      break;
    case 'related':
      body = <RelatedRoute key={`${route.table}/${route.id}/${route.linkId}`} api={api} table={route.table} id={route.id} linkId={route.linkId} />;
      break;
  }
  return (
    <div className="pg-app">
      {route.kind !== 'home' && (
        <Header title={title} logoUrl={logoUrl} onHome={goHome} onSearch={(q) => navigate({ kind: 'search', q })} initialQuery={initialQuery} />
      )}
      <main className="pg-main">
        {route.kind !== 'home' && (
          <Breadcrumb onHome={goHome} onOpen={open} current={route.kind === 'fiche' && shownKey === routeKey ? route : null} />
        )}
        {body}
      </main>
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
