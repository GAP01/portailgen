import type { Cell, ColumnInfo, RowSummary } from './api';
import { useEdition } from './edition';
import { EMPTY, formatCell } from './format';
import { Highlight } from './Highlight';

export interface DataTableProps {
  columns: ColumnInfo[];
  rows: RowSummary[];
  /** Table des lignes (cible de `onOpen` pour les colonnes `opens`). */
  table: string;
  openable: boolean;
  onOpen: (table: string, id: string) => void;
  highlight?: string[];
}

/** Montants (décimaux) alignés à droite ; les entiers (identifiants, rangs) restent à gauche. */
const numClass = (c: ColumnInfo) => (c.type === 'DECIMAL' ? 'pg-num' : undefined);

const LAST_OPENING = 'Au moins une colonne doit ouvrir la fiche';

export function DataTable({ columns, rows, table, openable, onOpen, highlight }: DataTableProps) {
  const ed = useEdition();
  // Aucune colonne ouvrante : table sans clé primaire, rien à basculer.
  const openingCount = columns.filter((c) => c.opens).length;
  const toggleOpens = async (col: ColumnInfo) => {
    if (!ed) return;
    try {
      const all = await ed.edition.columns(table);
      // Ordre des colonnes d'affichage conservé : il fait aussi le titre des fiches (« NOM PRENOM »).
      const current = all.filter((c) => c.opens)
        .sort((a, b) => (a.opensRank ?? 0) - (b.opensRank ?? 0))
        .map((c) => c.name);
      const next = current.includes(col.name) ? current.filter((n) => n !== col.name) : [...current, col.name];
      if (next.length === 0) { ed.fail(new Error(LAST_OPENING)); return; }
      await ed.correct({ type: 'openColumns', table, columns: next });
    } catch (e) {
      ed.fail(e);
    }
  };
  const cellContent = (row: RowSummary, cell: Cell | undefined, col: ColumnInfo) => {
    const text = formatCell(col.type, cell?.value ?? null, cell?.text);
    const shown = text === EMPTY || !highlight ? text : <Highlight text={text} terms={highlight} />;
    const raw = cell?.text && cell.value !== null && cell.value !== undefined ? String(cell.value) : undefined;
    const content = raw ? <span title={raw}>{shown}</span> : shown;
    if (col.opens && openable && row.id !== null) {
      const id = row.id;
      return <button type="button" className="pg-link" onClick={() => onOpen(table, id)}>{content}</button>;
    }
    const link = cell?.link;
    if (link) {
      return <button type="button" className="pg-link" onClick={() => onOpen(link.table, link.id)}>{content}</button>;
    }
    return content;
  };
  return (
    <div className="pg-table-wrap">
      <table className="pg-table">
        <thead>
          <tr>
            {columns.map((c) => (
              <th key={c.name} scope="col" className={numClass(c)}>
                {c.label}
                {ed && openable && openingCount > 0 && !c.name.startsWith('via:') && (
                  <button
                    type="button" className={c.opens ? 'pg-tool pg-tool-on' : 'pg-tool'} aria-pressed={c.opens}
                    aria-label={`Ouvre la fiche : ${c.label}`}
                    title={c.opens && openingCount <= 1 ? LAST_OPENING : 'Cette colonne ouvre la fiche'}
                    disabled={c.opens && openingCount <= 1}
                    onClick={() => void toggleOpens(c)}
                  >↗</button>
                )}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, i) => (
            <tr key={row.id ?? `row-${i}`}>
              {columns.map((c, j) => <td key={c.name} className={numClass(c)}>{cellContent(row, row.values[j], c)}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
