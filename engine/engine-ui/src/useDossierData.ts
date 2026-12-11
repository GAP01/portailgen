import { useEffect, useState } from 'react';
import { NotFoundError, type Api, type FicheData, type RelationInfo } from './api';
import { useLatest } from './useLatest';

export type DossierData =
  | { status: 'loading' }
  | { status: 'notFound' }
  | { status: 'error'; message: string }
  | { status: 'ready'; fiche: FicheData; relations: RelationInfo[] };

type Settled = Exclude<DossierData, { status: 'loading' }>;

/**
 * Fiche et relations d'une ligne, chargées en parallèle. Les réponses d'une
 * ligne précédente sont ignorées ; l'identité de `api` et `onLoaded` est ignorée.
 */
export function useDossierData(api: Api, table: string, id: string, onLoaded?: (f: FicheData) => void): DossierData {
  const apiRef = useLatest(api);
  const onLoadedRef = useLatest(onLoaded);
  const key = table + '\u0000' + id;
  const [settled, setSettled] = useState<{ key: string; data: Settled } | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([apiRef.current.fiche(table, id), apiRef.current.relations(table, id)]).then(
      ([fiche, relations]) => {
        if (cancelled) return;
        setSettled({ key, data: { status: 'ready', fiche, relations } });
        onLoadedRef.current?.(fiche);
      },
      (e: unknown) => {
        if (cancelled) return;
        setSettled({
          key,
          data: e instanceof NotFoundError
            ? { status: 'notFound' }
            : { status: 'error', message: e instanceof Error ? e.message : String(e) },
        });
      },
    );
    return () => { cancelled = true; };
  }, [apiRef, onLoadedRef, key, table, id]);

  return settled && settled.key === key ? settled.data : { status: 'loading' };
}
