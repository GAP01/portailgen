import { useEffect, useState } from 'react';
import type { Page, RowSummary } from './api';

export interface ObjectListProps {
  table: string;
  /** Loads one page (0-based) of rows. Must be referentially stable (useCallback). */
  page: (page: number) => Promise<Page<RowSummary>>;
  onOpen: (table: string, id: string) => void;
}

export function ObjectList({ table, page, onOpen }: ObjectListProps) {
  const [index, setIndex] = useState(0);
  const [data, setData] = useState<Page<RowSummary> | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => { setIndex(0); }, [table, page]);
  useEffect(() => {
    let cancelled = false;
    setError(null);
    page(index).then(
      (d) => { if (!cancelled) setData(d); },
      (e: unknown) => { if (!cancelled) setError(e instanceof Error ? e.message : String(e)); },
    );
    return () => { cancelled = true; };
  }, [index, page]);

  if (error) return <p role="alert">{error}</p>;
  if (!data) return <p>Chargement…</p>;
  if (data.items.length === 0) return <p>Aucun élément</p>;
  const last = (data.page + 1) * data.size >= data.total;
  return (
    <div className="pg-list">
      <ul>
        {data.items.map((row, i) => (
          <li key={row.id ?? `row-${data.page}-${i}`}>
            {row.id === null ? (
              <span>{row.display}</span>
            ) : (
              <button type="button" onClick={() => onOpen(table, row.id as string)}>{row.display}</button>
            )}
          </li>
        ))}
      </ul>
      <nav>
        <button type="button" disabled={data.page <= 0} onClick={() => setIndex(data.page - 1)}>Précédent</button>
        <span> Page {data.page + 1} — {data.total} élément(s) </span>
        <button type="button" disabled={last} onClick={() => setIndex(data.page + 1)}>Suivant</button>
      </nav>
    </div>
  );
}
