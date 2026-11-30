import { useEffect, useState } from 'react';
import type { Api, ObjetInfo, TablePage } from './api';
import { DataTable } from './DataTable';
import { Pager } from './Pager';
import { Empty, ErrorMessage, Loading } from './Status';
import { useLatest } from './useLatest';

export interface TableViewProps {
  /** Create once (module level or useMemo): its identity is ignored. */
  api: Api;
  table: string;
  q?: string;
  onOpen: (table: string, id: string) => void;
}

type Loaded = { key: string; data?: TablePage; error?: string };

export function TableView({ api, table, q, onOpen }: TableViewProps) {
  const apiRef = useLatest(api);
  const [objets, setObjets] = useState<ObjetInfo[] | null>(null);
  const sourceKey = JSON.stringify([table, q ?? '']);
  const [index, setIndex] = useState({ key: sourceKey, page: 0 });
  const page = index.key === sourceKey ? index.page : 0;
  const [loaded, setLoaded] = useState<Loaded | null>(null);

  useEffect(() => {
    let cancelled = false;
    apiRef.current.objets().then((o) => { if (!cancelled) setObjets(o); }, () => { /* libellé de repli */ });
    return () => { cancelled = true; };
  }, [apiRef]);

  useEffect(() => {
    let cancelled = false;
    apiRef.current.page(table, page, q).then(
      (data) => { if (!cancelled) setLoaded({ key: sourceKey, data }); },
      (e: unknown) => { if (!cancelled) setLoaded({ key: sourceKey, error: e instanceof Error ? e.message : String(e) }); },
    );
    return () => { cancelled = true; };
  }, [apiRef, table, q, page, sourceKey]);

  const info = objets?.find((o) => o.name === table);
  const label = info?.label ?? table;
  const filter = q && q.trim() ? q.trim() : null;
  const current = loaded && loaded.key === sourceKey ? loaded : null;
  return (
    <section>
      <h1 className="pg-title">{filter ? `${label} — résultats pour « ${filter} »` : label}</h1>
      {info && !info.openable && (
        <p className="pg-note">Ces lignes ne s’ouvrent pas : la table n’a pas de clé primaire.</p>
      )}
      {!current && <Loading />}
      {current?.error && <ErrorMessage message={current.error} />}
      {current?.data && (current.data.total === 0
        ? <Empty>Aucun élément</Empty>
        : (
          <>
            <DataTable
              columns={current.data.columns}
              rows={current.data.items}
              table={table}
              openable={info?.openable ?? false}
              onOpen={onOpen}
              highlight={filter ? filter.split(/\s+/) : undefined}
            />
            <Pager page={current.data.page} size={current.data.size} total={current.data.total} onPage={(p) => setIndex({ key: sourceKey, page: p })} />
          </>
        ))}
    </section>
  );
}
