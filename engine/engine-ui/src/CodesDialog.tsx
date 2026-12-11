import { useEffect, useState } from 'react';
import type { Edition } from './edition';
import { ErrorMessage, Loading } from './Status';

export interface CodesDialogProps {
  edition: Edition;
  table: string;
  column: string;
  label: string;
  onSave: (codes: Record<string, string>) => Promise<boolean>;
  onClose: () => void;
}

/** Libellé métier de chaque valeur distincte d'une colonne. */
export function CodesDialog({ edition, table, column, label, onSave, onClose }: CodesDialogProps) {
  const [rows, setRows] = useState<{ value: string; count: number }[] | null>(null);
  const [codes, setCodes] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    Promise.all([edition.values(table, column), edition.columns(table)]).then(
      ([values, cols]) => {
        if (cancelled) return;
        setCodes(cols.find((c) => c.name === column)?.codes ?? {});
        setRows(values);
      },
      (e: unknown) => { if (!cancelled) setError(e instanceof Error ? e.message : String(e)); },
    );
    return () => { cancelled = true; };
  }, [edition, table, column]);

  const save = async () => {
    const out: Record<string, string> = {};
    for (const [k, v] of Object.entries(codes)) if (v.trim() !== '') out[k] = v.trim();
    if (await onSave(out)) onClose();
  };
  return (
    <div className="pg-dialog-backdrop">
      <div
        className="pg-dialog" role="dialog" aria-modal="true" aria-label={`Codes de ${label}`}
        onKeyDown={(e) => { if (e.key === 'Escape') onClose(); }}
      >
        <h2>Codes de « {label} »</h2>
        {error && <ErrorMessage message={error} />}
        {!error && !rows && <Loading />}
        {rows && (rows.length === 0 ? <p>Aucune valeur.</p> : (
          <table className="pg-table">
            <thead><tr><th scope="col">Valeur</th><th scope="col">Lignes</th><th scope="col">Libellé</th></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.value}>
                  <td>{r.value}</td>
                  <td>{r.count}</td>
                  <td>
                    <input
                      aria-label={`Libellé de la valeur ${r.value}`}
                      value={codes[r.value] ?? ''}
                      onChange={(e) => setCodes({ ...codes, [r.value]: e.target.value })}
                    />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        ))}
        <div className="pg-dialog-actions">
          <button type="button" onClick={onClose}>Annuler</button>
          <button type="button" className="pg-primary" disabled={!rows} onClick={() => void save()}>Enregistrer</button>
        </div>
      </div>
    </div>
  );
}
