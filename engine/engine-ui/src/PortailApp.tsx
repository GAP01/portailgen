import { Fragment, useCallback, useEffect, useMemo, useState } from 'react';
import { createApi, type Api, type FicheData } from './api';
import { Breadcrumb } from './Breadcrumb';
import { EditionContext, type Correction, type Edition, type EditionState } from './edition';
import { DossierFiche } from './DossierFiche';
import { Header } from './Header';
import { Home } from './Home';
import { ErrorMessage } from './Status';
import { RelatedView } from './RelatedView';
import { navigate, toHash, useRoute } from './router';
import { SearchResults } from './SearchResults';
import { TableView } from './TableView';
import { TrailProvider, useTrail } from './TrailContext';

export interface PortailAppProps {
  apiBaseUrl: string;
  /** Défaut : « Portail historique ». */
  title?: string;
  logoUrl?: string;
  /** Active le mode édition (atelier) ; absent : portail en lecture seule, sans contrôle. */
  edition?: Edition;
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

function Shell({ apiBaseUrl, title = 'Portail historique', logoUrl, edition }: PortailAppProps) {
  const api = useMemo(() => createApi(apiBaseUrl), [apiBaseUrl]);
  const route = useRoute();
  const { clear } = useTrail();
  const [shownKey, setShownKey] = useState<string | null>(null);
  const routeKey = route.kind === 'fiche' ? route.table + '/' + route.id : null;
  const onShown = useCallback(() => setShownKey(routeKey), [routeKey]);

  // Accueil, recherche et listes sont des points d'entrée : le fil repart de zéro.
  const entryPoint = route.kind === 'home' || route.kind === 'search' || route.kind === 'table';
  useEffect(() => { if (entryPoint) clear(); }, [entryPoint, route, clear]);

  const [refreshKey, setRefreshKey] = useState(0);
  const [notice, setNotice] = useState<{ error?: string; warnings: string[] }>({ warnings: [] });
  const editionState = useMemo<EditionState | null>(() => edition ? {
    edition,
    correct: async (c: Correction, onError?: (message: string) => void) => {
      try {
        const warnings = await edition.apply(c);
        setNotice({ warnings });
        setRefreshKey((k) => k + 1);
        return true;
      } catch (e) {
        const message = e instanceof Error ? e.message : String(e);
        if (onError) onError(message); else setNotice({ error: message, warnings: [] });
        return false;
      }
    },
    fail: (e: unknown) => setNotice({ error: e instanceof Error ? e.message : String(e), warnings: [] }),
  } : null, [edition]);

  const hash = toHash(route);
  useEffect(() => { setNotice({ warnings: [] }); }, [hash]);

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
  const app = (
    <div className="pg-app">
      {route.kind !== 'home' && (
        <Header title={title} logoUrl={logoUrl} onHome={goHome} onSearch={(q) => navigate({ kind: 'search', q })} initialQuery={initialQuery} />
      )}
      <main className="pg-main">
        {route.kind !== 'home' && (
          <Breadcrumb onHome={goHome} onOpen={open} current={route.kind === 'fiche' && shownKey === routeKey ? route : null} />
        )}
        {notice.error && <ErrorMessage message={notice.error} />}
        {notice.warnings.map((w, i) => <p key={i} className="pg-status pg-warning" role="status">{w}</p>)}
        <Fragment key={refreshKey}>{body}</Fragment>
      </main>
    </div>
  );
  return editionState ? <EditionContext.Provider value={editionState}>{app}</EditionContext.Provider> : app;
}

export function PortailApp(props: PortailAppProps) {
  return (
    <TrailProvider>
      <Shell {...props} />
    </TrailProvider>
  );
}
