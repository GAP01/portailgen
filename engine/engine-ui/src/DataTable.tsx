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

export function DataTable({ columns, rows, table, openable, onOpen, highlight }: DataTableProps) {
  const ed = useEdition();
  const toggleOpens = async (col: ColumnInfo) => {
    if (!ed) return;
    try {
      const all = await ed.edition.columns(table);
      const current = new Set(all.filter((c) => c.opens).map((c) => c.name));
      if (current.has(col.name)) current.delete(col.name); else current.add(col.name);
      await ed.correct({ type: 'openColumns', table, columns: all.map((c) => c.name).filter((n) => current.has(n)) });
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
                {ed && openable && (
                  <button
                    type="button" className={c.opens ? 'pg-tool pg-tool-on' : 'pg-tool'} aria-pressed={c.opens}
                    aria-label={`Ouvre la fiche : ${c.label}`} title="Cette colonne ouvre la fiche"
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
