import { useEffect, useState } from 'react';
import type { Api, FicheData, TablePage } from './api';
import { DataTable } from './DataTable';
import { Pager } from './Pager';
import { Empty, ErrorMessage, Loading, NotFound } from './Status';
import { useDossierData } from './useDossierData';
import { useLatest } from './useLatest';

export interface RelatedViewProps {
  /** Create once (module level or useMemo): its identity is ignored. */
  api: Api;
  table: string;
  id: string;
  linkId: string;
  onOpen: (table: string, id: string) => void;
  /** Appelé quand l'élément parent est chargé (fil d'Ariane). Identité ignorée. */
  onLoaded?: (parent: FicheData) => void;
}

/** « Voir tout » : les éléments liés d'une relation, paginés. */
export function RelatedView({ api, table, id, linkId, onOpen, onLoaded }: RelatedViewProps) {
  const data = useDossierData(api, table, id, onLoaded);
  if (data.status === 'loading') return <Loading />;
  if (data.status === 'notFound') return <NotFound />;
  if (data.status === 'error') return <ErrorMessage message={data.message} />;
  const relation = data.relations.find((r) => (r.direction === 'CHILDREN' || r.direction === 'SHORTCUT') && r.linkId === linkId);
  if (!relation) return <NotFound />;
  return (
    <Content
      key={`${table}/${id}/${linkId}`}
      api={api} table={table} id={id} linkId={linkId} onOpen={onOpen}
      title={`${relation.label} — ${data.fiche.display}`} childTable={relation.table}
    />
  );
}

interface ContentProps {
  api: Api; table: string; id: string; linkId: string; title: string; childTable: string;
  onOpen: (table: string, id: string) => void;
}

function Content({ api, table, id, linkId, title, childTable, onOpen }: ContentProps) {
  const apiRef = useLatest(api);
  const [page, setPage] = useState(0);
  const [state, setState] = useState<{ data?: TablePage; error?: string }>({});
  useEffect(() => {
    let cancelled = false;
    apiRef.current.children(table, id, linkId, page).then(
      (data) => { if (!cancelled) setState({ data }); },
      (e: unknown) => { if (!cancelled) setState({ error: e instanceof Error ? e.message : String(e) }); },
    );
    return () => { cancelled = true; };
  }, [apiRef, table, id, linkId, page]);
  const d = state.data;
  return (
    <>
      <h1 className="pg-title">{title}</h1>
      {state.error ? <ErrorMessage message={state.error} />
        : !d ? <Loading />
        : d.total === 0 ? <Empty>Aucun élément</Empty>
        : (
          <>
            <DataTable columns={d.columns} rows={d.items} table={childTable} openable onOpen={onOpen} />
            <Pager page={d.page} size={d.size} total={d.total} onPage={setPage} />
          </>
        )}
    </>
  );
}
