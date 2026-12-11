import type { Cell, ColumnInfo, RowSummary } from './api';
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
          <tr>{columns.map((c) => <th key={c.name} scope="col" className={numClass(c)}>{c.label}</th>)}</tr>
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
