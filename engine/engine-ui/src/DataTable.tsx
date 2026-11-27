import type { Cell, ColumnInfo, RowSummary } from './api';
import { EMPTY, formatValue } from './format';
import { Highlight } from './Highlight';

export interface DataTableProps {
  columns: ColumnInfo[];
  rows: RowSummary[];
  /** Table des lignes (cible de `onOpen` pour la première cellule). */
  table: string;
  openable: boolean;
  onOpen: (table: string, id: string) => void;
  highlight?: string[];
}

export function DataTable({ columns, rows, table, openable, onOpen, highlight }: DataTableProps) {
  const cellContent = (row: RowSummary, cell: Cell | undefined, col: ColumnInfo, first: boolean) => {
    const text = formatValue({ type: col.type, value: cell?.value ?? null });
    if (text === EMPTY) return text;
    const content = highlight ? <Highlight text={text} terms={highlight} /> : text;
    if (first && openable && row.id !== null) {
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
          <tr>{columns.map((c) => <th key={c.name} scope="col">{c.label}</th>)}</tr>
        </thead>
        <tbody>
          {rows.map((row, i) => (
            <tr key={row.id ?? `row-${i}`}>
              {columns.map((c, j) => <td key={c.name}>{cellContent(row, row.values[j], c, j === 0)}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
