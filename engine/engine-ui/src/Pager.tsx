const intFmt = new Intl.NumberFormat('fr-FR');

export interface PagerProps {
  /** Index de page, à partir de 0. */
  page: number;
  size: number;
  total: number;
  onPage: (page: number) => void;
}

function pageNumbers(current: number, last: number): (number | 'gap')[] {
  const keep = new Set<number>([0, last]);
  for (let p = current - 2; p <= current + 2; p++) if (p >= 0 && p <= last) keep.add(p);
  const sorted = [...keep].sort((a, b) => a - b);
  const out: (number | 'gap')[] = [];
  sorted.forEach((p, i) => {
    if (i > 0 && p - sorted[i - 1] > 1) out.push('gap');
    out.push(p);
  });
  return out;
}

export function Pager({ page, size, total, onPage }: PagerProps) {
  if (total <= 0) return null;
  const last = Math.max(0, Math.ceil(total / size) - 1);
  const from = page * size + 1;
  const to = Math.min(total, (page + 1) * size);
  return (
    <nav className="pg-pager" aria-label="Pagination">
      <span className="pg-pager-range">{intFmt.format(from)}–{intFmt.format(to)} sur {intFmt.format(total)}</span>
      <span className="pg-pager-pages">
        <button type="button" disabled={page <= 0} onClick={() => onPage(page - 1)}>Précédent</button>
        {pageNumbers(page, last).map((p, i) => p === 'gap'
          ? <span key={`gap-${i}`} aria-hidden="true">…</span>
          : (
            <button
              key={p}
              type="button"
              className={p === page ? 'pg-current' : undefined}
              aria-current={p === page ? 'page' : undefined}
              aria-label={`Page ${p + 1}`}
              onClick={() => onPage(p)}
            >
              {p + 1}
            </button>
          ))}
        <button type="button" disabled={page >= last} onClick={() => onPage(page + 1)}>Suivant</button>
      </span>
    </nav>
  );
}
