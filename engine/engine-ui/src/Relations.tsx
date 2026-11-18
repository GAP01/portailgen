import { useEffect, useState } from 'react';
import { useLatest } from './useLatest';
import type { Api, RelationInfo } from './api';
import { ObjectList } from './ObjectList';

export interface RelationsProps {
  /** Create once (module level or useMemo); its identity is ignored, only table/id trigger refetch. */
  api: Api;
  table: string;
  id: string;
  onOpen: (table: string, id: string) => void;
}

export function Relations({ api, table, id, onOpen }: RelationsProps) {
  const apiRef = useLatest(api);
  const [relations, setRelations] = useState<RelationInfo[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selected, setSelected] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setRelations(null);
    setError(null);
    setSelected(null);
    apiRef.current.relations(table, id).then(
      (r) => {
        if (cancelled) return;
        setRelations(r);
        setSelected(r.find((x) => x.direction === 'CHILDREN')?.linkId ?? null);
      },
      (e: unknown) => { if (!cancelled) setError(e instanceof Error ? e.message : String(e)); },
    );
    return () => { cancelled = true; };
  }, [apiRef, table, id]);

  const current = relations?.find((r) => r.direction === 'CHILDREN' && r.linkId === selected);

  if (error) return <p role="alert">{error}</p>;
  if (!relations) return <p>Chargement…</p>;
  const parents = relations.filter((r) => r.direction === 'PARENT');
  const children = relations.filter((r) => r.direction === 'CHILDREN');
  return (
    <section className="pg-relations">
      {parents.length > 0 && (
        <ul className="pg-parents">
          {parents.map((p) => (
            <li key={p.linkId}>
              {p.id !== null
                ? <button type="button" onClick={() => onOpen(p.table, p.id as string)}>{p.label}</button>
                : p.label}
            </li>
          ))}
        </ul>
      )}
      {children.length > 0 && (
        <div role="tablist">
          {children.map((c) => (
            <button
              key={c.linkId}
              type="button"
              role="tab"
              aria-selected={c.linkId === selected}
              onClick={() => setSelected(c.linkId)}
            >
              {`${c.label} (${c.count})`}
            </button>
          ))}
        </div>
      )}
      {current && (
        <div role="tabpanel">
          <ObjectList key={current.linkId} table={current.table} api={api} children={{ parentTable: table, parentId: id, linkId: current.linkId }} onOpen={onOpen} />
        </div>
      )}
    </section>
  );
}
