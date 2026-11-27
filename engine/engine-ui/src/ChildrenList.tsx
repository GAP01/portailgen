import { useEffect, useState } from 'react';
import type { Api, TablePage } from './api';
import { DataTable } from './DataTable';
import { Pager } from './Pager';
import { Empty, ErrorMessage, Loading } from './Status';
import { useLatest } from './useLatest';

export interface ChildrenListProps {
  /** Create once (module level or useMemo): its identity is ignored. */
  api: Api;
  table: string;
  parentTable: string;
  parentId: string;
  linkId: string;
  onOpen: (table: string, id: string) => void;
}

/** Enfants paginés d'une ligne via une relation (provisoire : remplacé par le dossier en tâche 7). */
export function ChildrenList({ api, table, parentTable, parentId, linkId, onOpen }: ChildrenListProps) {
  const apiRef = useLatest(api);
  const [page, setPage] = useState(0);
  const [state, setState] = useState<{ data?: TablePage; error?: string }>({});
  useEffect(() => {
    let cancelled = false;
    apiRef.current.children(parentTable, parentId, linkId, page).then(
      (d) => { if (!cancelled) setState({ data: d }); },
      (e: unknown) => { if (!cancelled) setState({ error: e instanceof Error ? e.message : String(e) }); },
    );
    return () => { cancelled = true; };
  }, [apiRef, parentTable, parentId, linkId, page]);
  if (state.error) return <ErrorMessage message={state.error} />;
  if (!state.data) return <Loading />;
  const d = state.data;
  if (d.total === 0) return <Empty>Aucun élément</Empty>;
  return (
    <>
      <DataTable columns={d.columns} rows={d.items} table={table} openable onOpen={onOpen} />
      <Pager page={d.page} size={d.size} total={d.total} onPage={setPage} />
    </>
  );
}
