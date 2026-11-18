import { useTrail } from './TrailContext';

export interface BreadcrumbProps {
  onHome: () => void;
  onOpen: (table: string, id: string) => void;
  /** Élément actuellement affiché (null à l'accueil ou si la fiche est introuvable). */
  current: { table: string; id: string } | null;
}

export function Breadcrumb({ onHome, onOpen, current }: BreadcrumbProps) {
  const { trail, truncateTo, clear } = useTrail();
  return (
    <nav aria-label="Fil d'Ariane" className="pg-breadcrumb">
      <ol>
        <li>
          <button type="button" onClick={() => { clear(); onHome(); }}>Accueil</button>
        </li>
        {trail.map((e, i) => (
          <li key={e.table + '/' + e.id}>
            {current && e.table === current.table && e.id === current.id ? (
              <span aria-current="page">{e.display}</span>
            ) : (
              <button type="button" onClick={() => { truncateTo(i); onOpen(e.table, e.id); }}>{e.display}</button>
            )}
          </li>
        ))}
      </ol>
    </nav>
  );
}
