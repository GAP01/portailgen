import { useEffect, useState } from 'react';
import type { Api, FicheData, RelationInfo, TablePage } from './api';
import { DataTable } from './DataTable';
import { EMPTY, formatBadge, formatCell } from './format';
import { toHash } from './router';
import { ErrorMessage, Loading, NotFound } from './Status';
import { useDossierData } from './useDossierData';
import { useLatest } from './useLatest';

export interface DossierFicheProps {
  /** Create once (module level or useMemo); its identity is ignored, only table/id trigger refetch. */
  api: Api;
  table: string;
  id: string;
  onOpen: (table: string, id: string) => void;
  /** Appelé quand la fiche est chargée (fil d'Ariane). Identité ignorée. */
  onLoaded?: (fiche: FicheData) => void;
}

const SECTION_ROWS = 5;

/** Compositions d'abord, puis ordre alphabétique des libellés. */
function byKindThenLabel(a: RelationInfo, b: RelationInfo): number {
  const ca = a.kind === 'COMPOSITION' ? 0 : 1;
  const cb = b.kind === 'COMPOSITION' ? 0 : 1;
  return ca - cb || a.label.localeCompare(b.label, 'fr');
}

interface SectionProps {
  api: Api;
  table: string;
  id: string;
  relation: RelationInfo;
  onOpen: (table: string, id: string) => void;
}

function Section({ api, table, id, relation, onOpen }: SectionProps) {
  const apiRef = useLatest(api);
  const { linkId } = relation;
  const [state, setState] = useState<{ data?: TablePage; error?: string }>({});
  useEffect(() => {
    let cancelled = false;
    setState({});
    apiRef.current.children(table, id, linkId, 0, SECTION_ROWS).then(
      (data) => { if (!cancelled) setState({ data }); },
      (e: unknown) => { if (!cancelled) setState({ error: e instanceof Error ? e.message : String(e) }); },
    );
    return () => { cancelled = true; };
  }, [apiRef, table, id, linkId]);

  const headingId = `pg-sec-${linkId}`;
  return (
    <section className="pg-section" aria-labelledby={headingId}>
      <h2 id={headingId}>{relation.label} · {relation.count}</h2>
      {state.error ? <ErrorMessage message={state.error} />
        : !state.data ? <Loading />
        : <DataTable columns={state.data.columns} rows={state.data.items} table={relation.table} openable onOpen={onOpen} />}
      {relation.count > SECTION_ROWS && (
        <a className="pg-more" href={toHash({ kind: 'related', table, id, linkId })}>Voir les {relation.count}</a>
      )}
    </section>
  );
}

export function DossierFiche({ api, table, id, onOpen, onLoaded }: DossierFicheProps) {
  const data = useDossierData(api, table, id, onLoaded);
  if (data.status === 'loading') return <Loading />;
  if (data.status === 'notFound') return <NotFound />;
  if (data.status === 'error') return <ErrorMessage message={data.message} />;
  const { fiche, relations } = data;
  // Raccourcis d'abord (ordre de l'API), puis les relations enfants.
  const shortcuts = relations.filter((r) => r.direction === 'SHORTCUT');
  const children = [...shortcuts, ...relations.filter((r) => r.direction === 'CHILDREN').sort(byKindThenLabel)];
  const filled = children.filter((r) => r.count > 0);
  const empty = children.filter((r) => r.count === 0);
  return (
    <article className="pg-dossier">
      <header className="pg-dossier-head">
        <p className="pg-dossier-type">{fiche.tableLabel}</p>
        <div className="pg-dossier-titlebar">
          <h1 className="pg-dossier-title">{fiche.display}</h1>
          {fiche.badge && <span className="pg-badge">{formatBadge(fiche.badge)}</span>}
        </div>
        <dl className="pg-fields">
          {fiche.fields.map((f) => {
            const text = formatCell(f.type, f.value, f.text);
            const raw = f.text && f.value !== null && f.value !== undefined ? String(f.value) : undefined;
            const link = f.link;
            return (
              <div key={f.name} className="pg-field">
                <dt>{f.label}</dt>
                <dd>
                  {link && text !== EMPTY
                    ? <button type="button" className="pg-link" onClick={() => onOpen(link.table, link.id)}>{link.label ?? text}</button>
                    : <span title={raw}>{text}</span>}
                </dd>
              </div>
            );
          })}
        </dl>
      </header>
      {filled.map((r) => (
        <Section key={r.linkId} api={api} table={table} id={id} relation={r} onOpen={onOpen} />
      ))}
      {empty.length > 0 && (
        <p className="pg-empty-relations">Sans élément : {empty.map((r) => r.label).join(', ')}</p>
      )}
    </article>
  );
}
