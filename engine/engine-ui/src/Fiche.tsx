import { useLatest } from './useLatest';
import { useEffect, useState } from 'react';
import { NotFoundError, type Api, type FicheData } from './api';
import { EMPTY, formatValue } from './format';

export interface FicheProps {
  /** Create once (module level or useMemo); its identity is ignored, only table/id trigger refetch. */
  api: Api;
  table: string;
  id: string;
  onOpen: (table: string, id: string) => void;
  /** Appelé quand la fiche est chargée (ex. pour alimenter le fil d'Ariane). Identité ignorée comme `api`. */
  onLoaded?: (fiche: FicheData) => void;
}

export function Fiche({ api, table, id, onOpen, onLoaded }: FicheProps) {
  const apiRef = useLatest(api);
  const onLoadedRef = useLatest(onLoaded);
  const [fiche, setFiche] = useState<FicheData | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setFiche(null);
    setError(null);
    apiRef.current.fiche(table, id).then(
      (f) => { if (cancelled) return;
        setFiche(f);
        onLoadedRef.current?.(f);
      },
      (e: unknown) => {
        if (cancelled) return;
        setError(e instanceof NotFoundError ? 'Élément introuvable' : e instanceof Error ? e.message : String(e));
      },
    );
    return () => { cancelled = true; };
  }, [apiRef, onLoadedRef, table, id]);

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
