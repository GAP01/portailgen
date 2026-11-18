import { useEffect, useState } from 'react';
import { NotFoundError, type Api, type FicheData } from './api';
import { EMPTY, formatValue } from './format';

export interface FicheProps {
  api: Api;
  table: string;
  id: string;
  onOpen: (table: string, id: string) => void;
}

export function Fiche({ api, table, id, onOpen }: FicheProps) {
  const [fiche, setFiche] = useState<FicheData | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setFiche(null);
    setError(null);
    api.fiche(table, id).then(
      (f) => { if (!cancelled) setFiche(f); },
      (e: unknown) => {
        if (cancelled) return;
        setError(e instanceof NotFoundError ? 'Élément introuvable' : e instanceof Error ? e.message : String(e));
      },
    );
    return () => { cancelled = true; };
  }, [api, table, id]);

  if (error) return <p role="alert">{error}</p>;
  if (!fiche) return <p>Chargement…</p>;
  return (
    <article className="pg-fiche">
      <h2>{fiche.display}</h2>
      <p className="pg-subtitle">{fiche.tableLabel}</p>
      <dl>
        {fiche.fields.map((f) => {
          const text = formatValue(f);
          const link = f.link;
          return (
            <div key={f.name} className="pg-field">
              <dt>{f.label} :</dt>
              <dd>
                {link && text !== EMPTY ? (
                  <button type="button" onClick={() => onOpen(link.table, link.id)}>{text}</button>
                ) : (
                  text
                )}
              </dd>
            </div>
          );
        })}
      </dl>
    </article>
  );
}
