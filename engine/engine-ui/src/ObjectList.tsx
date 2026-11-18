import { useEffect, useState } from 'react';
import type { Api, Page, RowSummary } from './api';
import { useLatest } from './useLatest';

export interface ObjectListProps {
  /** Create once (module level or useMemo): its identity is deliberately ignored, only the primitives below trigger refetch. */
  api: Api;
  table: string;
  /** When set, lists the children of a parent row through a relation instead of the whole table. */
  children?: { parentTable: string; parentId: string; linkId: string };
  onOpen: (table: string, id: string) => void;
}

export function ObjectList({ api, table, children, onOpen }: ObjectListProps) {
  const apiRef = useLatest(api);
  const parentTable = children?.parentTable;
  const parentId = children?.parentId;
  const linkId = children?.linkId;
  const sourceKey = JSON.stringify([table, parentTable, parentId, linkId]);

  const [index, setIndex] = useState({ key: sourceKey, page: 0 });
  const pageIndex = index.key === sourceKey ? index.page : 0;
  const [data, setData] = useState<{ key: string; page: Page<RowSummary> } | null>(null);
  const [error, setError] = useState<{ key: string; message: string } | null>(null);

  useEffect(() => {
    let cancelled = false;
    const a = apiRef.current;
    const req = parentTable !== undefined && parentId !== undefined && linkId !== undefined
      ? a.children(parentTable, parentId, linkId, pageIndex)
      : a.page(table, pageIndex);
    req.then(
      (d) => { if (!cancelled) { setError(null); setData({ key: sourceKey, page: d }); } },
      (e: unknown) => { if (!cancelled) setError({ key: sourceKey, message: e instanceof Error ? e.message : String(e) }); },
    );
    return () => { cancelled = true; };
  }, [sourceKey, pageIndex, table, parentTable, parentId, linkId, apiRef]);

  if (error && error.key === sourceKey) return <p role="alert">{error.message}</p>;
  if (!data || data.key !== sourceKey) return <p>Chargement…</p>;
  const d = data.page;
  if (d.items.length === 0) return <p>Aucun élément</p>;
  const last = (d.page + 1) * d.size >= d.total;
  return (
    <div className="pg-list">
      <ul>
        {d.items.map((row, i) => (
          <li key={row.id ?? `row-${d.page}-${i}`}>
            {row.id === null ? (
              <span>{row.display}</span>
            ) : (
              <button type="button" onClick={() => onOpen(table, row.id as string)}>{row.display}</button>
            )}
          </li>
        ))}
      </ul>
      <nav>
        <button type="button" disabled={d.page <= 0} onClick={() => setIndex({ key: sourceKey, page: d.page - 1 })}>Précédent</button>
        <span> Page {d.page + 1} — {d.total} élément(s) </span>
        <button type="button" disabled={last} onClick={() => setIndex({ key: sourceKey, page: d.page + 1 })}>Suivant</button>
      </nav>
    </div>
  );
}
