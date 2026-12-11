import { useState } from 'react';
import type { AtelierApi, ImportPreview } from './atelierApi';
import { Warnings } from './Warnings';

/**
 * Contenu d'un CSV : UTF-8 (BOM retiré) s'il est valide, sinon Windows-1252, l'encodage du
 * « CSV (séparateur : point-virgule) » d'Excel en français.
 */
export function decodeCsv(buffer: ArrayBuffer): string {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(buffer);
  } catch {
    return new TextDecoder('windows-1252').decode(buffer);
  }
}

export function ImportCsv({ api }: { api: AtelierApi }) {
  const [text, setText] = useState<string | null>(null);
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [warnings, setWarnings] = useState<string[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function choose(file: File | undefined) {
    setPreview(null);
    setWarnings(null);
    setError(null);
    setText(null);
    if (!file) return;
    setBusy(true);
    try {
      const content = decodeCsv(await file.arrayBuffer());
      setText(content);
      setPreview(await api.previewCsv(content));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function apply() {
    if (text === null) return;
    setBusy(true);
    setError(null);
    try {
      setWarnings(await api.importCsv(text));
      setPreview(null);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="atelier-import">
      <label>
        Fichier CSV de libellés
        <input type="file" accept=".csv,text/csv" onChange={(e) => void choose(e.target.files?.[0])} />
      </label>
      {error && <p role="alert" className="atelier-error">{error}</p>}
      {preview && (
        <div>
          <p>{preview.lignes} ligne(s) lue(s), {preview.changements.length} changement(s).</p>
          {preview.changements.length > 0 && (
            <table>
              <thead><tr><th>Table</th><th>Colonne</th><th>Avant</th><th>Après</th></tr></thead>
              <tbody>
                {preview.changements.map((c, i) => (
                  <tr key={i}><td>{c.table}</td><td>{c.colonne ?? '(table)'}</td><td>{c.avant ?? ''}</td><td>{c.apres ?? ''}</td></tr>
                ))}
              </tbody>
            </table>
          )}
          {preview.rejetees.length > 0 && (
            <ul>{preview.rejetees.map((r, i) => <li key={i}>Ligne rejetée : {r}</li>)}</ul>
          )}
          <button type="button" disabled={busy || preview.changements.length === 0} onClick={() => void apply()}>Appliquer</button>
        </div>
      )}
      {warnings && (
        <div>
          <p>Libellés appliqués.</p>
          <Warnings items={warnings} />
        </div>
      )}
    </div>
  );
}
